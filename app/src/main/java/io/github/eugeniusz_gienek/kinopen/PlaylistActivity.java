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
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The queue, which can be changed here. Or a playlist, with what can be played of it and why the rest can't */
public class PlaylistActivity extends Page implements Entries.Does {
    private static final String TITLE = "title";
    private static final int ASK = 3;

    static Intent queue(Context from) {
        return new Intent(from, PlaylistActivity.class);
    }

    static Intent at(Context from, Uri playlist, @Nullable String title) {
        return new Intent(from, PlaylistActivity.class).setData(playlist).putExtra(TITLE, title);
    }

    /** Null: it's the queue */
    @Nullable private Uri from;
    @Nullable private Playlist playlist;
    private boolean reading, bad;
    private Entries entries;
    private final Runnable changed = this::show;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_playlist);
        keepClear(findViewById(R.id.page));
        from = getIntent().getData();
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.more).setOnClickListener(this::more);
        findViewById(R.id.play_all).setOnClickListener(v -> {
            if (from == null) goOn();
            else if (playlist != null) queueUp(playlist.entries(), 0, title());
        });
        entries = new Entries((RecyclerView) findViewById(R.id.entries), from == null, this);
        findViewById(R.id.hint).setVisibility(from == null ? View.VISIBLE : View.GONE);
        for (int id : new int[]{R.id.shuffle, R.id.repeat}) findViewById(id).setVisibility(from == null ? View.VISIBLE : View.GONE);
        findViewById(R.id.shuffle).setOnClickListener(v -> Queue.of(this).shuffle());
        findViewById(R.id.repeat).setOnClickListener(v -> Queue.of(this).repeat(!Queue.of(this).repeats()));
    }

    @Override
    protected void onResume() {
        super.onResume();
        Queue.listen(changed, true);
        if (from != null) read();
        show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Queue.listen(changed, false);
    }

    private String title() {
        String called = getIntent().getStringExtra(TITLE);
        return playlist != null && playlist.name != null ? playlist.name : called != null ? called : getString(R.string.playlist);
    }

    private void read() {
        if (reading || from == null) return;
        reading = true;
        Context app = getApplicationContext();
        Uri uri = from;
        new Thread(() -> {
            Playlist p = null;
            try {
                p = Playlist.read(app, uri);
            } catch (IOException | RuntimeException e) {
                Log.w("Kinopen", "Not a playlist: " + e);
            }
            Playlist got = p;
            runOnUiThread(() -> {
                reading = false;
                bad = got == null;
                playlist = got;
                show();
            });
        }, "playlist").start();
    }

    private void show() {
        Queue q = Queue.of(this);
        TextView title = findViewById(R.id.folder_name), message = findViewById(R.id.message), play = findViewById(R.id.play_all);
        int count, can;
        if (from == null) {
            count = can = q.waits() ? q.size() : 0;
            title.setText(count == 0 ? getString(R.string.queue) : getString(R.string.queue_count, q.at() + 1, count));
            entries.show(count == 0 ? new ArrayList<>() : Entries.of(q), q.at());
            paint(findViewById(R.id.repeat), q.repeats());
            message.setText(R.string.queue_empty);
            play.setText(R.string.play);
        } else {
            List<Entries.Row> rows = new ArrayList<>();
            if (playlist != null) for (Playlist.Row r : playlist.rows) rows.add(new Entries.Row(r.name, r.entry, r.why == Playlist.FINE ? null : getString(r.why)));
            count = rows.size();
            can = playlist == null ? 0 : playlist.entries().size();
            title.setText(title());
            entries.show(rows, -1);
            message.setText(bad ? R.string.playlist_bad : R.string.playlist_empty);
            play.setText(R.string.play_all);
        }
        message.setVisibility(count == 0 && (from == null || bad || playlist != null) ? View.VISIBLE : View.GONE);
        play.setVisibility(can > 0 ? View.VISIBLE : View.GONE);
        findViewById(R.id.hint).setVisibility(from == null && count > 1 ? View.VISIBLE : View.GONE);
        findViewById(R.id.more).setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        TextView status = findViewById(R.id.status);
        status.setText(R.string.music_access);
        status.setVisibility(playlist != null && playlist.needsPermission() ? View.VISIBLE : View.GONE);
        status.setOnClickListener(v -> askForMusic(ASK));
    }

    /** On or off, for buttons that are just a picture */
    static void paint(ImageButton b, boolean on) {
        b.setSelected(on);
        b.setColorFilter(b.getContext().getColor(on ? R.color.accent : R.color.text));
    }

    @Override
    public void onRequestPermissionsResult(int request, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == ASK && results.length > 0) musicAnswered();
    }

    // ---- What one can do with it

    private void more(View at) {
        PopupMenu menu = new PopupMenu(this, at);
        Menu m = menu.getMenu();
        if (from == null) {
            m.add(R.string.queue_save).setOnMenuItemClickListener(i -> {
                saveQueue();
                return true;
            });
            m.add(R.string.queue_clear).setOnMenuItemClickListener(i -> {
                Queue.of(this).clear();
                return true;
            });
        } else if (playlist != null) {
            m.add(R.string.queue_add).setOnMenuItemClickListener(i -> {
                Queue.of(this).add(playlist.entries());
                return true;
            });
            File own = "file".equals(from.getScheme()) && from.getPath() != null ? new File(from.getPath()) : null;
            if (own != null && Playlists.isOwn(this, own)) ownPlaylist(m, own, title(), this::finish);
        }
        menu.show();
    }

    @Override
    public void tapped(int at) {
        Queue q = Queue.of(this);
        if (from == null) {
            if (q.playing()) PlayerService.goTo(at);
            else q.put(q.all(), at, q.name());
            goOn();
            return;
        }
        if (playlist == null || at >= playlist.rows.size()) return;
        Playlist.Row r = playlist.rows.get(at);
        if (r.why != Playlist.FINE) {
            if (r.why == Playlist.NOT_ALLOWED) askForMusic(ASK);
            else Toast.makeText(this, r.why, Toast.LENGTH_SHORT).show();
            return;
        }
        // From there on, and what's before it is there, too
        queueUp(playlist.entries(), playlist.entries().indexOf(r.entry), title());
    }

    @Override
    public void menu(View row, int at) {
        PopupMenu menu = new PopupMenu(this, row, Gravity.END);
        Entry e = from == null ? null : playlist == null || at >= playlist.rows.size() || playlist.rows.get(at).why != Playlist.FINE ? null : playlist.rows.get(at).entry;
        if (from == null) ofQueue(menu.getMenu(), at, Queue.of(this));
        else if (e != null) forQueue(menu.getMenu(), e);
        else return;
        menu.show();
    }

    /** The same as with a finger that moves it, for whoever can't or doesn't want to do that */
    static void ofQueue(Menu m, int at, Queue q) {
        if (at > q.at() + 1 || at < q.at()) m.add(R.string.play_next).setOnMenuItemClickListener(i -> {
            q.move(at, at < q.at() ? q.at() : q.at() + 1);
            return true;
        });
        m.add(R.string.network_remove).setOnMenuItemClickListener(i -> {
            q.remove(at);
            return true;
        });
    }

    @Override
    public void moved(int a, int b) {
        Queue.of(this).move(a, b);
    }

    @Override
    public void removed(int at) {
        Queue.of(this).remove(at);
    }
}
