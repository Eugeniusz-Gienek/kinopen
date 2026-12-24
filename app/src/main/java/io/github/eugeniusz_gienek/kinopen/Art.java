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

import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.Map;

/**
 * Pictures that are next to the videos already, with the names Kodi and others give them: "Song-thumb.jpg" for "Song.mkv", or
 * "folder.jpg" for a folder with one film in it.
 */
final class Art {
    /** Wide ones first: that's how they're shown */
    private static final String[] KINDS = {"-thumb", "-landscape", "-fanart", "-poster", "-cover", ""};
    private static final String[] OF_FOLDER = {"landscape", "thumb", "fanart", "folder", "poster", "cover"};
    private static final String[] ENDS = {".jpg", ".jpeg", ".png", ".webp", ".tbn"};
    /** With more of them it doesn't say anything about one */
    private static final int FEW = 3;
    /** Nobody makes them that big for this */
    static final long MOST_BYTES = 12_000_000;

    private Art() { }

    static boolean is(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : ENDS) if (n.endsWith(e)) return true;
        return false;
    }

    /** There: the pictures in the same folder by their names in lower case. Videos: how many of them */
    @Nullable
    static <T> T find(String video, Map<String, T> there, int videos) {
        if (there.isEmpty()) return null;
        String n = video.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String name = dot > 0 ? n.substring(0, dot) : n;
        for (String k : KINDS) for (String e : ENDS) {
            T t = there.get(name + k + e);
            if (t != null) return t;
        }
        if (videos <= FEW) for (String k : OF_FOLDER) for (String e : ENDS) {
            T t = there.get(k + e);
            if (t != null) return t;
        }
        return null;
    }
}
