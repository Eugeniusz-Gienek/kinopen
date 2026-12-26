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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** How many videos the wide view has in a row, and which ones */
public class ShelfTest {
    @Test
    public void perRow() {
        // A phone standing, lying, and lying with three asked for (a 21:9 one)
        assertEquals(1, Shelf.columns(411, 960, true));
        assertEquals(2, Shelf.columns(960, 411, false));
        assertEquals(3, Shelf.columns(960, 411, true));
        // A tablet
        assertEquals(2, Shelf.columns(800, 1280, false));
        assertEquals(3, Shelf.columns(1280, 800, false));
    }

    @Test
    public void foldersHaveTheirOwnRow() {
        // "Up", a folder, and five videos
        int[] two = Shelf.starts(7, at -> at > 1, 2);
        assertArrayEquals(new int[]{0, 1, 2, 4, 6}, two);
        int[] three = Shelf.starts(7, at -> at > 1, 3);
        assertArrayEquals(new int[]{0, 1, 2, 5}, three);
        assertArrayEquals(new int[0], Shelf.starts(0, at -> true, 2));
        assertArrayEquals(new int[]{0, 2, 3}, Shelf.starts(4, at -> at != 2, 2));
    }

    @Test
    public void whereOneIs() {
        int[] starts = {0, 1, 2, 4, 6};
        int[] rows = {0, 1, 2, 2, 3, 3, 4};
        for (int at = 0; at < rows.length; at++) assertEquals("" + at, rows[at], Shelf.row(starts, at));
        assertEquals(0, Shelf.row(new int[0], 3));
    }
}
