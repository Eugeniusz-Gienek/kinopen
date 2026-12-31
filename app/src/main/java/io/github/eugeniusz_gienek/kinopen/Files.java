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

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.ForwardingExtractor;
import androidx.media3.extractor.ForwardingExtractorInput;
import androidx.media3.extractor.ForwardingExtractorOutput;
import androidx.media3.extractor.ForwardingExtractorsFactory;
import androidx.media3.extractor.ForwardingSeekMap;
import androidx.media3.extractor.ForwardingTrackOutput;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.TrackOutput;
import androidx.media3.extractor.mkv.MatroskaExtractor;
import androidx.media3.extractor.mp4.Mp4Extractor;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Reads the files, with a remedy for some that are made badly:
 *
 * Subtitles that claim to go on long after the picture and the sound are over. The video would look twice as long as it
 * is, and stand still for the second half.
 *
 * PCM sound in an MP4 with the wrong number of bits in its description (ffmpeg does that). It would be noise.
 */
@OptIn(markerClass = UnstableApi.class)
final class Files extends ForwardingExtractorsFactory {
    /** Subtitles may stay a little longer */
    private static final long ENOUGH_US = 1_000_000;

    /** For playing it: the subtitles are kept on the way (see Inside) */
    private final boolean keeps;

    Files() {
        this(new DefaultExtractorsFactory(), true);
    }

    private Files(DefaultExtractorsFactory reading, boolean keeps) {
        super(reading);
        this.keeps = keeps;
    }

    /** For somebody who reads it while it plays. The subtitles are the player's */
    static Files beside() {
        return new Files(new DefaultExtractorsFactory(), false);
    }

    /** Only what kind of video it is. Where each picture is in the file doesn't matter, which saves a lot of time and memory */
    static Files forFacts() {
        return new Files(new DefaultExtractorsFactory().setMp4ExtractorFlags(Mp4Extractor.FLAG_OMIT_TRACK_SAMPLE_TABLE)
                                 .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES), false);
    }

    @NonNull
    @Override
    public Extractor[] createExtractors() {
        return wrapped(super.createExtractors(), null);
    }

    @NonNull
    @Override
    public Extractor[] createExtractors(@NonNull Uri uri, @NonNull Map<String, List<String>> headers) {
        return wrapped(super.createExtractors(uri, headers), uri);
    }

    private Extractor[] wrapped(Extractor[] all, @Nullable Uri of) {
        for (int n = 0; n < all.length; n++) {
            all[n] = new ForwardingExtractor(all[n]) {
                @Override
                public void init(@NonNull ExtractorOutput output) {
                    super.init(new Output(output, keeps ? of : null));
                }

                private ExtractorInput from;
                private Input input;

                @Override
                public int read(@NonNull ExtractorInput in, @NonNull PositionHolder seek) throws IOException {
                    if (in != from) input = new Input(from = in);
                    return super.read(input, seek);
                }
            };
        }
        return all;
    }

    /** The length of all there is to see and hear, or C.TIME_UNSET if the file's own length is fine */
    static long trueLength(long fileUs, long pictureAndSoundUs) {
        return pictureAndSoundUs > 0 && fileUs != C.TIME_UNSET && fileUs > pictureAndSoundUs + ENOUGH_US ? pictureAndSoundUs
                                                                                                        : C.TIME_UNSET;
    }

    private static final class Input extends ForwardingExtractorInput {
        Input(ExtractorInput from) {
            super(from);
        }

        @Override
        public void readFully(@NonNull byte[] to, int offset, int length) throws IOException {
            super.readFully(to, offset, length);
            if (length > PCM_LEAST) repairPcm(to, offset, length);
        }
    }

    private static final int PCM_ENTRY = 8, PCM_BOXES = PCM_ENTRY + 36, PCM_LEAST = PCM_BOXES + 16;

    /**
     * If this is the content of an MP4's description of samples (stsd) and they're PCM: the number of bits that fits the
     * bit rate, which is right even where the number of bits isn't
     */
    static void repairPcm(byte[] b, int offset, int length) {
        int at = offset + PCM_ENTRY;
        if (length <= PCM_LEAST || (number(b, at + 4) != 0x6970636d && number(b, at + 4) != 0x6670636d)) return; // ipcm, fpcm
        long end = Math.min((long) offset + length, at + (long) number(b, at));
        long channels = (b[at + 24] & 255) << 8 | b[at + 25] & 255, hertz = (b[at + 32] & 255) << 8 | b[at + 33] & 255;
        long rate = 0;
        int bits = -1;
        for (long p = offset + PCM_BOXES; p + 8 <= end; ) {
            long size = number(b, (int) p);
            if (size < 8 || p + size > end) break;
            int type = number(b, (int) p + 4);
            if (type == 0x70636d43 && size >= 14) bits = (int) p + 13; // pcmC
            else if (type == 0x62747274 && size >= 20) rate = number(b, (int) p + 16) & 0xffffffffL; // btrt, average
            p += size;
        }
        if (bits < 0 || channels * hertz == 0 || rate % (channels * hertz) != 0) return;
        long real = rate / (channels * hertz);
        if (real == 16 || real == 24 || real == 32 || real == 64) b[bits] = (byte) real;
    }

    private static int number(byte[] b, int at) {
        return b[at] << 24 | (b[at + 1] & 255) << 16 | (b[at + 2] & 255) << 8 | b[at + 3] & 255;
    }

    private static final class Output extends ForwardingExtractorOutput {
        /** Of the picture and the sound, whichever is longer */
        private long longest = C.TIME_UNSET;
        private long cutAt = C.TIME_UNSET;

        /** Null: nobody wants to see its subtitles */
        @Nullable private final Uri of;

        Output(ExtractorOutput to, @Nullable Uri of) {
            super(to);
            this.of = of;
        }

        @NonNull
        @Override
        public TrackOutput track(int id, int type) {
            TrackOutput to = super.track(id, type);
            if (type == C.TRACK_TYPE_VIDEO || type == C.TRACK_TYPE_AUDIO) {
                return new ForwardingTrackOutput(to) {
                    @Override
                    public void durationUs(long us) {
                        if (us != C.TIME_UNSET) longest = Math.max(longest, us);
                        super.durationUs(us);
                    }
                };
            }
            if (type != C.TRACK_TYPE_TEXT) return to;
            return new ForwardingTrackOutput(of == null ? to : Inside.listening(of, to)) {
                @Override
                public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData crypto) {
                    // Nobody will get to see it
                    if (cutAt == C.TIME_UNSET || timeUs < cutAt) super.sampleMetadata(timeUs, flags, size, offset, crypto);
                }
            };
        }

        @Override
        public void seekMap(@NonNull SeekMap map) {
            cutAt = trueLength(map.getDurationUs(), longest);
            super.seekMap(cutAt == C.TIME_UNSET ? map : new ForwardingSeekMap(map) {
                @Override
                public long getDurationUs() {
                    return cutAt;
                }
            });
        }
    }
}
