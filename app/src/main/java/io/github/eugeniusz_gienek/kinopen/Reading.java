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

import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.TransferListener;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Where the player gets the content of a video from. Those from the network come out of the add-on as open files. They stay
 * open while the player jumps back and forth, because opening one again means going to the server again.
 */
@OptIn(markerClass = UnstableApi.class)
final class Reading implements DataSource {
    static DataSource.Factory from(Context context) {
        Context app = context.getApplicationContext();
        DataSource.Factory others = new DefaultDataSource.Factory(app);
        return () -> new Reading(others.createDataSource(), new Network(app, null));
    }

    /**
     * For somebody who reads the video that's playing now a second time. The add-on reads ahead from where an open file was
     * read last, so one for two places at once would be slow for both: this one gets its own
     */
    static DataSource.Factory beside(Context context, String who) {
        Context app = context.getApplicationContext();
        DataSource.Factory others = new DefaultDataSource.Factory(app);
        return () -> new Reading(others.createDataSource(), new Network(app, who));
    }

    private final DataSource here, network;
    @Nullable private DataSource now;

    private Reading(DataSource here, DataSource network) {
        this.here = here;
        this.network = network;
    }

    @Override
    public void addTransferListener(@NonNull TransferListener listener) {
        here.addTransferListener(listener);
        network.addTransferListener(listener);
    }

    @Override
    public long open(@NonNull DataSpec what) throws IOException {
        now = Contract.isFile(what.uri) ? network : here;
        return now.open(what);
    }

    @Override
    public int read(@NonNull byte[] to, int offset, int length) throws IOException {
        if (now == null) throw new IOException("Not open");
        return now.read(to, offset, length);
    }

    @Nullable
    @Override
    public Uri getUri() {
        return now == null ? null : now.getUri();
    }

    @Override
    public void close() throws IOException {
        if (now != null) now.close();
        now = null;
    }

    // ---- The open files

    private static final class Held {
        /** Keeps the add-on going */
        final ContentProviderClient addon;
        final ParcelFileDescriptor file;
        int users;

        Held(ContentProviderClient addon, ParcelFileDescriptor file) {
            this.addon = addon;
            this.file = file;
        }
    }

    private static final int REST_MS = 5000;
    /** By what's open, and who it's for if it isn't the player */
    private static final Map<Uri, Held> HELD = new HashMap<>();

    /** Why the last video from the network couldn't be opened, in words for whoever wants to watch it. Null: it could */
    @Nullable static volatile String why;

    private static void fits(Context context) throws FileNotFoundException {
        if (Addon.otherVersion(context)) throw new FileNotFoundException(Addon.says(context));
    }

    private static Held take(ContentResolver from, Uri uri, Uri key) throws FileNotFoundException {
        synchronized (HELD) {
            Held h = HELD.get(key);
            if (h != null) {
                h.users++;
                return h;
            }
        }
        // "Unstable": if the add-on ends, that's an error here and not the end of Kinopen, too
        ContentProviderClient addon = from.acquireUnstableContentProviderClient(uri);
        if (addon == null) throw new FileNotFoundException("There's no add-on");
        ParcelFileDescriptor f;
        try {
            // Can take a while, and others mustn't wait for it
            f = addon.openFile(uri, "r");
        } catch (RemoteException | FileNotFoundException | RuntimeException e) {
            addon.close();
            if (e instanceof FileNotFoundException) throw (FileNotFoundException) e;
            throw (FileNotFoundException) new FileNotFoundException(e.getMessage()).initCause(e);
        }
        if (f == null) {
            addon.close();
            throw new FileNotFoundException(uri.getLastPathSegment());
        }
        synchronized (HELD) {
            Held h = HELD.get(key), mine = new Held(addon, f);
            if (h == null) HELD.put(key, h = mine);
            else shut(mine);
            h.users++;
            return h;
        }
    }

    private static void leave(Uri key, Held h, boolean broken) {
        synchronized (HELD) {
            h.users--;
            // The next one gets a new one
            if (broken && HELD.get(key) == h) HELD.remove(key);
            if (h.users == 0 && HELD.get(key) != h) shut(h);
            if (h.users > 0 || HELD.get(key) != h) return;
        }
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            synchronized (HELD) {
                if (h.users > 0 || HELD.get(key) != h) return;
                HELD.remove(key);
                shut(h);
            }
        }, REST_MS);
    }

    private static void shut(Held h) {
        // Not on the main thread: at the other end somebody says goodbye to a server
        new Thread(() -> {
            try {
                h.file.close();
            } catch (IOException ignored) {
                // Then it is closed
            }
            h.addon.close();
        }, "shut").start();
    }

    private static final class Network extends BaseDataSource {
        private final Context app;
        /** Null: the player */
        @Nullable private final String who;
        @Nullable private Held held;
        @Nullable private Uri uri, key;
        private long at, left;
        private boolean broken;

        Network(Context app, @Nullable String who) {
            super(true);
            this.app = app;
            this.who = who;
        }

        @Override
        public long open(@NonNull DataSpec what) throws IOException {
            uri = what.uri;
            key = who == null ? uri : uri.buildUpon().fragment(who).build();
            broken = false;
            transferInitializing(what);
            try {
                fits(app);
                held = take(app.getContentResolver(), uri, key);
                if (who == null) why = null;
            } catch (FileNotFoundException e) {
                if (who == null) why = e.getMessage();
                // The add-on has tried more than once already. As this kind of error the player doesn't start all over again
                throw e;
            }
            long size = held.file.getStatSize();
            if (what.position > size) throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
            at = what.position;
            left = what.length == C.LENGTH_UNSET ? size - at : Math.min(what.length, size - at);
            transferStarted(what);
            return left;
        }

        @Override
        public int read(@NonNull byte[] to, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (left == 0) return C.RESULT_END_OF_INPUT;
            if (held == null) throw new IOException("Not open");
            try {
                int n = Os.pread(held.file.getFileDescriptor(), to, offset, (int) Math.min(length, left), at);
                if (n <= 0) throw new ErrnoException("pread", OsConstants.EIO);
                at += n;
                left -= n;
                bytesTransferred(n);
                return n;
            } catch (ErrnoException e) {
                if (e.errno == OsConstants.EINTR) throw new InterruptedIOException();
                broken = true;
                throw new DataSourceException(e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED);
            }
        }

        @Nullable
        @Override
        public Uri getUri() {
            return uri;
        }

        @Override
        public void close() {
            if (held != null && key != null) {
                leave(key, held, broken);
                transferEnded();
            }
            held = null;
            uri = key = null;
        }
    }

    /** A small file from a server, all of it at once. Not on the main thread */
    static byte[] whole(Context context, Uri uri, long most) throws IOException {
        fits(context);
        // As above: an add-on that ends mustn't end Kinopen, too
        try (ContentProviderClient addon = context.getContentResolver().acquireUnstableContentProviderClient(uri)) {
            ParcelFileDescriptor f = addon == null ? null : addon.openFile(uri, "r");
            if (f == null) throw new FileNotFoundException("There's no add-on");
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            try (ParcelFileDescriptor file = f; InputStream in = new FileInputStream(file.getFileDescriptor())) {
                if (file.getStatSize() > most) throw new IOException("Too big");
                byte[] b = new byte[64 << 10];
                for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            }
            return all.toByteArray();
        } catch (RemoteException e) {
            throw new IOException(e);
        }
    }
}
