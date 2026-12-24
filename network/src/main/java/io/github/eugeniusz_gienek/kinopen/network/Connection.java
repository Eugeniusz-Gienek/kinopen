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

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.List;

/** To one server. Paths are relative to the server's folder, "" is that one. Not for the main thread */
abstract class Connection {
    static final int PATIENCE_MS = 15_000;

    static final class Entry {
        final String name;
        final boolean folder;
        final long size;
        /** In seconds */
        final long changed;

        Entry(String name, boolean folder, long size, long changed) {
            this.name = name;
            this.folder = folder;
            this.size = size;
            this.changed = changed;
        }
    }

    /** An open file. Always used by one thread at a time */
    interface Source {
        long size();

        /** At least one byte, or -1: that's the end */
        int read(long at, byte[] into, int offset, int length) throws IOException;

        void close();
    }

    static Connection to(Server s) throws IOException {
        switch (s.kind) {
            case Server.SMB: return new Smb(s);
            case Server.NFS: return new Nfs(s);
            case Server.DAV: return new Dav(s);
            case Server.LINK: return new Link(s);
            default: return new Sftp(s);
        }
    }

    /** A path is from where the server starts, or from its top if it begins with a "/" */
    abstract List<Entry> list(String path) throws IOException;

    /** The same from the top in any case. Null if there's nothing above where the server starts */
    @Nullable
    abstract String place(String path);

    abstract Source open(String path) throws IOException;

    /** As far as one can tell without asking the server */
    abstract boolean alive();

    /** Asks it something small. Fails or takes too long if the connection is gone, and nobody has noticed */
    abstract void probe() throws IOException;

    abstract void close();

    /** Not for others to see, by custom */
    static boolean hidden(String name) {
        return name.isEmpty() || name.startsWith(".");
    }
}
