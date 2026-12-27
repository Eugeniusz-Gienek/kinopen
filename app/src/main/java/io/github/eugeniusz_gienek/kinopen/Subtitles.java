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

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.common.text.Cue;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Language;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Which subtitles there are for the video on the screen, which ones are chosen, and what they say right now.
 *
 * It goes on as somebody left it: whoever has switched them off doesn't get them with the next video either, and whoever has
 * chosen Polish ones gets those again. What was chosen for a video is remembered for that one. Main thread only.
 */
@OptIn(markerClass = UnstableApi.class)
final class Subtitles {
    interface Host {
        /** Null: there's no player yet */
        @Nullable MediaController player();

        /** Of the picture that's on the screen, in ms */
        long position();

        /** Something about them is different now */
        void subtitlesChanged();

        /** Something to know, in words */
        void tell(String what);
    }

    enum From { NOTHING, INSIDE, FILE }

    private static final String KEPT = "subtitles", ALL = "all", LAST = "last", OFF = "off", SOME = "on";
    private static final int MOST_KEPT = 300;
    /** Not longer than that without a look: a video can be slower than its clock */
    private static final long AGAIN_MS = 400;
    static final long STEP_MS = 100, MOST_MS = 10 * 60_000;
    /** The same film with 25 pictures in a second instead of 24, or the other way round. Such files drift away */
    private static final double SLOWER = 25 * 1001 / 24000.0;
    static final int STAYS = 0, LATER = 1, EARLIER = 2;

    private static final ExecutorService READERS = Later.pool("subtitles", 1);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Activity activity;
    private final Host host;
    private final Captions view;

    @Nullable private Uri uri;
    private String name = "";
    private From from = From.NOTHING;
    /** What was chosen for this video, by somebody and not by Kinopen */
    @Nullable private JSONObject kept;
    private SubFinder.Found found = new SubFinder.Found();
    private boolean looking, looked;
    @Nullable private SubFile file;
    @Nullable private Lines lines;
    @Nullable private byte[] content;
    /** Null: found out by itself */
    @Nullable private String charset;
    private String guessed = Encoding.UNICODE;
    private double perSecond;
    private long shift;
    private int drift;
    private boolean runs;
    private final Runnable next = this::again;
    /** From the old kind of subtitles inside of videos, which the player hands over when it's time */
    private List<Cue> handed = Collections.emptyList();

    Subtitles(Activity activity, Host host, Captions view) {
        this.activity = activity;
        this.host = host;
        this.view = view;
    }

    // ---- The video

    /** Another one, or the same one on a new screen */
    void video(Uri uri, String name) {
        boolean same = uri.equals(this.uri);
        this.name = name;
        if (same) {
            again();
            return;
        }
        this.uri = uri;
        found = new SubFinder.Found();
        looking = looked = false;
        file = null;
        lines = null;
        content = null;
        charset = null;
        perSecond = 0;
        handed = Collections.emptyList();
        kept = Memory.of(activity, key());
        shift = kept == null ? 0 : kept.optLong("shift");
        drift = kept == null ? STAYS : kept.optInt("drift");
        String what = kept == null ? "" : kept.optString("what");
        String last = last(activity);
        from = what.isEmpty() ? (last.equals(OFF) ? From.NOTHING : From.INSIDE) : what.equals(OFF) ? From.NOTHING : what.equals("file") ? From.FILE : From.INSIDE;
        choose(null, 0);
        if (from == From.FILE) {
            Uri of = Uri.parse(kept.optString("file"));
            charset = kept.has("charset") ? kept.optString("charset") : null;
            open(SubFile.of(of, kept.optString("name", String.valueOf(of.getLastPathSegment())), name, false), false);
        }
        // Nobody looks for the words of a song
        looked = Folders.isSound(name);
        // A server has enough to do with the beginning of the video. It's asked when that's there (see tracks)
        if (!looked && !Contract.isOurs(uri)) look(false);
        again();
        host.subtitlesChanged();
    }

    private String key() {
        return uri == null ? "" : Place.home(uri).toString();
    }

    /** The player has found out what's in the video */
    void tracks(Tracks tracks) {
        if (tracks.isEmpty() || uri == null) return;
        for (Tracks.Group g : tracks.getGroups()) if (g.getType() == C.TRACK_TYPE_VIDEO && g.length > 0 && g.getTrackFormat(0).frameRate > 1) {
            double fps = g.getTrackFormat(0).frameRate;
            boolean other = Math.abs(fps - perSecond) > 0.01;
            perSecond = fps;
            if (other && lines != null && lines.counted) read();
        }
        // The one from the last time. The others are up to the player, which goes by the language
        if (from == From.INSIDE && kept != null && kept.has("track") && !anyChosen(tracks)) {
            String track = kept.optString("track");
            for (Tracks.Group g : tracks.getGroups()) if (g.getType() == C.TRACK_TYPE_TEXT)
                for (int n = 0; n < g.length; n++) if (g.isTrackSupported(n) && track.equals(Inside.key(g.getTrackFormat(n)))) {
                    choose(g, n);
                    return;
                }
        }
        if (!looked && !looking) look(false);
        host.subtitlesChanged();
        again();
    }

    private boolean anyChosen(Tracks tracks) {
        MediaController c = host.player();
        if (c == null) return false;
        for (TrackSelectionOverride o : c.getTrackSelectionParameters().overrides.values())
            for (Tracks.Group g : tracks.getGroups()) if (g.getType() == C.TRACK_TYPE_TEXT && g.getMediaTrackGroup().equals(o.mediaTrackGroup)) return true;
        return false;
    }

    /** Tells the player which of its own ones it should read, if any */
    private void choose(@Nullable Tracks.Group group, int track) {
        MediaController c = host.player();
        if (c == null) return;
        TrackSelectionParameters now = c.getTrackSelectionParameters();
        TrackSelectionParameters.Builder b = now.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, from != From.INSIDE);
        String last = last(activity);
        if (last.isEmpty() || last.equals(OFF)) b.setPreferredTextLanguageAndRoleFlagsToCaptioningManagerSettings().setSelectUndeterminedTextLanguage(false);
        else if (last.equals(SOME)) b.setPreferredTextLanguages(wanted(activity).toArray(new String[0])).setSelectUndeterminedTextLanguage(true);
        else b.setPreferredTextLanguages(last).setSelectUndeterminedTextLanguage(false);
        if (group != null) b.setOverrideForType(new TrackSelectionOverride(group.getMediaTrackGroup(), track));
        TrackSelectionParameters next = b.build();
        if (!next.equals(now)) c.setTrackSelectionParameters(next);
    }

    /** The languages somebody understands, as far as Kinopen can tell. The one that was chosen last comes first */
    static Set<String> wanted(Context context) {
        Set<String> all = new LinkedHashSet<>();
        String last = last(context);
        if (!last.isEmpty() && !last.equals(OFF) && !last.equals(SOME)) all.add(last);
        String own = Language.now(context);
        if (!own.isEmpty()) all.add(own);
        android.os.LocaleList phones = Language.phones(context);
        for (int n = 0; n < phones.size(); n++) all.add(phones.get(n).toLanguageTag());
        return all;
    }

    // ---- The files beside it

    /** Fresh: also on a server, where the list would be a few minutes old otherwise */
    void look(boolean fresh) {
        Uri of = uri;
        if (of == null || looking) return;
        looking = true;
        String called = name;
        Context app = activity.getApplicationContext();
        List<String> languages = new ArrayList<>(wanted(app));
        READERS.execute(() -> {
            SubFinder.Found f = SubFinder.look(app, of, called, languages, fresh);
            main.post(() -> {
                if (!of.equals(uri)) return;
                looking = false;
                looked = true;
                found = f;
                if (!f.files.isEmpty()) Now.INSTANCE.note("files with subtitles: " + f.files.size());
                // Nobody has said anything about this video: the one beside it is there for a reason
                if (kept == null && file == null && !last(activity).equals(OFF)) {
                    SubFile best = SubFile.best(f.files, languages);
                    if (best != null) open(best, false);
                }
                host.subtitlesChanged();
            });
        });
    }

    /** Chosen: by somebody, so that's remembered */
    private void open(SubFile f, boolean chosen) {
        Uri of = uri;
        if (of == null) return;
        Context app = activity.getApplicationContext();
        List<String> hints = hints(f);
        String as = chosen ? null : charset;
        double fps = perSecond;
        READERS.execute(() -> {
            byte[] b = null;
            String why = null, letters = Encoding.UNICODE;
            Lines l = null;
            try {
                b = SubFinder.read(app, f.uri);
                letters = Encoding.guess(b, hints);
                // Can take a moment, so not on the main thread
                if (!SubFinder.isPictures(b)) l = Lines.read(Encoding.text(b, as == null ? letters : as), fps);
            } catch (IOException e) {
                why = e.getMessage() == null ? String.valueOf(e) : e.getMessage();
            }
            byte[] got = b;
            String problem = why, guess = letters;
            Lines all = l;
            main.post(() -> {
                if (!of.equals(uri)) return;
                if (all == null) {
                    // Gone since the last time, or something else: then as if nobody had chosen it
                    host.tell(got == null ? activity.getString(R.string.sub_not_opened, f.name, problem)
                              : activity.getString(SubFinder.isPictures(got) ? R.string.sub_pictures : R.string.sub_unreadable, f.name));
                    if (!chosen) nothingChosen();
                    return;
                }
                boolean another = file == null || !file.uri.equals(f.uri);
                file = f;
                content = got;
                guessed = guess;
                charset = as;
                lines = all;
                from = From.FILE;
                if (chosen) {
                    // The times were for the other one
                    if (another) {
                        shift = 0;
                        drift = STAYS;
                    }
                    keep(f.language == null ? SOME : f.language);
                }
                choose(null, 0);
                Now.INSTANCE.note("subtitles from " + f.name + ": " + all.all.size() + " lines, " + letters());
                // Meanwhile it's known how many pictures there are in a second
                if (all.counted && Math.abs(fps - perSecond) > 0.01) read();
                again();
                host.subtitlesChanged();
            });
        });
    }

    private void nothingChosen() {
        kept = null;
        charset = null;
        from = last(activity).equals(OFF) ? From.NOTHING : From.INSIDE;
        choose(null, 0);
        host.subtitlesChanged();
    }

    private List<String> hints(SubFile f) {
        List<String> hints = new ArrayList<>();
        if (f.language != null) hints.add(f.language);
        for (String w : wanted(activity)) hints.add(Locale.forLanguageTag(w).getLanguage());
        return hints;
    }

    @Nullable
    private Lines parse() {
        return content == null ? null : Lines.read(Encoding.text(content, letters()), perSecond);
    }

    private void read() {
        if (file == null) return;
        Lines l = parse();
        if (l != null) lines = l;
        again();
        host.subtitlesChanged();
    }

    // ---- What somebody wants

    void off() {
        from = From.NOTHING;
        file = null;
        lines = null;
        keep(OFF);
        choose(null, 0);
        again();
        host.subtitlesChanged();
    }

    void inside(Tracks.Group group, int track) {
        boolean another = from != From.INSIDE;
        from = From.INSIDE;
        file = null;
        lines = null;
        if (another) {
            shift = 0;
            drift = STAYS;
        }
        String language = group.getTrackFormat(track).language;
        JSONObject o = keep(language == null || language.equals(C.LANGUAGE_UNDETERMINED) ? SOME : language);
        try {
            o.put("track", Inside.key(group.getTrackFormat(track)));
        } catch (JSONException ignored) {
            // Then the language has to do
        }
        Memory.put(activity, key(), o);
        choose(group, track);
        again();
        host.subtitlesChanged();
    }

    void file(SubFile f) {
        open(f, true);
    }

    /** From Android's own page for files */
    void picked(Uri of) {
        try {
            activity.getContentResolver().takePersistableUriPermission(of, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            Now.INSTANCE.note("this file is only there for now: " + e.getMessage());
        }
        Context app = activity.getApplicationContext();
        String video = name;
        READERS.execute(() -> {
            SubFile f = SubFile.of(of, SubFinder.nameOf(app, of), video, true);
            main.post(() -> open(f, true));
        });
    }

    /** Back into order: what's kept for this video, and for the ones to come */
    private JSONObject keep(String last) {
        prefs(activity).edit().putString(LAST, last).apply();
        return keep();
    }

    private JSONObject keep() {
        JSONObject o = new JSONObject();
        try {
            o.put("what", from == From.NOTHING ? OFF : from == From.FILE ? "file" : "inside");
            if (from == From.FILE && file != null) {
                o.put("file", file.uri.toString()).put("name", file.name);
                if (charset != null) o.put("charset", charset);
            }
            if (from == From.INSIDE && kept != null && kept.has("track")) o.put("track", kept.getString("track"));
            if (shift != 0) o.put("shift", shift);
            if (drift != STAYS) o.put("drift", drift);
        } catch (JSONException ignored) {
            // Nothing of that can go wrong
        }
        kept = o;
        Memory.put(activity, key(), o);
        return o;
    }

    void shift(long by) {
        shift = by == 0 ? 0 : Math.max(-MOST_MS, Math.min(MOST_MS, shift + by));
        keep();
        again();
        host.subtitlesChanged();
    }

    void drift(int how) {
        drift = how;
        keep();
        again();
        host.subtitlesChanged();
    }

    /** Null: as Kinopen thinks */
    void charset(@Nullable String c) {
        String before = charset;
        charset = c;
        Lines l = file == null ? null : parse();
        if (l == null) {
            // With these letters it isn't even one with subtitles
            charset = before;
            return;
        }
        lines = l;
        keep();
        again();
        host.subtitlesChanged();
    }

    // ---- What there is, for the buttons

    From from() {
        return from;
    }

    @Nullable
    SubFile file() {
        return file;
    }

    SubFinder.Found found() {
        return found;
    }

    boolean looking() {
        return looking;
    }

    long shift() {
        return shift;
    }

    int drift() {
        return drift;
    }

    @Nullable
    String charset() {
        return charset;
    }

    /** What it's read with */
    String letters() {
        return charset == null ? guessed : charset;
    }

    /** Whether there's anything to choose from */
    boolean any() {
        if (file != null || !found.files.isEmpty() || found.locked != null) return true;
        MediaController c = host.player();
        return c != null && c.getCurrentTracks().containsType(C.TRACK_TYPE_TEXT);
    }

    /** Whether there are some on the screen, or would be if somebody said something */
    boolean on() {
        if (from == From.FILE) return lines != null;
        MediaController c = host.player();
        return from == From.INSIDE && c != null && c.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_TEXT);
    }

    /** The one that's chosen of those in the video, by somebody or by the player */
    @Nullable
    private Inside.Track inside() {
        MediaController c = host.player();
        if (c == null || uri == null) return null;
        for (Tracks.Group g : c.getCurrentTracks().getGroups()) if (g.getType() == C.TRACK_TYPE_TEXT && g.isSelected())
            for (int n = 0; n < g.length; n++) if (g.isTrackSelected(n)) return Inside.of(uri, g.getTrackFormat(n));
        return null;
    }

    // ---- What they say right now

    /** On: the screen is there */
    void run(boolean on) {
        runs = on;
        main.removeCallbacks(next);
        if (on) again();
    }

    /** From the player, if it's the old kind */
    void handed(List<Cue> cues) {
        handed = cues;
        again();
    }

    /** Whatever has changed: the place, the speed, the choice, or it's just time for the next one */
    void again() {
        main.removeCallbacks(next);
        if (!runs) return;
        double times = from != From.FILE || drift == STAYS ? 1 : drift == LATER ? 1 / SLOWER : SLOWER;
        long at = Math.round((host.position() - shift) / times), then = -1;
        List<Captions.Item> now = new ArrayList<>();
        if (from == From.FILE && lines != null) {
            for (Lines.Line l : lines.at(at)) now.add(Captions.Item.of(l));
            then = lines.next(at);
        } else if (from == From.INSIDE) {
            Inside.Track t = inside();
            if (t != null) {
                for (Cue c : t.at(at * 1000)) now.add(Captions.Item.from(c));
                then = t.next(at * 1000);
                if (then >= 0) then = then / 1000 + 1;
            } else for (Cue c : handed) now.add(Captions.Item.from(c));
        }
        view.show(now);
        MediaController c = host.player();
        if (c == null || !c.isPlaying()) return;
        float speed = Math.max(0.1f, c.getPlaybackParameters().speed);
        long wait = then < 0 ? AGAIN_MS : Math.round((then - at) * times / speed);
        main.postDelayed(next, Math.max(10, Math.min(AGAIN_MS, wait)));
    }

    // ---- Kept

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(KEPT, Context.MODE_PRIVATE);
    }

    /** What somebody has chosen last: a language, off, or just some. Empty: nothing yet */
    static String last(Context context) {
        return prefs(context).getString(LAST, "");
    }

    static void last(Context context, String what) {
        prefs(context).edit().putString(LAST, what).apply();
    }

    /** For each video. Those that nobody has touched for the longest time go first */
    static final class Memory {
        private Memory() { }

        private static JSONArray all(Context context) {
            try {
                return new JSONArray(prefs(context).getString(ALL, "[]"));
            } catch (JSONException e) {
                return new JSONArray();
            }
        }

        @Nullable
        static JSONObject of(Context context, String video) {
            JSONArray a = all(context);
            for (int n = 0; n < a.length(); n++) {
                JSONObject o = a.optJSONObject(n);
                if (o != null && Objects.equals(video, o.optString("video"))) return o;
            }
            return null;
        }

        static void put(Context context, String video, @Nullable JSONObject what) {
            JSONArray a = all(context), next = new JSONArray();
            try {
                if (what != null) next.put(what.put("video", video));
            } catch (JSONException e) {
                return;
            }
            for (int n = 0; n < a.length() && next.length() < MOST_KEPT; n++) {
                JSONObject o = a.optJSONObject(n);
                if (o != null && !Objects.equals(video, o.optString("video"))) next.put(o);
            }
            prefs(context).edit().putString(ALL, next.toString()).apply();
        }
    }
}
