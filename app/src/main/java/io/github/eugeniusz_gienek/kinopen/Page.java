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
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Toast;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Speaks;

import java.util.Collections;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/** A page that scrolls behind the system's bars, with its content clear of them. And what several of them do */
abstract class Page extends Speaks {
    private static final int PICK = 1;

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) getWindow().setDecorFitsSystemWindows(false);
    }

    void keepClear(View page) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            page.setFitsSystemWindows(true);
            return;
        }
        page.setOnApplyWindowInsetsListener((v, all) -> {
            Insets i = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return all;
        });
    }

    /** The system's bars only come when they're pulled in */
    static void fullScreen(Window w) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c == null) return;
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsets.Type.systemBars());
        } else oldFullScreen(w);
    }

    @SuppressWarnings("deprecation")
    private static void oldFullScreen(Window w) {
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    void play(Uri uri) {
        startActivity(new Intent(this, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(uri)
                              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    /** One that somebody has tapped in a list. Whoever often hits the wrong one can have Kinopen ask first */
    void tapped(Uri uri, String name, CharSequence about) {
        if (!Choices.on(this, Choices.ASK_PLAY)) {
            play(uri);
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.ask_play_title).setMessage(TextUtils.concat(name, "\n\n", about))
                .setPositiveButton(R.string.play, (d, which) -> play(uri)).setNegativeButton(R.string.cancel, null).show();
    }

    /** The letters next to a list. Above: how many rows there are before the first of these */
    void letters(int count, IntFunction<String> name, IntPredicate folder, int above, boolean byName) {
        boolean wanted = byName && count >= Letters.FROM && Choices.on(this, Choices.LETTERS);
        ((Letters) findViewById(R.id.letters)).show(wanted ? Letter.of(count, name, folder) : Collections.emptyList(), above);
    }

    /** With the phone's own picker, which also knows USB sticks and clouds. It needs no permission */
    void pick() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), PICK);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_picker, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Plays now all the same, it just can't be offered again
        }
        play(data.getData());
    }

    /** It takes long, so nobody should start it by accident. Not: it was the first time, and the answer was no */
    void askToSearch(@Nullable Runnable not) {
        Library l = Library.of(this);
        boolean again = l.searchedAt() > 0;
        AlertDialog.Builder question = new AlertDialog.Builder(this)
                .setTitle(again ? R.string.search_again_title : R.string.search_title)
                .setMessage(getString(again ? R.string.search_again_about : R.string.search_about) + "\n\n" + getString(R.string.search_where, Words.where(this, l)))
                .setPositiveButton(R.string.search, (d, which) -> l.search())
                .setNegativeButton(R.string.cancel, (d, which) -> d.cancel())
                .setOnCancelListener(d -> {
                    if (not != null) not.run();
                });
        if (!(this instanceof WhereActivity))
            question.setNeutralButton(R.string.where_choose, (d, which) -> startActivity(WhereActivity.at(this, null)));
        question.show();
    }
}
