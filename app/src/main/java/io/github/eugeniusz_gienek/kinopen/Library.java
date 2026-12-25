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

import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All videos on the phone, with their details. Only for those who switch it on: it takes a while, and it's only as new as
 * the last search. Which folders it looks into can be chosen (see Where). What's been read once is kept, so searching again only reads what's new or different. A search that was
 * cut off goes on when the app is there again.
 */
final class Library {
    @SuppressLint("StaticFieldLeak") // It's the application's
    private static Library one;

    static Library of(Context context) {
        if (one == null) one = new Library(context.getApplicationContext());
        return one;
    }

    private static final String PREFS = "library", SEARCHED = "searched", UNFINISHED = "unfinished", SEARCHED_WHERE = "searched_where";
    private static final int TELL_EVERY_MS = 300;

    private final Context app;
    private final Store store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Runnable> listeners = new HashSet<>();

    // For the main thread
    /** All that are known, also those in folders that aren't wanted now: they're there right away when that changes */
    private List<Folders.Item> found = Collections.emptyList();
    private List<Folders.Item> videos = Collections.emptyList();
    /** How many there are in a folder and all that's in it: of the known ones, and of those that are shown */
    private final Map<String, Integer> known = new HashMap<>(), chosen = new HashMap<>();
    private volatile Where where;
    /** Where the last whole search has been */
    private Where searched;
    private boolean loaded, loading;

    private volatile boolean searching, stop;
    private boolean again;
    private volatile int done, total;

    private Library(Context app) {
        this.app = app;
        store = new Store(app);
        where = Choices.where(app);
        searched = Where.load(prefs().getString(SEARCHED_WHERE, null));
    }

    private SharedPreferences prefs() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- On the main thread

    List<Folders.Item> videos() {
        return videos;
    }

    boolean searching() {
        return searching;
    }

    Where where() {
        return where;
    }

    /** The list follows right away. New folders have to be searched first, though */
    void where(Where now) {
        where = now;
        Choices.where(app, now);
        take(found);
        if (searching) {
            stop();
            search();
        }
        tell();
    }

    /** Is there any folder left to search? */
    boolean somewhere() {
        for (File root : Folders.roots(app)) if (where.enters(root.getPath())) return true;
        return false;
    }

    /** Were folders added since the last search? */
    boolean wider() {
        List<String> roots = new ArrayList<>();
        for (File root : Folders.roots(app)) roots.add(root.getPath());
        return where.wider(searched, roots);
    }

    /** Has the last whole search been everywhere in there? Then there's no more than what's known */
    boolean searched(File folder) {
        return searchedAt() > 0 && searched.of(folder.getPath()) == Where.ALL;
    }

    int known() {
        return found.size();
    }

    int known(File folder) {
        Integer n = known.get(folder.getPath());
        return n == null ? 0 : n;
    }

    int chosen(File folder) {
        Integer n = chosen.get(folder.getPath());
        return n == null ? 0 : n;
    }

    private void take(List<Folders.Item> all) {
        found = all;
        known.clear();
        chosen.clear();
        Map<String, Boolean> wanted = new HashMap<>();
        List<Folders.Item> now = new ArrayList<>();
        for (Folders.Item i : all) {
            String folder = i.file.getParent();
            boolean yes = wanted.computeIfAbsent(folder, where::has);
            if (yes) now.add(i);
            for (String p = folder; p != null; p = Where.parent(p)) {
                known.merge(p, 1, Integer::sum);
                if (yes) chosen.merge(p, 1, Integer::sum);
            }
        }
        videos = now;
    }

    /** Has it got as far as having something to show? */
    boolean loaded() {
        return loaded;
    }

    /** 0: still going through the folders */
    int total() {
        return total;
    }

    int done() {
        return done;
    }

    /** When everything was gone through for the last time, or 0 */
    long searchedAt() {
        return prefs().getLong(SEARCHED, 0);
    }

    void listen(Runnable listener, boolean on) {
        if (on) listeners.add(listener);
        else listeners.remove(listener);
    }

    private void tell() {
        for (Runnable r : new ArrayList<>(listeners)) r.run();
    }

    /** What's there from the last time, and on with a search that was cut off */
    void open() {
        if (loaded || loading) return;
        loading = true;
        new Thread(() -> {
            List<Folders.Item> all = store.all();
            main.post(() -> {
                take(all);
                loaded = true;
                loading = false;
                tell();
                if (prefs().getBoolean(UNFINISHED, false)) search();
            });
        }, "library").start();
    }

    void search() {
        if (Access.now(app) == Access.NONE) return;
        if (searching) {
            // Just being stopped: once more after that
            again = stop;
            return;
        }
        searching = true;
        stop = again = false;
        done = total = 0;
        prefs().edit().putBoolean(UNFINISHED, true).apply();
        new Thread(this::searchNow, "search").start();
        tell();
    }

    void stop() {
        stop = true;
        prefs().edit().putBoolean(UNFINISHED, false).apply();
    }

    /** Switched off: nothing stays */
    void remove() {
        stop();
        prefs().edit().clear().apply();
        searched = new Where();
        take(Collections.emptyList());
        new Thread(() -> store.keepOnly(Collections.emptySet(), null), "library").start();
        tell();
    }

    /** It's gone */
    void forget(Folders.Item video) {
        List<Folders.Item> left = new ArrayList<>(found);
        left.remove(video);
        take(left);
        new Thread(() -> store.remove(video.file.getPath()), "library").start();
        tell();
    }

    // ---- The search

    private void searchNow() {
        try {
            Where in = where;
            List<Folders.Item> there = there(in);
            Map<String, Folders.Item> before = new HashMap<>();
            for (Folders.Item i : store.all()) before.put(i.key(), i);
            Set<String> paths = new HashSet<>();
            done = 0;
            total = there.size();
            long told = 0;
            boolean saved = true;
            for (Folders.Item i : there) {
                // Not while somebody watches: the disk and the processor belong to the video
                while (PlayerService.watched && !stop) Thread.sleep(500);
                if (stop) break;
                paths.add(i.file.getPath());
                if (!before.containsKey(i.key())) {
                    Facts f = Facts.known(i.key());
                    if (f == null) f = Facts.read(app, i.uri());
                    Facts.remember(i.key(), f);
                    saved &= store.put(i, f);
                }
                done++;
                if (System.currentTimeMillis() - told < TELL_EVERY_MS) continue;
                told = System.currentTimeMillis();
                main.post(this::tell);
            }
            boolean all = !stop;
            if (all && saved) store.keepOnly(paths, in);
            // No space left on the phone: then it's only for as long as the app runs
            List<Folders.Item> now = saved ? store.all() : there;
            main.post(() -> {
                searching = false;
                // Switched off in the middle of it
                if (!Choices.on(app, Choices.LIBRARY)) {
                    remove();
                    return;
                }
                take(now);
                loaded = true;
                SharedPreferences.Editor e = prefs().edit().putBoolean(UNFINISHED, false);
                if (all) searched = in;
                if (all) e.putLong(SEARCHED, System.currentTimeMillis()).putString(SEARCHED_WHERE, in.save());
                e.apply();
                tell();
                if (again) search();
            });
        } catch (InterruptedException | RuntimeException e) {
            main.post(() -> {
                searching = false;
                tell();
            });
        }
    }

    /** Folder by folder: Android's own index may not have all of them */
    private List<Folders.Item> there(Where in) {
        List<Folders.Item> all = new ArrayList<>();
        ArrayDeque<File> folders = new ArrayDeque<>();
        List<File> roots = Folders.roots(app);
        for (File root : roots) if (in.enters(root.getPath())) folders.add(root);
        long told = 0;
        while (!folders.isEmpty() && !stop) {
            File folder = folders.poll();
            List<Folders.Item> videos = new ArrayList<>();
            boolean wanted = in.has(folder.getPath());
            for (Folders.Item i : Folders.within(folder, roots.contains(folder))) {
                if (i.list) continue;
                if (!i.folder) {
                    if (wanted && i.size > 0) videos.add(i);
                } else if (in.enters(i.file.getPath())) folders.add(i.file);
            }
            Folders.announce(app, videos);
            all.addAll(videos);
            done = all.size();
            if (System.currentTimeMillis() - told < TELL_EVERY_MS) continue;
            told = System.currentTimeMillis();
            main.post(this::tell);
        }
        return all;
    }

    // ---- Where it's kept

    private static final class Store extends SQLiteOpenHelper {
        /** Another number when the details would come out differently: they're all read again then */
        private static final int VERSION = 1;

        Store(Context context) {
            super(context, "library.db", null, VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE videos (path TEXT PRIMARY KEY, size INTEGER, changed INTEGER, facts TEXT)");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int from, int to) {
            db.execSQL("DROP TABLE IF EXISTS videos");
            onCreate(db);
        }

        /** Their details are known afterwards */
        synchronized List<Folders.Item> all() {
            List<Folders.Item> all = new ArrayList<>();
            try (Cursor c = getReadableDatabase().query("videos", new String[]{"path", "size", "changed", "facts"}, null, null, null, null, null)) {
                while (c.moveToNext()) {
                    Folders.Item i = Folders.Item.video(new File(c.getString(0)), c.getLong(1), c.getLong(2));
                    Facts.remember(i.key(), Facts.load(c.getString(3)));
                    all.add(i);
                }
            } catch (SQLiteException ignored) {
                // Then it starts empty
            }
            return all;
        }

        /** False: it can't be written, most likely because the phone is full. That's no reason to end, here and below */
        synchronized boolean put(Folders.Item i, Facts f) {
            ContentValues v = new ContentValues();
            v.put("path", i.file.getPath());
            v.put("size", i.size);
            v.put("changed", i.changed);
            v.put("facts", f.save());
            try {
                return getWritableDatabase().insertWithOnConflict("videos", null, v, SQLiteDatabase.CONFLICT_REPLACE) >= 0;
            } catch (SQLiteException e) {
                return failed(e);
            }
        }

        synchronized void remove(String path) {
            try {
                getWritableDatabase().delete("videos", "path=?", new String[]{path});
            } catch (SQLiteException e) {
                failed(e);
            }
        }

        /** And those in folders that weren't searched, if there's a choice of folders */
        synchronized void keepOnly(Set<String> paths, @Nullable Where searched) {
            try {
                leave(getWritableDatabase(), paths, searched);
            } catch (SQLiteException e) {
                failed(e);
            }
        }

        private static boolean failed(SQLiteException e) {
            Now.INSTANCE.note("the list can't be written: " + e.getClass().getSimpleName());
            return false;
        }

        private static void leave(SQLiteDatabase db, Set<String> paths, @Nullable Where searched) {
            List<String> gone = new ArrayList<>();
            try (Cursor c = db.query("videos", new String[]{"path"}, null, null, null, null, null)) {
                while (c.moveToNext()) {
                    String path = c.getString(0);
                    if (!paths.contains(path) && (searched == null || searched.has(Where.parent(path)))) gone.add(path);
                }
            }
            db.beginTransaction();
            try {
                for (String path : gone) db.delete("videos", "path=?", new String[]{path});
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }
}
