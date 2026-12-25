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

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** The playlists somebody has made in Kinopen. Each one is a file like any other playlist, in Kinopen's own folder */
final class Playlists {
    private static final String END = ".m3u8";

    static final class Saved {
        final File file;
        final String name;
        final int count;
        /** The first one stands for all of them */
        @Nullable final Entry first;

        Saved(File file, String name, int count, @Nullable Entry first) {
            this.file = file;
            this.name = name;
            this.count = count;
            this.first = first;
        }
    }

    /** One after the other: whoever reads one after changing it gets it with the change */
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(r -> new Thread(r, "playlists"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Playlists() { }

    private static File folder(Context context) {
        return new File(context.getFilesDir(), "playlists");
    }

    static boolean isOwn(Context context, @Nullable File file) {
        return file != null && folder(context).equals(file.getParentFile());
    }

    /** A name can have anything in it, and be longer than a file's may be. It's in the file itself, too */
    private static File file(Context context, String name) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8));
            return new File(folder(context), new BigInteger(1, h).toString(36) + END);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean has(Context context, String name) {
        return file(context, name).exists();
    }

    // ---- Not on the main thread

    static List<Saved> all(Context context) {
        List<Saved> all = new ArrayList<>();
        File[] files = folder(context).listFiles();
        if (files != null) for (File f : files) {
            if (!f.getName().endsWith(END)) continue;
            try {
                M3u m = M3u.read(read(f), StandardCharsets.UTF_8);
                if (m.name != null) all.add(new Saved(f, m.name, m.lines.size(), m.lines.isEmpty() ? null : entry(m.lines.get(0))));
            } catch (IOException e) {
                Log.w("Kinopen", "A playlist can't be read: " + e);
            }
        }
        all.sort((a, b) -> Folders.compare(a.name, b.name));
        return all;
    }

    static void save(Context context, String name, List<Entry> entries) throws IOException {
        write(context, name, M3u.write(name, Playlist.lines(entries)));
    }

    /** As it was written by save() */
    private static Entry entry(M3u.Line l) {
        Uri where = l.own != null ? Uri.parse(l.own) : Uri.fromFile(new File(l.path));
        String path = where.getLastPathSegment() == null ? l.path : where.getLastPathSegment();
        return new Entry(where, path.substring(path.lastIndexOf('/') + 1), l.title, l.ms);
    }

    // ---- Changing them. What's done is on the disk a moment later, in the same order

    static void later(Runnable what) {
        ONE.execute(what);
    }

    interface Change {
        /** Changes the lines as they are by then. False: there's nothing to do */
        boolean of(List<M3u.Line> lines);
    }

    /** Then: on the main thread, with what's in it now. Null if it can't be read or written */
    static void change(Context context, File f, Change what, @Nullable Consumer<List<M3u.Line>> then) {
        Context app = context.getApplicationContext();
        later(() -> {
            List<M3u.Line> now = null;
            try {
                M3u m = M3u.read(read(f), StandardCharsets.UTF_8);
                List<M3u.Line> lines = new ArrayList<>(m.lines);
                if (m.name != null && what.of(lines)) write(app, m.name, M3u.write(m.name, lines));
                now = lines;
            } catch (IOException | RuntimeException e) {
                Log.w("Kinopen", "A playlist isn't changed: " + e);
            }
            List<M3u.Line> is = now;
            if (then != null) MAIN.post(() -> then.accept(is));
        });
    }

    /** Then: how many of them are new in it, or -1 if it didn't work. What's in there already isn't there twice */
    static void add(Context context, File f, List<Entry> these, Consumer<Integer> then) {
        int[] fresh = {0};
        change(context, f, lines -> (fresh[0] = append(lines, these)) > 0, now -> then.accept(now == null ? -1 : fresh[0]));
    }

    /** How many of them weren't there */
    static int append(List<M3u.Line> lines, List<Entry> these) {
        Set<String> there = keys(lines);
        List<Entry> missing = new ArrayList<>();
        for (Entry e : these) if (lines.size() + missing.size() < M3u.MOST && there.add(key(e))) missing.add(e);
        lines.addAll(Playlist.lines(missing));
        return missing.size();
    }

    /** A new one, or instead of the one that's called like that. Then: on the main thread, null if it didn't work */
    static void create(Context context, String name, List<Entry> with, Consumer<File> then) {
        Context app = context.getApplicationContext();
        later(() -> {
            File f = null;
            try {
                save(app, name, with);
                f = file(app, name);
            } catch (IOException | RuntimeException e) {
                Log.w("Kinopen", "The playlist isn't saved: " + e);
            }
            File is = f;
            MAIN.post(() -> then.accept(is));
        });
    }

    /** Then: where it is now, on the main thread. Null if it didn't work */
    static void rename(Context context, File f, String name, Consumer<File> then) {
        Context app = context.getApplicationContext();
        later(() -> {
            File to = null;
            try {
                M3u m = M3u.read(read(f), StandardCharsets.UTF_8);
                write(app, name, M3u.write(name, m.lines));
                to = file(app, name);
                if (!to.equals(f) && !f.delete()) Log.w("Kinopen", "The old one is still there");
            } catch (IOException | RuntimeException e) {
                Log.w("Kinopen", "The playlist has its old name: " + e);
            }
            File is = to;
            MAIN.post(() -> then.accept(is));
        });
    }

    /** Which video or song it is. The same as a line in a playlist, and as an entry that comes from somewhere else */
    static String key(M3u.Line l) {
        return l.own != null ? l.own : "file:" + l.path;
    }

    static String key(Entry e) {
        File f = e.file();
        return f != null ? "file:" + f.getPath() : e.uri.toString();
    }

    static Set<String> keys(List<M3u.Line> lines) {
        Set<String> all = new HashSet<>();
        for (M3u.Line l : lines) all.add(key(l));
        return all;
    }

    // ----

    private static void write(Context context, String name, byte[] content) throws IOException {
        File f = file(context, name), dir = folder(context), fresh = new File(f.getPath() + ".new");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No folder for them");
        try (OutputStream out = new FileOutputStream(fresh)) {
            out.write(content);
        }
        if (!fresh.renameTo(f)) throw new IOException("Can't rename");
    }

    static byte[] read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return read(in);
        }
    }

    static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] b = new byte[16 << 10];
        for (int n; (n = in.read(b)) > 0; ) {
            all.write(b, 0, n);
            if (all.size() > M3u.MOST_BYTES) throw new IOException("Too big for a playlist");
        }
        return all.toByteArray();
    }

    // ---- For a backup

    static JSONArray backup(Context context) throws JSONException {
        JSONArray a = new JSONArray();
        for (Saved s : all(context)) try {
            a.put(new JSONObject().put("name", s.name).put("list", new String(read(s.file), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            Log.w("Kinopen", String.format(Locale.ROOT, "A playlist of %d isn't in the backup: %s", s.count, e));
        }
        return a;
    }

    /** The others stay */
    static void back(Context context, JSONArray from) throws JSONException {
        for (int n = 0; n < from.length(); n++) {
            JSONObject o = from.getJSONObject(n);
            try {
                write(context, o.getString("name"), o.getString("list").getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                Log.w("Kinopen", "A playlist isn't back: " + e);
            }
        }
    }
}
