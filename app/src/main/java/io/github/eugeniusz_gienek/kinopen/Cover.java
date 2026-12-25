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
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaMetadata;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What one sees while music plays: its cover, if there's one, and what it is. The picture is in the file itself, or next to
 * it on the server. All sizes go by the window, which can be the whole screen, in any of its modes, or a small one.
 */
final class Cover {
    private static final int BIG = 1024;

    private final Activity page;
    private final View part;
    private final ImageView picture;
    private final TextView title, artist;
    private boolean on;
    /** For which one the picture is, and the bytes it's made from */
    @Nullable private Uri of;
    @Nullable private byte[] from;

    Cover(Activity page) {
        this.page = page;
        part = page.findViewById(R.id.cover_part);
        picture = page.findViewById(R.id.cover);
        title = page.findViewById(R.id.cover_title);
        artist = page.findViewById(R.id.cover_artist);
    }

    boolean on() {
        return on;
    }

    void hide() {
        on = false;
        part.setVisibility(View.GONE);
    }

    /** Name: what the file is called, for those that don't say more about themselves */
    void show(Uri uri, String name, @Nullable String called, MediaMetadata about) {
        on = true;
        part.setVisibility(View.VISIBLE);
        int dot = name.lastIndexOf('.');
        title.setText(called != null ? called : about.title != null && !about.title.toString().equals(name) ? about.title : dot > 0 ? name.substring(0, dot) : name);
        artist.setText(called != null ? null : about.artist);
        artist.setVisibility(called == null && about.artist != null ? View.VISIBLE : View.GONE);
        if (!uri.equals(of)) {
            of = uri;
            from = null;
            set(null);
            if (about.artworkData == null) nextToIt(uri, name);
        }
        byte[] art = about.artworkData;
        if (art == null || Arrays.equals(art, from)) return;
        from = art;
        new Thread(() -> found(uri, small(art)), "cover").start();
    }

    private void found(Uri uri, @Nullable Bitmap b) {
        if (b == null) return;
        page.runOnUiThread(() -> {
            if (uri.equals(of)) set(b);
        });
    }

    private void set(@Nullable Bitmap b) {
        if (b == null) picture.setImageResource(R.drawable.ic_music);
        else picture.setImageBitmap(b);
        picture.setTag(b != null);
    }

    /** The picture of an album is a file in the same folder */
    private void nextToIt(Uri uri, String name) {
        if (!Contract.isFile(uri) || Contract.isLink(uri)) return;
        Context app = page.getApplicationContext();
        new Thread(() -> {
            Uri folder = Contract.folderOf(uri);
            if (folder == null) return;
            Map<String, String> there = new HashMap<>();
            try (Cursor c = app.getContentResolver().query(folder, null, null, null, null)) {
                // Nobody wants to pay for covers
                if (c == null || c.getExtras().getBoolean(Contract.METERED)) return;
                int at = c.getColumnIndexOrThrow(Contract.NAME), size = c.getColumnIndexOrThrow(Contract.SIZE);
                while (c.moveToNext()) {
                    String n = c.getString(at);
                    if (Art.is(n) && c.getLong(size) <= Art.MOST_BYTES) there.put(n.toLowerCase(Locale.ROOT), n);
                }
                String art = Art.find(name, there, 1);
                Uri picture = art == null ? null : Contract.near(uri, "./" + art);
                if (picture != null) found(uri, small(Reading.whole(app, picture, Art.MOST_BYTES)));
            } catch (IOException | RuntimeException e) {
                Now.INSTANCE.later("no cover: " + e.getClass().getSimpleName());
            }
        }, "cover").start();
    }

    @Nullable
    private static Bitmap small(byte[] b) {
        try {
            BitmapFactory.Options how = new BitmapFactory.Options();
            how.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, b.length, how);
            if (how.outWidth <= 0 || how.outHeight <= 0) return null;
            how.inSampleSize = 1;
            while (Math.min(how.outWidth, how.outHeight) / (how.inSampleSize * 2) >= BIG) how.inSampleSize *= 2;
            how.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(b, 0, b.length, how);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** There's another window size */
    void place(int width, int height) {
        int side = Math.min(width, height);
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) picture.getLayoutParams();
        p.width = p.height = Math.round(side * (height > width ? 0.7f : 0.55f));
        p.bottomMargin = Math.round(side * 0.05f);
        picture.setLayoutParams(p);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, side * 0.05f);
        artist.setTextSize(TypedValue.COMPLEX_UNIT_PX, side * 0.04f);
        int edge = Math.round(width * 0.06f);
        title.setPadding(edge, 0, edge, 0);
        artist.setPadding(edge, Math.round(side * 0.01f), edge, 0);
    }
}
