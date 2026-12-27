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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a file with subtitles says, and when. It goes by what's in there and not by its name, because half of them are just
 * called ".txt" or ".sub". There's nothing of Android in here, so all of it can be tried out without a phone.
 */
final class Lines {
    /** How a part of a line looks. Never changes */
    static final class Look {
        static final Look PLAIN = new Look(false, false, false, false, 0, 1);
        final boolean bold, italic, underline, strike;
        /** ARGB, or 0: as all the others */
        final int color;
        /** Times the usual size */
        final float size;

        Look(boolean bold, boolean italic, boolean underline, boolean strike, int color, float size) {
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
            this.strike = strike;
            this.color = color;
            this.size = size;
        }

        Look bold(boolean on) {
            return new Look(on, italic, underline, strike, color, size);
        }

        Look italic(boolean on) {
            return new Look(bold, on, underline, strike, color, size);
        }

        Look underline(boolean on) {
            return new Look(bold, italic, on, strike, color, size);
        }

        Look strike(boolean on) {
            return new Look(bold, italic, underline, on, color, size);
        }

        Look color(int c) {
            return new Look(bold, italic, underline, strike, c, size);
        }

        Look size(float times) {
            return new Look(bold, italic, underline, strike, color, times);
        }

        boolean same(Look o) {
            return bold == o.bold && italic == o.italic && underline == o.underline && strike == o.strike && color == o.color && Math.abs(size - o.size) < 0.01f;
        }
    }

    static final class Run {
        final int from, to;
        final Look look;

        Run(int from, int to, Look look) {
            this.from = from;
            this.to = to;
            this.look = look;
        }
    }

    static final class Line {
        /** In ms, and as the file has them */
        final long from;
        long to;
        final String text;
        /** Only for the parts that aren't plain */
        final List<Run> runs;
        /** As on the number keys of a keyboard: 2 is at the bottom in the middle, 7 at the top left */
        final int place;
        /** Where exactly that corner is, as a part of the picture. NaN: at the usual place */
        final float x, y;

        Line(long from, long to, String text, List<Run> runs, int place, float x, float y) {
            this.from = from;
            this.to = to;
            this.text = text;
            this.runs = runs;
            this.place = place;
            this.x = x;
            this.y = y;
        }
    }

    /** One after the other, by their beginnings */
    final List<Line> all;
    /** The file counts pictures and doesn't say how many there are in a second */
    final boolean counted;
    private final long longest;

    Lines(List<Line> lines, boolean counted) {
        List<Line> sorted = new ArrayList<>(lines);
        sorted.sort(Comparator.comparingLong(l -> l.from));
        all = new ArrayList<>();
        Set<String> here = new HashSet<>();
        long most = 0, now = Long.MIN_VALUE;
        for (int n = 0; n < sorted.size(); n++) {
            Line l = sorted.get(n);
            if (empty(l.text)) continue;
            if (l.to <= l.from) l.to = end(sorted, n);
            if (l.from != now) here.clear();
            now = l.from;
            // Once for the edge and once for the letters, as some do it
            if (!here.add(l.to + "|" + l.place + "|" + l.x + "|" + l.y + "|" + l.text)) continue;
            all.add(l);
            most = Math.max(most, l.to - l.from);
        }
        longest = most;
        this.counted = counted;
    }

    private static boolean empty(String text) {
        return text.replace('\u00A0', ' ').trim().isEmpty();
    }

    /** Nobody has said when it goes: long enough to be read, but not into the next one */
    private static long end(List<Line> all, int n) {
        Line l = all.get(n);
        long to = l.from + Math.max(1500, Math.min(8000, 1200 + 65L * l.text.length()));
        for (int k = n + 1; k < all.size(); k++) if (all.get(k).from > l.from) return Math.min(to, all.get(k).from);
        return to;
    }

    // ---- What's to be seen when

    /** The first one that begins after that */
    private int after(long ms) {
        int low = 0, high = all.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (all.get(mid).from <= ms) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    List<Line> at(long ms) {
        List<Line> now = new ArrayList<>();
        for (int n = after(ms) - 1; n >= 0 && all.get(n).from >= ms - longest; n--) if (all.get(n).to > ms) now.add(0, all.get(n));
        return now;
    }

    /** When something changes the next time, or -1: never again */
    long next(long ms) {
        int n = after(ms);
        long next = n < all.size() ? all.get(n).from : Long.MAX_VALUE;
        for (Line l : at(ms)) next = Math.min(next, l.to);
        return next == Long.MAX_VALUE ? -1 : next;
    }

    // ---- Which kind it is

    private static final String CLOCK = "(?:(\\d{1,3}):)?(\\d{1,3}):(\\d{1,2})(?:[.,:](\\d{1,3}))?";
    private static final Pattern ARROW = Pattern.compile("^\\s*" + CLOCK + "\\s*-{1,2}>\\s*" + CLOCK + "(.*)$"),
            FRAMES = Pattern.compile("^\\{(\\d{1,9})\\}\\{(\\d{0,9})\\}(.*)$"), TENTHS = Pattern.compile("^\\[(\\d{1,9})\\]\\s*\\[(\\d{0,9})\\](.*)$"),
            SECONDS = Pattern.compile("^(\\d{1,2}):(\\d{2}):(\\d{2})(?:,(\\d))?[:=](.*)$"),
            COMMA = Pattern.compile("^\\s*(\\d{1,2}):(\\d{2}):(\\d{2})\\.(\\d{1,3}),(\\d{1,2}):(\\d{2}):(\\d{2})\\.(\\d{1,3})\\s*$"),
            SYNC = Pattern.compile("<sync\\s+start\\s*=\\s*[\"']?(-?\\d{1,9})[^>]*>", Pattern.CASE_INSENSITIVE),
            NUMBER = Pattern.compile("^\\s*\\d+\\s*$");

    /** Null: these are no subtitles. The pictures per second are for those that count them */
    @Nullable
    static Lines read(String text, double perSecond) {
        try {
            return any(text, perSecond);
        } catch (RuntimeException e) {
            // Times that no clock can show, and whatever else somebody has written there
            return null;
        }
    }

    @Nullable
    private static Lines any(String text, double perSecond) {
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String[] rows = text.split("\r\n|\n|\r", -1);
        String head = text.substring(0, Math.min(text.length(), 4000)).toLowerCase(Locale.ROOT);
        Lines l;
        if (head.contains("[script info]") || head.contains("[events]") || head.contains("\ndialogue:")) l = Ass.read(rows);
        else if (head.contains("<sami") || head.contains("<sync")) l = new Lines(sami(text), false);
        else {
            int arrows = 0, frames = 0, tenths = 0, seconds = 0, commas = 0;
            for (int n = 0; n < Math.min(rows.length, 400); n++) {
                String r = rows[n];
                if (r.contains("->") && ARROW.matcher(r).matches()) arrows++;
                else if (FRAMES.matcher(r).matches()) frames++;
                else if (TENTHS.matcher(r).matches()) tenths++;
                else if (COMMA.matcher(r).matches()) commas++;
                else if (SECONDS.matcher(r).matches()) seconds++;
            }
            int most = Math.max(arrows, Math.max(Math.max(frames, tenths), Math.max(seconds, commas)));
            if (most == 0) return null;
            l = most == arrows ? new Lines(arrows(rows), false) : most == frames ? frames(rows, perSecond) : most == tenths ? new Lines(tenths(rows), false)
                    : most == commas ? new Lines(commas(rows), false) : new Lines(seconds(rows), false);
        }
        return l == null || l.all.isEmpty() ? null : l;
    }

    /** Hours, minutes, seconds and what's left, which can be tenths, hundredths or thousandths */
    static long time(@Nullable String h, String m, String s, @Nullable String rest) {
        long ms = ((h == null || h.isEmpty() ? 0 : Long.parseLong(h)) * 60 + Long.parseLong(m)) * 60_000 + Long.parseLong(s) * 1000;
        return rest == null || rest.isEmpty() ? ms : ms + Math.round(Long.parseLong(rest) * Math.pow(10, 3 - rest.length()));
    }

    // ---- SubRip and WebVTT: a time, and lines until the next one

    private static List<Line> arrows(String[] rows) {
        List<Line> all = new ArrayList<>();
        for (int n = 0; n < rows.length; n++) {
            Matcher m = rows[n].contains("->") ? ARROW.matcher(rows[n]) : null;
            if (m == null || !m.matches()) continue;
            List<String> said = new ArrayList<>();
            boolean gap = false;
            for (n++; n < rows.length && !(rows[n].contains("->") && ARROW.matcher(rows[n]).matches()); n++) {
                String r = rows[n];
                // Between two of WebVTT there can be a note, or the colors for all of them
                if (gap && (r.startsWith("NOTE") || r.equals("STYLE") || r.equals("REGION"))) {
                    while (n < rows.length && !rows[n].trim().isEmpty() && !rows[n].contains("->")) n++;
                    n--;
                    continue;
                }
                gap = r.trim().isEmpty();
                said.add(r);
            }
            n--;
            // The number or the name of the next one, and the empty lines before that. An empty line in the middle can be meant
            if (n + 1 < rows.length && said.size() > 1 && !said.get(said.size() - 1).trim().isEmpty()
                && (NUMBER.matcher(said.get(said.size() - 1)).matches() || said.get(said.size() - 2).trim().isEmpty())) said.remove(said.size() - 1);
            while (!said.isEmpty() && said.get(said.size() - 1).trim().isEmpty()) said.remove(said.size() - 1);
            while (!said.isEmpty() && said.get(0).trim().isEmpty()) said.remove(0);
            Writer w = new Writer();
            for (int k = 0; k < said.size(); k++) {
                if (k > 0) w.add("\n");
                w.marked(said.get(k).trim());
            }
            settings(m.group(9), w);
            all.add(w.line(time(m.group(1), m.group(2), m.group(3), m.group(4)), time(m.group(5), m.group(6), m.group(7), m.group(8))));
        }
        return all;
    }

    private static final Pattern SETTING = Pattern.compile("(line|position|align):([^\\s,]+)");

    /** "line:10% align:start", behind the time in WebVTT */
    private static void settings(@Nullable String says, Writer w) {
        if (says == null || !says.contains(":")) return;
        int side = 2;
        boolean top = false;
        Matcher m = SETTING.matcher(says);
        while (m.find()) {
            String v = m.group(2);
            try {
                if (m.group(1).equals("align")) side = v.equals("start") || v.equals("left") ? 1 : v.equals("end") || v.equals("right") ? 3 : 2;
                else if (v.endsWith("%")) {
                    float part = Float.parseFloat(v.substring(0, v.length() - 1)) / 100;
                    if (part < 0 || part > 1) continue;
                    if (m.group(1).equals("position")) w.x = part;
                    // Near the bottom that's just the usual place, and somebody may have moved that
                    else if (part < 0.7f) {
                        w.y = part;
                        top = true;
                    }
                } else if (m.group(1).equals("line")) top = Float.parseFloat(v) >= 0;
            } catch (NumberFormatException ignored) {
                // Then without it
            }
        }
        if (w.x == w.x && side == 2 && Math.abs(w.x - 0.5f) < 0.02f) w.x = Float.NaN;
        if (w.place == 0) w.place = (top ? 6 : 0) + side;
    }

    // ---- The older ones: a line in the file for each

    /** MicroDVD: {from}{to}, counted in pictures */
    private static Lines frames(String[] rows, double perSecond) {
        double fps = perSecond > 1 ? perSecond : 24000 / 1001.0;
        boolean says = false;
        List<Line> all = new ArrayList<>();
        for (String r : rows) {
            Matcher m = FRAMES.matcher(r);
            if (!m.matches()) continue;
            if (all.isEmpty() && !says && m.group(1).length() == 1 && (m.group(2).isEmpty() || m.group(2).equals(m.group(1)))) {
                // The first one can say how many there are in a second
                try {
                    double own = Double.parseDouble(m.group(3).trim().replace(',', '.'));
                    if (own > 1 && own < 500) {
                        fps = own;
                        says = true;
                        continue;
                    }
                } catch (NumberFormatException ignored) {
                    // It's just the first line
                }
            }
            Writer w = new Writer();
            w.old(m.group(3));
            all.add(w.line(Math.round(Long.parseLong(m.group(1)) * 1000 / fps), m.group(2).isEmpty() ? 0 : Math.round(Long.parseLong(m.group(2)) * 1000 / fps)));
        }
        return new Lines(all, !says);
    }

    /** MPL2: [from][to], in tenths of a second */
    private static List<Line> tenths(String[] rows) {
        List<Line> all = new ArrayList<>();
        for (String r : rows) {
            Matcher m = TENTHS.matcher(r);
            if (!m.matches()) continue;
            Writer w = new Writer();
            w.old(m.group(3));
            all.add(w.line(Long.parseLong(m.group(1)) * 100, m.group(2).isEmpty() ? 0 : Long.parseLong(m.group(2)) * 100));
        }
        return all;
    }

    /** TMPlayer: only when it begins. A second line can have a line of its own in the file */
    private static List<Line> seconds(String[] rows) {
        List<Line> all = new ArrayList<>();
        Writer w = null;
        long at = -1;
        for (String r : rows) {
            Matcher m = SECONDS.matcher(r);
            if (!m.matches()) continue;
            long now = time(m.group(1), m.group(2), m.group(3), null);
            boolean more = w != null && now == at && m.group(4) != null && !m.group(4).equals("1");
            if (!more) {
                if (w != null) all.add(w.line(at, 0));
                w = new Writer();
            } else w.add("\n");
            w.old(m.group(5));
            at = now;
        }
        if (w != null) all.add(w.line(at, 0));
        // An empty one says when the one before goes
        for (int n = 1; n < all.size(); n++) if (empty(all.get(n).text) && all.get(n - 1).to <= all.get(n - 1).from) all.get(n - 1).to = all.get(n).from;
        return all;
    }

    /** SubViewer */
    private static List<Line> commas(String[] rows) {
        List<Line> all = new ArrayList<>();
        for (int n = 0; n < rows.length; n++) {
            Matcher m = COMMA.matcher(rows[n]);
            if (!m.matches()) continue;
            Writer w = new Writer();
            for (n++; n < rows.length && !rows[n].trim().isEmpty() && !COMMA.matcher(rows[n]).matches(); n++) {
                if (w.length() > 0) w.add("\n");
                w.marked(rows[n].trim().replaceAll("(?i)\\[br\\]", "<br>"));
            }
            n--;
            all.add(w.line(time(m.group(1), m.group(2), m.group(3), m.group(4)), time(m.group(5), m.group(6), m.group(7), m.group(8))));
        }
        return all;
    }

    /** SAMI: each one is there until the next, which can be an empty one */
    private static List<Line> sami(String text) {
        List<Line> all = new ArrayList<>();
        Matcher m = SYNC.matcher(text);
        long from = -1;
        int begin = 0;
        while (true) {
            boolean more = m.find();
            if (from >= 0) {
                String said = text.substring(begin, more ? m.start() : text.length()).replaceAll("(?is)<!--.*?-->|</?(body|sami|sync)[^>]*>", "").replaceAll("\\s+", " ");
                Writer w = new Writer();
                w.marked(said.trim());
                all.add(w.line(from, more ? Long.parseLong(m.group(1)) : 0));
            }
            if (!more) return all;
            from = Math.max(0, Long.parseLong(m.group(1)));
            begin = m.end();
        }
    }

    // ---- Text with marks in it

    /** &lt;i&gt;, {\an8}, and the like */
    private static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z]+)((?:[\\s./][^>]*)?)>|<\\d[\\d:.]*>|\\{(\\\\[^}]*)\\}|&(#?\\w{1,8});"),
            COLOR = Pattern.compile("color\\s*=\\s*[\"']?\\s*(#?\\w+)", Pattern.CASE_INSENSITIVE), CODE = Pattern.compile("^\\{([a-zA-Z]):([^}]*)\\}");
    private static final Set<String> TAGS = new HashSet<>(Arrays.asList(
            "b", "i", "u", "s", "strong", "em", "strike", "del", "font", "c", "v", "lang", "ruby", "rt", "span", "p", "div", "br"));
    private static final Map<String, Integer> COLORS = new HashMap<>();
    private static final Map<String, String> SIGNS = new HashMap<>();

    static {
        String[] c = {"white", "ffffff", "black", "000000", "red", "ff0000", "green", "008000", "lime", "00ff00", "blue", "0000ff", "yellow", "ffff00", "cyan", "00ffff",
                "aqua", "00ffff", "magenta", "ff00ff", "fuchsia", "ff00ff", "gray", "808080", "grey", "808080", "silver", "c0c0c0", "orange", "ffa500", "pink", "ffc0cb",
                "purple", "800080", "navy", "000080", "teal", "008080", "olive", "808000", "maroon", "800000", "brown", "a52a2a", "gold", "ffd700"};
        for (int n = 0; n < c.length; n += 2) COLORS.put(c[n], 0xFF000000 | Integer.parseInt(c[n + 1], 16));
        String[] s = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", "\u00A0", "lrm", "\u200E", "rlm", "\u200F"};
        for (int n = 0; n < s.length; n += 2) SIGNS.put(s[n], s[n + 1]);
    }

    /** "#ffcc00", "ffcc00" or "yellow". 0: none of these */
    static int color(String says) {
        Integer named = COLORS.get(says.toLowerCase(Locale.ROOT));
        if (named != null) return named;
        String hex = says.startsWith("#") ? says.substring(1) : says;
        if (hex.length() == 3) hex = "" + hex.charAt(0) + hex.charAt(0) + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2);
        if (hex.length() == 8) hex = hex.substring(2);
        try {
            return hex.length() == 6 ? 0xFF000000 | Integer.parseInt(hex, 16) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The text of one line, and what each part of it looks like */
    static final class Writer {
        private final StringBuilder text = new StringBuilder();
        private final List<Run> runs = new ArrayList<>();
        private final ArrayDeque<Object[]> open = new ArrayDeque<>();
        private Look now = Look.PLAIN;
        private int since;
        int place;
        float x = Float.NaN, y = Float.NaN;

        void add(String s) {
            text.append(s);
        }

        int length() {
            return text.length();
        }

        Look look() {
            return now;
        }

        void look(Look next) {
            if (next.same(now)) return;
            closeRun();
            now = next;
        }

        private void closeRun() {
            if (text.length() > since && !now.same(Look.PLAIN)) runs.add(new Run(since, text.length(), now));
            since = text.length();
        }

        Line line(long from, long to) {
            closeRun();
            return new Line(from, to, text.toString(), runs, place == 0 ? 2 : place, x, y);
        }

        /** With tags as on a web page. What only looks like one, like "<3", stays as it is */
        void marked(String s) {
            // Left over from another kind
            s = s.replace("\\N", "\n").replace("\\h", "\u00A0");
            Matcher m = TAG.matcher(s);
            int done = 0;
            while (m.find()) {
                if (m.group(2) != null && !TAGS.contains(m.group(2).toLowerCase(Locale.ROOT))) continue;
                String sign = m.group(5) == null ? null : sign(m.group(5));
                if (m.group(5) != null && sign == null) continue;
                add(s.substring(done, m.start()));
                done = m.end();
                if (sign != null) add(sign);
                else if (m.group(4) != null) Ass.override(m.group(4), this, null, 384, 288, 0);
                else if (m.group(2) != null) tag(m.group(2).toLowerCase(Locale.ROOT), !m.group(1).isEmpty(), m.group(3) == null ? "" : m.group(3));
            }
            add(s.substring(done));
        }

        @Nullable
        private static String sign(String name) {
            if (!name.startsWith("#")) return SIGNS.get(name);
            try {
                return new String(Character.toChars(name.startsWith("#x") ? Integer.parseInt(name.substring(2), 16) : Integer.parseInt(name.substring(1))));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        private void tag(String name, boolean closes, String more) {
            if (name.equals("br")) {
                add("\n");
                return;
            }
            if (closes) {
                boolean there = false;
                for (Object[] o : open) there |= o[0].equals(name);
                while (there && !open.isEmpty()) {
                    Object[] o = open.pop();
                    look((Look) o[1]);
                    if (o[0].equals(name)) return;
                }
                return;
            }
            open.push(new Object[]{name, now});
            switch (name) {
                case "b":
                case "strong":
                    look(now.bold(true));
                    break;
                case "i":
                case "em":
                    look(now.italic(true));
                    break;
                case "u":
                    look(now.underline(true));
                    break;
                case "s":
                case "strike":
                case "del":
                    look(now.strike(true));
                    break;
                case "font":
                    Matcher m = COLOR.matcher(more);
                    int c = m.find() ? color(m.group(1)) : 0;
                    if (c != 0) look(now.color(c));
                    break;
                case "c":
                    for (String part : more.split("[.\\s]")) if (COLORS.containsKey(part)) look(now.color(COLORS.get(part)));
                    break;
                default:
            }
        }

        /** The marks from the days of MicroDVD: {y:i} at the beginning, / for slanted, and | for a new line */
        void old(String s) {
            Look all = now;
            String[] rows = s.trim().split("\\|", -1);
            for (int n = 0; n < rows.length; n++) {
                if (n > 0) add("\n");
                String r = rows[n].trim();
                Look here = all;
                for (Matcher m = CODE.matcher(r); m.find(); m = CODE.matcher(r)) {
                    char what = m.group(1).charAt(0);
                    String v = m.group(2);
                    Look next = here;
                    if (what == 'y' || what == 'Y') next = here.bold(here.bold || v.contains("b")).italic(here.italic || v.contains("i"))
                            .underline(here.underline || v.contains("u")).strike(here.strike || v.contains("s"));
                    else if ((what == 'c' || what == 'C') && v.matches("\\$[0-9a-fA-F]{6}")) next = here.color(bgr(Integer.parseInt(v.substring(1), 16)));
                    // A capital letter is for all the lines
                    if (Character.isUpperCase(what)) all = next;
                    here = next;
                    r = r.substring(m.end());
                }
                if (r.startsWith("/")) {
                    here = here.italic(true);
                    r = r.substring(1);
                }
                look(here);
                marked(r);
                look(all);
            }
        }
    }

    /** Blue comes first there */
    static int bgr(int c) {
        return 0xFF000000 | (c & 0xFF) << 16 | c & 0xFF00 | c >> 16 & 0xFF;
    }
}
