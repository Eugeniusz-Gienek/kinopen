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

import android.content.res.Configuration;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;

import io.github.eugeniusz_gienek.kinopen.common.Speaks;

/** The same picture in 4K and in the normal mode, to see what the difference is on this screen. A tap switches */
public class CompareActivity extends Speaks {
    private static final int LOOK_MS = 150, PATIENCE_MS = 4000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Panel panel;
    private ViewGroup over;
    private TextView now, says, normal, high;
    private boolean wanted;
    private long since;
    private int density;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_compare);
        panel = new Panel(this);
        wanted = panel.hasHigh() && (state == null || state.getBoolean("wanted"));
        over = findViewById(R.id.over);
        SurfaceView picture = findViewById(R.id.picture);
        // As many pixels as the screen has at its best, whatever it shows of them now
        picture.getHolder().setFixedSize(panel.longest(), panel.shortest());
        picture.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(@NonNull SurfaceHolder holder) { }

            @Override
            public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
                Canvas c = holder.lockCanvas();
                if (c == null) return;
                try {
                    TestPicture.draw(c, width, height, getString(R.string.compare_text));
                } finally {
                    holder.unlockCanvasAndPost(c);
                }
            }

            @Override
            public void surfaceDestroyed(@NonNull SurfaceHolder holder) { }
        });
        findViewById(R.id.touch).setOnClickListener(v -> want(!wanted));
        makeOver();
    }

    /** What's over it. Again when the mode has changed: everything is made of more pixels then */
    private void makeOver() {
        density = getResources().getConfiguration().densityDpi;
        over.removeAllViews();
        getLayoutInflater().inflate(R.layout.compare_over, over);
        now = findViewById(R.id.compare_now);
        says = findViewById(R.id.compare_says);
        normal = findViewById(R.id.compare_normal);
        high = findViewById(R.id.compare_high);
        high.setText(panel.longest() >= 3800 ? getString(R.string.pill_4k_on) : panel.longest() + "×" + panel.shortest());
        int there = panel.hasHigh() ? android.view.View.VISIBLE : android.view.View.GONE;
        normal.setVisibility(there);
        high.setVisibility(there);
        normal.setOnClickListener(v -> want(false));
        high.setOnClickListener(v -> want(true));
        findViewById(R.id.compare_close).setOnClickListener(v -> finish());
        show();
    }

    private void want(boolean on) {
        wanted = on && panel.hasHigh();
        since = SystemClock.uptimeMillis();
        panel.ask(wanted);
        show();
    }

    private void show() {
        boolean is = panel.isHigh();
        now.setText(getString(R.string.info_panel, panel.now()));
        now.setTextColor(getColor(is ? R.color.hardware : R.color.text));
        boolean late = is != wanted && SystemClock.uptimeMillis() - since > PATIENCE_MS;
        says.setText(!panel.hasHigh() ? R.string.compare_one : late ? R.string.compare_refused : R.string.compare_about);
        mark(normal, !wanted);
        mark(high, wanted);
    }

    private void mark(TextView pill, boolean on) {
        pill.setSelected(on);
        pill.setTextColor(getColor(on ? R.color.on_accent : R.color.text));
    }

    private final Runnable look = new Runnable() {
        @Override
        public void run() {
            show();
            main.postDelayed(this, LOOK_MS);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        Page.fullScreen(getWindow());
        want(wanted);
        main.post(look);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(look);
        panel.ask(false);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) Page.fullScreen(getWindow());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration changed) {
        super.onConfigurationChanged(changed);
        if (changed.densityDpi != density) makeOver();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("wanted", wanted);
    }
}
