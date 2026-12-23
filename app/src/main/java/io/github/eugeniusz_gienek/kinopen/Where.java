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

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The folders for the list of all videos. A folder goes with the one it's in, unless it's marked itself: that's enough for
 * "everything but these" and for "only these". Never changes, there's another one instead.
 */
final class Where {
    /** Of a folder with all that's in it */
    static final int NONE = 0, SOME = 1, ALL = 2;

    /** By path. Each one says something else than the folder above it */
    private final TreeMap<String, Boolean> marks;

    /** Everywhere */
    Where() {
        this(new TreeMap<>());
    }

    private Where(TreeMap<String, Boolean> marks) {
        this.marks = marks;
    }

    /** Are the videos right in this folder wanted? */
    boolean has(@Nullable String folder) {
        for (String p = folder; p != null; p = parent(p)) {
            Boolean mark = marks.get(p);
            if (mark != null) return mark;
        }
        return true;
    }

    /** Is there anything wanted in it, however far down? */
    boolean enters(String folder) {
        return has(folder) || below(folder, true);
    }

    int of(String folder) {
        boolean has = has(folder);
        return below(folder, !has) ? SOME : has ? ALL : NONE;
    }

    /** The folder with all that's in it */
    Where with(String folder, boolean wanted) {
        TreeMap<String, Boolean> now = new TreeMap<>(marks);
        now.keySet().removeIf(p -> p.equals(folder) || in(folder, p));
        Where w = new Where(now);
        if (w.has(folder) != wanted) now.put(folder, wanted);
        return w;
    }

    private boolean below(String folder, boolean wanted) {
        for (Map.Entry<String, Boolean> m : marks.entrySet()) if (m.getValue() == wanted && in(folder, m.getKey())) return true;
        return false;
    }

    private static boolean in(String folder, String path) {
        return path.startsWith(folder + "/");
    }

    @Nullable
    static String parent(String path) {
        int at = path.lastIndexOf('/');
        return at <= 0 ? null : path.substring(0, at);
    }

    /** Those that are marked as wanted, or as not wanted */
    List<String> marked(boolean wanted) {
        List<String> all = new ArrayList<>();
        for (Map.Entry<String, Boolean> m : marks.entrySet()) if (m.getValue() == wanted) all.add(m.getKey());
        return all;
    }

    /** Is there something in here that the other one doesn't have? */
    boolean wider(Where than, List<String> roots) {
        List<String> all = new ArrayList<>(roots);
        all.addAll(marks.keySet());
        all.addAll(than.marks.keySet());
        for (String p : all) if (has(p) && !than.has(p)) return true;
        return false;
    }

    String save() {
        return new JSONObject(marks).toString();
    }

    static Where load(@Nullable String saved) {
        TreeMap<String, Boolean> marks = new TreeMap<>();
        if (saved != null) try {
            JSONObject o = new JSONObject(saved);
            for (Iterator<String> i = o.keys(); i.hasNext(); ) {
                String path = i.next();
                marks.put(path, o.getBoolean(path));
            }
        } catch (JSONException e) {
            marks.clear();
        }
        return new Where(marks);
    }
}
