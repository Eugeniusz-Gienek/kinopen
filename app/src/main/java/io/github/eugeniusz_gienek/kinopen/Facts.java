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
import androidx.media3.common.ParserException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.inspector.MetadataRetriever;

import com.google.common.util.concurrent.ListenableFuture;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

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
    /** What it's called, from a file next to it, or null */
    @Nullable final String title;
    /** It couldn't be read this time. Another time it may work, so nobody should remember it */
    final boolean notNow;

    private Facts(@Nullable String picture, @Nullable String sound, int pixels, int decodedBy, long ms) {
        this(picture, sound, pixels, decodedBy, ms, null, false);
    }

    private Facts(@Nullable String picture, @Nullable String sound, int pixels, int decodedBy, long ms, @Nullable String title, boolean notNow) {
        this.picture = picture;
        this.sound = sound;
        this.pixels = pixels;
        this.decodedBy = decodedBy;
        this.ms = ms;
        this.title = title;
        this.notNow = notNow;
    }

    private Facts with(@Nullable String title, boolean notNow) {
        return new Facts(picture, sound, pixels, decodedBy, ms, title, notNow || this.notNow);
    }

    private static final Facts UNREADABLE = new Facts(null, null, 0, NOBODY, 0), NOT_NOW = new Facts(null, null, 0, NOBODY, 0, null, true);

    boolean unreadable() {
        return picture == null && sound == null;
    }

    /** "4K", "HDR", "4K HDR", or null for an ordinary one */
    @Nullable
    String mark() {
        return picture == null ? null : Tech.mark(picture);
    }

    // ---- Reading them

    /** Not on the main thread. A file that can't be read has no facts, which is one, too */
    static Facts read(Context context, Uri uri) {
        try (MetadataRetriever r = new MetadataRetriever.Builder(context, MediaItem.fromUri(uri))
                .setMediaSourceFactory(new DefaultMediaSourceFactory(Reading.from(context), Files.forFacts())).build()) {
            ListenableFuture<TrackGroupArray> tracks = r.retrieveTrackGroups();
            ListenableFuture<Long> length = r.retrieveDurationUs();
            return of(context, tracks.get(WAIT_S, TimeUnit.SECONDS), length.get(WAIT_S, TimeUnit.SECONDS));
        } catch (ExecutionException e) {
            return isTheFile(e) ? UNREADABLE : NOT_NOW;
        } catch (TimeoutException e) {
            return NOT_NOW;
        } catch (RuntimeException e) {
            return UNREADABLE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return NOT_NOW;
        }
    }

    /** The file itself is the problem, and not the way to it: a server that's away, or one that doesn't let this user read it */
    private static boolean isTheFile(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof ParserException) return true;
            if (c instanceof IOException) return false;
        }
        return true;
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
            return new JSONObject().put("p", picture).put("s", sound).put("n", pixels).put("d", decodedBy).put("ms", ms).put("t", title).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    static Facts load(String saved) {
        Facts f = loadOrNull(saved);
        return f == null ? UNREADABLE : f;
    }

    /** Null: that's not what somebody has saved */
    @Nullable
    static Facts loadOrNull(String saved) {
        try {
            JSONObject o = new JSONObject(saved);
            if (!o.has("n")) return null;
            return new Facts(o.isNull("p") ? null : o.getString("p"), o.isNull("s") ? null : o.getString("s"),
                             o.optInt("n"), o.optInt("d"), o.optLong("ms"), o.isNull("t") ? null : o.getString("t"), false);
        } catch (JSONException e) {
            return null;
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

    /** They have to be asked again */
    static void clear() {
        KNOWN.evictAll();
    }

    /** Just this one has to be asked again */
    static void forget(Context context, String origin, String key) {
        KNOWN.remove(origin + key);
        Kept.forgetFacts(context, origin, key);
    }

    static void remember(String key, Facts facts) {
        if (!facts.notNow) KNOWN.put(key, facts);
    }

    /** On the main thread, as is the answer */
    static void ask(Context context, String key, Uri uri, Then then) {
        ask(context, key, app -> read(app, uri), then);
    }

    /**
     * For a video on a server: what's kept from another time, or else from there, if it may be asked now. Still: whether
     * somebody still wants to know about this address when it's its turn. If not, there's no answer. Nfo: what's next to it
     */
    static void ask(Context context, String origin, String key, Uri uri, @Nullable Uri nfo, boolean mayAsk, Predicate<String> still, Then then) {
        ask(context, origin + key, app -> {
            Facts f = Kept.facts(app, origin, key);
            if (f != null) {
                last(app, origin, uri, f, false);
                return f;
            }
            if (!mayAsk || !still.test(uri.toString())) return null;
            f = read(app, uri);
            if (nfo != null) f = titled(app, f, nfo, String.valueOf(uri.getLastPathSegment()));
            Kept.facts(app, origin, key, f);
            last(app, origin, uri, f, true);
            return f;
        }, then);
    }

    // ---- For lists that only have the address of a video on a server, and not which version of it is there

    private static final String LAST = "last|";

    private static void last(Context app, String origin, Uri uri, Facts f, boolean fresh) {
        if (f.notNow) return;
        remember(LAST + uri, f);
        if (fresh || !Kept.hasFacts(app, origin, Previews.key(uri))) Kept.facts(app, origin, Previews.key(uri), f);
    }

    /** What was found out about it when its folder was shown. The server isn't asked. If nothing is known there's no answer */
    static void last(Context context, Uri uri, Then then) {
        if (!Contract.isFile(uri) || Contract.isLink(uri)) return;
        ask(context, LAST + uri, app -> {
            String origin = Previews.origin(app, uri);
            return origin == null ? null : Kept.facts(app, origin, Previews.key(uri));
        }, then);
    }

    private static Facts titled(Context app, Facts f, Uri nfo, String name) {
        try {
            return f.with(Nfo.title(Reading.whole(app, nfo, Nfo.MOST_BYTES), name), false);
        } catch (IOException | RuntimeException e) {
            // Maybe the next time
            return f.with(null, true);
        }
    }

    private interface Finder {
        /** Null: nobody will get an answer */
        @Nullable
        Facts find(Context app);
    }

    private static void ask(Context context, String key, Finder finder, Then then) {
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
            Facts f = finder.find(app);
            if (f != null) remember(key, f);
            MAIN.post(() -> {
                List<Then> waiting = ASKED.remove(key);
                if (waiting != null && f != null) for (Then t : waiting) t.ready(f);
            });
        });
    }
}
