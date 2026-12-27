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
import android.text.Layout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.text.Cue;
import androidx.media3.common.util.Consumer;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.BaseRenderer;
import androidx.media3.exoplayer.FormatHolder;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.source.SampleStream;
import androidx.media3.extractor.ForwardingTrackOutput;
import androidx.media3.extractor.TrackOutput;
import androidx.media3.extractor.text.CueDecoder;
import androidx.media3.extractor.text.CuesWithTiming;
import androidx.media3.extractor.text.DefaultSubtitleParserFactory;
import androidx.media3.extractor.text.SubtitleParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The subtitles inside a video. They're kept as soon as the file is read, all of them, and the screen looks up which ones to
 * show (see Subtitles). The player itself forgets each line that has begun before the place somebody jumps to, and it only
 * knows those that are chosen. Like this a line is there at once, and they can come earlier or later.
 */
@OptIn(markerClass = UnstableApi.class)
final class Inside {
    /** Pictures can be big, so there's a limit for each of them. For text it's enough for a whole film */
    private static final int MOST_BYTES = 1 << 20, MOST_VIDEOS = 3;

    private Inside() { }

    private static final class Said {
        final long from, to;
        final byte[] data;
        /** Not for pictures: those are only made when they're needed */
        @Nullable final List<Cue> cues;

        Said(long from, long to, byte[] data, @Nullable List<Cue> cues) {
            this.from = from;
            this.to = to;
            this.data = data;
            this.cues = cues;
        }
    }

    /** One of those in a video. The times are those of the video, in microseconds */
    static final class Track {
        private final boolean replaces;
        private final List<Said> all = new ArrayList<>(), came = new ArrayList<>();
        private int bytes;
        @Nullable private Said last;
        private List<Cue> lastCues = Collections.emptyList();

        Track(boolean replaces) {
            this.replaces = replaces;
        }

        synchronized void add(long from, byte[] data) {
            int n = all.size();
            while (n > 0 && all.get(n - 1).from > from) n--;
            // The same ones come again when somebody jumps back
            for (int k = n - 1; k >= 0 && all.get(k).from == from; k--) if (Arrays.equals(all.get(k).data, data)) return;
            CuesWithTiming c = new CueDecoder().decode(from, data, 0, data.length);
            boolean pictures = !c.cues.isEmpty() && c.cues.get(0).bitmap != null;
            Said s = new Said(from, c.endTimeUs, data, pictures ? null : c.cues);
            all.add(n, s);
            came.add(s);
            bytes += data.length;
            while (bytes > MOST_BYTES && came.size() > 2) {
                Said first = came.remove(0);
                all.remove(first);
                bytes -= first.data.length;
            }
        }

        /** Some are there until the next one comes */
        private long end(int n) {
            Said s = all.get(n);
            long next = n + 1 < all.size() ? all.get(n + 1).from : Long.MAX_VALUE;
            return s.to == C.TIME_UNSET ? next : replaces ? Math.min(next, s.to) : s.to;
        }

        private List<Cue> cues(Said s) {
            if (s.cues != null) return s.cues;
            if (last != s) lastCues = new CueDecoder().decode(s.from, s.data, 0, s.data.length).cues;
            last = s;
            return lastCues;
        }

        synchronized List<Cue> at(long us) {
            List<Cue> now = new ArrayList<>();
            for (int n = 0; n < all.size() && all.get(n).from <= us; n++) if (end(n) > us) now.addAll(cues(all.get(n)));
            return now;
        }

        /** -1: nothing changes, as far as it's known */
        synchronized long next(long us) {
            long next = Long.MAX_VALUE;
            for (int n = 0; n < all.size(); n++) {
                if (all.get(n).from > us) {
                    next = Math.min(next, all.get(n).from);
                    break;
                }
                if (end(n) > us) next = Math.min(next, end(n));
            }
            return next == Long.MAX_VALUE ? -1 : next;
        }
    }

    /** By the video and by what the player calls the track. Those of the last few videos only */
    private static final Map<Uri, Map<String, Track>> KNOWN = new LinkedHashMap<Uri, Map<String, Track>>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Uri, Map<String, Track>> eldest) {
            return size() > MOST_VIDEOS;
        }
    };

    static String key(Format f) {
        return f.id + "|" + f.language + "|" + f.label;
    }

    /** Null: nothing has been read of it yet, or it's of a kind that the player handles itself */
    @Nullable
    static Track of(Uri video, Format f) {
        synchronized (KNOWN) {
            Map<String, Track> all = KNOWN.get(video);
            return all == null ? null : all.get(key(f));
        }
    }

    private static Track make(Uri video, Format f) {
        synchronized (KNOWN) {
            Map<String, Track> all = KNOWN.get(video);
            if (all == null) KNOWN.put(video, all = new HashMap<>());
            Track t = all.get(key(f));
            if (t == null) all.put(key(f), t = new Track(f.cueReplacementBehavior == Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE));
            return t;
        }
    }

    /** On the way from the file to the player. By then they're all of the same kind */
    static TrackOutput listening(Uri video, TrackOutput to) {
        return new ForwardingTrackOutput(to) {
            @Nullable private Track track;
            private byte[] data = new byte[0];

            @Override
            public void format(@NonNull Format f) {
                track = MimeTypes.APPLICATION_MEDIA3_CUES.equals(f.sampleMimeType) ? make(video, f) : null;
                super.format(f);
            }

            private void keep(ParsableByteArray from, int length) {
                if (track != null) data = Arrays.copyOfRange(from.getData(), from.getPosition(), from.getPosition() + length);
            }

            // Either of them, and neither leads to the other
            @Override
            public void sampleData(@NonNull ParsableByteArray from, int length) {
                keep(from, length);
                super.sampleData(from, length);
            }

            @Override
            public void sampleData(@NonNull ParsableByteArray from, int length, int part) {
                keep(from, length);
                super.sampleData(from, length, part);
            }

            @Override
            public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData crypto) {
                if (track != null && size == data.length) track.add(timeUs, data);
                super.sampleMetadata(timeUs, flags, size, offset, crypto);
            }
        };
    }

    // ---- For the player they're gone after that

    /** Takes what the player has, so that it can go on. It has been kept already */
    static final class Taker extends BaseRenderer {
        private final DecoderInputBuffer buffer = new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL);
        private final FormatHolder format = new FormatHolder();

        Taker() {
            super(C.TRACK_TYPE_TEXT);
        }

        @NonNull
        @Override
        public String getName() {
            return "Taker";
        }

        @Override
        public int supportsFormat(@NonNull Format f) {
            return RendererCapabilities.create(MimeTypes.APPLICATION_MEDIA3_CUES.equals(f.sampleMimeType) && f.cryptoType == C.CRYPTO_TYPE_NONE ? C.FORMAT_HANDLED
                                               : MimeTypes.isText(f.sampleMimeType) ? C.FORMAT_UNSUPPORTED_SUBTYPE : C.FORMAT_UNSUPPORTED_TYPE);
        }

        @Override
        public void render(long positionUs, long elapsedUs) {
            while (!hasReadStreamToEnd()) {
                buffer.clear();
                if (readSource(format, buffer, SampleStream.FLAG_OMIT_SAMPLE_DATA) == C.RESULT_NOTHING_READ) break;
            }
        }

        /** Nobody waits for subtitles, and the video isn't longer because of them */
        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public boolean isEnded() {
            return true;
        }
    }

    // ---- How they're read

    /** As usual, except for ASS and SSA */
    static final SubtitleParser.Factory PARSERS = new SubtitleParser.Factory() {
        private final SubtitleParser.Factory usual = new DefaultSubtitleParserFactory();

        @Override
        public boolean supportsFormat(@NonNull Format f) {
            return usual.supportsFormat(f);
        }

        @Override
        public int getCueReplacementBehavior(@NonNull Format f) {
            return usual.getCueReplacementBehavior(f);
        }

        @NonNull
        @Override
        public SubtitleParser create(@NonNull Format f) {
            return MimeTypes.TEXT_SSA.equals(f.sampleMimeType) && f.initializationData.size() > 1 ? new Styled(f.initializationData) : usual.create(f);
        }
    };

    private static final class Styled implements SubtitleParser {
        private static final Pattern LINE = Pattern.compile("Dialogue:.*");
        private final Ass file;

        Styled(List<byte[]> beginning) {
            file = Ass.inside(text(beginning.get(0), 0, beginning.get(0).length), text(beginning.get(1), 0, beginning.get(1).length));
        }

        private static String text(byte[] b, int offset, int length) {
            int end = offset + length;
            while (end > offset && b[end - 1] == 0) end--;
            return new String(b, offset, end - offset, StandardCharsets.UTF_8);
        }

        @Override
        public void parse(@NonNull byte[] data, int offset, int length, @NonNull OutputOptions options, @NonNull Consumer<CuesWithTiming> output) {
            Matcher m = LINE.matcher(text(data, offset, length).replace("\r", "").replace("\n", "\\N"));
            if (!m.find()) return;
            Lines.Line l = file.line(m.group(), true);
            if (l == null || l.text.trim().isEmpty()) return;
            output.accept(new CuesWithTiming(Collections.singletonList(cue(l)), l.from * 1000, l.to > l.from ? (l.to - l.from) * 1000 : C.TIME_UNSET));
        }

        @Override
        public int getCueReplacementBehavior() {
            return Format.CUE_REPLACEMENT_BEHAVIOR_MERGE;
        }
    }

    /** On its way through the player (see Captions.Item for the way back) */
    private static Cue cue(Lines.Line l) {
        int side = (l.place - 1) % 3, row = (l.place - 1) / 3;
        Cue.Builder c = new Cue.Builder().setText(Captions.spanned(l))
                .setPositionAnchor(side == 0 ? Cue.ANCHOR_TYPE_START : side == 1 ? Cue.ANCHOR_TYPE_MIDDLE : Cue.ANCHOR_TYPE_END)
                .setLineAnchor(row == 0 ? Cue.ANCHOR_TYPE_END : row == 1 ? Cue.ANCHOR_TYPE_MIDDLE : Cue.ANCHOR_TYPE_START)
                .setTextAlignment(side == 0 ? Layout.Alignment.ALIGN_NORMAL : side == 1 ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_OPPOSITE);
        if (l.x == l.x) c.setPosition(l.x);
        if (l.y == l.y) c.setLine(l.y, Cue.LINE_TYPE_FRACTION);
        return c.build();
    }
}
