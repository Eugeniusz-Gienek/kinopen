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
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.List;
import java.util.Locale;

/**
 * Everything that helps to find out why a video doesn't play right, as text. About the video and the phone's decoders
 * only: no place names or other personal details a video may carry.
 */
final class Report {
    private Report() { }

    /** Takes a moment: not on the main thread */
    static String make(Context context, Uri uri, String name, List<String> events, String player, String screen) {
        StringBuilder b = new StringBuilder();
        b.append("Kinopen ").append(BuildConfig.VERSION_NAME).append("\n").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(", Android ")
                .append(Build.VERSION.RELEASE).append(", ").append(Build.DISPLAY).append("\n");

        b.append("\n=== File\n").append(name).append("\n");
        b.append("Type: ").append(context.getContentResolver().getType(uri)).append("\n");
        file(b, context, uri);

        b.append("\n=== What Android sees in it\n");
        extractor(b, context, uri);

        b.append("\n=== The player\n");
        for (String e : events) b.append(e).append("\n");
        if (!player.isEmpty()) b.append(player).append("\n");

        b.append("\n=== Screen and sound\n").append(screen).append("\n");
        outputs(b, context);
        return b.toString();
    }

    private static void file(StringBuilder b, Context context, Uri uri) {
        try (ParcelFileDescriptor f = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (f == null) throw new IOException("nothing came back");
            try (FileInputStream in = new FileInputStream(f.getFileDescriptor())) {
                final FileChannel c = in.getChannel();
                for (String s : Container.describe(new Container.Source() {
                    @Override
                    public long size() throws IOException {
                        return c.size();
                    }

                    @Override
                    public int read(long position, byte[] into, int offset, int length) throws IOException {
                        return c.read(ByteBuffer.wrap(into, offset, length), position);
                    }
                })) b.append(s).append("\n");
            }
        } catch (IOException | RuntimeException e) {
            b.append("Can't look inside: ").append(e).append("\n");
        }
    }

    private static void extractor(StringBuilder b, Context context, Uri uri) {
        MediaExtractor x = new MediaExtractor();
        try {
            x.setDataSource(context, uri, null);
            b.append("Tracks: ").append(x.getTrackCount()).append("\n");
            for (int n = 0; n < x.getTrackCount(); n++) {
                MediaFormat f = x.getTrackFormat(n);
                String mime = f.getString(MediaFormat.KEY_MIME);
                String all = f.toString();
                b.append("\nTrack ").append(n + 1).append(": ").append(all.length() > 900 ? all.substring(0, 900) + "..." : all).append("\n");
                if (mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))) decoders(b, f, mime);
                samples(b, x, n);
            }
        } catch (IOException | RuntimeException e) {
            b.append("Android can't open it: ").append(e).append("\n");
        } finally {
            x.release();
        }
    }

    private static void decoders(StringBuilder b, MediaFormat f, String mime) {
        boolean any = false;
        for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (c.isEncoder()) continue;
            for (String t : c.getSupportedTypes()) {
                if (!t.equalsIgnoreCase(mime)) continue;
                any = true;
                String fits;
                try {
                    fits = c.getCapabilitiesForType(t).isFormatSupported(f) ? "fits" : "says it CAN'T do this one";
                } catch (RuntimeException e) {
                    fits = "doesn't answer: " + e;
                }
                b.append("  ").append(Decoders.hardware(c) ? "HW " : "SW ").append(c.getName())
                        .append(": ").append(fits).append("\n");
            }
        }
        if (!any) b.append("  NO DECODER on this phone\n");
        String own = Soft.decoder(mime);
        if (own != null) b.append("  SW Kinopen's own, ").append(Soft.NAME).append(own).append("\n");
    }

    /** The first pieces: a damaged track often shows here */
    private static void samples(StringBuilder b, MediaExtractor x, int track) {
        x.selectTrack(track);
        x.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
        ByteBuffer into = ByteBuffer.allocate(16 << 20);
        StringBuilder first = new StringBuilder();
        int n = 0;
        long last = Long.MIN_VALUE;
        try {
            for (; n < 60; n++) {
                into.clear();
                int size = x.readSampleData(into, 0);
                if (size < 0) break;
                last = x.getSampleTime();
                if (n < 6) first.append(String.format(Locale.US, " %.3fs/%d%s", last / 1e6, size,
                                                      (x.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? "K" : ""));
                x.advance();
            }
            b.append("  first ").append(n).append(" pieces read fine").append(n > 0 ? String.format(Locale.US, ", up to %.3f s:", last / 1e6) : "")
                    .append(first).append("\n");
        } catch (RuntimeException e) {
            b.append("  reading broke off after ").append(n).append(" pieces: ").append(e).append("\n");
        }
        x.unselectTrack(track);
    }

    private static void outputs(StringBuilder b, Context context) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        b.append("Sound outputs:");
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) b.append(' ').append(output(d.getType()));
        b.append("\n");
    }

    /** The kind only, not the device's name */
    private static String output(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "speaker";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "earpiece";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "wired";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "bluetooth";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "bluetooth-calls";
            case AudioDeviceInfo.TYPE_USB_HEADSET: case AudioDeviceInfo.TYPE_USB_DEVICE: return "usb";
            case AudioDeviceInfo.TYPE_BLE_HEADSET: case AudioDeviceInfo.TYPE_BLE_SPEAKER: return "bluetooth-le";
            default: return "type-" + type;
        }
    }

}
