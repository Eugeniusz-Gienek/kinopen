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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.analytics.AnalyticsListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the player is doing with the video that's open: which decoders really work on it, and what happened so far.
 * For the technical details and for reports. Main thread only.
 */
@OptIn(markerClass = UnstableApi.class)
final class Now implements AnalyticsListener {
    static final Now INSTANCE = new Now();

    private Now() { }

    @Nullable String videoDecoder, audioDecoder;
    @Nullable Format videoFormat, audioFormat;
    /** Those that exist now. One can stay for the next video, and nobody says so then */
    @Nullable private String audioHeld;
    /** The one it has right now, also between two videos */
    @Nullable String videoHeld;
    int dropped;
    /** While somebody goes through it picture by picture, there's nothing new to say about each of them */
    boolean quiet;
    private final List<String> events = new ArrayList<>();
    private long since;

    void newVideo() {
        videoDecoder = audioDecoder = null;
        videoFormat = audioFormat = null;
        dropped = 0;
        events.clear();
        since = SystemClock.elapsedRealtime();
        note("opening");
    }

    /** It came right after another one, so the decoders began with it before it was its turn. What they said is about this one */
    void nextVideo(@Nullable Format video, @Nullable Format audio) {
        newVideo();
        if (video != null) {
            videoFormat = video;
            videoDecoder = videoHeld;
            note("video decoder " + videoHeld + ", went on with the next one: " + Format.toLogString(video));
        }
        if (audio != null) {
            audioFormat = audio;
            audioDecoder = audioHeld;
            note("sound decoder " + audioHeld + ", went on with the next one: " + Format.toLogString(audio));
        }
    }

    /** From another thread */
    void later(String what) {
        new Handler(Looper.getMainLooper()).post(() -> note(what));
    }

    void note(String what) {
        if (events.size() < 300)
            events.add(String.format(Locale.ROOT, "%8.2f s  %s", (SystemClock.elapsedRealtime() - since) / 1000f, what));
    }

    List<String> events() {
        return new ArrayList<>(events);
    }

    @Override
    public void onVideoDecoderInitialized(@NonNull EventTime t, @NonNull String name, long at, long took) {
        videoDecoder = videoHeld = name;
        note("video decoder " + name + " (" + (Boolean.TRUE.equals(Decoders.hardware(name)) ? "hardware" : "software")
             + "), ready in " + took + " ms");
    }

    @Override
    public void onAudioDecoderInitialized(@NonNull EventTime t, @NonNull String name, long at, long took) {
        audioDecoder = audioHeld = name;
        note("sound decoder " + name + ", ready in " + took + " ms");
    }

    @Override
    public void onVideoInputFormatChanged(@NonNull EventTime t, @NonNull Format format, @Nullable DecoderReuseEvaluation reuse) {
        videoFormat = format;
        if (videoDecoder == null && videoHeld != null) {
            videoDecoder = videoHeld;
            note("video decoder " + videoHeld + ", still there from the video before");
        }
        note("video format " + Format.toLogString(format));
    }

    @Override
    public void onAudioInputFormatChanged(@NonNull EventTime t, @NonNull Format format, @Nullable DecoderReuseEvaluation reuse) {
        audioFormat = format;
        if (audioDecoder == null && audioHeld != null) {
            audioDecoder = audioHeld;
            note("sound decoder " + audioHeld + ", still there from the video before");
        }
        note("sound format " + Format.toLogString(format));
    }

    @Override
    public void onVideoDecoderReleased(@NonNull EventTime t, @NonNull String name) {
        if (name.equals(videoHeld)) videoHeld = null;
    }

    @Override
    public void onAudioDecoderReleased(@NonNull EventTime t, @NonNull String name) {
        if (name.equals(audioHeld)) audioHeld = null;
    }

    @Override
    public void onAudioDisabled(@NonNull EventTime t, @NonNull DecoderCounters counters) {
        audioDecoder = null;
        audioFormat = null;
    }

    @Override
    public void onRenderedFirstFrame(@NonNull EventTime t, @NonNull Object output, long at) {
        if (!quiet) note("first picture shown");
    }

    @Override
    public void onDroppedVideoFrames(@NonNull EventTime t, int count, long tookMs) {
        dropped += count;
        note(count + " pictures dropped within " + tookMs + " ms");
    }

    @Override
    public void onVideoCodecError(@NonNull EventTime t, @NonNull Exception e) {
        note("VIDEO DECODER PROBLEM " + e);
    }

    @Override
    public void onAudioCodecError(@NonNull EventTime t, @NonNull Exception e) {
        note("SOUND DECODER PROBLEM " + e);
    }

    @Override
    public void onAudioSinkError(@NonNull EventTime t, @NonNull Exception e) {
        note("SOUND OUTPUT PROBLEM " + e);
    }

    @Override
    public void onAudioUnderrun(@NonNull EventTime t, int bufferSize, long bufferMs, long sinceMs) {
        note("sound ran dry (" + bufferMs + " ms buffer)");
    }

    @Override
    public void onPlayerError(@NonNull EventTime t, @NonNull PlaybackException e) {
        note("ERROR " + e.getErrorCodeName() + ": " + causes(e));
    }

    static String causes(Throwable e) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Throwable c = e; c != null && n < 6; c = c.getCause(), n++) b.append(n == 0 ? "" : " < ").append(c);
        return b.toString();
    }
}
