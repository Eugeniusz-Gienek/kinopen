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

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ProxyFileDescriptorCallback;
import android.os.storage.StorageManager;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Log;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Match;
import io.github.eugeniusz_gienek.kinopen.common.Language;

import org.json.JSONException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** What Kinopen sees of the servers. Only Kinopen: the permission for it goes to apps with the same signature alone */
public class Shares extends ContentProvider {
    @Override
    public boolean onCreate() {
        return true;
    }

    @NonNull
    private Context app() {
        Context c = getContext();
        if (c == null) throw new IllegalStateException();
        return c;
    }

    /** The parts after "folder" or "file" and the server */
    private static String path(Uri uri) {
        List<String> all = uri.getPathSegments();
        StringBuilder b = new StringBuilder();
        boolean top = Contract.isFromTop(uri);
        for (String s : all.subList(Math.min(2, all.size()), all.size())) {
            // They're names, and nothing else
            if (s.contains("/") || s.equals("..") || s.equals(".")) throw new IllegalArgumentException();
            b.append(b.length() == 0 ? "" : "/").append(s);
        }
        return top ? "/" + b : b.toString();
    }

    private boolean metered() {
        ConnectivityManager m = app().getSystemService(ConnectivityManager.class);
        return m != null && m.isActiveNetworkMetered();
    }

    @Nullable
    private Server server(Uri uri) {
        return Contract.isLink(uri) ? Server.link(Contract.address(uri)) : Servers.one(app(), Contract.id(uri));
    }

    @Nullable
    @Override
    public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection, @Nullable String[] args, @Nullable String order) {
        if (Contract.isServers(uri)) {
            MatrixCursor c = new MatrixCursor(new String[]{Contract.ID, Contract.NAME, Contract.ABOUT, Contract.ORIGIN});
            for (Server s : Servers.all(app())) c.addRow(new Object[]{s.id, s.title(), s.about(), s.origin()});
            return c;
        }
        if (Contract.isFile(uri) && !isKinopen(getCallingPackage())) return forOthers(uri);
        if (Contract.isFile(uri)) {
            Server of = server(uri);
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, Contract.ORIGIN});
            // Nothing is kept about a link: the next one to the same video can be another
            c.addRow(new Object[]{uri.getLastPathSegment(), of == null || Contract.isLink(uri) ? null : of.origin()});
            Bundle more = new Bundle();
            more.putBoolean(Contract.METERED, metered());
            c.setExtras(more);
            return c;
        }
        if (!Contract.isFolder(uri)) return null;
        MatrixCursor c = new MatrixCursor(new String[]{Contract.NAME, Contract.IS_FOLDER, Contract.SIZE, Contract.CHANGED});
        Bundle more = new Bundle();
        more.putBoolean(Contract.METERED, metered());
        Server s = server(uri);
        long begin = System.nanoTime();
        try {
            fits();
            if (s == null) throw new Problem(Problem.What.GONE, null);
            more.putString(Contract.ORIGIN, s.origin());
            more.putString(Contract.TOP_NAME, Server.SMB.equals(s.kind) ? app().getString(R.string.all_shares) : "/");
            // Also if it isn't there anymore: that's when one wants to get away from it
            more.putString(Contract.PLACE, Contract.isFromTop(uri) ? path(uri) : Contract.isServer(uri) ? s.start() : null);
            Connections.Folder f = Connections.list(s, path(uri));
            more.putString(Contract.PLACE, f.place);
            for (Connection.Entry e : f.entries) c.addRow(new Object[]{e.name, e.folder ? 1 : 0, e.size, e.changed});
        } catch (IOException e) {
            Problem p = Problem.of(e);
            Log.w("KinopenNetwork", "Can't list " + uri.getPathSegments().size() + " levels down: " + p, e);
            more.putString(Contract.PROBLEM, p.words(app()));
        }
        long ms = (System.nanoTime() - begin) / 1_000_000;
        if (ms > 3000) Log.w("KinopenNetwork", "It took " + ms + " ms to list a folder over " + (s == null ? "nothing" : s.kind));
        c.setExtras(more);
        return c;
    }

    /** A Kinopen from before 1.3.1 doesn't look at that itself, but it shows what's said here */
    private void fits() throws Problem {
        if (!Match.now(app()).fits()) throw new Problem(Problem.What.OTHER_VERSION, null);
    }

    private static boolean isKinopen(@Nullable String who) {
        return Contract.KINOPEN.equals(who) || Contract.ADDON.equals(who);
    }

    /** An app that somebody has shared this one with. Its name and its size are all it has to know */
    private Cursor forOthers(Uri uri) {
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        Long size = null;
        Server s = server(uri);
        if (s != null) try (Ahead f = Connections.open(s, path(uri))) {
            size = f.size();
        } catch (IOException e) {
            Log.w("KinopenNetwork", "No size: " + e);
        }
        c.addRow(new Object[]{uri.getLastPathSegment(), size});
        return c;
    }

    @NonNull
    @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        if (!Contract.isFile(uri) || !mode.equals("r")) throw new FileNotFoundException();
        Server s = server(uri);
        if (s == null) throw new FileNotFoundException();
        HandlerThread thread = null;
        Ahead file = null;
        try {
            if (isKinopen(getCallingPackage())) fits();
            file = Connections.open(s, path(uri));
            thread = new HandlerThread("file");
            thread.start();
            ParcelFileDescriptor f = app().getSystemService(StorageManager.class)
                    .openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, new File(file, thread), new Handler(thread.getLooper()));
            wifi(1);
            return f;
        } catch (IOException e) {
            Log.w("KinopenNetwork", "Can't open: " + e, e);
            if (file != null) file.close();
            if (thread != null) thread.quitSafely();
            FileNotFoundException why = new FileNotFoundException(Problem.of(e).words(app()));
            why.initCause(e);
            throw why;
        }
    }

    private final class File extends ProxyFileDescriptorCallback {
        private final Ahead file;
        private final HandlerThread thread;

        File(Ahead file, HandlerThread thread) {
            this.file = file;
            this.thread = thread;
        }

        @Override
        public long onGetSize() {
            return file.size();
        }

        @Override
        public int onRead(long offset, int size, byte[] data) throws ErrnoException {
            try {
                return file.read(offset, size, data);
            } catch (IOException e) {
                Log.w("KinopenNetwork", "Can't read at " + offset + ": " + e);
                throw new ErrnoException("read", OsConstants.EIO);
            }
        }

        @Override
        public void onRelease() {
            file.close();
            thread.quitSafely();
            wifi(-1);
        }
    }

    // ---- The Wi-Fi mustn't doze off between two parts of a video

    private int open;
    @Nullable private WifiManager.WifiLock lock;

    private synchronized void wifi(int more) {
        open += more;
        if (lock == null) {
            WifiManager m = app().getApplicationContext().getSystemService(WifiManager.class);
            if (m == null) return;
            lock = m.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "kinopen:network");
            lock.setReferenceCounted(false);
        }
        if (open > 0) lock.acquire();
        else if (lock.isHeld()) lock.release();
    }

    // ---- What one can change from Kinopen. The rest is in the form, with the passwords

    @Override
    public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] args) {
        if (!Contract.isServer(uri)) throw new UnsupportedOperationException();
        try {
            if (server(uri) == null) return 0;
            Servers.remove(app(), Contract.id(uri));
            return 1;
        } catch (IOException e) {
            Log.w("KinopenNetwork", "Can't remove it", e);
            return 0;
        }
    }

    @Override
    public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection, @Nullable String[] args) {
        String starts = values == null ? null : values.getAsString(Contract.STARTS);
        if (!Contract.isServer(uri) || starts == null) throw new UnsupportedOperationException();
        Server s = server(uri);
        if (s == null || Server.DAV.equals(s.kind)) return 0;
        s.folder = Server.SMB.equals(s.kind) ? Server.join(starts, "") : Server.clean(starts);
        try {
            Servers.put(app(), s);
            return 1;
        } catch (IOException e) {
            Log.w("KinopenNetwork", "Can't change it", e);
            return 0;
        }
    }

    /** For Kinopen's backup, which seals it with a password. Android doesn't look at the permission for each call by itself */
    @Nullable
    @Override
    public Bundle call(@NonNull String method, @Nullable String arg, @Nullable Bundle extras) {
        app().enforceCallingOrSelfPermission(Contract.PERMISSION, null);
        Bundle b = new Bundle();
        try {
            if (method.equals(Contract.GIVE_ALL)) b.putString(Contract.ALL, Servers.save(app()));
            else if (method.equals(Contract.TAKE_ALL) && extras != null) b.putInt(Contract.COUNT, Servers.add(app(), extras.getString(Contract.ALL, "[]")));
            else if (method.equals(Contract.SPEAK)) Language.set(app(), arg == null ? Language.PHONE : arg);
            else return null;
        } catch (IOException | JSONException e) {
            // Not the message: it can have a piece of what's in there
            Log.w("KinopenNetwork", "No backup: " + e.getClass());
        }
        return b;
    }

    // ---- The rest isn't for this

    @Nullable
    @Override
    public String getType(@NonNull Uri uri) {
        if (!Contract.isFile(uri)) return null;
        String name = uri.getLastPathSegment(), end = name == null ? "" : name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(end);
        return type != null && (type.startsWith("video/") || type.startsWith("audio/")) ? type : "video/*";
    }

    @Nullable
    @Override
    public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) {
        throw new UnsupportedOperationException();
    }
}
