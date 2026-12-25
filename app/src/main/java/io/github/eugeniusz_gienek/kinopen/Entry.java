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

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;

/** One video or song in the queue or in a playlist */
final class Entry {
    final Uri uri;
    /** What the file is called */
    final String name;
    /** What a playlist calls it, or null */
    @Nullable final String title;
    /** 0: not known */
    final long ms;

    Entry(Uri uri, String name, @Nullable String title, long ms) {
        this.uri = uri;
        this.name = name;
        this.title = title;
        this.ms = ms;
    }

    static Entry of(Folders.Item i) {
        Facts f = Facts.known(i.key());
        return new Entry(i.uri(), i.name, null, f == null ? 0 : f.ms);
    }

    String shown() {
        return title == null ? name : title;
    }

    boolean isSound() {
        return Folders.isSound(name);
    }

    /** Null: it isn't a file in the phone's storage */
    @Nullable
    File file() {
        return "file".equals(uri.getScheme()) && uri.getPath() != null ? new File(uri.getPath()) : null;
    }

    JSONObject save() throws JSONException {
        return new JSONObject().put("u", uri.toString()).put("n", name).put("t", title).put("ms", ms);
    }

    static Entry load(JSONObject o) throws JSONException {
        return new Entry(Uri.parse(o.getString("u")), o.getString("n"), o.isNull("t") ? null : o.optString("t"), o.optLong("ms"));
    }
}
