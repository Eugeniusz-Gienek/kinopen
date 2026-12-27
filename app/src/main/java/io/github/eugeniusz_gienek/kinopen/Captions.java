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
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.text.LineBreaker;
import android.text.Layout;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.text.Cue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Subtitles over the video. They're within what's visible of the picture, also when it's zoomed, turned or has lost its black
 * bars, and they make room for the buttons. If there's more than one at a time, one is above the other.
 */
final class Captions extends View {
    /** One of them, wherever it comes from */
    static final class Item {
        private final Object of;
        final CharSequence text;
        /** As in Lines.Line */
        final int place;
        final float x, y;
        /** Instead of text, with its place as parts of the whole picture */
        @Nullable final Bitmap picture;
        private final RectF at;

        private Item(Object of, CharSequence text, int place, float x, float y, @Nullable Bitmap picture, RectF at) {
            this.of = of;
            this.text = text;
            this.place = place;
            this.x = x;
            this.y = y;
            this.picture = picture;
            this.at = at;
        }

        static Item of(Lines.Line l) {
            return new Item(l, spanned(l), l.place, l.x, l.y, null, null);
        }

        /** Those that Media3 has read. It has another way to say where they are */
        static Item from(Cue c) {
            float x = c.position == Cue.DIMEN_UNSET ? Float.NaN : c.position, y = c.line == Cue.DIMEN_UNSET ? Float.NaN : c.line;
            if (c.bitmap != null) {
                float w = c.size == Cue.DIMEN_UNSET ? 1 : c.size, h = c.bitmapHeight == Cue.DIMEN_UNSET ? Float.NaN : c.bitmapHeight;
                // Left, top, width and height
                RectF at = new RectF(begins(x == x ? x : 0, w, c.positionAnchor), y != y ? 0 : h == h ? begins(y, h, c.lineAnchor) : y, w, h == h ? h : -1);
                return new Item(c, "", 2, 0, 0, c.bitmap, at);
            }
            int side = c.positionAnchor == Cue.ANCHOR_TYPE_START ? 1 : c.positionAnchor == Cue.ANCHOR_TYPE_END ? 3 : 2;
            int row = c.lineAnchor == Cue.ANCHOR_TYPE_START ? 6 : c.lineAnchor == Cue.ANCHOR_TYPE_MIDDLE ? 3 : 0;
            if (y == y && c.lineType == Cue.LINE_TYPE_NUMBER) {
                row = y >= 0 ? 6 : 0;
                y = Float.NaN;
            }
            // At an edge, or in the middle: that's the usual place, and it's for the settings to say where that is
            if (row == 0 && y > 0.85f || row == 6 && y < 0.12f || row == 3 && Math.abs(y - 0.5f) < 0.02f) y = Float.NaN;
            if (side == 2 && Math.abs(x - 0.5f) < 0.02f || side == 1 && x < 0.12f || side == 3 && x > 0.88f) x = Float.NaN;
            return new Item(c, c.text == null ? "" : c.text, row + side, x, y, null, null);
        }

        private static float begins(float at, float size, int anchor) {
            return anchor == Cue.ANCHOR_TYPE_END ? at - size : anchor == Cue.ANCHOR_TYPE_MIDDLE ? at - size / 2 : at;
        }
    }

    static CharSequence spanned(Lines.Line l) {
        if (l.runs.isEmpty()) return l.text;
        SpannableString s = new SpannableString(l.text);
        for (Lines.Run r : l.runs) {
            Lines.Look k = r.look;
            List<CharacterStyle> all = new ArrayList<>();
            if (k.bold || k.italic) all.add(new StyleSpan(k.bold && k.italic ? Typeface.BOLD_ITALIC : k.bold ? Typeface.BOLD : Typeface.ITALIC));
            if (k.underline) all.add(new UnderlineSpan());
            if (k.strike) all.add(new StrikethroughSpan());
            if (k.color != 0) all.add(new ForegroundColorSpan(k.color));
            if (Math.abs(k.size - 1) > 0.05f) all.add(new RelativeSizeSpan(Math.max(0.4f, Math.min(3, k.size))));
            for (CharacterStyle c : all) s.setSpan(c, r.from, r.to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    /** The usual size of the letters, and how far they stay away from the edges, as parts of the screen's shorter side */
    private static final float USUAL = 0.056f, EDGE = 0.045f, WIDEST = 0.92f;

    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG), picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private CaptionLook look;
    private List<Item> items = Collections.emptyList();
    private final List<Placed> placed = new ArrayList<>();
    private boolean dirty = true;
    /** The picture on the screen: all of it, and what one sees of that. Asked: what somebody has said about it */
    private final RectF whole = new RectF(), visible = new RectF(), askedWhole = new RectF(), askedVisible = new RectF();
    /** Where the buttons begin, while they're there */
    private int clear = Integer.MAX_VALUE;
    /** 0: that of this view */
    private float shorter;

    private static final class Placed {
        Item item;
        @Nullable StaticLayout text, edge;
        float left, top, width, height;
    }

    public Captions(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        look = CaptionLook.of(context);
    }

    void look(CaptionLook next) {
        look = next;
        changed();
    }

    /** The letters are as big as in that one, for showing what they look like */
    void like(Captions other) {
        shorter = Math.min(other.getWidth(), other.getHeight());
    }

    void show(List<Item> now) {
        boolean same = now.size() == items.size();
        for (int n = 0; same && n < now.size(); n++) same = now.get(n).of == items.get(n).of;
        items = now;
        if (!same) changed();
    }

    /** In pixels of this view. Without a picture it's all of it */
    void picture(RectF whole, RectF visible) {
        if (askedWhole.equals(whole) && askedVisible.equals(visible)) return;
        askedWhole.set(whole);
        askedVisible.set(visible);
        changed();
    }

    /** Nothing at the bottom goes further down than this */
    void clear(int from) {
        if (clear == from) return;
        clear = from;
        changed();
    }

    /** What's there right now, one below the other */
    String shown() {
        place();
        List<Placed> all = new ArrayList<>(placed);
        all.sort((a, b) -> Float.compare(a.top, b.top));
        StringBuilder s = new StringBuilder();
        for (Placed p : all) s.append(s.length() == 0 ? "" : "\n").append(p.item.picture != null ? "[picture]" : p.item.text);
        return s.toString();
    }

    /** Where they are, all together. Empty: there are none */
    RectF where() {
        place();
        RectF r = new RectF();
        for (Placed p : placed) r.union(new RectF(p.left, p.top, p.left + p.width, p.top + p.height));
        return r;
    }

    /** Whether one of them is there. In pixels of this view */
    boolean covers(float left, float top, float right, float bottom) {
        place();
        for (Placed p : placed) if (p.left < right && p.left + p.width > left && p.top < bottom && p.top + p.height > top) return true;
        return false;
    }

    private void changed() {
        dirty = true;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        dirty = true;
    }

    // ---- Where each one goes

    private void place() {
        if (!dirty || getWidth() == 0 || getHeight() == 0) return;
        dirty = false;
        placed.clear();
        int w = getWidth(), h = getHeight();
        float base = shorter > 0 ? shorter : Math.min(w, h), away = shorter > 0 ? 0 : base * EDGE;
        if (askedVisible.isEmpty()) visible.set(0, 0, w, h);
        else visible.set(askedVisible);
        whole.set(askedWhole.isEmpty() ? visible : askedWhole);
        paint.setTypeface(look.typeface(getContext()));
        paint.setTextSize(Math.max(8, base * USUAL * look.size / 100));

        // The usual place at the bottom. It can be moved, but not off the screen, and not under the buttons
        float bottom = Math.min(visible.bottom - away - h * look.height / 100f, h - away / 2), top = visible.top + away;
        if (clear != Integer.MAX_VALUE) bottom = Math.min(bottom, clear - away / 3);
        float up = bottom, down = top, gap = paint.getTextSize() * 0.15f;
        List<Placed> middle = new ArrayList<>();
        for (Item i : items) {
            Placed p = new Placed();
            p.item = i;
            if (i.picture != null) {
                placePicture(p);
                placed.add(p);
                continue;
            }
            if (i.text.length() == 0) continue;
            layOut(p);
            int side = (i.place - 1) % 3, row = (i.place - 1) / 3;
            float from = visible.left + away, to = visible.right - away;
            float x = i.x == i.x ? whole.left + i.x * whole.width() : side == 0 ? from : side == 1 ? visible.centerX() : to;
            p.left = side == 0 ? x : side == 1 ? x - p.width / 2 : x - p.width;
            if (i.y == i.y) {
                float y = whole.top + i.y * whole.height();
                p.top = row == 0 ? y - p.height : row == 1 ? y - p.height / 2 : y;
            } else if (row == 0) {
                p.top = up - p.height;
                up = p.top - gap;
            } else if (row == 2) {
                p.top = down;
                down += p.height + gap;
            } else middle.add(p);
            placed.add(p);
        }
        float all = 0;
        for (Placed p : middle) all += p.height + gap;
        float y = visible.centerY() - all / 2;
        for (Placed p : middle) {
            p.top = y;
            y += p.height + gap;
        }
        // All of it has to be on the screen, wherever the file wants it
        for (Placed p : placed) {
            p.left = Math.max(0, Math.min(p.left, w - p.width));
            p.top = Math.max(0, Math.min(p.top, h - p.height));
        }
    }

    private void layOut(Placed p) {
        CharSequence text = look.colorful ? p.item.text : plain(p.item.text, false);
        int most = Math.max(1, Math.round(Math.min(getWidth(), Math.max(visible.width(), Math.min(getWidth(), getHeight()) * 0.8f)) * WIDEST));
        float need = 0;
        StaticLayout wide = lay(text, most);
        for (int n = 0; n < wide.getLineCount(); n++) need = Math.max(need, wide.getLineWidth(n));
        int width = Math.min(most, (int) Math.ceil(need) + 1);
        p.text = lay(text, width);
        // The edge around the letters is black, whatever color they are
        p.edge = look.edge == CaptionLook.OUTLINE ? lay(plain(text, true), width) : null;
        p.width = width;
        p.height = p.text.getHeight();
        // At one side, the lines begin or end there, too
        int side = (p.item.place - 1) % 3;
        if (side != 1) {
            p.text = lay(text, width, side == 0 ? Layout.Alignment.ALIGN_NORMAL : Layout.Alignment.ALIGN_OPPOSITE);
            if (p.edge != null) p.edge = lay(plain(text, true), width, side == 0 ? Layout.Alignment.ALIGN_NORMAL : Layout.Alignment.ALIGN_OPPOSITE);
        }
    }

    private StaticLayout lay(CharSequence text, int width) {
        return lay(text, width, Layout.Alignment.ALIGN_CENTER);
    }

    @SuppressLint("InlinedApi") // It's just a number, and the older ones know it under another name
    private StaticLayout lay(CharSequence text, int width, Layout.Alignment align) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width).setAlignment(align).setIncludePad(false)
                // Two lines of about the same length instead of a long one and a single word
                .setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED).build();
    }

    /** Without the colors and sizes. Slanted and bold ones stay: they mean something */
    private static CharSequence plain(CharSequence text, boolean onlyColors) {
        if (!(text instanceof Spanned)) return text;
        SpannableStringBuilder s = new SpannableStringBuilder(text);
        for (CharacterStyle c : s.getSpans(0, s.length(), CharacterStyle.class))
            if (c instanceof ForegroundColorSpan || c instanceof android.text.style.BackgroundColorSpan
                || !onlyColors && (c instanceof RelativeSizeSpan || c instanceof android.text.style.AbsoluteSizeSpan || c instanceof android.text.style.TypefaceSpan)) s.removeSpan(c);
        return s;
    }

    private void placePicture(Placed p) {
        Bitmap b = p.item.picture;
        RectF at = p.item.at;
        if (b == null || at == null) return;
        p.width = at.right * whole.width();
        p.height = at.bottom > 0 ? at.bottom * whole.height() : p.width * b.getHeight() / Math.max(1, b.getWidth());
        // They're for the whole picture, with its black bars. What would be outside now comes back in
        float k = Math.min(1, Math.min(visible.width() / Math.max(1, p.width), visible.height() / Math.max(1, p.height)));
        float x = whole.left + at.left * whole.width() + p.width / 2, y = whole.top + at.top * whole.height() + p.height / 2;
        p.width *= k;
        p.height *= k;
        p.left = Math.max(visible.left, Math.min(x - p.width / 2, visible.right - p.width));
        p.top = Math.max(visible.top, Math.min(y - p.height / 2, Math.min(visible.bottom, clear) - p.height));
    }

    // ---- And there they are

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        place();
        float size = paint.getTextSize();
        for (Placed p : placed) {
            if (p.item.picture != null) {
                rect.set(p.left, p.top, p.left + p.width, p.top + p.height);
                canvas.drawBitmap(p.item.picture, (Rect) null, rect, picture);
                continue;
            }
            if (p.text == null) continue;
            canvas.save();
            canvas.translate(p.left, p.top);
            if (look.edge == CaptionLook.BOX) {
                box.setColor(0xB3000000);
                float aside = size * 0.3f;
                for (int n = 0; n < p.text.getLineCount(); n++) if (p.text.getLineWidth(n) > 0)
                    canvas.drawRect(p.text.getLineLeft(n) - aside, p.text.getLineTop(n), p.text.getLineRight(n) + aside, p.text.getLineBottom(n), box);
            }
            if (p.edge != null) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(size * 0.16f);
                paint.setColor(0xF2000000);
                p.edge.draw(canvas);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(look.color);
            if (look.edge == CaptionLook.SHADOW) paint.setShadowLayer(size * 0.12f, size * 0.04f, size * 0.06f, 0xFF000000);
            p.text.draw(canvas);
            paint.clearShadowLayer();
            canvas.restore();
        }
    }
}
