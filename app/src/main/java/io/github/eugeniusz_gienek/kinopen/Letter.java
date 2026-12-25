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

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/** One of the letters next to a long list, and where in the list its names begin */
final class Letter {
    /** For names that begin with a digit or something else */
    private static final String OTHERS = "#";

    final String is;
    final int at;
    /** Folders are at the top and have letters of their own */
    final boolean folder;

    private Letter(String is, int at, boolean folder) {
        this.is = is;
        this.at = at;
        this.folder = folder;
    }

    /** The ones there are, in the order of the list. If there are only folders, they're nothing special */
    static List<Letter> of(int count, IntFunction<String> name, IntPredicate folder) {
        boolean folders = false, videos = false;
        for (int n = 0; n < count; n++) {
            if (folder.test(n)) folders = true;
            else videos = true;
        }
        List<Letter> all = new ArrayList<>();
        Set<String> seenFolders = new HashSet<>(), seen = new HashSet<>();
        for (int n = 0; n < count; n++) {
            boolean apart = folders && videos && folder.test(n);
            String is = first(name.apply(n));
            if ((apart ? seenFolders : seen).add(is)) all.add(new Letter(is, n, apart));
        }
        return all;
    }

    /** "Łzy" is with the L, and "[4K] Song" with the others */
    static String first(String name) {
        for (int n = 0; n < name.length(); n++) {
            char c = name.charAt(n);
            if (Character.isWhitespace(c)) continue;
            return Character.isLetter(c) ? String.valueOf(Folders.plain(c)).toUpperCase(Locale.ROOT) : OTHERS;
        }
        return OTHERS;
    }

    @NonNull
    @Override
    public String toString() {
        return (folder ? "/" : "") + is + at;
    }
}
