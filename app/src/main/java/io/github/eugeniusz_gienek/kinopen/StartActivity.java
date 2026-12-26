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
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.File;
import java.util.List;
import java.util.function.Supplier;

/** Open a video, or go on with one of the last ones */
public class StartActivity extends Page {
    private static final int SHOWN = 5;

    /** Where the video just closed was left gets written down a moment after this page is back */
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> showRecent();
    private final Runnable listed = this::showLibrary;
    /** All of the last ones, not just the first few */
    private boolean more;

    @Override
    int place() {
        return R.id.nav_home;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_start);
        keepClear(findViewById(R.id.page));
        int high = new Panel(this).hasHigh() ? View.VISIBLE : View.GONE;
        findViewById(R.id.panel).setVisibility(high);
        findViewById(R.id.compare).setVisibility(high);
        leads(R.id.compare, () -> new Intent(this, CompareActivity.class));
        leads(R.id.info, () -> new Intent(this, PhoneActivity.class));
        leads(R.id.settings, () -> new Intent(this, SettingsActivity.class));
        leads(R.id.settings_tile, () -> new Intent(this, SettingsActivity.class));
        leads(R.id.library, () -> VideosActivity.all(this));
        leads(R.id.network, () -> NetworkActivity.at(this, null, null));
        leads(R.id.playlists, () -> new Intent(this, PlaylistsActivity.class));
        findViewById(R.id.open).setOnClickListener(v -> {
            if (Choices.on(this, Choices.PHONES_PICKER)) pick();
            else startActivity(VideosActivity.at(this, Choices.folder(this)));
        });
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            // There's not much height, so the logo goes next to the words
            LinearLayout open = findViewById(R.id.open);
            open.setOrientation(LinearLayout.HORIZONTAL);
            open.setMinimumHeight(0);
            ViewGroup.LayoutParams logo = findViewById(R.id.logo).getLayoutParams();
            logo.width = logo.height = Math.round(64 * getResources().getDisplayMetrics().density);
            ((ViewGroup.MarginLayoutParams) logo).setMarginEnd(logo.width / 5);
        }
        findViewById(R.id.recent_more).setOnClickListener(v -> {
            more = !more;
            showRecent();
        });
    }

    private void leads(int button, Supplier<Intent> to) {
        findViewById(button).setOnClickListener(v -> startActivity(to.get()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Recent.listen(this, changed, true);
        showRecent();
        if (Choices.on(this, Choices.LIBRARY)) {
            Library.of(this).listen(listed, true);
            Library.of(this).open();
        }
        showLibrary();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Recent.listen(this, changed, false);
        Library.of(this).listen(listed, false);
    }

    /** How many there are, as soon as somebody has let it search for them */
    private void showLibrary() {
        Library l = Library.of(this);
        int n = l.videos().size();
        String count = !Choices.on(this, Choices.LIBRARY) ? null : l.searching() ? l.done() + (l.total() > 0 ? " / " + l.total() : "…")
                : l.loaded() && (n > 0 || l.searchedAt() > 0) ? getResources().getQuantityString(R.plurals.files, n, n) : null;
        TextView t = findViewById(R.id.library_count);
        t.setText(count);
        t.setVisibility(count == null ? View.GONE : View.VISIBLE);
    }

    private void showRecent() {
        ViewGroup list = findViewById(R.id.recent);
        list.removeAllViews();
        List<Recent.Video> all = Recent.all(this);
        // Handed over by another app for that one time: there's no way back to it, unless there's a file behind it
        Place.heal(this, all);
        all.removeIf(v -> !mayRead(v.uri));
        int shown = more ? all.size() : Math.min(SHOWN, all.size());
        TextView rest = findViewById(R.id.recent_more);
        rest.setVisibility(all.size() > SHOWN ? View.VISIBLE : View.GONE);
        rest.setText(more ? getString(R.string.show_fewer) : getString(R.string.show_more, all.size() - SHOWN));
        for (Recent.Video v : all.subList(0, shown)) {
            Entry e = new Entry(v.uri, v.name, null, v.duration);
            View row = getLayoutInflater().inflate(R.layout.recent_video, list, false);
            ((TextView) row.findViewById(R.id.video_name)).setText(v.name);
            ImageView picture = row.findViewById(R.id.video_picture);
            round(picture);
            Entries.picture(picture, e, true);
            TextView time = row.findViewById(R.id.video_time), left = row.findViewById(R.id.video_left);
            time.setText(Words.time(v.duration));
            time.setVisibility(v.duration > 0 ? View.VISIBLE : View.GONE);
            String at = v.position > 0 ? getString(R.string.watched_of, Words.time(v.position), Words.time(v.duration)) : null;
            left.setText(at);
            left.setVisibility(at == null ? View.GONE : View.VISIBLE);
            TextView facts = row.findViewById(R.id.video_facts);
            facts.setVisibility(View.GONE);
            TextView where = row.findViewById(R.id.video_where);
            Place.tell(this, v.uri, says -> {
                where.setText(says);
                where.setVisibility(says.isEmpty() ? View.GONE : View.VISIBLE);
            });
            // Not each time this page opens: it takes a piece of the video
            if (Contract.isOurs(v.uri)) Facts.last(this, v.uri, f -> mark(row, f));
            else Facts.ask(this, v.uri.toString(), v.uri, f -> {
                mark(row, f);
                facts.setText(Words.facts(this, f, 0));
                facts.setVisibility(f.unreadable() ? View.GONE : View.VISIBLE);
            });
            ProgressBar progress = row.findViewById(R.id.video_progress);
            progress.setVisibility(v.position > 0 ? View.VISIBLE : View.GONE);
            progress.setMax((int) Math.max(1, v.duration / 1000));
            progress.setProgress((int) (v.position / 1000));
            File waits = waits(v.uri);
            row.setOnClickListener(x -> {
                // The page of its folder asks for the permission, and then it's right there
                if (waits != null) startActivity(VideosActivity.at(this, waits.getParentFile()));
                else tapped(v.uri, v.name, at == null ? Words.time(v.duration) : at);
            });
            row.setOnLongClickListener(x -> {
                PopupMenu menu = new PopupMenu(this, row, Gravity.END);
                forQueue(menu.getMenu(), e);
                menu.getMenu().add(R.string.open_folder).setOnMenuItemClickListener(i -> {
                    openFolder(v.uri);
                    return true;
                });
                menu.getMenu().add(R.string.remove_from_list).setOnMenuItemClickListener(i -> {
                    remove(v.uri);
                    return true;
                });
                menu.show();
                return true;
            });
            row.findViewById(R.id.video_remove).setOnClickListener(x -> remove(v.uri));
            list.addView(row);
        }
        findViewById(R.id.nothing_yet).setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
    }

    private void remove(Uri uri) {
        forget(uri);
        Recent.remove(this, uri);
    }

    private boolean mayRead(Uri uri) {
        if (Contract.isOurs(uri)) return NetworkActivity.there(this);
        if (ContentResolver.SCHEME_FILE.equals(uri.getScheme())) return uri.getPath() != null && new File(uri.getPath()).canRead() || waits(uri) != null;
        for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions())
            if (p.isReadPermission() && p.getUri().equals(uri)) return true;
        return false;
    }

    /** It's there as far as anybody knows, but Kinopen may not read the videos on the phone (yet). Otherwise null */
    @Nullable
    private File waits(Uri uri) {
        if (!ContentResolver.SCHEME_FILE.equals(uri.getScheme()) || uri.getPath() == null || Access.now(this) == Access.ALL) return null;
        File f = new File(uri.getPath());
        return f.canRead() || !Place.isShared(this, f) ? null : f;
    }

    private void openFolder(Uri uri) {
        if (Contract.isOurs(uri)) {
            Uri folder = Contract.folderOf(uri);
            if (folder != null) Place.tell(this, uri, says -> startActivity(NetworkActivity.at(this, folder, Contract.isServer(folder) ? says : folder.getLastPathSegment())));
        } else if (uri.getPath() != null) startActivity(VideosActivity.at(this, new File(uri.getPath()).getParentFile()));
    }

    private void forget(Uri uri) {
        try {
            getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Wasn't held
        }
    }
}
