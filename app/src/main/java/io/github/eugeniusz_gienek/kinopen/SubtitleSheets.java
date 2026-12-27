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

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Tracks;
import androidx.media3.session.MediaController;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Locale;

/** The pages for the subtitles in the player's box on the side: which ones, when, and what they look like */
final class SubtitleSheets {
    private static final int FILE = 51, FOLDER = 52, FONT = 53;
    private static final String SAMPLE = "Aa Ąą Її 4K";

    private final PlayerActivity on;
    private final Subtitles subtitles;
    private final Captions view;
    /** The one that somebody was asked to allow */
    @Nullable private File folder;
    /** Moved to the side by somebody: they stay there when the page is made again */
    private int fontsAt;

    SubtitleSheets(PlayerActivity on, Subtitles subtitles, Captions view) {
        this.on = on;
        this.subtitles = subtitles;
        this.view = view;
    }

    private String text(int id, Object... with) {
        return on.getString(id, with);
    }

    private Locale language() {
        return on.getResources().getConfiguration().getLocales().get(0);
    }

    private float dp() {
        return on.getResources().getDisplayMetrics().density;
    }

    // ---- Which ones

    /** What's chosen, in words */
    String now() {
        SubFile f = subtitles.file();
        if (f != null) return f.title(language());
        MediaController c = on.player();
        if (subtitles.from() == Subtitles.From.INSIDE && c != null) for (Tracks.Group g : c.getCurrentTracks().getGroups())
            for (int n = 0; g.getType() == C.TRACK_TYPE_TEXT && n < g.length; n++) if (g.isTrackSelected(n)) return on.trackName(g.getTrackFormat(n), n + 1);
        return text(subtitles.any() ? R.string.off : R.string.none);
    }

    void choose() {
        MediaController c = on.player();
        if (c == null) return;
        on.sheet(R.string.subtitles, on::mainSheet);
        SubFinder.Found found = subtitles.found();
        SubFile chosen = subtitles.file();
        if (subtitles.any()) on.row(text(R.string.off), null, !subtitles.on(), () -> {
            subtitles.off();
            on.closeSheet();
        });
        int number = 0;
        for (Tracks.Group g : c.getCurrentTracks().getGroups()) {
            if (g.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int n = 0; n < g.length; n++) {
                int track = n;
                String called = on.trackName(g.getTrackFormat(n), ++number);
                boolean can = g.isTrackSupported(n);
                on.row(can ? called : text(R.string.track_unplayable, called), text(R.string.sub_inside), chosen == null && g.isTrackSelected(n), !can ? null : () -> {
                    subtitles.inside(g, track);
                    on.closeSheet();
                });
            }
        }
        boolean listed = false;
        for (SubFile f : found.files) {
            boolean it = chosen != null && chosen.uri.equals(f.uri);
            listed |= it;
            file(f, it);
        }
        // From somewhere else
        if (chosen != null && !listed) file(chosen, true);
        if (subtitles.looking() && found.files.isEmpty()) on.row(text(R.string.sub_looking), null, false, null);
        else if (found.problem != null) on.row(found.problem, null, false, null);
        else if (!subtitles.any()) on.row(text(R.string.sub_none), null, false, null);
        // Not for everybody each time: only if one is there, or if nothing else is
        if (found.folder != null && (found.locked != null || !subtitles.looking() && found.files.isEmpty()))
            on.row(text(R.string.sub_folder), found.locked != null ? text(R.string.sub_folder_locked, found.locked) : text(R.string.sub_folder_about), false, () -> {
                folder = found.folder;
                ask(SubFinder.toAllow(on, folder), FOLDER);
            });
        on.row(text(R.string.sub_choose), text(R.string.sub_choose_about), false, () -> ask(SubFinder.toChoose(on, on.video(), "*/*"), FILE));
        if (!subtitles.on()) return;
        line();
        on.row(text(R.string.sub_timing), shifted(), false, () -> on.openSheet(this::timing));
        on.row(text(R.string.sub_look), null, false, () -> on.openSheet(this::look));
        // With Unicode there's nothing to be wrong about
        if (chosen != null && (subtitles.charset() != null || !subtitles.letters().startsWith("UTF-")))
            on.row(text(R.string.sub_letters), text(R.string.sub_letters_read, called(subtitles.letters())), false, () -> on.openSheet(this::letters));
    }

    private void file(SubFile f, boolean chosen) {
        String title = f.title(language());
        on.row(title, title.equals(f.name) ? null : f.name, chosen, () -> {
            subtitles.file(f);
            on.closeSheet();
        });
    }

    private void line() {
        View v = new View(on);
        v.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(dp())));
        p.setMargins(Math.round(16 * dp()), Math.round(6 * dp()), Math.round(16 * dp()), Math.round(6 * dp()));
        on.sheetRows().addView(v, p);
    }

    private void ask(Intent i, int request) {
        MediaController c = on.player();
        // Nobody wants to miss something meanwhile
        if (c != null) c.pause();
        try {
            on.startActivityForResult(i, request);
        } catch (ActivityNotFoundException e) {
            on.tell(text(R.string.report_failed, String.valueOf(e.getMessage())));
        }
    }

    /** False: it's about something else */
    boolean picked(int request, int result, @Nullable Intent data) {
        if (request != FILE && request != FOLDER && request != FONT) return false;
        Uri of = result == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (of == null) return true;
        if (request == FILE) subtitles.picked(of);
        else if (request == FONT) font(of);
        else if (folder != null) {
            boolean right;
            try {
                right = SubFinder.allow(on, of, folder);
            } catch (SecurityException e) {
                right = false;
            }
            if (!right) on.tell(text(R.string.sub_folder_other, Folders.name(on, folder)));
            subtitles.look(true);
        }
        return true;
    }

    // ---- When

    /** "1.5 s later" */
    private String shifted() {
        long ms = subtitles.shift();
        if (ms == 0) return text(R.string.sub_as_they_are);
        return text(ms > 0 ? R.string.sub_later : R.string.sub_earlier, String.format(language(), "%.1f", Math.abs(ms) / 1000f));
    }

    private void timing() {
        on.sheet(R.string.sub_timing, this::choose);
        ViewGroup rows = on.sheetRows();
        TextView value = words(shifted(), 24);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setTextColor(on.getColor(R.color.text));
        value.setGravity(Gravity.CENTER);
        rows.addView(value);
        LinearLayout buttons = new LinearLayout(on);
        // Minus is on the left, everywhere
        buttons.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        for (long by : new long[]{-5000, -500, -Subtitles.STEP_MS, Subtitles.STEP_MS, 500, 5000}) {
            Button b = new Button(on, null, android.R.attr.borderlessButtonStyle);
            b.setText(String.format(language(), by % 1000 == 0 ? "%+.0f" : "%+.1f", by / 1000f));
            b.setTextSize(16);
            b.setPadding(0, 0, 0, 0);
            b.setMinimumWidth(0);
            b.setMinWidth(0);
            b.setOnClickListener(v -> subtitles.shift(by));
            buttons.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        rows.addView(buttons);
        if (subtitles.shift() != 0) reset(() -> subtitles.shift(0));
        rows.addView(words(text(R.string.sub_timing_about), 14));
        // The ones inside a video were made for it
        if (subtitles.from() != Subtitles.From.FILE) return;
        line();
        rows.addView(words(text(R.string.sub_drift), 14));
        int[] says = {R.string.sub_drift_no, R.string.sub_drift_late, R.string.sub_drift_early};
        for (int n = Subtitles.STAYS; n <= Subtitles.EARLIER; n++) {
            int how = n;
            on.row(text(says[n]), null, subtitles.drift() == n, () -> subtitles.drift(how));
        }
    }

    private TextView words(String says, int size) {
        TextView t = new TextView(on);
        t.setText(says);
        t.setTextSize(size);
        t.setTextColor(on.getColor(R.color.text_dim));
        t.setPadding(Math.round(16 * dp()), Math.round(6 * dp()), Math.round(16 * dp()), Math.round(6 * dp()));
        return t;
    }

    private void reset(Runnable does) {
        TextView t = new TextView(on, null, 0, R.style.TextAction);
        t.setText(R.string.delay_reset);
        t.setOnClickListener(v -> does.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMarginStart(Math.round(16 * dp()));
        on.sheetRows().addView(t, p);
    }

    // ---- With which letters

    private String called(String charset) {
        for (Encoding.Kind k : Encoding.KINDS) if (k.charset.equals(charset)) return Encoding.name(k, language());
        return charset;
    }

    private void letters() {
        on.sheet(R.string.sub_letters, this::choose);
        on.row(text(R.string.sub_letters_auto), null, subtitles.charset() == null, () -> subtitles.charset(null));
        for (Encoding.Kind k : Encoding.choices()) on.row(Encoding.name(k, language()), k.charset, k.charset.equals(subtitles.charset()), () -> subtitles.charset(k.charset));
        on.row("Unicode", Encoding.UNICODE, Encoding.UNICODE.equals(subtitles.charset()), () -> subtitles.charset(Encoding.UNICODE));
    }

    // ---- What they look like

    private void change(CaptionLook next) {
        next.keep(on);
        view.look(next);
        on.openSheet(this::look);
    }

    private void look() {
        on.sheet(R.string.sub_look, this::choose);
        CaptionLook now = CaptionLook.of(on);
        ViewGroup rows = on.sheetRows();

        // They're on the video, too, but nobody may be saying anything there, and the box can be in front of it
        FrameLayout stage = new FrameLayout(on);
        stage.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF26414D, 0xFF8FA9A0, 0xFFE8DDC4}));
        Captions sample = new Captions(on, null);
        sample.like(view);
        sample.look(now.height(0));
        sample.show(Collections.singletonList(Captions.Item.of(new Lines.Line(0, 1, SAMPLE, Collections.emptyList(), 5, Float.NaN, Float.NaN))));
        stage.addView(sample);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(76 * dp()));
        p.setMargins(Math.round(16 * dp()), 0, Math.round(16 * dp()), Math.round(8 * dp()));
        rows.addView(stage, p);

        step(R.string.look_size, now.size + " %", R.drawable.ic_minus, R.string.look_smaller, now.size > CaptionLook.LEAST ? () -> change(now.size(now.size - CaptionLook.STEP)) : null,
             R.drawable.ic_plus, R.string.look_bigger, now.size < CaptionLook.MOST ? () -> change(now.size(now.size + CaptionLook.STEP)) : null);
        step(R.string.look_place, now.height == 0 ? text(R.string.look_usual) : String.format(language(), "%+d %%", now.height),
             R.drawable.ic_lower, R.string.look_lower, now.height > CaptionLook.LOWEST ? () -> change(now.height(now.height - 2)) : null,
             R.drawable.ic_higher, R.string.look_higher, now.height < CaptionLook.HIGHEST ? () -> change(now.height(now.height + 2)) : null);

        LinearLayout colors = chips(null);
        int[] names = {R.string.look_white, R.string.look_yellow, R.string.look_gray, R.string.look_green, R.string.look_blue, R.string.look_orange};
        for (int n = 0; n < names.length; n++) {
            int c = CaptionLook.COLORS[n];
            View dot = new View(on);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            g.setStroke(Math.round((now.color == c ? 4 : 1) * dp()), now.color == c ? on.getColor(R.color.accent) : 0x99FFFFFF);
            dot.setBackground(new android.graphics.drawable.InsetDrawable(g, Math.round(7 * dp())));
            dot.setContentDescription(text(names[n]));
            dot.setSelected(now.color == c);
            dot.setOnClickListener(v -> change(now.color(c)));
            colors.addView(dot, new LinearLayout.LayoutParams(Math.round(48 * dp()), Math.round(48 * dp())));
        }
        LinearLayout edges = chips(null);
        int[] says = {R.string.look_outline, R.string.look_shadow, R.string.look_box};
        for (int n = 0; n < says.length; n++) {
            int edge = n;
            chip(edges, text(says[n]), Typeface.DEFAULT_BOLD, now.edge == n, () -> change(now.edge(edge)));
        }
        HorizontalScrollView[] all = new HorizontalScrollView[1];
        LinearLayout fonts = chips(all);
        String[] called = {"Sans", "Condensed", "Serif", "Mono", "Casual"};
        for (int n = 0; n < called.length; n++) {
            CaptionLook with = now.font(CaptionLook.FONTS[n]);
            chip(fonts, called[n], with.typeface(on), now.font.equals(with.font), () -> change(with));
        }
        CaptionLook own = now.font(CaptionLook.OWN);
        boolean there = CaptionLook.ownFont(on).exists();
        // Again if it's chosen already: another one, please
        chip(fonts, text(R.string.look_own_font), there ? own.typeface(on) : Typeface.DEFAULT, now.font.equals(CaptionLook.OWN), () -> {
            if (there && !now.font.equals(CaptionLook.OWN)) change(own);
            else ask(SubFinder.toChoose(on, null, "*/*"), FONT);
        });
        all[0].post(() -> all[0].scrollTo(fontsAt, 0));
        all[0].setOnScrollChangeListener((v, x, y, ox, oy) -> fontsAt = x);

        on.row(text(R.string.look_bold), text(now.bold ? R.string.on : R.string.off), now.bold, () -> change(now.bold(!now.bold)));
        on.row(text(R.string.look_colorful), text(now.colorful ? R.string.on : R.string.off), now.colorful, () -> change(now.colorful(!now.colorful)));
        if (!now.same(CaptionLook.first(on))) reset(() -> {
            CaptionLook.forget(on);
            view.look(CaptionLook.of(on));
            on.openSheet(this::look);
        });
    }

    private void step(int title, String value, int less, int lessSays, @Nullable Runnable down, int more, int moreSays, @Nullable Runnable up) {
        View v = LayoutInflater.from(on).inflate(R.layout.sheet_step, on.sheetRows(), false);
        ((TextView) v.findViewById(R.id.step_title)).setText(title);
        ((TextView) v.findViewById(R.id.step_value)).setText(value);
        button(v.findViewById(R.id.step_less), less, lessSays, down);
        button(v.findViewById(R.id.step_more), more, moreSays, up);
        on.sheetRows().addView(v);
    }

    private void button(ImageButton b, int icon, int says, @Nullable Runnable does) {
        b.setImageResource(icon);
        b.setContentDescription(text(says));
        b.setEnabled(does != null);
        b.setAlpha(does == null ? 0.35f : 1);
        if (does != null) b.setOnClickListener(v -> does.run());
    }

    private LinearLayout chips(@Nullable HorizontalScrollView[] whole) {
        HorizontalScrollView v = (HorizontalScrollView) LayoutInflater.from(on).inflate(R.layout.sheet_chips, on.sheetRows(), false);
        on.sheetRows().addView(v);
        if (whole != null) whole[0] = v;
        return (LinearLayout) v.getChildAt(0);
    }

    private void chip(LinearLayout into, String says, Typeface with, boolean chosen, Runnable does) {
        TextView t = new TextView(on, null, 0, R.style.Pill);
        t.setText(says);
        t.setTypeface(with);
        t.setSelected(chosen);
        t.setTextColor(on.getColor(chosen ? R.color.on_accent : R.color.text));
        t.setOnClickListener(v -> does.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(36 * dp()));
        p.setMarginStart(Math.round(8 * dp()));
        into.addView(t, p);
    }

    private void font(Uri of) {
        new Thread(() -> {
            boolean took;
            try {
                took = CaptionLook.take(on.getApplicationContext(), of);
            } catch (IOException e) {
                took = false;
            }
            boolean good = took;
            String name = good ? "" : SubFinder.nameOf(on.getApplicationContext(), of);
            on.runOnUiThread(() -> {
                if (on.isFinishing() || on.isDestroyed()) return;
                if (good) change(CaptionLook.of(on).font(CaptionLook.OWN));
                else on.tell(text(R.string.look_font_bad, name));
            });
        }, "font").start();
    }
}
