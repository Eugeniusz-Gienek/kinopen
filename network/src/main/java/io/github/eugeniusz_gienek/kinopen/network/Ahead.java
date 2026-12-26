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

import android.util.Log;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads on while somebody watches, so that the next part is there before it's needed, and gets over a connection that
 * breaks. At first it reads nothing ahead: whoever wants to know just what kind of video it is doesn't need the rest.
 */
final class Ahead implements AutoCloseable {
    interface Opener {
        Connection.Source open() throws IOException;

        /** It broke: the next open has to start from the beginning */
        void broken();

        /** The file isn't needed anymore */
        void closed();
    }

    static final int BLOCK = 256 << 10;
    /** In blocks: 16 MB before and 2 MB after where it's read */
    private static final int MOST = 64, BEHIND = 8, LEAST = 0;
    private static final int TRIES = 5, PATIENCE_MS = 45_000;

    private final Opener opener;
    private final long size;
    private final Map<Long, byte[]> blocks = new HashMap<>();
    private long wanted;
    private int far = LEAST;
    private boolean closed;
    /** Fewer while somebody waits for an answer */
    private volatile int tries = TRIES;
    @Nullable private IOException failed;
    /** Only for the one who fetches */
    @Nullable private Connection.Source source;

    Ahead(Opener opener) throws IOException {
        this.opener = opener;
        source = opener.open();
        size = source.size();
        Thread t = new Thread(this::fetch, "ahead");
        t.setDaemon(true);
        t.start();
    }

    long size() {
        return size;
    }

    /** Everybody needs the beginning first, and only then some servers say that one may not read it */
    void check() throws IOException {
        tries = 2;
        if (size > 0) block(0);
        tries = TRIES;
    }

    /** As much as wanted, or less at the end of the file */
    int read(long at, int length, byte[] into) throws IOException {
        int done = 0, most = (int) Math.max(0, Math.min(length, size - at));
        while (done < most) {
            long block = (at + done) / BLOCK;
            byte[] b = block(block);
            int from = (int) ((at + done) % BLOCK), n = Math.min(most - done, b.length - from);
            if (n <= 0) throw new IOException("The file has changed");
            System.arraycopy(b, from, into, done, n);
            done += n;
        }
        return done;
    }

    private synchronized byte[] block(long number) throws IOException {
        if (number != wanted) {
            // On and on: it's being watched. Somewhere else: maybe just a look
            far = number == wanted + 1 ? Math.min(MOST, Math.max(1, far * 2)) : number > wanted && number <= wanted + BEHIND ? far : LEAST;
            wanted = number;
            failed = null;
            notifyAll();
        }
        long until = System.nanoTime() + PATIENCE_MS * 1_000_000L;
        while (true) {
            byte[] b = blocks.get(number);
            if (b != null) return b;
            if (closed) throw new IOException("Closed");
            if (failed != null) {
                IOException e = failed;
                // The next one who asks gets a new try
                failed = null;
                notifyAll();
                throw e;
            }
            long left = (until - System.nanoTime()) / 1_000_000;
            if (left <= 0) throw new IOException("The server takes too long");
            try {
                wait(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted");
            }
        }
    }

    @Override
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            blocks.clear();
            notifyAll();
        }
        opener.closed();
    }

    /** What to fetch next, or -1: that's all for now */
    private synchronized long next() throws InterruptedException {
        while (!closed) {
            blocks.keySet().removeIf(n -> n < wanted - BEHIND || n > wanted + MOST);
            if (failed == null) for (long n = wanted; n <= wanted + far && n * BLOCK < size; n++) if (!blocks.containsKey(n)) return n;
            wait();
        }
        return -1;
    }

    private void fetch() {
        try {
            for (long n; (n = next()) >= 0; ) {
                byte[] b = new byte[(int) Math.min(BLOCK, size - n * BLOCK)];
                IOException why = fill(n * BLOCK, b);
                synchronized (this) {
                    if (why == null) blocks.put(n, b);
                    else failed = why;
                    notifyAll();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (source != null) source.close();
        }
    }

    /** Null: it's there */
    @Nullable
    private IOException fill(long at, byte[] b) throws InterruptedException {
        IOException last = null;
        for (int n = 0; n < tries; n++) {
            synchronized (this) {
                if (closed) return new IOException("Closed");
            }
            try {
                if (source == null) source = opener.open();
                for (int done = 0; done < b.length; ) {
                    int got = source.read(at + done, b, done, b.length - done);
                    if (got < 0) throw new IOException("The file has become shorter");
                    done += got;
                }
                return null;
            } catch (IOException | RuntimeException e) {
                last = Problem.of(e);
                Log.w("KinopenNetwork", "at " + at + ", try " + (n + 1) + ": " + e);
                if (source != null) source.close();
                source = null;
                if (!((Problem) last).passing()) return last;
                opener.broken();
                // A moment longer each time: the Wi-Fi may be on its way back
                Thread.sleep(500L << n);
            }
        }
        return last;
    }
}
