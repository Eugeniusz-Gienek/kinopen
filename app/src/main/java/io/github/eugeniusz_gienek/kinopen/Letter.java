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

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One of the letters next to a long list, and where in the list its names begin. Where letters are of no use, it's a day,
 * a month or a year instead: cameras call their videos "20260904_120630", and all of them would be at the same letter.
 */
final class Letter {
    /** For names that begin with a digit or something else */
    private static final String OTHERS = "#";
    /** From that many on it's worth to look for something better than one letter */
    private static final int MANY = 25;
    /** How finely the days are told apart: as finely as a finger still can */
    private static final int MOST_DAYS = 31, MOST_MONTHS = 200;
    static final int DAY = 1, MONTH = 100, YEAR = 10_000;

    /** Empty if it's a date */
    final String is;
    final int at;
    /** Folders are at the top and have letters of their own */
    final boolean folder;
    /** 20260904, or 0. And what of it counts: the day, the month or the year */
    final int date, unit;
    /** The year or the month that all of the ones below it have in common */
    final boolean common;

    private Letter(String is, int at, boolean folder, int date, int unit) {
        this(is, at, folder, date, unit, false);
    }

    private Letter(String is, int at, boolean folder, int date, int unit, boolean common) {
        this.common = common;
        this.is = is;
        this.at = at;
        this.folder = folder;
        this.date = date;
        this.unit = unit;
    }

    /** The ones there are, in the order of the list. If there are only folders, they're nothing special */
    static List<Letter> of(int count, IntFunction<String> name, IntPredicate folder) {
        return of(count, name, folder, null);
    }

    /** Day: when each video was made (20260904), for a list that's sorted by that. Otherwise null, and it's by name */
    static List<Letter> of(int count, IntFunction<String> name, IntPredicate folder, IntUnaryOperator day) {
        boolean folders = false, videos = false;
        for (int n = 0; n < count; n++) {
            if (folder.test(n)) folders = true;
            else videos = true;
        }
        List<Letter> all = new ArrayList<>();
        Set<String> seenFolders = new HashSet<>(), seen = new HashSet<>();
        for (int n = 0; n < count; n++) {
            boolean apart = folders && videos && folder.test(n);
            if (day != null && !folder.test(n)) {
                all.addAll(dates(n, count, day));
                break;
            }
            String is = first(name.apply(n));
            if (!(apart ? seenFolders : seen).add(is)) continue;
            all.add(new Letter(is, n, apart, 0, 0));
            int end = n + 1;
            while (end < count && folder.test(end) == folder.test(n) && first(name.apply(end)).equals(is)) end++;
            if (end - n < MANY) continue;
            List<Letter> better = dates(n, end, k -> date(name.apply(k)));
            if (better.isEmpty()) continue;
            // Those at the beginning that have no date stay where they are
            if (better.get(0).at == n) all.remove(all.size() - 1);
            all.addAll(better);
            n = end - 1;
        }
        return all;
    }

    /** Empty if they aren't in that order, or if most of them have none */
    private static List<Letter> dates(int from, int to, IntUnaryOperator day) {
        List<Letter> all = new ArrayList<>();
        int[] is = new int[to - from];
        Set<Integer> days = new HashSet<>(), months = new HashSet<>();
        int with = 0, way = 0, before = 0;
        for (int n = from; n < to; n++) {
            int d = is[n - from] = day.applyAsInt(n);
            if (d == 0) continue;
            with++;
            days.add(d);
            months.add(d / MONTH);
            int now = before == 0 ? 0 : Integer.signum(d - before);
            if (now != 0 && way != 0 && now != way) return all;
            if (now != 0) way = now;
            before = d;
        }
        if (with < (to - from) * 0.8f || days.size() < 2) return all;
        int unit = days.size() <= MOST_DAYS ? DAY : months.size() <= MOST_MONTHS ? MONTH : YEAR, last = 0, first = 0;
        for (int d : is) if (first == 0) first = d;
        // With years among them it's clear what the dots in between are. Without one, nobody knows which year it is
        if (year(first) == year(before)) for (int n = from; n < to && all.isEmpty(); n++) if (is[n - from] != 0) {
            all.add(new Letter("", n, false, first, YEAR, true));
            if (month(first) == month(before)) all.add(new Letter("", n, false, first, MONTH, true));
        }
        for (int n = from; n < to; n++) {
            int d = is[n - from] / unit;
            if (d == 0 || d == last) continue;
            last = d;
            all.add(new Letter("", n, false, is[n - from], unit));
        }
        return all;
    }

    /** "VID_20260904_120630", "2026-09-04 12.06", "20260904120630" */
    private static final Pattern DATE = Pattern.compile("(?<!\\d)((?:19[7-9]|20\\d)\\d)([-_. ]?)(0[1-9]|1[0-2])\\2(0[1-9]|[12]\\d|3[01])(?=\\D|$|\\d{6}(?:\\D|$))");

    /** 20260904, or 0: there's none in it */
    static int date(String name) {
        Matcher m = DATE.matcher(name);
        return m.find() ? Integer.parseInt(m.group(1)) * YEAR + Integer.parseInt(m.group(3)) * MONTH + Integer.parseInt(m.group(4)) : 0;
    }

    static int year(int date) {
        return date / YEAR;
    }

    static int month(int date) {
        return date / MONTH % 100;
    }

    static int day(int date) {
        return date % MONTH;
    }

    /** "Łzy" is with the L, and "[4K] Song" with the others */
    static String first(String name) {
        for (int n = 0; n < name.length(); n++) {
            char c = name.charAt(n);
            if (Character.isWhitespace(c)) continue;
            return Character.isLetter(c) ? String.valueOf(Folders.plain(c)).toUpperCase(Locale.ROOT) : OTHERS;
        }
        return OTHERS;
    }

    @NonNull
    @Override
    public String toString() {
        return (folder ? "/" : "") + (date == 0 ? is : date / unit + (common ? ":" : "@")) + at;
    }
}
