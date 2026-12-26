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
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HdrTest {
    /** Red, green and blue as they are in the video, from 0 to 1 */
    private static int[] of(boolean hlg, double r, double g, double b) {
        int[] p = {(int) Math.round(r * 1023) | (int) Math.round(g * 1023) << 10 | (int) Math.round(b * 1023) << 20 | 3 << 30};
        new Hdr.Curves(hlg).ordinary(p);
        assertTrue(p[0] >>> 24 == 255);
        return new int[]{p[0] & 255, p[0] >> 8 & 255, p[0] >> 16 & 255};
    }

    private static void near(int[] want, int[] is) {
        for (int n = 0; n < 3; n++) assertTrue(java.util.Arrays.toString(is), Math.abs(want[n] - is[n]) <= 3);
    }

    @Test
    public void coloursStayAsTheyAre() {
        near(new int[]{200, 30, 30}, of(false, .4789, .3040, .2407));
        near(new int[]{230, 130, 30}, of(false, .5229, .4455, .2913));
        near(new int[]{109, 109, 109}, of(false, .3960, .3960, .3960));
        assertArrayEquals(new int[]{0, 0, 0}, of(false, 0, 0, 0));
        assertArrayEquals(new int[]{0, 0, 0}, of(true, 0, 0, 0));
    }

    /** 0.4707, 0.2981, 0.5 and 1, and then less than nothing, more than everything and nothing */
    @Test
    public void fromSixteenBits() {
        int[] p = new int[2];
        new Hdr.Curves(false).toTen(new int[]{0x34c53788, 0x3c003800, 0x40008001, 0x3c000000}, p);
        assertArrayEquals(new int[]{482, 305, 512, 0, 1023, 0}, new int[]{p[0] & 1023, p[0] >> 10 & 1023, p[0] >> 20 & 1023, p[1] & 1023, p[1] >> 10 & 1023, p[1] >> 20 & 1023});
    }

    /** Older phones only have 8 bits for each colour */
    @Test
    public void fromEightBits() {
        int[] p = {0xff000000 | 61 << 16 | 78 << 8 | 122, 0xffffffff, 0xff000000};
        Hdr.deepen(p);
        assertArrayEquals(new int[]{489, 313, 244}, new int[]{p[0] & 1023, p[0] >> 10 & 1023, p[0] >> 20 & 1023});
        new Hdr.Curves(false).ordinary(p);
        near(new int[]{200, 30, 30}, new int[]{p[0] & 255, p[0] >> 8 & 255, p[0] >> 16 & 255});
        assertArrayEquals(new int[]{0xffffffff, 0xff000000}, new int[]{p[1], p[2]});
    }

    /** White has a little room above it, and nothing is brighter than the brightest */
    @Test
    public void whiteIsBright() {
        near(new int[]{234, 234, 234}, of(false, .5807, .5807, .5807));
        near(new int[]{236, 236, 236}, of(true, .75, .75, .75));
        near(new int[]{255, 255, 255}, of(false, 1, 1, 1));
        near(new int[]{255, 255, 255}, of(true, 1, 1, 1));
    }
}
