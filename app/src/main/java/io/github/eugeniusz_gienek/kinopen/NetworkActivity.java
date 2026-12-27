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

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Language;
import io.github.eugeniusz_gienek.kinopen.common.Match;

import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The servers, and the folders and videos on them. The add-on does everything that has to do with the network: Kinopen has
 * no access to it, and asks for the add-on if it isn't there. Each folder is a page of its own.
 */
public class NetworkActivity extends Page {
    private static final String TITLE = "title", FROM_PARENT = "from_parent";
    private static final String GET_IT = "https://github.com/Eugeniusz-Gienek/kinopen/releases";

    static Intent at(Context from, @Nullable Uri folder, @Nullable String title) {
        return new Intent(from, NetworkActivity.class).setData(folder).putExtra(TITLE, title);
    }

    /** The add-on has no choice of its own: it speaks as Kinopen does */
    static void speak(Context context) {
        Context app = context.getApplicationContext();
        String language = Language.now(app);
        if (language.equals(spoken) || !Addon.works(app)) return;
        spoken = language;
        new Thread(() -> {
            try {
                app.getContentResolver().call(Contract.servers(), Contract.SPEAK, language, null);
            } catch (RuntimeException e) {
                Now.INSTANCE.note("the add-on doesn't listen: " + e.getClass());
            }
        }, "language").start();
    }

    private static final class Item {
        final Uri uri;
        final String name, about;
        final boolean folder;
        /** A playlist */
        final boolean list;
        final long size, changed;
        /** A picture that's next to it on the server */
        @Nullable Item art;
        /** And what says how it's called */
        @Nullable Item nfo;

        Item(Uri uri, String name, @Nullable String about, boolean folder, long size, long changed) {
            this.uri = uri;
            this.name = name;
            this.about = about;
            this.folder = folder;
            list = !folder && Folders.isList(name);
            this.size = size;
            this.changed = changed;
        }

        boolean video() {
            return !folder && !list;
        }

        /** Which file it is, and in which state */
        String which() {
            return name + "|" + size + "|" + changed;
        }

        /** Everything one can see of it in the list, for "has something changed?" */
        String all() {
            return uri + "|" + folder + "|" + key() + (art == null ? "" : "|" + art.which());
        }

        /** With the size and the time: another version of a file is another one */
        String key() {
            return Previews.key(uri) + "|" + size + "|" + changed + (nfo == null ? "" : "|" + nfo.size + "|" + nfo.changed);
        }
    }

    private static final class Found {
        final List<Item> items = new ArrayList<>();
        @Nullable String problem, place, top;
        String origin = "";
        boolean metered;
        /** Those without a preview. It's there together with the list: nothing may move under a finger */
        List<Making.Video> missing = Collections.emptyList(), small = Collections.emptyList();
        /** When the server was asked */
        final long at = SystemClock.elapsedRealtime();

        boolean same(Found o) {
            if (metered != o.metered || items.size() != o.items.size() || !Objects.equals(place, o.place)) return false;
            Set<String> mine = new HashSet<>();
            for (Item i : items) mine.add(i.all());
            for (Item i : o.items) if (!mine.contains(i.all())) return false;
            return true;
        }
    }

    /** Folders that have been open, until the app ends. They're there at once the next time */
    private static final Map<Uri, Found> OPENED = new ConcurrentHashMap<>();
    /** Whoever comes back to one after that long sees at once what was there, and the server is asked if there's something new */
    private static final long LOOK_AGAIN_MS = 10_000;
    /** What the servers looked like then. After a change there's something else in them */
    private static final Map<String, String> SERVERS = new ConcurrentHashMap<>();

    /** What the add-on was told last */
    @Nullable private static String spoken;

    @Override
    int place() {
        return R.id.nav_network;
    }

    @Nullable
    @Override
    Intent first() {
        return folder == null ? null : at(this, null, null);
    }

    /** Null: the servers */
    @Nullable private Uri folder;
    @Nullable private Found found;
    private boolean reading;
    /** Somebody waits for what's read now, so it also has to say if it didn't work */
    private boolean wanted;
    /** What's new, until the list stands still */
    @Nullable private Found fresh;
    /** The list isn't moving */
    private boolean still = true;
    /** What's on the screen since then. The threads that ask the server look at it, too */
    private final Set<String> looking = ConcurrentHashMap.newKeySet();
    private List<Item> shown = Collections.emptyList();
    private final Rows rows = new Rows();
    private SwipeRefreshLayout pull;
    private int looked;
    private final Runnable made = this::made;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_network);
        keepClear(findViewById(R.id.page));
        folder = getIntent().getData();
        String title = getIntent().getStringExtra(TITLE);
        ((TextView) findViewById(R.id.folder_name)).setText(title == null ? getString(R.string.network) : title);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.more).setOnClickListener(this::order);
        ImageButton every = findViewById(R.id.play_all);
        every.setOnClickListener(v -> {
            List<Entry> these = entries(shown, found);
            if (choosing == null) queueUp(these, 0, null);
            else if (choosing.hasAll(these)) choosing.remove(these);
            else choosing.add(these);
        });
        if (choosing != null) {
            every.setImageResource(R.drawable.ic_tick_all);
            every.setContentDescription(getString(R.string.tick_all));
        }
        pull = findViewById(R.id.pull);
        pull.setColorSchemeResources(R.color.accent);
        pull.setProgressBackgroundColorSchemeResource(R.color.card);
        pull.setOnRefreshListener(this::read);
        ListView list = findViewById(R.id.videos);
        shelf = new Shelf(this, list, rows, state, new Shelf.Taps() {
            @Override
            public void open(int at) {
                Item i = rows.getItem(at);
                if (i == null) up();
                else NetworkActivity.this.open(i);
            }

            @Override
            public boolean held(View from, int at) {
                return NetworkActivity.this.held(from, rows.getItem(at));
            }
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView l, int state) {
                stands(state == SCROLL_STATE_IDLE);
            }

            @Override
            public void onScroll(AbsListView l, int first, int count, int all) { }
        });
        ((Letters) findViewById(R.id.letters)).on(list, findViewById(R.id.letter), shelf::row, moving -> stands(!moving));
    }

    private void stands(boolean now) {
        if (now == still) return;
        still = now;
        // Whoever scrolls past hundreds of videos doesn't want to know something about each of them
        if (!still) looking.clear();
        else {
            rows.notifyDataSetChanged();
            if (fresh != null) isNow(fresh);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        Making.listen(made, false);
        // The video that's played now needs the connection more
        looking.clear();
    }

    @Override
    protected void onResume() {
        super.onResume();
        speak(this);
        shelf.look();
        if (choosing != null) choosing.resume(rows::notifyDataSetChanged);
        Making.listen(made, true);
        // The servers can have changed while the add-on was in front
        found = folder == null ? null : OPENED.get(folder);
        if (found == null && Addon.works(this)) read();
        show();
        if (found != null && SystemClock.elapsedRealtime() - found.at > LOOK_AGAIN_MS && Addon.works(this)) read(true);
    }

    void read() {
        read(false);
    }

    /**
     * What's in the folder. That's one small question, however many videos there are: what's known about them stays.
     * Quietly: nobody has asked for it, so nothing is to be seen of it but what's new
     */
    private void read(boolean quietly) {
        if (!quietly) {
            wanted = true;
            Previews.tryAgain();
        }
        if (reading) return;
        reading = true;
        // Only if it takes a moment: no flicker
        if (!quietly) pull.postDelayed(() -> pull.setRefreshing(reading), 200);
        Context app = getApplicationContext();
        boolean wide = shelf != null && shelf.wide();
        new Thread(() -> {
            Found f = folder == null ? servers(app) : inside(app, folder);
            f.missing = missing(app, f, false);
            if (wide) f.small = missing(app, f, true);
            // On a connection that costs money there are no details. That can be another one by the next time
            if (folder != null && f.problem == null && !f.metered) OPENED.put(folder, f);
            runOnUiThread(() -> {
                reading = false;
                pull.setRefreshing(false);
                if (wanted) {
                    found = f;
                    fresh = null;
                    show();
                } else if (f.problem == null) isNow(f);
                wanted = false;
            });
        }, "network").start();
    }

    private static Found servers(Context app) {
        Found f = new Found();
        try (Cursor c = app.getContentResolver().query(Contract.servers(), null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String id = c.getString(c.getColumnIndexOrThrow(Contract.ID)), about = c.getString(c.getColumnIndexOrThrow(Contract.ABOUT));
                Place.isCalled(id, c.getString(c.getColumnIndexOrThrow(Contract.NAME)));
                f.items.add(new Item(Contract.server(id), c.getString(c.getColumnIndexOrThrow(Contract.NAME)), about, true, 0, 0));
                if (!about.equals(SERVERS.put(id, about))) {
                    OPENED.keySet().removeIf(u -> Contract.id(u).equals(id));
                    Previews.otherServer(id);
                }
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
            f.place = c.getExtras().getString(Contract.PLACE);
            f.top = c.getExtras().getString(Contract.TOP_NAME);
            f.origin = c.getExtras().getString(Contract.ORIGIN, Contract.id(folder));
            int name = c.getColumnIndexOrThrow(Contract.NAME), is = c.getColumnIndexOrThrow(Contract.IS_FOLDER);
            int size = c.getColumnIndexOrThrow(Contract.SIZE), changed = c.getColumnIndexOrThrow(Contract.CHANGED);
            Map<String, Item> art = new HashMap<>();
            Map<String, Item> nfo = new HashMap<>();
            int videos = 0;
            while (c.moveToNext()) {
                String n = c.getString(name);
                boolean inside = c.getInt(is) != 0, video = !inside && Folders.isVideo(n);
                if (video) videos++;
                if (inside || video || Folders.isList(n) && c.getLong(size) <= M3u.MOST_BYTES) f.items.add(new Item(Contract.inside(folder, f.place, n, inside), n, null, inside, c.getLong(size), c.getLong(changed)));
                else if (Art.is(n) && c.getLong(size) <= Art.MOST_BYTES)
                    art.put(n.toLowerCase(Locale.ROOT), new Item(Contract.inside(folder, f.place, n, false), n, null, false, c.getLong(size), c.getLong(changed)));
                else if (Nfo.is(n) && c.getLong(size) <= Nfo.MOST_BYTES)
                    nfo.put(n.toLowerCase(Locale.ROOT), new Item(Contract.inside(folder, f.place, n, false), n, null, false, c.getLong(size), c.getLong(changed)));
            }
            for (Item i : f.items) {
                if (!i.video()) continue;
                i.art = Art.find(i.name, art, videos);
                i.nfo = Nfo.find(i.name, nfo, videos);
            }
        } catch (RuntimeException e) {
            f.problem = app.getString(R.string.network_stranger);
        }
        return f;
    }

    // ---- What's shown

    /** The list is where it was, with what's new in it */
    private void isNow(Found f) {
        // Not under somebody's finger
        fresh = still ? null : f;
        if (!still) return;
        boolean same = found != null && found.same(f);
        found = f;
        if (same) return;
        ListView list = findViewById(R.id.videos);
        int first = shelf.first();
        View row = list.getChildAt(0);
        // At the very top one wants to see what comes there
        Item top = row == null || first == 0 || first >= rows.getCount() ? null : rows.getItem(first);
        int from = row == null ? 0 : row.getTop() - list.getPaddingTop();
        show();
        if (top != null) for (int n = 0; n < rows.getCount(); n++) {
            Item i = rows.getItem(n);
            if (i == null || !i.uri.equals(top.uri)) continue;
            if (n != first) shelf.goTo(n, from);
            break;
        }
    }

    private void show() {
        // The add-on is there, but it isn't the one for this Kinopen: as good as none, with another way out
        boolean there = Addon.works(this), other = Addon.otherVersion(this);
        int by = Choices.sort(this);
        List<Item> now = found == null || !there ? new ArrayList<>() : new ArrayList<>(found.items);
        if (choosing != null) now.removeIf(i -> i.list);
        if (folder != null) now.sort(order(by));
        shown = now;
        rows.notifyDataSetChanged();

        TextView where = findViewById(R.id.folder_path);
        where.setText(found == null ? null : found.place);
        boolean same = found == null || found.place == null || found.place.contentEquals(((TextView) findViewById(R.id.folder_name)).getText());
        where.setVisibility(same ? View.GONE : View.VISIBLE);

        boolean empty = there && found != null && now.isEmpty() && found.problem == null;
        String says = other ? Addon.says(this) : !there ? getString(R.string.network_get_about) : found == null ? null : found.problem != null ? found.problem
                : empty ? getString(folder == null ? R.string.network_no_servers : R.string.network_empty) : null;
        TextView message = findViewById(R.id.message);
        message.setText(says);
        findViewById(R.id.message_part).setVisibility(says == null ? View.GONE : View.VISIBLE);
        Button does = findViewById(R.id.message_does);
        does.setVisibility(!there || folder == null || (found != null && found.problem != null) ? View.VISIBLE : View.GONE);
        Match match = Match.now(this);
        does.setText(other ? match.addonIsOlder() ? R.string.match_update_addon : R.string.match_update_app : !there ? R.string.network_get : folder == null ? R.string.network_add : R.string.network_again);
        does.setOnClickListener(v -> {
            if (other) match.update(this);
            else if (!there) get(this);
            else if (folder == null) addon(Contract.FORM);
            else read();
        });
        View remove = findViewById(R.id.message_remove);
        remove.setVisibility(other ? View.VISIBLE : View.GONE);
        remove.setOnClickListener(v -> Match.remove(this));
        View servers = findViewById(R.id.servers);
        servers.setVisibility(there && folder == null && !now.isEmpty() && choosing == null ? View.VISIBLE : View.GONE);
        servers.setOnClickListener(v -> addon(Contract.START));
        pull.setEnabled(there);
        findViewById(R.id.play_all).setVisibility(folder != null && entries(now, found).size() > 1 ? View.VISIBLE : View.GONE);
        findViewById(R.id.more).setVisibility(folder != null && !now.isEmpty() ? View.VISIBLE : View.GONE);
        letters(folder == null ? 0 : now.size(), n -> now.get(n).name, n -> !now.get(n).video(), n -> now.get(n).changed, above() == null ? 0 : 1,
                by == Folders.NEWEST || by == Folders.BIGGEST ? by : Folders.BY_NAME);
        shelf.shown();
        lookForMissing();
    }

    // ---- Previews for all of them

    /**
     * Which ones have no picture next to them, and none was taken here either. Or, for the wide view, the ones with a small
     * one from before there was that view. Not on the main thread
     */
    private static List<Making.Video> missing(Context app, Found in, boolean small) {
        List<Making.Video> none = new ArrayList<>();
        if (in.problem != null || in.metered || Choices.keep(app) == Kept.NOTHING) return none;
        for (Item i : in.items) {
            if (!i.video() || i.art != null || Making.tried(in.origin, i.key())) continue;
            boolean there = Kept.hasPicture(app, in.origin, Previews.key(i.uri));
            if (small) {
                Kept.Note n = there ? Kept.noted(app, in.origin, Previews.key(i.uri)) : null;
                there = n == null || !n.small;
            }
            if (!there) none.add(new Making.Video(i.uri, i.name, i.key()));
        }
        none.sort((a, b) -> Folders.compare(a.name, b.name));
        return none;
    }

    /** That changes with each video that's played, or by what's set */
    private void lookForMissing() {
        showMaking();
        Found in = found;
        int look = ++looked;
        if (folder == null || in == null) return;
        Context app = getApplicationContext();
        boolean wide = shelf.wide();
        new Thread(() -> {
            List<Making.Video> now = missing(app, in, false), small = wide ? missing(app, in, true) : Collections.emptyList();
            runOnUiThread(() -> {
                in.missing = now;
                in.small = small;
                if (look == looked) showMaking();
            });
        }, "missing").start();
    }

    /** There's one more, or it's over */
    private void made() {
        if (still) rows.notifyDataSetChanged();
        Making m = folder == null ? null : Making.in(folder);
        if (m != null && m.running()) showMaking();
        else lookForMissing();
    }

    /** One line above the list says how many there are, how far it has got, or what didn't work. And a tap does something about it */
    private void showMaking() {
        Making m = folder == null ? null : Making.in(folder);
        boolean running = m != null && m.running(), failed = m != null && !running && !m.failed().isEmpty();
        boolean ask = folder != null && found != null && (m == null || !m.costs());
        List<Making.Video> missing = ask ? found.missing : Collections.emptyList(), small = ask && shelf.wide() ? found.small : Collections.emptyList();
        TextView status = findViewById(R.id.status);
        status.setVisibility(running || failed || !missing.isEmpty() || !small.isEmpty() ? View.VISIBLE : View.GONE);
        if (running) {
            status.setText(getString(R.string.previews_making, m.done, m.all));
            status.setOnClickListener(v -> m.stop());
        } else if (failed) {
            status.setText(getString(R.string.previews_failed, m.failed().size()));
            status.setOnClickListener(v -> showFailed(m));
        } else if (!missing.isEmpty()) {
            status.setText(getString(R.string.previews_missing, missing.size()));
            status.setOnClickListener(v -> make(missing));
        } else if (!small.isEmpty()) {
            status.setText(getString(R.string.previews_small, small.size()));
            status.setOnClickListener(v -> make(small));
        }
    }

    private void make(List<Making.Video> these) {
        if (folder != null && found != null) Making.start(this, folder, found.origin, these);
    }

    private void showFailed(Making m) {
        if (folder == null) return;
        Uri in = folder;
        SpannableStringBuilder all = new SpannableStringBuilder(getString(R.string.previews_failed_about));
        m.failed().forEach((v, why) -> {
            all.append("\n\n");
            int from = all.length();
            all.append(v.name);
            all.setSpan(new StyleSpan(Typeface.BOLD), from, all.length(), 0);
            if (why != null) all.append("\n").append(why);
        });
        new AlertDialog.Builder(this).setTitle(R.string.previews_failed_title).setMessage(all)
                .setPositiveButton(R.string.close, null)
                .setNeutralButton(R.string.try_again, (d, which) -> {
                    if (found == null) return;
                    Making.again(found.origin, m.failed().keySet());
                    make(new ArrayList<>(m.failed().keySet()));
                })
                .setOnDismissListener(d -> {
                    // Unless it has just started again
                    if (Making.in(in) == m) Making.seen(in);
                }).show();
    }

    private static Comparator<Item> order(int by) {
        return (a, b) -> {
            if (a.video() != b.video()) return a.video() ? 1 : -1;
            int c = !a.video() ? 0 : by == Folders.NEWEST ? Long.compare(b.changed, a.changed) : by == Folders.BIGGEST ? Long.compare(b.size, a.size) : 0;
            return c != 0 ? c : Folders.compare(a.name, b.name);
        };
    }

    /** The same order as in the phone's folders, and what one can do with all of them */
    private void order(View from) {
        PopupMenu menu = new PopupMenu(this, from);
        int[] names = {R.string.by_name, R.string.newest_first, R.string.biggest_first};
        int now = Choices.sort(this);
        for (int n = 0; n < names.length; n++) menu.getMenu().add(1, n, n, names[n]);
        menu.getMenu().setGroupCheckable(1, true, true);
        menu.getMenu().findItem(now < names.length ? now : Folders.BY_NAME).setChecked(true);
        shelf.choices(menu.getMenu(), names.length, this::show);
        menu.setOnMenuItemClickListener(i -> {
            if (i.getGroupId() != 1) return false;
            Choices.sort(this, i.getItemId());
            show();
            return true;
        });
        menu.show();
    }

    /** The videos of these, for the queue */
    private static List<Entry> entries(List<Item> of, @Nullable Found in) {
        List<Entry> all = new ArrayList<>();
        for (Item i : of) if (i.video()) all.add(entry(i, in));
        return all;
    }

    private static Entry entry(Item i, @Nullable Found in) {
        Facts f = in == null ? null : Facts.known(in.origin + i.key());
        return new Entry(i.uri, i.name, f == null ? null : f.title, f == null ? 0 : f.ms);
    }

    /** Kinopen itself has no way to the internet, so the browser goes there */
    static void get(android.app.Activity from) {
        try {
            from.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GET_IT)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(from, GET_IT, Toast.LENGTH_LONG).show();
        }
    }

    private void addon(String page) {
        addon(new Intent().setClassName(Contract.ADDON, page));
    }

    private void addon(Intent page) {
        try {
            startActivity(page);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.network_stranger, Toast.LENGTH_LONG).show();
        }
    }

    // ---- Going somewhere

    private void open(Item i) {
        if (i.folder) startActivity(choosing(at(this, i.uri, i.name).putExtra(FROM_PARENT, folder != null)));
        else if (choosing != null) choosing.turn(entry(i, found));
        else if (i.list) startActivity(PlaylistActivity.at(this, i.uri, i.name));
        else tapped(i.uri, i.name, Words.facts(this, found == null ? null : Facts.known(found.origin + i.key()), i.size));
    }

    /** One further up, as the first row. Null: this is as far as it goes */
    @Nullable
    private Uri above() {
        return folder == null || found == null ? null : Contract.above(folder, found.place);
    }

    private String aboveName() {
        List<String> up = above() == null ? Collections.emptyList() : above().getPathSegments();
        // Without a place there's only the name of the server for the top, and the page before this one has it
        return up.size() > 2 ? up.get(up.size() - 1) : found != null && found.top != null && found.place != null ? found.top : getString(R.string.network_start);
    }

    private void up() {
        Uri to = above();
        if (to == null) return;
        if (!getIntent().getBooleanExtra(FROM_PARENT, false)) startActivity(choosing(at(this, to, aboveName())));
        finish();
    }

    // ---- With a long press

    private boolean held(View row, @Nullable Item i) {
        if (i == null) return false;
        PopupMenu menu = new PopupMenu(this, shelf.menuAt(row), Gravity.END);
        Context app = getApplicationContext();
        int by = Choices.sort(this);
        All within = () -> {
            Found in = inside(app, i.uri);
            in.items.sort(order(by));
            return entries(in.items, in);
        };
        if (choosing != null) {
            if (!i.folder || folder == null) return false;
            forChoosing(menu.getMenu(), within);
        } else if (i.list) forQueue(menu.getMenu(), i.name, () -> all(app, i.uri));
        else if (!i.folder) {
            forQueue(menu.getMenu(), entry(i, found));
            List<Item> videos = new ArrayList<>();
            for (Item o : shown) if (o.video()) videos.add(o);
            if (videos.size() > 1) menu.getMenu().add(R.string.play_from_here).setOnMenuItemClickListener(x -> {
                queueUp(entries(videos, found), Math.max(0, videos.indexOf(i)), null);
                return true;
            });
            menu.getMenu().add(R.string.refresh_video).setOnMenuItemClickListener(x -> {
                again(i);
                return true;
            });
        } else if (folder == null) {
            menu.getMenu().add(R.string.network_change).setOnMenuItemClickListener(x -> {
                addon(new Intent().setClassName(Contract.ADDON, Contract.FORM).putExtra(Contract.SERVER, Contract.id(i.uri)));
                return true;
            });
            menu.getMenu().add(R.string.network_remove).setOnMenuItemClickListener(x -> {
                new AlertDialog.Builder(this).setTitle(getString(R.string.network_remove_title, i.name)).setMessage(R.string.network_remove_about)
                        .setPositiveButton(R.string.network_remove, (d, which) -> change(i.uri, null, null))
                        .setNegativeButton(R.string.cancel, null).show();
                return true;
            });
        } else {
            forQueue(menu.getMenu(), i.name, within);
            if (found == null || found.place == null) {
                menu.show();
                return true;
            }
            String to = (found.place.equals("/") ? "" : found.place) + "/" + i.name;
            menu.getMenu().add(R.string.network_start_here).setOnMenuItemClickListener(x -> {
                change(Contract.server(Contract.id(folder)), to, getString(R.string.network_starts, to));
                return true;
            });
        }
        menu.show();
        return true;
    }

    /** Finds out about just this one again. If there's no picture next to it, this is where one is taken from the video itself */
    private void again(Item i) {
        if (folder == null) return;
        pull.setRefreshing(true);
        Context app = getApplicationContext();
        Uri in = folder;
        new Thread(() -> {
            // The picture can be new, too
            Found f = inside(app, in);
            Item now = null;
            for (Item other : f.items) if (other.uri.equals(i.uri)) now = other;
            boolean picture = true;
            String why = null;
            if (now != null) {
                // On a connection that costs money nobody would ask for them again
                if (!f.metered) Facts.forget(app, f.origin, now.key());
                try {
                    picture = Previews.again(app, f.origin, now.uri, now.art == null ? null : now.art.uri, now.art == null ? null : now.art.which());
                } catch (FileNotFoundException e) {
                    picture = false;
                    why = e.getMessage();
                }
            }
            boolean good = picture;
            String says = why;
            if (f.problem == null && !f.metered) OPENED.put(in, f);
            runOnUiThread(() -> {
                pull.setRefreshing(reading);
                if (f.problem == null) {
                    isNow(f);
                    // Also if nothing has changed in the list
                    rows.notifyDataSetChanged();
                    lookForMissing();
                }
                if (f.problem != null) Toast.makeText(app, f.problem, Toast.LENGTH_LONG).show();
                else if (!good) Toast.makeText(app, says != null ? says : getString(R.string.preview_none), Toast.LENGTH_LONG).show();
            });
        }, "network").start();
    }

    /** Where the server starts, or null to remove it */
    private void change(Uri server, @Nullable String starts, @Nullable String then) {
        Context app = getApplicationContext();
        new Thread(() -> {
            int done = 0;
            try {
                if (starts == null) done = app.getContentResolver().delete(server, null, null);
                else {
                    ContentValues v = new ContentValues();
                    v.put(Contract.STARTS, starts);
                    done = app.getContentResolver().update(server, v, null, null);
                }
            } catch (RuntimeException e) {
                // An add-on from before that was possible
                Now.INSTANCE.note("the add-on doesn't do that: " + e);
            }
            boolean ok = done > 0;
            if (ok) OPENED.keySet().removeIf(u -> Contract.isServer(u) && Contract.id(u).equals(Contract.id(server)));
            runOnUiThread(() -> {
                if (!ok) Toast.makeText(app, R.string.network_not_changed, Toast.LENGTH_LONG).show();
                else if (then != null) Toast.makeText(app, then, Toast.LENGTH_LONG).show();
                if (ok && folder == null) read();
            });
        }, "network").start();
    }

    private final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size() + (above() == null ? 0 : 1);
        }

        /** Null: one further up */
        @Nullable
        @Override
        public Item getItem(int at) {
            if (above() == null) return shown.get(at);
            return at == 0 ? null : shown.get(at - 1);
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
            Item i = getItem(at);
            return i == null || !i.video() ? 0 : Shelf.VIDEO;
        }

        @Override
        public View getView(int at, View old, ViewGroup in) {
            Item i = getItem(at);
            boolean inside = i == null || !i.video();
            View row = old != null ? old : inside ? getLayoutInflater().inflate(R.layout.folder, in, false) : shelf.video(in);
            ((TextView) row.findViewById(R.id.item_name)).setText(i == null ? getString(R.string.up_to, aboveName()) : i.name);
            if (inside) {
                ((ImageView) row.findViewById(R.id.item_icon)).setImageResource(i == null ? R.drawable.ic_up : folder == null ? R.drawable.ic_network
                                                                                          : i.list ? R.drawable.ic_playlist : R.drawable.ic_folder);
                TextView about = row.findViewById(R.id.item_count);
                String says = i == null ? null : i.list ? getString(R.string.playlist) : i.about;
                about.setText(says);
                about.setVisibility(says == null ? View.GONE : View.VISIBLE);
                return row;
            }
            Found from = found;
            if (from == null) return row;
            if (choosing != null) choosing.show(row, entry(i, from));
            if (still) looking.add(i.uri.toString());
            // It takes a piece of each video to find out. Not where that may cost money
            Item art = from.metered ? null : i.art;
            Previews.show(row.findViewById(R.id.item_picture), shelf.wide(), from.origin, i.uri, art == null ? null : art.uri, art == null ? null : art.which(), looking::contains);
            String key = from.origin + i.key();
            row.setTag(key);
            Facts known = Facts.known(key);
            facts(row, i, known);
            if (known == null) Facts.ask(NetworkActivity.this, from.origin, i.key(), i.uri, i.nfo == null ? null : i.nfo.uri, !from.metered, looking::contains, f -> {
                // It may show another one by now
                if (key.equals(row.getTag())) facts(row, i, f);
            });
            return row;
        }

        private void facts(View row, Item i, @Nullable Facts f) {
            mark(row, f);
            TextView time = row.findViewById(R.id.item_time);
            time.setVisibility(f != null && f.ms > 0 ? View.VISIBLE : View.GONE);
            if (f != null) time.setText(Words.time(f.ms));
            TextView title = row.findViewById(R.id.item_title);
            title.setText(f == null ? null : f.title);
            title.setVisibility(f == null || f.title == null ? View.GONE : View.VISIBLE);
            ((TextView) row.findViewById(R.id.item_facts)).setText(f == null ? Words.size(NetworkActivity.this, i.size)
                                                                              : Words.facts(NetworkActivity.this, f, i.size));
        }
    }
}
