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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class FoldersTest {
    private static String sorted(String... names) {
        List<String> all = new ArrayList<>(Arrays.asList(names));
        all.sort(Folders::compare);
        return String.join(" < ", all);
    }

    @Test
    public void numbersAsPeopleSortThem() {
        assertEquals("Part 2.mp4 < Part 10.mp4 < part 200.mp4", sorted("Part 10.mp4", "part 200.mp4", "Part 2.mp4"));
        assertEquals("a < a1 < a01b < a2 < b", sorted("b", "a2", "a01b", "a1", "a"));
        // Longer than any number type
        assertEquals("20261223192700123456789 < 20261223192700123456790",
                     sorted("20261223192700123456790", "20261223192700123456789"));
        assertEquals("0 < 00 < 1", sorted("1", "00", "0"));
    }

    @Test
    public void lettersWithSomethingOnThem() {
        assertEquals("L clip < Łódź < Luna < M", sorted("M", "Łódź", "Luna", "L clip"));
        assertEquals("Emma < Épica < Żar < Zoo", sorted("Żar", "Zoo", "Épica", "Emma"));
        // Whoever has both always finds them in the same order
        assertEquals("Lza < Łza < Lzb", sorted("Lzb", "Łza", "Lza"));
    }

    @Test
    public void knowsVideosByTheirNames() {
        assertTrue(Folders.isVideo("A - B.MKV"));
        assertTrue(Folders.isVideo("x.m2ts"));
        assertFalse(Folders.isVideo("x.mp3"));
        assertFalse(Folders.isVideo("mp4"));
        assertFalse(Folders.isVideo(".mp4"));
    }

    @Test
    public void foldersFirst() {
        Folders.Item a = Folders.Item.video(new File("/x/a.mp4"), 10, 300), b = Folders.Item.video(new File("/x/b.mp4"), 30, 100),
                     z = Folders.Item.folder(new File("/x/z"), "z");
        for (int by : new int[]{Folders.BY_NAME, Folders.NEWEST, Folders.BIGGEST}) {
            List<Folders.Item> all = new ArrayList<>(Arrays.asList(b, a, z));
            all.sort(Folders.order(by));
            assertEquals(Arrays.asList(z, by == Folders.BIGGEST ? b : a, by == Folders.BIGGEST ? a : b), all);
        }
    }
}
