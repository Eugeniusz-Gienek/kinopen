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

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Language;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/** What goes for the whole app */
public class SettingsActivity extends Page {
    private static final int ASK = 1;

    private ViewGroup list;
    private final Runnable listed = this::show;
    private final BackupDialogs backup = new BackupDialogs(this, this::show);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        keepClear(findViewById(R.id.page));
        head(R.string.settings);
        list = findViewById(R.id.list);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Library.of(this).listen(listed, true);
        if (Choices.on(this, Choices.LIBRARY)) Library.of(this).open();
        show();
        if (!OpensVideos.onlyOnce(this)) return;
        if (OpensVideos.stuck()) {
            Choices.set(this, Choices.STUCK, true);
            stuck();
        }
        else askWhoOpensVideos(R.string.opens_videos_once_title, getString(R.string.opens_videos_once, PhoneWords.always(this)));
    }

    @Override
    protected void onPause() {
        super.onPause();
        Library.of(this).listen(listed, false);
    }

    private void show() {
        list.removeAllViews();
        language();
        heading(R.string.settings_player, 20, 20);
        onOff(R.string.turns, R.string.turns_about, Choices.TURNS);
        onOff(R.string.cut_bars, R.string.cut_bars_about, Choices.CUT_BARS);
        onOff(R.string.wave, R.string.wave_about, Choices.WAVE);
        leaving();
        heading(R.string.settings_files, 20, 28);
        opensVideos();
        onOff(R.string.ask_play, R.string.ask_play_about, Choices.ASK_PLAY);
        onOff(R.string.wide, R.string.wide_about, Choices.WIDE);
        if (Choices.on(this, Choices.WIDE)) {
            boolean three = Choices.on(this, Choices.WIDE_THREE);
            setting(getString(R.string.wide_three), null, three, () -> {
                Choices.set(this, Choices.WIDE_THREE, !three);
                show();
            }).setVisibility(View.GONE);
        }
        onOff(R.string.letters, R.string.letters_about, Choices.LETTERS);
        onOff(R.string.skip_music, R.string.skip_music_about, Choices.SKIP_MUSIC);
        onOff(R.string.phones_picker, R.string.phones_picker_about, Choices.PHONES_PICKER);

        boolean on = Choices.on(this, Choices.LIBRARY);
        setting(getString(R.string.library), getString(R.string.library_about), on, () -> library(!on));
        if (on) {
            Library l = Library.of(this);
            setting(getString(R.string.where), Words.where(this, l), null, () -> startActivity(WhereActivity.at(this, null)));
            setting(getString(l.searchedAt() > 0 ? R.string.search_again : R.string.search), Words.library(this, l), null, () -> {
                if (l.searching()) l.stop();
                else askToSearch(null);
            });
        }
        if (Addon.installed(this)) kept();
        heading(R.string.heat, 20, 28);
        int warn = Choices.warnFrom(this), alert = Choices.alertFrom(this);
        onOff(R.string.heat_warn, R.string.heat_warn_about, Choices.HEAT_WARN);
        onOff(R.string.heat_alert_on, R.string.heat_alert_about, Choices.HEAT_ALERT);
        if (Choices.on(this, Choices.HEAT_WARN)) setting(getString(R.string.heat_warn_from, Words.degrees(this, warn)), getString(R.string.heat_from_about), null,
                () -> chooseHeat(R.string.heat_warn, Heat.LEAST, alert - 1, warn, Heat.WARN, to -> Choices.heatFrom(this, to, alert)));
        if (Choices.on(this, Choices.HEAT_ALERT)) setting(getString(R.string.heat_alert_from, Words.degrees(this, alert)), getString(R.string.heat_from_about), null,
                () -> chooseHeat(R.string.heat_alert_on, warn + 1, Heat.MOST, alert, Heat.ALERT, to -> Choices.heatFrom(this, warn, to)));
        if (BackupDialogs.possible()) {
            heading(R.string.backup, 20, 28);
            setting(getString(R.string.backup_save), getString(R.string.backup_save_short), null, backup::save);
            setting(getString(R.string.backup_load), getString(R.string.backup_load_short), null, backup::load);
        }
        // Also behind the "i" on the start page, but not everybody taps that. It says what's on that page, and isn't a part of what's above it
        View phone = (View) setting(getString(R.string.phone), String.join(" · ", getString(R.string.screen), getString(R.string.heat), getString(R.string.decoders)), null,
                () -> startActivity(new Intent(this, PhoneActivity.class))).getParent().getParent();
        phone.setId(R.id.phone);
        ((LinearLayout.LayoutParams) phone.getLayoutParams()).topMargin = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28, getResources().getDisplayMetrics()));
        version();
    }

    /** Its name is there in English, too: whoever has chosen the wrong one has to find the way back */
    private void language() {
        String now = Language.now(this), name = getString(R.string.language);
        setting(name.equals("Language") ? name : name + " (Language)", now.isEmpty() ? getString(R.string.language_phone) : Language.name(now), null, () -> {
            List<String> all = new ArrayList<>(Arrays.asList(getResources().getStringArray(R.array.languages)));
            Collator c = Collator.getInstance();
            all.sort((a, b) -> c.compare(Language.name(a), Language.name(b)));
            all.add(0, Language.PHONE);
            String[] names = new String[all.size()];
            for (int n = 0; n < names.length; n++) names[n] = n == 0 ? getString(R.string.language_phone) : Language.name(all.get(n));
            new AlertDialog.Builder(this).setTitle(R.string.language).setSingleChoiceItems(names, all.indexOf(now), (d, which) -> {
                d.dismiss();
                Language.set(this, all.get(which));
                NetworkActivity.speak(this);
                // From Android 13 on it does that itself
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) recreate();
            }).setNegativeButton(R.string.cancel, null).show();
        });
    }

    /** A video that plays while somebody goes to another app or locks the phone */
    private void leaving() {
        String now = Choices.leaving(this);
        setting(getString(R.string.leaving), getString(Choices.leavingWords(now)), null, () -> {
            String[] all = new String[Choices.LEAVING.length];
            for (int n = 0; n < all.length; n++) all[n] = getString(Choices.leavingWords(Choices.LEAVING[n]));
            new AlertDialog.Builder(this).setTitle(R.string.leaving).setSingleChoiceItems(all, Arrays.asList(Choices.LEAVING).indexOf(now), (d, which) -> {
                Choices.leaving(this, Choices.LEAVING[which]);
                d.dismiss();
                show();
            }).setNegativeButton(R.string.cancel, null).show();
        });
    }

    /** One step after the other: nobody hits 43 °C on a slider */
    private void chooseHeat(int title, int from, int to, int now, int usual, IntConsumer then) {
        String[] all = new String[to - from + 1];
        for (int n = 0; n < all.length; n++) all[n] = from + n == usual ? getString(R.string.usual, Words.degrees(this, from + n)) : Words.degrees(this, from + n);
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(all, now - from, (d, which) -> {
            then.accept(from + which);
            d.dismiss();
            show();
        }).setNegativeButton(R.string.cancel, null).show();
    }

    /** What's known about videos on servers, and how much space it may take */
    private void kept() {
        int limit = Choices.keep(this);
        TextView about = setting(getString(R.string.keep), keepWords(limit), null, () -> {
            String[] all = new String[Kept.LIMITS.length];
            int now = 0;
            for (int n = 0; n < all.length; n++) {
                all[n] = keepWords(Kept.LIMITS[n]);
                if (Kept.LIMITS[n] == limit) now = n;
            }
            new AlertDialog.Builder(this).setTitle(R.string.keep).setSingleChoiceItems(all, now, (d, which) -> {
                Choices.keep(this, Kept.LIMITS[which]);
                Kept.changed(getApplicationContext(), this::showIfThere);
                if (Kept.LIMITS[which] == Kept.NOTHING) Waves.clear(this);
                d.dismiss();
                show();
            }).setNeutralButton(R.string.keep_clear, (d, which) -> {
                Previews.clear();
                Facts.clear();
                Kept.clear(getApplicationContext(), this::showIfThere);
                Waves.clear(this);
            }).setNegativeButton(R.string.cancel, null).show();
        });
        if (limit != Kept.NOTHING) Kept.size(getApplicationContext(), bytes ->
                about.setText(getString(R.string.keep_now, keepWords(limit), Words.size(this, bytes))));
    }

    private void showIfThere() {
        if (!isFinishing() && !isDestroyed()) show();
    }

    private String keepWords(int mb) {
        return mb == Kept.NOTHING ? getString(R.string.keep_nothing) : mb == Kept.NO_LIMIT ? getString(R.string.keep_all)
                : getString(R.string.keep_most, Words.size(this, mb * 1_000_000L));
    }

    private void library(boolean on) {
        if (!on) {
            Choices.set(this, Choices.LIBRARY, false);
            Library.of(this).remove();
            show();
            return;
        }
        if (Access.now(this) == Access.NONE) {
            Access.ask(this, ASK);
            return;
        }
        Choices.set(this, Choices.LIBRARY, true);
        Library.of(this).open();
        show();
        // Changed their mind: then there's no list, either
        askToSearch(() -> library(false));
    }

    @Override
    protected void onActivityResult(int request, int result, @Nullable Intent data) {
        if (!backup.result(request, result, data)) super.onActivityResult(request, result, data);
    }

    @Override
    public void onRequestPermissionsResult(int request, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != ASK || results.length == 0) return;
        Folders.forgetAll();
        if (Access.now(this) != Access.NONE) library(true);
        else if (Access.onlyInSettings(this)) startActivity(Access.settings(this));
    }

    // ---- The rows

    private void heading(int text, int size, int above) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(size);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, above, getResources().getDisplayMetrics()));
        list.addView(t, p);
    }

    private void opensVideos() {
        boolean kinopen = OpensVideos.kinopen(this);
        if (kinopen) Choices.set(this, Choices.STUCK, false);
        String another = kinopen ? null : OpensVideos.another(this);
        setting(getString(R.string.opens_videos), kinopen ? getString(R.string.opens_videos_on)
                : another != null ? getString(R.string.opens_videos_another, another) : getString(R.string.opens_videos_asks), null, () -> {
            // No use in tapping through the question again
            if (!kinopen && Choices.on(this, Choices.STUCK)) stuck();
            else if (!kinopen) askWhoOpensVideos(R.string.opens_videos_title, getString(R.string.opens_videos_how, PhoneWords.always(this)));
        });
    }

    private void askWhoOpensVideos(int title, String how) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(how)
                .setPositiveButton(R.string.go_on, (d, which) -> OpensVideos.ask(this))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void stuck() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.opens_videos_stuck_title)
                .setMessage(getString(R.string.opens_videos_stuck, PhoneWords.always(this), PhoneWords.resetApps(this)))
                .setPositiveButton(R.string.opens_videos_copy, (d, which) -> {
                    ClipboardManager board = getSystemService(ClipboardManager.class);
                    if (board != null) board.setPrimaryClip(ClipData.newPlainText("adb", MakeDefault.COMMAND));
                })
                .setNeutralButton(R.string.opens_videos_apps, (d, which) -> {
                    // After that it's worth another try
                    Choices.set(this, Choices.STUCK, false);
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_SETTINGS));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(this, R.string.opens_videos_no_settings, Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void version() {
        TextView t = new TextView(this);
        t.setText(getString(R.string.version, BuildConfig.VERSION_NAME));
        t.setTextColor(getColor(R.color.text_dim));
        t.setTextSize(13);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24, getResources().getDisplayMetrics()));
        list.addView(t, p);
    }

    private void onOff(int name, int about, String what) {
        boolean on = Choices.on(this, what);
        setting(getString(name), getString(about), on, () -> {
            Choices.set(this, what, !on);
            show();
        });
    }

    private TextView setting(String name, @Nullable String about, @Nullable Boolean on, Runnable does) {
        View row = getLayoutInflater().inflate(R.layout.setting, list, false);
        ((TextView) row.findViewById(R.id.setting_name)).setText(name);
        ((TextView) row.findViewById(R.id.setting_about)).setText(about);
        Switch s = row.findViewById(R.id.setting_on);
        s.setVisibility(on == null ? View.GONE : View.VISIBLE);
        s.setChecked(on != null && on);
        row.setOnClickListener(v -> does.run());
        list.addView(row);
        return row.findViewById(R.id.setting_about);
    }
}
