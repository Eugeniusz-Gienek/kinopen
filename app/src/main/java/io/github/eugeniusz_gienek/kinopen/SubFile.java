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

import android.net.Uri;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A file with subtitles: what its name says about which video it's for, and in which language */
final class SubFile {
    /** How sure it is that it belongs to the video */
    static final int NO = 0, MAYBE = 1, YES = 2;

    final Uri uri;
    final String name;
    final int fits;
    /** "pl", or null if the name doesn't say it */
    @Nullable final String language;
    /** Only signs and foreign words, for those who understand the rest */
    final boolean forced;

    /** It's called like the video. The others only happen to be near it */
    private final boolean named;

    private SubFile(Uri uri, String name, int fits, @Nullable String language, boolean forced, boolean named) {
        this.named = named;
        this.uri = uri;
        this.name = name;
        this.fits = fits;
        this.language = language;
        this.forced = forced;
    }

    /** Alone: it's the only video there */
    static SubFile of(Uri uri, String name, String video, boolean alone) {
        Says s = says(name, video, alone);
        return new SubFile(uri, name, s.fits, s.language, s.forced, name.toLowerCase(Locale.ROOT).startsWith(without(video).toLowerCase(Locale.ROOT)));
    }

    /** "Polish", or the file's name if that doesn't say it */
    String title(Locale in) {
        return language == null ? name : called(language, in);
    }

    static String called(String language, Locale in) {
        String s = Locale.forLanguageTag(language).getDisplayName(in);
        return s.isEmpty() ? language : s.substring(0, 1).toUpperCase(in) + s.substring(1);
    }

    // ---- Which files these are

    private static final Set<String> ENDS = new HashSet<>(Arrays.asList("srt", "ass", "ssa", "vtt", "sub", "smi", "sami", "mpl", "mpl2", "txt")),
            FOLDERS = new HashSet<>(Arrays.asList("subs", "sub", "subtitles", "subtitle", "napisy", "субтитри", "untertitel", "titulky", "feliratok", "legendas", "titles"));

    static boolean is(String name) {
        return ENDS.contains(end(name)) && !name.startsWith(".");
    }

    /** One of these can be anything. It has to have the video's name */
    private static boolean vague(String name) {
        return end(name).equals("txt");
    }

    static boolean isFolder(String name) {
        return FOLDERS.contains(name.toLowerCase(Locale.ROOT));
    }

    static String end(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static String without(String name) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }

    // ---- What a name says

    static final class Says {
        int fits;
        @Nullable String language;
        boolean forced;
    }

    private static final Pattern EPISODE = Pattern.compile("(?i)(?:^|[^a-z0-9])s?(\\d{1,2})[\\s._-]*[ex](\\d{1,3})(?!\\d)");

    static Says says(String name, String video, boolean alone) {
        Says s = new Says();
        String own = without(name).toLowerCase(Locale.ROOT), film = without(video).toLowerCase(Locale.ROOT);
        String rest;
        if (own.equals(film)) {
            s.fits = YES;
            return s;
        }
        if (own.startsWith(film) && !Character.isLetterOrDigit(own.charAt(film.length()))) {
            s.fits = YES;
            rest = own.substring(film.length());
        } else {
            rest = null;
            String a = bare(own), b = bare(film);
            Matcher x = EPISODE.matcher(own), y = EPISODE.matcher(film);
            boolean episodes = x.find() && y.find(), same = episodes && Integer.parseInt(x.group(1)) == Integer.parseInt(y.group(1)) && Integer.parseInt(x.group(2)) == Integer.parseInt(y.group(2));
            // Whatever they have in common, it's for another one
            if (episodes && !same) return s;
            if (!b.isEmpty() && (a.startsWith(b) || same || a.length() > 5 && b.startsWith(a))) s.fits = vague(name) && !a.startsWith(b) ? NO : YES;
            else if (alone && !vague(name)) s.fits = YES;
            else s.fits = vague(name) ? NO : MAYBE;
        }
        // Behind the video's name nearly everything is about the language. Otherwise it's only the last word or the one before, and not a short one: "This is it"
        String[] words = (rest != null ? rest : own).split("[^\\p{L}\\p{M}\\d]+");
        for (int n = words.length - 1; n >= (rest != null ? 0 : Math.max(0, words.length - 2)); n--) {
            String w = words[n];
            if (w.equals("forced")) s.forced = true;
            if (s.language != null || w.isEmpty() || rest == null && w.length() < 3 && n < words.length - 1) continue;
            // "movie.en.hi.srt": for those who don't hear well
            if (w.equals("hi") && n > 0 && Names.OF.containsKey(words[n - 1])) continue;
            s.language = Names.OF.get(w);
            if (s.language == null) continue;
            String before = n > 0 ? words[n - 1] : "";
            if (w.equals("br") || w.equals("pt") && n + 1 < words.length && words[n + 1].equals("br")) s.language = "pt-BR";
            if ((w.equals("hans") || w.equals("hant")) && before.equals("zh")) s.language = "zh-" + (w.equals("hans") ? "Hans" : "Hant");
        }
        return s;
    }

    private static String bare(String s) {
        return s.replaceAll("[^\\p{L}\\p{M}\\d]+", "");
    }

    /** Languages by all that people call them in a file's name. Only made when it's needed */
    private static final class Names {
        static final Map<String, String> OF = new HashMap<>();

        static {
            for (String code : Locale.getISOLanguages()) {
                Locale l = new Locale(code);
                String tag = l.toLanguageTag();
                put(code, tag);
                try {
                    put(l.getISO3Language(), tag);
                } catch (java.util.MissingResourceException ignored) {
                    // It only has the short one
                }
                put(l.getDisplayLanguage(Locale.ENGLISH), tag);
                put(l.getDisplayLanguage(l), tag);
            }
            // The other set of three letters, and what people write instead
            String[] more = {"ger", "de", "fre", "fr", "cze", "cs", "dut", "nl", "gre", "el", "rum", "ro", "slo", "sk", "chi", "zh", "per", "fa", "alb", "sq", "arm", "hy", "baq", "eu", "bur", "my",
                    "geo", "ka", "ice", "is", "mac", "mk", "may", "ms", "tib", "bo", "wel", "cy", "scr", "hr", "scc", "sr", "cz", "cs", "ua", "uk", "gr", "el", "jp", "ja", "kr", "ko", "cn", "zh", "se", "sv",
                    "dk", "da", "nor", "nb", "no", "nb", "pob", "pt-BR", "pb", "pt-BR", "br", "pt-BR", "brazilian", "pt-BR", "chs", "zh-Hans", "cht", "zh-Hant", "hans", "zh-Hans", "hant", "zh-Hant", "esp", "es", "castellano", "es",
                    "latino", "es", "napisy", "pl", "eng", "en"};
            for (int n = 0; n < more.length; n += 2) OF.put(more[n], more[n + 1]);
        }

        private static void put(String name, String tag) {
            String n = name.toLowerCase(Locale.ROOT);
            if (!n.isEmpty() && !n.contains(" ")) OF.putIfAbsent(n, tag);
        }
    }

    // ---- The one to begin with

    /**
     * Wanted: the languages somebody understands, the best one first. Null: none of them is for the video for sure, or they're
     * all in languages nobody has asked for
     */
    @Nullable
    static SubFile best(List<SubFile> all, Collection<String> wanted) {
        SubFile best = null;
        int least = Integer.MAX_VALUE;
        for (SubFile f : all) {
            if (f.fits != YES) continue;
            int far = wanted.size();
            if (f.language != null) {
                int n = 0;
                far = -1;
                for (String w : wanted) {
                    if (same(w, f.language)) {
                        far = n;
                        break;
                    }
                    n++;
                }
                if (far < 0) continue;
            }
            far = far * 2 + (f.forced ? 1000 : 0);
            if (far >= least) continue;
            least = far;
            best = f;
        }
        return best;
    }

    /** "pt-BR" is good for somebody who wants "pt" */
    static boolean same(String a, String b) {
        return Locale.forLanguageTag(a).getLanguage().equals(Locale.forLanguageTag(b).getLanguage());
    }

    /** Those for the video first, and in there as people sort */
    static void sort(List<SubFile> all) {
        List<SubFile> s = new ArrayList<>(all);
        s.sort((a, b) -> a.fits != b.fits ? b.fits - a.fits : a.named != b.named ? (a.named ? -1 : 1) : a.forced != b.forced ? (a.forced ? 1 : -1) : Folders.compare(a.name, b.name));
        all.clear();
        all.addAll(s);
    }
}
