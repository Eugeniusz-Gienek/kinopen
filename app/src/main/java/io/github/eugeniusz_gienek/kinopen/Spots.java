/*
 * Copyright 2026 Eugeniusz-Gienek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.eugeniusz_gienek.kinopen;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Where Kinopen can save something: on the phone, on each card, and in folders that somebody has chosen. The last choice
 * stays, one for videos and one for pictures, because a card is good for the big ones and the gallery for the small ones.
 */
final class Spots {
    private static final String FILE = "spots", VIDEO = "video", PICTURE = "picture", FOLDERS = "folders";
    private static final String PHONE = "phone", CARD = "card:", FOLDER = "folder:";
    /** Chosen folders. The one that wasn't used for the longest time makes room for the next */
    private static final int KEEP = 3;
    /** What the phone needs for itself */
    private static final long PHONE_NEEDS = 100_000_000, OTHERS_NEED = 1_000_000;

    private Spots() { }

    static final class Spot {
        final String id;
        /** "Phone", "Movies/Kinopen" */
        final String label, folder;
        /** In bytes, for what's to be saved. -1: nobody knows */
        final long free;
        /** Null if it isn't known, on a cloud for example */
        @Nullable final File dir;
        /** As Android calls the phone or the card in its index. Null: it's a chosen folder */
        @Nullable final String volume;
        @Nullable final Uri tree;

        private Spot(String id, String label, String folder, long free, @Nullable File dir, @Nullable String volume, @Nullable Uri tree) {
            this.id = id;
            this.label = label;
            this.folder = folder;
            this.free = free;
            this.dir = dir;
            this.volume = volume;
            this.tree = tree;
        }

        String says() {
            return folder.isEmpty() ? label : label + " · " + folder;
        }

        boolean takes(long size) {
            return free < 0 || size <= free;
        }

        boolean isPhone() {
            return id.equals(PHONE);
        }
    }

    /** For a file with this name: each kind has its own folder. The phone comes first */
    static List<Spot> all(Context context, String name, boolean picture) {
        List<Spot> all = new ArrayList<>();
        String in = Store.folder(name, picture);
        File phone = Environment.getExternalStorageDirectory();
        all.add(new Spot(PHONE, context.getString(R.string.phone_name), in, free(phone, PHONE_NEEDS), new File(phone, in),
                         Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? MediaStore.VOLUME_EXTERNAL_PRIMARY : "", null));
        // Before that an app could only write there after somebody had chosen a folder
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) for (String volume : MediaStore.getExternalVolumeNames(context)) {
            if (volume.equals(MediaStore.VOLUME_EXTERNAL_PRIMARY)) continue;
            for (File root : Folders.roots(context)) if (root.getName().equalsIgnoreCase(volume))
                all.add(new Spot(CARD + volume, Folders.name(context, root), in, free(root, OTHERS_NEED), new File(root, in), volume, null));
        }
        for (Uri tree : folders(context)) {
            Spot s = folder(context, tree);
            if (s != null) all.add(s);
        }
        return all;
    }

    /** In bytes, without what the phone needs for itself */
    static long free(File onPhone) {
        return Math.max(0, free(onPhone, PHONE_NEEDS));
    }

    private static long free(File in, long needs) {
        try {
            return Math.max(0, new StatFs(in.getPath()).getAvailableBytes() - needs);
        } catch (IllegalArgumentException e) {
            return -1;
        }
    }

    /** Null: the card isn't in the phone, or Kinopen may not write there anymore */
    @Nullable
    private static Spot folder(Context context, Uri tree) {
        if (!may(context, tree)) return null;
        String id = DocumentsContract.getTreeDocumentId(tree);
        boolean own = "com.android.externalstorage.documents".equals(tree.getAuthority());
        File dir = own ? Place.document(context, id) : null;
        if (own && dir == null) return null;
        if (dir != null) {
            File root = null;
            for (File r : Folders.roots(context)) if (dir.equals(r) || dir.getPath().startsWith(r.getPath() + "/")) root = r;
            if (root == null) return null;
            boolean phone = root.equals(Environment.getExternalStorageDirectory());
            return new Spot(FOLDER + tree, Place.name(context, root), dir.equals(root) ? "" : dir.getPath().substring(root.getPath().length() + 1),
                            free(root, phone ? PHONE_NEEDS : OTHERS_NEED), dir, null, tree);
        }
        android.content.pm.ProviderInfo from = tree.getAuthority() == null ? null : context.getPackageManager().resolveContentProvider(tree.getAuthority(), 0);
        String app = from == null ? String.valueOf(tree.getAuthority()) : from.loadLabel(context.getPackageManager()).toString();
        return new Spot(FOLDER + tree, app, called(context, tree, id), -1, null, null, tree);
    }

    private static String called(Context context, Uri tree, String id) {
        try (android.database.Cursor c = context.getContentResolver().query(DocumentsContract.buildDocumentUriUsingTree(tree, id),
                                                                            new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // The name of the app has to do
        }
        return "";
    }

    private static boolean may(Context context, Uri tree) {
        for (UriPermission p : context.getContentResolver().getPersistedUriPermissions()) if (p.isWritePermission() && p.getUri().equals(tree)) return true;
        return false;
    }

    // ---- What was chosen

    /** Null: it was one that isn't there now */
    @Nullable
    static Spot last(Context context, String name, boolean picture) {
        return byId(context, prefs(context).getString(picture ? PICTURE : VIDEO, PHONE), name, picture);
    }

    @Nullable
    static Spot byId(Context context, @Nullable String id, String name, boolean picture) {
        for (Spot s : all(context, name, picture)) if (s.id.equals(id)) return s;
        return null;
    }

    /** False: nobody has been asked yet, so it isn't known where they want it */
    static boolean isChosen(Context context, boolean picture) {
        return prefs(context).contains(picture ? PICTURE : VIDEO);
    }

    /** For what's only needed for a moment: Kinopen's own folder on the phone, or the one on a card if the phone is full */
    static File moment(Context context, long size) {
        File best = context.getCacheDir();
        long most = free(best, PHONE_NEEDS);
        if (most < size) for (File f : context.getExternalCacheDirs()) {
            long free = f == null ? 0 : free(f, OTHERS_NEED);
            // The phone's own is as full as the other one there. It's just told in another way
            if (free <= most || Environment.isExternalStorageEmulated(f)) continue;
            best = f;
            most = free;
        }
        return best;
    }

    static void choose(Context context, Spot s, boolean picture) {
        prefs(context).edit().putString(picture ? PICTURE : VIDEO, s.id).apply();
        if (s.tree != null) keep(context, s.tree);
    }

    /** Somebody has just chosen this folder in Android's own page for that. Null: it can't be used */
    @Nullable
    static Spot add(Context context, Uri tree) {
        try {
            context.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException e) {
            Now.INSTANCE.later("not for keeps: " + e);
            return null;
        }
        keep(context, tree);
        return folder(context, tree);
    }

    private static List<Uri> folders(Context context) {
        List<Uri> all = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(context).getString(FOLDERS, "[]"));
            for (int n = 0; n < a.length(); n++) all.add(Uri.parse(a.getString(n)));
        } catch (JSONException ignored) {
            // Starts over
        }
        return all;
    }

    private static void keep(Context context, Uri tree) {
        List<Uri> all = folders(context);
        all.remove(tree);
        all.add(0, tree);
        ContentResolver r = context.getContentResolver();
        String video = prefs(context).getString(VIDEO, PHONE), picture = prefs(context).getString(PICTURE, PHONE);
        for (int n = all.size() - 1; n > 0 && all.size() > KEEP; n--) {
            Uri old = all.get(n);
            if (video.equals(FOLDER + old) || picture.equals(FOLDER + old)) continue;
            all.remove(n);
            try {
                r.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // Wasn't held anymore
            }
        }
        JSONArray a = new JSONArray();
        for (Uri u : all) a.put(u.toString());
        prefs(context).edit().putString(FOLDERS, a.toString()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
