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

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Folders, the library and the servers while somebody chooses videos there for one of their playlists. What has a tick is
 * in it: each tap is saved right away. So there's nothing to lose, and "Done" is just the way back.
 */
final class Choosing {
    private static final String FOR = "choosing_for", CALLED = "choosing_called";

    /** For the intent of such a page */
    static Intent on(Intent page, File playlist, String called) {
        return page.putExtra(FOR, playlist.getPath()).putExtra(CALLED, called);
    }

    /** Null: it's a page as usual */
    @Nullable
    static Choosing of(Page page) {
        String path = page.getIntent().getStringExtra(FOR), called = page.getIntent().getStringExtra(CALLED);
        File f = path == null ? null : new File(path);
        return !Playlists.isOwn(page, f) || called == null ? null : new Choosing(page, f, called);
    }

    private final Page page;
    private final File playlist;
    private final String called;
    private Set<String> in = new HashSet<>();
    private int count;
    /** Known what's in it, so a tap can say which way */
    private boolean ready;
    /** Taps that aren't saved yet. The last one says how it is */
    private int waiting;
    private Runnable changed = () -> { };

    private Choosing(Page page, File playlist, String called) {
        this.page = page;
        this.playlist = playlist;
        this.called = called;
    }

    /** From this page to the next one: it goes on there */
    Intent on(Intent next) {
        return on(next, playlist, called);
    }

    void resume(Runnable changed) {
        this.changed = changed;
        page.findViewById(R.id.choose_bar).setVisibility(View.VISIBLE);
        ((TextView) page.findViewById(R.id.choose_name)).setText(called);
        page.findViewById(R.id.choose_done).setOnClickListener(v -> page.startActivity(PlaylistActivity.at(page, Uri.fromFile(playlist), called)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        change(lines -> false);
    }

    boolean has(Entry e) {
        return in.contains(Playlists.key(e));
    }

    boolean hasAll(List<Entry> these) {
        for (Entry e : these) if (!has(e)) return false;
        return !these.isEmpty();
    }

    void turn(Entry e) {
        if (has(e)) remove(Collections.singletonList(e));
        else add(Collections.singletonList(e));
    }

    void add(List<Entry> these) {
        if (!ready) return;
        List<Entry> all = new ArrayList<>(these);
        for (Entry e : all) if (in.add(Playlists.key(e))) count++;
        change(lines -> Playlists.append(lines, all) > 0);
        tell();
    }

    void remove(List<Entry> these) {
        if (!ready) return;
        Set<String> keys = new HashSet<>();
        for (Entry e : these) if (in.remove(Playlists.key(e))) {
            keys.add(Playlists.key(e));
            count--;
        }
        change(lines -> lines.removeIf(l -> keys.contains(Playlists.key(l))));
        tell();
    }

    private void change(Playlists.Change what) {
        waiting++;
        Playlists.change(page, playlist, what, lines -> {
            if (--waiting > 0) return;
            if (lines == null) {
                // It isn't there anymore, or the phone is full
                Toast.makeText(page, R.string.backup_failed, Toast.LENGTH_LONG).show();
                return;
            }
            ready = true;
            in = Playlists.keys(lines);
            count = lines.size();
            tell();
        });
    }

    private void tell() {
        ((TextView) page.findViewById(R.id.choose_count)).setText(ready ? count == 0 ? page.getString(R.string.folder_none)
                : page.getResources().getQuantityString(R.plurals.count, count, count) : null);
        changed.run();
    }

    /** At the end of a row */
    void show(View row, Entry e) {
        CheckBox tick = row.findViewById(R.id.item_tick);
        tick.setVisibility(View.VISIBLE);
        tick.setChecked(has(e));
    }
}
