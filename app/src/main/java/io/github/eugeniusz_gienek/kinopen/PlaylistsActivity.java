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
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

/** The playlists made in Kinopen, and the way to those that are files somewhere */
public class PlaylistsActivity extends Page {
    private static final int OPEN = 30, ASK = 3;
    /** What different phones and clouds call them. Some don't know them at all */
    private static final String[] KINDS = {"audio/x-mpegurl", "audio/mpegurl", "application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/m3u",
            "application/octet-stream", "text/plain"};

    private List<Playlists.Saved> all = Collections.emptyList();
    private boolean read;
    private final Rows rows = new Rows();

    @Override
    int place() {
        return R.id.nav_playlists;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_playlists);
        keepClear(findViewById(R.id.page));
        head(R.string.playlists);
        findViewById(R.id.create).setOnClickListener(v -> askName(R.string.playlist_create, null, null, called ->
                Playlists.create(this, called, Collections.emptyList(), f -> {
                    if (f == null) Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show();
                    else startActivity(PlaylistActivity.at(this, Uri.fromFile(f), called));
                })));
        findViewById(R.id.open_file).setOnClickListener(v -> openFile());
        findViewById(R.id.status).setOnClickListener(v -> askForMusic(ASK));
        ListView list = findViewById(R.id.playlists);
        list.setAdapter(rows);
        list.setOnItemClickListener((l, v, at, id) -> startActivity(PlaylistActivity.at(this, Uri.fromFile(all.get(at).file), all.get(at).name)));
        list.setOnItemLongClickListener((l, v, at, id) -> {
            Playlists.Saved s = all.get(at);
            Context app = getApplicationContext();
            PopupMenu menu = new PopupMenu(this, v, Gravity.END);
            forQueue(menu.getMenu(), s.name, () -> all(app, Uri.fromFile(s.file)));
            ownPlaylist(menu.getMenu(), s.file, s.name, now -> read());
            menu.show();
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        read();
        show();
    }

    private void read() {
        Context app = getApplicationContext();
        Playlists.later(() -> {
            List<Playlists.Saved> now = Playlists.all(app);
            runOnUiThread(() -> {
                all = now;
                read = true;
                show();
            });
        });
    }

    private void show() {
        rows.notifyDataSetChanged();
        findViewById(R.id.message).setVisibility(read && all.isEmpty() ? View.VISIBLE : View.GONE);
        findViewById(R.id.status).setVisibility(Access.music(this) ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onRequestPermissionsResult(int request, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == ASK && results.length > 0) musicAnswered();
    }

    /** With the phone's own picker: that one may see everything */
    private void openFile() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                                           .putExtra(Intent.EXTRA_MIME_TYPES, KINDS), OPEN);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.backup_no_picker, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, @Nullable Intent data) {
        if (request != OPEN) super.onActivityResult(request, result, data);
        else if (result == RESULT_OK && data != null && data.getData() != null)
            startActivity(PlaylistActivity.at(this, data.getData(), null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    private final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return all.size();
        }

        @Override
        public Playlists.Saved getItem(int at) {
            return all.get(at);
        }

        @Override
        public long getItemId(int at) {
            return at;
        }

        @Override
        public View getView(int at, View old, ViewGroup in) {
            View row = old != null ? old : getLayoutInflater().inflate(R.layout.playlist, in, false);
            Playlists.Saved s = getItem(at);
            ImageView picture = row.findViewById(R.id.item_picture);
            if (old == null) round(picture);
            Entries.picture(picture, s.first, true);
            ((TextView) row.findViewById(R.id.item_name)).setText(s.name);
            ((TextView) row.findViewById(R.id.item_count)).setText(s.count == 0 ? getString(R.string.folder_none)
                    : getResources().getQuantityString(R.plurals.count, s.count, s.count));
            return row;
        }
    }
}
