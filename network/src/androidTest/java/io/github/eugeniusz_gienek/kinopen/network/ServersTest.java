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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.os.Bundle;
import android.util.Base64;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** With the real servers of .github/servers.sh. Where they are and what the key is comes with the start of the tests */
@RunWith(AndroidJUnit4.class)
public class ServersTest {
    private static final String ODD_FOLDER = "Żółć & Co #1 100% [4K]", ODD_FILE = "Ünï + çödé; 50%20 it's.mp4";
    private static final long BIG = (48L << 20) + 3;

    private static Bundle given() {
        return InstrumentationRegistry.getArguments();
    }

    static String host() {
        return given().getString("host", "");
    }

    static String key() {
        return new String(Base64.decode(given().getString("key", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
    }

    @Before
    public void isThere() {
        Assume.assumeFalse("No servers to try it with", host().isEmpty());
    }

    static Server sftp(int port, String user, String password) {
        Server s = new Server();
        s.address = host();
        s.port = port;
        s.user = user;
        s.password = password;
        s.folder = "Videos";
        return s;
    }

    static Server smb(String user, String password, String folder) {
        Server s = new Server();
        s.kind = Server.SMB;
        s.address = host();
        s.user = user;
        s.password = password;
        s.folder = folder;
        return s;
    }

    static Server nfs(String folder) {
        Server s = new Server();
        s.kind = Server.NFS;
        s.address = host();
        s.folder = folder;
        return s;
    }

    static Server dav(String user, String password) {
        Server s = new Server();
        s.kind = Server.DAV;
        s.address = "http://" + host() + ":8080/";
        s.user = user;
        s.password = password;
        return s;
    }

    /** As if somebody had said that it's the right one */
    static Server known(Server s) throws IOException {
        try {
            Connection.to(s).close();
            fail("It went to a server it doesn't know");
        } catch (Problem p) {
            assertEquals(String.valueOf(p), Problem.What.NEW_IDENTITY, p.what);
            assertNotNull(p.identity);
            assertTrue(p.detail, p.detail != null && p.detail.matches("(ssh-ed25519|ssh-rsa|rsa-sha2-\\d+) SHA256:[A-Za-z0-9+/]{43}"));
            s.identity = p.identity;
        }
        return s;
    }

    private static void fails(Server s, Problem.What with) {
        try {
            Connection c = Connection.to(s);
            c.list("");
            c.close();
            fail("It works");
        } catch (IOException e) {
            assertEquals(String.valueOf(e), with, Problem.of(e).what);
        }
    }

    private static Connection.Entry find(List<Connection.Entry> in, String name) {
        List<String> names = new ArrayList<>();
        for (Connection.Entry e : in) {
            if (e.name.equals(name)) return e;
            names.add(e.name);
        }
        throw new AssertionError(name + " isn't in " + names);
    }

    private static boolean has(List<Connection.Entry> in, String name) {
        for (Connection.Entry e : in) if (e.name.equals(name)) return true;
        return false;
    }

    /** What has to be at any place of the big file (see servers.sh) */
    private static void check(byte[] b, long at, int length) {
        for (int n = 0; n < length; n++) {
            long p = at + n;
            byte right = p >= BIG - 3 ? (byte) "end".charAt((int) (p - BIG + 3)) : (byte) ((p / 8) >> (56 - 8 * (p % 8)));
            if (b[n] != right) throw new AssertionError("Wrong at " + p + ": " + b[n] + " instead of " + right);
        }
    }

    private static int full(Connection.Source s, long at, byte[] b) throws IOException {
        int done = 0;
        while (done < b.length) {
            int n = s.read(at + done, b, done, b.length - done);
            if (n < 0) break;
            done += n;
        }
        return done;
    }

    private static void looksAndReads(String what, Server s) throws IOException {
        Connection c = Connection.to(s);
        try {
            List<Connection.Entry> top = c.list("");
            assertTrue(find(top, "Clips").folder);
            assertFalse(has(top, ".hidden.mp4"));
            assertFalse(has(top, "Broken link"));
            Connection.Entry big = find(top, "big.mkv");
            assertFalse(big.folder);
            assertEquals(BIG, big.size);
            assertTrue("" + big.changed, Math.abs(System.currentTimeMillis() / 1000 - big.changed) < 24 * 3600);
            // Samba and rclone show where a link leads to, and so does Kinopen with SFTP
            assertTrue(find(top, "Link to clips").folder);
            find(c.list("Link to clips"), "wide.mp4");

            String odd = ODD_FOLDER + "/" + ODD_FILE;
            Connection.Entry e = find(c.list(ODD_FOLDER), ODD_FILE);
            Connection.Source f = c.open(odd);
            byte[] all = new byte[(int) e.size + 10];
            assertEquals(e.size, f.size());
            assertEquals(e.size, full(f, 0, all));
            assertEquals("ftyp", new String(all, 4, 4, StandardCharsets.US_ASCII));
            f.close();

            Connection.Source b = c.open("big.mkv");
            assertEquals(BIG, b.size());
            byte[] some = new byte[100_000];
            // Forwards by a bit, far ahead, back, and the end
            for (long at : new long[]{0, 100_000, 250_000, 30_000_000, 5, BIG - 50_000}) check(some, at, full(b, at, some));
            assertEquals(-1, b.read(BIG, some, 0, 10));
            b.close();

            try {
                c.open("Clips/not there.mp4").close();
                fail("It opens what isn't there");
            } catch (IOException gone) {
                assertEquals(String.valueOf(gone), Problem.What.GONE, Problem.of(gone).what);
            }
            try {
                c.list("Not there");
                fail("It lists what isn't there");
            } catch (IOException gone) {
                assertEquals(String.valueOf(gone), Problem.What.GONE, Problem.of(gone).what);
            }
            // The connection is still good after that
            find(c.list(""), "Clips");
        } finally {
            c.close();
        }
        speed(what, s);
    }

    /** As the player reads it, and all of it has to be right */
    private static void speed(String what, Server s) throws IOException {
        Ahead a = Connections.open(s, "big.mkv");
        byte[] part = new byte[128 << 10];
        long waited = 0, at = 0;
        while (at < BIG) {
            long begin = System.nanoTime();
            int n = a.read(at, part.length, part);
            waited += System.nanoTime() - begin;
            assertTrue(n > 0);
            // A few of them: looking takes longer than reading
            if (at / part.length % 16 == 0) check(part, at, n);
            at += n;
        }
        assertEquals(BIG, at);
        double seconds = waited / 1e9;
        Random r = new Random(1);
        long before = System.nanoTime();
        for (int n = 0; n < 20; n++) {
            long to = (long) (r.nextDouble() * (BIG - part.length));
            check(part, to, a.read(to, part.length, part));
        }
        Log.i("KinopenNetwork", what + ": " + Math.round(BIG / 1e6 / seconds) + " MB/s, a jump takes "
                                + Math.round((System.nanoTime() - before) / 1e6 / 20) + " ms");
        a.close();
    }

    // ---- SFTP

    @Test
    public void sftpWithPassword() throws IOException {
        looksAndReads("SFTP", known(sftp(2222, "tester", "a secret")));
    }

    @Test
    public void sftpWithKey() throws IOException {
        Server s = sftp(2222, "tester", "");
        s.key = key();
        s.passphrase = "opens it";
        known(s);
        looksAndReads("SFTP with a key", s);
        s.passphrase = "doesn't";
        fails(s, Problem.What.KEY);
        s.passphrase = "opens it";
        s.user = "open2";
        fails(s, Problem.What.KEY);
    }

    @Test
    public void sftpWithNothing() throws IOException {
        looksAndReads("SFTP without a password", known(sftp(2222, "open", "")));
    }

    @Test
    public void sftpThatAsks() throws IOException {
        Server s = known(sftp(2223, "tester", "a secret"));
        Connection c = Connection.to(s);
        find(c.list(""), "Clips");
        c.close();
        s.password = "wrong";
        fails(s, Problem.What.LOGIN);
    }

    @Test
    public void sftpWithOddNames() throws IOException {
        Server s = known(sftp(2222, "tester", "a secret"));
        Connection c = Connection.to(s);
        String name = "What? Really * [yes] \\o.mp4";
        find(c.list("odd"), name);
        Connection.Source f = c.open("odd/" + name);
        byte[] b = new byte[8];
        assertEquals(8, full(f, 0, b));
        assertEquals("ftyp", new String(b, 4, 4, StandardCharsets.US_ASCII));
        c.close();
    }

    @Test
    public void sftpFromTheTop() throws IOException {
        Server s = known(sftp(2222, "tester", "a secret"));
        for (String folder : new String[]{"/home/tester/Videos", "Videos/Clips/..", "Videos/"}) {
            s.folder = folder;
            Connection c = Connection.to(s);
            find(c.list(""), "big.mkv");
            c.close();
        }
        s.folder = "";
        Connection c = Connection.to(s);
        assertTrue(find(c.list(""), "Videos").folder);
        assertEquals("/home/tester", c.place(""));
        // Further up than where it starts, and down again somewhere else
        assertTrue(find(c.list("/home"), "open").folder);
        assertTrue(find(c.list("/"), "home").folder);
        assertTrue(find(c.list("/"), "etc").folder);
        assertEquals("/", c.place("/"));
        find(c.list("/home/open/Videos"), "big.mkv");
        c.open("/home/open/Videos/Clips/wide.mp4").close();
        c.close();
    }

    @Test
    public void sftpThatIsAnother() throws IOException {
        Server s = known(sftp(2222, "tester", "a secret"));
        byte[] key = Base64.decode(s.identity, Base64.NO_WRAP);
        key[key.length - 1] ^= 1;
        s.identity = Base64.encodeToString(key, Base64.NO_WRAP);
        fails(s, Problem.What.OTHER_IDENTITY);
    }

    @Test
    public void wrongPasswords() throws IOException {
        fails(known(sftp(2222, "tester", "wrong")), Problem.What.LOGIN);
        fails(smb("tester", "wrong", ""), Problem.What.LOGIN);
        fails(dav("tester", "wrong"), Problem.What.LOGIN);
    }

    @Test
    public void nobodyThere() {
        Server ssh = sftp(2999, "tester", ""), dav = dav("", "");
        fails(ssh, Problem.What.REACH);
        dav.address = "http://" + host() + ":2999/";
        fails(dav, Problem.What.REACH);
        Server smb = smb("", "", "");
        smb.port = 2999;
        fails(smb, Problem.What.REACH);
        dav.address = "no-such-name.invalid";
        fails(dav, Problem.What.REACH);
        ssh.address = "no-such-name.invalid";
        fails(ssh, Problem.What.REACH);
        smb.address = "no-such-name.invalid";
        fails(smb, Problem.What.REACH);
    }

    // ---- SMB and WebDAV

    @Test
    public void smbFromTheShare() throws IOException {
        looksAndReads("SMB", smb("tester", "a secret", "Videos"));
    }

    @Test
    public void smbTellsItsShares() throws IOException {
        Connection c = Connection.to(smb("tester", "a secret", ""));
        List<Connection.Entry> shares = c.list("");
        assertTrue(find(shares, "Videos").folder);
        assertTrue(find(shares, "Open").folder);
        assertFalse(has(shares, "IPC$"));
        find(c.list("Videos/Clips"), "wide.mp4");
        c.close();
        c = Connection.to(smb("tester", "a secret", "Videos/Clips"));
        assertEquals("/Videos/Clips", c.place(""));
        find(c.list("/Videos"), "big.mkv");
        find(c.list("/"), "Open");
        c.open("/Videos/big.mkv").close();
        c.close();
    }

    @Test
    public void smbForGuests() throws IOException {
        looksAndReads("SMB as a guest", smb("", "", "Open"));
    }

    @Test
    public void webdav() throws IOException {
        looksAndReads("WebDAV", dav("tester", "a secret"));
        Connection c = Connection.to(dav("tester", "a secret"));
        find(c.list("odd"), "What? Really * [yes] \\o.mp4");
        c.open("odd/What? Really * [yes] \\o.mp4").close();
        c.close();
    }

    // ---- Links from other apps

    /** A file manager with a video, as small as it gets */
    private static final class Tiny implements AutoCloseable {
        private final ServerSocket at = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        final byte[] video = new byte[3_000_000];
        /** Can send a part of it, and says how long it is */
        final boolean parts, length;

        Tiny(boolean parts, boolean length) throws IOException {
            this.parts = parts;
            this.length = length;
            new Random(7).nextBytes(video);
            Thread t = new Thread(() -> {
                while (true) {
                    try {
                        Socket s = at.accept();
                        new Thread(() -> answer(s)).start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            t.start();
        }

        private void answer(Socket s) {
            try (Socket closed = s) {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                int from = 0;
                for (String l; (l = r.readLine()) != null && !l.isEmpty(); )
                    if (l.toLowerCase(java.util.Locale.ROOT).startsWith("range: bytes=")) from = Integer.parseInt(l.substring(13, l.indexOf('-', 13)).trim());
                if (!parts) from = 0;
                OutputStream o = s.getOutputStream();
                o.write(((parts ? "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + from + "-" + (video.length - 1) + "/" + video.length + "\r\n" : "HTTP/1.1 200 OK\r\n")
                         + (length ? "Content-Length: " + (video.length - from) + "\r\n" : "") + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                o.write(video, from, video.length - from);
            } catch (IOException e) {
                // Enough of it
            }
        }

        Server link() {
            return Server.link("http://127.0.0.1:" + at.getLocalPort() + "/a/video.mkv?of=1");
        }

        @Override
        public void close() throws IOException {
            at.close();
        }
    }

    @Test
    public void link() throws IOException {
        try (Tiny t = new Tiny(true, true)) {
            Connection c = Connection.to(t.link());
            Connection.Source f = c.open("");
            assertEquals(t.video.length, f.size());
            byte[] some = new byte[50_000];
            for (int at : new int[]{0, 50_000, 2_000_000, 10, t.video.length - 50_000}) {
                assertEquals(some.length, full(f, at, some));
                org.junit.Assert.assertArrayEquals(java.util.Arrays.copyOfRange(t.video, at, at + some.length), some);
            }
            f.close();
            c.close();
        }
    }

    @Test
    public void linkWithoutParts() throws IOException {
        try (Tiny t = new Tiny(false, true)) {
            Connection c = Connection.to(t.link());
            Connection.Source f = c.open("");
            assertEquals(t.video.length, f.size());
            byte[] all = new byte[t.video.length];
            assertEquals(all.length, full(f, 0, all));
            org.junit.Assert.assertArrayEquals(t.video, all);
            try {
                f.read(1000, all, 0, 10);
                fail("It jumps");
            } catch (Problem p) {
                assertEquals(Problem.What.NO_JUMPING, p.what);
            }
            f.close();
            c.close();
        }
        // It doesn't even say how much there is
        try (Tiny t = new Tiny(false, false)) {
            Connection c = Connection.to(t.link());
            c.open("").close();
            fail("It opens something without an end");
        } catch (Problem p) {
            assertEquals(Problem.What.NO_JUMPING, p.what);
        }
    }

    @Test
    public void linkWithAPassword() throws IOException {
        Connection c = Connection.to(Server.link("http://tester:a%20secret@" + host() + ":8080/big.mkv"));
        Connection.Source f = c.open("");
        assertEquals(BIG, f.size());
        byte[] some = new byte[100_000];
        for (long at : new long[]{0, 30_000_000, 5, BIG - 50_000}) check(some, at, full(f, at, some));
        f.close();
        c.close();
        try {
            Connection.to(Server.link("http://tester:wrong@" + host() + ":8080/big.mkv")).open("").close();
            fail("It opens with a wrong password");
        } catch (IOException e) {
            assertEquals(String.valueOf(e), Problem.What.LOGIN, Problem.of(e).what);
        }
    }

    // ---- NFS

    @Test
    public void nfs() throws IOException {
        looksAndReads("NFS", nfs("/home/tester/Videos"));
        Connection c = Connection.to(nfs(""));
        assertEquals("/", c.place(""));
        assertTrue(find(c.list(""), "home").folder);
        assertTrue(find(c.list("/home"), "tester").folder);
        find(c.list("/home/tester/Videos/odd"), "What? Really * [yes] \\o.mp4");
        c.probe();
        assertTrue(c.alive());
        c.close();
        assertFalse(c.alive());
    }

    @Test
    public void nfsVersion3() throws IOException {
        Connection c = new Nfs(nfs(""), true);
        assertTrue(find(c.list(""), "home").folder);
        assertTrue(find(c.list("/home/tester"), "Videos").folder);
        assertEquals(BIG, find(c.list("/home/tester/Videos"), "big.mkv").size);
        find(c.list("/home/tester/Videos/" + ODD_FOLDER), ODD_FILE);
        find(c.list("/home/tester/Videos/Link to clips"), "wide.mp4");
        Connection.Source f = c.open("/home/tester/Videos/big.mkv");
        byte[] some = new byte[300_000];
        for (long at : new long[]{0, 40_000_000, 7}) check(some, at, full(f, at, some));
        f.close();
        c.close();
    }

    @Test
    public void nfsSaysWhyNot() throws IOException {
        fails(nfs("/srv/closed"), Problem.What.NOT_LET_IN);
        fails(nfs("/nowhere"), Problem.What.GONE);
        Connection c = Connection.to(nfs("/home/tester/Videos/Locked"));
        find(c.list(""), "locked.mp4");
        try {
            c.open("locked.mp4").close();
            fail("It opens what it may not");
        } catch (IOException e) {
            assertEquals(String.valueOf(e), Problem.What.DENIED, Problem.of(e).what);
        }
        c.close();
        Server nobody = nfs("");
        nobody.address = "no-such-name.invalid";
        fails(nobody, Problem.What.REACH);
    }

    /** What this network gives at all, to compare the others with */
    @Test
    public void asFastAsItGets() throws IOException {
        java.net.HttpURLConnection c = null;
        for (int n = 0; n < 5; n++) {
            long begin = System.nanoTime();
            c = (java.net.HttpURLConnection) new java.net.URL("http://" + host() + ":8080/big.mkv").openConnection();
            c.setRequestProperty("Authorization", okhttp3.Credentials.basic("tester", "a secret"));
            c.setRequestProperty("Range", "bytes=" + n * 10_000_000 + "-" + (n * 10_000_000 + 999));
            assertEquals(206, c.getResponseCode());
            Log.i("KinopenNetwork", "One small request: " + (System.nanoTime() - begin) / 1_000_000 + " ms, 0 MB/s");
        }
        c.disconnect();
        c = (java.net.HttpURLConnection) new java.net.URL("http://" + host() + ":8080/big.mkv").openConnection();
        c.setRequestProperty("Authorization", okhttp3.Credentials.basic("tester", "a secret"));
        long begin = System.nanoTime(), all = 0;
        byte[] b = new byte[128 << 10];
        try (InputStream in = c.getInputStream()) {
            for (int n; (n = in.read(b)) > 0; ) all += n;
        }
        Log.i("KinopenNetwork", "Without anything in between: " + Math.round(all / 1e6 / ((System.nanoTime() - begin) / 1e9)) + " MB/s");
    }

    // ---- When the Wi-Fi goes away for a moment

    /** In between, and it can cut all connections */
    private static final class Between implements AutoCloseable {
        final ServerSocket door = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        private final List<Socket> open = new ArrayList<>();
        private final java.util.Set<Socket> dead = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private final int port;

        Between(int port) throws IOException {
            this.port = port;
            run(() -> {
                while (true) {
                    Socket in = door.accept(), out = new Socket(host(), this.port);
                    synchronized (open) {
                        open.add(in);
                        open.add(out);
                    }
                    pass(in, out);
                    pass(out, in);
                }
            });
        }

        interface Job {
            void run() throws IOException;
        }

        private static void run(Job j) {
            Thread t = new Thread(() -> {
                try {
                    j.run();
                } catch (IOException ignored) {
                    // Cut
                }
            });
            t.setDaemon(true);
            t.start();
        }

        private void pass(Socket from, Socket to) {
            run(() -> {
                try (InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream()) {
                    byte[] b = new byte[16 << 10];
                    for (int n; (n = in.read(b)) > 0; ) if (!dead.contains(from)) out.write(b, 0, n);
                }
            });
        }

        int connections() {
            synchronized (open) {
                return open.size() / 2;
            }
        }

        /** Nothing gets through anymore on what's open now, and nobody is told */
        void goSilent() {
            synchronized (open) {
                dead.addAll(open);
            }
        }

        int cut() throws IOException {
            synchronized (open) {
                int n = open.size();
                for (Socket s : open) s.close();
                open.clear();
                return n;
            }
        }

        @Override
        public void close() throws IOException {
            door.close();
            cut();
        }
    }

    private static void survives(Server s, int port) throws IOException {
        try (Between b = new Between(port)) {
            if (Server.DAV.equals(s.kind)) s.address = "http://127.0.0.1:" + b.door.getLocalPort();
            else {
                s.address = "127.0.0.1";
                s.port = b.door.getLocalPort();
            }
            if (Server.SFTP.equals(s.kind)) known(s);
            Ahead a = Connections.open(s, "big.mkv");
            byte[] part = new byte[128 << 10];
            long at = 0;
            int cuts = 0;
            for (int n; at < BIG && (n = a.read(at, part.length, part)) > 0; at += n) {
                check(part, at, n);
                if (at / (12 << 20) != (at + n) / (12 << 20)) {
                    assertTrue(b.cut() > 0);
                    cuts++;
                }
            }
            assertEquals(BIG, at);
            assertTrue(cuts >= 3);
            a.close();
            // And looking around after a connection has died unnoticed
            b.cut();
            find(Connections.list(s, "").entries, "Clips");
        }
    }

    /** As after the phone has slept, or with another Wi-Fi */
    private static void noticesSilence(Server s, int port) throws Exception {
        try (Between b = new Between(port)) {
            if (Server.DAV.equals(s.kind)) s.address = "http://127.0.0.1:" + b.door.getLocalPort();
            else {
                s.address = "127.0.0.1";
                s.port = b.door.getLocalPort();
            }
            if (Server.SFTP.equals(s.kind)) known(s);
            find(Connections.list(s, "").entries, "Clips");
            b.goSilent();
            Thread.sleep(6000);
            long begin = System.nanoTime();
            find(Connections.list(s, "Clips").entries, "wide.mp4");
            long ms = (System.nanoTime() - begin) / 1_000_000;
            assertTrue(s.kind + " took " + ms + " ms", ms < 8000);
        }
    }

    /** A server has a limit for the open files of one connection (OpenSSH: ten), and what isn't there may not count */
    @Test
    public void sftpAsksForWhatIsntThere() throws IOException {
        try (Between b = new Between(2222)) {
            Server s = through(b);
            int before = b.connections();
            Ahead watched = Connections.open(s, "big.mkv");
            byte[] part = new byte[128 << 10];
            check(part, 0, watched.read(0, part.length, part));
            for (int n = 0; n < 15; n++) try {
                Connections.open(s, "Clips/not there.mp4").close();
                fail("It opens what isn't there");
            } catch (IOException gone) {
                assertEquals(String.valueOf(gone), Problem.What.GONE, Problem.of(gone).what);
            }
            check(part, 30_000_000, watched.read(30_000_000, part.length, part));
            watched.close();
            // For looking around, for the big one, and one that all the others took in turn
            assertEquals("connections", 3, b.connections() - before);
        }
    }

    /** More at a time than the server allows on one connection: they all work, and each has its own */
    @Test
    public void sftpManyAtOnce() throws IOException {
        try (Between b = new Between(2222)) {
            Server s = through(b);
            int before = b.connections();
            List<Ahead> all = new ArrayList<>();
            byte[] part = new byte[64 << 10];
            for (int n = 0; n < 13; n++) {
                all.add(Connections.open(s, "big.mkv"));
                check(part, n * 1_000_000, all.get(n).read(n * 1_000_000, part.length, part));
            }
            assertEquals("connections", 14, b.connections() - before);
            for (Ahead a : all) check(part, 40_000_000, a.read(40_000_000, part.length, part));
            find(Connections.list(s, "").entries, "Clips");
            assertEquals("connections", 14, b.connections() - before);
            for (Ahead a : all) a.close();
        }
    }

    /** A film that's paused has read as far ahead as it may, and then nobody takes what the server still sends */
    private static void isFreeWhilePaused(Server s) throws Exception {
        Ahead film = Connections.open(s, "big.mkv");
        byte[] part = new byte[128 << 10];
        long at = 0;
        for (; at < 12_000_000; at += part.length) check(part, at, film.read(at, part.length, part));
        Thread.sleep(3000);
        java.util.concurrent.ExecutorService other = java.util.concurrent.Executors.newSingleThreadExecutor();
        long begin = System.nanoTime();
        other.submit(() -> {
            find(Connections.list(s, "Clips").entries, "wide.mp4");
            try (Ahead a = Connections.open(s, "Clips/wide.mp4")) {
                byte[] b = new byte[8];
                assertEquals(8, a.read(0, 8, b));
                assertEquals("ftyp", new String(b, 4, 4, StandardCharsets.US_ASCII));
            }
            return null;
        }).get(10, java.util.concurrent.TimeUnit.SECONDS);
        Log.i("KinopenNetwork", s.kind + ": a folder and another video next to a paused one: " + (System.nanoTime() - begin) / 1_000_000 + " ms");
        other.shutdown();
        for (; at < BIG; at += part.length) check(part, at, film.read(at, part.length, part));
        film.close();
    }

    @Test
    public void isFreeWhilePaused() throws Exception {
        isFreeWhilePaused(known(sftp(2222, "tester", "a secret")));
        isFreeWhilePaused(smb("tester", "a secret", "Videos"));
        isFreeWhilePaused(dav("tester", "a secret"));
        isFreeWhilePaused(nfs("/home/tester/Videos"));
    }

    private static Server through(Between b) throws IOException {
        Server s = sftp(b.door.getLocalPort(), "tester", "a secret");
        s.address = "127.0.0.1";
        return known(s);
    }

    @Test
    public void silenceIsNoticed() throws Exception {
        noticesSilence(sftp(2222, "tester", "a secret"), 2222);
        noticesSilence(smb("tester", "a secret", "Videos"), 445);
        noticesSilence(dav("tester", "a secret"), 8080);
    }

    @Test
    public void sftpGetsOverACut() throws IOException {
        survives(sftp(2222, "tester", "a secret"), 2222);
    }

    @Test
    public void smbGetsOverACut() throws IOException {
        survives(smb("tester", "a secret", "Videos"), 445);
    }

    @Test
    public void webdavGetsOverACut() throws IOException {
        survives(dav("tester", "a secret"), 8080);
    }
}
