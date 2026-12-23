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

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.List;

/** Open a video, or go on with one of the last ones */
public class StartActivity extends Page {
    private static final int PICK = 1, SHOWN = 12;

    /** Where the video just closed was left gets written down a moment after this page is back */
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> showRecent();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_start);
        keepClear(findViewById(R.id.page));
        findViewById(R.id.panel).setVisibility(new Panel(this).hasHigh() ? View.VISIBLE : View.GONE);
        findViewById(R.id.open).setOnClickListener(v -> pick());
        findViewById(R.id.decoders).setOnClickListener(v -> startActivity(new Intent(this, DecodersActivity.class)));
        ((TextView) findViewById(R.id.version)).setText(getString(R.string.version, BuildConfig.VERSION_NAME));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Recent.listen(this, changed, true);
        showRecent();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Recent.listen(this, changed, false);
    }

    private void showRecent() {
        ViewGroup list = findViewById(R.id.recent);
        list.removeAllViews();
        List<Recent.Video> all = Recent.all(this);
        int shown = 0;
        for (Recent.Video v : all) {
            // Handed over by another app for that one time: there's no way back to it
            if (shown == SHOWN || !mayRead(v.uri)) continue;
            shown++;
            View row = getLayoutInflater().inflate(R.layout.recent_video, list, false);
            ((TextView) row.findViewById(R.id.video_name)).setText(v.name);
            ((TextView) row.findViewById(R.id.video_time)).setText(
                    v.position > 0 ? getString(R.string.watched_of, Words.time(v.position), Words.time(v.duration)) : Words.time(v.duration));
            ProgressBar progress = row.findViewById(R.id.video_progress);
            progress.setVisibility(v.position > 0 ? View.VISIBLE : View.GONE);
            progress.setMax((int) Math.max(1, v.duration / 1000));
            progress.setProgress((int) (v.position / 1000));
            row.setOnClickListener(x -> play(v.uri));
            row.findViewById(R.id.video_remove).setOnClickListener(x -> {
                forget(v.uri);
                Recent.remove(this, v.uri);
            });
            list.addView(row);
        }
        findViewById(R.id.nothing_yet).setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
    }

    private boolean mayRead(Uri uri) {
        for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions())
            if (p.isReadPermission() && p.getUri().equals(uri)) return true;
        return false;
    }

    private void forget(Uri uri) {
        try {
            getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Wasn't held
        }
    }

    private void pick() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), PICK);
        } catch (ActivityNotFoundException e) {
            findViewById(R.id.no_picker).setVisibility(View.VISIBLE);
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

    private void play(Uri uri) {
        startActivity(new Intent(this, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(uri)
                              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }
}
