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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class WhereTest {
    private static final String PHONE = "/storage/emulated/0", MUSIC = PHONE + "/Movies/Music videos", CARD = "/storage/1234-5678";
    private static final List<String> ROOTS = Arrays.asList(PHONE, CARD);

    @Test
    public void everywhereAtFirst() {
        Where w = new Where();
        assertTrue(w.has(PHONE));
        assertTrue(w.has(MUSIC));
        assertEquals(Where.ALL, w.of(PHONE));
        assertTrue(w.marked(false).isEmpty());
    }

    @Test
    public void everythingButSome() {
        Where w = new Where().with(PHONE + "/DCIM", false);
        assertFalse(w.has(PHONE + "/DCIM"));
        assertFalse(w.enters(PHONE + "/DCIM/Camera"));
        assertTrue(w.has(MUSIC));
        // Only looks similar
        assertTrue(w.has(PHONE + "/DCIM 2"));
        assertEquals(Where.SOME, w.of(PHONE));
        assertEquals(Where.NONE, w.of(PHONE + "/DCIM"));
        assertEquals(Where.ALL, w.of(MUSIC));
    }

    @Test
    public void onlySome() {
        Where w = new Where().with(PHONE, false).with(MUSIC, true);
        assertTrue(w.has(MUSIC + "/Within Temptation"));
        assertFalse(w.has(PHONE + "/Movies"));
        // It's on the way there
        assertTrue(w.enters(PHONE + "/Movies"));
        assertFalse(w.enters(PHONE + "/Download"));
        assertEquals(Where.SOME, w.of(PHONE));
        assertEquals(Collections.singletonList(MUSIC), w.marked(true));
        assertTrue(w.has(CARD));
    }

    @Test
    public void aFolderTakesEverythingInItAlong() {
        Where w = new Where().with(MUSIC, false).with(PHONE + "/Movies", false).with(PHONE + "/Movies", true);
        assertTrue(w.has(MUSIC));
        assertEquals(Where.ALL, w.of(PHONE));
        // Back to how it was: nothing left of it
        assertTrue(w.marked(true).isEmpty() && w.marked(false).isEmpty());
    }

    @Test
    public void knowsWhenThereIsMoreToSearch() {
        Where all = new Where(), some = all.with(PHONE, false).with(MUSIC, true);
        assertTrue(all.wider(some, ROOTS));
        assertFalse(some.wider(all, ROOTS));
        assertFalse(some.wider(some, ROOTS));
        assertTrue(some.with(PHONE + "/DCIM", true).wider(some, ROOTS));
        assertTrue(all.wider(all.with(MUSIC, false), ROOTS));
    }
}
