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

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

public class LetterTest {
    /** Folders begin with a slash here */
    private static String of(String... names) {
        return Letter.of(names.length, n -> names[n].replace("/", ""), n -> names[n].startsWith("/")).toString();
    }

    @Test
    public void eachOnceAndWhereItBegins() {
        assertEquals("[#0, A2, B4]", of("(live) x", "2 fast", "a", "Abc", "b"));
        assertEquals("[]", of());
    }

    @Test
    public void foldersHaveTheirOwn() {
        assertEquals("[/A0, /Z1, A2, Z3]", of("/album", "/Zoo", "abc", "z"));
        // Nothing to tell apart
        assertEquals("[A0, Z1]", of("/album", "/Zoo"));
    }

    @Test
    public void lettersWithSomethingOnThem() {
        assertEquals("L", Letter.first("Łzy"));
        assertEquals("Z", Letter.first("  żółć"));
        assertEquals("O", Letter.first("Øystein"));
        // Another letter, and not one with something on it
        assertEquals("Й", Letter.first("йорк"));
        assertEquals("Ї", Letter.first("їжак"));
        assertEquals("#", Letter.first("…"));
        assertEquals("#", Letter.first(""));
    }

    /** One a day from this day on, as a camera calls them */
    private static List<String> filmed(String form, int year, int month, int count) {
        List<String> all = new ArrayList<>();
        for (int n = 0; n < count; n++) all.add(String.format(Locale.ROOT, form, year + (month - 1 + n / 28) / 12, (month - 1 + n / 28) % 12 + 1, n % 28 + 1));
        return all;
    }

    @Test
    public void datesInsteadOfOneLetterForAll() {
        List<String> all = new ArrayList<>(Arrays.asList("/Slow", "1st try.mp4"));
        all.addAll(filmed("%d%02d%02d_120630.mp4", 2025, 11, 70));
        all.add("Zoo.mp4");
        assertEquals("[/S0, #1, 202511@2, 202512@30, 202601@58, Z72]", of(all.toArray(new String[0])));
        // A few days only: each one of them
        assertEquals("[2026:0, 20260928@0, 20261001@9, 20261002@18]", of(IntStream.range(0, 27).mapToObj(n -> "VID_2026" + (n < 9 ? "0928" : n < 18 ? "1001" : "1002") + "_1" + n + ".mp4").toArray(String[]::new)));
        // Months of one year, and days of one month
        assertEquals("[2026:0, 202603@0, 202604@28, 202605@56]", of(filmed("%d%02d%02d_120630.mp4", 2026, 3, 70).toArray(new String[0])));
        assertEquals("[2026:0, 202609:0, 20260901@0, 20260902@13]", of(IntStream.range(0, 26).mapToObj(n -> "2026090" + (1 + n / 13) + "_1200" + (10 + n) + ".mp4").toArray(String[]::new)));
        // Too few to need it
        assertEquals("[#0]", of(filmed("%d-%02d-%02d.mp4", 2025, 1, 20).toArray(new String[0])));
        // In no order: a concert each, and the date only somewhere behind the name
        assertEquals("[S0]", of(IntStream.range(0, 40).mapToObj(n -> "Song " + (char) ('a' + n) + " 20" + (10 + n * 7 % 16) + "-05-01.mp4").toArray(String[]::new)));
    }

    /** Sorted by when they were made, the newest first */
    @Test
    public void datesOfTheFiles() {
        int[] days = {0, 20260904, 20260904, 20260901, 20241231};
        assertEquals("[/A0, 20260904@1, 20260901@3, 20241231@4]", Letter.of(5, n -> "A" + n, n -> n == 0, n -> days[n]).toString());
    }

    @Test
    public void findsTheDate() {
        for (String name : new String[]{"20260904_120630.mp4", "VID_20260904_120630.mp4", "PXL_20260904_120630123.mp4", "2026-09-04 12.06.mp4", "IMG-20260904-WA0001.mp4", "20260904120630.mp4", "2026_09_04.mkv"})
            assertEquals(name, 20260904, Letter.date(name));
        for (String name : new String[]{"1920x1080.mp4", "20261304.mp4", "2026-0904.mp4", "120260904.mp4", "Blade Runner 2049.mkv", "202609041.mp4", ""}) assertEquals(name, 0, Letter.date(name));
    }
}
