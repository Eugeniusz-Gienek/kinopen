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
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;
import androidx.media3.exoplayer.text.TextOutput;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The player's decoders: the phone's own ones first, hardware before software, and Kinopen's for the rest. And the picture
 * in step with the sound that's really heard
 */
@OptIn(markerClass = UnstableApi.class)
final class Renderers extends DefaultRenderersFactory {
    Renderers(Context context) {
        super(context);
        setMediaCodecSelector(this::hardwareFirst);
        // A decoder that gives up at the start isn't the end: the next one gets its turn
        setEnableDecoderFallback(true);
    }

    /** The phone's decoders for these said yes and failed */
    private final Set<String> failed = ConcurrentHashMap.newKeySet();

    void newVideo() {
        failed.clear();
    }

    /** True: there's another decoder to try for it */
    boolean failed(@Nullable Format f) {
        return f != null && f.sampleMimeType != null && Soft.decoder(f.sampleMimeType) != null && failed.add(f.sampleMimeType);
    }

    /** Kinopen's own decoder for these from now on, or the phone's again */
    void own(String mime, boolean on) {
        if (on) failed.add(mime);
        else failed.remove(mime);
    }

    private List<MediaCodecInfo> hardwareFirst(String mimeType, boolean secure, boolean tunneling) throws MediaCodecUtil.DecoderQueryException {
        return failed.contains(mimeType) ? new ArrayList<>() : sorted(mimeType, secure, tunneling);
    }

    private static List<MediaCodecInfo> sorted(String mimeType, boolean secure, boolean tunneling) throws MediaCodecUtil.DecoderQueryException {
        List<MediaCodecInfo> all = new ArrayList<>(MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling));
        // The phone's own order otherwise (sorting keeps it)
        if (MimeTypes.isVideo(mimeType)) all.sort((a, b) -> Boolean.compare(b.hardwareAccelerated, a.hardwareAccelerated));
        return all;
    }

    /** Who is going to decode such a picture, one of those in Facts. The player chooses the same way */
    static int decodedBy(Context context, Format f) {
        boolean own = Soft.decoder(f.sampleMimeType) != null;
        try {
            List<MediaCodecInfo> all = MediaCodecUtil.getDecoderInfosSortedByFormatSupport(
                    context, MediaCodecUtil.getDecoderInfosSoftMatch(Renderers::sorted, f, false, false), f);
            boolean fits = false;
            for (MediaCodecInfo c : all) fits |= c.isFormatSupported(context, f);
            if (all.isEmpty() || (!fits && own)) return own ? Facts.SOFTWARE : Facts.NOBODY;
            return all.get(0).hardwareAccelerated ? Facts.HARDWARE : Facts.SOFTWARE;
        } catch (MediaCodecUtil.DecoderQueryException e) {
            return own ? Facts.SOFTWARE : Facts.NOBODY;
        }
    }

    @Override
    protected void buildVideoRenderers(@NonNull Context context, int mode, @NonNull MediaCodecSelector selector, boolean fallback,
                                       @NonNull Handler handler, @NonNull VideoRendererEventListener listener, long joiningMs,
                                       @NonNull ArrayList<Renderer> out) {
        // As the original one makes it, but this one watches the time
        out.add(new PhoneVideo(context, new MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(getCodecAdapterFactory())
                .setMediaCodecSelector(selector)
                .setAllowedJoiningTimeMs(joiningMs)
                .setEnableDecoderFallback(fallback)
                .setEventHandler(handler)
                .setEventListener(listener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)));
        // The first one that can do it gets it
        if (Soft.THERE) out.add(new SoftVideo(context, joiningMs, handler, listener, MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY));
    }

    @Override
    protected void buildAudioRenderers(@NonNull Context context, int mode, @NonNull MediaCodecSelector selector, boolean fallback,
                                       @NonNull AudioSink sink, @NonNull Handler handler, @NonNull AudioRendererEventListener listener,
                                       @NonNull ArrayList<Renderer> out) {
        super.buildAudioRenderers(context, mode, selector, fallback, sink, handler, listener, out);
        if (Soft.THERE) out.add(new SoftSound(handler, listener, sink));
    }

    @Override
    protected void buildTextRenderers(@NonNull Context context, @NonNull TextOutput output, @NonNull Looper looper, int mode, @NonNull ArrayList<Renderer> out) {
        // The first one that can do it gets it: the usual one is left for those of American television
        out.add(new Inside.Taker());
        super.buildTextRenderers(context, output, looper, mode, out);
    }

    @NonNull
    @Override
    protected AudioSink buildAudioSink(@NonNull Context context, boolean floatOutput, boolean outputPlaybackParams) {
        AudioSink sink = super.buildAudioSink(context, floatOutput, outputPlaybackParams);
        // The picture follows the sound's position: telling it a different one moves the picture
        return new ForwardingAudioSink(sink) {
            @Override
            public long getCurrentPositionUs(boolean sourceEnded) {
                long at = super.getCurrentPositionUs(sourceEnded);
                return at == CURRENT_POSITION_NOT_SET ? at
                        : SoundDelay.picture(at, SoundDelay.now(), getPlaybackParameters().speed);
            }
        };
    }
}
