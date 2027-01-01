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

import android.os.SystemClock;
import android.util.Base64;
import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.HostKeyRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Files over SSH. What the server sends for one file holds up everything behind it on the same connection until somebody reads
 * it, and while a film is paused, nobody does. So there's one connection for looking around, and each open file has its own.
 */
final class Sftp extends Connection {
    /** The processor has something for the first ones. The last one is slow, but some servers have nothing else */
    private static final String CIPHERS = "aes128-gcm@openssh.com,aes256-gcm@openssh.com,aes128-ctr,aes256-ctr,aes192-ctr,chacha20-poly1305@openssh.com";
    /** Going on reading is quicker than starting again, up to there */
    private static final int SKIP = 256 << 10;
    /** So many connections wait for the next file, for so long. One that doesn't answer soon is gone */
    private static final int SPARE = 2, SPARE_MS = 20_000, ANSWER_MS = 2500;

    private final Server server;
    private final Session session;
    private final String base;
    /** For looking around, one at a time. Each open file has its own */
    private final ChannelSftp looking;
    /** Newest first, with the time since when nobody needs them */
    private final ArrayDeque<Pair<Session, Long>> spare = new ArrayDeque<>();
    private boolean closed;
    /** The server wants no more than this one connection, so the files have to share it */
    private volatile boolean only;

    Sftp(Server s) throws IOException {
        server = s;
        session = connect(s);
        try {
            looking = channel(session, PATIENCE_MS);
            // The user's own folder is where the server puts one at first
            base = Server.clean(s.folder.startsWith("/") ? s.folder : looking.getHome() + "/" + s.folder);
        } catch (JSchException e) {
            close();
            throw Problem.of(e);
        } catch (SftpException e) {
            close();
            throw why(e);
        }
    }

    private static Session connect(Server s) throws IOException {
        Identity identity = new Identity(s);
        try {
            JSch j = new JSch();
            j.setHostKeyRepository(identity);
            if (!s.key.isEmpty()) try {
                j.addIdentity("key", s.key.getBytes(StandardCharsets.UTF_8), null,
                              s.passphrase.isEmpty() ? null : s.passphrase.getBytes(StandardCharsets.UTF_8));
            } catch (JSchException e) {
                throw new Problem(Problem.What.KEY, e.getMessage(), e);
            }
            Session session = j.getSession(s.user.isEmpty() ? "anonymous" : s.user, s.address, s.realPort());
            session.setConfig("StrictHostKeyChecking", "yes");
            session.setConfig("PreferredAuthentications", "publickey,password,keyboard-interactive");
            session.setConfig("cipher.s2c", CIPHERS);
            session.setConfig("cipher.c2s", CIPHERS);
            session.setUserInfo(new Answers(s));
            session.setServerAliveInterval(PATIENCE_MS);
            session.connect(PATIENCE_MS);
            return session;
        } catch (JSchException e) {
            throw why(e, s, identity);
        }
    }

    private static Problem why(JSchException e, Server s, Identity identity) {
        if (identity.offered != null && !identity.offered.equals(s.identity))
            return s.identity.isEmpty() ? new Problem(Problem.What.NEW_IDENTITY, fingerprint(identity.offered), identity.offered, e)
                    : new Problem(Problem.What.OTHER_IDENTITY, fingerprint(identity.offered), e);
        String says = String.valueOf(e.getMessage());
        if (says.startsWith("Auth ") || says.contains("USERAUTH")) return new Problem(s.key.isEmpty() || !s.password.isEmpty() ? Problem.What.LOGIN : Problem.What.KEY, says, e);
        if (says.contains("timeout") || says.contains("socket is not established")) return new Problem(Problem.What.REACH, says, e);
        return Problem.of(e);
    }

    private static Problem why(SftpException e) {
        return e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE ? new Problem(Problem.What.GONE, e.getMessage(), e)
                : e.id == ChannelSftp.SSH_FX_PERMISSION_DENIED ? new Problem(Problem.What.DENIED, e.getMessage(), e) : Problem.of(e);
    }

    /** As OpenSSH shows it: "ssh-ed25519 SHA256:..." */
    static String fingerprint(String identity) {
        byte[] key = Base64.decode(identity, Base64.NO_WRAP);
        try {
            int length = key.length < 4 ? 0 : (key[0] & 255) << 24 | (key[1] & 255) << 16 | (key[2] & 255) << 8 | key[3] & 255;
            String kind = length <= 0 || length > key.length - 4 ? "" : new String(key, 4, length, StandardCharsets.US_ASCII) + " ";
            return kind + "SHA256:" + Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(key), Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ChannelSftp channel(Session on, int patienceMs) throws JSchException {
        ChannelSftp c = (ChannelSftp) on.openChannel("sftp");
        try {
            c.connect(patienceMs);
        } catch (JSchException | RuntimeException e) {
            c.disconnect();
            throw e;
        }
        return c;
    }

    /** For one file, until it's given back */
    private ChannelSftp line() throws IOException {
        for (Session s; (s = takeSpare()) != null; ) {
            try {
                return channel(s, ANSWER_MS);
            } catch (JSchException gone) {
                s.disconnect();
            }
        }
        Problem why;
        if (!only) {
            Session s = null;
            try {
                s = connect(server);
                return channel(s, PATIENCE_MS);
            } catch (JSchException | IOException e) {
                if (s != null) s.disconnect();
                why = Problem.of(e);
                // Not again and again: many servers lock the phone out after a few times
                if (why.what != Problem.What.REACH) only = true;
            }
        } else why = new Problem(Problem.What.REACH, "session is down");
        // It may be one of those that only allow one at a time
        if (!alive()) throw why;
        try {
            return channel(session, only ? PATIENCE_MS : ANSWER_MS);
        } catch (JSchException e) {
            throw only ? Problem.of(e) : why;
        }
    }

    @Nullable
    private Session takeSpare() {
        while (true) {
            Pair<Session, Long> p;
            synchronized (spare) {
                p = spare.poll();
            }
            if (p == null) return null;
            if (p.first.isConnected() && SystemClock.elapsedRealtime() - p.second < SPARE_MS) return p.first;
            p.first.disconnect();
        }
    }

    private void giveBack(ChannelSftp c, boolean broken) {
        Session s;
        try {
            s = c.getSession();
        } catch (JSchException e) {
            s = null;
        }
        c.disconnect();
        if (s == null || s == session) return;
        if (!broken && s.isConnected()) synchronized (spare) {
            if (!closed && spare.size() < SPARE) {
                spare.push(Pair.create(s, SystemClock.elapsedRealtime()));
                return;
            }
        }
        s.disconnect();
    }

    @NonNull
    @Override
    String place(String path) {
        return Server.clean(path.startsWith("/") ? path : base + "/" + path);
    }

    /** The library takes some characters for wildcards */
    private String full(String path) {
        return place(path).replace("\\", "\\\\").replace("*", "\\*").replace("?", "\\?");
    }

    @Override
    synchronized List<Entry> list(String path) throws IOException {
        List<Entry> all = new ArrayList<>();
        try {
            for (Object o : looking.ls(full(path))) {
                ChannelSftp.LsEntry e = (ChannelSftp.LsEntry) o;
                if (hidden(e.getFilename())) continue;
                SftpATTRS a = e.getAttrs();
                if (a.isLink()) try {
                    a = looking.stat(full(place(path) + "/" + e.getFilename()));
                } catch (SftpException leadsNowhere) {
                    continue;
                }
                all.add(new Entry(e.getFilename(), a.isDir(), a.getSize(), a.getMTime() & 0xffffffffL));
            }
        } catch (SftpException e) {
            throw why(e);
        }
        return all;
    }

    @Override
    Source open(String path) throws IOException {
        ChannelSftp c = line();
        try {
            // How much is on its way at a time. The further away the server is, the more it matters
            c.setBulkRequests(64);
            String full = full(path);
            long size = c.stat(full).getSize();
            return new Source() {
                @Nullable private InputStream in;
                private long at;
                private boolean broken;

                @Override
                public long size() {
                    return size;
                }

                @Override
                public int read(long from, byte[] into, int offset, int length) throws IOException {
                    if (from >= size) return -1;
                    // Until it has worked
                    broken = true;
                    if (in != null && from > at && from - at <= SKIP) {
                        byte[] nobody = new byte[32 << 10];
                        while (at < from) {
                            int n = in.read(nobody, 0, (int) Math.min(nobody.length, from - at));
                            if (n < 0) break;
                            at += n;
                        }
                    }
                    if (in == null || at != from) {
                        if (in != null) in.close();
                        in = null;
                        try {
                            in = c.get(full, null, from);
                        } catch (SftpException e) {
                            throw why(e);
                        }
                        at = from;
                    }
                    // It may say 0 and mean "once more"
                    for (int tries = 0; tries < 1000; tries++) {
                        int n = in.read(into, offset, length);
                        if (n < 0) throw new Problem(Problem.What.OTHER, "The file ends at " + at + " instead of " + size);
                        at += n;
                        if (n > 0) {
                            broken = false;
                            return n;
                        }
                    }
                    throw new Problem(Problem.What.OTHER, "The server sends nothing");
                }

                @Override
                public void close() {
                    giveBack(c, broken);
                }
            };
        } catch (JSchException e) {
            giveBack(c, true);
            throw Problem.of(e);
        } catch (SftpException e) {
            // That it isn't there is an answer, too
            Problem why = why(e);
            giveBack(c, why.passing());
            throw why;
        }
    }

    @Override
    boolean alive() {
        return session.isConnected() && looking.isConnected();
    }

    @Override
    synchronized void probe() throws IOException {
        try {
            looking.realpath(".");
        } catch (SftpException e) {
            throw why(e);
        }
    }

    /** Files that are still open keep their own connection until they're closed */
    @Override
    void close() {
        session.disconnect();
        synchronized (spare) {
            closed = true;
        }
        for (Session s; (s = takeSpare()) != null; ) s.disconnect();
    }

    /** What the server identifies itself with has to be what's known of it */
    private static final class Identity implements HostKeyRepository {
        private final Server server;
        @Nullable String offered;

        Identity(Server server) {
            this.server = server;
        }

        @Override
        public int check(String host, byte[] key) {
            offered = Base64.encodeToString(key, Base64.NO_WRAP);
            return offered.equals(server.identity) ? OK : server.identity.isEmpty() ? NOT_INCLUDED : CHANGED;
        }

        /** So that the server offers the same kind again: it can have several */
        @NonNull
        @Override
        public HostKey[] getHostKey(String host, String type) {
            if (server.identity.isEmpty()) return new HostKey[0];
            try {
                HostKey k = new HostKey(host == null ? server.address : host, Base64.decode(server.identity, Base64.NO_WRAP));
                return type == null || type.equals(k.getType()) ? new HostKey[]{k} : new HostKey[0];
            } catch (JSchException e) {
                return new HostKey[0];
            }
        }

        @Override
        public HostKey[] getHostKey() {
            return getHostKey(null, null);
        }

        @Override
        public String getKnownHostsRepositoryID() {
            return "kinopen";
        }

        @Override
        public void add(HostKey key, UserInfo ui) { }

        @Override
        public void remove(String host, String type) { }

        @Override
        public void remove(String host, String type, byte[] key) { }
    }

    /**
     * Some servers ask for the password as if somebody sat there. They get it once, whichever way they ask: after a few wrong
     * ones many servers lock the phone out for a while
     */
    private static final class Answers implements UserInfo, UIKeyboardInteractive {
        private final Server server;
        private boolean told;

        Answers(Server server) {
            this.server = server;
        }

        private boolean once() {
            boolean first = !told && !server.password.isEmpty();
            told = true;
            return first;
        }

        @Nullable
        @Override
        public String[] promptKeyboardInteractive(String to, String name, String instruction, String[] prompt, boolean[] echo) {
            return prompt.length == 0 ? new String[0] : prompt.length == 1 && once() ? new String[]{server.password} : null;
        }

        @Override
        public String getPassphrase() {
            return server.passphrase;
        }

        @Override
        public String getPassword() {
            return server.password;
        }

        @Override
        public boolean promptPassword(String message) {
            return once();
        }

        @Override
        public boolean promptPassphrase(String message) {
            return !server.passphrase.isEmpty();
        }

        @Override
        public boolean promptYesNo(String message) {
            return false;
        }

        @Override
        public void showMessage(String message) { }
    }
}
