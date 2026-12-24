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
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

/** Only looks right when each of its pixels gets one of the screen's */
final class TestPicture {
    private static final int[] LETTERS = {9, 11, 13, 16, 20, 26, 34, 44};

    private TestPicture() { }

    /** Leaves the top quarter free */
    static void draw(Canvas c, int width, int height, String text) {
        c.drawColor(Color.rgb(188, 188, 188));
        int top = Math.round(height * 0.256f), size = Math.min(Math.round(height * 0.67f), Math.round(width * 0.287f));
        int left = Math.round(width * 0.042f), stripes = Math.round(width * 0.13f);
        c.drawBitmap(rings(size), left, top, null);
        c.drawBitmap(stripes(stripes, size, true), left * 2 + size, top, null);
        c.drawBitmap(stripes(stripes, size, false), left * 2 + size + stripes, top, null);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        int x = left * 3 + size + stripes * 2, y = top;
        for (int s : LETTERS) {
            p.setTextSize(s);
            // The small ones say it more often
            for (int n = 0; n < 4; n++) {
                y += Math.round(s * 1.35f);
                if (y < height) c.drawText(s + " px: " + text, x, y, p);
            }
            y += 14;
        }
    }

    /** They get finer towards the edge, down to one pixel */
    private static Bitmap rings(int size) {
        int[] px = new int[size * size];
        double half = size / 2.0, k = Math.PI / (2 * half);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double dx = x - half, dy = y - half, r2 = dx * dx + dy * dy;
                int v = r2 > half * half ? 188 : (int) Math.round(127.5 + 127.5 * Math.cos(k * r2));
                px[y * size + x] = Color.rgb(v, v, v);
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
    }

    /** One pixel white, one pixel black */
    private static Bitmap stripes(int width, int height, boolean upright) {
        int[] px = new int[width * height];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++) px[y * width + x] = ((upright ? x : y) & 1) == 0 ? Color.WHITE : Color.BLACK;
        return Bitmap.createBitmap(px, width, height, Bitmap.Config.ARGB_8888);
    }
}
