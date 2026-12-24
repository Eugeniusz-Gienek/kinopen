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

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

/**
 * What a video is called, from the file Kodi and others have next to it: "Song.nfo" for "Song.mkv", or "movie.nfo" for the
 * only video in a folder. The rest of it isn't used.
 */
final class Nfo {
    /** They have a few kB. What's bigger is something else */
    static final long MOST_BYTES = 256 << 10;
    private static final int MOST_CHARS = 300;
    private static final String END = ".nfo";

    private Nfo() { }

    static boolean is(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(END);
    }

    /** There: those in the same folder by their names in lower case. Videos: how many of them */
    @Nullable
    static <T> T find(String video, Map<String, T> there, int videos) {
        String n = video.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        T t = there.get((dot > 0 ? n.substring(0, dot) : n) + END);
        return t != null || videos > 1 ? t : there.get("movie" + END);
    }

    /** "Artist – Title (1999)", "Series 1×02 – Title" or "Title (1999)". Null: nothing in there, or nothing that isn't in the file's name, too */
    @Nullable
    static String title(byte[] file, String name) {
        // Nobody needs that in here, and it's the way to make a small file a huge one
        if (new String(file, StandardCharsets.ISO_8859_1).contains("<!ENTITY")) return null;
        Reader r = new Reader();
        try {
            SAXParserFactory.newInstance().newSAXParser().parse(new InputSource(new ByteArrayInputStream(file)), r);
        } catch (SAXException e) {
            // Kodi allows an address after the end, and that's no XML. Before the end it's broken
            if (!r.ended) return null;
        } catch (ParserConfigurationException | IOException | RuntimeException e) {
            return null;
        }
        String title = r.one("title");
        if (title == null) return null;
        String who = String.join(", ", r.all("artist")), series = r.one("showtitle"), season = r.one("season"), episode = r.one("episode"), year = r.one("year");
        String says = title;
        if (series != null || (season != null && episode != null)) {
            String number = season != null && episode != null ? " " + season + "×" + (episode.length() < 2 ? "0" : "") + episode : "";
            says = ((series == null ? "" : series) + number).trim() + " – " + title;
        } else if (!who.isEmpty()) says = who + " – " + title;
        if (!tells(says, name)) return null;
        return year != null && year.matches("[1-9][0-9]{3}") ? says + " (" + year + ")" : says;
    }

    /** Is there a word in it that the name of the file doesn't have? */
    private static boolean tells(String says, String name) {
        String there = " " + plain(name) + " ";
        for (String word : plain(says).split(" ")) if (!word.isEmpty() && !there.contains(word)) return true;
        return false;
    }

    private static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("['’]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** Only what's right below the first element: there are titles further down, too, of other things */
    private static final class Reader extends DefaultHandler {
        private final Map<String, List<String>> found = new HashMap<>();
        private final StringBuilder text = new StringBuilder();
        private int depth;
        boolean ended;

        List<String> all(String name) {
            List<String> l = found.get(name);
            return l == null ? new ArrayList<>() : l;
        }

        @Nullable
        String one(String name) {
            List<String> l = all(name);
            return l.isEmpty() ? null : l.get(0);
        }

        @Override
        public void startElement(String uri, String local, String name, Attributes a) {
            depth++;
            text.setLength(0);
        }

        @Override
        public void characters(char[] c, int from, int count) {
            if (depth == 2 && text.length() < MOST_CHARS) text.append(c, from, Math.min(count, MOST_CHARS - text.length()));
        }

        @Override
        public void endElement(String uri, String local, String name) {
            String t = text.toString().replaceAll("\\s+", " ").trim();
            if (depth == 2 && !t.isEmpty()) found.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(t);
            text.setLength(0);
            if (--depth == 0) ended = true;
        }

        /** Nothing else is ever opened */
        @Override
        public InputSource resolveEntity(String publicId, String systemId) {
            return new InputSource(new ByteArrayInputStream(new byte[0]));
        }
    }
}
