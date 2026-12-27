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

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Subtitles of the kind ASS and SSA. They can do nearly everything, up to small animated films. What's taken from them is
 * the text, slanted and bold letters, colors, sizes and places. Most lines have the same look, and that one gives way to what
 * somebody has chosen in Kinopen. The others keep what makes them different.
 */
final class Ass {
    /** What a style in the file says */
    static final class Style {
        final Lines.Look look;
        final float size;
        final int place;

        Style(Lines.Look look, float size, int place) {
            this.look = look;
            this.size = size;
            this.place = place;
        }
    }

    private static final Pattern TIME = Pattern.compile("(?:(\\d{1,3}):)?(\\d{1,3}):(\\d{1,2})[:.](\\d{1,3})"), BLOCK = Pattern.compile("\\{([^}]*)\\}"),
            OVERRIDE = Pattern.compile("\\\\(pos|move|an|alpha|fscx|fscy|fsp|fs|fn|fade|fad|clip|iclip|org|bord|shad|blur|be|pbo|p|b|i|u|s|[1-4]?c|r|a|q|kf|ko|k|K|t)(\\([^)]*\\)?|[^\\\\]*)");
    private static final List<String> FORMAT = Arrays.asList("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text");
    private static final Style NONE = new Style(Lines.Look.PLAIN, 0, 2);

    private final Map<String, Style> styles = new HashMap<>();
    private List<String> columns = FORMAT;
    private float width = 384, height = 288;
    /** The one most of them have */
    private Style usual = NONE;

    private Ass() { }

    static Lines read(String[] rows) {
        Ass a = new Ass();
        a.header(rows);
        a.count(rows);
        List<Lines.Line> all = new ArrayList<>();
        for (String r : rows) {
            Lines.Line l = a.line(r, false);
            if (l != null) all.add(l);
        }
        return new Lines(all, false);
    }

    /** Those inside a video: the beginning of the file comes first, and then each line when it's its turn */
    static Ass inside(String format, String header) {
        Ass a = new Ass();
        a.header(header.split("\r\n|\n|\r"));
        if (format.toLowerCase(Locale.ROOT).startsWith("format:")) a.columns = columns(format);
        // Nobody has counted yet. It's the one for the usual text in nearly all of them
        for (Map.Entry<String, Style> s : a.styles.entrySet()) if (s.getKey().equalsIgnoreCase("default") || a.usual == NONE) a.usual = s.getValue();
        return a;
    }

    private void header(String[] rows) {
        String part = "";
        List<String> has = new ArrayList<>();
        boolean old = false;
        for (String row : rows) {
            String r = row.trim(), low = r.toLowerCase(Locale.ROOT);
            if (low.startsWith("[")) {
                part = low;
                old = low.equals("[v4 styles]");
            } else if (part.equals("[script info]")) {
                if (low.startsWith("playresx:")) width = number(r.substring(9), width);
                else if (low.startsWith("playresy:")) height = number(r.substring(9), height);
            } else if (part.contains("styles")) {
                if (low.startsWith("format:")) has = columns(r);
                else if (low.startsWith("style:")) style(r.substring(6), has, old);
            } else if (part.equals("[events]") && low.startsWith("format:")) columns = columns(r);
        }
        if (width <= 0 || height <= 0) {
            width = 384;
            height = 288;
        }
    }

    private void count(String[] rows) {
        Map<String, Integer> letters = new HashMap<>();
        int at = columns.indexOf("style"), most = 0;
        for (String r : rows) {
            if (!r.startsWith("Dialogue:")) continue;
            String[] v = r.substring(9).split(",", columns.size());
            if (at < 0 || v.length < columns.size()) continue;
            int n = letters.merge(v[at].trim(), v[v.length - 1].contains("\\p") || v[v.length - 1].contains("\\pos") ? 0 : v[v.length - 1].length(), Integer::sum);
            if (n > most) {
                most = n;
                usual = styles.getOrDefault(v[at].trim(), NONE);
            }
        }
    }

    private static List<String> columns(String format) {
        List<String> all = new ArrayList<>();
        for (String s : format.substring(7).split(",")) all.add(s.trim().toLowerCase(Locale.ROOT));
        return all;
    }

    private void style(String row, List<String> has, boolean old) {
        String[] v = row.split(",");
        Map<String, String> of = new HashMap<>();
        for (int n = 0; n < Math.min(v.length, has.size()); n++) of.put(has.get(n), v[n].trim());
        String name = of.get("name");
        if (name == null) return;
        Lines.Look look = new Lines.Look(on(of.get("bold")), on(of.get("italic")), on(of.get("underline")), on(of.get("strikeout")), color(of.get("primarycolour")), 1);
        int place = (int) number(of.get("alignment"), 2);
        styles.put(name, new Style(look, number(of.get("fontsize"), 0), old ? older(place) : place >= 1 && place <= 9 ? place : 2));
    }

    private static boolean on(@Nullable String says) {
        return says != null && !says.equals("0") && !says.isEmpty();
    }

    private static float number(@Nullable String s, float otherwise) {
        try {
            return s == null ? otherwise : Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /** "&H00FFFFFF", with blue first. The oldest ones just write the number. 0: not said */
    private static int color(@Nullable String says) {
        if (says == null || says.isEmpty()) return 0;
        String s = says.replace("&", "").trim();
        try {
            long c = s.startsWith("H") || s.startsWith("h") ? Long.parseLong(s.substring(1), 16) : Long.parseLong(s);
            return Lines.bgr((int) c);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The first kind counted the places in another way: 1 to 3 at the bottom, 5 to 7 at the top, 9 to 11 in between */
    private static int older(int place) {
        int side = place & 3;
        return side == 0 ? 2 : (place & 4) != 0 ? side + 6 : (place & 8) != 0 ? side + 3 : side;
    }

    private static long time(String says) {
        Matcher m = TIME.matcher(says.trim());
        return m.matches() ? Lines.time(m.group(1), m.group(2), m.group(3), m.group(4)) : -1;
    }

    /** Null: it isn't one, or there's nothing to read in it */
    @Nullable
    Lines.Line line(String row, boolean inside) {
        if (!row.startsWith("Dialogue:")) return null;
        String[] v = row.substring(9).split(",", columns.size());
        int start = columns.indexOf("start"), end = columns.indexOf("end"), named = columns.indexOf("style"), text = columns.indexOf("text");
        if (v.length < columns.size() || start < 0 || end < 0 || text < 0) return null;
        long from = time(v[start]), to = time(v[end]);
        if (from < 0 || to < 0 || !inside && to <= from) return null;
        Style s = named < 0 ? usual : styles.getOrDefault(v[named].trim().replaceFirst("^\\*", ""), usual);
        Lines.Writer w = new Lines.Writer();
        w.look(look(s));
        String rest = v[text];
        Matcher m = BLOCK.matcher(rest);
        int done = 0;
        boolean draws = false;
        while (m.find()) {
            if (!draws) w.add(plain(rest.substring(done, m.start())));
            done = m.end();
            // Without one of these it's only a comment
            if (m.group(1).contains("\\")) draws = override(m.group(1), w, this, width, height, draws ? 1 : 0) > 0;
        }
        if (!draws) w.add(plain(rest.substring(done)));
        if (w.place == 0) w.place = s.place;
        return w.line(from, to);
    }

    private static String plain(String s) {
        return s.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", "\u00A0");
    }

    /** What's different from the usual one */
    private Lines.Look look(Style s) {
        Lines.Look l = s.look.size(s.size > 0 && usual.size > 0 ? s.size / usual.size : 1);
        return l.color == usual.look.color ? l.color(0) : l;
    }

    /**
     * {\i1\an8}: from here on. They're in SubRip files, too, and those have no styles. The answer is whether what comes now
     * isn't text but the outline of a drawing
     */
    static int override(String says, Lines.Writer w, @Nullable Ass of, float width, float height, int draws) {
        Matcher m = OVERRIDE.matcher(says);
        while (m.find()) {
            String what = m.group(1), v = m.group(2).trim();
            Lines.Look now = w.look();
            switch (what) {
                case "b":
                    w.look(now.bold(v.equals("1") || number(v, 0) >= 600));
                    break;
                case "i":
                    w.look(now.italic(v.equals("1")));
                    break;
                case "u":
                    w.look(now.underline(v.equals("1")));
                    break;
                case "s":
                    w.look(now.strike(v.equals("1")));
                    break;
                case "c":
                case "1c":
                    int c = color(v);
                    w.look(now.color(of != null && c == of.usual.look.color ? 0 : c));
                    break;
                case "fs":
                    float size = number(v, 0);
                    if (of != null && of.usual.size > 0 && size > 0 && !v.startsWith("+")) w.look(now.size(size / of.usual.size));
                    break;
                case "r":
                    w.look(of == null ? Lines.Look.PLAIN : of.look(of.styles.getOrDefault(v, of.usual)));
                    break;
                case "p":
                    draws = (int) number(v, 0);
                    break;
                case "an":
                    int place = (int) number(v, 0);
                    // Only the first one counts
                    if (w.place == 0 && place >= 1 && place <= 9) w.place = place;
                    break;
                case "a":
                    if (w.place == 0) w.place = older((int) number(v, 2));
                    break;
                case "pos":
                case "move":
                    String[] p = v.replaceAll("[()\\s]", "").split(",");
                    if (p.length < 2 || w.x == w.x) break;
                    float x = number(p[0], Float.NaN) / width, y = number(p[1], Float.NaN) / height;
                    if (x != x || y != y) break;
                    w.x = Math.max(0, Math.min(1, x));
                    w.y = Math.max(0, Math.min(1, y));
                    break;
                default:
            }
        }
        return draws;
    }
}
