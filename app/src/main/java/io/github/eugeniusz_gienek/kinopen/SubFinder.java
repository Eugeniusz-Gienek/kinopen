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

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Looks for files with subtitles beside a video, on the phone or on a server, and reads them.
 *
 * Since Android 11 an app sees the videos in a folder and the ".srt" files, but not the others. It can only be told that a
 * file of a certain name is there. For more than that somebody has to allow the folder once. Not on the main thread.
 */
final class SubFinder {
    private static final long BIGGEST = 20L << 20, FRESH_MS = 5 * 60_000;
    private static final int MOST = 60;

    static final class Found {
        final List<SubFile> files = new ArrayList<>();
        /** One that's there, but Android doesn't let Kinopen read it */
        @Nullable String locked;
        /** The folder could be allowed, and that would help */
        @Nullable File folder;
        /** Why there may be more of them, in words */
        @Nullable String problem;
    }

    private static final class Entry {
        final String name;
        final boolean folder;
        final Uri uri;

        Entry(String name, boolean folder, Uri uri) {
            this.name = name;
            this.folder = folder;
            this.uri = uri;
        }
    }

    private SubFinder() { }

    static Found look(Context context, Uri video, String name, Collection<String> languages, boolean fresh) {
        Found f = new Found();
        File file = "file".equals(video.getScheme()) && video.getPath() != null ? new File(video.getPath()) : null;
        Uri at = file == null ? Contract.isFile(video) ? Contract.folderOf(video) : null : null;
        if (file == null && at == null) return f;
        try {
            List<Entry> all = file != null ? here(context, file.getParentFile()) : there(context, at, fresh);
            sort(f, all, name, false);
            for (Entry e : all) if (e.folder && SubFile.isFolder(e.name)) {
                List<Entry> in = inside(context, e, fresh);
                // One folder for each video in there, with nothing but the language as a name
                List<Entry> own = new ArrayList<>();
                for (Entry i : in) if (i.folder && SubFile.says(i.name + ".srt", name, false).fits == SubFile.YES) own.addAll(inside(context, i, fresh));
                sort(f, in, name, videos(all) == 1);
                sort(f, own, name, true);
            }
        } catch (IOException e) {
            f.problem = e.getMessage();
        }
        SubFile.sort(f.files);
        if (f.files.size() > MOST) f.files.subList(MOST, f.files.size()).clear();
        if (file != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && file.getParentFile() != null && Place.isShared(context, file)
            && tree(context, file.getParentFile()) == null) {
            f.locked = locked(file, languages);
            // Neither the top of the storage nor the folder for downloads can be allowed, that's a rule of Android
            if (canBeAllowed(context, file.getParentFile())) f.folder = file.getParentFile();
        }
        return f;
    }

    private static int videos(List<Entry> all) {
        int n = 0;
        for (Entry e : all) if (!e.folder && Folders.isVideo(e.name)) n++;
        return n;
    }

    private static void sort(Found into, List<Entry> all, String video, boolean alone) {
        alone |= videos(all) == 1;
        Set<String> films = new HashSet<>();
        for (Entry e : all) if (!e.folder && Folders.isVideo(e.name) && !e.name.equals(video)) films.add(SubFile.without(e.name).toLowerCase(Locale.ROOT));
        for (Entry e : all) {
            if (e.folder || !SubFile.is(e.name)) continue;
            // Those are the pictures of a DVD, with a second file that says when. They're no text
            if (SubFile.end(e.name).equals("sub") && has(all, SubFile.without(e.name) + ".idx")) continue;
            SubFile s = SubFile.of(e.uri, e.name, video, alone);
            if (s.fits == SubFile.NO || s.fits == SubFile.MAYBE && isForAnother(films, e.name)) continue;
            into.files.add(s);
        }
    }

    private static boolean has(List<Entry> all, String name) {
        for (Entry e : all) if (e.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    /** There can be a thousand of each, so not every one with every other one */
    private static boolean isForAnother(Set<String> films, String name) {
        String own = SubFile.without(name).toLowerCase(Locale.ROOT);
        for (int n = own.length(); n > 0; n--) if ((n == own.length() || !Character.isLetterOrDigit(own.charAt(n))) && films.contains(own.substring(0, n))) return true;
        return false;
    }

    // ---- On the phone

    private static List<Entry> here(Context context, @Nullable File folder) {
        List<Entry> all = new ArrayList<>();
        if (folder == null) return all;
        File[] files = folder.listFiles();
        boolean within = SubFile.isFolder(folder.getName());
        // Only those that matter: a camera's folder has thousands of others
        if (files != null) for (File f : files) {
            String name = f.getName();
            boolean file = SubFile.is(name) || Folders.isVideo(name) || SubFile.end(name).equals("idx");
            if (file || (within || SubFile.isFolder(name)) && f.isDirectory()) all.add(new Entry(name, !file, Uri.fromFile(f)));
        }
        Uri tree = tree(context, folder);
        String id = id(context, folder);
        if (tree == null || id == null) return all;
        try (Cursor c = context.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String name = c.getString(1);
                if (name == null || has(all, name)) continue;
                all.add(new Entry(name, DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)), DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))));
            }
        } catch (RuntimeException e) {
            Now.INSTANCE.later("the allowed folder doesn't answer: " + e);
        }
        return all;
    }

    private static List<Entry> inside(Context context, Entry folder, boolean fresh) throws IOException {
        if ("file".equals(folder.uri.getScheme()) && folder.uri.getPath() != null) return here(context, new File(folder.uri.getPath()));
        if (Contract.isFolder(folder.uri)) return there(context, folder.uri, fresh);
        File f = file(context, folder.uri);
        return f == null ? new ArrayList<>() : here(context, f);
    }

    /** "primary:Movies/Clips", as the phone's own page for files calls it. Null: it isn't in there */
    @Nullable
    private static String id(Context context, File folder) {
        for (File root : Folders.roots(context)) {
            if (!folder.equals(root) && !folder.getPath().startsWith(root.getPath() + "/")) continue;
            String in = folder.equals(root) ? "" : folder.getPath().substring(root.getPath().length() + 1);
            return (root.getPath().startsWith("/storage/emulated/") ? "primary" : root.getName()) + ":" + in;
        }
        return null;
    }

    private static final String FILES = "com.android.externalstorage.documents";

    @Nullable
    private static File file(Context context, Uri document) {
        try {
            String id = DocumentsContract.isTreeUri(document) && document.getPathSegments().size() < 4 ? DocumentsContract.getTreeDocumentId(document) : DocumentsContract.getDocumentId(document);
            int colon = id.indexOf(':');
            for (File root : Folders.roots(context))
                if (colon > 0 && (root.getPath().startsWith("/storage/emulated/") ? "primary" : root.getName()).equals(id.substring(0, colon)))
                    return id.length() == colon + 1 ? root : new File(root, id.substring(colon + 1));
        } catch (RuntimeException ignored) {
            // From another app that keeps files
        }
        return null;
    }

    /** One that was allowed, and that this folder is in */
    @Nullable
    private static Uri tree(Context context, File folder) {
        for (UriPermission p : context.getContentResolver().getPersistedUriPermissions()) {
            if (!p.isReadPermission() || !FILES.equals(p.getUri().getAuthority()) || !DocumentsContract.isTreeUri(p.getUri())) continue;
            File f = file(context, p.getUri());
            if (f != null && (folder.equals(f) || folder.getPath().startsWith(f.getPath() + "/"))) return p.getUri();
        }
        return null;
    }

    private static boolean canBeAllowed(Context context, File folder) {
        if (Folders.isRoot(context, folder)) return false;
        File above = folder.getParentFile();
        return above == null || !Folders.isRoot(context, above) || !folder.getName().equalsIgnoreCase("Download");
    }

    /** Android tells whether there's a file of this name, even if it doesn't let anybody in */
    @Nullable
    private static String locked(File video, Collection<String> languages) {
        String film = SubFile.without(video.getPath());
        List<String> middles = new ArrayList<>();
        middles.add("");
        for (String l : languages) {
            Locale of = Locale.forLanguageTag(l);
            middles.add("." + of.getLanguage());
            try {
                middles.add("." + of.getISO3Language());
            } catch (java.util.MissingResourceException ignored) {
                // Then only by the short one
            }
        }
        for (String m : middles) for (String end : new String[]{".ass", ".ssa", ".vtt", ".sub", ".txt"}) {
            File f = new File(film + m + end);
            if (f.exists() && !f.canRead() && !(end.equals(".sub") && new File(film + m + ".idx").exists())) return f.getName();
        }
        return null;
    }

    /** Android's own page for it, right at the video's folder */
    static Intent toAllow(Context context, File folder) {
        return begin(context, new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), folder);
    }

    static Intent toChoose(Context context, @Nullable Uri video, String type) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        File f = video != null && "file".equals(video.getScheme()) && video.getPath() != null ? new File(video.getPath()).getParentFile() : null;
        return f == null ? i : begin(context, i, f);
    }

    private static Intent begin(Context context, Intent i, File folder) {
        String id = id(context, folder);
        return id == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O ? i : i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(FILES, id));
    }

    /** For good. False: it's another folder, and the video isn't in there */
    static boolean allow(Activity from, Uri tree, File folder) {
        from.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return tree(from, folder) != null;
    }

    // ---- On a server

    private static final Object LOCK = new Object();
    @Nullable private static Uri lastFolder;
    private static List<Entry> last = new ArrayList<>();
    private static long lastAt;

    /** One clip after the other out of the same folder: it's the same list */
    private static List<Entry> there(Context context, Uri folder, boolean fresh) throws IOException {
        synchronized (LOCK) {
            if (!fresh && folder.equals(lastFolder) && SystemClock.elapsedRealtime() - lastAt < FRESH_MS) return last;
        }
        List<Entry> all = new ArrayList<>();
        try (Cursor c = context.getContentResolver().query(folder, null, null, null, null)) {
            if (c == null) throw new FileNotFoundException();
            String problem = c.getExtras().getString(Contract.PROBLEM);
            if (problem != null) throw new IOException(problem);
            String place = c.getExtras().getString(Contract.PLACE);
            int name = c.getColumnIndexOrThrow(Contract.NAME), isFolder = c.getColumnIndexOrThrow(Contract.IS_FOLDER);
            while (c.moveToNext()) {
                String n = c.getString(name);
                boolean d = c.getInt(isFolder) != 0;
                if (d ? SubFile.isFolder(n) || folder.getLastPathSegment() != null && SubFile.isFolder(folder.getLastPathSegment()) : SubFile.is(n) || Folders.isVideo(n) || n.toLowerCase(Locale.ROOT).endsWith(".idx"))
                    all.add(new Entry(n, d, Contract.inside(folder, place, n, d)));
            }
        } catch (RuntimeException e) {
            throw new IOException(e);
        }
        synchronized (LOCK) {
            if (!SubFile.isFolder(String.valueOf(folder.getLastPathSegment()))) {
                lastFolder = folder;
                last = all;
                lastAt = SystemClock.elapsedRealtime();
            }
        }
        return all;
    }

    // ---- What's in one

    static byte[] read(Context context, Uri uri) throws IOException {
        if (Contract.isFile(uri)) return Reading.whole(context, uri, BIGGEST);
        try (InputStream in = "file".equals(uri.getScheme()) && uri.getPath() != null ? new FileInputStream(uri.getPath()) : context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new FileNotFoundException();
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[64 << 10];
            for (int n; (n = in.read(b)) > 0; ) {
                all.write(b, 0, n);
                if (all.size() > BIGGEST) throw new IOException("Too big");
            }
            return all.toByteArray();
        } catch (RuntimeException e) {
            // The permission for it is gone, or the app it comes from
            throw new IOException(e);
        }
    }

    static String nameOf(Context context, Uri uri) {
        if ("content".equals(uri.getScheme()) && !Contract.isOurs(uri)) try (Cursor c = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {
            // Its address has to do
        }
        String s = uri.getLastPathSegment();
        return s == null ? "" : s.substring(s.lastIndexOf('/') + 1);
    }

    /** The pictures of a DVD or a Blu-ray. Kinopen can show those, but only from inside a video */
    static boolean isPictures(byte[] b) {
        return b.length > 4 && b[0] == 0 && b[1] == 0 && b[2] == 1 && (b[3] & 0xFF) == 0xBA || b.length > 2 && b[0] == 'P' && b[1] == 'G';
    }
}
