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

import java.io.File;

/** What's set for the whole app. All of it is off at first */
final class Choices {
    private static final String FILE = "player";
    static final String SOUND_WHEN_LOCKED = "sound_when_locked", TURNS = "turns_with_phone", PHONES_PICKER = "phones_picker", LIBRARY = "library";
    /** Android never offers "Always" for Kinopen (see MakeDefault) */
    static final String STUCK = "opens_videos_stuck";
    private static final String SORT = "sort", FOLDER = "folder", WHERE = "where";

    private Choices() { }

    static boolean on(Context context, String what) {
        return prefs(context).getBoolean(what, false);
    }

    static void set(Context context, String what, boolean on) {
        prefs(context).edit().putBoolean(what, on).apply();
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

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
