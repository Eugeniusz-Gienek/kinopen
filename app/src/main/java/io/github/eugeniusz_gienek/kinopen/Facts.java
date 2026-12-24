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
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.inspector.MetadataRetriever;

import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * What kind of video a file is, without playing it. It's read by the player's own means, so it's right about who will
 * decode it. That takes a moment for each file: they're read when they come into view, and remembered.
 */
@OptIn(markerClass = UnstableApi.class)
final class Facts {
    static final int NOBODY = 0, HARDWARE = 1, SOFTWARE = 2;
    private static final int WAIT_S = 20, KEEP = 20_000;

    /** "3840×1632 · 50 fps · H.264 4:4:4", or null: there's none, or nothing could be read */
    @Nullable final String picture;
    /** "FLAC 2.0", or null */
    @Nullable final String sound;
    final int pixels, decodedBy;
    final long ms;

    private Facts(@Nullable String picture, @Nullable String sound, int pixels, int decodedBy, long ms) {
        this.picture = picture;
        this.sound = sound;
        this.pixels = pixels;
        this.decodedBy = decodedBy;
        this.ms = ms;
    }

    private static final Facts UNREADABLE = new Facts(null, null, 0, NOBODY, 0);

    boolean unreadable() {
        return picture == null && sound == null;
    }

    // ---- Reading them

    /** Not on the main thread. A file that can't be read has no facts, which is one, too */
    static Facts read(Context context, Uri uri) {
        try (MetadataRetriever r = new MetadataRetriever.Builder(context, MediaItem.fromUri(uri))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(Reading.from(context), Files.forFacts())).build()) {
            ListenableFuture<TrackGroupArray> tracks = r.retrieveTrackGroups();
            ListenableFuture<Long> length = r.retrieveDurationUs();
            return of(context, tracks.get(WAIT_S, TimeUnit.SECONDS), length.get(WAIT_S, TimeUnit.SECONDS));
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            return UNREADABLE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return UNREADABLE;
        }
    }

    private static Facts of(Context context, TrackGroupArray tracks, long lengthUs) {
        Format video = null, audio = null;
        int sounds = 0;
        for (int n = 0; n < tracks.length; n++) {
            Format f = tracks.get(n).getFormat(0);
            if (video == null && MimeTypes.isVideo(f.sampleMimeType)) video = f;
            if (!MimeTypes.isAudio(f.sampleMimeType)) continue;
            if (audio == null) audio = f;
            sounds++;
        }
        String sound = audio == null ? null : Tech.sound(audio) + (sounds > 1 ? " +" + (sounds - 1) : "");
        long ms = lengthUs == C.TIME_UNSET ? 0 : lengthUs / 1000;
        return video == null ? new Facts(null, sound, 0, NOBODY, ms)
                : new Facts(Tech.picture(video), sound, Math.max(0, video.width) * Math.max(0, video.height), Renderers.decodedBy(context, video), ms);
    }

    // ---- For the list of all videos

    String save() {
        try {
            return new JSONObject().put("p", picture).put("s", sound).put("n", pixels).put("d", decodedBy).put("ms", ms).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    static Facts load(String saved) {
        try {
            JSONObject o = new JSONObject(saved);
            return new Facts(o.isNull("p") ? null : o.getString("p"), o.isNull("s") ? null : o.getString("s"),
                             o.optInt("n"), o.optInt("d"), o.optLong("ms"));
        } catch (JSONException e) {
            return UNREADABLE;
        }
    }

    // ---- For lists

    interface Then {
        void ready(@NonNull Facts facts);
    }

    private static final LruCache<String, Facts> KNOWN = new LruCache<>(KEEP);
    /** Asked for and not there yet. Only for the main thread */
    private static final Map<String, List<Then>> ASKED = new HashMap<>();
    private static final ExecutorService READERS = Later.pool("facts", 3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The key says which file it is, and changes with its content */
    @Nullable
    static Facts known(String key) {
        return KNOWN.get(key);
    }

    static void remember(String key, Facts facts) {
        KNOWN.put(key, facts);
    }

    /** On the main thread, as is the answer */
    static void ask(Context context, String key, Uri uri, Then then) {
        Facts known = known(key);
        if (known != null) {
            then.ready(known);
            return;
        }
        List<Then> others = ASKED.get(key);
        if (others != null) {
            others.add(then);
            return;
        }
        List<Then> all = new ArrayList<>();
        all.add(then);
        ASKED.put(key, all);
        Context app = context.getApplicationContext();
        READERS.execute(() -> {
            Facts f = read(app, uri);
            remember(key, f);
            MAIN.post(() -> {
                List<Then> waiting = ASKED.remove(key);
                if (waiting != null) for (Then t : waiting) t.ready(f);
            });
        });
    }
}
