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

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The picture that's on the screen, as a file or for the clipboard: as big as the video itself and not as the screen, and
 * without loss. Subtitles and buttons aren't in it, they're on layers of their own. Black bars that are cut off stay off.
 */
final class Shot {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Then {
        /** Picture: where it is, for other apps. Null: it didn't work, and why */
        void is(@Nullable Uri picture, String says);
    }

    private Shot() { }

    /** "Band - Song 1-23.480.png" */
    static String name(String video, long ms) {
        int dot = video.lastIndexOf('.');
        String name = dot > 0 && video.length() - dot <= 6 ? video.substring(0, dot) : video;
        return Store.clean(name) + " " + Words.exactly(ms).replace(':', '-') + ".png";
    }

    /** How much space it may need, at most. Nearly always it's a lot less */
    static long size(int width, int height) {
        return 3L * width * height;
    }

    /**
     * Width and height: of the video. On the main thread, as is the answer. In: where to save it, or null for the clipboard.
     * Later: it's just kept until somebody has chosen a place
     */
    static void take(SurfaceView from, int width, int height, Bars cut, String name, @Nullable Spots.Spot in, boolean later, Then then) {
        Context app = from.getContext().getApplicationContext();
        if (width <= 0 || height <= 0 || !from.getHolder().getSurface().isValid()) {
            then.is(null, "");
            return;
        }
        Hdr.Copy copy;
        try {
            copy = new Hdr.Copy(from.getHolder().getSurface(), width, height);
        } catch (OutOfMemoryError e) {
            then.is(null, String.valueOf(e.getMessage()));
            return;
        }
        try {
            PixelCopy.request(from, copy.into, result -> {
                copy.over();
                if (result != PixelCopy.SUCCESS) {
                    then.is(null, "PixelCopy " + result);
                    return;
                }
                new Thread(() -> {
                    Uri is = null;
                    String says;
                    try {
                        Bitmap b = cut(copy.picture(), cut);
                        // The video has nothing to see through, and it's smaller without that
                        b.setHasAlpha(false);
                        if (later) {
                            is = Uri.fromFile(alone(app, "saving", b, name));
                            says = "";
                        } else if (in == null) {
                            is = FileProvider.getUriForFile(app, Share.files(app), alone(app, "pictures", b, name));
                            says = "";
                        } else {
                            Store.Target t = Store.file(app, in, name, true);
                            try {
                                write(b, t.out);
                                is = t.done();
                            } catch (IOException | RuntimeException e) {
                                t.drop();
                                throw e;
                            }
                            says = in.says();
                        }
                    } catch (IOException | RuntimeException | OutOfMemoryError e) {
                        is = null;
                        says = String.valueOf(e.getMessage());
                    }
                    Uri picture = is;
                    String words = says;
                    MAIN.post(() -> {
                        if (in == null && !later && picture != null) {
                            ClipboardManager board = app.getSystemService(ClipboardManager.class);
                            if (board != null) board.setPrimaryClip(ClipData.newUri(app.getContentResolver(), name, picture));
                        }
                        then.is(picture, words);
                    });
                }, "shot").start();
            }, MAIN);
        } catch (IllegalArgumentException e) {
            // The surface went meanwhile
            copy.over();
            then.is(null, String.valueOf(e.getMessage()));
        }
    }

    private static Bitmap cut(Bitmap all, Bars bars) {
        if (!bars.any()) return all;
        int w = Math.max(1, Math.round(all.getWidth() * bars.across())), h = Math.max(1, Math.round(all.getHeight() * bars.down()));
        int x = Math.min(all.getWidth() - w, Math.round(all.getWidth() * bars.left)), y = Math.min(all.getHeight() - h, Math.round(all.getHeight() * bars.top));
        return Bitmap.createBitmap(all, x, y, w, h);
    }

    private static void write(Bitmap b, OutputStream to) throws IOException {
        if (!b.compress(Bitmap.CompressFormat.PNG, 100, to)) throw new IOException("PNG");
        to.flush();
    }

    /**
     * In a folder of Kinopen's own, and it's the only one there. The clipboard only holds an address, so the picture has to
     * be somewhere, and the one before isn't in there anymore. The same goes for one that nobody has chosen a place for yet
     */
    private static File alone(Context app, String folder, Bitmap b, String name) throws IOException {
        List<File> places = new ArrayList<>(Arrays.asList(app.getExternalCacheDirs()));
        places.add(app.getCacheDir());
        for (File p : places) {
            File[] before = p == null ? null : new File(p, folder).listFiles();
            if (before != null) for (File f : before) if (!f.delete()) Now.INSTANCE.later("an old picture stays");
        }
        File dir = new File(Spots.moment(app, size(b.getWidth(), b.getHeight())), folder);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException(dir.getName());
        File f = new File(dir, name);
        try (OutputStream out = new FileOutputStream(f)) {
            write(b, out);
        }
        return f;
    }
}
