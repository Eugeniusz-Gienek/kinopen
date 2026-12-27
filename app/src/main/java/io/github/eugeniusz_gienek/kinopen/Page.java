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

import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Menu;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Speaks;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.IntToLongFunction;
import java.util.function.Supplier;

/** A page that scrolls behind the system's bars, with its content clear of them. And what several of them do */
abstract class Page extends Speaks {
    private static final int PICK = 1, SAVE_LIST = 31;
    private static final String LIST = "list_to_save";
    /** The playlist that's to become a file, while somebody chooses where */
    @Nullable private String toSave;
    private final Runnable queue = this::showQueue;
    /** Null: it's not about that */
    @Nullable Choosing choosing;

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        Addon.watch(this);
        choosing = Choosing.of(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) getWindow().setDecorFitsSystemWindows(false);
        toSave = state == null ? null : state.getString(LIST);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putString(LIST, toSave);
        if (shelf != null) shelf.save(out);
    }

    /** The pictures in memory are for whoever looks at them */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < TRIM_MEMORY_UI_HIDDEN) return;
        Previews.rest();
        Thumbnails.rest();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Queue.listen(queue, true);
        showQueue();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Queue.listen(queue, false);
    }

    void keepClear(View page) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            page.setFitsSystemWindows(true);
            return;
        }
        page.setOnApplyWindowInsetsListener((v, all) -> {
            Insets i = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            boolean typing = all.isVisible(WindowInsets.Type.ime());
            // What's at the bottom goes on behind the system's bar there. And whoever types needs the room
            View last = findViewById(choosing == null ? R.id.nav : R.id.choose_bar);
            if (last != null && choosing == null) last.setVisibility(typing ? View.GONE : View.VISIBLE);
            if (last != null) last.setPadding(last.getPaddingLeft(), last.getPaddingTop(), last.getPaddingRight(), last.getPaddingTop() + (typing ? 0 : i.bottom));
            v.setPadding(i.left, i.top, i.right, last != null && !typing ? 0 : i.bottom);
            return all;
        });
    }

    // ---- The bottom row

    /** Which of the buttons there leads here, or 0 */
    int place() {
        return 0;
    }

    /** Where its button leads: the first page of this place. Null: this is it */
    @Nullable
    Intent first() {
        return null;
    }

    @Override
    public void onContentChanged() {
        super.onContentChanged();
        View nav = findViewById(R.id.nav);
        if (nav == null) return;
        nav.setVisibility(choosing == null ? View.VISIBLE : View.GONE);
        // The small window with a video stays off it, on phones that can do that
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) for (int id : new int[]{R.id.nav, R.id.choose_bar}) {
            View bar = findViewById(id);
            if (bar != null) bar.setPreferKeepClear(true);
        }
        button(R.id.nav_home, null);
        button(R.id.nav_network, () -> NetworkActivity.at(this, null, null));
        button(R.id.nav_playlists, () -> new Intent(this, PlaylistsActivity.class));
        button(R.id.nav_library, () -> VideosActivity.all(this));
        button(R.id.nav_open, () -> VideosActivity.at(this, Choices.folder(this)));
    }

    /** To: null for the start page */
    private void button(int id, @Nullable Supplier<Intent> to) {
        View b = findViewById(id);
        b.setSelected(id == place());
        b.setOnClickListener(v -> {
            if (id == R.id.nav_open && Choices.on(this, Choices.PHONES_PICKER)) pick();
            else if (id != place()) go(to == null ? null : to.get());
            else if (first() != null) go(first());
            else toTop();
        });
    }

    /** To another place. The start page is right behind it, however many pages there were: "back" always leads there. Null: just to the start page */
    void go(@Nullable Intent to) {
        Intent start = new Intent(this, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivities(to == null ? new Intent[]{start} : new Intent[]{start, to}, ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle());
    }

    /** Whoever taps the button of the page they're on */
    private void toTop() {
        View list = findViewById(R.id.videos);
        if (list == null) list = findViewById(R.id.playlists);
        if (list instanceof ListView) ((ListView) list).setSelection(0);
        View scrolls = findViewById(R.id.scroll);
        if (scrolls != null) scrolls.scrollTo(0, 0);
    }

    /** In the corner of a preview. Null: nothing is known about it (yet) */
    static void mark(View row, @Nullable Facts f) {
        TextView t = row.findViewById(R.id.mark);
        String says = f == null ? null : f.mark();
        t.setText(says);
        t.setVisibility(says == null ? View.GONE : View.VISIBLE);
    }

    /** Previews have round corners */
    static void round(View picture) {
        ((View) picture.getParent()).setClipToOutline(true);
    }

    /** The way back and the title, for pages that don't have more than that up there */
    void head(int title) {
        ((TextView) findViewById(R.id.head_title)).setText(title);
        findViewById(R.id.back).setOnClickListener(v -> finish());
    }

    /** The system's bars only come when they're pulled in */
    static void fullScreen(Window w) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c == null) return;
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsets.Type.systemBars());
        } else oldFullScreen(w);
    }

    @SuppressWarnings("deprecation")
    private static void oldFullScreen(Window w) {
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    void play(Uri uri) {
        startActivity(new Intent(this, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(uri)
                              .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    /** One that somebody has tapped in a list. Whoever often hits the wrong one can have Kinopen ask first */
    void tapped(Uri uri, String name, CharSequence about) {
        if (Addon.stops(this, uri)) return;
        if (!Choices.on(this, Choices.ASK_PLAY)) {
            play(uri);
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.ask_play_title).setMessage(TextUtils.concat(name, "\n\n", about))
                .setPositiveButton(R.string.play, (d, which) -> play(uri)).setNegativeButton(R.string.cancel, null).show();
    }

    // ---- The queue, and playlists

    /** One line with what's waiting there, on the pages that have a place for it */
    private void showQueue() {
        View bar = findViewById(R.id.queue_bar);
        if (bar == null) return;
        Queue q = Queue.of(this);
        Entry e = q.waits() && choosing == null ? q.current() : null;
        bar.setVisibility(e == null ? View.GONE : View.VISIBLE);
        if (e == null) return;
        ((TextView) findViewById(R.id.queue_count)).setText(getString(R.string.queue_count, q.at() + 1, q.size()));
        ((TextView) findViewById(R.id.queue_name)).setText(e.shown());
        bar.setOnClickListener(v -> goOn());
        findViewById(R.id.queue_open).setOnClickListener(v -> startActivity(PlaylistActivity.queue(this)));
    }

    /** With the queue, from where it was. If the player has it already, that's just the way back to it */
    void goOn() {
        startActivity(PlayerActivity.queue(this));
    }

    /** These, one after the other. If something is waiting there, that isn't gone just like that */
    void queueUp(List<Entry> these, int from, @Nullable String called) {
        Queue q = Queue.of(this);
        if (these.isEmpty()) {
            Toast.makeText(this, R.string.folder_none, Toast.LENGTH_SHORT).show();
            return;
        }
        if (Addon.stops(this, these.get(from).uri)) return;
        Runnable now = () -> {
            q.put(these, from, called);
            goOn();
        };
        if (q.waits()) new AlertDialog.Builder(this).setTitle(R.string.queue_replace_title)
                .setMessage(getString(R.string.queue_replace_about, q.size(), q.at() + 1))
                .setPositiveButton(R.string.queue_replace, (d, which) -> now.run())
                .setNeutralButton(R.string.queue_append, (d, which) -> q.add(these.subList(from, these.size())))
                .setNegativeButton(R.string.cancel, null).show();
        else if (Choices.on(this, Choices.ASK_PLAY)) new AlertDialog.Builder(this).setTitle(R.string.play_all)
                .setMessage((called == null ? "" : called + "\n\n") + getResources().getQuantityString(R.plurals.count, these.size(), these.size()))
                .setPositiveButton(R.string.play, (d, which) -> now.run()).setNegativeButton(R.string.cancel, null).show();
        else now.run();
    }

    /** For the menu of a video */
    void forQueue(Menu m, Entry e) {
        m.add(R.string.play_next).setOnMenuItemClickListener(i -> {
            Queue.of(this).next(Collections.singletonList(e));
            return true;
        });
        m.add(R.string.queue_add).setOnMenuItemClickListener(i -> {
            Queue.of(this).add(Collections.singletonList(e));
            return true;
        });
        forPlaylist(m, e);
    }

    void forPlaylist(Menu m, Entry e) {
        m.add(R.string.playlist_add).setOnMenuItemClickListener(i -> {
            toPlaylist(Collections.singletonList(e));
            return true;
        });
        Share.choices(this, m, e.uri, e.name);
    }

    interface All {
        /** Not on the main thread */
        List<Entry> of();
    }

    /** For the menu of a folder or a playlist */
    void forQueue(Menu m, String called, All all) {
        m.add(R.string.play_all).setOnMenuItemClickListener(i -> {
            find(all, these -> queueUp(these, 0, called));
            return true;
        });
        m.add(R.string.queue_add_all).setOnMenuItemClickListener(i -> {
            find(all, these -> {
                if (these.isEmpty()) Toast.makeText(this, R.string.folder_none, Toast.LENGTH_SHORT).show();
                else Queue.of(this).add(these);
            });
            return true;
        });
        m.add(R.string.playlist_add).setOnMenuItemClickListener(i -> {
            find(all, this::toPlaylist);
            return true;
        });
    }

    /** One that's there already, or a new one */
    void toPlaylist(List<Entry> these) {
        if (these.isEmpty()) {
            Toast.makeText(this, R.string.folder_none, Toast.LENGTH_SHORT).show();
            return;
        }
        Context app = getApplicationContext();
        Playlists.later(() -> {
            List<Playlists.Saved> all = Playlists.all(app);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                Runnable another = () -> askName(R.string.playlist_create, null, null, called -> Playlists.create(this, called, these, f ->
                        Toast.makeText(app, f == null ? getString(R.string.backup_failed) : getString(R.string.playlist_added, called), Toast.LENGTH_LONG).show()));
                if (all.isEmpty()) {
                    another.run();
                    return;
                }
                String[] names = new String[all.size()];
                for (int n = 0; n < names.length; n++) names[n] = all.get(n).name;
                new AlertDialog.Builder(this).setTitle(R.string.playlist_add).setItems(names, (d, which) -> Playlists.add(this, all.get(which).file, these, fresh ->
                                Toast.makeText(app, fresh < 0 ? getString(R.string.backup_failed)
                                        : getString(fresh == 0 ? R.string.playlist_already : R.string.playlist_added, names[which]), Toast.LENGTH_LONG).show()))
                        .setNeutralButton(R.string.playlist_create, (d, which) -> another.run()).setNegativeButton(R.string.cancel, null).show();
            });
        });
    }

    /** What can be played of a playlist. Not on the main thread */
    static List<Entry> all(Context app, Uri playlist) {
        try {
            return Playlist.read(app, playlist).entries();
        } catch (IOException | RuntimeException e) {
            Log.w("Kinopen", "Not a playlist: " + e);
            return Collections.emptyList();
        }
    }

    /** While videos are chosen for a playlist: everything in a folder at once */
    void forChoosing(Menu m, All all) {
        m.add(R.string.tick_all).setOnMenuItemClickListener(i -> {
            find(all, these -> {
                if (these.isEmpty()) Toast.makeText(this, R.string.folder_none, Toast.LENGTH_SHORT).show();
                else if (choosing != null) choosing.add(these);
            });
            return true;
        });
    }

    /** The next page is about the same as this one */
    Intent choosing(Intent next) {
        return choosing == null ? next : choosing.on(next);
    }

    void find(All all, Consumer<List<Entry>> then) {
        new Thread(() -> {
            List<Entry> these = all.of();
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) then.accept(these);
            });
        }, "all").start();
    }

    /** For the menu of a playlist that was made in Kinopen. Now: where it is after that, or null if it's gone */
    void ownPlaylist(Menu m, File file, String called, Consumer<File> now) {
        m.add(R.string.playlist_rename).setOnMenuItemClickListener(i -> {
            askName(R.string.playlist_rename, called, file, name -> Playlists.rename(this, file, name, to -> {
                if (to == null) Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show();
                else now.accept(to);
            }));
            return true;
        });
        m.add(R.string.playlist_save_file).setOnMenuItemClickListener(i -> {
            toSave = file.getPath();
            try {
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/x-mpegurl")
                                               .putExtra(Intent.EXTRA_TITLE, called.replace('/', ' ') + ".m3u8"), SAVE_LIST);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.backup_no_picker, Toast.LENGTH_LONG).show();
            }
            return true;
        });
        m.add(R.string.network_remove).setOnMenuItemClickListener(i -> {
            new AlertDialog.Builder(this).setTitle(getString(R.string.network_remove_title, called)).setMessage(R.string.playlist_remove_about)
                    .setPositiveButton(R.string.network_remove, (d, which) -> Playlists.later(() -> {
                        boolean gone = file.delete();
                        runOnUiThread(() -> {
                            if (gone) now.accept(null);
                            else Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show();
                        });
                    })).setNegativeButton(R.string.cancel, null).show();
            return true;
        });
    }

    private void saveList(Uri to, File from) {
        Context app = getApplicationContext();
        Playlists.later(() -> {
            boolean good = false;
            try (OutputStream out = app.getContentResolver().openOutputStream(to, "wt")) {
                if (out != null) out.write(Playlists.read(from));
                good = out != null;
            } catch (IOException | RuntimeException e) {
                Log.w("Kinopen", "The playlist isn't saved: " + e);
            }
            int says = good ? R.string.backup_saved : R.string.backup_failed;
            runOnUiThread(() -> Toast.makeText(this, says, Toast.LENGTH_LONG).show());
        });
    }

    /** The queue as a playlist, with a name */
    void saveQueue() {
        Queue q = Queue.of(this);
        askName(R.string.queue_save, q.name(), null, called -> Playlists.create(this, called, q.all(), f -> {
            if (f != null) q.called(called);
            Toast.makeText(this, f != null ? R.string.backup_saved : R.string.backup_failed, Toast.LENGTH_LONG).show();
        }));
    }

    /** For a playlist. Of: the one that's called like that now, so it isn't in the way of itself */
    void askName(int title, @Nullable String now, @Nullable File of, Consumer<String> then) {
        EditText name = new EditText(this);
        name.setId(R.id.playlist_name);
        name.setHint(R.string.playlist_name);
        name.setSingleLine();
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText(now);
        name.setSelection(name.length());
        FrameLayout around = new FrameLayout(this);
        int side = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 24, getResources().getDisplayMetrics()));
        around.setPadding(side, side / 3, side, 0);
        around.addView(name);
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(around).setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null).create();
        // Whoever is asked for a name wants to type it
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String called = name.getText().toString().trim();
            if (called.isEmpty()) return;
            d.dismiss();
            if (called.equals(now) && of != null) return;
            if (!Playlists.has(this, called)) then.accept(called);
            else new AlertDialog.Builder(this).setTitle(getString(R.string.playlist_replace, called))
                    .setPositiveButton(R.string.queue_replace, (x, which) -> then.accept(called)).setNegativeButton(R.string.cancel, null).show();
        });
        name.requestFocus();
    }

    private static boolean askedForMusic;

    void askForMusic(int request) {
        if (askedForMusic && Access.musicOnlyInSettings(this)) startActivity(Access.settings(this));
        else Access.askMusic(this, request);
    }

    void musicAnswered() {
        askedForMusic = true;
        // There can be playlists in them now
        Folders.forgetAll();
    }

    /** The list of videos, on the pages that have one */
    @Nullable Shelf shelf;

    /**
     * The letters next to a list, or the days, months or years. Above: how many rows there are before the first of these.
     * Changed: the time of each file, in seconds. By: how they're sorted
     */
    void letters(int count, IntFunction<String> name, IntPredicate folder, IntToLongFunction changed, int above, int by) {
        boolean wanted = (by == Folders.BY_NAME || by == Folders.NEWEST) && count >= Letters.FROM && Choices.on(this, Choices.LETTERS);
        Calendar c = Calendar.getInstance();
        ((Letters) findViewById(R.id.letters)).show(!wanted ? Collections.emptyList() : Letter.of(count, name, folder, by == Folders.BY_NAME ? null : n -> {
            long at = changed.applyAsLong(n);
            if (at <= 0) return 0;
            c.setTimeInMillis(at * 1000);
            return c.get(Calendar.YEAR) * Letter.YEAR + (c.get(Calendar.MONTH) + 1) * Letter.MONTH + c.get(Calendar.DAY_OF_MONTH);
        }), above);
    }

    /** With the phone's own picker, which also knows USB sticks and clouds. It needs no permission */
    void pick() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), PICK);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_picker, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SAVE_LIST) {
            if (result == RESULT_OK && data != null && data.getData() != null && toSave != null) saveList(data.getData(), new File(toSave));
            toSave = null;
            return;
        }
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            getContentResolver().takePersistableUriPermission(data.getData(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Plays now all the same, it just can't be offered again
        }
        play(data.getData());
    }

    /** It takes long, so nobody should start it by accident. Not: it was the first time, and the answer was no */
    void askToSearch(@Nullable Runnable not) {
        Library l = Library.of(this);
        boolean again = l.searchedAt() > 0;
        AlertDialog.Builder question = new AlertDialog.Builder(this)
                .setTitle(again ? R.string.search_again_title : R.string.search_title)
                .setMessage(getString(again ? R.string.search_again_about : R.string.search_about) + "\n\n" + getString(R.string.search_where, Words.where(this, l)))
                .setPositiveButton(R.string.search, (d, which) -> {
                    // From now on there's one
                    Choices.set(this, Choices.LIBRARY, true);
                    l.open();
                    l.search();
                })
                .setNegativeButton(R.string.cancel, (d, which) -> d.cancel())
                .setOnCancelListener(d -> {
                    if (not != null) not.run();
                });
        if (!(this instanceof WhereActivity))
            question.setNeutralButton(R.string.where_choose, (d, which) -> startActivity(WhereActivity.at(this, null)));
        question.show();
    }
}
