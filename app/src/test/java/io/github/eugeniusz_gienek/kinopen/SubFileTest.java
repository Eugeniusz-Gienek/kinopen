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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class SubFileTest {
    private static String says(String name, String video, boolean alone) {
        SubFile.Says s = SubFile.says(name, video, alone);
        return (s.fits == SubFile.YES ? "yes" : s.fits == SubFile.MAYBE ? "maybe" : "no") + " " + s.language + (s.forced ? " forced" : "");
    }

    private static String says(String name) {
        return says(name, "Movie.2019.mkv", false);
    }

    @Test
    public void theVideosNameAndALanguage() {
        assertEquals("yes null", says("Movie.2019.srt"));
        assertEquals("yes null", says("movie.2019.SRT"));
        assertEquals("yes pl", says("Movie.2019.pl.srt"));
        assertEquals("yes pl", says("Movie.2019_pol.srt"));
        assertEquals("yes uk", says("Movie.2019_ukr.srt"));
        assertEquals("yes uk", says("Movie.2019.ua.srt"));
        assertEquals("yes en", says("Movie.2019.English.srt"));
        assertEquals("yes pl", says("Movie.2019.Polski.ass"));
        assertEquals("yes pl", says("Movie.2019 - napisy.txt"));
        assertEquals("yes de", says("Movie.2019.ger.srt"));
        assertEquals("yes en forced", says("Movie.2019.en.forced.srt"));
        assertEquals("yes en", says("Movie.2019.en.hi.srt"));
        assertEquals("yes hi", says("Movie.2019.hi.srt"));
        assertEquals("yes pt-BR", says("Movie.2019.pt-BR.srt"));
        assertEquals("yes pt", says("Movie.2019.pt.srt"));
        assertEquals("yes zh-Hant", says("Movie.2019.zh-Hant.srt"));
        assertEquals("yes null", says("Movie.2019.1080p.srt"));
    }

    @Test
    public void otherNames() {
        assertEquals("maybe null", says("Something else.srt"));
        assertEquals("yes null", says("Something else.srt", "Movie.2019.mkv", true));
        assertEquals("maybe pl", says("Something else.pl.srt"));
        assertEquals("yes en", says("2_English.srt", "Movie.2019.mkv", true));
        // Words of a title aren't languages
        assertEquals("maybe null", says("This is another.srt"));
        // A text can be anything
        assertEquals("no null", says("Read me.txt"));
        assertEquals("no null", says("Read me.txt", "Movie.2019.mkv", true));
        assertEquals("yes null", says("Movie 2019.txt"));
        assertEquals("yes null", says("movie_2019.sub"));
    }

    @Test
    public void episodes() {
        assertEquals("yes pl", says("the.show.1x02.pl.srt", "The Show - S01E02 - Its name.mkv", false));
        assertEquals("no null", says("The Show S01E03.srt", "The Show S01E02.mkv", false));
        assertEquals("no null", says("The Show S01E03.srt", "The Show S01E02.mkv", true));
        assertEquals("yes null", says("The Show S01E02.srt", "The Show S01E02 720p.mkv", false));
    }

    private static SubFile best(String video, List<String> wanted, String... names) {
        List<SubFile> all = new ArrayList<>();
        for (String n : names) all.add(SubFile.of(null, n, video, false));
        SubFile.sort(all);
        return SubFile.best(all, wanted);
    }

    @Test
    public void theOneToBeginWith() {
        List<String> polish = Arrays.asList("pl", "en");
        assertEquals("a.pl.srt", best("a.mkv", polish, "a.en.srt", "a.pl.srt", "a.srt", "b.pl.srt").name);
        assertEquals("a.en.srt", best("a.mkv", polish, "a.en.srt", "a.de.srt", "a.srt").name);
        assertEquals("a.srt", best("a.mkv", polish, "a.de.srt", "a.srt").name);
        assertEquals("a.pl.srt", best("a.mkv", polish, "a.pl.forced.srt", "a.pl.srt").name);
        // Nobody has asked for it
        assertNull(best("a.mkv", polish, "a.de.srt"));
        assertNull(best("a.mkv", polish, "b.srt", "b.pl.srt"));
        assertEquals("a.pt-BR.srt", best("a.mkv", Arrays.asList("pt"), "a.pt-BR.srt").name);
    }

    @Test
    public void whichFiles() {
        for (String s : new String[]{"a.srt", "a.SRT", "a.ass", "a.sub", "a.txt", "a.smi"}) assertEquals(s, true, SubFile.is(s));
        for (String s : new String[]{"a.mkv", ".a.srt", "a", "a.idx", "srt"}) assertEquals(s, false, SubFile.is(s));
        assertEquals(true, SubFile.isFolder("Subs"));
        assertEquals(true, SubFile.isFolder("Napisy"));
        assertEquals(false, SubFile.isFolder("Movies"));
    }
}
