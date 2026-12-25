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

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The rows of a queue or a playlist, in the player and on a page of their own. Those of a queue can be moved and swiped away */
final class Entries extends RecyclerView.Adapter<Entries.Holder> {
    static final class Row {
        final String name;
        @Nullable final Entry entry;
        /** Why it can't be played, or null */
        @Nullable final String why;

        Row(String name, @Nullable Entry entry, @Nullable String why) {
            this.name = name;
            this.entry = entry;
            this.why = why;
        }
    }

    interface Does {
        void tapped(int at);

        /** With a long press */
        void menu(View row, int at);

        default void moved(int from, int to) { }

        default void removed(int at) { }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView name, about, time;
        final ImageView picture;
        final View handle, plays;

        Holder(View row) {
            super(row);
            name = row.findViewById(R.id.entry_name);
            about = row.findViewById(R.id.entry_about);
            time = row.findViewById(R.id.entry_time);
            picture = row.findViewById(R.id.entry_picture);
            handle = row.findViewById(R.id.entry_handle);
            plays = row.findViewById(R.id.entry_plays);
            Page.round(picture);
        }
    }

    private final RecyclerView list;
    private final Does does;
    /** Null: it stays as it is */
    @Nullable private final ItemTouchHelper hand;
    private List<Row> rows = new ArrayList<>();
    /** The one that's playing, or -1 */
    private int now = -1;
    private boolean moving;

    Entries(RecyclerView list, boolean canChange, Does does) {
        this.list = list;
        this.does = does;
        list.setLayoutManager(new LinearLayoutManager(list.getContext()));
        list.setItemAnimator(null);
        list.setAdapter(this);
        hand = canChange ? new ItemTouchHelper(new Hand()) : null;
        if (hand != null) hand.attachToRecyclerView(list);
    }

    @SuppressLint("NotifyDataSetChanged") // It's another list
    void show(List<Row> now, int playing) {
        // Not under somebody's finger
        if (moving) return;
        boolean first = rows.isEmpty(), other = this.now != playing;
        rows = new ArrayList<>(now);
        this.now = playing;
        notifyDataSetChanged();
        // With the one before it, so one sees where one is
        if (playing > 0 && (first || other)) ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(playing - 1, 0);
    }

    static List<Row> of(Queue q) {
        List<Row> all = new ArrayList<>();
        for (Entry e : q.all()) all.add(new Row(e.shown(), e, null));
        return all;
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup in, int type) {
        Holder h = new Holder(LayoutInflater.from(in.getContext()).inflate(R.layout.entry, in, false));
        h.itemView.setOnClickListener(v -> {
            int at = h.getBindingAdapterPosition();
            if (at >= 0) does.tapped(at);
        });
        h.itemView.setOnLongClickListener(v -> {
            int at = h.getBindingAdapterPosition();
            if (at >= 0) does.menu(v, at);
            return at >= 0;
        });
        h.handle.setVisibility(hand == null ? View.GONE : View.VISIBLE);
        if (hand != null) grab(h);
        return h;
    }

    @SuppressLint("ClickableViewAccessibility") // The menu does the same without a finger that holds and moves
    private void grab(Holder h) {
        h.handle.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && hand != null) hand.startDrag(h);
            return true;
        });
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int at) {
        Row r = rows.get(at);
        boolean plays = at == now;
        h.name.setText(r.name);
        h.name.setTextColor(h.name.getContext().getColor(plays ? R.color.accent : R.color.text));
        h.about.setText(r.why);
        h.about.setVisibility(r.why == null ? View.GONE : View.VISIBLE);
        h.itemView.setAlpha(r.why == null ? 1 : 0.6f);
        h.plays.setVisibility(plays ? View.VISIBLE : View.GONE);
        h.time.setVisibility(r.entry != null && r.entry.ms > 0 ? View.VISIBLE : View.GONE);
        if (r.entry != null) h.time.setText(Words.time(r.entry.ms));
        picture(h.picture, r.entry, r.why == null);
        mark(h, r);
    }

    private static void mark(Holder h, Row r) {
        Entry e = r.entry;
        String tag = e == null || e.isSound() || r.why != null ? null : e.uri.toString();
        h.itemView.setTag(tag);
        Page.mark(h.itemView, null);
        if (tag == null) return;
        Facts.Then then = f -> {
            // It may show another one by now
            if (tag.equals(h.itemView.getTag())) Page.mark(h.itemView, f);
        };
        if (Contract.isOurs(e.uri)) Facts.last(h.itemView.getContext(), e.uri, then);
        else if (e.file() != null) {
            Folders.Item i = Folders.Item.video(e.file(), e.file().length(), e.file().lastModified() / 1000);
            Facts.ask(h.itemView.getContext(), i.key(), e.uri, then);
        } else Facts.ask(h.itemView.getContext(), tag, e.uri, then);
    }

    /** Can: it can be played, so there's something to make a picture from */
    static void picture(ImageView in, @Nullable Entry e, boolean can) {
        File f = e == null ? null : e.file();
        if (e != null && e.isSound()) {
            in.setTag(null);
            in.setScaleType(ImageView.ScaleType.CENTER);
            in.setImageResource(R.drawable.ic_music);
        } else if (f != null && can) Thumbnails.show(in, Folders.Item.video(f, f.length(), f.lastModified() / 1000));
        else if (e != null && f == null && !Contract.isOurs(e.uri)) Thumbnails.show(in, e.uri);
        else if (e != null) Previews.kept(in, e.uri);
        else {
            in.setTag(null);
            in.setScaleType(ImageView.ScaleType.CENTER);
            in.setImageResource(R.drawable.ic_movie);
        }
    }

    private final class Hand extends ItemTouchHelper.SimpleCallback {
        private int from = -1, to;

        Hand() {
            super(ItemTouchHelper.UP | ItemTouchHelper.DOWN, ItemTouchHelper.START | ItemTouchHelper.END);
        }

        /** Only with the handle. A long press is for the menu */
        @Override
        public boolean isLongPressDragEnabled() {
            return false;
        }

        @Override
        public void onSelectedChanged(@Nullable RecyclerView.ViewHolder h, int state) {
            super.onSelectedChanged(h, state);
            if (state == ItemTouchHelper.ACTION_STATE_DRAG && h != null) {
                moving = true;
                from = to = h.getBindingAdapterPosition();
            }
        }

        @Override
        public boolean onMove(@NonNull RecyclerView in, @NonNull RecyclerView.ViewHolder h, @NonNull RecyclerView.ViewHolder over) {
            int a = h.getBindingAdapterPosition(), b = over.getBindingAdapterPosition();
            if (a < 0 || b < 0) return false;
            rows.add(b, rows.remove(a));
            if (a == now) now = b;
            else if (a < now && b >= now) now--;
            else if (a > now && b <= now) now++;
            notifyItemMoved(a, b);
            to = b;
            return true;
        }

        /** The finger is gone */
        @Override
        public void clearView(@NonNull RecyclerView in, @NonNull RecyclerView.ViewHolder h) {
            super.clearView(in, h);
            if (!moving) return;
            moving = false;
            if (from >= 0 && from != to) does.moved(from, to);
            from = -1;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder h, int direction) {
            int at = h.getBindingAdapterPosition();
            if (at >= 0) does.removed(at);
        }
    }
}
