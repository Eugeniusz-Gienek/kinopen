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

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Playlists as nearly all players write them: one file or address in each line, and remarks that begin with "#". Kinopen
 * has a remark of its own, for where a video on a server is. Others just don't read it.
 */
final class M3u {
    /** Nobody has more than that */
    static final int MOST_BYTES = 8 << 20, MOST = 10_000;
    private static final String HEAD = "#EXTM3U", NAME = "#PLAYLIST:", ABOUT = "#EXTINF:", OWN = "#KINOPEN:", STREAM = "#EXT-X-";

    static final class Line {
        final String path;
        @Nullable final String title;
        /** 0: it doesn't say */
        final long ms;
        /** Kinopen's own address for it */
        @Nullable final String own;

        Line(String path, @Nullable String title, long ms, @Nullable String own) {
            this.path = path;
            this.title = title;
            this.ms = ms;
            this.own = own;
        }
    }

    @Nullable final String name;
    final List<Line> lines;
    /** It has the pieces of one video from the internet, and isn't a list of videos */
    final boolean stream;

    private M3u(@Nullable String name, List<Line> lines, boolean stream) {
        this.name = name;
        this.lines = lines;
        this.stream = stream;
    }

    /** Old: the characters it has if it's one of the old ones that don't say it */
    static M3u read(byte[] file, Charset old) {
        List<Line> lines = new ArrayList<>();
        String name = null, title = null, own = null;
        long ms = 0;
        boolean stream = false;
        for (String line : text(file, old).split("[\r\n]+")) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (!line.startsWith("#")) {
                if (lines.size() < MOST) lines.add(new Line(line, title, ms, own));
                title = own = null;
                ms = 0;
            } else if (line.startsWith(ABOUT)) {
                int comma = comma(line);
                String t = comma < 0 ? "" : line.substring(comma + 1).trim();
                title = t.isEmpty() ? null : t;
                ms = seconds(line.substring(ABOUT.length(), comma < 0 ? line.length() : comma)) * 1000;
            } else if (line.startsWith(NAME)) name = line.substring(NAME.length()).trim();
            else if (line.startsWith(OWN)) own = line.substring(OWN.length()).trim();
            else if (line.startsWith(STREAM)) stream = true;
        }
        return new M3u(name == null || name.isEmpty() ? null : name, lines, stream);
    }

    /** The one before the title: there can be others between quotation marks */
    private static int comma(String line) {
        boolean quoted = false;
        for (int n = 0; n < line.length(); n++) {
            char c = line.charAt(n);
            if (c == '"') quoted = !quoted;
            else if (c == ',' && !quoted) return n;
        }
        return line.indexOf(',');
    }

    private static long seconds(String s) {
        int end = 0;
        while (end < s.length() && end < 9 && s.charAt(end) >= '0' && s.charAt(end) <= '9') end++;
        return end == 0 ? 0 : Long.parseLong(s.substring(0, end));
    }

    private static String text(byte[] b, Charset old) {
        if (b.length > 1 && (b[0] == (byte) 0xFF && b[1] == (byte) 0xFE || b[0] == (byte) 0xFE && b[1] == (byte) 0xFF)) return new String(b, StandardCharsets.UTF_16);
        int from = b.length > 2 && b[0] == (byte) 0xEF && b[1] == (byte) 0xBB && b[2] == (byte) 0xBF ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b, from, b.length - from)).toString();
        } catch (CharacterCodingException e) {
            return new String(b, old);
        }
    }

    /** What Windows used there before everybody took UTF-8 */
    static Charset old(String language) {
        String name;
        switch (language.toLowerCase(Locale.ROOT)) {
            case "pl": case "cs": case "sk": case "hu": case "sl": case "hr": case "ro":
                name = "windows-1250";
                break;
            case "uk": case "bg": case "sr":
                name = "windows-1251";
                break;
            case "el":
                name = "windows-1253";
                break;
            case "tr":
                name = "windows-1254";
                break;
            case "lt": case "lv": case "et":
                name = "windows-1257";
                break;
            default:
                name = "windows-1252";
        }
        return Charset.isSupported(name) ? Charset.forName(name) : StandardCharsets.ISO_8859_1;
    }

    static byte[] write(@Nullable String name, List<Line> lines) {
        StringBuilder b = new StringBuilder(HEAD).append('\n');
        if (name != null) b.append(NAME).append(oneLine(name)).append('\n');
        for (Line l : lines) {
            if (l.title != null || l.ms > 0) b.append(ABOUT).append(l.ms > 0 ? l.ms / 1000 : -1).append(',').append(l.title == null ? "" : oneLine(l.title)).append('\n');
            if (l.own != null) b.append(OWN).append(l.own).append('\n');
            // Otherwise it would be a remark
            b.append(l.path.startsWith("#") ? "./" : "").append(oneLine(l.path)).append('\n');
        }
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String oneLine(String s) {
        return s.replaceAll("[\r\n]+", " ");
    }

    // ---- Where a line leads to

    /** "http://...", "smb://...": not a file in some folder. A single letter is a drive of Windows */
    static boolean isAddress(String path) {
        int at = path.indexOf("://");
        return at > 1 && path.substring(0, at).matches("[A-Za-z][A-Za-z0-9+.-]*");
    }

    /** With the slashes the rest of the world uses. A name on Linux can have such a character in it, so only if there's no other one */
    static String slashes(String path) {
        return path.indexOf('\\') >= 0 && path.indexOf('/') < 0 ? path.replace('\\', '/') : path;
    }

    /** "Song%20one.mkv", as VLC writes them: true if somebody seems to have done that with all of it */
    static boolean isEncoded(String path) {
        return path.matches("[\\x21-\\x7E]*%[0-9A-Fa-f]{2}[\\x21-\\x7E]*") && !path.matches(".*%(?![0-9A-Fa-f]{2}).*");
    }

    /** The names on the way to it, from the top or from where the folder's own way begins. Null: it leads out of there */
    @Nullable
    static List<String> way(List<String> folder, String path) {
        List<String> all = path.startsWith("/") ? new ArrayList<>() : new ArrayList<>(folder);
        for (String step : path.split("/")) {
            if (step.isEmpty() || step.equals(".")) continue;
            if (!step.equals("..")) all.add(step);
            else if (all.isEmpty()) return null;
            else all.remove(all.size() - 1);
        }
        return all.isEmpty() ? null : all;
    }
}
