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
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What Kinopen has found out about videos on servers, so that it doesn't have to ask again: details and small pictures. All
 * of it is in Android's folder for things an app can do without. Android empties that when it needs the space, and nothing
 * here minds if a file is gone, can't be written or is damaged.
 *
 * It's by server and not by the entry in the list of servers: whoever adds the same one again finds everything as it was.
 * What nobody has looked at for a long time goes, and the oldest when it's more than somebody wants to give for it.
 */
final class Kept {
    /** In MB */
    static final int NOTHING = 0, USUAL = 200, NO_LIMIT = -1;
    static final int[] LIMITS = {NOTHING, 50, USUAL, 1000, NO_LIMIT};
    private static final long MB = 1_000_000, DAY_MS = 24 * 3600_000L, OLD_MS = 180 * DAY_MS;
    /** It's not worth the last space on a phone */
    private static final long LEAVE_FREE = 150 * MB;
    /** How much a small file really takes */
    private static final int PIECE = 4096;
    private static final short COMMENT = (short) 0xFFFE;
    private static final String DETAILS = ".json", PICTURE = ".jpg", NEW = ".new";

    private static final ExecutorService CLEANER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cleaner");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Since the last look at how much there is */
    private static long written = Long.MAX_VALUE / 2, writtenPhone = Long.MAX_VALUE / 2;
    /** Big previews of the videos on the phone: Android itself only keeps small ones. Whoever limits the ones above doesn't mean these */
    private static final long PHONE_MB = 150;
    /** Before what's noted in a picture: it's made for the wide view, too. Those without it are from before there was one */
    private static final char SHARP = 1;

    private Kept() { }

    private static File all(Context context) {
        return new File(context.getCacheDir(), "network");
    }

    /** Origin: that of the server, see Contract. Key: which video, and of which size and time */
    private static File file(Context context, String origin, String key, String kind) {
        return new File(new File(all(context), origin.replaceAll("[^0-9a-z]", "")), hash(key) + kind);
    }

    private static String hash(String key) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int n = 0; n < 16; n++) b.append(String.format(Locale.ROOT, "%02x", h[n]));
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Not on the main thread

    @Nullable
    static Facts facts(Context context, String origin, String key) {
        byte[] b = read(file(context, origin, key, DETAILS));
        return b == null ? null : Facts.loadOrNull(new String(b, StandardCharsets.UTF_8));
    }

    static void facts(Context context, String origin, String key, Facts facts) {
        if (!facts.notNow) write(context, file(context, origin, key, DETAILS), facts.save().getBytes(StandardCharsets.UTF_8));
    }

    static boolean hasFacts(Context context, String origin, String key) {
        return file(context, origin, key, DETAILS).exists();
    }

    static boolean hasPicture(Context context, String origin, String key) {
        return file(context, origin, key, PICTURE).exists();
    }

    /** What's noted in the picture that's there, without loading all of it. Null: there's none */
    @Nullable
    static Note noted(Context context, String origin, String key) {
        File f = file(context, origin, key, PICTURE);
        if (!f.exists()) return null;
        byte[] b = new byte[PIECE];
        try (InputStream in = new FileInputStream(f)) {
            int n = Math.max(0, in.read(b));
            return new Note(note(Arrays.copyOf(b, n)));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static final class Note {
        /** Too small for the wide view */
        final boolean small;
        /** See Picture */
        @Nullable final String from;

        Note(@Nullable String note) {
            small = note == null || note.isEmpty() || note.charAt(0) != SHARP;
            from = small ? note : note.substring(1);
        }
    }

    static void forgetFacts(Context context, String origin, String key) {
        File f = file(context, origin, key, DETAILS);
        if (f.exists() && !f.delete()) Log.d("Kinopen", "The old details stay");
    }

    static final class Picture {
        final Bitmap picture;
        /** Which picture on the server it's made from, or something else that says where it's from. Null: nobody has noted it */
        @Nullable final String from;
        /** Too small for the wide view */
        final boolean small;

        Picture(Bitmap picture, Note note) {
            this.picture = picture;
            from = note.from;
            small = note.small;
        }
    }

    /** Wide: as big as it's there. Otherwise just as big as a normal list needs it */
    @Nullable
    static Picture picture(Context context, String origin, String key, boolean wide) {
        byte[] b = read(file(context, origin, key, PICTURE));
        Bitmap p = b == null ? null : decode(b, wide ? Previews.WIDE : Previews.WIDTH, wide ? Previews.HIGH : Previews.HEIGHT);
        return p == null ? null : new Picture(p, new Note(note(b)));
    }

    /** Not smaller than that, but not much bigger either */
    @Nullable
    static Bitmap decode(byte[] picture, int width, int height) {
        BitmapFactory.Options how = new BitmapFactory.Options();
        how.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(picture, 0, picture.length, how);
        if (how.outWidth <= 0 || how.outHeight <= 0) return null;
        how.inSampleSize = 1;
        while (how.outWidth / (how.inSampleSize * 2) >= width && how.outHeight / (how.inSampleSize * 2) >= height) how.inSampleSize *= 2;
        how.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(picture, 0, picture.length, how);
    }

    static void picture(Context context, String origin, String key, Bitmap picture, String from) {
        write(context, file(context, origin, key, PICTURE), noted(jpeg(picture), SHARP + from));
    }

    private static byte[] jpeg(Bitmap picture) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        picture.compress(Bitmap.CompressFormat.JPEG, 80, b);
        return b.toByteArray();
    }

    // ---- Big ones of the videos on the phone. The key says which one, and of which size and time

    private static File ofPhone(Context context) {
        return new File(context.getCacheDir(), "phone");
    }

    private static File ofPhone(Context context, String key) {
        return new File(new File(ofPhone(context), "wide"), hash(key) + PICTURE);
    }

    @Nullable
    static Bitmap phones(Context context, String key) {
        byte[] b = read(ofPhone(context, key));
        return b == null ? null : BitmapFactory.decodeByteArray(b, 0, b.length);
    }

    static void phones(Context context, String key, Bitmap picture) {
        byte[] b = jpeg(picture);
        if (!write(ofPhone(context, key), b)) return;
        synchronized (Kept.class) {
            writtenPhone += b.length + PIECE;
            if (writtenPhone < 5 * MB) return;
            writtenPhone = 0;
        }
        CLEANER.execute(() -> trim(ofPhone(context), PHONE_MB * MB, System.currentTimeMillis()));
    }

    /** With a note inside. JPEG has a place for that, right after its first two bytes */
    static byte[] noted(byte[] jpeg, String note) {
        byte[] n = note.getBytes(StandardCharsets.UTF_8);
        // It has two bytes for the length, and they count, too
        if (n.length > 0xFFFD || jpeg.length < 2) return jpeg;
        ByteBuffer b = ByteBuffer.allocate(jpeg.length + n.length + 4);
        b.put(jpeg, 0, 2).putShort(COMMENT).putShort((short) (n.length + 2)).put(n).put(jpeg, 2, jpeg.length - 2);
        return b.array();
    }

    @Nullable
    static String note(byte[] jpeg) {
        ByteBuffer b = ByteBuffer.wrap(jpeg);
        if (jpeg.length < 6 || b.getShort(2) != COMMENT) return null;
        int length = (b.getShort(4) & 0xFFFF) - 2;
        return length < 0 || length > jpeg.length - 6 ? null : new String(jpeg, 6, length, StandardCharsets.UTF_8);
    }

    @Nullable
    private static byte[] read(File f) {
        if (!f.exists()) return null;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[PIECE];
            for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            // Somebody has looked at it. Not each time: a day is good enough
            long now = System.currentTimeMillis();
            if (now - f.lastModified() > DAY_MS && !f.setLastModified(now)) Log.d("Kinopen", "It stays as old as it is");
            return all.toByteArray();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void write(Context context, File f, byte[] what) {
        int limit = Choices.keep(context);
        if (limit == NOTHING || !write(f, what)) return;
        synchronized (Kept.class) {
            written += what.length + PIECE;
            if (written < 5 * MB) return;
            written = 0;
        }
        CLEANER.execute(() -> trim(all(context), limit == NO_LIMIT ? Long.MAX_VALUE : limit * MB, System.currentTimeMillis()));
    }

    private static boolean write(File f, byte[] what) {
        File dir = f.getParentFile(), fresh = new File(f.getPath() + NEW);
        if (dir == null) return false;
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            if (dir.getUsableSpace() < LEAVE_FREE) return false;
            // All or nothing: the app can end in the middle of it
            try (OutputStream out = new FileOutputStream(fresh)) {
                out.write(what);
            }
            if (!fresh.renameTo(f)) throw new IOException("Can't rename");
            return true;
        } catch (IOException | RuntimeException e) {
            Log.w("Kinopen", "Not kept: " + e);
            if (fresh.exists() && !fresh.delete()) Log.w("Kinopen", "And there's a rest of it");
            return false;
        }
    }

    // ---- How much

    private static long takes(File f) {
        return (f.length() + PIECE - 1) / PIECE * PIECE;
    }

    private static List<File> files(File all) {
        List<File> found = new ArrayList<>();
        File[] servers = all.listFiles();
        if (servers != null) for (File s : servers) {
            File[] in = s.listFiles();
            if (in == null) continue;
            for (File f : in) found.add(f);
            // Empty ones go, the others can't be deleted
            if (in.length == 0 && s.delete()) Log.d("Kinopen", "Nothing left of one server");
        }
        return found;
    }

    interface Size {
        void is(long bytes);
    }

    /** On the main thread, as is the answer */
    static void size(Context app, Size then) {
        CLEANER.execute(() -> {
            long sum = 0;
            for (File f : files(all(app))) sum += takes(f);
            long is = sum;
            MAIN.post(() -> then.is(is));
        });
    }

    /** There's another limit */
    static void changed(Context app, Runnable then) {
        int limit = Choices.keep(app);
        CLEANER.execute(() -> {
            trim(all(app), limit == NO_LIMIT ? Long.MAX_VALUE : limit * MB, System.currentTimeMillis());
            MAIN.post(then);
        });
    }

    /** What's too old, and then the oldest ones until it fits, with some space for new ones */
    static void trim(File all, long most, long now) {
        List<File> files = files(all);
        // Can change while they're sorted, so it's asked once
        List<long[]> order = new ArrayList<>();
        long sum = 0;
        for (int n = 0; n < files.size(); n++) {
            order.add(new long[]{files.get(n).lastModified(), n});
            sum += takes(files.get(n));
        }
        order.sort((a, b) -> Long.compare(a[0], b[0]));
        boolean tooMuch = sum > most;
        for (long[] o : order) {
            if (now - o[0] <= OLD_MS && !(tooMuch && sum > 0 && sum > most / 10 * 9)) break;
            File f = files.get((int) o[1]);
            long takes = takes(f);
            if (f.delete()) sum -= takes;
        }
    }

    static void clear(Context app, Runnable then) {
        CLEANER.execute(() -> {
            for (File f : files(all(app))) if (!f.delete()) Log.w("Kinopen", "One stays");
            // Now the folders are empty, too
            files(all(app));
            MAIN.post(then);
        });
    }
}
