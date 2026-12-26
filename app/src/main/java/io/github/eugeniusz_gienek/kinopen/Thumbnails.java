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
import android.media.MediaMetadataRetriever;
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
import java.util.function.Function;

/**
 * Pictures of the videos on the phone. Android makes them, and keeps small ones of the videos it knows. Big ones for the
 * wide view are made from the videos and kept by Kinopen (see Kept)
 */
final class Thumbnails {
    private static final int WIDTH = Previews.WIDTH, HEIGHT = Previews.HEIGHT;
    /** Before the key: the big one */
    private static final String BIG = "wide ";

    private static final LruCache<String, Bitmap> KEPT = new LruCache<String, Bitmap>(Previews.KEEP_BYTES) {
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
        show(in, video.key(), app -> make(app, video.file));
    }

    /** For the wide view: the small one at first, because that's quick */
    static void wide(ImageView in, Folders.Item video) {
        String key = video.key(), at = BIG + key;
        in.setTag(at);
        Bitmap b = KEPT.get(at), first = b != null ? b : KEPT.get(key);
        set(in, first);
        if (b != null || NONE.contains(key)) return;
        Context app = in.getContext().getApplicationContext();
        MAKERS.execute(() -> {
            // Scrolled away meanwhile
            if (!at.equals(in.getTag())) return;
            Bitmap big = Kept.phones(app, key);
            if (big == null) {
                Bitmap small = first != null ? first : make(app, video.file);
                if (small == null) {
                    NONE.add(key);
                    return;
                }
                if (first == null) {
                    KEPT.put(key, small);
                    set(in, at, small);
                }
                if (!at.equals(in.getTag())) return;
                big = sharp(video.file);
                // Then that's as good as it gets
                if (big == null) big = small;
                else Kept.phones(app, key, big);
            }
            KEPT.put(at, big);
            set(in, at, big);
        });
    }

    private static void set(ImageView in, @Nullable Bitmap b) {
        in.setScaleType(b == null ? ImageView.ScaleType.CENTER : ImageView.ScaleType.CENTER_CROP);
        if (b == null) in.setImageResource(R.drawable.ic_movie);
        else in.setImageBitmap(b);
    }

    private static void set(ImageView in, String at, Bitmap b) {
        MAIN.post(() -> {
            if (at.equals(in.getTag())) set(in, b);
        });
    }

    /** Nobody sees them now, and other apps can use the memory */
    static void rest() {
        KEPT.trimToSize(Previews.REST_BYTES);
    }

    /** From the phone's file picker, or from another app */
    static void show(ImageView in, Uri video) {
        show(in, video.toString(), app -> make(app, video));
    }

    private static void show(ImageView in, String key, Function<Context, Bitmap> maker) {
        in.setTag(key);
        Bitmap b = KEPT.get(key);
        set(in, b);
        if (b != null || NONE.contains(key)) return;
        Context app = in.getContext().getApplicationContext();
        MAKERS.execute(() -> {
            // Scrolled away meanwhile
            if (!key.equals(in.getTag())) return;
            Bitmap made = maker.apply(app);
            if (made == null) {
                NONE.add(key);
                return;
            }
            KEPT.put(key, made);
            set(in, key, made);
        });
    }

    /** From the same place in the video as Android's own small one */
    @SuppressWarnings("deprecation")
    @Nullable
    private static Bitmap sharp(File file) {
        try {
            Bitmap b = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ? ThumbnailUtils.createVideoThumbnail(file.getPath(), MediaStore.Video.Thumbnails.FULL_SCREEN_KIND)
                    // It has to fit in there. Film is wider than the preview, and that shouldn't have to be made bigger
                    : ThumbnailUtils.createVideoThumbnail(file, new Size(Previews.WIDE * 4 / 3, Previews.HIGH * 4 / 3), null);
            return b == null ? null : Previews.small(b);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return null;
        }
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

    /** Whoever has the file mostly has a picture of it as well. Otherwise it's one from the beginning of the video */
    @Nullable
    private static Bitmap make(Context context, Uri video) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) try {
            return context.getContentResolver().loadThumbnail(video, new Size(WIDTH, HEIGHT), null);
        } catch (IOException | RuntimeException ignored) {
            // From the video, then
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(context, video);
            String length = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long at = length == null ? 0 : Math.min(Long.parseLong(length) / 3, 10_000) * 1000;
            Bitmap b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 ? r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, WIDTH, HEIGHT)
                    : r.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            return b == null || b.getWidth() <= 2 * WIDTH ? b : Bitmap.createScaledBitmap(b, WIDTH, Math.max(1, b.getHeight() * WIDTH / b.getWidth()), true);
        } catch (RuntimeException e) {
            return null;
        } finally {
            try {
                r.release();
            } catch (IOException ignored) {
                // Nothing left to do
            }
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
