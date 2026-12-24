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
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The servers, and the folders and videos on them. The add-on does everything that has to do with the network: Kinopen has
 * no access to it, and asks for the add-on if it isn't there. Each folder is a page of its own.
 */
public class NetworkActivity extends Page {
    private static final String TITLE = "title";
    private static final String GET_IT = "https://github.com/Eugeniusz-Gienek/kinopen/releases";

    static Intent at(Context from, @Nullable Uri folder, @Nullable String title) {
        return new Intent(from, NetworkActivity.class).setData(folder).putExtra(TITLE, title);
    }

    static boolean there(Context context) {
        return context.getPackageManager().resolveContentProvider(Contract.ADDON, 0) != null;
    }

    private static final class Item {
        final Uri uri;
        final String name, about;
        final boolean folder;
        final long size, changed;

        Item(Uri uri, String name, @Nullable String about, boolean folder, long size, long changed) {
            this.uri = uri;
            this.name = name;
            this.about = about;
            this.folder = folder;
            this.size = size;
            this.changed = changed;
        }

        String key() {
            return uri + "|" + size + "|" + changed;
        }
    }

    private static final class Found {
        final List<Item> items = new ArrayList<>();
        @Nullable String problem;
        boolean metered;
    }

    /** Folders that have been open, until the app ends or the list is pulled down */
    private static final Map<Uri, Found> OPENED = new ConcurrentHashMap<>();

    /** Null: the servers */
    @Nullable private Uri folder;
    @Nullable private Found found;
    private boolean reading;
    private List<Item> shown = Collections.emptyList();
    private final Rows rows = new Rows();
    private SwipeRefreshLayout pull;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_network);
        keepClear(findViewById(R.id.page));
        folder = getIntent().getData();
        String title = getIntent().getStringExtra(TITLE);
        ((TextView) findViewById(R.id.folder_name)).setText(title == null ? getString(R.string.network) : title);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        pull = findViewById(R.id.pull);
        pull.setColorSchemeResources(R.color.accent);
        pull.setProgressBackgroundColorSchemeResource(R.color.card);
        pull.setOnRefreshListener(this::read);
        ListView list = findViewById(R.id.videos);
        list.setAdapter(rows);
        list.setOnItemClickListener((l, v, at, id) -> open(shown.get(at)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The servers can have changed while the add-on was in front
        found = folder == null ? null : OPENED.get(folder);
        if (found == null && there(this)) read();
        show();
    }

    private void read() {
        if (reading) return;
        reading = true;
        // Only if it takes a moment: no flicker
        pull.postDelayed(() -> pull.setRefreshing(reading), 200);
        Context app = getApplicationContext();
        new Thread(() -> {
            Found f = folder == null ? servers(app) : inside(app, folder);
            if (folder != null && f.problem == null) OPENED.put(folder, f);
            runOnUiThread(() -> {
                reading = false;
                pull.setRefreshing(false);
                found = f;
                show();
            });
        }, "network").start();
    }

    private static Found servers(Context app) {
        Found f = new Found();
        try (Cursor c = app.getContentResolver().query(Contract.servers(), null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String id = c.getString(c.getColumnIndexOrThrow(Contract.ID));
                f.items.add(new Item(Contract.server(id), c.getString(c.getColumnIndexOrThrow(Contract.NAME)),
                                     c.getString(c.getColumnIndexOrThrow(Contract.ABOUT)), true, 0, 0));
            }
        } catch (RuntimeException e) {
            // An add-on with another signature: Android lets nobody in
            f.problem = app.getString(R.string.network_stranger);
        }
        return f;
    }

    private static Found inside(Context app, Uri folder) {
        Found f = new Found();
        try (Cursor c = app.getContentResolver().query(folder, null, null, null, null)) {
            if (c == null) throw new IllegalStateException();
            f.problem = c.getExtras().getString(Contract.PROBLEM);
            f.metered = c.getExtras().getBoolean(Contract.METERED);
            int name = c.getColumnIndexOrThrow(Contract.NAME), is = c.getColumnIndexOrThrow(Contract.IS_FOLDER);
            int size = c.getColumnIndexOrThrow(Contract.SIZE), changed = c.getColumnIndexOrThrow(Contract.CHANGED);
            while (c.moveToNext()) {
                String n = c.getString(name);
                boolean inside = c.getInt(is) != 0;
                if (inside || Folders.isVideo(n))
                    f.items.add(new Item(Contract.inside(folder, n, inside), n, null, inside, c.getLong(size), c.getLong(changed)));
            }
        } catch (RuntimeException e) {
            f.problem = app.getString(R.string.network_stranger);
        }
        return f;
    }

    // ---- What's shown

    private void show() {
        boolean there = there(this);
        List<Item> now = found == null ? new ArrayList<>() : new ArrayList<>(found.items);
        if (folder != null) now.sort((a, b) -> a.folder != b.folder ? (a.folder ? -1 : 1) : order(a, b));
        shown = now;
        rows.notifyDataSetChanged();

        boolean empty = there && found != null && now.isEmpty() && found.problem == null;
        String says = !there ? getString(R.string.network_get_about) : found == null ? null : found.problem != null ? found.problem
                : empty ? getString(folder == null ? R.string.network_no_servers : R.string.network_empty) : null;
        TextView message = findViewById(R.id.message);
        message.setText(says);
        findViewById(R.id.message_part).setVisibility(says == null ? View.GONE : View.VISIBLE);
        Button does = findViewById(R.id.message_does);
        does.setVisibility(!there || folder == null || (found != null && found.problem != null) ? View.VISIBLE : View.GONE);
        does.setText(!there ? R.string.network_get : folder == null ? R.string.network_add : R.string.network_again);
        does.setOnClickListener(v -> {
            if (!there) get();
            else if (folder == null) addon(Contract.FORM);
            else read();
        });
        View servers = findViewById(R.id.servers);
        servers.setVisibility(there && folder == null && !now.isEmpty() ? View.VISIBLE : View.GONE);
        servers.setOnClickListener(v -> addon(Contract.START));
        pull.setEnabled(there);
    }

    private int order(Item a, Item b) {
        int by = Choices.sort(this);
        int c = a.folder ? 0 : by == Folders.NEWEST ? Long.compare(b.changed, a.changed) : by == Folders.BIGGEST ? Long.compare(b.size, a.size) : 0;
        return c != 0 ? c : Folders.compare(a.name, b.name);
    }

    /** Kinopen itself has no way to the internet, so the browser goes there */
    private void get() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GET_IT)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, GET_IT, Toast.LENGTH_LONG).show();
        }
    }

    private void addon(String page) {
        try {
            startActivity(new Intent().setClassName(Contract.ADDON, page));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.network_stranger, Toast.LENGTH_LONG).show();
        }
    }

    private void open(Item i) {
        if (i.folder) startActivity(at(this, i.uri, i.name));
        else play(i.uri);
    }

    private final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Item getItem(int at) {
            return shown.get(at);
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
            return getItem(at).folder ? 0 : 1;
        }

        @Override
        public View getView(int at, View old, ViewGroup in) {
            Item i = getItem(at);
            View row = old != null ? old : getLayoutInflater().inflate(i.folder ? R.layout.folder : R.layout.video, in, false);
            ((TextView) row.findViewById(R.id.item_name)).setText(i.name);
            if (i.folder) {
                ((ImageView) row.findViewById(R.id.item_icon)).setImageResource(folder == null ? R.drawable.ic_network : R.drawable.ic_folder);
                TextView about = row.findViewById(R.id.item_count);
                about.setText(i.about);
                about.setVisibility(i.about == null ? View.GONE : View.VISIBLE);
                return row;
            }
            ImageView picture = row.findViewById(R.id.item_picture);
            picture.setScaleType(ImageView.ScaleType.CENTER);
            picture.setImageResource(R.drawable.ic_movie);
            String key = i.key();
            row.setTag(key);
            Facts known = Facts.known(key);
            facts(row, i, known);
            // It takes a piece of each video to find out. Not where that may cost money
            if (known == null && found != null && !found.metered) Facts.ask(NetworkActivity.this, key, i.uri, f -> {
                // It may show another one by now
                if (key.equals(row.getTag())) facts(row, i, f);
            });
            return row;
        }

        private void facts(View row, Item i, @Nullable Facts f) {
            TextView time = row.findViewById(R.id.item_time);
            time.setVisibility(f != null && f.ms > 0 ? View.VISIBLE : View.GONE);
            if (f != null) time.setText(Words.time(f.ms));
            ((TextView) row.findViewById(R.id.item_facts)).setText(f == null ? Words.size(NetworkActivity.this, i.size)
                                                                              : Words.facts(NetworkActivity.this, f, i.size));
        }
    }
}
