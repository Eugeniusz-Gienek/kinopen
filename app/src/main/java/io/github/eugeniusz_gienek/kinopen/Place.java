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

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.system.ErrnoException;
import android.system.Os;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where a video is: on the phone, on a card, or on which server.
 *
 * Other apps hand it over with an address that only works this one time, although it's just a file on the phone in most
 * cases. So Kinopen looks for that file: otherwise nobody could come back to the video later, or tell which one it was.
 */
final class Place {
    /** That long a video waits for it before it starts. Whatever is found later is still good for the list of the last ones */
    private static final long WAIT_MS = 800;
    private static final ExecutorService LOOKERS = Later.pool("place", 2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** By the address from the other app */
    private static final Map<Uri, Uri> FILES = new ConcurrentHashMap<>();
    /** What the servers are called, by their ids */
    private static final Map<String, String> SERVERS = new ConcurrentHashMap<>();
    private static final Set<Uri> TRIED = Collections.synchronizedSet(new HashSet<>());
    /** The same file by another way, which only Android itself can go */
    private static final Pattern INSIDE = Pattern.compile("/(?:data/media|mnt/(?:user|pass_through|installer|androidwritable|runtime)/[^/]+/emulated)/(\\d+)/(.*)"),
            CARD = Pattern.compile("/mnt/(?:media_rw|(?:user|pass_through|installer|androidwritable|runtime)/[^/]+)/([0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}|[0-9A-Fa-f-]{16,})/(.*)");

    private Place() { }

    // ---- Its file

    /** From another app: not a file already, and not from a server */
    private static boolean isForeign(Uri uri) {
        return ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()) && !Contract.isOurs(uri);
    }

    /** Another app may have to get it from the internet first. Not on the main thread */
    static boolean isCloud(Context context, Uri uri) {
        String authority = String.valueOf(uri.getAuthority());
        return isForeign(uri) && !authority.startsWith("com.android.") && DocumentsContract.isDocumentUri(context, uri);
    }

    /** To play it, and to come back to it. Not on the main thread: that can take a moment */
    static Uri real(Context context, Uri uri) {
        if (!isForeign(uri)) return uri;
        Context app = context.getApplicationContext();
        Future<Uri> f = LOOKERS.submit(() -> look(app, uri));
        try {
            Uri file = f.get(WAIT_MS, TimeUnit.MILLISECONDS);
            // Without the permission for the videos on the phone only the other address works
            return file != null && file.getPath() != null && new File(file.getPath()).canRead() ? file : uri;
        } catch (TimeoutException | ExecutionException e) {
            Now.INSTANCE.later("where it is takes too long: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return uri;
    }

    /** What to remember it by */
    static Uri home(Uri uri) {
        Uri file = FILES.get(uri);
        return file == null ? uri : file;
    }

    /** Those from before Kinopen looked for the files */
    static void heal(Context context, List<Recent.Video> all) {
        Context app = context.getApplicationContext();
        for (Recent.Video v : all) if (isForeign(v.uri) && TRIED.add(v.uri)) LOOKERS.execute(() -> look(app, v.uri));
    }

    @Nullable
    private static Uri look(Context app, Uri uri) {
        Uri known = FILES.get(uri);
        if (known != null) {
            MAIN.post(() -> Recent.moved(app, uri, known));
            return known;
        }
        File f = null;
        try {
            f = find(app, uri);
        } catch (IOException | ErrnoException | RuntimeException e) {
            Now.INSTANCE.later("no file behind it: " + e);
        }
        // If Kinopen may read the videos on the phone and still can't read this one, there's no way back to it
        if (f == null || !f.canRead() && (Access.now(app) == Access.ALL || !isShared(app, f))) return null;
        Uri file = Uri.fromFile(f);
        FILES.put(uri, file);
        MAIN.post(() -> Recent.moved(app, uri, file));
        return file;
    }

    /** On the phone or on a card, where everybody's files are */
    static boolean isShared(Context context, File f) {
        for (File root : Folders.roots(context)) if (f.getPath().startsWith(root.getPath() + "/") && !f.getPath().startsWith(root.getPath() + "/Android/")) return true;
        return false;
    }

    @Nullable
    private static File find(Context app, Uri uri) throws IOException, ErrnoException {
        String authority = String.valueOf(uri.getAuthority());
        if (authority.equals("com.android.externalstorage.documents")) return document(app, DocumentsContract.getDocumentId(uri));
        if (authority.equals(MediaStore.AUTHORITY)) {
            try (Cursor c = app.getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
                String path = c != null && c.moveToFirst() ? c.getString(0) : null;
                return path == null || path.contains("/.transforms/") ? null : new File(path);
            }
        }
        // Clouds would have to get all of it first
        if (DocumentsContract.isDocumentUri(app, uri) && !authority.startsWith("com.android.providers.")) return null;
        try (ParcelFileDescriptor f = app.getContentResolver().openFileDescriptor(uri, "r")) {
            if (f == null) return null;
            File is = usual(Os.readlink("/proc/self/fd/" + f.getFd()));
            return is != null && (!is.canRead() || is.length() == f.getStatSize()) ? is : null;
        }
    }

    /** "primary:Movies/film.mkv", "1234-ABCD:film.mkv" */
    @Nullable
    static File document(Context context, String id) {
        int at = id.indexOf(':');
        if (at < 0) return null;
        String on = id.substring(0, at), path = id.substring(at + 1);
        File root = null;
        if (on.equals("primary")) root = Environment.getExternalStorageDirectory();
        else for (File r : Folders.roots(context)) if (r.getName().equalsIgnoreCase(on)) root = r;
        return root == null ? null : path.isEmpty() ? root : new File(root, path);
    }

    /** As apps can open it. Null: that's no file, or not one for others */
    @Nullable
    static File usual(String path) {
        Matcher m = INSIDE.matcher(path);
        if (m.matches()) return new File("/storage/emulated/" + m.group(1) + "/" + m.group(2));
        m = CARD.matcher(path);
        if (m.matches()) return new File("/storage/" + m.group(1) + "/" + m.group(2));
        return path.startsWith("/storage/") ? new File(path) : null;
    }

    // ---- In words

    /** "Phone · Movies/Kinopen", "Basement · Films". Right there if it's known, and otherwise a moment later */
    static void tell(Context context, Uri uri, Consumer<String> then) {
        if (!Contract.isFile(uri) || Contract.isLink(uri) || SERVERS.containsKey(Contract.id(uri))) {
            then.accept(says(context, uri));
            return;
        }
        LOOKERS.execute(() -> {
            servers(context.getApplicationContext());
            MAIN.post(() -> then.accept(says(context, uri)));
        });
    }

    private static void servers(Context app) {
        Map<String, String> now = new HashMap<>();
        try (Cursor c = app.getContentResolver().query(Contract.servers(), null, null, null, null)) {
            while (c != null && c.moveToNext()) now.put(c.getString(c.getColumnIndexOrThrow(Contract.ID)), c.getString(c.getColumnIndexOrThrow(Contract.NAME)));
        } catch (RuntimeException e) {
            Now.INSTANCE.later("no names for the servers: " + e);
        }
        SERVERS.putAll(now);
    }

    /** The page with the servers knows it, too, and it can have changed */
    static void isCalled(String id, String name) {
        SERVERS.put(id, name);
    }

    private static String says(Context context, Uri uri) {
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme()) && uri.getPath() != null) return folder(context, new File(uri.getPath()).getParentFile());
        if (Contract.isLink(uri)) {
            // Only who it's from: the rest can have a password in it
            String host = Uri.parse(Contract.address(uri)).getHost();
            return context.getString(R.string.network_from) + (host == null || host.equals("127.0.0.1") || host.equals("localhost") ? "" : " · " + host);
        }
        if (Contract.isFile(uri)) {
            String server = SERVERS.get(Contract.id(uri)), path = Contract.path(uri);
            int at = path.lastIndexOf('/');
            return (server == null ? context.getString(R.string.network_from) : server) + (at <= 0 ? "" : " · " + path.substring(0, at));
        }
        Uri file = home(uri);
        if (!file.equals(uri)) return says(context, file);
        PackageManager apps = context.getPackageManager();
        ProviderInfo from = uri.getAuthority() == null ? null : apps.resolveContentProvider(uri.getAuthority(), 0);
        return from == null ? "" : context.getString(R.string.from_app, from.applicationInfo.loadLabel(apps));
    }

    static String folder(Context context, @Nullable File folder) {
        String path = folder == null ? "" : folder.getPath();
        for (File root : Folders.roots(context)) {
            if (path.equals(root.getPath())) return name(context, root);
            if (path.startsWith(root.getPath() + "/")) return name(context, root) + " · " + path.substring(root.getPath().length() + 1);
        }
        return context.getString(R.string.phone_name);
    }

    /** Android's own name for the phone's storage is a very long one */
    static String name(@NonNull Context context, File root) {
        return root.equals(Environment.getExternalStorageDirectory()) ? context.getString(R.string.phone_name) : Folders.name(context, root);
    }
}
