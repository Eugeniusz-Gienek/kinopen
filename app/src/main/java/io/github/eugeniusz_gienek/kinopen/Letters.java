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
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;

/** The strip of letters at the end of a long list. A finger on it goes to the names with that letter, up and down as it moves */
public final class Letters extends View {
    /** Shorter lists are quicker without it */
    static final int FROM = 25;
    private static final int STAYS_MS = 250;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float biggest;
    private List<Letter> letters = Collections.emptyList();
    private ListView list;
    /** The letter under the finger, big enough to see it next to the finger */
    private TextView big;
    @Nullable private Consumer<Boolean> moving;
    /** In which row of the list one is */
    private IntUnaryOperator row = at -> at;
    private int now = -1, above;
    private final Runnable gone = () -> big.setVisibility(GONE);

    public Letters(Context context, @Nullable AttributeSet attributes) {
        super(context, attributes);
        biggest = size(TypedValue.COMPLEX_UNIT_SP, 12);
        paint.setTextAlign(Paint.Align.CENTER);
        line.setColor(context.getColor(R.color.text_dim));
        line.setAlpha(110);
        line.setStrokeWidth(size(TypedValue.COMPLEX_UNIT_DIP, 1));
        int edge = Math.round(size(TypedValue.COMPLEX_UNIT_DIP, 8));
        setPadding(0, edge, 0, edge);
        // Whoever has the list read out has better ways to get around in it
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private float size(int unit, float value) {
        return TypedValue.applyDimension(unit, value, getResources().getDisplayMetrics());
    }

    /** Moving: whether there's a finger on it, for lists that don't want to look at everything they pass */
    void on(ListView list, TextView big, IntUnaryOperator row, @Nullable Consumer<Boolean> moving) {
        this.row = row;
        this.list = list;
        this.big = big;
        this.moving = moving;
    }

    /** Above: how many rows there are before the first one that counts */
    void show(List<Letter> all, int above) {
        letters = all;
        this.above = above;
        now = -1;
        boolean there = all.size() > 1;
        setVisibility(there ? VISIBLE : GONE);
        // Both at the same edge, and this one is better
        if (list.isFastScrollEnabled() == there) list.setFastScrollEnabled(!there);
        int end = there ? getLayoutParams().width : 0;
        if (list.getPaddingEnd() != end) list.setPaddingRelative(list.getPaddingStart(), list.getPaddingTop(), end, list.getPaddingBottom());
        invalidate();
    }

    private float step() {
        return (getHeight() - getPaddingTop() - getPaddingBottom()) / (float) letters.size();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (letters.isEmpty()) return;
        float step = step(), x = getWidth() / 2f;
        paint.setTextSize(Math.min(biggest, step * 0.85f));
        Paint.FontMetrics m = paint.getFontMetrics();
        for (int n = 0; n < letters.size(); n++) {
            Letter l = letters.get(n);
            paint.setColor(getContext().getColor(n == now ? R.color.text : l.folder ? R.color.accent : R.color.text_dim));
            paint.setTypeface(n == now || l.folder ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            float top = getPaddingTop() + step * n;
            canvas.drawText(l.is, x, top + step / 2 - (m.ascent + m.descent) / 2, paint);
            if (n > 0 && letters.get(n - 1).folder && !l.folder) canvas.drawLine(x / 2, top, x * 1.5f, top, line);
        }
    }

    @SuppressLint("ClickableViewAccessibility") // It's hidden from it, see above
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (letters.isEmpty()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                // It may still be rolling
                list.smoothScrollBy(0, 0);
                if (moving != null) moving.accept(true);
                go(e.getY());
                break;
            case MotionEvent.ACTION_MOVE:
                go(e.getY());
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                now = -1;
                invalidate();
                big.postDelayed(gone, STAYS_MS);
                if (moving != null) moving.accept(false);
                break;
            default:
        }
        return true;
    }

    private void go(float y) {
        int to = Math.max(0, Math.min(letters.size() - 1, (int) ((y - getPaddingTop()) / step())));
        if (to == now) return;
        now = to;
        Letter l = letters.get(to);
        list.setSelectionFromTop(row.applyAsInt(l.at + above), 0);
        big.removeCallbacks(gone);
        big.setText(l.is);
        big.setCompoundDrawablesRelativeWithIntrinsicBounds(l.folder ? R.drawable.ic_folder : 0, 0, 0, 0);
        big.setVisibility(VISIBLE);
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
    }
}
