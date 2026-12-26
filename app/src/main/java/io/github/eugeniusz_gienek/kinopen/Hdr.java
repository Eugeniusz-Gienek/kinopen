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
import android.view.Surface;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

/**
 * An ordinary picture from a frame of an HDR video. If Android is asked for one, the brightest light that's possible becomes
 * white, and everything else gets dark: skin, snow, a sheet of paper. Or, and that's how it is with the decoders of many
 * phones, it doesn't know that it's HDR at all, and everything gets grey. So Android only hands over the values as they are,
 * and here white is what's meant to be white. What's brighter than that shares the little room above it.
 */
@OptIn(markerClass = UnstableApi.class)
final class Hdr {
    /** How bright white is, as TV stations agreed on. An HLG screen is taken for one with 1000 nits */
    private static final double WHITE = 203, SCREEN = 1000;
    /** Up to here nothing is changed, and then it gets less and less */
    private static final float KNEE = .75f, ROOM = .6f;
    private static final int STEPS = 4096;
    private static final float BRIGHTEST = 50;
    /** From android.hardware.DataSpace, which is newer than most phones: ordinary colours, and which bits say how light is stored */
    private static final int SRGB = 142671872, TRANSFER = 31 << 22, PQ = 7 << 22, HLG = 8 << 22;

    private Hdr() { }

    /** What kind of it is on the screen now: PQ, HLG or 0 for ordinary pictures */
    private static int shown() {
        Now now = Now.INSTANCE;
        if (now.videoFormat == null || now.videoFormat.colorInfo == null) return 0;
        // Kinopen's own decoder has made ordinary pictures then
        if (now.videoDecoder != null && now.videoDecoder.startsWith(Soft.NAME) && !Soft.bright) return 0;
        int how = now.videoFormat.colorInfo.colorTransfer;
        return how == C.COLOR_TRANSFER_ST2084 ? PQ : how == C.COLOR_TRANSFER_HLG ? HLG : 0;
    }

    /** For PixelCopy, from the surface with the video. On the main thread, except for picture() */
    static final class Copy {
        /** To be copied into */
        final Bitmap into;
        private final int kind;
        @Nullable private final Surface told;
        /** How many copies are being made: a preview and a saved frame can meet */
        private static int now;

        Copy(Surface from, int width, int height) {
            int is = shown(), says = is != 0 && Soft.THERE ? Soft.label(from, false, 0) : 0;
            // That's from here, for the other copy
            if (says == SRGB && now > 0) says = 0;
            // Somebody has made an ordinary picture of it already
            if (says != 0 && (says & TRANSFER) != is) is = 0;
            if (is != 0 && says != 0) {
                // Then Android would change the values for any other kind of picture
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                    into = Bitmap.createBitmap(width, height, Bitmap.Config.RGBA_F16, false, ColorSpace.get(is == PQ ? ColorSpace.Named.BT2020_PQ : ColorSpace.Named.BT2020_HLG));
                else {
                    into = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    is = 0;
                }
                told = null;
            } else {
                // There's also one with just the 10 bits, but with some graphics drivers it stays empty from the second time on
                into = Bitmap.createBitmap(width, height, is != 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? Bitmap.Config.RGBA_F16 : Bitmap.Config.ARGB_8888);
                told = is != 0 && Soft.THERE ? from : null;
            }
            kind = is;
            // Without a word from the surface, some phones look for one in the picture itself, and others don't. So here's one:
            // that they're ordinary colours. Then they stay as they are on all of them
            if (told == null) return;
            now++;
            Soft.label(told, true, SRGB);
        }

        /** It's copied, or it won't be. Whatever draws there next says itself what it is */
        void over() {
            if (told != null && --now == 0 && told.isValid()) Soft.label(told, true, 0);
        }

        /** With ordinary colours. Takes a moment, and it's instead of the other one */
        Bitmap picture() {
            return kind == 0 ? into : ordinary(into, kind == HLG);
        }
    }

    /** From one with the values of the video, which is gone afterwards: two of them at once would be a lot of memory */
    private static Bitmap ordinary(Bitmap from, boolean hlg) {
        int w = from.getWidth(), h = from.getHeight();
        boolean deep = from.getConfig() != Bitmap.Config.ARGB_8888;
        ByteBuffer all = ByteBuffer.allocateDirect(from.getByteCount()).order(ByteOrder.nativeOrder());
        from.copyPixelsToBuffer(all);
        int line = from.getRowBytes() / 4;
        from.recycle();
        all.rewind();
        IntBuffer pixels = all.asIntBuffer();
        int[] row = new int[w], two = new int[deep ? 2 * w : 0];
        Curves c = new Curves(hlg);
        for (int y = 0; y < h; y++) {
            pixels.position(y * line);
            if (deep) {
                pixels.get(two);
                c.toTen(two, row);
            } else {
                pixels.get(row);
                deepen(row);
            }
            c.ordinary(row);
            // It gets smaller: half as much for each pixel, and without the gap that can be after each line
            pixels.position(y * w);
            pixels.put(row);
        }
        Bitmap to = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        all.rewind();
        to.copyPixelsFromBuffer(all);
        return to;
    }

    /** From 8 bits for each colour to 10, red lowest in both */
    static void deepen(int[] row) {
        for (int n = 0; n < row.length; n++) {
            int p = row[n], r = p & 255, g = p >> 8 & 255, b = p >> 16 & 255;
            row[n] = 3 << 30 | (b << 2 | b >> 6) << 20 | (g << 2 | g >> 6) << 10 | r << 2 | r >> 6;
        }
    }

    /** All that takes long is worked out before */
    static final class Curves {
        /** Light by value, where 1 is white */
        private final float[] light = new float[1024];
        /** For HLG: how much brighter a bright spot gets on the screen, by the root of its light */
        @Nullable private final float[] spot;
        private final float[] bend = new float[STEPS + 1], value = new float[STEPS + 1];
        /** From a number with 16 bits, up to 1 */
        private static final int ONE = 0x3c00;
        private final short[] ten = new short[ONE + 1];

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
            for (int n = 0; n <= ONE; n++) {
                int power = n >> 10, rest = n & 1023;
                ten[n] = (short) Math.round(1023 * (power == 0 ? rest / 16_777_216.0 : (1 + rest / 1024.0) * Math.pow(2, power - 15)));
            }
        }

        /** From four numbers with 16 bits for each pixel (red, green, blue, and how solid it is) to 10 bits for each colour */
        void toTen(int[] two, int[] row) {
            for (int n = 0; n < row.length; n++) {
                int rg = two[2 * n], ba = two[2 * n + 1];
                row[n] = 3 << 30 | to10(ba & 0xffff) << 20 | to10(rg >>> 16) << 10 | to10(rg & 0xffff);
            }
        }

        private int to10(int half) {
            return half >= 0x8000 ? 0 : ten[Math.min(half, ONE)];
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
