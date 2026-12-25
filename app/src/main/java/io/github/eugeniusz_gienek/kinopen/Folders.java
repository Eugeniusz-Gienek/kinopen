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
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.File;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * What's in a folder. It's read when somebody opens it, not before, and remembered until the app ends or the list is
 * pulled down. From the folder itself: Android has an index of all videos, too, but it can miss some for a long time (those
 * copied from a computer with adb, for example).
 */
final class Folders {
    static final int BY_NAME = 0, NEWEST = 1, BIGGEST = 2, MOST_DETAIL = 3;
    private static final Set<String> VIDEO = new HashSet<>(Arrays.asList(
            "mp4", "m4v", "mkv", "webm", "mov", "avi", "divx", "ts", "m2ts", "mts", "mpg", "mpeg", "vob", "3gp", "3g2", "flv", "f4v",
            "wmv", "asf", "ogv", "ogm", "qt", "mk3d"));
    /** Only in playlists: Kinopen isn't there for these alone */
    private static final Set<String> SOUND = new HashSet<>(Arrays.asList(
            "mp3", "m4a", "m4b", "aac", "flac", "ogg", "oga", "opus", "wav", "mka", "ac3", "eac3", "dts", "amr", "mp2", "weba"));
    private static final Set<String> LIST = new HashSet<>(Arrays.asList("m3u", "m3u8"));

    private Folders() { }

    static final class Item {
        final File file;
        final String name;
        final boolean folder;
        /** A playlist */
        final boolean list;
        /** Of a file, the time in seconds */
        final long size, changed;

        private Item(File file, String name, boolean folder, boolean list, long size, long changed) {
            this.file = file;
            this.name = name;
            this.folder = folder;
            this.list = list;
            this.size = size;
            this.changed = changed;
        }

        static Item video(File file, long size, long changed) {
            return new Item(file, file.getName(), false, false, size, changed);
        }

        static Item folder(File file, String name) {
            return new Item(file, name, true, false, 0, 0);
        }

        static Item list(File file, long size, long changed) {
            return new Item(file, file.getName(), false, true, size, changed);
        }

        boolean video() {
            return !folder && !list;
        }

        /** Another one when the content has changed */
        String key() {
            return file.getPath() + "|" + size + "|" + changed;
        }

        Uri uri() {
            return Uri.fromFile(file);
        }
    }

    // ---- The phone's own storage, and cards

    static List<File> roots(Context context) {
        List<File> all = new ArrayList<>();
        for (File f : context.getExternalFilesDirs(null)) {
            // Kinopen's own folder there: .../Android/data/...
            int at = f == null ? -1 : f.getPath().indexOf("/Android/data/");
            if (at > 0) all.add(new File(f.getPath().substring(0, at)));
        }
        if (all.isEmpty()) all.add(Environment.getExternalStorageDirectory());
        return all;
    }

    static boolean isRoot(Context context, File folder) {
        return roots(context).contains(folder);
    }

    static String name(Context context, File folder) {
        if (!isRoot(context, folder)) return folder.getName();
        StorageManager storage = context.getSystemService(StorageManager.class);
        StorageVolume v = storage == null ? null : storage.getStorageVolume(folder);
        String name = v == null ? null : v.getDescription(context);
        return name == null || name.isEmpty() ? folder.getName() : name;
    }

    // ---- What's in it

    private static final Map<String, List<Item>> OPENED = new ConcurrentHashMap<>();

    /** Null: it hasn't been opened yet */
    @Nullable
    static List<Item> remembered(@Nullable File folder) {
        return OPENED.get(key(folder));
    }

    private static String key(@Nullable File folder) {
        return folder == null ? "" : folder.getPath();
    }

    static void forgetAll() {
        OPENED.clear();
        Inside.KNOWN.clear();
    }

    /** Not on the main thread. Without a folder: the storages to choose from */
    static List<Item> read(Context context, @Nullable File folder) {
        List<Item> all = new ArrayList<>();
        if (folder == null) for (File root : roots(context)) all.add(Item.folder(root, name(context, root)));
        else all = within(folder, isRoot(context, folder));
        announce(context, all);
        for (Item i : all) if (i.folder) Inside.KNOWN.remove(i.file.getPath());
        OPENED.put(key(folder), all);
        return all;
    }

    /** The videos and folders right in there */
    static List<Item> within(File folder, boolean root) {
        List<Item> all = new ArrayList<>();
        File[] files = folder.listFiles();
        if (files != null) for (File f : files) {
            String name = f.getName();
            if (hidden(name, root)) continue;
            if (isVideo(name)) {
                if (f.isFile()) all.add(Item.video(f, f.length(), f.lastModified() / 1000));
            } else if (isList(name)) {
                // Android only shows them to those who may hear the phone's music
                if (f.isFile()) all.add(Item.list(f, f.length(), f.lastModified() / 1000));
            } else if (f.isDirectory()) all.add(Item.folder(f, name));
        }
        return all;
    }

    /** The apps' own folders on top of that: they're not for others to look into */
    private static boolean hidden(String name, boolean root) {
        return name.startsWith(".") || (root && name.equals("Android"));
    }

    /**
     * Since Android 11 a file can only be opened when Android's index has it. It isn't always there yet: a word from us, and
     * it is. That's quick, and only for the ones that are missing
     */
    static void announce(Context context, List<Item> items) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        List<String> paths = new ArrayList<>();
        for (Item i : items) if (i.video() && !i.file.canRead()) paths.add(i.file.getPath());
        if (paths.isEmpty()) return;
        CountDownLatch done = new CountDownLatch(paths.size());
        MediaScannerConnection.scanFile(context, paths.toArray(new String[0]), null, (path, uri) -> done.countDown());
        try {
            // One after the other, a few hundredths of a second for each. Those that take longer can't be opened yet
            boolean all = done.await(2000 + 100L * paths.size(), TimeUnit.MILLISECONDS);
            if (!all) Log.w("Kinopen", "Android is slow to take note of " + done.getCount() + " videos");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- What's in the folders on the page, for a line below their names

    static final class Inside {
        private static final Map<String, Inside> KNOWN = new ConcurrentHashMap<>();
        private static final ExecutorService LOOKERS = Later.pool("inside", 1);
        private static final Handler MAIN = new Handler(Looper.getMainLooper());

        final int videos, folders;

        Inside(int videos, int folders) {
            this.videos = videos;
            this.folders = folders;
        }
    }

    interface Then {
        void ready(Inside inside);
    }

    /** Right there if it's known, and otherwise a moment later. Only names are read, and only for what's on the screen */
    static void inside(Context context, File folder, Then then) {
        Inside known = Inside.KNOWN.get(folder.getPath());
        if (known != null) {
            then.ready(known);
            return;
        }
        Context app = context.getApplicationContext();
        Inside.LOOKERS.execute(() -> {
            Inside found = Inside.KNOWN.get(folder.getPath());
            if (found == null) {
                int videos = 0, folders = 0;
                boolean root = isRoot(app, folder);
                File[] files = folder.listFiles();
                if (files != null) for (File f : files) {
                    if (hidden(f.getName(), root)) continue;
                    if (isVideo(f.getName())) videos++;
                    else if (f.isDirectory()) folders++;
                }
                found = new Inside(videos, folders);
                Inside.KNOWN.put(folder.getPath(), found);
            }
            Inside i = found;
            Inside.MAIN.post(() -> then.ready(i));
        });
    }

    static boolean isVideo(String name) {
        return ends(name, VIDEO);
    }

    static boolean isSound(String name) {
        return ends(name, SOUND);
    }

    static boolean isList(String name) {
        return ends(name, LIST);
    }

    private static boolean ends(String name, Set<String> with) {
        int dot = name.lastIndexOf('.');
        return dot > 0 && with.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    // ---- In which order

    /** Folders and playlists first, always by name */
    static Comparator<Item> order(int by) {
        Comparator<Item> name = (a, b) -> compare(a.name, b.name);
        Comparator<Item> videos = by == NEWEST ? Comparator.comparingLong((Item i) -> i.changed).reversed().thenComparing(name)
                : by == BIGGEST ? Comparator.comparingLong((Item i) -> i.size).reversed().thenComparing(name)
                : by == MOST_DETAIL ? Comparator.comparingInt(Folders::pixels).reversed().thenComparing(name) : name;
        return (a, b) -> a.video() != b.video() ? (a.video() ? 1 : -1) : a.video() ? videos.compare(a, b) : name.compare(a, b);
    }

    private static int pixels(Item i) {
        Facts f = Facts.known(i.key());
        return f == null ? 0 : f.pixels;
    }

    /** The letter without what's on, under or through it. Only for Latin ones: in other scripts those are other letters */
    static char plain(char c) {
        if (c < 128) return c;
        switch (c) {
            // Unicode doesn't take these apart
            case 'ł': return 'l';
            case 'Ł': return 'L';
            case 'đ': return 'd';
            case 'Đ': return 'D';
            case 'ø': return 'o';
            case 'Ø': return 'O';
            case 'ß': return 's';
            case 'æ': return 'a';
            case 'Æ': return 'A';
            case 'ı': return 'i';
            default:
        }
        if (Character.UnicodeScript.of(c) != Character.UnicodeScript.LATIN) return c;
        return Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
    }

    /** As people sort: "Part 2" comes before "Part 10", and "Łzy" is with the L */
    static int compare(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (digit(x) && digit(y)) {
                int from = i, to = j;
                while (i < a.length() && digit(a.charAt(i))) i++;
                while (j < b.length() && digit(b.charAt(j))) j++;
                while (from < i - 1 && a.charAt(from) == '0') from++;
                while (to < j - 1 && b.charAt(to) == '0') to++;
                int longer = Integer.compare(i - from, j - to);
                int c = longer != 0 ? longer : a.substring(from, i).compareTo(b.substring(to, j));
                if (c != 0) return c;
                continue;
            }
            int c = Character.compare(Character.toLowerCase(plain(x)), Character.toLowerCase(plain(y)));
            if (c != 0) return c;
            i++;
            j++;
        }
        int rest = Integer.compare(a.length() - i, b.length() - j);
        return rest != 0 ? rest : a.compareTo(b);
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }
}
