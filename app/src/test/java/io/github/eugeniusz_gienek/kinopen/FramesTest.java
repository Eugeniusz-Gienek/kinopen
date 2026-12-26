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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FramesTest {
    private static final long OFFSET = 1_000_000_000_000L;
    private final Frames f = new Frames();

    private void comes(long offset, long... times) {
        for (long t : times) f.comes(offset + t, offset);
    }

    /** As a decoder wants them, and not as they're shown */
    @Test
    public void knowsThemInOrder() {
        f.stream(OFFSET);
        f.restart(OFFSET, OFFSET, true);
        comes(OFFSET, 0, 160_000, 80_000, 40_000, 120_000, 320_000, 240_000);
        f.shows(120_000, OFFSET);
        assertEquals(120_000, f.shown());
        assertEquals(0, f.shownFrom());
        assertArrayEquals(new long[]{80_000}, f.before(f.shown(), 1));
        assertArrayEquals(new long[]{80_000, 40_000, 0}, f.before(f.shown(), 300));
        assertEquals(160_000, f.after(f.shown()));
        assertEquals(2, f.count(40_000, 120_000));
        assertEquals(0, f.count(120_000, 40_000));
        assertFalse(f.isLast(320_000));
        f.end();
        assertTrue(f.isLast(320_000));
        assertFalse(f.isLast(240_000));
    }

    @Test
    public void startsAgainWithAFullOne() {
        f.stream(OFFSET);
        f.restart(OFFSET, OFFSET, true);
        comes(OFFSET, 0, 40_000, 80_000);
        f.end();
        // Only another place to wait for
        f.restart(OFFSET + 41_000, OFFSET, false);
        f.shows(80_000, OFFSET);
        assertEquals(41_000, f.shownFrom());
        assertArrayEquals(new long[]{40_000, 0}, f.before(80_000, 9));
        // The decoder has forgotten all the others, and there can be some in between
        f.restart(OFFSET + 5_000_000, OFFSET, true);
        comes(OFFSET, 4_960_000, 5_000_000);
        f.shows(5_000_000, OFFSET);
        assertArrayEquals(new long[]{4_960_000}, f.before(5_000_000, 9));
        assertFalse(f.isLast(5_000_000));
    }

    /** The decoder is at the next video already while the last pictures of this one are still to come */
    @Test
    public void keepsTwoVideosApart() {
        long next = OFFSET + 200_000;
        f.stream(OFFSET);
        comes(OFFSET, 0, 40_000, 80_000);
        f.stream(next);
        comes(next, 0, 33_000);
        f.shows(40_000, OFFSET);
        assertEquals(40_000, f.shown());
        assertFalse(f.isLast(40_000));
        assertTrue(f.isLast(80_000));
        assertArrayEquals(new long[]{0}, f.before(40_000, 9));
        f.shows(33_000, next);
        assertEquals(33_000, f.shown());
        assertArrayEquals(new long[]{0}, f.before(33_000, 9));
    }

    @Test
    public void leavesOutWhatTheDecoderNeverGives() {
        f.stream(OFFSET);
        comes(OFFSET, 0, 40_000, 80_000, 120_000);
        f.shows(120_000, OFFSET);
        f.forget(40_000, 120_000);
        assertArrayEquals(new long[]{0}, f.before(120_000, 9));
        // Not when it gets them again, either
        f.restart(OFFSET, OFFSET, true);
        comes(OFFSET, 0, 40_000, 80_000, 120_000);
        assertArrayEquals(new long[]{0}, f.before(120_000, 9));
    }
}
