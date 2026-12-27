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

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.accessibility.CaptioningManager;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** What the subtitles look like, for all videos. Never changes, there's another one instead */
final class CaptionLook {
    static final int OUTLINE = 0, SHADOW = 1, BOX = 2;
    static final String SANS = "sans", OWN = "own";
    /** With the names Android has for them */
    static final String[] FONTS = {SANS, "sans-serif-condensed", "serif", "monospace", "casual"};
    static final int WHITE = 0xFFFFFFFF;
    static final int[] COLORS = {WHITE, 0xFFFFEB3B, 0xFFBDBDBD, 0xFF69F0AE, 0xFF4DD0E1, 0xFFFFB74D};
    static final int LEAST = 50, MOST = 300, STEP = 10, LOWEST = -40, HIGHEST = 80;
    private static final long BIGGEST_FONT = 40L << 20;

    private static final String FILE = "subtitle_look", FONT = "font", BOLD = "bold", SIZE = "size", COLOR = "color", EDGE = "edge", HEIGHT = "height", COLORFUL = "colorful";

    final String font;
    final boolean bold;
    /** In percent of the usual one */
    final int size;
    final int color, edge;
    /** From the usual place, in percent of the screen's height. Below 0 it's further down, into the black there */
    final int height;
    /** Colors and sizes as the file wants them */
    final boolean colorful;

    CaptionLook(String font, boolean bold, int size, int color, int edge, int height, boolean colorful) {
        this.font = font;
        this.bold = bold;
        this.size = Math.max(LEAST, Math.min(MOST, size));
        this.color = color | 0xFF000000;
        this.edge = edge < OUTLINE || edge > BOX ? OUTLINE : edge;
        this.height = Math.max(LOWEST, Math.min(HIGHEST, height));
        this.colorful = colorful;
    }

    private static final CaptionLook USUAL = new CaptionLook(SANS, false, 100, WHITE, OUTLINE, 0, true);

    CaptionLook font(String f) {
        return new CaptionLook(f, bold, size, color, edge, height, colorful);
    }

    CaptionLook bold(boolean on) {
        return new CaptionLook(font, on, size, color, edge, height, colorful);
    }

    CaptionLook size(int s) {
        return new CaptionLook(font, bold, s, color, edge, height, colorful);
    }

    CaptionLook color(int c) {
        return new CaptionLook(font, bold, size, c, edge, height, colorful);
    }

    CaptionLook edge(int e) {
        return new CaptionLook(font, bold, size, color, e, height, colorful);
    }

    CaptionLook height(int h) {
        return new CaptionLook(font, bold, size, color, edge, h, colorful);
    }

    CaptionLook colorful(boolean on) {
        return new CaptionLook(font, bold, size, color, edge, height, on);
    }

    boolean same(CaptionLook o) {
        return font.equals(o.font) && bold == o.bold && size == o.size && color == o.color && edge == o.edge && height == o.height && colorful == o.colorful;
    }

    // ---- Kept

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static CaptionLook of(Context context) {
        SharedPreferences p = prefs(context);
        CaptionLook f = first(context);
        return new CaptionLook(p.getString(FONT, f.font), p.getBoolean(BOLD, f.bold), p.getInt(SIZE, f.size), p.getInt(COLOR, f.color), p.getInt(EDGE, f.edge),
                               p.getInt(HEIGHT, f.height), p.getBoolean(COLORFUL, f.colorful));
    }

    /** Whoever has set up subtitles for the whole phone did so for a reason */
    static CaptionLook first(Context context) {
        CaptioningManager m = context.getSystemService(CaptioningManager.class);
        if (m == null || !m.isEnabled()) return USUAL;
        CaptioningManager.CaptionStyle s = m.getUserStyle();
        Typeface t = s.getTypeface();
        String font = t == null ? SANS : t.equals(Typeface.MONOSPACE) ? "monospace" : t.equals(Typeface.SERIF) ? "serif" : SANS;
        int edge = s.hasBackgroundColor() && Color.alpha(s.backgroundColor) > 60 ? BOX : s.hasEdgeType() && s.edgeType == CaptioningManager.CaptionStyle.EDGE_TYPE_DROP_SHADOW ? SHADOW : OUTLINE;
        return USUAL.font(font).size(Math.round(100 * m.getFontScale())).color(s.hasForegroundColor() ? s.foregroundColor : WHITE).edge(edge);
    }

    void keep(Context context) {
        prefs(context).edit().putString(FONT, font).putBoolean(BOLD, bold).putInt(SIZE, size).putInt(COLOR, color).putInt(EDGE, edge)
                .putInt(HEIGHT, height).putBoolean(COLORFUL, colorful).apply();
    }

    /** As at first */
    static void forget(Context context) {
        prefs(context).edit().clear().apply();
    }

    /** Null: nobody has changed anything. A font of one's own stays on the phone it's on */
    @Nullable
    static JSONObject save(Context context) throws JSONException {
        if (prefs(context).getAll().isEmpty()) return null;
        CaptionLook l = of(context);
        return new JSONObject().put(FONT, l.font.equals(OWN) ? SANS : l.font).put(BOLD, l.bold).put(SIZE, l.size).put(COLOR, l.color).put(EDGE, l.edge)
                .put(HEIGHT, l.height).put(COLORFUL, l.colorful);
    }

    static void load(Context context, @Nullable JSONObject o) {
        if (o == null) {
            forget(context);
            return;
        }
        new CaptionLook(o.optString(FONT, SANS), o.optBoolean(BOLD), o.optInt(SIZE, 100), o.optInt(COLOR, WHITE), o.optInt(EDGE), o.optInt(HEIGHT), o.optBoolean(COLORFUL, true)).keep(context);
    }

    // ---- Letters

    @Nullable private static Typeface own;

    static File ownFont(Context context) {
        return new File(context.getFilesDir(), "subtitles.font");
    }

    Typeface typeface(Context context) {
        if (font.equals(OWN)) {
            File f = ownFont(context);
            if (own == null && f.exists()) own = read(f);
            if (own != null) return bold ? Typeface.create(own, Typeface.BOLD) : own;
        }
        // A bit heavier than usual: there's a picture behind it, and it moves
        if (font.equals(SANS) || font.equals(OWN)) return Typeface.create(bold ? "sans-serif" : "sans-serif-medium", bold ? Typeface.BOLD : Typeface.NORMAL);
        return Typeface.create(font, bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    /** Android doesn't complain about a file that isn't one. It just takes its usual letters */
    @Nullable
    private static Typeface read(File f) {
        try {
            Typeface t = Typeface.createFromFile(f);
            return t == null || t.equals(Typeface.DEFAULT) ? null : t;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** One's own font, kept as a copy. False: it isn't one. Not on the main thread */
    static boolean take(Context context, Uri from) throws IOException {
        File next = new File(context.getFilesDir(), "subtitles.new");
        try (InputStream in = context.getContentResolver().openInputStream(from); OutputStream out = new FileOutputStream(next)) {
            if (in == null) throw new IOException();
            byte[] b = new byte[64 << 10];
            long all = 0;
            for (int n; (n = in.read(b)) > 0; ) {
                if ((all += n) > BIGGEST_FONT) throw new IOException("Too big");
                out.write(b, 0, n);
            }
        } catch (SecurityException e) {
            throw new IOException(e);
        }
        Typeface t = isFont(next) ? read(next) : null;
        if (t == null || !next.renameTo(ownFont(context))) {
            if (!next.delete()) next.deleteOnExit();
            return false;
        }
        own = null;
        return true;
    }

    /** By how it begins: TrueType, OpenType, or some of them in one file */
    private static boolean isFont(File f) throws IOException {
        byte[] b = new byte[4];
        try (InputStream in = new java.io.FileInputStream(f)) {
            if (in.read(b) != 4) return false;
        }
        String s = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
        return s.equals("\0\1\0\0") || s.equals("OTTO") || s.equals("true") || s.equals("ttcf");
    }
}
