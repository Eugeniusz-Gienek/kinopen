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

/**
 * How big the picture is and which part of it is on the screen. Two fingers take it there in steps: from the whole
 * picture to one that fills the screen, and only from there on it follows the fingers. Back the same way.
 */
final class Zoom {
    enum Step { WHOLE, FILLS, FREE }

    /** Times the whole picture */
    static final float MOST = 10;
    /** The fingers mean it: that much further apart or closer together for a step */
    private static final float OUT = 1.06f, IN = 0.94f;
    /** From a free zoom in one go past filling the screen, back to the whole picture */
    private static final float FAR_IN = 0.7f;
    /** The whole picture as good as fills the screen: that step would be one nobody sees */
    private static final float SAME = 1.02f;

    private Step step = Step.WHOLE;
    /** The whole picture's size on the screen, and the screen's */
    private int width, height, screenW, screenH;
    /** Of a free zoom, times the whole picture */
    private float free = 1;
    /** The point of the picture in the middle of the screen, 0 to 1 */
    private float x = 0.5f, y = 0.5f;

    private float wanted;
    private Step from;
    private boolean done;

    Step step() {
        return step;
    }

    /** The picture got its size, or the screen a different one: the same part of it stays where it was */
    void sizes(int videoW, int videoH, int screenW, int screenH) {
        Fit f = Fit.inside(videoW, videoH, screenW, screenH);
        width = f.width;
        height = f.height;
        this.screenW = screenW;
        this.screenH = screenH;
        keepInside();
    }

    void go(Step to) {
        step = to;
        free = Math.max(free, filling());
        if (to != Step.FREE) x = y = 0.5f;
        keepInside();
    }

    /** What fills the screen, times the whole picture */
    float filling() {
        if (width <= 0 || height <= 0) return 1;
        return Math.max((float) screenW / width, (float) screenH / height);
    }

    float scale() {
        return step == Step.WHOLE ? 1 : step == Step.FILLS ? filling() : Math.max(free, filling());
    }

    /** How far the picture's middle is from the screen's, in pixels */
    float offsetX() {
        return (0.5f - x) * width * scale();
    }

    float offsetY() {
        return (0.5f - y) * height * scale();
    }

    // ---- Two fingers

    void start() {
        from = step;
        // Nothing to see in between: straight on to the free zoom
        if (from == Step.WHOLE && filling() < SAME) from = Step.FILLS;
        wanted = scale();
        done = false;
    }

    /**
     * The fingers moved apart or together (factor) around a point on the screen, and that point moved, too.
     * True if that took it a step up or down: something to move there smoothly instead of at once
     */
    boolean pinch(float factor, float atX, float atY, float dx, float dy) {
        if (done || width <= 0) return false;
        wanted = Math.min(MOST, wanted * factor);
        if (from == Step.WHOLE) {
            wanted = Math.max(1, wanted);
            if (wanted < OUT) return false;
            go(Step.FILLS);
            return done = true;
        }
        float fills = filling();
        boolean wasFree = from == Step.FREE || step == Step.FREE;
        if (wanted < fills * (wasFree ? FAR_IN : IN)) {
            boolean seen = step != Step.WHOLE;
            go(Step.WHOLE);
            done = true;
            return seen;
        }
        if (step != Step.FREE && wanted <= fills) return false;
        zoom(Math.max(fills, wanted), atX, atY);
        move(dx, dy);
        return false;
    }

    /** That size, with the picture's point at this place of the screen staying there */
    private void zoom(float to, float atX, float atY) {
        float before = scale();
        x += (atX - screenW / 2f) / width * (1 / before - 1 / to);
        y += (atY - screenH / 2f) / height * (1 / before - 1 / to);
        step = Step.FREE;
        free = to;
        keepInside();
    }

    void end() {
        if (step == Step.FREE && free <= filling() * 1.005f) step = filling() < SAME ? Step.WHOLE : Step.FILLS;
        if (step == Step.WHOLE) x = y = 0.5f;
    }

    /** Moves the picture, as far as there's more of it on that side */
    void move(float dx, float dy) {
        if (step != Step.FREE || width <= 0) return;
        x -= dx / (width * scale());
        y -= dy / (height * scale());
        keepInside();
    }

    private void keepInside() {
        if (width <= 0 || height <= 0) return;
        x = inside(x, screenW / (width * scale()));
        y = inside(y, screenH / (height * scale()));
    }

    /** The part of it that's visible stays within the picture. All of it is: in the middle */
    private static float inside(float middle, float visible) {
        return visible >= 1 ? 0.5f : Math.max(visible / 2, Math.min(1 - visible / 2, middle));
    }
}
