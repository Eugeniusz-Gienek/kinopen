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
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Which folders are searched for the list of all videos. As in the file browser each folder is a page of its own: a tick
 * goes for the folder with all that's in it, and a tap on its name leads into it.
 */
public class WhereActivity extends Page {
    private static final String FOLDER = "folder";

    static Intent at(Context from, @Nullable File folder) {
        return new Intent(from, WhereActivity.class).putExtra(FOLDER, folder == null ? null : folder.getPath());
    }

    /** Null: the storages to choose from, if there are several */
    @Nullable private File folder;
    private List<File> folders = Collections.emptyList();
    private final Rows rows = new Rows();
    private Library library;
    private Button search;
    private final Runnable listed = this::show;

    @Override
    int place() {
        return R.id.nav_library;
    }

    @Override
    Intent first() {
        return VideosActivity.all(this);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_where);
        keepClear(findViewById(R.id.page));
        library = Library.of(this);
        String path = getIntent().getStringExtra(FOLDER);
        folder = path == null ? null : new File(path);
        List<File> roots = Folders.roots(this);
        if (folder == null && roots.size() == 1) folder = roots.get(0);
        boolean top = folder == null || Folders.isRoot(this, folder);

        ((TextView) findViewById(R.id.folder_name)).setText(top ? getString(R.string.where) : folder.getName());
        TextView where = findViewById(R.id.folder_path);
        where.setText(top ? null : folder.getParent());
        where.setVisibility(top ? View.GONE : View.VISIBLE);
        findViewById(R.id.where_about).setVisibility(top ? View.VISIBLE : View.GONE);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        search = findViewById(R.id.search);
        search.setOnClickListener(v -> {
            if (library.searching()) library.stop();
            else askToSearch(null);
        });
        ListView list = findViewById(R.id.videos);
        list.setAdapter(rows);
        list.setOnItemClickListener((l, v, at, id) -> open(rows.getItem(at)));
        read();
    }

    @Override
    protected void onResume() {
        super.onResume();
        library.listen(listed, true);
        library.open();
        show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        library.listen(listed, false);
    }

    private void read() {
        Context app = getApplicationContext();
        new Thread(() -> {
            List<Folders.Item> all = Folders.remembered(folder);
            if (all == null) all = Folders.read(app, folder);
            List<File> found = new ArrayList<>();
            for (Folders.Item i : all) if (i.folder) found.add(i.file);
            runOnUiThread(() -> {
                folders = found;
                show();
            });
        }, "folder").start();
    }

    private void show() {
        // Those with videos first, most of them at the top: that's what it's about
        List<File> now = new ArrayList<>(folders);
        now.sort((a, b) -> {
            int more = Integer.compare(library.known(b), library.known(a));
            return more != 0 ? more : Folders.compare(a.getName(), b.getName());
        });
        folders = now;
        rows.notifyDataSetChanged();
        boolean searching = library.searching();
        search.setText(searching ? Words.search(this, library) : getString(R.string.where_search));
        search.setEnabled(searching || library.somewhere());
        search.setAlpha(search.isEnabled() ? 1 : 0.5f);
    }

    private void open(File f) {
        if (f.equals(folder)) turn(f);
        else Folders.inside(this, f, in -> {
            // Nothing to choose from in there
            if (in.folders == 0) turn(f);
            else startActivity(at(this, f));
        });
    }

    private void turn(File f) {
        library.where(library.where().with(f.getPath(), library.where().of(f.getPath()) != Where.ALL));
    }

    /** This folder as a whole first, then those in it */
    private final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return folders.size() + (folder == null ? 0 : 1);
        }

        @Override
        public File getItem(int at) {
            return folder == null ? folders.get(at) : at == 0 ? folder : folders.get(at - 1);
        }

        @Override
        public long getItemId(int at) {
            return at;
        }

        @Override
        public View getView(int at, View old, ViewGroup in) {
            File f = getItem(at);
            View row = old != null ? old : getLayoutInflater().inflate(R.layout.where_folder, in, false);
            boolean whole = f.equals(folder);
            String name = Folders.name(WhereActivity.this, f);
            ((TextView) row.findViewById(R.id.item_name)).setText(whole ? getString(R.string.where_whole, name) : name);

            int is = library.where().of(f.getPath());
            ImageButton check = row.findViewById(R.id.item_check);
            check.setImageResource(is == Where.ALL ? R.drawable.ic_ticked : is == Where.SOME ? R.drawable.ic_ticked_partly : R.drawable.ic_unticked);
            check.setContentDescription(name + ", " + getString(is == Where.ALL ? R.string.where_ticked : is == Where.SOME ? R.string.where_ticked_partly
                                                                                                                    : R.string.where_unticked));
            check.setOnClickListener(v -> turn(f));

            View into = row.findViewById(R.id.item_into);
            into.setVisibility(View.INVISIBLE);
            row.setTag(f);
            count(row, f, null);
            if (!whole) Folders.inside(WhereActivity.this, f, inside -> {
                // It may show another one by now
                if (row.getTag() != f) return;
                into.setVisibility(inside.folders > 0 ? View.VISIBLE : View.INVISIBLE);
                count(row, f, inside);
            });
            return row;
        }

        private void count(View row, File f, @Nullable Folders.Inside inside) {
            int known = library.known(f), chosen = library.chosen(f);
            String all = known == 0 ? null : getResources().getQuantityString(R.plurals.count, known, known);
            boolean out = library.where().of(f.getPath()) == Where.NONE;
            String says = known > 0 ? out ? getString(R.string.where_out_known, all) : chosen < known ? getString(R.string.where_some, chosen, all) : all
                    : out ? getString(R.string.where_out)
                    : library.searched(f) || (inside != null && inside.videos + inside.folders == 0) ? getString(R.string.folder_none)
                    : inside != null ? Words.inside(WhereActivity.this, inside) : null;
            TextView count = row.findViewById(R.id.item_count);
            count.setText(says);
            count.setVisibility(says == null && f.equals(folder) ? View.GONE : View.VISIBLE);
            row.findViewById(R.id.item_texts).setAlpha(out || says != null && says.equals(getString(R.string.folder_none)) ? 0.55f : 1);
        }
    }
}
