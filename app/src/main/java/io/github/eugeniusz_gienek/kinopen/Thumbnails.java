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

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/** Small pictures of the videos. Android makes them, and keeps those of the videos it knows */
final class Thumbnails {
    private static final int WIDTH = 384, HEIGHT = 216, KEEP_BYTES = 24 << 20;

    private static final LruCache<String, Bitmap> KEPT = new LruCache<String, Bitmap>(KEEP_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getByteCount();
        }
    };
    /** Android can't make one of these */
    private static final Set<String> NONE = ConcurrentHashMap.newKeySet();
    private static final ExecutorService MAKERS = Later.pool("thumbnails", 2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Thumbnails() { }

    static void show(ImageView in, Folders.Item video) {
        String key = video.key();
        in.setTag(key);
        Bitmap b = KEPT.get(key);
        if (b != null) in.setScaleType(ImageView.ScaleType.CENTER_CROP);
        else in.setScaleType(ImageView.ScaleType.CENTER);
        if (b != null) in.setImageBitmap(b);
        else in.setImageResource(R.drawable.ic_movie);
        if (b != null || NONE.contains(key)) return;
        Context app = in.getContext().getApplicationContext();
        MAKERS.execute(() -> {
            // Scrolled away meanwhile
            if (!key.equals(in.getTag())) return;
            Bitmap made = make(app, video.file);
            if (made == null) {
                NONE.add(key);
                return;
            }
            KEPT.put(key, made);
            MAIN.post(() -> {
                if (!key.equals(in.getTag())) return;
                in.setScaleType(ImageView.ScaleType.CENTER_CROP);
                in.setImageBitmap(made);
            });
        });
    }

    @Nullable
    private static Bitmap make(Context context, File file) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return old(file);
            Size size = new Size(WIDTH, HEIGHT);
            Uri known = known(context, file);
            if (known != null) try {
                return context.getContentResolver().loadThumbnail(known, size, null);
            } catch (IOException ignored) {
                // From the file, then
            }
            return ThumbnailUtils.createVideoThumbnail(file, size, null);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static Bitmap old(File file) {
        return ThumbnailUtils.createVideoThumbnail(file.getPath(), MediaStore.Video.Thumbnails.MINI_KIND);
    }

    @Nullable
    private static Uri known(Context context, File file) {
        Uri all = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        try (Cursor c = context.getContentResolver().query(all, new String[]{MediaStore.MediaColumns._ID}, MediaStore.MediaColumns.DATA + "=?",
                                                           new String[]{file.getPath()}, null)) {
            return c != null && c.moveToFirst() ? ContentUris.withAppendedId(all, c.getLong(0)) : null;
        }
    }
}
