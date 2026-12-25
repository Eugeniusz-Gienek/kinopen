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
import android.os.Handler;
import android.os.Looper;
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

/** The queue, or a playlist: with what can be played of it, and why the rest can't. The queue and one's own playlists can be changed here */
public class PlaylistActivity extends Page implements Entries.Does {
    private static final String TITLE = "title", NOW = "now";
    private static final int ASK = 3, UNDO_MS = 7000;

    static Intent queue(Context from) {
        return new Intent(from, PlaylistActivity.class);
    }

    static Intent at(Context from, Uri playlist, @Nullable String title) {
        return new Intent(from, PlaylistActivity.class).setData(playlist).putExtra(TITLE, title);
    }

    @Override
    int place() {
        return R.id.nav_playlists;
    }

    @Override
    Intent first() {
        return new Intent(this, PlaylistsActivity.class);
    }

    /** Null: it's the queue */
    @Nullable private Uri from;
    /** Null: it isn't one that was made in Kinopen, so it stays as it is */
    @Nullable private File own;
    /** What has been changed here. Whatever was read before the last one is old */
    private int changes;
    @Nullable private Playlist playlist;
    private boolean reading, bad;
    private Entries entries;
    private final Runnable changed = this::show;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_playlist);
        keepClear(findViewById(R.id.page));
        from = state != null && state.getString(NOW) != null ? Uri.parse(state.getString(NOW)) : getIntent().getData();
        File file = from != null && "file".equals(from.getScheme()) && from.getPath() != null ? new File(from.getPath()) : null;
        own = Playlists.isOwn(this, file) ? file : null;
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.more).setOnClickListener(this::more);
        findViewById(R.id.play_all).setOnClickListener(v -> {
            if (from == null) goOn();
            else if (playlist != null) queueUp(playlist.entries(), 0, title());
        });
        findViewById(R.id.add_videos).setOnClickListener(this::addVideos);
        entries = new Entries((RecyclerView) findViewById(R.id.entries), from == null || own != null, this);
        for (int id : new int[]{R.id.shuffle, R.id.repeat}) findViewById(id).setVisibility(from == null ? View.VISIBLE : View.GONE);
        findViewById(R.id.shuffle).setOnClickListener(v -> Queue.of(this).shuffle());
        findViewById(R.id.repeat).setOnClickListener(v -> Queue.of(this).repeat(!Queue.of(this).repeats()));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        // It can have another name by now
        if (from != null) out.putString(NOW, from.toString());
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
        int then = changes;
        Runnable look = () -> {
            Playlist p = null;
            try {
                p = Playlist.read(app, uri);
            } catch (IOException | RuntimeException e) {
                Log.w("Kinopen", "Not a playlist: " + e);
            }
            Playlist got = p;
            runOnUiThread(() -> {
                reading = false;
                if (then != changes) {
                    // Changed while it was read
                    read();
                    return;
                }
                bad = got == null;
                playlist = got;
                show();
            });
        };
        if (own != null) Playlists.later(look);
        else new Thread(look, "playlist").start();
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
            message.setText(bad ? R.string.playlist_bad : own != null ? R.string.playlist_own_empty : R.string.playlist_empty);
            play.setText(R.string.play_all);
        }
        message.setVisibility(count == 0 && (from == null || bad || playlist != null) ? View.VISIBLE : View.GONE);
        play.setVisibility(can > 0 ? View.VISIBLE : View.GONE);
        boolean add = own != null && playlist != null;
        findViewById(R.id.add_videos).setVisibility(add ? View.VISIBLE : View.GONE);
        findViewById(R.id.between).setVisibility(add && can > 0 ? View.VISIBLE : View.GONE);
        findViewById(R.id.buttons).setVisibility(add || can > 0 ? View.VISIBLE : View.GONE);
        findViewById(R.id.hint).setVisibility((from == null || own != null) && count > 1 ? View.VISIBLE : View.GONE);
        findViewById(R.id.more).setVisibility(count > 0 || add ? View.VISIBLE : View.GONE);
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
            if (!playlist.entries().isEmpty()) m.add(R.string.queue_add).setOnMenuItemClickListener(i -> {
                Queue.of(this).add(playlist.entries());
                return true;
            });
            // Somebody else's playlist as one's own, for example
            if (!playlist.entries().isEmpty()) m.add(R.string.playlist_add).setOnMenuItemClickListener(i -> {
                toPlaylist(playlist.entries());
                return true;
            });
            if (own != null) ownPlaylist(m, own, title(), now -> {
                if (now == null) {
                    finish();
                    return;
                }
                own = now;
                from = Uri.fromFile(now);
                changes++;
                read();
            });
        }
        menu.show();
    }

    // ---- Changing one's own

    /** Where they are. If there's only the phone, there's nothing to ask */
    private void addVideos(View at) {
        if (own == null) return;
        Intent phone = VideosActivity.at(this, Choices.folder(this));
        boolean library = Choices.on(this, Choices.LIBRARY), network = NetworkActivity.there(this);
        if (!library && !network) {
            choose(phone);
            return;
        }
        PopupMenu menu = new PopupMenu(this, at, Gravity.END);
        source(menu.getMenu(), R.string.playlist_from_phone, phone);
        if (library) source(menu.getMenu(), R.string.library, VideosActivity.all(this));
        if (network) source(menu.getMenu(), R.string.nav_network, NetworkActivity.at(this, null, null));
        menu.show();
    }

    private void source(Menu m, int name, Intent page) {
        m.add(name).setOnMenuItemClickListener(i -> {
            choose(page);
            return true;
        });
    }

    private void choose(Intent page) {
        hideUndo.run();
        if (own != null) startActivity(Choosing.on(page, own, title()));
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hideUndo = () -> findViewById(R.id.undo_bar).setVisibility(View.GONE);

    /** Here at once, and in the file right after that: what's in a line there is in the same row here */
    private void change(Playlists.Change what) {
        changes++;
        if (own != null) Playlists.change(this, own, what, lines -> {
            if (lines != null) return;
            Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show();
            read();
        });
        show();
    }

    /** What it has now, in this order */
    List<String> names() {
        List<String> all = new ArrayList<>();
        if (playlist != null) for (Playlist.Row r : playlist.rows) all.add(r.name);
        return all;
    }

    private void removeLine(int at) {
        if (playlist == null || at < 0 || at >= playlist.rows.size()) return;
        Playlist.Row row = playlist.rows.remove(at);
        M3u.Line[] line = new M3u.Line[1];
        change(lines -> {
            if (at < lines.size()) line[0] = lines.remove(at);
            return line[0] != null;
        });
        ((TextView) findViewById(R.id.undo_what)).setText(getString(R.string.playlist_removed, row.name));
        findViewById(R.id.undo).setOnClickListener(v -> {
            main.removeCallbacks(hideUndo);
            hideUndo.run();
            if (playlist == null) return;
            // Something else can be gone meanwhile
            int to = Math.min(at, playlist.rows.size());
            playlist.rows.add(to, row);
            change(lines -> {
                if (line[0] != null) lines.add(Math.min(to, lines.size()), line[0]);
                return line[0] != null;
            });
        });
        findViewById(R.id.undo_bar).setVisibility(View.VISIBLE);
        main.removeCallbacks(hideUndo);
        main.postDelayed(hideUndo, UNDO_MS);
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
        if (from == null) {
            ofQueue(menu.getMenu(), at, Queue.of(this));
            if (at < Queue.of(this).size()) forPlaylist(menu.getMenu(), Queue.of(this).all().get(at));
        } else {
            if (e != null) forQueue(menu.getMenu(), e);
            // Also what can't be played: that's what somebody wants to get rid of
            if (own != null) menu.getMenu().add(R.string.network_remove).setOnMenuItemClickListener(i -> {
                removeLine(at);
                return true;
            });
        }
        if (menu.getMenu().size() == 0) return;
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
        if (from == null) Queue.of(this).move(a, b);
        else if (playlist != null && a < playlist.rows.size() && b < playlist.rows.size()) {
            playlist.rows.add(b, playlist.rows.remove(a));
            change(lines -> {
                if (a >= lines.size() || b >= lines.size()) return false;
                lines.add(b, lines.remove(a));
                return true;
            });
        }
    }

    @Override
    public void removed(int at) {
        if (from == null) Queue.of(this).remove(at);
        else removeLine(at);
    }
}
