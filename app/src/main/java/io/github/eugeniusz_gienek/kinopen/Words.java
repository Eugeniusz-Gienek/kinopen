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

import java.text.DateFormat;
import java.util.Date;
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

    static String delay(Context context, int ms) {
        return ms == 0 ? context.getString(R.string.delay_none) : context.getString(R.string.delay_value, ms);
    }

    /** How far a search for all videos has got */
    static String search(Context context, Library l) {
        return l.total() == 0 ? context.getString(R.string.search_looking, l.done()) : context.getString(R.string.search_running, l.done(), l.total());
    }

    static String when(long time) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(time));
    }

    static String size(Context context, long bytes) {
        return Formatter.formatShortFileSize(context, bytes);
    }

    /** Two lines: "3840×1632 · 50 fps · H.264 4:4:4" and "SW · FLAC 2.0 · 1.9 GB" (without a size if it's 0) */
    static CharSequence facts(Context context, Facts f, long bytes) {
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
