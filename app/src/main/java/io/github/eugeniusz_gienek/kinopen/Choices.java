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

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.Arrays;

/** What's set for the whole app. Most of it is off at first */
final class Choices {
    private static final String FILE = "player";
    static final String TURNS = "turns_with_phone", PHONES_PICKER = "phones_picker", LIBRARY = "library",
            HEAT_PINNED = "heat_pinned", CHARGE_PINNED = "charge_pinned", CHARGE_ASKED = "charge_asked", BATTERY_PINNED = "battery_pinned", CLOCK_PINNED = "clock_pinned", HEAT_WARN = "heat_warn", HEAT_ALERT = "heat_alert", CUT_BARS = "cut_bars",
            LETTERS = "letters", WAVE = "wave", ASK_PLAY = "ask_play", SKIP_MUSIC = "skip_music", WIDE = "wide", WIDE_THREE = "wide_three";
    /** When somebody goes to another app or locks the phone while a video plays: the small window, and what happens where there's none */
    static final String LEAVING_SMALL = "small", LEAVING_SMALL_SOUND = "small_sound", LEAVING_SOUND = "sound";
    static final String[] LEAVING = {LEAVING_SMALL, LEAVING_SMALL_SOUND, LEAVING_SOUND};
    /** Before 1.5.0 it was a switch, and only for the locked screen */
    private static final String LEAVING_KEY = "leaving", ONLY_LOCKED = "sound_when_locked";
    /** Android never offers "Always" for Kinopen (see MakeDefault) */
    static final String STUCK = "opens_videos_stuck";
    private static final String SORT = "sort", KEEP = "keep_network", WARN_FROM = "heat_warn_from", ALERT_FROM = "heat_alert_from", FOLDER = "folder", WHERE = "where";

    private Choices() { }

    static boolean on(Context context, String what) {
        // These are for those who don't know there's such a setting
        return prefs(context).getBoolean(what, what.equals(HEAT_WARN) || what.equals(HEAT_ALERT) || what.equals(CUT_BARS) || what.equals(LETTERS) || what.equals(WAVE));
    }

    static void set(Context context, String what, boolean on) {
        prefs(context).edit().putBoolean(what, on).apply();
    }

    static String leaving(Context context) {
        String is = prefs(context).getString(LEAVING_KEY, "");
        if (Arrays.asList(LEAVING).contains(is)) return is;
        return prefs(context).getBoolean(ONLY_LOCKED, false) ? LEAVING_SMALL_SOUND : LEAVING_SMALL;
    }

    static void leaving(Context context, String what) {
        prefs(context).edit().putString(LEAVING_KEY, what).remove(ONLY_LOCKED).apply();
    }

    static int leavingWords(String what) {
        return what.equals(LEAVING_SOUND) ? R.string.leaving_sound : what.equals(LEAVING_SMALL_SOUND) ? R.string.leaving_small_sound : R.string.leaving_small;
    }

    /** From how many °C of the battery on. The second one is always above the first */
    static int warnFrom(Context context) {
        return Math.max(Heat.LEAST, Math.min(Heat.MOST - 1, prefs(context).getInt(WARN_FROM, Heat.WARN)));
    }

    static int alertFrom(Context context) {
        return Math.max(warnFrom(context) + 1, Math.min(Heat.MOST, prefs(context).getInt(ALERT_FROM, Heat.ALERT)));
    }

    static void heatFrom(Context context, int warn, int alert) {
        prefs(context).edit().putInt(WARN_FROM, warn).putInt(ALERT_FROM, alert).apply();
    }

    /** How much there may be of what's known about videos on servers, in MB (see Kept) */
    static int keep(Context context) {
        return prefs(context).getInt(KEEP, Kept.USUAL);
    }

    static void keep(Context context, int mb) {
        prefs(context).edit().putInt(KEEP, mb).apply();
    }

    static int sort(Context context) {
        return prefs(context).getInt(SORT, Folders.BY_NAME);
    }

    static void sort(Context context, int by) {
        prefs(context).edit().putInt(SORT, by).apply();
    }

    /** The one that was open last, if it's still there */
    @Nullable
    static File folder(Context context) {
        String path = prefs(context).getString(FOLDER, null);
        File f = path == null ? null : new File(path);
        return f != null && f.isDirectory() ? f : null;
    }

    static void folder(Context context, @Nullable File folder) {
        prefs(context).edit().putString(FOLDER, folder == null ? null : folder.getPath()).apply();
    }

    /** The folders for the list of all videos */
    static Where where(Context context) {
        return Where.load(prefs(context).getString(WHERE, null));
    }

    static void where(Context context, Where where) {
        prefs(context).edit().putString(WHERE, where.save()).apply();
    }

    // ---- For a backup. Where the phone's folders were left, or what Android does on this phone, doesn't belong in there

    private static final String[] TO_KEEP = {TURNS, PHONES_PICKER, LIBRARY, HEAT_PINNED, CHARGE_PINNED, BATTERY_PINNED, CLOCK_PINNED, HEAT_WARN, HEAT_ALERT, CUT_BARS, LETTERS, WAVE, ASK_PLAY, SKIP_MUSIC, WIDE, WIDE_THREE};

    static JSONObject save(Context context) throws JSONException {
        JSONObject o = new JSONObject();
        for (String what : TO_KEEP) o.put(what, on(context, what));
        return o.put(LEAVING_KEY, leaving(context)).put(WARN_FROM, warnFrom(context)).put(ALERT_FROM, alertFrom(context)).put(KEEP, keep(context)).put(SORT, sort(context)).put(WHERE, where(context).save());
    }

    static void load(Context context, JSONObject from) {
        heatFrom(context, from.optInt(WARN_FROM, Heat.WARN), from.optInt(ALERT_FROM, Heat.ALERT));
        keep(context, from.optInt(KEEP, Kept.USUAL));
        // A file from before 1.5.0 has the switch
        String leaving = from.optString(LEAVING_KEY, from.optBoolean(ONLY_LOCKED) ? LEAVING_SMALL_SOUND : LEAVING_SMALL);
        if (Arrays.asList(LEAVING).contains(leaving) && (from.has(LEAVING_KEY) || from.has(ONLY_LOCKED))) leaving(context, leaving);
        boolean list = on(context, LIBRARY);
        for (String what : TO_KEEP) if (from.has(what)) set(context, what, from.optBoolean(what));
        // The list of all videos needs to see them, and nobody has been asked here yet
        if (Access.now(context) == Access.NONE) set(context, LIBRARY, false);
        if (list && !on(context, LIBRARY)) Library.of(context).remove();
        sort(context, Math.max(Folders.BY_NAME, Math.min(Folders.MOST_DETAIL, from.optInt(SORT, Folders.BY_NAME))));
        where(context, Where.load(from.optString(WHERE, null)));
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
