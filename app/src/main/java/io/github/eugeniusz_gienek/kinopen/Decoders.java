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

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The phone's video decoders, and whether they're made of hardware or of software: as the phone itself says */
final class Decoders {
    private Decoders() { }

    static final class One {
        String name, mime;
        boolean hardware;
        int maxWidth, maxHeight;
        /** The most pictures a second in 4K (0: no 4K) */
        int fps4k;
    }

    static List<One> video() {
        List<One> all = new ArrayList<>();
        for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (c.isEncoder() || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && c.isAlias())) continue;
            for (String mime : c.getSupportedTypes()) {
                if (!mime.toLowerCase(Locale.ROOT).startsWith("video/")) continue;
                One d = new One();
                d.name = c.getName();
                d.mime = mime.toLowerCase(Locale.ROOT);
                d.hardware = hardware(c);
                try {
                    MediaCodecInfo.VideoCapabilities v = c.getCapabilitiesForType(mime).getVideoCapabilities();
                    d.maxWidth = v.getSupportedWidths().getUpper();
                    d.maxHeight = v.getSupportedHeightsFor(d.maxWidth).getUpper();
                    if (v.isSizeSupported(3840, 2160))
                        d.fps4k = (int) Math.floor(v.getSupportedFrameRatesFor(3840, 2160).getUpper() + 0.01);
                } catch (RuntimeException ignored) {
                    // Has the type, but doesn't say what it can do with it
                }
                all.add(d);
            }
        }
        return all;
    }

    /** Whether the phone itself decodes that kind of sound */
    static boolean sound(String mime) {
        for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (c.isEncoder()) continue;
            for (String m : c.getSupportedTypes()) if (m.equalsIgnoreCase(mime)) return true;
        }
        return false;
    }

    /** Null: no decoder of that name */
    @Nullable
    static Boolean hardware(@Nullable String name) {
        if (name == null) return null;
        if (name.startsWith(Soft.NAME)) return false;
        for (MediaCodecInfo c : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos())
            if (c.getName().equalsIgnoreCase(name)) return hardware(c);
        return null;
    }

    static boolean hardware(MediaCodecInfo c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return c.isHardwareAccelerated();
        String n = c.getName().toLowerCase(Locale.ROOT);
        return !(n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.startsWith("omx.ffmpeg.")
                 || n.contains(".sw.") || n.contains("software"));
    }
}
