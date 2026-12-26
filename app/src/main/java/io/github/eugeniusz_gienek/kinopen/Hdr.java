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

import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * An ordinary picture from a frame of an HDR video. If Android is asked for one, the brightest light that's possible becomes
 * white, and everything else gets dark: skin, snow, a sheet of paper. So Android only hands over the values as they are, and
 * here white is what's meant to be white. What's brighter than that shares the little room above it.
 */
@OptIn(markerClass = UnstableApi.class)
final class Hdr {
    /** How bright white is, as TV stations agreed on. An HLG screen is taken for one with 1000 nits */
    private static final double WHITE = 203, SCREEN = 1000;
    /** Up to here nothing is changed, and then it gets less and less */
    private static final float KNEE = .75f, ROOM = .6f;
    private static final int STEPS = 4096;
    private static final float BRIGHTEST = 50;

    private Hdr() { }

    /** Null for an ordinary video, or if Android can't hand over the values */
    @Nullable
    static ColorSpace of(@Nullable Format video) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || video == null || video.colorInfo == null) return null;
        int how = video.colorInfo.colorTransfer;
        return how == C.COLOR_TRANSFER_ST2084 ? ColorSpace.get(ColorSpace.Named.BT2020_PQ) : how == C.COLOR_TRANSFER_HLG ? ColorSpace.get(ColorSpace.Named.BT2020_HLG) : null;
    }

    /** From one with 10 bits in one of these spaces, which is gone afterwards: two of them at once would be a lot of memory */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    static Bitmap ordinary(Bitmap from) {
        int w = from.getWidth(), h = from.getHeight();
        boolean hlg = from.getColorSpace() != null && from.getColorSpace().equals(ColorSpace.get(ColorSpace.Named.BT2020_HLG));
        ByteBuffer all = ByteBuffer.allocateDirect(from.getByteCount()).order(ByteOrder.nativeOrder());
        from.copyPixelsToBuffer(all);
        int line = from.getRowBytes() / 4;
        from.recycle();
        all.rewind();
        IntBuffer pixels = all.asIntBuffer();
        int[] row = new int[w];
        Curves c = new Curves(hlg);
        for (int y = 0; y < h; y++) {
            pixels.position(y * line);
            pixels.get(row);
            c.ordinary(row);
            // There can be a gap after each line of the first one, and there's none in the second one
            pixels.position(y * w);
            pixels.put(row);
        }
        Bitmap to = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        all.rewind();
        to.copyPixelsFromBuffer(all);
        return to;
    }

    /** All that takes long is worked out before */
    static final class Curves {
        /** Light by value, where 1 is white */
        private final float[] light = new float[1024];
        /** For HLG: how much brighter a bright spot gets on the screen, by the root of its light */
        @Nullable private final float[] spot;
        private final float[] bend = new float[STEPS + 1], value = new float[STEPS + 1];

        Curves(boolean hlg) {
            for (int n = 0; n < light.length; n++) {
                double v = n / 1023.0;
                if (hlg) light[n] = (float) (v <= .5 ? v * v / 3 : (Math.exp((v - .55991073) / .17883277) + .28466892) / 12);
                else {
                    double p = Math.pow(v, 1 / 78.84375);
                    light[n] = (float) (Math.pow(Math.max(p - .8359375, 0) / (18.8515625 - 18.6875 * p), 1 / .1593017578125) * 10_000 / WHITE);
                }
            }
            spot = hlg ? new float[STEPS + 1] : null;
            for (int n = 0; n <= STEPS; n++) {
                double part = (double) n / STEPS, most = part * BRIGHTEST;
                if (spot != null) spot[n] = (float) (Math.pow(part * part, .2) * SCREEN / WHITE);
                bend[n] = (float) (most <= KNEE ? 1 : (KNEE + (1 - KNEE) * (1 - Math.exp((KNEE - most) / ROOM))) / most);
                double x = part * part;
                value[n] = (float) (255 * (x <= .0031308 ? 12.92 * x : 1.055 * Math.pow(x, 1 / 2.4) - .055));
            }
        }

        /** From red, green and blue with 10 bits each, the first one lowest, to ones with 8 bits in the same order */
        void ordinary(int[] row) {
            for (int n = 0; n < row.length; n++) {
                int p = row[n];
                float r = light[p & 1023], g = light[p >> 10 & 1023], b = light[p >> 20 & 1023];
                if (spot != null) {
                    float s = spot[(int) (Math.sqrt(Math.min(1, .2627f * r + .6780f * g + .0593f * b)) * STEPS)];
                    r *= s;
                    g *= s;
                    b *= s;
                }
                // Fewer colours than HDR has: what's outside comes as near as it gets
                float x = Math.max(0, 1.6605f * r - .5876f * g - .0728f * b), y = Math.max(0, -.1246f * r + 1.1329f * g - .0083f * b), z = Math.max(0, -.0182f * r - .1006f * g + 1.1187f * b);
                float most = Math.max(x, Math.max(y, z));
                if (most > KNEE) {
                    float at = Math.min(BRIGHTEST, most) / BRIGHTEST * STEPS, part = at - (int) at;
                    int k = (int) at;
                    float less = k >= STEPS ? bend[STEPS] : bend[k] * (1 - part) + bend[k + 1] * part;
                    x *= less;
                    y *= less;
                    z *= less;
                }
                row[n] = 0xff000000 | to8(z) << 16 | to8(y) << 8 | to8(x);
            }
        }

        private int to8(float light) {
            return Math.round(value[(int) (Math.sqrt(Math.min(1, light)) * STEPS + .5f)]);
        }
    }
}
