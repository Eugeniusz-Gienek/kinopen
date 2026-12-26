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

import java.io.File;

public class PlaceTest {
    private static void is(String usual, String path) {
        assertEquals(path, new File(usual), Place.usual(path));
    }

    /** What Android says about a file that's open, and how apps get there */
    @Test
    public void findsTheWay() {
        is("/storage/emulated/0/Movies/a b.mkv", "/storage/emulated/0/Movies/a b.mkv");
        is("/storage/emulated/0/Movies/a.mkv", "/data/media/0/Movies/a.mkv");
        is("/storage/emulated/0/Movies/a.mkv", "/mnt/user/0/emulated/0/Movies/a.mkv");
        is("/storage/emulated/10/a.mkv", "/mnt/pass_through/10/emulated/10/a.mkv");
        is("/storage/emulated/0/a.mkv", "/mnt/runtime/default/emulated/0/a.mkv");
        is("/storage/1234-ABCD/Films/a.mkv", "/mnt/media_rw/1234-ABCD/Films/a.mkv");
        is("/storage/1234-ABCD/a.mkv", "/mnt/user/0/1234-ABCD/a.mkv");
        is("/storage/1234-ABCD/a.mkv", "/storage/1234-ABCD/a.mkv");
        for (String p : new String[]{"/data/user/0/some.app/cache/a.mkv", "pipe:[1234]", "/mnt/appfuse/10123_4/5", "/dev/ashmem", "/proc/1/fd/3"}) assertNull(p, Place.usual(p));
    }

    @Test
    public void keepsTheEnd() {
        assertEquals("Holiday.mkv", SaveActivity.withEnd("Holiday", "film.mkv"));
        assertEquals("Holiday.mkv", SaveActivity.withEnd("Holiday.mkv", "film.mkv"));
        assertEquals("Holiday.MKV", SaveActivity.withEnd("Holiday.MKV", "film.mkv"));
        assertEquals("Holiday 1.2.mkv", SaveActivity.withEnd("Holiday 1.2", "film.mkv"));
        assertEquals("A_B.png", SaveActivity.withEnd("A/B", "x 0-02.000.png"));
        // Nothing, or just the end, is no name
        assertEquals("film.mkv", SaveActivity.withEnd("  ", "film.mkv"));
        assertEquals("film.mkv", SaveActivity.withEnd(".mkv", "film.mkv"));
        assertEquals("film", SaveActivity.withEnd("film", "film"));
    }
}
