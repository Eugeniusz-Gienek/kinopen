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
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.format.Formatter;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Language;

import java.io.File;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Times and values as they're shown */
final class Words {
    private Words() { }

    /** 1:05, 12:30, 1:02:03 */
    static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                         : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** "1:23.480", for one picture of a video */
    static String exactly(long ms) {
        return time(ms) + String.format(Locale.ROOT, ".%03d", Math.max(0, ms) % 1000);
    }

    static String delay(Context context, int ms) {
        return ms == 0 ? context.getString(R.string.delay_none) : context.getString(R.string.delay_value, ms);
    }

    /** How far a search for all videos has got */
    static String search(Context context, Library l) {
        return l.total() == 0 ? context.getString(R.string.search_looking, l.done()) : context.getString(R.string.search_running, l.done(), l.total());
    }

    /** How the list of all videos is doing, and what a tap does about it. Null: not known yet */
    @Nullable
    static String library(Context context, Library l) {
        if (l.searching()) return search(context, l);
        if (!l.loaded()) return null;
        String count = context.getResources().getQuantityString(R.plurals.count, l.videos().size(), l.videos().size());
        if (l.searchedAt() == 0) return l.known() == 0 ? context.getString(R.string.search_never) : context.getString(R.string.search_not_finished, count);
        return l.wider() ? context.getString(R.string.search_wider, count) : context.getString(R.string.search_last, count, when(context, l.searchedAt()));
    }

    /** "The whole phone except DCIM", "Only Music videos" */
    static String where(Context context, Library l) {
        Where w = l.where();
        List<String> only = w.marked(true), except = w.marked(false);
        boolean everywhere = true;
        for (File root : Folders.roots(context)) {
            boolean has = w.has(root.getPath());
            everywhere &= has;
            // Said by naming the others
            except.remove(root.getPath());
            if (has && !only.contains(root.getPath())) only.add(0, root.getPath());
        }
        if (!everywhere && only.isEmpty()) return context.getString(R.string.where_nothing);
        String s = everywhere ? context.getString(R.string.where_everything) : context.getString(R.string.where_only, names(context, only));
        return except.isEmpty() ? s : context.getString(R.string.where_except, s, names(context, except));
    }

    private static String names(Context context, List<String> paths) {
        List<String> some = new ArrayList<>();
        for (String p : paths) if (some.size() < 3) some.add(Folders.name(context, new File(p)));
        String s = String.join(", ", some);
        return paths.size() > 3 ? context.getString(R.string.where_more, s, paths.size() - 3) : s;
    }

    /** "3 videos, 1 folder" */
    static String inside(Context context, Folders.Inside in) {
        String videos = context.getResources().getQuantityString(R.plurals.count, in.videos, in.videos);
        String folders = context.getResources().getQuantityString(R.plurals.folders, in.folders, in.folders);
        return in.videos > 0 && in.folders > 0 ? videos + ", " + folders : in.videos > 0 ? videos : in.folders > 0 ? folders
                : context.getString(R.string.folder_none);
    }

    /** With 24 hours or 12, as the phone is set */
    static String when(Context context, long time) {
        Date d = new Date(time);
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(d) + ", " + android.text.format.DateFormat.getTimeFormat(context).format(d);
    }

    /** Where people think in Fahrenheit, it's that */
    static String degrees(Context context, float celsius) {
        if (Float.isNaN(celsius)) return "?";
        boolean f = Arrays.asList("US", "BS", "BZ", "KY", "PW", "FM", "MH", "LR").contains(Language.phones(context).get(0).getCountry());
        return Math.round(f ? celsius * 9 / 5 + 32 : celsius) + (f ? " °F" : " °C");
    }

    /** As the clock at the top of the phone has it, with 12 or 24 hours. With words for the time of day it's in Kinopen's language */
    static String clock(Context context, Date at) {
        String set = android.provider.Settings.System.getString(context.getContentResolver(), android.provider.Settings.System.TIME_12_24);
        // Not set: as usual where the phone is from, even if Kinopen speaks another language
        boolean all = set == null ? android.text.format.DateFormat.getBestDateTimePattern(Language.phones(context).get(0), "jm").contains("H") : set.equals("24");
        Locale speaks = context.getResources().getConfiguration().getLocales().get(0);
        return new java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(speaks, all ? "Hm" : "hm"), speaks).format(at);
    }

    static String percent(Context context, int percent) {
        return NumberFormat.getPercentInstance(context.getResources().getConfiguration().getLocales().get(0)).format(percent / 100.0);
    }

    static String size(Context context, long bytes) {
        return Formatter.formatShortFileSize(context, bytes);
    }

    /** Two lines: "3840×1632 · 50 fps · H.264 4:4:4" and "SW · FLAC 2.0 · 1.9 GB" (without a size if it's 0) */
    static CharSequence facts(Context context, @Nullable Facts f, long bytes) {
        // Nobody has looked into it yet
        if (f == null) return size(context, bytes);
        SpannableStringBuilder b = new SpannableStringBuilder();
        String dot = " · ", size = bytes > 0 ? size(context, bytes) : null;
        if (f.unreadable()) return b.append(context.getString(R.string.facts_unreadable)).append(size == null ? "" : dot + size);
        if (f.picture != null) {
            b.append(f.picture).append("\n");
            boolean nobody = f.decodedBy == Facts.NOBODY, hardware = f.decodedBy == Facts.HARDWARE;
            int from = b.length();
            b.append(context.getString(nobody ? R.string.facts_nobody : hardware ? R.string.pill_hardware : R.string.pill_software));
            b.setSpan(new ForegroundColorSpan(context.getColor(hardware ? R.color.hardware : R.color.software)), from, b.length(), 0);
            b.setSpan(new StyleSpan(Typeface.BOLD), from, b.length(), 0);
            b.append(dot);
        }
        b.append(f.sound == null ? context.getString(R.string.facts_no_sound) : f.sound);
        return size == null ? b : b.append(dot).append(size);
    }
}
