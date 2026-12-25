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
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What's played one after the other. It's there until it has been played to the end or somebody clears it, also when the
 * app was closed meanwhile. A video that somebody taps by itself has nothing to do with it and leaves it alone.
 *
 * While it's playing the player has the same list, and each change here is made there, too. Main thread only.
 */
final class Queue {
    @SuppressLint("StaticFieldLeak") // It's the application's
    private static Queue one;

    static Queue of(Context context) {
        if (one == null) one = new Queue(context.getApplicationContext());
        return one;
    }

    private static final String STATE = "queue", AT = "at", POSITION = "position", OVER = "over", REPEAT = "repeat", NAME = "name", ENTRIES = "entries";
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> new Thread(r, "queue"));
    private static final Set<Runnable> LISTENERS = new HashSet<>();

    private final Context app;
    private final List<Entry> all = new ArrayList<>();
    private int at;
    private long position;
    /** Played to the end */
    private boolean over;
    private boolean repeat;
    /** The player has it now, whether it's running or paused */
    private boolean playing;
    /** Of the playlist it's from */
    @Nullable private String name;

    private Queue(Context app) {
        this.app = app;
        SharedPreferences p = prefs();
        try (InputStream in = new FileInputStream(file())) {
            take(new JSONArray(new String(Playlists.read(in), StandardCharsets.UTF_8)));
        } catch (IOException | JSONException e) {
            // There's none, or it's damaged
            all.clear();
        }
        at = Math.max(0, Math.min(all.size() - 1, p.getInt(AT, 0)));
        position = p.getLong(POSITION, 0);
        over = p.getBoolean(OVER, false);
        repeat = p.getBoolean(REPEAT, false);
        name = p.getString(NAME, null);
    }

    private SharedPreferences prefs() {
        return app.getSharedPreferences(STATE, Context.MODE_PRIVATE);
    }

    private File file() {
        return new File(app.getFilesDir(), "queue.json");
    }

    private void take(JSONArray a) throws JSONException {
        for (int n = 0; n < a.length() && n < M3u.MOST; n++) all.add(Entry.load(a.getJSONObject(n)));
    }

    static void listen(Runnable to, boolean on) {
        if (on) LISTENERS.add(to);
        else LISTENERS.remove(to);
    }

    // ---- What's in it

    /** A copy: it can change while somebody looks at it */
    List<Entry> all() {
        return new ArrayList<>(all);
    }

    int size() {
        return all.size();
    }

    int at() {
        return at;
    }

    long position() {
        return position;
    }

    @Nullable
    Entry current() {
        return at < all.size() ? all.get(at) : null;
    }

    boolean playing() {
        return playing;
    }

    boolean repeats() {
        return repeat;
    }

    @Nullable
    String name() {
        return name;
    }

    /** There's something in it that somebody still wants to see */
    boolean waits() {
        return !all.isEmpty() && (playing || !over);
    }

    // ---- What somebody does with it

    /** Instead of what's in there now */
    void put(List<Entry> now, int from, @Nullable String called) {
        all.clear();
        all.addAll(now.subList(0, Math.min(now.size(), M3u.MOST)));
        at = Math.max(0, Math.min(all.size() - 1, from));
        position = 0;
        over = playing = false;
        name = called;
        changed();
    }

    /** Right after what's playing now */
    void next(List<Entry> these) {
        add(these, true);
    }

    void add(List<Entry> these) {
        add(these, false);
    }

    private void add(List<Entry> these, boolean next) {
        if (these.isEmpty()) return;
        if (!waits()) {
            all.clear();
            at = 0;
            position = 0;
            name = null;
        }
        over = false;
        boolean fresh = all.isEmpty();
        // A video that's playing by itself: whoever wants something after it wants it to go on from there
        Entry alone = playing || !(next || fresh) ? null : PlayerService.alone();
        if (alone != null) {
            all.add(at, alone);
            position = 0;
            playing = PlayerService.surround(all.subList(0, at), all.subList(at + 1, all.size()), repeat);
            if (!playing) all.remove(at);
        }
        // Nothing has been played yet: then the next one is the first one
        int to = !next ? all.size() : all.isEmpty() ? 0 : playing || position > 0 ? at + 1 : at;
        List<Entry> fit = these.subList(0, Math.max(0, Math.min(these.size(), M3u.MOST - all.size())));
        all.addAll(to, fit);
        if (playing) PlayerService.insert(to, fit);
        changed();
    }

    void remove(int n) {
        if (n < 0 || n >= all.size()) return;
        // The only one, and it's playing: it goes on by itself
        if (playing && all.size() == 1) {
            clear();
            return;
        }
        all.remove(n);
        if (playing) at = PlayerService.drop(n);
        else {
            if (n == at) position = 0;
            if (n < at) at--;
            at = Math.max(0, Math.min(at, all.size() - 1));
        }
        changed();
    }

    void move(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= all.size() || to >= all.size()) return;
        all.add(to, all.remove(from));
        if (playing) PlayerService.shift(from, to);
        if (from == at) at = to;
        else if (from < at && to >= at) at--;
        else if (from > at && to <= at) at++;
        changed();
    }

    /** Mixes what's still to come */
    void shuffle() {
        int from = playing || at > 0 || position > 0 ? at + 1 : 0;
        if (all.size() - from < 2) return;
        Collections.shuffle(all.subList(from, all.size()));
        if (playing) PlayerService.replace(from, all.subList(from, all.size()));
        changed();
    }

    void repeat(boolean on) {
        repeat = on;
        if (playing) PlayerService.repeat(on);
        changed();
    }

    /** What's playing now goes on, but nothing comes after it */
    void clear() {
        if (playing) PlayerService.onlyThis();
        all.clear();
        at = 0;
        position = 0;
        over = playing = false;
        name = null;
        changed();
    }

    /** It's from this playlist now, or has become one */
    void called(String now) {
        name = now;
        keepState();
    }

    // ---- What the player says

    void started() {
        playing = true;
        over = false;
        tell();
    }

    void isAt(int n) {
        if (!playing || n < 0 || n >= all.size()) return;
        if (n != at) position = 0;
        at = n;
        over = false;
        keepState();
        tell();
    }

    void leftAt(long now) {
        if (!playing) return;
        position = now;
        keepState();
    }

    void ended() {
        if (!playing) return;
        over = true;
        position = 0;
        keepState();
    }

    void goesOn() {
        if (playing) over = false;
    }

    /** The player is closed, or plays something else */
    void stopped() {
        if (!playing) return;
        playing = false;
        if (over) at = 0;
        keepState();
        tell();
    }

    // ---- Keeping it

    private void changed() {
        keepState();
        String now = save();
        WRITER.execute(() -> {
            File f = file(), fresh = new File(f.getPath() + ".new");
            try (OutputStream out = new FileOutputStream(fresh)) {
                out.write(now.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                Log.w("Kinopen", "The queue isn't kept: " + e);
                return;
            }
            if (!fresh.renameTo(f)) Log.w("Kinopen", "The queue isn't kept");
        });
        tell();
    }

    private void keepState() {
        prefs().edit().putInt(AT, at).putLong(POSITION, position).putBoolean(OVER, over).putBoolean(REPEAT, repeat).putString(NAME, name).apply();
    }

    private static void tell() {
        for (Runnable r : new ArrayList<>(LISTENERS)) r.run();
    }

    private String save() {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : all) a.put(e.save());
        } catch (JSONException e) {
            return "[]";
        }
        return a.toString();
    }

    /** For a backup */
    JSONObject backup() throws JSONException {
        return new JSONObject().put(ENTRIES, new JSONArray(save())).put(AT, at).put(POSITION, position).put(OVER, over).put(REPEAT, repeat).put(NAME, name);
    }

    void back(JSONObject from) throws JSONException {
        if (playing) return;
        List<Entry> before = all();
        all.clear();
        try {
            take(from.getJSONArray(ENTRIES));
        } catch (JSONException e) {
            all.clear();
            all.addAll(before);
            throw e;
        }
        at = Math.max(0, Math.min(all.size() - 1, from.optInt(AT)));
        position = from.optLong(POSITION);
        over = from.optBoolean(OVER);
        repeat = from.optBoolean(REPEAT);
        name = from.isNull(NAME) ? null : from.optString(NAME);
        changed();
    }
}
