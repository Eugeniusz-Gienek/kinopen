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

import android.app.PendingIntent;
import android.content.Intent;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.MediaNotification;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Plays the video, also while its screen isn't there: picture in picture, the lock screen, headphone and Bluetooth
 * buttons. Notes where each video was left.
 */
@OptIn(markerClass = UnstableApi.class)
public class PlayerService extends MediaSessionService {
    private static final long NOTE_EVERY_MS = 5000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Renderers renderers;
    private ExoPlayer player;
    private MediaSession session;
    /** For what a controller can't ask for. The player's screen runs in the same process */
    @Nullable private static PlayerService running;

    /** While the position is dragged: quick pictures on the way, the exact one at the end */
    static void scrubbing(boolean on) {
        if (running == null) return;
        running.steps.leave();
        running.player.setScrubbingModeEnabled(on);
    }

    // ---- One picture at a time (see Steps)

    private Steps steps;
    /** The player's screen, if there is one */
    @Nullable private static Steps.Told steppedOn;

    static void step(int by) {
        if (running != null) running.steps.step(by);
    }

    /** On: whoever wants to know. Off: only if nobody else has come since */
    static void onSteps(Steps.Told who, boolean on) {
        if (on) steppedOn = who;
        else if (steppedOn == who) steppedOn = null;
    }

    @Nullable
    static Steps steps() {
        return running == null ? null : running.steps;
    }

    private static final Steps.Told TELL = new Steps.Told() {
        @Override
        public void moved() {
            if (steppedOn != null) steppedOn.moved();
        }

        @Override
        public void end(boolean last) {
            if (steppedOn != null) steppedOn.end(last);
        }
    };

    /** Its screen is in front */
    static volatile boolean watched;
    /** Also in the small window, and behind a locked screen */
    private static volatile boolean plays;

    /** The connection is needed for a video now, so everything else has to wait */
    static boolean busy() {
        return watched || plays;
    }

    /** Also when nobody sees it */
    static boolean playing() {
        return plays;
    }

    /** For so long after a video was closed the system may still say "stop", and mean that one */
    static final long LEFTOVERS_MS = 10_000;
    private static long closed = -LEFTOVERS_MS;

    /** Paused, and its screen is gone: after that long the phone's decoder and its memory are for others. Not at once, for a quick way back */
    static long letGoMs = 60_000;
    /** Nobody sees the picture */
    private boolean away;
    private final Runnable rest = () -> picture(false);

    /** The player's screen came, or it's gone. The small window counts as one, too */
    static void onScreen(boolean on) {
        if (running == null) return;
        running.away = !on;
        if (!on) {
            running.steps.leave();
            running.leaves();
        }
        running.main.removeCallbacks(running.rest);
        if (on) {
            running.picture(true);
            running.comesBack();
        } else if (!running.player.isPlaying()) running.main.postDelayed(running.rest, letGoMs);
    }

    /** The picture that was on the screen, in the video's own time, and where the player was then */
    private long leftShowing = Frames.NONE, leftAt;
    @Nullable private MediaItem left;

    private void leaves() {
        left = player.getCurrentMediaItem();
        leftAt = player.getCurrentPosition();
        leftShowing = player.getPlayWhenReady() || player.getPlaybackState() == Player.STATE_ENDED ? Frames.NONE : Frames.INSTANCE.shown();
        // On a phone that can't keep up, the picture is far behind the sound. Then the place matters more than the picture
        if (leftShowing != Frames.NONE && Frames.INSTANCE.count(leftShowing, leftAt * 1000) > 2) leftShowing = Frames.NONE;
    }

    /**
     * On a new screen the decoder can only show the picture after the one that was there. Whoever has looked for a certain
     * one wants that one back
     */
    private void comesBack() {
        long ms = leftShowing / 1000;
        boolean same = leftShowing != Frames.NONE && !player.getPlayWhenReady() && player.getCurrentPosition() == leftAt && Objects.equals(left, player.getCurrentMediaItem());
        leftShowing = Frames.NONE;
        left = null;
        if (!same) return;
        // To where it is already it wouldn't go at all
        if (ms == leftAt) player.seekTo(ms + 1);
        player.seekTo(ms);
    }

    /** Without it only the sound is left. The place stays the same */
    private void picture(boolean on) {
        TrackSelectionParameters now = player.getTrackSelectionParameters();
        if (now.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) != on) return;
        player.setTrackSelectionParameters(now.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on).build());
    }

    /** That's it with this video */
    static void close() {
        if (running == null) return;
        closed = SystemClock.elapsedRealtime();
        running.note();
        running.player.stop();
        Queue.of(running).stopped();
        running.player.clearMediaItems();
    }

    // ---- The queue (see there). Right here and at once: the way through the session takes a moment, and changes could overtake it

    private static final String FILE = "file", QUEUED = "queued";
    /** That many in a row that can't even be opened: it's the server, or the storage */
    private static final int ENOUGH = 3;

    static MediaItem item(Entry e, boolean queued) {
        Bundle more = new Bundle();
        more.putString(FILE, e.name);
        more.putBoolean(QUEUED, queued);
        // Music says itself what it is. For the rest the name has to do
        String title = e.title == null && e.isSound() ? null : e.shown();
        return new MediaItem.Builder().setMediaId(e.uri.toString()).setUri(e.uri)
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(title).setExtras(more).build())
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(e.uri).build()).build();
    }

    private static List<MediaItem> items(List<Entry> of) {
        List<MediaItem> all = new ArrayList<>();
        for (Entry e : of) all.add(item(e, true));
        return all;
    }

    /** What the file is called, whatever its title is */
    static String fileName(MediaItem item) {
        Bundle more = item.mediaMetadata.extras;
        String name = more == null ? null : more.getString(FILE);
        return name != null ? name : item.mediaMetadata.title == null ? "" : item.mediaMetadata.title.toString();
    }

    private static boolean isQueued(MediaItem item) {
        return item.mediaMetadata.extras != null && item.mediaMetadata.extras.getBoolean(QUEUED);
    }

    /** The whole queue, from where it was left. False: there's no player yet */
    static boolean playQueue(boolean go) {
        if (running == null) return false;
        Queue q = Queue.of(running);
        running.note();
        running.failedInARow = 0;
        q.started();
        running.player.setRepeatMode(q.repeats() ? Player.REPEAT_MODE_ALL : Player.REPEAT_MODE_OFF);
        running.player.setMediaItems(items(q.all()), q.at(), q.position());
        running.player.prepare();
        if (go) running.player.play();
        return true;
    }

    /** One video by itself. Also right here: through the session it could come in after the screen was closed, and play on without one */
    static boolean playOne(Uri uri, String name, long at, boolean go) {
        if (running == null) return false;
        running.failedInARow = 0;
        running.player.setMediaItem(new MediaItem.Builder().setMediaId(uri.toString()).setUri(uri)
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(name).build())
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(uri).build()).build(), at);
        running.player.prepare();
        if (go) running.player.play();
        return true;
    }

    /** One video by itself comes now */
    static void leaveQueue() {
        if (running == null) return;
        running.note();
        Queue.of(running).stopped();
        running.player.setRepeatMode(Player.REPEAT_MODE_OFF);
    }

    /** The video that's playing now if it isn't one of the queue, and could be */
    @Nullable
    static Entry alone() {
        MediaItem i = running == null || running.player.getPlaybackState() == Player.STATE_IDLE ? null : running.player.getCurrentMediaItem();
        Uri uri = i == null || i.localConfiguration == null ? null : i.localConfiguration.uri;
        if (uri == null || Contract.isLink(uri) || Queue.of(running).playing()) return null;
        return new Entry(uri, fileName(i), null, Math.max(0, running.player.getDuration()));
    }

    /** Whatever plays now goes on, as a part of the queue */
    static boolean surround(List<Entry> before, List<Entry> after, boolean repeat) {
        if (running == null) return false;
        running.player.addMediaItems(items(after));
        running.player.addMediaItems(0, items(before));
        repeat(repeat);
        return true;
    }

    static void insert(int at, List<Entry> these) {
        if (running == null) return;
        boolean ended = running.player.getPlaybackState() == Player.STATE_ENDED;
        running.player.addMediaItems(at, items(these));
        // It was over, and now there's more
        if (ended) running.player.seekTo(at, 0);
    }

    /** The answer is where it is after that */
    static int drop(int at) {
        if (running == null) return 0;
        running.player.removeMediaItem(at);
        return Math.max(0, running.player.getCurrentMediaItemIndex());
    }

    static void shift(int from, int to) {
        if (running != null) running.player.moveMediaItem(from, to);
    }

    static void replace(int from, List<Entry> with) {
        if (running != null) running.player.replaceMediaItems(from, running.player.getMediaItemCount(), items(with));
    }

    static void repeat(boolean on) {
        if (running != null) running.player.setRepeatMode(on ? Player.REPEAT_MODE_ALL : Player.REPEAT_MODE_OFF);
    }

    static void onlyThis() {
        if (running == null) return;
        int at = running.player.getCurrentMediaItemIndex(), all = running.player.getMediaItemCount();
        if (at + 1 < all) running.player.removeMediaItems(at + 1, all);
        if (at > 0) running.player.removeMediaItems(0, at);
        running.player.setRepeatMode(Player.REPEAT_MODE_OFF);
    }

    /** What the player itself has, in its order. For tests, and to be sure */
    static List<String> names() {
        List<String> all = new ArrayList<>();
        if (running != null) for (int n = 0; n < running.player.getMediaItemCount(); n++) all.add(fileName(running.player.getMediaItemAt(n)));
        return all;
    }

    static int index() {
        return running == null ? -1 : running.player.getCurrentMediaItemIndex();
    }

    static void goTo(int at) {
        if (running == null || at < 0 || at >= running.player.getMediaItemCount()) return;
        running.failedInARow = 0;
        running.player.seekTo(at, 0);
        if (running.player.getPlaybackState() == Player.STATE_IDLE) running.player.prepare();
        running.player.play();
    }

    private int failedInARow;
    /** The one that couldn't be played, until the screen has said it */
    @Nullable private static String skipped;

    @Nullable
    static String skipped() {
        String s = skipped;
        skipped = null;
        return s;
    }

    /** One that can't be played isn't the end of the queue */
    private boolean skip(PlaybackException e) {
        if (!Queue.of(this).playing() || !player.hasNextMediaItem()) return false;
        boolean away = e.errorCode / 1000 == PlaybackException.ERROR_CODE_IO_UNSPECIFIED / 1000;
        if (++failedInARow >= (away ? ENOUGH : player.getMediaItemCount())) return false;
        MediaItem item = player.getCurrentMediaItem();
        String name = item == null ? "" : fileName(item);
        player.seekToNextMediaItem();
        player.prepare();
        skipped = name;
        Now.INSTANCE.note("skipped " + name + ": " + e.getErrorCodeName());
        return true;
    }

    /** Kinopen's own decoder for this kind of picture instead of the phone's, or the other way round */
    static void decodeOwn(String mime, boolean on) {
        if (running == null) return;
        running.renderers.own(mime, on);
        // The same place, but everything is chosen again
        running.player.stop();
        running.player.prepare();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        player = new ExoPlayer.Builder(this, renderers = new Renderers(this))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(Reading.from(this), new Files()).setSubtitleParserFactory(Inside.PARSERS))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setSeekBackIncrementMs(PlayerActivity.JUMP_MS)
                .setSeekForwardIncrementMs(PlayerActivity.JUMP_MS)
                .build();
        steps = new Steps(player, TELL);
        player.addListener(listener);
        player.addAnalyticsListener(Now.INSTANCE);

        DefaultMediaNotificationProvider notification = new DefaultMediaNotificationProvider(this) {
            /** Music that doesn't say what it is */
            @Nullable
            @Override
            protected CharSequence getNotificationContentTitle(@NonNull MediaMetadata about) {
                CharSequence title = super.getNotificationContentTitle(about);
                return title != null || about.extras == null ? title : about.extras.getString(FILE);
            }
        };
        notification.setSmallIcon(R.drawable.ic_notification);
        setMediaNotificationProvider(notification);
        session = new MediaSession.Builder(this, new Outside(player))
                .setSessionActivity(PendingIntent.getActivity(
                        this, 0, new Intent(this, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setCallback(new Callback())
                .build();

        running = this;
        SoundDelay.refresh(this);
        AudioManager am = getSystemService(AudioManager.class);
        if (am != null) am.registerAudioDeviceCallback(outputs, main);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int id) {
        // The system says so when a notification is gone, also when it was the one of the video before, and a moment later.
        // It would hit the one that's playing now
        boolean gone = intent != null && intent.getBooleanExtra(MediaNotification.NOTIFICATION_DISMISSED_EVENT_KEY, false);
        return super.onStartCommand(gone && watched ? null : intent, flags, id);
    }

    @Nullable
    @Override
    public MediaSession onGetSession(@NonNull MediaSession.ControllerInfo controller) {
        return session;
    }

    /** Swiped away from the recent apps */
    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        note();
        pauseAllPlayersAndStopSelf();
    }

    @Override
    public void onDestroy() {
        plays = false;
        steps.leave();
        note();
        Queue.of(this).stopped();
        running = null;
        main.removeCallbacksAndMessages(null);
        AudioManager am = getSystemService(AudioManager.class);
        if (am != null) am.unregisterAudioDeviceCallback(outputs);
        session.release();
        player.release();
        super.onDestroy();
    }

    /** Headphones came or went: they may have a delay of their own */
    private final AudioDeviceCallback outputs = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
            refresh();
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            refresh();
        }

        private void refresh() {
            SoundDelay.refresh(PlayerService.this);
            // The sound moves over a moment after the news
            main.postDelayed(() -> SoundDelay.refresh(PlayerService.this), 1500);
        }
    };

    // ---- Where it was left

    private final Runnable noting = new Runnable() {
        @Override
        public void run() {
            note();
            // That one works
            failedInARow = 0;
            if (player.isPlaying()) main.postDelayed(this, NOTE_EVERY_MS);
        }
    };

    private void note() {
        MediaItem item = player.getCurrentMediaItem();
        if (item == null || item.localConfiguration == null || player.getDuration() == C.TIME_UNSET) return;
        long at = player.getPlaybackState() == Player.STATE_ENDED ? 0 : player.getCurrentPosition();
        // The queue has a place of its own, and doesn't push everything else out of the list of the last ones
        Queue.of(this).leftAt(Recent.worthKeeping(at, player.getDuration()));
        if (isQueued(item)) {
            Recent.update(this, Place.home(item.localConfiguration.uri), at, player.getDuration());
            return;
        }
        // The address from a file manager only works as long as that's open. The next time it's another one
        if (Contract.isLink(item.localConfiguration.uri)) return;
        Recent.note(this, Place.home(item.localConfiguration.uri), fileName(item), at, player.getDuration());
    }

    private final Player.Listener listener = new Player.Listener() {
        private long takenAway = -10_000;

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            plays = isPlaying;
            main.removeCallbacks(noting);
            main.removeCallbacks(rest);
            if (!isPlaying && away) main.postDelayed(rest, letGoMs);
            if (isPlaying) {
                Queue.of(PlayerService.this).goesOn();
                main.postDelayed(noting, NOTE_EVERY_MS);
            } else note();
        }

        /** Whoever plays it has found the right place, or doesn't look for one anymore. It can be the headphones, too */
        @Override
        public void onPlayWhenReadyChanged(boolean play, int reason) {
            if (play) steps.leave();
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
            steps.leave();
            if (item == null) return;
            renderers.newVideo();
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                Now.INSTANCE.nextVideo(player.getVideoFormat(), player.getAudioFormat());
                failedInARow = 0;
            } else Now.INSTANCE.newVideo();
            Queue.of(PlayerService.this).isAt(player.getCurrentMediaItemIndex());
        }

        /** The one before was played to its end, or somebody has gone on: then it begins at its start the next time */
        @Override
        public void onPositionDiscontinuity(@NonNull Player.PositionInfo old, @NonNull Player.PositionInfo now, int reason) {
            // Somebody jumps somewhere else, and doesn't want to be brought back
            if (reason == Player.DISCONTINUITY_REASON_SEEK && !steps.sentTo(now.positionMs)) steps.leave();
            if (old.mediaItemIndex == now.mediaItemIndex || old.mediaItem == null || old.mediaItem.localConfiguration == null) return;
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION || reason == Player.DISCONTINUITY_REASON_SEEK)
                Recent.update(PlayerService.this, Place.home(old.mediaItem.localConfiguration.uri), 0, 0);
        }

        /** The phone's decoder said it could, and then it couldn't: on from there with Kinopen's own */
        @Override
        public void onPlayerError(@NonNull PlaybackException e) {
            switch (e.errorCode) {
                case PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED:
                    // Another app needed it more, or Android's own part of it has started over. Not again and again, though
                    if (SystemClock.elapsedRealtime() - takenAway < 10_000) {
                        skip(e);
                        return;
                    }
                    takenAway = SystemClock.elapsedRealtime();
                    Now.INSTANCE.note("the phone took the decoder away: once more");
                    player.prepare();
                    return;
                case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
                case PlaybackException.ERROR_CODE_DECODING_FAILED:
                case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES:
                case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
                    break;
                default:
                    skip(e);
                    return;
            }
            if (!(e instanceof ExoPlaybackException) || !renderers.failed(((ExoPlaybackException) e).rendererFormat)) {
                skip(e);
                return;
            }
            Now.INSTANCE.note("trying it with Kinopen's own decoder");
            player.prepare();
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_IDLE) {
                steps.leave();
                Now.INSTANCE.note("stopped");
            } else if (steps.active()) {
                if (state == Player.STATE_ENDED) steps.ended();
            } else if (state == Player.STATE_ENDED) {
                Now.INSTANCE.note("the end");
                note();
                Queue.of(PlayerService.this).ended();
            } else if (state == Player.STATE_READY) {
                Now.INSTANCE.note("ready");
            }
        }
    };

    /** The player as the session sees it. Headphones may say "stop", but the video shouldn't be gone because of that */
    private static final class Outside extends ForwardingPlayer {
        Outside(Player player) {
            super(player);
        }

        @Override
        public void stop() {
            MediaSession.ControllerInfo who = running == null ? null : running.session.getControllerForCurrentRequest();
            String asked = "asked to stop" + (who == null ? "" : " by " + who.getPackageName());
            if (watched && SystemClock.elapsedRealtime() - closed < LEFTOVERS_MS) {
                Now.INSTANCE.note(asked + ": ignored, that's still for the video before");
                return;
            }
            Now.INSTANCE.note(asked + ": paused");
            pause();
        }
    }

    /** A session doesn't pass a video's address on by itself: it travels in the request and is put back here */
    private final class Callback implements MediaSession.Callback {
        @NonNull
        @Override
        public ListenableFuture<List<MediaItem>> onAddMediaItems(@NonNull MediaSession s,
                                                                 @NonNull MediaSession.ControllerInfo controller,
                                                                 @NonNull List<MediaItem> items) {
            List<MediaItem> ready = new ArrayList<>();
            // Other apps may press play and pause, but not open files with Kinopen's permissions
            if (getPackageName().equals(controller.getPackageName())) {
                for (MediaItem i : items) {
                    Uri uri = i.requestMetadata.mediaUri;
                    if (uri != null) ready.add(i.buildUpon().setUri(uri).build());
                }
            }
            return Futures.immediateFuture(ready);
        }
    }
}
