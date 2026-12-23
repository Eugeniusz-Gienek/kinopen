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

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;

import java.util.ArrayList;
import java.util.List;

/** The player's decoders: hardware before software, and the picture in step with the sound that's really heard */
@OptIn(markerClass = UnstableApi.class)
final class Renderers extends DefaultRenderersFactory {
    Renderers(Context context) {
        super(context);
        setMediaCodecSelector(HARDWARE_FIRST);
        // A decoder that gives up at the start isn't the end: the next one gets its turn
        setEnableDecoderFallback(true);
    }

    private static final MediaCodecSelector HARDWARE_FIRST = (mimeType, secure, tunneling) -> {
        List<MediaCodecInfo> all = new ArrayList<>(MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling));
        // The phone's own order otherwise (sorting keeps it)
        if (MimeTypes.isVideo(mimeType)) all.sort((a, b) -> Boolean.compare(b.hardwareAccelerated, a.hardwareAccelerated));
        return all;
    };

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
