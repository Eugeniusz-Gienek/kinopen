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

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Space;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.function.IntPredicate;

/**
 * The list of videos on a page, in one of two views: small previews with the rest next to them, or the wide view with big
 * ones and the rest below. That's one per row when the phone stands, and two or (a setting, for the very tall phones) three
 * when it lies. Folders have a row of their own in both. It's one choice for all lists of videos.
 *
 * The page's own adapter only knows items: type 1 are videos, 0 everything else. With more than one per row, this one puts
 * them together.
 */
final class Shelf {
    /** At: which item, and not which row */
    interface Taps {
        void open(int at);

        boolean held(View from, int at);
    }

    static final int VIDEO = 1;
    private static final String FIRST = "first";
    /** From here on it's a tablet, with room for one more */
    private static final int TABLET_DP = 600;
    private static final int EDGE_DP = 16;

    private final Activity page;
    private final ListView list;
    private final BaseAdapter items;
    private final Taps taps;
    /** 0: that's the normal view */
    private int columns = -1;
    /** Only with several per row */
    @Nullable private Rows rows;
    /** Which item was at the top before the phone was turned, until the list is there again */
    private int before;

    Shelf(Activity page, ListView list, BaseAdapter items, @Nullable Bundle state, Taps taps) {
        this.page = page;
        this.list = list;
        this.items = items;
        this.taps = taps;
        before = state == null ? 0 : state.getInt(FIRST);
        // It would remember the row, and that's another one after turning the phone
        list.setSaveEnabled(false);
        list.setOnItemClickListener((l, v, at, id) -> taps.open(item(at)));
        list.setOnItemLongClickListener((l, v, at, id) -> taps.held(v, item(at)));
        look();
    }

    // ---- Which view

    /** Per row on this screen, as it's held now. 0: the normal view */
    private static int columns(Context context) {
        if (!Choices.on(context, Choices.WIDE)) return 0;
        Configuration c = context.getResources().getConfiguration();
        return columns(c.screenWidthDp, c.screenHeightDp, Choices.on(context, Choices.WIDE_THREE));
    }

    static int columns(int widthDp, int heightDp, boolean three) {
        boolean lies = widthDp > heightDp, tablet = Math.min(widthDp, heightDp) >= TABLET_DP;
        if (!lies) return tablet ? 2 : 1;
        return three || tablet ? 3 : 2;
    }

    boolean wide() {
        return columns > 0;
    }

    /** Somebody may have chosen the other view, here or somewhere else. The place in the list stays */
    void look() {
        int now = columns(page);
        if (now == columns) return;
        int first = columns < 0 ? 0 : first();
        columns = now;
        if (rows != null) items.unregisterDataSetObserver(rows.changes);
        rows = now > 1 ? new Rows() : null;
        if (rows != null) items.registerDataSetObserver(rows.changes);
        // With more than one in a row it's each of them that can be chosen with keys
        list.setItemsCanFocus(rows != null);
        list.setAdapter(rows == null ? items : rows);
        if (first > 0) goTo(first, 0);
    }

    /** For the menu above the list. Then: shows the list again */
    void choices(Menu m, int order, Runnable then) {
        choice(m, order, R.string.wide, Choices.WIDE, then);
        if (wide()) choice(m, order, R.string.wide_three, Choices.WIDE_THREE, then);
    }

    private void choice(Menu m, int order, int name, String what, Runnable then) {
        boolean on = Choices.on(page, what);
        m.add(Menu.NONE, Menu.NONE, order, name).setCheckable(true).setChecked(on).setOnMenuItemClickListener(i -> {
            Choices.set(page, what, !on);
            look();
            then.run();
            return true;
        });
    }

    /** An empty row for a video, for the page to fill in */
    View video(ViewGroup in) {
        View v = page.getLayoutInflater().inflate(wide() ? R.layout.video_wide : R.layout.video, in, false);
        Page.round(v.findViewById(R.id.item_picture));
        if (rows != null) v.setPaddingRelative(dp(EDGE_DP / 2), v.getPaddingTop(), dp(EDGE_DP / 2), v.getPaddingBottom());
        return v;
    }

    /** Where the menu of a video belongs: a big preview would push it far away from the finger, or cover it */
    View menuAt(View row) {
        View name = wide() ? row.findViewById(R.id.item_name) : null;
        return name == null ? row : name;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, page.getResources().getDisplayMetrics()));
    }

    // ---- Where in it

    /** The one at the top now */
    int first() {
        return item(list.getFirstVisiblePosition());
    }

    void goTo(int item, int y) {
        list.setSelectionFromTop(row(item), y);
    }

    int row(int item) {
        return rows == null ? item : row(rows.starts, item);
    }

    private int item(int row) {
        return rows == null || rows.starts.length == 0 ? row : rows.starts[Math.min(row, rows.starts.length - 1)];
    }

    void save(Bundle out) {
        out.putInt(FIRST, before > 0 ? before : first());
    }

    /** The page has something to show */
    void shown() {
        if (before == 0 || items.getCount() == 0) return;
        if (before < items.getCount()) goTo(before, 0);
        before = 0;
    }

    /** Which item each row starts with */
    static int[] starts(int count, IntPredicate video, int columns) {
        int[] all = new int[count];
        int n = 0;
        for (int at = 0; at < count; n++) {
            all[n] = at;
            int end = at + 1;
            if (video.test(at)) while (end < count && end - at < columns && video.test(end)) end++;
            at = end;
        }
        return Arrays.copyOf(all, n);
    }

    static int row(int[] starts, int item) {
        int at = Arrays.binarySearch(starts, item);
        return at >= 0 ? at : Math.max(0, -at - 2);
    }

    // ---- Several in a row

    private final class Rows extends BaseAdapter {
        private int[] starts;
        final DataSetObserver changes = new DataSetObserver() {
            @Override
            public void onChanged() {
                find();
                notifyDataSetChanged();
            }

            @Override
            public void onInvalidated() {
                onChanged();
            }
        };

        Rows() {
            find();
        }

        private void find() {
            starts = Shelf.starts(items.getCount(), at -> items.getItemViewType(at) == VIDEO, columns);
        }

        @Override
        public int getCount() {
            return starts.length;
        }

        @Override
        public Object getItem(int row) {
            return items.getItem(starts[row]);
        }

        @Override
        public long getItemId(int row) {
            return row;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int row) {
            return items.getItemViewType(starts[row]);
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        /** It's not the row that can be tapped there, but each video in it */
        @Override
        public boolean isEnabled(int row) {
            return getItemViewType(row) != VIDEO;
        }

        @Override
        public View getView(int row, View old, ViewGroup in) {
            if (getItemViewType(row) != VIDEO) return items.getView(starts[row], old, in);
            LinearLayout all = old != null ? (LinearLayout) old : new LinearLayout(page);
            if (old == null) all.setPaddingRelative(dp(EDGE_DP / 2), 0, dp(EDGE_DP / 2), 0);
            int end = row + 1 < starts.length ? starts[row + 1] : items.getCount();
            for (int n = 0; n < columns; n++) {
                int at = starts[row] + n;
                View had = all.getChildAt(n);
                if (at >= end) {
                    // The last ones aren't bigger than the others
                    if (had == null) all.addView(new Space(page), new LinearLayout.LayoutParams(0, 1, 1));
                    else had.setVisibility(View.INVISIBLE);
                    continue;
                }
                View v = items.getView(at, had instanceof Space ? null : had, all);
                if (v != had) {
                    if (had != null) all.removeViewAt(n);
                    TypedValue touched = new TypedValue();
                    page.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, touched, true);
                    v.setForeground(page.getDrawable(touched.resourceId));
                    all.addView(v, n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                }
                v.setVisibility(View.VISIBLE);
                v.setOnClickListener(x -> taps.open(at));
                v.setOnLongClickListener(x -> taps.held(x, at));
            }
            return all;
        }
    }
}
