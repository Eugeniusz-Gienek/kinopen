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
package io.github.eugeniusz_gienek.kinopen.common;

import android.annotation.SuppressLint;
import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * The language of the app, if somebody wants another one than the phone's. Android 13 and newer know that themselves, and
 * it's in the phone's settings, too. Before that each page has to be told.
 */
public final class Language {
    /** Not chosen: as the phone */
    public static final String PHONE = "";
    private static final String FILE = "language", TAG = "tag";

    private Language() { }

    /** "pl", for example */
    public static String now(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(TAG, PHONE);
        LocaleManager m = context.getSystemService(LocaleManager.class);
        LocaleList l = m == null ? LocaleList.getEmptyLocaleList() : m.getApplicationLocales();
        return l.isEmpty() ? PHONE : l.get(0).toLanguageTag();
    }

    /** From Android 13 on the pages change by themselves */
    public static void set(Context context, String tag) {
        if (tag.equals(now(context))) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LocaleManager m = context.getSystemService(LocaleManager.class);
            if (m != null) m.setApplicationLocales(LocaleList.forLanguageTags(tag));
            return;
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(TAG, tag).apply();
        everywhere(context.getApplicationContext());
    }

    /** What the phone speaks, whatever is chosen here */
    public static LocaleList phones(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LocaleManager m = context.getSystemService(LocaleManager.class);
            if (m != null && !m.getSystemLocales().isEmpty()) return m.getSystemLocales();
        }
        return Resources.getSystem().getConfiguration().getLocales();
    }

    /** As people who speak it write it: "Polski" */
    public static String name(String tag) {
        Locale l = Locale.forLanguageTag(tag);
        String n = l.getDisplayName(l);
        return n.isEmpty() ? tag : n.substring(0, 1).toUpperCase(l) + n.substring(1);
    }

    /** Only the languages, nothing else */
    public static Configuration only(LocaleList languages) {
        Configuration c = new Configuration();
        // That stays as the phone has it
        c.fontScale = 0;
        c.setLocales(languages);
        return c;
    }

    @Nullable
    private static LocaleList chosen(Context context) {
        String tag = now(context);
        return tag.isEmpty() ? null : LocaleList.forLanguageTags(tag + "," + phones(context).toLanguageTags());
    }

    /** For a page before Android 13, or null: nothing to do */
    @Nullable
    static Configuration page(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return null;
        LocaleList l = chosen(context);
        // Also for the numbers. Android sets it back at each change of the phone's own settings
        LocaleList.setDefault(l == null ? phones(context) : l);
        return l == null ? null : only(l);
    }

    /** For everything that isn't a page. It's not to be used anymore, but only because later versions do it themselves */
    @SuppressLint("AppBundleLocaleChanges")
    @SuppressWarnings("deprecation")
    public static void everywhere(Context app) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return;
        LocaleList l = chosen(app), is = l == null ? phones(app) : l;
        Resources r = app.getResources();
        if (is.equals(r.getConfiguration().getLocales())) return;
        Configuration c = new Configuration(r.getConfiguration());
        c.setLocales(is);
        r.updateConfiguration(c, r.getDisplayMetrics());
    }
}
