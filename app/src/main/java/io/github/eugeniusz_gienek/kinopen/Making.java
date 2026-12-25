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

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Previews for all the videos of a folder that have none, taken from the videos themselves. Only when somebody asks for it,
 * and one after the other: the server has an easy time, and whoever plays a video meanwhile has it for themselves. It goes on
 * while one looks at something else, until the app ends. What's done by then stays.
 */
final class Making {
    static final class Video {
        final Uri uri;
        final String name;
        /** Which video, and of which size and time: another version of it is worth another try */
        final String key;

        Video(Uri uri, String name, String key) {
            this.uri = uri;
            this.name = name;
            this.key = key;
        }
    }

    /** After that many in a row that couldn't be opened it's the server */
    private static final int ENOUGH = 3;
    private static final int LOOK_MS = 500;

    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "making");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // For the main thread
    private static final Map<Uri, Making> LAST = new HashMap<>();
    private static final Set<Runnable> LISTENERS = new HashSet<>();
    /** It's no use to offer these again until the app has ended, or until somebody says so */
    private static final Set<String> TRIED = ConcurrentHashMap.newKeySet();

    final int all;
    volatile int done;
    private volatile boolean stop;
    // For the main thread
    private boolean over, costs;
    /** The ones it didn't work with, and why, if there's more to say than that they can't be read */
    private final Map<Video, String> failed = new LinkedHashMap<>();

    private Making(int all) {
        this.all = all;
    }

    // ---- On the main thread

    /** The last one for this folder, whether it's still at it or not */
    @Nullable
    static Making in(Uri folder) {
        return LAST.get(folder);
    }

    static void listen(Runnable to, boolean on) {
        if (on) LISTENERS.add(to);
        else LISTENERS.remove(to);
    }

    static Making start(Context context, Uri folder, String origin, List<Video> of) {
        Context app = context.getApplicationContext();
        List<Video> todo = new ArrayList<>(of);
        Making m = new Making(todo.size());
        LAST.put(folder, m);
        ONE.execute(() -> m.make(app, origin, todo));
        tell();
        return m;
    }

    boolean running() {
        return !over;
    }

    /** The phone isn't in a Wi-Fi anymore. Nobody wants to pay for previews */
    boolean costs() {
        return costs;
    }

    void stop() {
        stop = true;
        over = true;
        tell();
    }

    Map<Video, String> failed() {
        return failed;
    }

    /** Somebody has seen what didn't work */
    static void seen(Uri folder) {
        LAST.remove(folder);
        tell();
    }

    /** Also from other threads */
    static boolean tried(String origin, String key) {
        return TRIED.contains(origin + key);
    }

    private static void tell() {
        for (Runnable r : new ArrayList<>(LISTENERS)) r.run();
    }

    // ---- And not there

    private void make(Context app, String origin, List<Video> todo) {
        List<String> away = new ArrayList<>();
        long begin = SystemClock.elapsedRealtime();
        boolean money = false;
        for (Video v : todo) {
            while (!stop && PlayerService.busy()) SystemClock.sleep(LOOK_MS);
            if (stop || (money = metered(app, v.uri))) break;
            String why = null;
            boolean good = false;
            try {
                good = Previews.fromVideo(app, origin, v.uri);
                away.clear();
            } catch (FileNotFoundException e) {
                why = e.getMessage();
                away.add(origin + v.key);
            }
            TRIED.add(origin + v.key);
            done++;
            boolean fine = good;
            String says = why;
            MAIN.post(() -> {
                if (!fine) failed.put(v, says);
                tell();
            });
            if (away.size() < ENOUGH) continue;
            // They can't do anything for it
            away.forEach(TRIED::remove);
            break;
        }
        boolean paid = money;
        Log.i("Kinopen", "Previews: " + done + " in " + (SystemClock.elapsedRealtime() - begin) + " ms");
        MAIN.post(() -> {
            over = true;
            costs = paid;
            tell();
        });
    }

    /** The add-on knows it without asking the server */
    private static boolean metered(Context app, Uri video) {
        try (Cursor c = app.getContentResolver().query(video, null, null, null, null)) {
            return c != null && c.getExtras().getBoolean(Contract.METERED);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** They may be tried once more */
    static void again(String origin, Iterable<Video> these) {
        for (Video v : these) TRIED.remove(origin + v.key);
    }
}
