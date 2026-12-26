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
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The videos played last, and where they were left. Kept on the phone only */
final class Recent {
    private static final String FILE = "recent", KEY = "videos";
    private static final int KEEP = 60;
    /** Left within this from the start: not worth coming back to. That close to the end: watched */
    static final long START_MS = 5000, END_MS = 10_000;

    private Recent() { }

    static final class Video {
        final Uri uri;
        final String name;
        final long position, duration;

        Video(Uri uri, String name, long position, long duration) {
            this.uri = uri;
            this.name = name;
            this.position = position;
            this.duration = duration;
        }
    }

    static List<Video> all(Context context) {
        List<Video> all = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(context).getString(KEY, "[]"));
            for (int n = 0; n < a.length(); n++) {
                JSONObject o = a.getJSONObject(n);
                all.add(new Video(Uri.parse(o.getString("uri")), o.optString("name"), o.optLong("at"), o.optLong("of")));
            }
        } catch (JSONException ignored) {
            // Starts over
        }
        return all;
    }

    /** Where to go on: 0 is the start */
    static long position(Context context, Uri uri) {
        for (Video v : all(context)) if (v.uri.equals(uri)) return v.position;
        return 0;
    }

    static void note(Context context, @Nullable Uri uri, @Nullable String name, long position, long duration) {
        if (uri == null) return;
        List<Video> all = all(context);
        all.removeIf(v -> v.uri.equals(uri));
        all.add(0, new Video(uri, name == null ? "" : name, worthKeeping(position, duration), duration));
        write(context, all);
    }

    /** Only if it's there already: what's in a queue doesn't push the others out */
    static void update(Context context, Uri uri, long position, long duration) {
        List<Video> all = all(context);
        for (int n = 0; n < all.size(); n++) {
            Video v = all.get(n);
            if (!v.uri.equals(uri)) continue;
            all.set(n, new Video(uri, v.name, worthKeeping(position, duration), duration > 0 ? duration : v.duration));
            write(context, all);
            return;
        }
    }

    /** That's the same one, by an address that still works tomorrow */
    static void moved(Context context, Uri from, Uri to) {
        List<Video> all = all(context);
        int at = -1, before = -1;
        for (int n = 0; n < all.size(); n++) if (all.get(n).uri.equals(from)) at = n;
            else if (all.get(n).uri.equals(to)) before = n;
        if (at < 0) return;
        Video v = all.get(at);
        // The one further up was played later
        if (before < 0 || before > at) all.set(at, new Video(to, v.name, v.position, v.duration));
        if (before >= 0) all.remove(Math.max(before, at));
        write(context, all);
    }

    static long worthKeeping(long position, long duration) {
        return position < START_MS || (duration > 0 && position > duration - END_MS) ? 0 : position;
    }

    static void remove(Context context, Uri uri) {
        List<Video> all = all(context);
        all.removeIf(v -> v.uri.equals(uri));
        write(context, all);
    }

    private static void write(Context context, List<Video> all) {
        JSONArray a = new JSONArray();
        try {
            for (Video v : all.subList(0, Math.min(KEEP, all.size())))
                a.put(new JSONObject().put("uri", v.uri.toString()).put("name", v.name).put("at", v.position).put("of", v.duration));
        } catch (JSONException e) {
            return;
        }
        prefs(context).edit().putString(KEY, a.toString()).apply();
    }

    /** Only while it's needed, and kept by the one who asks: the settings themselves don't hold on to it */
    static void listen(Context context, SharedPreferences.OnSharedPreferenceChangeListener to, boolean on) {
        if (on) prefs(context).registerOnSharedPreferenceChangeListener(to);
        else prefs(context).unregisterOnSharedPreferenceChangeListener(to);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
