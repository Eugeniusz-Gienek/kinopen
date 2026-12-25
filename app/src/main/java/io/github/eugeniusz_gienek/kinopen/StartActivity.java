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

import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.File;
import java.util.List;

/** Open a video, or go on with one of the last ones */
public class StartActivity extends Page {
    private static final int SHOWN = 5;

    /** Where the video just closed was left gets written down a moment after this page is back */
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> showRecent();
    private final Runnable listed = this::showLibrary;
    /** All of the last ones, not just the first few */
    private boolean more;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_start);
        keepClear(findViewById(R.id.page));
        int high = new Panel(this).hasHigh() ? View.VISIBLE : View.GONE;
        findViewById(R.id.panel).setVisibility(high);
        findViewById(R.id.compare).setVisibility(high);
        findViewById(R.id.compare).setOnClickListener(v -> startActivity(new Intent(this, CompareActivity.class)));
        findViewById(R.id.open).setOnClickListener(v -> {
            if (Choices.on(this, Choices.PHONES_PICKER)) pick();
            else startActivity(VideosActivity.at(this, Choices.folder(this)));
        });
        findViewById(R.id.all_videos).setOnClickListener(v -> startActivity(VideosActivity.all(this)));
        findViewById(R.id.settings).setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.network).setOnClickListener(v -> startActivity(NetworkActivity.at(this, null, null)));
        findViewById(R.id.playlists).setOnClickListener(v -> startActivity(new Intent(this, PlaylistsActivity.class)));
        findViewById(R.id.phone).setOnClickListener(v -> startActivity(new Intent(this, PhoneActivity.class)));
        findViewById(R.id.recent_more).setOnClickListener(v -> {
            more = !more;
            showRecent();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        Recent.listen(this, changed, true);
        showRecent();
        boolean library = Choices.on(this, Choices.LIBRARY);
        findViewById(R.id.all_videos).setVisibility(library ? View.VISIBLE : View.GONE);
        if (!library) return;
        Library.of(this).listen(listed, true);
        Library.of(this).open();
        showLibrary();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Recent.listen(this, changed, false);
        Library.of(this).listen(listed, false);
    }

    private void showLibrary() {
        Library l = Library.of(this);
        String count = l.searching() ? l.done() + (l.total() > 0 ? " / " + l.total() : "…") : l.loaded() ? String.valueOf(l.videos().size()) : null;
        ((TextView) findViewById(R.id.all_videos)).setText(count == null ? getString(R.string.all_videos) : getString(R.string.all_videos_count, count));
    }

    private void showRecent() {
        ViewGroup list = findViewById(R.id.recent);
        list.removeAllViews();
        List<Recent.Video> all = Recent.all(this);
        // Handed over by another app for that one time: there's no way back to it
        all.removeIf(v -> !mayRead(v.uri));
        int shown = more ? all.size() : Math.min(SHOWN, all.size());
        TextView rest = findViewById(R.id.recent_more);
        rest.setVisibility(all.size() > SHOWN ? View.VISIBLE : View.GONE);
        rest.setText(more ? getString(R.string.show_fewer) : getString(R.string.show_more, all.size() - SHOWN));
        for (Recent.Video v : all.subList(0, shown)) {
            View row = getLayoutInflater().inflate(R.layout.recent_video, list, false);
            ((TextView) row.findViewById(R.id.video_name)).setText(v.name);
            ((TextView) row.findViewById(R.id.video_time)).setText(
                    v.position > 0 ? getString(R.string.watched_of, Words.time(v.position), Words.time(v.duration)) : Words.time(v.duration));
            TextView facts = row.findViewById(R.id.video_facts);
            facts.setVisibility(View.GONE);
            // Not each time this page opens: it takes a piece of the video
            if (Contract.isOurs(v.uri)) {
                facts.setText(R.string.network_from);
                facts.setVisibility(View.VISIBLE);
            } else Facts.ask(this, v.uri.toString(), v.uri, f -> {
                facts.setText(Words.facts(this, f, 0));
                facts.setVisibility(f.unreadable() ? View.GONE : View.VISIBLE);
            });
            ProgressBar progress = row.findViewById(R.id.video_progress);
            progress.setVisibility(v.position > 0 ? View.VISIBLE : View.GONE);
            progress.setMax((int) Math.max(1, v.duration / 1000));
            progress.setProgress((int) (v.position / 1000));
            row.setOnClickListener(x -> tapped(v.uri, v.name, ((TextView) row.findViewById(R.id.video_time)).getText()));
            row.findViewById(R.id.video_remove).setOnClickListener(x -> {
                forget(v.uri);
                Recent.remove(this, v.uri);
            });
            list.addView(row);
        }
        findViewById(R.id.nothing_yet).setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
    }

    private boolean mayRead(Uri uri) {
        if (Contract.isOurs(uri)) return NetworkActivity.there(this);
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) return uri.getPath() != null && new File(uri.getPath()).canRead();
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
}
