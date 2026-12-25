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
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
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
        if (running != null) running.player.setScrubbingModeEnabled(on);
    }

    /** Its screen is in front */
    static volatile boolean watched;
    /** Also in the small window, and behind a locked screen */
    private static volatile boolean plays;

    /** The connection is needed for a video now, so everything else has to wait */
    static boolean busy() {
        return watched || plays;
    }

    /** For so long after a video was closed the system may still say "stop", and mean that one */
    static final long LEFTOVERS_MS = 10_000;
    private static long closed = -LEFTOVERS_MS;

    /** That's it with this video */
    static void close() {
        if (running == null) return;
        closed = SystemClock.elapsedRealtime();
        running.player.stop();
        running.player.clearMediaItems();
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
                .setMediaSourceFactory(new DefaultMediaSourceFactory(Reading.from(this), new Files()))
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setSeekBackIncrementMs(PlayerActivity.JUMP_MS)
                .setSeekForwardIncrementMs(PlayerActivity.JUMP_MS)
                .build();
        player.addListener(listener);
        player.addAnalyticsListener(Now.INSTANCE);

        DefaultMediaNotificationProvider notification = new DefaultMediaNotificationProvider(this);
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
        running = null;
        plays = false;
        note();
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
            if (player.isPlaying()) main.postDelayed(this, NOTE_EVERY_MS);
        }
    };

    private void note() {
        MediaItem item = player.getCurrentMediaItem();
        if (item == null || item.localConfiguration == null || player.getDuration() == C.TIME_UNSET) return;
        // The address from a file manager only works as long as that's open. The next time it's another one
        if (Contract.isLink(item.localConfiguration.uri)) return;
        CharSequence name = item.mediaMetadata.title;
        Recent.note(this, item.localConfiguration.uri, name == null ? "" : name.toString(),
                    player.getPlaybackState() == Player.STATE_ENDED ? 0 : player.getCurrentPosition(), player.getDuration());
    }

    private final Player.Listener listener = new Player.Listener() {
        private long takenAway = -10_000;

        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            plays = isPlaying;
            main.removeCallbacks(noting);
            if (isPlaying) main.postDelayed(noting, NOTE_EVERY_MS);
            else note();
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
            if (item == null) return;
            renderers.newVideo();
            Now.INSTANCE.newVideo();
        }

        /** The phone's decoder said it could, and then it couldn't: on from there with Kinopen's own */
        @Override
        public void onPlayerError(@NonNull PlaybackException e) {
            switch (e.errorCode) {
                case PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED:
                    // Another app needed it more, or Android's own part of it has started over. Not again and again, though
                    if (SystemClock.elapsedRealtime() - takenAway < 10_000) return;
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
                    return;
            }
            if (!(e instanceof ExoPlaybackException) || !renderers.failed(((ExoPlaybackException) e).rendererFormat)) return;
            Now.INSTANCE.note("trying it with Kinopen's own decoder");
            player.prepare();
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_IDLE) Now.INSTANCE.note("stopped");
            else if (state == Player.STATE_ENDED) {
                Now.INSTANCE.note("the end");
                note();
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
