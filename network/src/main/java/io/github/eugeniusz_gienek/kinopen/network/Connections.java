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

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** The connections that are open. One for each server, for as long as somebody needs it and a little longer */
final class Connections {
    /**
     * The phone sleeps, changes the Wi-Fi or stops an app that isn't looked at, and nobody tells the connection. After a short
     * while without use it's asked if it's still there, and after a longer one there's a new one
     */
    private static final int REST_S = 30, ASK_MS = 3000, ANSWER_MS = 2500;
    private static final Map<String, One> ALL = new HashMap<>();
    private static final ScheduledExecutorService LATER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "connections");
        t.setDaemon(true);
        return t;
    });

    private static final ExecutorService ASKING = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "asking");
        t.setDaemon(true);
        return t;
    });

    private Connections() { }

    private static final class One {
        private Connection now;
        private int users;
        /** Also counts while the phone sleeps */
        private long used;

        /** Waits for others who are connecting to the same server */
        synchronized Connection get(Server s) throws IOException {
            long idle = users > 1 ? 0 : SystemClock.elapsedRealtime() - used;
            if (now != null && (!now.alive() || idle > REST_S * 1000L || idle > ASK_MS && !answers(now))) drop();
            if (now == null) now = Connection.to(s);
            used = SystemClock.elapsedRealtime();
            return now;
        }

        private static boolean answers(Connection c) {
            Future<Boolean> asked = ASKING.submit(() -> {
                c.probe();
                return true;
            });
            try {
                return asked.get(ANSWER_MS, TimeUnit.MILLISECONDS);
            } catch (ExecutionException | TimeoutException e) {
                return false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        /** Closing can take long, too, when there's nobody at the other end */
        synchronized void drop() {
            if (now != null) ASKING.execute(now::close);
            now = null;
        }

        /** Not if somebody else has made a new one by now */
        synchronized void drop(Connection broken) {
            if (now == broken) drop();
        }

        synchronized void use(int more) {
            users += more;
            if (more < 0) used = SystemClock.elapsedRealtime();
            if (users == 0) LATER.schedule(this::rest, REST_S, TimeUnit.SECONDS);
        }

        private synchronized void rest() {
            if (users == 0 && SystemClock.elapsedRealtime() - used >= REST_S * 900L) drop();
        }
    }

    private static One one(String id) {
        synchronized (ALL) {
            return ALL.computeIfAbsent(id, n -> new One());
        }
    }

    /** After a change of the server's settings */
    static void forget(String id) {
        One o;
        synchronized (ALL) {
            o = ALL.remove(id);
        }
        if (o != null) o.drop();
    }

    static final class Folder {
        final List<Connection.Entry> entries;
        @Nullable final String place;

        Folder(Connection c, String path) throws IOException {
            entries = c.list(path);
            place = c.place(path);
        }
    }

    static Folder list(Server s, String path) throws IOException {
        One o = one(s.id);
        o.use(1);
        try {
            Connection first = null;
            try {
                first = o.get(s);
                return new Folder(first, path);
            } catch (IOException | RuntimeException e) {
                // It may have been cut while nobody looked. Somebody else can have made a new one by now, and that one stays
                Problem p = Problem.of(e);
                if (!p.passing()) throw p;
                if (first != null) o.drop(first);
                return new Folder(o.get(s), path);
            }
        } catch (RuntimeException e) {
            throw Problem.of(e);
        } finally {
            o.use(-1);
        }
    }

    /** Has to be closed */
    static Ahead open(Server s, String path) throws IOException {
        One o = one(s.id);
        Ahead.Opener opener = new Ahead.Opener() {
            private Connection mine;

            @Override
            public Connection.Source open() throws IOException {
                mine = o.get(s);
                return mine.open(path);
            }

            @Override
            public void broken() {
                if (mine != null) o.drop(mine);
            }

            @Override
            public void closed() {
                o.use(-1);
            }
        };
        o.use(1);
        Ahead a;
        try {
            try {
                a = new Ahead(opener);
            } catch (IOException | RuntimeException e) {
                Problem p = Problem.of(e);
                if (!p.passing()) throw p;
                opener.broken();
                a = new Ahead(opener);
            }
        } catch (IOException | RuntimeException e) {
            o.use(-1);
            throw Problem.of(e);
        }
        try {
            a.check();
        } catch (IOException e) {
            a.close();
            throw Problem.of(e);
        }
        return a;
    }
}
