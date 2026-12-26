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

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Pictures and videos that Kinopen saves, where somebody wants them (see Spots): on the phone or on a card, in a folder of
 * its own where the gallery and file managers find them, or in any other folder. Since Android 10 nobody needs a permission
 * for that.
 */
final class Store {
    private static final String OWN = "Kinopen";

    private Store() { }

    /** One that's being written. Nobody else sees it until it's done */
    static final class Target {
        final OutputStream out;
        private final Context context;
        /** In Android's index, or in a chosen folder */
        @Nullable private final Uri entry, document;
        @Nullable private final File file;

        private Target(Context context, OutputStream out, @Nullable Uri entry, @Nullable Uri document, @Nullable File file) {
            this.context = context;
            this.out = out;
            this.entry = entry;
            this.document = document;
            this.file = file;
        }

        /** It's complete. Where it is now, in a way that other apps can read it */
        @NonNull
        Uri done() throws IOException {
            out.close();
            if (document != null) return document;
            if (entry != null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                context.getContentResolver().update(entry, v, null, null);
                return entry;
            }
            if (file == null) throw new IOException();
            MediaScannerConnection.scanFile(context, new String[]{file.getPath()}, null, null);
            return FileProvider.getUriForFile(context, Share.files(context), file);
        }

        /** Nothing of it stays */
        void drop() {
            try {
                out.close();
            } catch (IOException ignored) {
                // There may have been no space for the rest
            }
            if (entry != null || document != null) remove(context, entry != null ? entry : document);
            if (file != null && !file.delete()) Now.INSTANCE.later("a rest of " + file + " stays");
        }
    }

    /** Before Android 10 it takes a permission. Whoever lets Kinopen read the videos has given it already, but it has to be asked for */
    static boolean allowed(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
               || context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    /** One that Kinopen has saved itself: nobody has to be asked for that */
    static void remove(Context context, Uri saved) {
        try {
            if (DocumentsContract.isDocumentUri(context, saved)) DocumentsContract.deleteDocument(context.getContentResolver(), saved);
            else context.getContentResolver().delete(saved, null, null);
        } catch (IOException | RuntimeException e) {
            Now.INSTANCE.later("it stays: " + e);
        }
    }

    /** On the phone or on a card. Android only takes those kinds in there that it knows */
    static String folder(String name, boolean picture) {
        String type = type(name);
        return (picture ? Environment.DIRECTORY_PICTURES : type == null ? Environment.DIRECTORY_DOWNLOADS
                : type.startsWith("audio/") ? Environment.DIRECTORY_MUSIC : Environment.DIRECTORY_MOVIES) + "/" + OWN;
    }

    static Target file(Context context, Spots.Spot in, String name, boolean picture) throws IOException {
        String type = picture ? "image/png" : type(name);
        String kind = type == null ? "application/octet-stream" : type;
        if (in.tree != null) return document(context, name, kind, in.tree);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return old(context, name, in.folder);
        String volume = in.volume;
        return entry(context, name, kind, type == null ? MediaStore.Downloads.getContentUri(volume)
                : picture ? MediaStore.Images.Media.getContentUri(volume)
                : type.startsWith("audio/") ? MediaStore.Audio.Media.getContentUri(volume) : MediaStore.Video.Media.getContentUri(volume), in.folder);
    }

    /** What Android calls this kind of file. Null: it doesn't know it as a video, and not as music either */
    @Nullable
    static String type(String name) {
        int dot = name.lastIndexOf('.');
        String type = dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
        return type != null && (type.startsWith("video/") || type.startsWith("audio/")) ? type : null;
    }

    private static Target document(Context context, String name, String type, Uri tree) throws IOException {
        ContentResolver r = context.getContentResolver();
        Uri made;
        try {
            made = DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), type, clean(name));
        } catch (RuntimeException e) {
            // The folder is gone, for example
            throw new IOException(e);
        }
        if (made == null) throw new IOException("Not in that folder");
        try {
            OutputStream out = r.openOutputStream(made, "w");
            if (out == null) throw new IOException("Android doesn't open it");
            return new Target(context, out, null, made, null);
        } catch (IOException | RuntimeException e) {
            remove(context, made);
            throw e;
        }
    }

    private static Target entry(Context context, String name, String type, Uri all, String where) throws IOException {
        ContentResolver r = context.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, clean(name));
        v.put(MediaStore.MediaColumns.MIME_TYPE, type);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, where);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri entry;
        try {
            entry = r.insert(all, v);
        } catch (RuntimeException e) {
            throw new IOException(e);
        }
        if (entry == null) throw new IOException("Android doesn't take it");
        try {
            OutputStream out = r.openOutputStream(entry, "w");
            if (out == null) throw new IOException("Android doesn't open it");
            return new Target(context, out, entry, null, null);
        } catch (IOException | RuntimeException e) {
            r.delete(entry, null, null);
            throw e;
        }
    }

    @SuppressWarnings("deprecation")
    private static Target old(Context context, String name, String folder) throws IOException {
        File dir = new File(Environment.getExternalStorageDirectory(), folder);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException(dir.getPath());
        String clean = clean(name);
        int dot = clean.lastIndexOf('.');
        File f = new File(dir, clean);
        for (int n = 1; f.exists(); n++) f = new File(dir, dot < 0 ? clean + " (" + n + ")" : clean.substring(0, dot) + " (" + n + ")" + clean.substring(dot));
        return new Target(context, new FileOutputStream(f), null, null, f);
    }

    /** Not every name from a server works on the phone */
    static String clean(String name) {
        String s = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (s.startsWith(".")) s = s.substring(1);
        return s.isEmpty() ? "video" : s;
    }
}
