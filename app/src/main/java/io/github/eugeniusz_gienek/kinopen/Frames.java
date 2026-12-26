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

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.TreeSet;

/**
 * Which pictures there are around the one on the screen, and when exactly each of them is due. The decoders are told that
 * time with each piece they get, in whatever order they need them. So as soon as one is on the screen, all those before it
 * are known, back to the last full picture the decoder began with.
 *
 * In µs from the beginning of the video. The decoders themselves count through over a whole queue: "offset" is where the
 * video begins there.
 */
final class Frames {
    static final Frames INSTANCE = new Frames();
    static final long NONE = Long.MIN_VALUE;
    private static final int KEPT = 2000, VIDEOS = 5;
    /** Some decoders round the time a little */
    static final long SAME_US = 500;

    private static final class Run {
        final long offset;
        final TreeSet<Long> times = new TreeSet<>();
        /** Those that the decoder has got and never gives back */
        final TreeSet<Long> gone = new TreeSet<>();
        boolean ended;

        Run(long offset) {
            this.offset = offset;
        }
    }

    /** The one that's read now, which can be the next one of a queue already, and the one that's on the screen */
    private Run read = new Run(0), seen = read;
    /** The last ones. If they're short, some can be read before anything of them is on the screen */
    private final ArrayDeque<Run> runs = new ArrayDeque<>();
    private long shown = NONE, begun = NONE, shownFrom = NONE;
    /** When the decoder has last got something, or given it back */
    private long busyMs;
    @Nullable private Runnable news;
    private final Handler main = new Handler(Looper.getMainLooper());

    Frames() { }

    // ---- From the player's own thread

    /** Another video, or the same one once more */
    synchronized void stream(long offset) {
        read = new Run(offset);
        runs.addFirst(read);
        if (runs.size() > VIDEOS) runs.removeLast();
    }

    /** Somewhere else in the video. Full: the decoder starts again with a full picture */
    synchronized void restart(long at, long offset, boolean full) {
        begun = at - offset;
        if (!full) return;
        read.times.clear();
        read.ended = false;
    }

    /** The decoder gets the one for this time */
    synchronized void comes(long at, long offset) {
        busyMs = SystemClock.elapsedRealtime();
        if (offset != read.offset || read.gone.contains(at - offset)) return;
        read.times.add(at - offset);
        if (read.times.size() > KEPT) read.times.pollFirst();
    }

    /** There are no more after those */
    synchronized void end() {
        read.ended = true;
    }

    /** That one is on the screen now. Its time is counted from the beginning of the video already */
    synchronized void shows(long time, long offset) {
        for (Run r : runs)
            if (r.offset == offset) {
                seen = r;
                break;
            }
        // That one was read to its end, or there would be no next one
        if (seen != read) seen.ended = true;
        shown = time;
        shownFrom = begun;
        busyMs = SystemClock.elapsedRealtime();
        if (news != null) main.post(news);
    }

    // ---- And for the steps

    /** Then: on the main thread, for each picture from now on */
    synchronized void listen(@Nullable Runnable then) {
        if (news != null) main.removeCallbacks(news);
        news = then;
    }

    /** The one that's on the screen, or NONE */
    synchronized long shown() {
        return shown;
    }

    /** Where in the video the player was sent to when it showed that one */
    synchronized long shownFrom() {
        return shownFrom;
    }

    /** For how long the decoder has neither got anything nor given anything back */
    synchronized long idleMs() {
        return SystemClock.elapsedRealtime() - busyMs;
    }

    synchronized boolean isLast(long time) {
        return seen.ended && seen.times.higher(time + SAME_US) == null;
    }

    /** The next one that's known, or NONE. There can be others before it that the decoder hasn't got yet */
    synchronized long after(long time) {
        Long t = seen.times.higher(time + SAME_US);
        return t == null ? NONE : t;
    }

    /** How many there are from this one up to the other, without that one */
    synchronized int count(long from, long to) {
        return from < to ? seen.times.subSet(from - SAME_US, to - SAME_US).size() : 0;
    }

    /** The decoder doesn't give them back, so nobody can go there */
    synchronized void forget(long from, long to) {
        java.util.Set<Long> these = seen.times.subSet(from - SAME_US, to - SAME_US);
        seen.gone.addAll(these);
        these.clear();
    }

    /** That many before it, or as far back as they're known. The last one of them is the one to go to */
    synchronized long[] before(long time, int most) {
        long[] all = new long[Math.min(most, seen.times.size())];
        int n = 0;
        for (Long t = seen.times.lower(time - SAME_US); t != null && n < all.length; t = seen.times.lower(t)) all[n++] = t;
        return java.util.Arrays.copyOf(all, n);
    }
}
