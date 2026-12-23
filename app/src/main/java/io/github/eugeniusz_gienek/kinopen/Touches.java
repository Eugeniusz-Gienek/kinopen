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

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;

/**
 * Fingers on the picture: one tap, a double tap on a half (and each further tap), holding, pinching, dragging down.
 */
final class Touches implements View.OnTouchListener {
    private static final long TAP_MS = 280, HOLD_MS = 450;

    interface Does {
        void tap();

        /** The second tap in a row on that half counts 1, the third 2 and so on */
        void jump(boolean ahead, int times);

        void hold(boolean on);

        void pinch(boolean out);

        void drag(float down);

        void drop(boolean far);
    }

    private final Does does;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScaleGestureDetector pincher;
    private final int slop;
    private int taps;
    private long lastTap;
    private boolean lastAhead, held, moved, pinched, dragging;
    private float downX, downY, pinch;

    Touches(Context context, Does does) {
        this.does = does;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        pincher = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector d) {
                pinch *= d.getScaleFactor();
                return true;
            }
        });
        pincher.setQuickScaleEnabled(false);
    }

    private final Runnable single = () -> {
        taps = 0;
        tapOnce();
    };

    private void tapOnce() {
        does.tap();
    }

    private final Runnable holding = this::holdNow;

    private void holdNow() {
        held = true;
        does.hold(true);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View v, MotionEvent e) {
        pincher.onTouchEvent(e);
        float dx = e.getX() - downX, dy = e.getY() - downY;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                held = moved = pinched = dragging = false;
                pinch = 1;
                main.postDelayed(holding, HOLD_MS);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                pinched = true;
                main.removeCallbacks(holding);
                if (dragging) end(false);
                break;
            case MotionEvent.ACTION_MOVE:
                if (held || pinched) break;
                if (!moved && Math.hypot(dx, dy) > slop * 1.5) {
                    moved = true;
                    main.removeCallbacks(holding);
                    // From the very top it's the system's own gesture
                    dragging = dy > Math.abs(dx) && downY > v.getHeight() * 0.08f;
                }
                if (dragging) does.drag(Math.max(0, dy));
                break;
            case MotionEvent.ACTION_UP:
                main.removeCallbacks(holding);
                if (held) does.hold(false);
                else if (pinched) {
                    if (pinch > 1.12f || pinch < 0.9f) does.pinch(pinch > 1);
                } else if (dragging) end(dy > v.getHeight() * 0.25f);
                else if (!moved) tapped(e.getX() > v.getWidth() / 2f);
                break;
            case MotionEvent.ACTION_CANCEL:
                main.removeCallbacks(holding);
                if (held) does.hold(false);
                if (dragging) end(false);
                break;
            default:
        }
        return true;
    }

    private void end(boolean far) {
        dragging = false;
        does.drop(far);
    }

    private void tapped(boolean ahead) {
        long now = SystemClock.uptimeMillis();
        // Once jumping, there's more time for the next tap
        boolean more = taps > 0 && now - lastTap < (taps > 1 ? 2 * TAP_MS : TAP_MS) && ahead == lastAhead;
        taps = more ? taps + 1 : 1;
        lastTap = now;
        lastAhead = ahead;
        main.removeCallbacks(single);
        if (taps == 1) main.postDelayed(single, TAP_MS);
        else does.jump(ahead, taps - 1);
    }

    void forget() {
        main.removeCallbacksAndMessages(null);
    }
}
