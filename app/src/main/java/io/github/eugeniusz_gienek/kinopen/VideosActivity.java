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
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The videos in one folder with what's known about them, and the folders in it. Or all the videos on the phone (see
 * Library). Each folder is a page of its own, so "back" goes where one came from.
 */
public class VideosActivity extends Page {
    private static final String FOLDER = "folder", ALL = "all", FROM_PARENT = "from_parent";
    private static final int ASK = 2;
    private static final int ORDER = 1, PICKER = 2;

    static Intent at(Context from, @Nullable File folder) {
        return new Intent(from, VideosActivity.class).putExtra(FOLDER, folder == null ? null : folder.getPath());
    }

    static Intent all(Context from) {
        return new Intent(from, VideosActivity.class).putExtra(ALL, true);
    }

    private boolean all, reading;
    /** Null: the storages to choose from, if there are several */
    @Nullable private File folder;
    @Nullable private List<Folders.Item> items;
    private List<Folders.Item> shown = Collections.emptyList();
    private final Rows rows = new Rows();
    private SwipeRefreshLayout pull;
    private TextView status, empty;
    private EditText look;
    private final Runnable listed = this::show;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_videos);
        keepClear(findViewById(R.id.page));
        all = getIntent().getBooleanExtra(ALL, false);
        String path = getIntent().getStringExtra(FOLDER);
        folder = path == null ? null : new File(path);
        if (!all && folder == null) {
            List<File> roots = Folders.roots(this);
            if (roots.size() == 1) folder = roots.get(0);
        }

        ((TextView) findViewById(R.id.folder_name)).setText(all ? getString(R.string.all_videos)
                : folder == null ? getString(R.string.storages) : Folders.name(this, folder));
        TextView where = findViewById(R.id.folder_path);
        where.setText(folder == null ? null : folder.getParent());
        where.setVisibility(folder == null || Folders.isRoot(this, folder) ? View.GONE : View.VISIBLE);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.more).setOnClickListener(this::more);
        findViewById(R.id.pick_instead).setOnClickListener(v -> pick());

        empty = findViewById(R.id.empty);
        status = findViewById(R.id.status);
        look = findViewById(R.id.look_for);
        look.setVisibility(all ? View.VISIBLE : View.GONE);
        look.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override
            public void afterTextChanged(Editable s) {
                show();
            }
        });

        pull = findViewById(R.id.pull);
        pull.setColorSchemeResources(R.color.accent);
        pull.setProgressBackgroundColorSchemeResource(R.color.card);
        pull.setOnRefreshListener(() -> {
            if (!all) {
                read();
                return;
            }
            pull.setRefreshing(false);
            if (!Library.of(this).searching()) askToSearch(null);
        });
        ListView list = findViewById(R.id.videos);
        list.setAdapter(rows);
        list.setOnItemClickListener((l, v, at, id) -> open(at));
    }

    @Override
    protected void onResume() {
        super.onResume();
        int access = Access.now(this);
        findViewById(R.id.no_access).setVisibility(access == Access.NONE ? View.VISIBLE : View.GONE);
        findViewById(R.id.more).setVisibility(access == Access.NONE ? View.GONE : View.VISIBLE);
        if (access == Access.NONE) {
            TextView allow = findViewById(R.id.allow);
            boolean settings = asked && Access.onlyInSettings(this);
            allow.setText(settings ? R.string.access_settings : R.string.access_allow);
            allow.setOnClickListener(v -> {
                if (settings) startActivity(Access.settings(this));
                else Access.ask(this, ASK);
            });
            return;
        }
        if (all) {
            Library.of(this).listen(listed, true);
            Library.of(this).open();
        } else {
            if (folder != null) Choices.folder(this, folder);
            items = Folders.remembered(folder);
            if (items == null) read();
        }
        show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Library.of(this).listen(listed, false);
    }

    /** Whether Android's question has been answered here */
    private static boolean asked;

    @Override
    public void onRequestPermissionsResult(int request, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        // An empty answer: it was interrupted
        if (request != ASK || results.length == 0) return;
        asked = true;
        // Other videos may be allowed now
        Folders.forgetAll();
    }

    private void read() {
        if (reading) return;
        reading = true;
        // Only if it takes a moment: no flicker
        pull.postDelayed(() -> pull.setRefreshing(reading), 200);
        Context app = getApplicationContext();
        new Thread(() -> {
            List<Folders.Item> found = Folders.read(app, folder);
            runOnUiThread(() -> {
                reading = false;
                pull.setRefreshing(false);
                items = found;
                show();
            });
        }, "folder").start();
    }

    // ---- What's shown

    private void show() {
        List<Folders.Item> now = new ArrayList<>();
        if (all) {
            String[] words = look.getText().toString().toLowerCase(Locale.getDefault()).trim().split("\\s+");
            for (Folders.Item i : Library.of(this).videos()) if (matches(i, words)) now.add(i);
        } else if (items != null) now.addAll(items);
        int by = Choices.sort(this);
        now.sort(Folders.order(by == Folders.MOST_DETAIL && !all ? Folders.BY_NAME : by));
        shown = now;
        rows.notifyDataSetChanged();
        boolean ready = all ? Library.of(this).loaded() && !Library.of(this).searching() : items != null;
        empty.setText(all ? R.string.nothing_found : R.string.folder_empty);
        empty.setVisibility(ready && now.isEmpty() ? View.VISIBLE : View.GONE);
        showStatus();
    }

    private boolean matches(Folders.Item i, String[] words) {
        Facts f = Facts.known(i.key());
        String in = (i.file.getPath() + " " + (f == null ? "" : Words.facts(this, f, 0))).toLowerCase(Locale.getDefault());
        for (String w : words) if (!in.contains(w)) return false;
        return true;
    }

    private void showStatus() {
        Library l = Library.of(this);
        String says = null;
        if (all) {
            String count = getResources().getQuantityString(R.plurals.count, l.videos().size(), l.videos().size());
            says = l.searching() ? Words.search(this, l)
                    : l.searchedAt() > 0 ? getString(R.string.search_last, count, Words.when(l.searchedAt()))
                    : l.loaded() ? getString(R.string.search_not_finished, count) : null;
        } else if (Access.now(this) == Access.SOME) says = getString(R.string.access_some);
        status.setText(says);
        status.setVisibility(says == null ? View.GONE : View.VISIBLE);
        status.setOnClickListener(v -> {
            if (!all) Access.ask(this, ASK);
            else if (l.searching()) l.stop();
            else askToSearch(null);
        });
    }

    private void more(View from) {
        PopupMenu menu = new PopupMenu(this, from);
        Menu m = menu.getMenu();
        int[] names = {R.string.by_name, R.string.newest_first, R.string.biggest_first, R.string.most_detail_first};
        // Without the list of all videos the details aren't known in advance
        int orders = all ? names.length : names.length - 1, now = Choices.sort(this);
        for (int n = 0; n < orders; n++) m.add(ORDER, n, n, names[n]);
        m.setGroupCheckable(ORDER, true, true);
        m.findItem(now < orders ? now : Folders.BY_NAME).setChecked(true);
        m.add(PICKER, names.length, names.length, R.string.phones_picker_once);
        menu.setOnMenuItemClickListener((MenuItem i) -> {
            if (i.getGroupId() == PICKER) pick();
            else {
                Choices.sort(this, i.getItemId());
                show();
            }
            return true;
        });
        menu.show();
    }

    // ---- Going somewhere

    /** One further up, as the first row. Not from the top, unless there are several storages */
    private boolean hasUp() {
        return !all && folder != null && (!Folders.isRoot(this, folder) || Folders.roots(this).size() > 1);
    }

    private void open(int at) {
        if (hasUp()) {
            if (at == 0) {
                up();
                return;
            }
            at--;
        }
        if (at >= shown.size()) return;
        Folders.Item i = shown.get(at);
        if (i.folder) startActivity(at(this, i.file).putExtra(FROM_PARENT, true));
        else if (i.file.canRead()) play(i.uri());
        else {
            Toast.makeText(this, R.string.gone, Toast.LENGTH_SHORT).show();
            if (all) Library.of(this).forget(i);
            else read();
        }
    }

    private void up() {
        if (!getIntent().getBooleanExtra(FROM_PARENT, false))
            startActivity(at(this, folder == null || Folders.isRoot(this, folder) ? null : folder.getParentFile()));
        finish();
    }

    private String upName() {
        return folder == null || Folders.isRoot(this, folder) || folder.getParentFile() == null ? getString(R.string.storages)
                                                                                                 : Folders.name(this, folder.getParentFile());
    }

    // ---- The rows

    private final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size() + (hasUp() ? 1 : 0);
        }

        /** Null: one further up */
        @Nullable
        @Override
        public Folders.Item getItem(int at) {
            boolean up = hasUp();
            return up && at == 0 ? null : shown.get(up ? at - 1 : at);
        }

        @Override
        public long getItemId(int at) {
            return at;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int at) {
            Folders.Item i = getItem(at);
            return i == null || i.folder ? 0 : 1;
        }

        @Override
        public View getView(int at, View old, ViewGroup in) {
            Folders.Item i = getItem(at);
            boolean folder = i == null || i.folder;
            View row = old != null ? old : getLayoutInflater().inflate(folder ? R.layout.folder : R.layout.video, in, false);
            if (folder) folder(row, i);
            else video(row, i);
            return row;
        }

        private void folder(View row, @Nullable Folders.Item i) {
            TextView name = row.findViewById(R.id.item_name), count = row.findViewById(R.id.item_count);
            ((android.widget.ImageView) row.findViewById(R.id.item_icon)).setImageResource(i == null ? R.drawable.ic_up : R.drawable.ic_folder);
            name.setText(i == null ? getString(R.string.up_to, upName()) : i.name);
            count.setVisibility(i == null ? View.GONE : View.VISIBLE);
            count.setText(null);
            row.setAlpha(1);
            row.setTag(i);
            if (i != null) Folders.inside(VideosActivity.this, i.file, in -> {
                // It may show another one by now
                if (row.getTag() != i) return;
                String videos = getResources().getQuantityString(R.plurals.count, in.videos, in.videos);
                String folders = getResources().getQuantityString(R.plurals.folders, in.folders, in.folders);
                count.setText(in.videos > 0 && in.folders > 0 ? videos + ", " + folders : in.videos > 0 ? videos : in.folders > 0 ? folders
                                      : getString(R.string.folder_none));
                // Nothing to watch in there
                if (in.videos + in.folders == 0) row.setAlpha(0.55f);
            });
        }

        private void video(View row, Folders.Item i) {
            ((TextView) row.findViewById(R.id.item_name)).setText(i.name);
            Thumbnails.show(row.findViewById(R.id.item_picture), i);
            TextView where = row.findViewById(R.id.item_folder);
            where.setVisibility(all ? View.VISIBLE : View.GONE);
            where.setText(i.file.getParent());
            String key = i.key();
            row.setTag(key);
            Facts known = Facts.known(key);
            facts(row, i, known);
            if (known == null) Facts.ask(VideosActivity.this, key, i.uri(), f -> {
                // It may show another one by now
                if (key.equals(row.getTag())) facts(row, i, f);
            });
        }

        private void facts(View row, Folders.Item i, @Nullable Facts f) {
            TextView time = row.findViewById(R.id.item_time);
            time.setVisibility(f != null && f.ms > 0 ? View.VISIBLE : View.GONE);
            if (f != null) time.setText(Words.time(f.ms));
            ((TextView) row.findViewById(R.id.item_facts)).setText(f == null ? Words.size(VideosActivity.this, i.size)
                                                                              : Words.facts(VideosActivity.this, f, i.size));
        }
    }
}
