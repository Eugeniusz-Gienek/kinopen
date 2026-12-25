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

import android.content.ContentProviderClient;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaDataSource;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;
import android.util.LruCache;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.Predicate;

/**
 * Small pictures of videos on servers. Kinopen never has one made there, and doesn't read a video for it by itself: it's one
 * that's next to the video already (see Art), or what was on the screen when it was played here. Only when somebody asks for
 * it, for one of them or for a whole folder (see Making), it takes a look into the videos.
 */
final class Previews {
    private static final int WIDTH = 384, HEIGHT = 216, KEEP_BYTES = 24 << 20;
    /** Below that it's the black before a film begins (of 255) */
    private static final int DARK = 14, BRIGHT = 45;

    private static final LruCache<String, Bitmap> SHOWN = new LruCache<String, Bitmap>(KEEP_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getByteCount();
        }
    };
    /** There was no way to get these, and when. That can change: nobody asks again all the time, but after a while */
    private static final Map<String, Long> BROKEN = new ConcurrentHashMap<>();
    private static final long AGAIN_MS = 5 * 60_000;
    /** Where the ones in SHOWN are from */
    private static final Map<String, String> FROM = new ConcurrentHashMap<>();
    private static final String PLAYED = "played", VIDEO = "video";
    private static final ExecutorService LOADERS = Later.pool("previews", 2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Previews() { }

    /** The same video on the same server, whatever the entry in the list of servers is called or how often it's been added */
    static String key(Uri video) {
        String path = String.valueOf(video.getEncodedPath()), id = "/" + Contract.id(video) + "/";
        int at = path.indexOf(id);
        return (Contract.isFromTop(video) ? "/" : "") + (at < 0 ? path : path.substring(at + id.length()));
    }

    /**
     * Art: a picture on the server, if one may ask for it now. Which: says which one it is, and it's another one after it has
     * changed. Both are null if there's none. Still: as with Facts
     */
    static void show(ImageView in, String origin, Uri video, @Nullable Uri art, @Nullable String which, Predicate<String> still) {
        String key = origin + key(video);
        in.setTag(key);
        Bitmap b = SHOWN.get(key);
        set(in, b);
        if (b != null && (!wants(FROM.get(key), which) || isBroken(key, which))) return;
        Context app = in.getContext().getApplicationContext();
        LOADERS.execute(() -> {
            // Scrolled away meanwhile
            if (!key.equals(in.getTag())) return;
            Kept.Picture kept = Kept.picture(app, origin, key(video));
            Bitmap got = kept == null ? null : kept.picture;
            String from = kept == null ? null : kept.from;
            if (art != null && which != null && (got == null || wants(from, which)) && !isBroken(key, which) && still.test(video.toString())) {
                Bitmap fresh = load(app, art);
                if (fresh == null) BROKEN.put(key + which, SystemClock.elapsedRealtime());
                else {
                    got = fresh;
                    from = which;
                    Kept.picture(app, origin, key(video), got, from);
                }
            }
            if (got == null) return;
            SHOWN.put(key, got);
            if (from == null) FROM.remove(key);
            else FROM.put(key, from);
            Bitmap is = got;
            MAIN.post(() -> {
                if (key.equals(in.getTag())) set(in, is);
            });
        });
    }

    /**
     * Whether the one on the server comes before the one that's here: it's a new one, or somebody has put one there since the
     * video was played. About those from before Kinopen noted it nobody knows, and they stay
     */
    static boolean wants(@Nullable String from, @Nullable String which) {
        return which != null && from != null && !from.equals(which);
    }

    private static boolean isBroken(String key, @Nullable String which) {
        Long when = BROKEN.get(key + which);
        return when != null && SystemClock.elapsedRealtime() - when < AGAIN_MS;
    }

    /** Which server is which, for lists that don't come from it */
    private static final Map<String, String> ORIGINS = new ConcurrentHashMap<>();

    /** The one that's there already, for videos in a queue or a playlist */
    static void kept(ImageView in, Uri video) {
        String tag = video.toString();
        in.setTag(tag);
        if (!Contract.isFile(video) || Contract.isLink(video)) {
            set(in, null);
            return;
        }
        String known = ORIGINS.get(Contract.id(video));
        Bitmap b = known == null ? null : SHOWN.get(known + key(video));
        set(in, b);
        if (b != null) return;
        Context app = in.getContext().getApplicationContext();
        LOADERS.execute(() -> {
            if (!tag.equals(in.getTag())) return;
            String origin = origin(app, video);
            Kept.Picture p = origin == null ? null : Kept.picture(app, origin, key(video));
            if (p == null) return;
            SHOWN.put(origin + key(video), p.picture);
            if (p.from != null) FROM.put(origin + key(video), p.from);
            MAIN.post(() -> {
                if (tag.equals(in.getTag())) set(in, p.picture);
            });
        });
    }

    /** Somebody has changed where this entry leads to */
    static void otherServer(String id) {
        ORIGINS.remove(id);
    }

    /** The add-on knows it without asking the server. Not on the main thread */
    @Nullable
    static String origin(Context app, Uri video) {
        String known = ORIGINS.get(Contract.id(video));
        if (known != null) return known;
        try (Cursor c = app.getContentResolver().query(video, null, null, null, null)) {
            int at = c == null ? -1 : c.getColumnIndex(Contract.ORIGIN);
            String is = at >= 0 && c.moveToFirst() ? c.getString(at) : null;
            if (is != null) ORIGINS.put(Contract.id(video), is);
            return is;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void set(ImageView in, @Nullable Bitmap b) {
        in.setScaleType(b == null ? ImageView.ScaleType.CENTER : ImageView.ScaleType.CENTER_CROP);
        if (b == null) in.setImageResource(R.drawable.ic_movie);
        else in.setImageBitmap(b);
    }

    static void clear() {
        SHOWN.evictAll();
        FROM.clear();
        tryAgain();
    }

    /** Also what didn't work a moment ago */
    static void tryAgain() {
        BROKEN.clear();
    }

    // ---- For just one of them, because somebody wants it

    /**
     * The one next to it again, or else one from the video itself. Not on the main thread. False: there's none. It throws
     * if the video can't be opened, and says why
     */
    static boolean again(Context app, String origin, Uri video, @Nullable Uri art, @Nullable String which) throws FileNotFoundException {
        String key = origin + key(video);
        BROKEN.remove(key + which);
        Bitmap b = art == null ? null : load(app, art);
        if (b == null) {
            // Otherwise that one would be asked for right away again
            if (art != null) BROKEN.put(key + which, SystemClock.elapsedRealtime());
            return fromVideo(app, origin, video);
        }
        keep(app, origin, video, b, which == null ? VIDEO : which);
        return true;
    }

    /** As above, but only that */
    static boolean fromVideo(Context app, String origin, Uri video) throws FileNotFoundException {
        Bitmap b = fromVideo(app, video);
        if (b != null) keep(app, origin, video, b, VIDEO);
        return b != null;
    }

    private static void keep(Context app, String origin, Uri video, Bitmap b, String from) {
        Kept.picture(app, origin, key(video), b, from);
        SHOWN.put(origin + key(video), b);
        FROM.put(origin + key(video), from);
    }

    /** Not the title at the beginning, and not the dark. That takes a few pieces of the video, so it's only done when asked for */
    @Nullable
    private static Bitmap fromVideo(Context app, Uri video) throws FileNotFoundException {
        try (ContentProviderClient addon = app.getContentResolver().acquireUnstableContentProviderClient(video);
             ParcelFileDescriptor f = addon == null ? null : addon.openFile(video, "r")) {
            return f == null ? null : fromVideo(f);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException | RemoteException | RuntimeException | OutOfMemoryError e) {
            Log.w("Kinopen", "No picture from the video: " + e);
            return null;
        }
    }

    @Nullable
    private static Bitmap fromVideo(ParcelFileDescriptor video) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(new Pieces(video));
            String length = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long ms = length == null ? 0 : Long.parseLong(length);
            Bitmap best = null;
            int light = DARK;
            for (int part : new int[]{20, 40, 60, 80}) {
                long at = ms * 10 * part;
                Bitmap b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
                           ? r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, WIDTH * 2, HEIGHT * 2)
                           : r.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                // If it can't be decoded here, it's the same everywhere else
                if (b == null) break;
                if (light(b) <= light) continue;
                best = b;
                light = light(b);
                if (light > BRIGHT) break;
            }
            return best == null ? null : small(best);
        } finally {
            try {
                r.release();
            } catch (IOException | RuntimeException e) {
                Log.d("Kinopen", "It's gone already");
            }
        }
    }

    /** Android's own reader gets the content from here. Not each phone lets it read an open file of the add-on */
    private static final class Pieces extends MediaDataSource {
        private final ParcelFileDescriptor file;
        private final long size;

        Pieces(ParcelFileDescriptor file) {
            this.file = file;
            size = file.getStatSize();
        }

        @Override
        public int readAt(long at, byte[] to, int offset, int length) throws IOException {
            if (at >= size) return -1;
            if (length == 0) return 0;
            try {
                int n = Os.pread(file.getFileDescriptor(), to, offset, (int) Math.min(length, size - at), at);
                return n <= 0 ? -1 : n;
            } catch (ErrnoException e) {
                throw new IOException(e);
            }
        }

        @Override
        public long getSize() {
            return size;
        }

        /** Whoever has opened the file closes it */
        @Override
        public void close() { }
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
                        Kept.picture(app, origin, key(video), b, PLAYED);
                        SHOWN.put(origin + key(video), b);
                        FROM.put(origin + key(video), PLAYED);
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
