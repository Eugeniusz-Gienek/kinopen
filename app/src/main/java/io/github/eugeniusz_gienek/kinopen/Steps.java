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

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.ScrubbingModeParameters;

/**
 * One picture on or back at a time, while the video is paused. Each tap counts, however quick they come: what can't be done
 * at once is done as soon as the picture before is on the screen.
 *
 * The player shows the first picture that's due at or after the place it's sent to. So the next one is the first one after
 * this one, whatever the frame rate, also if it changes. The way back needs the exact time of the one before (see Frames).
 * If that isn't known, because this is the one the decoder began with, a look back finds it.
 *
 * On the main thread.
 */
@OptIn(markerClass = UnstableApi.class)
final class Steps {
    interface Told {
        /** There's another picture on the screen */
        void moved();

        /** It doesn't go any further. Last: at the end of the video, and not at its beginning */
        void end(boolean last);
    }

    private static final long LOOK_MS = 1500;
    private static final int TRIES = 3, FURTHER = 12;
    private static final long USUAL_GAP_US = 40_000, ENOUGH_MS = 500;

    private enum Way { ON, BACK, LOOK_BACK, STAY }

    private final ExoPlayer player;
    private final Told told;
    private final Frames frames = Frames.INSTANCE;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable came = this::came, check = this::check;

    private boolean active, busy;
    /** What's still to do. Below 0: back */
    private int left;
    /** The one on the way there now: which picture it started from, where the player was sent to, and how many steps that is */
    private Way way;
    private long from, goal, toMs, sentMs, gapUs, since;
    private int counts, tries, further;
    /** The one that hasn't come although it should have. The second time it's believed */
    private long missed = Frames.NONE;
    private boolean scrubs;

    Steps(ExoPlayer player, Told told) {
        this.player = player;
        this.told = told;
        // Without a clean decoder some of them get lost, or it stands still. And the rest would then start all over with each step
        player.setScrubbingModeParameters(ScrubbingModeParameters.DEFAULT.buildUpon().setAllowSkippingMediaCodecFlush(false).setUseDecodeOnlyFlag(false).build());
    }

    boolean active() {
        return active;
    }

    int left() {
        return left;
    }

    boolean sentTo(long ms) {
        return active && busy && ms == sentMs;
    }

    /** For how long somebody has waited for the next picture */
    long waitsMs() {
        return busy ? SystemClock.elapsedRealtime() - since : 0;
    }

    void step(int by) {
        if (player.getCurrentMediaItem() == null || player.getPlaybackState() == Player.STATE_IDLE || frames.shown() == Frames.NONE) return;
        if (!active) {
            // At the end of a video it would go on playing from there otherwise
            player.pause();
            active = Now.INSTANCE.quiet = true;
            // The next one of the queue has nothing to do with it: the decoder should stay with this one
            player.setPauseAtEndOfMediaItems(true);
            frames.listen(came);
        }
        left += by;
        go();
    }

    /** It's played again, or somebody goes somewhere else */
    void leave() {
        if (!active) return;
        active = busy = Now.INSTANCE.quiet = false;
        left = 0;
        main.removeCallbacks(check);
        frames.listen(null);
        scrub(false);
        player.setPauseAtEndOfMediaItems(false);
    }

    /** The sound isn't needed then, and the decoder goes on from where it is if it can */
    private void scrub(boolean on) {
        if (on == scrubs) return;
        scrubs = on;
        player.setScrubbingModeEnabled(on);
    }

    /** The player has run out of pictures. Not for the queue: it's only that there was none after the last one */
    void ended() {
        if (!busy || way == Way.STAY) return;
        left = 0;
        // It's still on the screen, but the player isn't there anymore
        send(Way.STAY, from / 1000);
    }

    private void go() {
        if (busy || !active) return;
        if (left == 0) {
            told.moved();
            return;
        }
        from = frames.shown();
        further = 0;
        if (left > 0) {
            if (frames.isLast(from)) stop(true);
            else {
                counts = 1;
                send(Way.ON, from / 1000 + 1);
            }
            return;
        }
        long[] before = frames.before(from, -left);
        counts = before.length;
        if (counts > 0) {
            goal = before[counts - 1];
            send(Way.BACK, goal / 1000);
        } else if (player.getCurrentPosition() == 0) stop(false);
        else {
            counts = 1;
            gapUs = gap() * 3 / 2;
            send(Way.LOOK_BACK, Math.max(0, from - gapUs) / 1000);
        }
    }

    private long gap() {
        long next = frames.after(from);
        Format f = player.getVideoFormat();
        return next != Frames.NONE && next - from < C.MICROS_PER_SECOND ? next - from
                : f != null && f.frameRate > 0 ? (long) (C.MICROS_PER_SECOND / f.frameRate) : USUAL_GAP_US;
    }

    private void stop(boolean last) {
        left = 0;
        told.moved();
        told.end(last);
    }

    private void send(Way how, long ms) {
        way = how;
        busy = true;
        tries = 0;
        since = SystemClock.elapsedRealtime();
        scrub(true);
        sendTo(ms);
    }

    private void sendTo(long ms) {
        toMs = ms;
        // To where it is already it wouldn't go at all
        sentMs = ms != player.getCurrentPosition() ? ms : way == Way.ON || ms == 0 ? ms + 1 : ms - 1;
        player.seekTo(sentMs);
        main.removeCallbacks(check);
        main.postDelayed(check, LOOK_MS);
    }

    /** One that doesn't come at all. While it's loading there's a reason for it */
    private void check() {
        if (!busy) return;
        boolean loads = player.getPlaybackState() == Player.STATE_BUFFERING && player.isLoading() && player.getBufferedPosition() < sentMs + ENOUGH_MS;
        if (loads || frames.idleMs() < LOOK_MS) {
            told.moved();
            main.postDelayed(check, LOOK_MS);
        } else if (++tries > TRIES || player.getPlayerError() != null) {
            busy = false;
            left = 0;
            told.moved();
        } else {
            // It waits for the picture before it goes anywhere else, unless it's told that it needn't
            scrub(false);
            sendTo(toMs);
        }
    }

    /** Whether one before that should have come. Some decoders lose one, so it's asked for once more, from the start */
    private boolean lost(long now) {
        long should = way == Way.ON ? frames.after(from) : way == Way.BACK ? goal : Frames.NONE;
        if (should == Frames.NONE || now < should + Frames.SAME_US) return false;
        if (should == missed) {
            frames.forget(should, now);
            return false;
        }
        missed = should;
        scrub(false);
        sendTo(Math.max(should / 1000, way == Way.ON ? from / 1000 + 1 : 0));
        return true;
    }

    /** There's a picture on the screen */
    private void came() {
        if (!active) return;
        // Maybe it was still on its way, from before that
        if (!busy || Math.abs(frames.shownFrom() - sentMs * 1000) >= 1000) {
            told.moved();
            return;
        }
        long now = frames.shown();
        if (lost(now)) return;
        busy = false;
        main.removeCallbacks(check);
        switch (way) {
            case ON:
                if (now <= from) {
                    stop(true);
                    return;
                }
                left--;
                break;
            case BACK:
                left += Math.abs(now - goal) < Frames.SAME_US ? counts : Math.min(-left, frames.count(now, from));
                break;
            case LOOK_BACK:
                if (now >= from) {
                    if (sentMs == 0) stop(false);
                    else {
                        // A longer gap than usual
                        gapUs *= 2;
                        send(Way.LOOK_BACK, Math.max(0, from - gapUs) / 1000);
                    }
                    return;
                }
                // It may have gone past some of them. Now they're known
                long[] before = frames.before(from, 1);
                if (before.length > 0 && before[0] > now && further++ < FURTHER) {
                    send(Way.LOOK_BACK, before[0] / 1000);
                    return;
                }
                left++;
                break;
            case STAY:
                told.moved();
                told.end(true);
                return;
        }
        // The next one goes off first: whoever holds the button waits for nothing else
        if (left != 0) go();
        told.moved();
    }
}
