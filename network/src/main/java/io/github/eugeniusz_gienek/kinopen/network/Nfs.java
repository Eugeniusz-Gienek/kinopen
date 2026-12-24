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
package io.github.eugeniusz_gienek.kinopen.network;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Exports of NFS servers, with libnfs. Version 4 has all of them in one tree. With version 3 the server says which ones it
 * has and each is asked for on its own, but here it looks the same: a tree with the exports at their places.
 */
final class Nfs extends Connection {
    private static final int V3 = 3, V4 = 4;
    /** "nobody", as everybody is for most servers at home */
    private static final int NOBODY = 65534;
    /** When it says so in words only */
    private static final String[] AWAY = {"pollhup", "failed with \"\"", "refused", "resolv", "timed out", "timeout", "unreachable", "no route", "reset by peer", "broken pipe", "closed", "disconnect"};
    private static final int ENOENT = 2, EACCES = 13, ENOTDIR = 20, EPIPE = 32, ENETDOWN = 100, ETIMEDOUT = 110, EHOSTUNREACH = 113;

    private final String address, base;
    private final int port, user, group;
    /** Of version 3. Null: it's version 4 */
    @Nullable private final Set<String> exports;
    /** By export. With version 4 there's only "/" */
    private final Map<String, Mount> mounts = new ConcurrentHashMap<>();
    private volatile boolean closed;

    // ---- nfs.c

    private static native long create(int version, int port, int user, int group, int patienceMs);

    private static native int mount(long mount, byte[] server, byte[] export);

    private static native int stat(long mount, byte[] path);

    @Nullable
    private static native byte[] error(long mount);

    private static native void cut(long mount);

    private static native void destroy(long mount);

    @Nullable
    private static native byte[] list(long mount, byte[] path, int[] how);

    private static native int open(long mount, byte[] path, long[] out);

    private static native int read(long mount, long file, long at, byte[] into, int offset, int length);

    private static native void close(long mount, long file);

    @Nullable
    private static native byte[] exports(byte[] server, int patienceMs);

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** Kinopen Network can be built without network/native/build.sh, too */
    static final boolean THERE = load();

    private static boolean load() {
        try {
            System.loadLibrary("kinopen_nfs");
            return true;
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    /** One connection with one export. It does one thing after the other */
    private static final class Mount {
        private final long handle;
        private final Object end = new Object();
        private boolean gone;
        private volatile boolean broken;

        Mount(int version, Nfs of, String export) throws IOException {
            handle = create(version, of.port, of.user, of.group, PATIENCE_MS);
            if (handle == 0) throw new Problem(Problem.What.OTHER, "NFS " + version);
            int r = mount(handle, bytes(of.address), bytes(export));
            if (r >= 0) return;
            Problem p = why(r, says(), true);
            destroy(handle);
            throw p;
        }

        private String says() {
            byte[] b = error(handle);
            return b == null ? "" : new String(b, StandardCharsets.UTF_8);
        }

        /** Only with the lock */
        private void use() throws IOException {
            if (gone || broken) throw new Problem(Problem.What.REACH, "Closed");
        }

        private Problem failed(int r) {
            Problem p = why(r, says(), false);
            if (p.passing()) broken = true;
            return p;
        }

        synchronized void look(String path) throws IOException {
            use();
            int r = stat(handle, bytes(path));
            if (r < 0) throw failed(r);
        }

        synchronized List<Entry> entries(String path) throws IOException {
            use();
            int[] how = new int[1];
            byte[] all = list(handle, bytes(path), how);
            if (all == null) throw failed(how[0]);
            List<Entry> found = new ArrayList<>();
            for (ByteBuffer b = ByteBuffer.wrap(all); b.hasRemaining(); ) {
                boolean folder = b.get() != 0;
                long size = b.getLong(), changed = b.getLong();
                byte[] name = new byte[b.getInt()];
                b.get(name);
                found.add(new Entry(new String(name, StandardCharsets.UTF_8), folder, size, changed));
            }
            return found;
        }

        /** The file and its size */
        synchronized long[] file(String path) throws IOException {
            use();
            long[] out = new long[2];
            int r = open(handle, bytes(path), out);
            if (r < 0) throw failed(r);
            return out;
        }

        synchronized int piece(long file, long at, byte[] into, int offset, int length) throws IOException {
            use();
            int r = read(handle, file, at, into, offset, length);
            if (r < 0) throw failed(r);
            return r;
        }

        synchronized void done(long file) {
            // Without a connection it has nobody to tell, and the rest goes with it
            if (!gone && !broken) close(handle, file);
        }

        /** Nobody waits for an answer any longer than this */
        void end() {
            broken = true;
            synchronized (end) {
                if (!gone) cut(handle);
            }
            synchronized (this) {
                synchronized (end) {
                    if (gone) return;
                    gone = true;
                }
                destroy(handle);
            }
        }
    }

    Nfs(Server s) throws IOException {
        this(s, false);
    }

    /** Old: with version 3 in any case */
    Nfs(Server s, boolean old) throws IOException {
        if (!THERE) throw new Problem(Problem.What.OTHER, "No NFS in this build");
        address = s.address;
        port = s.port;
        String[] who = s.user.split(":", 2);
        user = number(who[0], NOBODY);
        group = who.length > 1 ? number(who[1], user) : user;
        base = Server.clean(s.folder);
        Set<String> found = null;
        long begin = System.nanoTime();
        try {
            if (old) throw new Problem(Problem.What.OTHER, "Not version 4");
            Mount all = new Mount(V4, this, "/");
            mounts.put("/", all);
            // People know places as version 3 has them. Version 4 can have them somewhere else
            if (!base.equals("/")) all.look(base);
        } catch (IOException e) {
            Problem p = Problem.of(e);
            if (p.what == Problem.What.DENIED && !mounts.isEmpty()) {
                // It's there. What's in it is another question
                exports = null;
                return;
            }
            // Nobody answers. Asking for another version takes as long again
            if (p.what == Problem.What.REACH && System.nanoTime() - begin > PATIENCE_MS * 500_000L) {
                close();
                throw p;
            }
            found = exports();
            if (found == null || p.what == Problem.What.GONE && export(found, base) == null) {
                close();
                throw p;
            }
            for (Mount m : mounts.values()) m.end();
            mounts.clear();
        }
        exports = found;
    }

    /** An ID, as servers have them */
    static int number(String s, int otherwise) {
        try {
            return (int) Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    static boolean isWho(String user) {
        return user.isEmpty() || user.matches("\\d{1,10}(:\\d{1,10})?");
    }

    @Nullable
    private Set<String> exports() {
        byte[] b = exports(bytes(address), PATIENCE_MS);
        if (b == null) return null;
        Set<String> all = new LinkedHashSet<>();
        for (String e : new String(b, StandardCharsets.UTF_8).split("\0")) if (!e.isEmpty()) all.add(Server.clean(e));
        return all;
    }

    private static Problem why(int r, String says, boolean mounting) {
        int n = -r;
        String low = says.toLowerCase(Locale.ROOT), more = says.isEmpty() ? "NFS " + n : says;
        // The library says -1 for many things, so EPERM is only that if there's a name to it
        if (n == EACCES && mounting || low.contains("err_perm") || low.contains("mnt3err_acces") || low.contains("wrongsec") || low.contains("not accepted"))
            return new Problem(Problem.What.NOT_LET_IN, more);
        for (String s : AWAY) if (low.contains(s)) return new Problem(Problem.What.REACH, more);
        if (n == EACCES) return new Problem(Problem.What.DENIED, more);
        if (n == ENOENT || n == ENOTDIR) return new Problem(Problem.What.GONE, more);
        if (n == EPIPE || n >= ENETDOWN && n <= EHOSTUNREACH) return new Problem(Problem.What.REACH, more);
        return new Problem(Problem.What.OTHER, more);
    }

    // ---- The tree

    /** The one that a place is in: the longest one that it begins with */
    @Nullable
    static String export(Set<String> all, String place) {
        String best = null;
        for (String e : all)
            if ((e.equals("/") || place.equals(e) || place.startsWith(e + "/")) && (best == null || e.length() > best.length())) best = e;
        return best;
    }

    /** What's in a place because of exports further down */
    static Set<String> onTheWay(Set<String> all, String place) {
        Set<String> names = new LinkedHashSet<>();
        String in = place.equals("/") ? "/" : place + "/";
        for (String e : all) if (e.startsWith(in) && e.length() > in.length()) names.add(e.substring(in.length()).split("/", 2)[0]);
        return names;
    }

    private static String within(String export, String place) {
        return export.equals("/") ? place : place.equals(export) ? "/" : place.substring(export.length());
    }

    private synchronized Mount to(String export) throws IOException {
        if (closed) throw new Problem(Problem.What.REACH, "Closed");
        Mount m = mounts.get(export);
        if (m == null) mounts.put(export, m = new Mount(exports == null ? V4 : V3, this, export));
        return m;
    }

    @NonNull
    @Override
    String place(String path) {
        return Server.clean(path.startsWith("/") ? path : base + "/" + path);
    }

    @Override
    List<Entry> list(String path) throws IOException {
        String place = place(path);
        if (exports == null) return to("/").entries(place);
        String export = export(exports, place);
        Set<String> more = onTheWay(exports, place);
        if (export == null && more.isEmpty() && !place.equals("/")) throw new Problem(Problem.What.GONE, place);
        List<Entry> all = export == null ? new ArrayList<>() : to(export).entries(within(export, place));
        for (Entry e : all) if (e.folder) more.remove(e.name);
        for (String name : more) all.add(new Entry(name, true, 0, 0));
        return all;
    }

    @Override
    Source open(String path) throws IOException {
        String place = place(path), export = exports == null ? "/" : export(exports, place);
        if (export == null) throw new Problem(Problem.What.GONE, place);
        Mount m = to(export);
        long[] file = m.file(within(export, place));
        return new Source() {
            @Override
            public long size() {
                return file[1];
            }

            @Override
            public int read(long at, byte[] into, int offset, int length) throws IOException {
                int n = m.piece(file[0], at, into, offset, length);
                return n == 0 && length > 0 ? -1 : n;
            }

            @Override
            public void close() {
                m.done(file[0]);
            }
        };
    }

    @Override
    boolean alive() {
        for (Mount m : mounts.values()) if (m.broken) return false;
        return !closed;
    }

    @Override
    void probe() throws IOException {
        for (Mount any : mounts.values()) {
            any.look("/");
            return;
        }
        throw new Problem(Problem.What.REACH, "Not known");
    }

    @Override
    void close() {
        closed = true;
        List<Mount> all;
        synchronized (this) {
            all = new ArrayList<>(mounts.values());
            mounts.clear();
        }
        for (Mount m : all) m.end();
    }
}
