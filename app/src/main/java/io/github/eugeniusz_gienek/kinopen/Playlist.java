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
import android.os.Environment;
import android.provider.DocumentsContract;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A playlist somebody has opened, with what can be played of it and why the rest can't */
final class Playlist {
    static final int FINE = 0, MISSING = R.string.entry_missing, ELSEWHERE = R.string.entry_elsewhere, UNKNOWN = R.string.entry_unknown,
            NOT_ALLOWED = R.string.entry_not_allowed, LEFT_OUT = R.string.entry_left_out;

    static final class Row {
        /** What to call it, also if there's nothing to play */
        final String name;
        @Nullable final Entry entry;
        /** One of the above */
        final int why;

        Row(String name, @Nullable Entry entry, int why) {
            this.name = name;
            this.entry = entry;
            this.why = why;
        }
    }

    @Nullable final String name;
    final List<Row> rows = new ArrayList<>();

    private Playlist(@Nullable String name) {
        this.name = name;
    }

    /** The ones that can be played */
    List<Entry> entries() {
        List<Entry> all = new ArrayList<>();
        for (Row r : rows) if (r.why == FINE) all.add(r.entry);
        return all;
    }

    boolean needsPermission() {
        for (Row r : rows) if (r.why == NOT_ALLOWED) return true;
        return false;
    }

    // ---- Reading one. Not on the main thread

    /** From the phone, from a server, or from wherever the phone's file picker has found it */
    static Playlist read(Context context, Uri uri) throws IOException {
        File file = file(uri);
        boolean own = Playlists.isOwn(context, file);
        byte[] content;
        if (Contract.isFile(uri)) content = Reading.whole(context, uri, M3u.MOST_BYTES);
        else if (file != null && "file".equals(uri.getScheme())) content = Playlists.read(file);
        else try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("Nothing there");
            content = Playlists.read(in);
        } catch (SecurityException e) {
            throw new IOException(e);
        }
        Charset old = M3u.old(Locale.getDefault().getLanguage());
        M3u m = M3u.read(content, old);
        if (m.stream) throw new IOException("A stream");
        Playlist p = new Playlist(m.name);
        boolean leaveOut = Choices.on(context, Choices.SKIP_MUSIC), music = Access.music(context), videos = Access.now(context) != Access.NONE;
        List<Folders.Item> unknown = new ArrayList<>();
        for (M3u.Line l : m.lines) {
            Uri where = where(uri, file, l, own);
            String path = where == null || where.getLastPathSegment() == null ? l.path : where.getLastPathSegment();
            String name = path.substring(path.lastIndexOf('/') + 1);
            File here = where != null && "file".equals(where.getScheme()) && where.getPath() != null ? new File(where.getPath()) : null;
            boolean sound = Folders.isSound(name);
            int why = where == null ? M3u.isAddress(l.path) ? ELSEWHERE : MISSING
                    : !sound && !Folders.isVideo(name) && name.indexOf('.') >= 0 && !(own && here == null) ? UNKNOWN
                    : sound && leaveOut ? LEFT_OUT
                    : here != null && !(sound ? music : videos) && !here.canRead() ? NOT_ALLOWED
                    : here != null && !here.exists() ? MISSING : FINE;
            Entry e = where == null ? null : new Entry(where, name, l.title, l.ms);
            p.rows.add(new Row(l.title != null ? l.title : name.isEmpty() ? l.path : name, e, why));
            if (why == FINE && here != null && !here.canRead()) unknown.add(Folders.Item.video(here, 0, 0));
        }
        Folders.announce(context, unknown);
        return p;
    }

    /** Null: there's no way to it */
    @Nullable
    private static Uri where(Uri list, @Nullable File file, M3u.Line l, boolean own) {
        if (l.own != null) {
            // Somebody else may have written that, so it only leads to where Kinopen goes anyway
            Uri u = Uri.parse(l.own);
            if (own || Contract.isFile(u) && !Contract.isLink(u)) return u;
        }
        String path = l.path;
        if (path.regionMatches(true, 0, "file://", 0, 7)) {
            path = Uri.parse(path).getPath();
            if (path == null) return null;
        } else if (M3u.isAddress(path)) return null;
        path = M3u.slashes(path);
        if (Contract.isFile(list)) {
            // Asking the server for each of them would take long: what isn't there says so when it's its turn
            if (M3u.isEncoded(path)) path = Uri.decode(path);
            return Contract.near(list, path);
        }
        File folder = file == null ? null : file.getParentFile();
        for (String p : M3u.isEncoded(path) ? new String[]{path, Uri.decode(path)} : new String[]{path}) {
            File f = file(folder, p);
            if (f != null && f.exists()) return Uri.fromFile(f);
            // From another computer, where it was in another place. Maybe the playlist has come along with the videos
            File next = folder == null || p.indexOf('/') < 0 ? null : new File(folder, p.substring(p.lastIndexOf('/') + 1));
            if (next != null && next.isFile()) return Uri.fromFile(next);
        }
        File f = file(folder, path);
        return f == null ? null : Uri.fromFile(f);
    }

    @Nullable
    private static File file(@Nullable File folder, String path) {
        if (!path.startsWith("/") && folder == null) return null;
        List<String> from = new ArrayList<>();
        if (!path.startsWith("/")) Collections.addAll(from, folder.getPath().substring(1).split("/"));
        List<String> way = M3u.way(from, path);
        // Not Kinopen's own files, or those of the system
        return way == null || way.get(0).equals("data") ? null : new File("/" + String.join("/", way));
    }

    /** Also of one that the phone's file picker has found in the phone's storage: without its folder nobody knows where its videos are */
    @Nullable
    private static File file(Uri uri) {
        if ("file".equals(uri.getScheme())) return uri.getPath() == null ? null : new File(uri.getPath());
        if (!"content".equals(uri.getScheme()) || Contract.isOurs(uri)) return null;
        try {
            String id = DocumentsContract.getDocumentId(uri);
            if (id.startsWith("raw:/")) return new File(id.substring(4));
            if (!"com.android.externalstorage.documents".equals(uri.getAuthority())) return null;
            int at = id.indexOf(':');
            if (at < 0) return null;
            String storage = id.substring(0, at), path = id.substring(at + 1);
            return new File(storage.equals("primary") ? Environment.getExternalStorageDirectory() : storage.equals("home")
                    ? Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) : new File("/storage", storage), path);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- And writing one

    /** For other players it has the places as they are on the phone or on the server */
    static List<M3u.Line> lines(List<Entry> entries) {
        List<M3u.Line> all = new ArrayList<>();
        for (Entry e : entries) {
            File f = e.file();
            String path = f != null ? f.getPath() : Contract.isFile(e.uri) && !Contract.isLink(e.uri) ? Contract.path(e.uri) : e.uri.toString();
            // An address says nothing about what's there
            all.add(new M3u.Line(path, e.title == null && path.contains("://") ? e.name : e.title, e.ms, f != null ? null : e.uri.toString()));
        }
        return all;
    }
}
