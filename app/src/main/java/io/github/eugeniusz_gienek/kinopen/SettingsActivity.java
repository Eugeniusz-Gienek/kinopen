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
        else askWhoOpensVideos(R.string.opens_videos_once_title, R.string.opens_videos_once);
    }

    @Override
    protected void onPause() {
        super.onPause();
        Library.of(this).listen(listed, false);
    }

    private void show() {
        list.removeAllViews();
        heading(R.string.settings, 30, 0);
        heading(R.string.settings_player, 20, 20);
        onOff(R.string.turns, R.string.turns_about, Choices.TURNS);
        onOff(R.string.sound_when_locked, R.string.sound_when_locked_about, Choices.SOUND_WHEN_LOCKED);
        heading(R.string.settings_files, 20, 28);
        opensVideos();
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
        if (BackupDialogs.possible()) {
            heading(R.string.backup, 20, 28);
            setting(getString(R.string.backup_save), getString(R.string.backup_save_short), null, backup::save);
            setting(getString(R.string.backup_load), getString(R.string.backup_load_short), null, backup::load);
        }
        version();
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
            else if (!kinopen) askWhoOpensVideos(R.string.opens_videos_title, R.string.opens_videos_how);
        });
    }

    private void askWhoOpensVideos(int title, int how) {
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
                .setMessage(R.string.opens_videos_stuck)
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

    private void setting(String name, @Nullable String about, @Nullable Boolean on, Runnable does) {
        View row = getLayoutInflater().inflate(R.layout.setting, list, false);
        ((TextView) row.findViewById(R.id.setting_name)).setText(name);
        ((TextView) row.findViewById(R.id.setting_about)).setText(about);
        Switch s = row.findViewById(R.id.setting_on);
        s.setVisibility(on == null ? View.GONE : View.VISIBLE);
        s.setChecked(on != null && on);
        row.setOnClickListener(v -> does.run());
        list.addView(row);
    }
}
