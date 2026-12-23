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

public class ZoomTest {
    private static final int W = 3840, H = 1644;

    private static Zoom of(int videoW, int videoH) {
        Zoom z = new Zoom();
        z.sizes(videoW, videoH, W, H);
        return z;
    }

    private static void pinch(Zoom z, float to) {
        z.start();
        for (int n = 0; n < 20; n++) z.pinch((float) Math.pow(to, 0.05), W / 2f, H / 2f, 0, 0);
        z.end();
    }

    @Test
    public void firstFillsThenFollows() {
        Zoom z = of(3840, 2160);
        pinch(z, 3);
        assertEquals(Zoom.Step.FILLS, z.step());
        assertEquals(z.filling(), z.scale(), 0);
        pinch(z, 2);
        assertEquals(Zoom.Step.FREE, z.step());
        assertEquals(z.filling() * 2, z.scale(), 0.01);
    }

    @Test
    public void backTheSameWay() {
        Zoom z = of(3840, 2160);
        pinch(z, 3);
        pinch(z, 2);
        pinch(z, 0.7f);
        assertEquals(z.filling() * 1.4, z.scale(), 0.01);
        pinch(z, 0.6f);
        assertEquals(Zoom.Step.FILLS, z.step());
        pinch(z, 0.8f);
        assertEquals(Zoom.Step.WHOLE, z.step());
        assertEquals(1, z.scale(), 0);
        pinch(z, 0.5f);
        assertEquals(Zoom.Step.WHOLE, z.step());
    }

    @Test
    public void allTheWayBackInOneGo() {
        Zoom z = of(3840, 2160);
        pinch(z, 3);
        pinch(z, 2);
        pinch(z, 0.2f);
        assertEquals(Zoom.Step.WHOLE, z.step());
    }

    @Test
    public void noStepNobodySees() {
        // As wide as the screen but for a hair
        Zoom z = of(3840, 1632);
        pinch(z, 2);
        assertEquals(Zoom.Step.FREE, z.step());
        assertEquals(2, z.scale(), 0.01);
        pinch(z, 0.55f);
        assertEquals(1.1, z.scale(), 0.01);
        pinch(z, 0.85f);
        assertEquals(Zoom.Step.WHOLE, z.step());
        assertEquals(0, z.offsetX(), 0);
    }

    @Test
    public void whatsUnderTheFingersStaysThere() {
        Zoom z = of(3840, 1644);
        z.start();
        // A point right of the middle and above it
        z.pinch(2, W * 0.75f, H * 0.25f, 0, 0);
        assertEquals(-W * 0.25f, z.offsetX(), 0.5);
        assertEquals(H * 0.25f, z.offsetY(), 0.5);
    }

    @Test
    public void movesButNeverPastTheEdge() {
        Zoom z = of(3840, 1644);
        pinch(z, 2);
        z.move(100, -50);
        assertEquals(100, z.offsetX(), 0.5);
        assertEquals(-50, z.offsetY(), 0.5);
        z.move(100_000, 100_000);
        assertEquals(W / 2f, z.offsetX(), 0.5);
        assertEquals(H / 2f, z.offsetY(), 0.5);
    }

    @Test
    public void staysPutWhenTheScreenGetsMorePixels() {
        Zoom z = new Zoom();
        z.sizes(3840, 2160, 2560, 1096);
        pinch(z, 2);
        pinch(z, 2);
        z.move(200, 100);
        float scale = z.scale(), x = z.offsetX() / 2560, y = z.offsetY() / 1096;
        z.sizes(3840, 2160, W, H);
        assertEquals(scale, z.scale(), 0.01);
        assertEquals(x, z.offsetX() / W, 0.001);
        assertEquals(y, z.offsetY() / H, 0.001);
    }

    @Test
    public void onlyMovesWhenZoomed() {
        Zoom z = of(3840, 2160);
        z.move(300, 300);
        assertEquals(0, z.offsetX(), 0);
        z.go(Zoom.Step.FILLS);
        z.move(300, 300);
        assertEquals(0, z.offsetY(), 0);
    }

    @Test
    public void saysWhenItTookAStep() {
        Zoom z = of(3840, 2160);
        z.start();
        assertFalse(z.pinch(1.03f, 0, 0, 0, 0));
        assertTrue(z.pinch(1.05f, 0, 0, 0, 0));
        assertFalse(z.pinch(1.5f, 0, 0, 0, 0));
        assertEquals(z.filling(), z.scale(), 0);
    }

    @Test
    public void notBiggerThanTheMost() {
        Zoom z = of(3840, 1644);
        pinch(z, 50);
        assertEquals(Zoom.MOST, z.scale(), 0.01);
    }
}
