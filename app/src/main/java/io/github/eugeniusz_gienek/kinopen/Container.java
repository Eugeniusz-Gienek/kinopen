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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads a video file's own description of what's in it, without the phone's help: that one leaves out whatever it
 * doesn't know, which is exactly what matters when something doesn't play.
 */
final class Container {
    /** Bytes from anywhere in the file */
    interface Source {
        long size() throws IOException;

        /** As many as there are, up to length; 0 or less at the end */
        int read(long position, byte[] into, int offset, int length) throws IOException;
    }

    private final Source in;
    private final long size;
    private final List<String> out = new ArrayList<>();
    private int track;

    private Container(Source in) throws IOException {
        this.in = in;
        this.size = in.size();
    }

    static List<String> describe(Source in) {
        Container c;
        try {
            c = new Container(in);
        } catch (IOException e) {
            List<String> only = new ArrayList<>();
            only.add("Can't read the file: " + e.getMessage());
            return only;
        }
        try {
            c.read();
        } catch (IOException | RuntimeException e) {
            c.out.add("PROBLEM: the description broke off here (" + e + ")");
        }
        return c.out;
    }

    private void read() throws IOException {
        out.add("Size: " + size + " bytes");
        byte[] h = bytes(0, 16);
        if (h.length < 12) {
            out.add("PROBLEM: the file is nearly empty");
            return;
        }
        String four = text(h, 4, 4);
        if (four.equals("ftyp") || four.equals("moov") || four.equals("mdat") || four.equals("wide") || four.equals("free")
            || four.equals("skip")) mp4();
        else if ((int) u32(h, 0) == 0x1A45DFA3) matroska();
        else if (text(h, 0, 4).equals("RIFF") && text(h, 8, 3).equals("AVI")) avi();
        else if (h[0] == 0x47 && at(188) == 0x47) transportStream(188, 0);
        else if (h[4] == 0x47 && at(196) == 0x47) transportStream(192, 4);
        else if (text(h, 0, 3).equals("FLV")) out.add("Container: Flash video (FLV)");
        else if (u32(h, 0) == 0x3026B275L) out.add("Container: Windows Media (ASF/WMV)");
        else if (u32(h, 0) == 0x1BA) out.add("Container: MPEG program stream (MPG/VOB)");
        else if (text(h, 0, 4).equals("OggS")) out.add("Container: Ogg");
        else if (text(h, 0, 4).equals(".RMF")) out.add("Container: RealMedia");
        else {
            StringBuilder hex = new StringBuilder();
            for (byte b : h) hex.append(String.format(Locale.US, "%02x ", b));
            out.add("Container: not recognised, starts with " + hex.toString().trim());
        }
    }

    // ---- MP4 and MOV

    private long timescale, ticks, samples;
    private String handler, codec, detail;
    private boolean moovSeen, mdatSeen, fragmented;

    private void mp4() throws IOException {
        out.add("Container: MP4/MOV" + (text(bytes(4, 4), 0, 4).equals("ftyp") ? " (" + clean(text(bytes(8, 4), 0, 4)) + ")" : ""));
        boxes(0, size, 0);
        if (fragmented) out.add("In fragments (as recorded or streamed live)");
        if (!moovSeen) out.add("PROBLEM: no index (moov). The recording or download wasn't finished");
        if (!mdatSeen) out.add("PROBLEM: no picture or sound data (mdat)");
    }

    private void boxes(long from, long to, int depth) throws IOException {
        long p = from;
        while (p + 8 <= to) {
            byte[] h = bytes(p, 16);
            if (h.length < 8) return;
            long length = u32(h, 0), header = 8;
            String type = text(h, 4, 4);
            if (length == 1 && h.length == 16) {
                length = u32(h, 8) << 32 | u32(h, 12);
                header = 16;
            } else if (length == 0) length = to - p;
            if (length < header) {
                out.add("PROBLEM: damaged structure at byte " + p);
                return;
            }
            long inside = p + header, end = p + length;
            if (end > to) {
                out.add("PROBLEM: cut short, \"" + clean(type) + "\" should end at byte " + end + ", there are only " + to);
                end = to;
            }
            switch (type) {
                case "moov": moovSeen = true; boxes(inside, end, depth + 1); break;
                case "mdat": mdatSeen = true; break;
                case "moof": fragmented = true; break;
                case "mdia": case "minf": case "stbl": boxes(inside, end, depth + 1); break;
                case "trak":
                    timescale = ticks = samples = 0;
                    handler = codec = detail = "";
                    boxes(inside, end, depth + 1);
                    track++;
                    mp4Track();
                    break;
                case "mdhd": {
                    byte[] b = bytes(inside, 32);
                    boolean wide = b[0] == 1;
                    timescale = u32(b, wide ? 20 : 12);
                    ticks = wide ? u32(b, 24) << 32 | u32(b, 28) : u32(b, 16);
                    break;
                }
                case "hdlr":
                    // MOV files have a second one inside minf that says nothing about the kind of track
                    if (handler.isEmpty()) handler = text(bytes(inside + 8, 4), 0, 4);
                    break;
                case "stsz": {
                    byte[] b = bytes(inside + 4, 8);
                    samples = u32(b, 4);
                    if (codec.endsWith("pcm") && u32(b, 0) > 0) detail += ", " + u32(b, 0) + " bytes each";
                    break;
                }
                case "stsd": sampleDescription(inside + 8, end); break;
                default:
            }
            p += length;
        }
    }

    private void sampleDescription(long p, long to) throws IOException {
        byte[] b = bytes(p, 86);
        if (b.length < 16) return;
        codec = text(b, 4, 4);
        long end = Math.min(to, p + u32(b, 0)), extra = -1;
        if (handler.equals("vide") && b.length == 86) {
            detail = u16(b, 32) + "x" + u16(b, 34);
            extra = p + 86;
        } else if (handler.equals("soun") && b.length >= 36) {
            int version = u16(b, 16);
            detail = u16(b, 24) + " channels, " + u16(b, 32) + " Hz";
            extra = p + 36 + (version == 1 ? 16 : version == 2 ? 36 : 0);
        }
        // What the decoder gets to know in advance
        while (extra > 0 && extra + 8 <= end) {
            byte[] h = bytes(extra, 28);
            if (h.length < 8) return;
            long length = u32(h, 0);
            String type = text(h, 4, 4);
            if (length < 8) return;
            if (type.equals("avcC") && h.length >= 12) detail += ", profile " + (h[9] & 255) + " level " + (h[11] & 255);
            else if (type.equals("hvcC") && h.length >= 21) detail += ", profile " + (h[9] & 31) + " level " + (h[20] & 255) / 30f;
            else if (type.equals("colr") && h.length >= 18 && text(h, 8, 2).equals("nc"))
                detail += ", colours " + u16(h, 12) + "/" + u16(h, 14) + "/" + u16(h, 16);
            else if (type.equals("pcmC") && h.length >= 14) detail += ", pcmC says " + (h[13] & 255) + " bits";
            else if (type.equals("sinf")) detail += ", ENCRYPTED";
            else if (type.equals("dvcC") || type.equals("dvvC")) detail += ", Dolby Vision profile " + ((h[10] & 255) >> 1);
            else if (!type.equals("pasp") && !type.equals("fiel") && !type.equals("btrt") && !type.equals("esds"))
                detail += ", " + clean(type);
            extra += length;
        }
    }

    private void mp4Track() {
        String kind = handler.equals("vide") ? "video" : handler.equals("soun") ? "sound"
                : handler.equals("sbtl") || handler.equals("text") || handler.equals("subt") ? "subtitles" : "other (" + clean(handler) + ")";
        StringBuilder s = new StringBuilder("Track " + track + ": " + kind + ", " + (codec.isEmpty() ? "no codec named" : clean(codec)));
        if (!detail.isEmpty()) s.append(", ").append(detail);
        double seconds = timescale > 0 ? (double) ticks / timescale : 0;
        s.append(String.format(Locale.US, ", %.2f s, %d samples", seconds, samples));
        if (handler.equals("vide") && seconds > 0 && samples > 1) s.append(String.format(Locale.US, " (%.3f fps)", samples / seconds));
        out.add(s.toString());
        if (samples == 0 && !fragmented && (handler.equals("vide") || handler.equals("soun")))
            out.add("   (no samples in the index: empty, or in fragments)");
    }

    // ---- Matroska and WebM

    private double scale = 1_000_000;
    private long next;

    /** Reads an element's id or its length at a place, and leaves the place after it in next */
    private long number(long p, boolean id) throws IOException {
        byte[] b = bytes(p, 8);
        if (b.length == 0 || b[0] == 0) throw new IOException("damaged at byte " + p);
        int length = Integer.numberOfLeadingZeros(b[0] & 255) - 23;
        if (b.length < length) throw new IOException("cut short at byte " + p);
        long v = id ? b[0] & 255 : (b[0] & 255) & (0xff >> length);
        boolean unknown = !id && v == (0xff >> length);
        for (int n = 1; n < length; n++) {
            v = v << 8 | b[n] & 255;
            unknown &= (b[n] & 255) == 255;
        }
        next = p + length;
        return unknown ? -1 : v;
    }

    private void matroska() throws IOException {
        long p = 0;
        boolean tracks = false, data = false;
        String type = "Matroska";
        long segmentEnd = size;
        while (p < size && !(tracks && data)) {
            long id = number(p, true), length = number(next, false), inside = next;
            long end = length < 0 ? size : inside + length;
            if (id == 0x1A45DFA3) {
                for (long q = inside; q < end; ) {
                    long i = number(q, true), l = number(next, false);
                    if (i == 0x4282) type = string(next, l);
                    q = next + l;
                }
                out.add("Container: " + (type.equals("webm") ? "WebM" : "Matroska (MKV)"));
                p = end;
            } else if (id == 0x18538067) {
                if (end > size) out.add("PROBLEM: cut short, should be " + end + " bytes long");
                segmentEnd = Math.min(end, size);
                p = inside;
            } else {
                if (id == 0x1549A966) info(inside, end);
                else if (id == 0x1654AE6B) {
                    tracks = true;
                    for (long q = inside; q < end; ) {
                        long i = number(q, true), l = number(next, false), at = next;
                        if (i == 0xAE) trackEntry(at, at + l);
                        q = at + l;
                    }
                } else if (id == 0x1F43B675) {
                    data = true;
                    if (length < 0) break;
                }
                p = end;
                if (p >= segmentEnd) break;
            }
        }
        if (!tracks) out.add("PROBLEM: no list of tracks");
        if (!data) out.add("PROBLEM: no picture or sound data");
    }

    private void info(long p, long end) throws IOException {
        double duration = 0;
        String app = "";
        while (p < end) {
            long i = number(p, true), l = number(next, false), at = next;
            if (i == 0x2AD7B1) scale = unsigned(at, l);
            else if (i == 0x4489) duration = real(at, l);
            else if (i == 0x5741 || (i == 0x4D80 && app.isEmpty())) app = string(at, l);
            p = at + l;
        }
        out.add(String.format(Locale.US, "Length: %.2f s, written by %s", duration * scale / 1e9, app.isEmpty() ? "?" : app));
    }

    private void trackEntry(long p, long end) throws IOException {
        long number = 0, type = 0, privateSize = 0, width = 0, height = 0, showW = 0, showH = 0, channels = 0, frame = 0;
        long transfer = 0, bits = 0;
        double rate = 0;
        String id = "", language = "", packed = "";
        while (p < end) {
            long i = number(p, true), l = number(next, false), at = next;
            if (i == 0xD7) number = unsigned(at, l);
            else if (i == 0x83) type = unsigned(at, l);
            else if (i == 0x86) id = string(at, l);
            else if (i == 0x63A2) privateSize = l;
            else if (i == 0x23E383) frame = unsigned(at, l);
            else if (i == 0x22B59C) language = string(at, l);
            else if (i == 0x6D80) packed = ", content encoding (compressed or encrypted)";
            else if (i == 0xE0 || i == 0xE1) {
                for (long q = at; q < at + l; ) {
                    long j = number(q, true), m = number(next, false), in2 = next;
                    if (j == 0xB0) width = unsigned(in2, m);
                    else if (j == 0xBA) height = unsigned(in2, m);
                    else if (j == 0x54B0) showW = unsigned(in2, m);
                    else if (j == 0x54BA) showH = unsigned(in2, m);
                    else if (j == 0xB5) rate = real(in2, m);
                    else if (j == 0x9F) channels = unsigned(in2, m);
                    else if (j == 0x6264) bits = unsigned(in2, m);
                    else if (j == 0x55B0) {
                        for (long r = in2; r < in2 + m; ) {
                            long k = number(r, true), n = number(next, false);
                            if (k == 0x55BA) transfer = unsigned(next, n);
                            r = next + n;
                        }
                    }
                    q = in2 + m;
                }
            }
            p = at + l;
        }
        StringBuilder s = new StringBuilder("Track " + number + ": "
                + (type == 1 ? "video" : type == 2 ? "sound" : type == 17 ? "subtitles" : "other (" + type + ")")
                + ", " + (id.isEmpty() ? "no codec named" : id));
        if (type == 1) {
            s.append(", ").append(width).append("x").append(height);
            if (showW > 0 && showH > 0 && showW * height != showH * width) s.append(", shown as ").append(showW).append(":").append(showH);
            if (frame > 0) s.append(String.format(Locale.US, ", %.3f fps", 1e9 / frame));
            if (transfer == 16) s.append(", HDR10 (PQ)");
            if (transfer == 18) s.append(", HLG");
        }
        if (type == 2) s.append(String.format(Locale.US, ", %d channels, %.0f Hz", Math.max(1, channels), rate > 0 ? rate : 8000))
                .append(bits > 0 ? ", " + bits + " bit" : "");
        if (!language.isEmpty() && !language.equals("und")) s.append(", ").append(language);
        s.append(", ").append(privateSize).append(" bytes of decoder setup").append(packed);
        out.add(s.toString());
    }

    private long unsigned(long p, long length) throws IOException {
        long v = 0;
        for (byte b : bytes(p, (int) Math.min(8, length))) v = v << 8 | b & 255;
        return v;
    }

    private double real(long p, long length) throws IOException {
        long v = unsigned(p, length);
        return length == 4 ? Float.intBitsToFloat((int) v) : length == 8 ? Double.longBitsToDouble(v) : 0;
    }

    private String string(long p, long length) throws IOException {
        byte[] b = bytes(p, (int) Math.min(200, length));
        int n = 0;
        while (n < b.length && b[n] != 0) n++;
        return new String(b, 0, n, StandardCharsets.UTF_8);
    }

    // ---- AVI

    private void avi() throws IOException {
        out.add("Container: AVI");
        long declared = little(bytes(4, 4), 0) + 8;
        if (declared > size) out.add("PROBLEM: cut short, should be " + declared + " bytes long");
        chunks(12, Math.min(size, declared));
        if (track == 0) out.add("PROBLEM: no streams described");
    }

    private void chunks(long p, long end) throws IOException {
        String kind = "";
        while (p + 8 <= end) {
            byte[] h = bytes(p, 12);
            if (h.length < 8) return;
            String type = text(h, 0, 4);
            long length = little(h, 4);
            if (type.equals("LIST") && h.length == 12) {
                String list = text(h, 8, 4);
                if (list.equals("movi")) return;
                if (list.equals("hdrl") || list.equals("strl")) chunks(p + 12, Math.min(end, p + 8 + length));
            } else if (type.equals("strh")) {
                byte[] b = bytes(p + 8, 36);
                if (b.length == 36) {
                    kind = text(b, 0, 4);
                    long unit = little(b, 20), rate = little(b, 24), count = little(b, 32);
                    detail = (kind.equals("vids") ? "handler " + clean(text(b, 4, 4)) + ", " : "")
                             + (unit > 0 ? String.format(Locale.US, "%.3f per second, ", (double) rate / unit) : "") + count + " parts";
                }
            } else if (type.equals("strf")) {
                byte[] b = bytes(p + 8, 24);
                track++;
                if (kind.equals("vids") && b.length >= 20)
                    out.add("Track " + track + ": video, " + clean(text(b, 16, 4)) + ", " + little(b, 4) + "x" + Math.abs((int) little(b, 8))
                            + ", " + detail);
                else if (kind.equals("auds") && b.length >= 16)
                    out.add(String.format(Locale.US, "Track %d: sound, format 0x%04x, %d channels, %d Hz, %s", track,
                                          (b[0] & 255) | (b[1] & 255) << 8, (b[2] & 255) | (b[3] & 255) << 8, little(b, 4), detail));
                else out.add("Track " + track + ": " + clean(kind));
            }
            p += 8 + length + (length & 1);
        }
    }

    // ---- MPEG transport streams

    private void transportStream(int packet, int skip) throws IOException {
        out.add("Container: MPEG transport stream" + (packet == 192 ? " (M2TS)" : ""));
        int table = -1;
        for (int n = 0; n < 20000 && (n + 1L) * packet <= size; n++) {
            byte[] b = bytes((long) n * packet + skip, 188);
            if (b.length < 188 || b[0] != 0x47) {
                out.add("PROBLEM: out of step at packet " + n);
                return;
            }
            int pid = (b[1] & 31) << 8 | b[2] & 255, p = 4;
            boolean first = (b[1] & 64) != 0;
            if ((b[3] & 32) != 0) p += 1 + (b[4] & 255);
            if (!first || p >= 170 || (pid != 0 && pid != table)) continue;
            p += 1 + (b[p] & 255);
            if (p > 170) continue;
            int length = Math.min((b[p + 1] & 15) << 8 | b[p + 2] & 255, 188 - p - 3), end = p + 3 + length - 4;
            if (pid == 0 && table < 0) {
                for (int q = p + 8; q + 4 <= end; q += 4) {
                    if (u16(b, q) == 0) continue;
                    table = (b[q + 2] & 31) << 8 | b[q + 3] & 255;
                    break;
                }
            } else if (pid == table) {
                int q = p + 12 + ((b[p + 10] & 15) << 8 | b[p + 11] & 255);
                while (q + 5 <= end) {
                    int type = b[q] & 255, info = (b[q + 3] & 15) << 8 | b[q + 4] & 255;
                    track++;
                    out.add("Track " + track + ": " + streamType(type, b, q + 5, Math.min(info, 188 - q - 5)));
                    q += 5 + info;
                }
                return;
            }
        }
        out.add("PROBLEM: no list of tracks found");
    }

    private static String streamType(int t, byte[] b, int p, int length) {
        switch (t) {
            case 0x01: return "video, MPEG-1";
            case 0x02: return "video, MPEG-2";
            case 0x10: return "video, MPEG-4 part 2";
            case 0x1b: return "video, H.264";
            case 0x24: return "video, HEVC";
            case 0x33: return "video, VVC";
            case 0xea: return "video, VC-1";
            case 0x03: case 0x04: return "sound, MPEG audio";
            case 0x0f: case 0x11: return "sound, AAC";
            case 0x80: return "sound, PCM";
            case 0x81: return "sound, AC-3";
            case 0x82: case 0x85: case 0x86: return "sound, DTS";
            case 0x83: return "sound, TrueHD";
            case 0x84: case 0x87: return "sound, E-AC-3";
            case 0x06:
                for (int q = p; q + 2 <= p + length && q + 1 < b.length; q += 2 + (b[q + 1] & 255)) {
                    int d = b[q] & 255;
                    if (d == 0x6a) return "sound, AC-3";
                    if (d == 0x7a) return "sound, E-AC-3";
                    if (d == 0x7b) return "sound, DTS";
                    if (d == 0x59) return "subtitles, DVB";
                    if (d == 0x56) return "teletext";
                    if (d == 0x05 && q + 6 <= b.length) return "private, " + clean(text(b, q + 2, 4));
                }
                return "private data";
            default: return String.format(Locale.US, "type 0x%02x", t);
        }
    }

    // ---- Bytes

    private byte[] bytes(long p, int length) throws IOException {
        byte[] b = new byte[Math.max(0, length)];
        int got = 0;
        while (got < b.length) {
            int n = in.read(p + got, b, got, b.length - got);
            if (n <= 0) break;
            got += n;
        }
        return got == b.length ? b : java.util.Arrays.copyOf(b, got);
    }

    private int at(long p) throws IOException {
        byte[] b = bytes(p, 1);
        return b.length == 0 ? -1 : b[0] & 255;
    }

    private static long u32(byte[] b, int p) {
        return (b[p] & 255L) << 24 | (b[p + 1] & 255L) << 16 | (b[p + 2] & 255L) << 8 | b[p + 3] & 255L;
    }

    private static int u16(byte[] b, int p) {
        return (b[p] & 255) << 8 | b[p + 1] & 255;
    }

    private static long little(byte[] b, int p) {
        return (b[p + 3] & 255L) << 24 | (b[p + 2] & 255L) << 16 | (b[p + 1] & 255L) << 8 | b[p] & 255L;
    }

    private static String text(byte[] b, int p, int length) {
        return new String(b, p, Math.min(length, b.length - p), StandardCharsets.ISO_8859_1);
    }

    /** Readable, whatever a damaged file has in it */
    private static String clean(String s) {
        StringBuilder r = new StringBuilder();
        for (char c : s.toCharArray())
            if (c >= 32 && c < 127) r.append(c);
            else r.append(String.format(Locale.US, "\\x%02x", (int) c));
        return r.toString();
    }
}
