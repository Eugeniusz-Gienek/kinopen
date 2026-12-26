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
import android.text.format.DateFormat;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;

/**
 * The strip of letters at the end of a long list, or of years and months (see Letter). A finger on it goes to the names with
 * that letter, up and down as it moves
 */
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
        // Both at the same edge, and this one is better. It says it's off as long as the list is short, so it isn't asked
        list.setFastScrollEnabled(!there);
        int width = Math.round(size(TypedValue.COMPLEX_UNIT_DIP, first() == null ? 24 : 34)), end = there ? width : 0;
        if (getLayoutParams().width != width) {
            getLayoutParams().width = width;
            requestLayout();
        }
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
        float step = step(), x = getWidth() / 2f, below = 0;
        paint.setTextSize(Math.min(biggest, step * 0.85f));
        Paint.FontMetrics m = paint.getFontMetrics();
        for (int n = 0; n < letters.size(); n++) {
            Letter l = letters.get(n);
            paint.setColor(getContext().getColor(n == now || l.common ? R.color.text : l.folder ? R.color.accent : R.color.text_dim));
            paint.setTypeface(n == now || l.folder || l.common ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            float top = getPaddingTop() + step * n, middle = top + step / 2;
            if (l.date == 0) canvas.drawText(l.is, x, middle - (m.ascent + m.descent) / 2, paint);
            else below = date(canvas, l, n == 0 ? null : letters.get(n - 1), x, middle, below);
            if (n > 0 && letters.get(n - 1).folder && !l.folder) canvas.drawLine(x / 2, top, x * 1.5f, top, line);
        }
    }

    /**
     * The first one of a year or a month says so, and the others are just dots. What they have in common is above them. Below: where there's room again after the one
     * before. Returns where that is now
     */
    private float date(Canvas canvas, Letter l, @Nullable Letter before, float x, float middle, float below) {
        Letter first = first(), last = last();
        if (first == null || last == null) return below;
        int d = l.date, b = before == null || before.common ? 0 : before.date;
        boolean oneYear = Letter.year(first.date) == Letter.year(last.date), oneMonth = oneYear && Letter.month(first.date) == Letter.month(last.date);
        String says = null;
        if (l.common) says = l.unit == Letter.YEAR ? String.valueOf(Letter.year(d)) : format("LLL", d);
        else if (!oneYear) says = Letter.year(d) == Letter.year(b) ? null : String.valueOf(Letter.year(d));
        else if (!oneMonth) says = Letter.month(d) == Letter.month(b) ? null : format("LLL", d);
        else says = String.valueOf(Letter.day(d));
        paint.setTextSize(biggest);
        // Some languages have long ones
        if (says != null) paint.setTextSize(Math.min(biggest, biggest * (getWidth() - 2 * line.getStrokeWidth()) / paint.measureText(says)));
        Paint.FontMetrics m = paint.getFontMetrics();
        float half = (m.descent - m.ascent) / 2;
        if (says != null && middle - half >= below - half / 2) {
            canvas.drawText(says, x, middle - (m.ascent + m.descent) / 2, paint);
            return middle + half;
        }
        float dot = line.getStrokeWidth() * 1.5f;
        if (middle - dot >= below) canvas.drawCircle(x, middle, dot, paint);
        return below;
    }

    /** The first date, or null if they're all letters */
    @Nullable
    private Letter first() {
        for (Letter l : letters) if (l.date != 0) return l;
        return null;
    }

    @Nullable
    private Letter last() {
        for (int n = letters.size() - 1; n >= 0; n--) if (letters.get(n).date != 0) return letters.get(n);
        return null;
    }

    /** Skeleton: what should be in it. How that's written is different in each language */
    private String format(String skeleton, int date) {
        Locale speaks = getResources().getConfiguration().getLocales().get(0);
        // In the middle of the day, so no time zone makes another one out of it
        Calendar c = new GregorianCalendar(Letter.year(date), Letter.month(date) - 1, Letter.day(date), 12, 0);
        return new SimpleDateFormat(DateFormat.getBestDateTimePattern(speaks, skeleton), speaks).format(c.getTime());
    }

    private String says(Letter l) {
        return l.date == 0 ? l.is : l.unit == Letter.YEAR ? String.valueOf(Letter.year(l.date)) : format(l.unit == Letter.MONTH ? "LLLLyyyy" : "dMMMMyyyy", l.date);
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
        big.setText(says(l));
        big.setTextSize(TypedValue.COMPLEX_UNIT_SP, l.date == 0 ? 44 : 24);
        big.setCompoundDrawablesRelativeWithIntrinsicBounds(l.folder ? R.drawable.ic_folder : 0, 0, 0, 0);
        big.setVisibility(VISIBLE);
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
    }
}
