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
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.Predicate;

/**
 * Small pictures of videos on servers. Kinopen never has one made there, and never reads a video for it: it's one that's
 * next to the video already (see Art), or what was on the screen when it was played here.
 */
final class Previews {
    private static final int WIDTH = 384, HEIGHT = 216, KEEP_BYTES = 24 << 20;
    /** Below that it's the black before a film begins (of 255) */
    private static final int DARK = 14;

    private static final LruCache<String, Bitmap> SHOWN = new LruCache<String, Bitmap>(KEEP_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getByteCount();
        }
    };
    /** There's no way to get these until the app starts again */
    private static final Set<String> BROKEN = ConcurrentHashMap.newKeySet();
    private static final ExecutorService LOADERS = Later.pool("previews", 2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Previews() { }

    /** The same video on the same server, whatever the entry in the list of servers is called or how often it's been added */
    static String key(Uri video) {
        String path = String.valueOf(video.getEncodedPath()), id = "/" + Contract.id(video) + "/";
        int at = path.indexOf(id);
        return (Contract.isFromTop(video) ? "/" : "") + (at < 0 ? path : path.substring(at + id.length()));
    }

    /** Art: a picture on the server, if one may ask for it now. Still: as with Facts */
    static void show(ImageView in, String origin, Uri video, @Nullable Uri art, Predicate<String> still) {
        String key = origin + key(video);
        in.setTag(key);
        Bitmap b = SHOWN.get(key);
        set(in, b);
        if (b != null) return;
        Context app = in.getContext().getApplicationContext();
        LOADERS.execute(() -> {
            // Scrolled away meanwhile
            if (!key.equals(in.getTag())) return;
            Bitmap got = Kept.picture(app, origin, key(video));
            if (got == null && art != null && !BROKEN.contains(key) && still.test(video.toString())) {
                got = load(app, art);
                if (got == null) BROKEN.add(key);
                else Kept.picture(app, origin, key(video), got);
            }
            if (got == null) return;
            SHOWN.put(key, got);
            Bitmap is = got;
            MAIN.post(() -> {
                if (key.equals(in.getTag())) set(in, is);
            });
        });
    }

    private static void set(ImageView in, @Nullable Bitmap b) {
        in.setScaleType(b == null ? ImageView.ScaleType.CENTER : ImageView.ScaleType.CENTER_CROP);
        if (b == null) in.setImageResource(R.drawable.ic_movie);
        else in.setImageBitmap(b);
    }

    static void clear() {
        SHOWN.evictAll();
        BROKEN.clear();
    }

    @Nullable
    private static Bitmap load(Context app, Uri art) {
        try {
            byte[] b = Reading.whole(app, art, Art.MOST_BYTES);
            BitmapFactory.Options how = new BitmapFactory.Options();
            how.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(b, 0, b.length, how);
            if (how.outWidth <= 0 || how.outHeight <= 0) return null;
            how.inSampleSize = 1;
            while (how.outWidth / (how.inSampleSize * 2) >= WIDTH && how.outHeight / (how.inSampleSize * 2) >= HEIGHT) how.inSampleSize *= 2;
            how.inJustDecodeBounds = false;
            Bitmap big = BitmapFactory.decodeByteArray(b, 0, b.length, how);
            return big == null ? null : small(big);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.w("Kinopen", "No picture: " + e.getClass());
            return null;
        }
    }

    /** Fills the usual size, without what sticks out */
    private static Bitmap small(Bitmap big) {
        float by = Math.max((float) WIDTH / big.getWidth(), (float) HEIGHT / big.getHeight());
        if (by >= 1) return big;
        return Bitmap.createScaledBitmap(big, Math.max(1, Math.round(big.getWidth() * by)), Math.max(1, Math.round(big.getHeight() * by)), true);
    }

    // ---- From the player

    interface Taken {
        /** False: it was too dark, or nothing could be seen. Another moment may be better */
        void is(boolean good);
    }

    /** What's on the screen now, for next time. On the main thread, as is the answer */
    static void take(SurfaceView from, float shape, Uri video, String origin, Taken then) {
        if (!from.getHolder().getSurface().isValid() || !(shape > 0.2f && shape < 5)) {
            then.is(false);
            return;
        }
        Bitmap b = Bitmap.createBitmap(shape >= (float) WIDTH / HEIGHT ? Math.round(HEIGHT * shape) : WIDTH,
                                       shape >= (float) WIDTH / HEIGHT ? HEIGHT : Math.round(WIDTH / shape), Bitmap.Config.ARGB_8888);
        Context app = from.getContext().getApplicationContext();
        try {
            PixelCopy.request(from, b, result -> {
                if (result != PixelCopy.SUCCESS) then.is(false);
                else LOADERS.execute(() -> {
                    boolean good = light(b) > DARK;
                    if (good) {
                        Kept.picture(app, origin, key(video), b);
                        SHOWN.put(origin + key(video), b);
                    }
                    MAIN.post(() -> then.is(good));
                });
            }, MAIN);
        } catch (IllegalArgumentException e) {
            // The surface went meanwhile
            then.is(false);
        }
    }

    /** 0 to 255, on average */
    static int light(Bitmap b) {
        long sum = 0;
        int n = 0;
        for (int y = 0; y < b.getHeight(); y += 8) for (int x = 0; x < b.getWidth(); x += 8, n++) {
            int c = b.getPixel(x, y);
            sum += (Color.red(c) * 3L + Color.green(c) * 6L + Color.blue(c)) / 10;
        }
        return n == 0 ? 0 : (int) (sum / n);
    }
}
