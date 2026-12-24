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

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** The connections that are open. One for each server, for as long as somebody needs it and a little longer */
final class Connections {
    private static final int REST_S = 60;
    private static final Map<String, One> ALL = new HashMap<>();
    private static final ScheduledExecutorService LATER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "connections");
        t.setDaemon(true);
        return t;
    });

    private Connections() { }

    private static final class One {
        private Connection now;
        private int users;
        private long used;

        /** Waits for others who are connecting to the same server */
        synchronized Connection get(Server s) throws IOException {
            if (now != null && !now.alive()) drop();
            if (now == null) now = Connection.to(s);
            return now;
        }

        synchronized void drop() {
            if (now != null) now.close();
            now = null;
        }

        /** Not if somebody else has made a new one by now */
        synchronized void drop(Connection broken) {
            if (now == broken) drop();
        }

        synchronized void use(int more) {
            users += more;
            used = System.nanoTime();
            if (users == 0) LATER.schedule(this::rest, REST_S, TimeUnit.SECONDS);
        }

        private synchronized void rest() {
            if (users == 0 && System.nanoTime() - used >= REST_S * 900_000_000L) drop();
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

    static List<Connection.Entry> list(Server s, String path) throws IOException {
        One o = one(s.id);
        o.use(1);
        try {
            try {
                return o.get(s).list(path);
            } catch (IOException | RuntimeException e) {
                // It may have been cut while nobody looked
                Problem p = Problem.of(e);
                if (!p.passing()) throw p;
                o.drop();
                return o.get(s).list(path);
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
        try {
            try {
                return new Ahead(opener);
            } catch (IOException | RuntimeException e) {
                Problem p = Problem.of(e);
                if (!p.passing()) throw p;
                opener.broken();
                return new Ahead(opener);
            }
        } catch (IOException | RuntimeException e) {
            o.use(-1);
            throw Problem.of(e);
        }
    }
}
