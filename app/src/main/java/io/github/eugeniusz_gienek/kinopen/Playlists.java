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
import java.util.List;
import java.util.Locale;

/** The playlists somebody has made in Kinopen. Each one is a file like any other playlist, in Kinopen's own folder */
final class Playlists {
    private static final String END = ".m3u8";

    static final class Saved {
        final File file;
        final String name;
        final int count;

        Saved(File file, String name, int count) {
            this.file = file;
            this.name = name;
            this.count = count;
        }
    }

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
                if (m.name != null) all.add(new Saved(f, m.name, m.lines.size()));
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
