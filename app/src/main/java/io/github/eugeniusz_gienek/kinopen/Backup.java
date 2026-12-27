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

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Language;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/** All settings in one piece, with the servers of the add-on if there's one. It only leaves the phone sealed with a password */
final class Backup {
    private static final String VERSION = "version", CHOICES = "choices", DELAYS = "sound_delays", SERVERS = "servers", LANGUAGE = "language",
            QUEUE = "queue", PLAYLISTS = "playlists", LOOK = "subtitles";

    /** What came back */
    static final class Back {
        /** -1: there are servers in it, but nobody to take them */
        int servers;
        /** Not set yet: that makes the pages anew. Null: the file is from before there was a choice */
        @Nullable String language;
    }

    private Backup() { }

    static byte[] all(Context context) throws JSONException {
        JSONObject o = new JSONObject().put(VERSION, 1).put(CHOICES, Choices.save(context)).put(DELAYS, SoundDelay.save(context))
                .put(LANGUAGE, Language.now(context)).put(PLAYLISTS, Playlists.backup(context)).put(QUEUE, queue(context, null));
        JSONObject look = CaptionLook.save(context);
        if (look != null) o.put(LOOK, look);
        String servers = servers(context, Contract.GIVE_ALL, null).getString(Contract.ALL);
        if (servers != null) o.put(SERVERS, servers);
        return o.toString().getBytes(StandardCharsets.UTF_8);
    }

    static Back back(Context context, byte[] all) throws JSONException {
        JSONObject o = new JSONObject(new String(all, StandardCharsets.UTF_8));
        Choices.load(context, o.getJSONObject(CHOICES));
        SoundDelay.load(context, o.getJSONObject(DELAYS));
        CaptionLook.load(context, o.optJSONObject(LOOK));
        if (o.has(PLAYLISTS)) Playlists.back(context, o.getJSONArray(PLAYLISTS));
        if (o.has(QUEUE)) queue(context, o.getJSONObject(QUEUE));
        Back b = new Back();
        b.language = o.has(LANGUAGE) ? o.getString(LANGUAGE) : null;
        String servers = o.optString(SERVERS);
        if (!servers.isEmpty()) {
            Bundle more = new Bundle();
            more.putString(Contract.ALL, servers);
            b.servers = servers(context, Contract.TAKE_ALL, more).getInt(Contract.COUNT, -1);
        }
        return b;
    }

    /** Gives it, or takes it back if there's one. The queue belongs to the main thread */
    @Nullable
    private static JSONObject queue(Context context, @Nullable JSONObject back) throws JSONException {
        FutureTask<JSONObject> task = new FutureTask<>(() -> {
            if (back == null) return Queue.of(context).backup();
            Queue.of(context).back(back);
            return null;
        });
        if (Looper.myLooper() == Looper.getMainLooper()) task.run();
        else new Handler(Looper.getMainLooper()).post(task);
        try {
            return task.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof JSONException) throw (JSONException) e.getCause();
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Empty without the add-on, or with one that can't do it yet */
    private static Bundle servers(Context context, String what, @Nullable Bundle more) {
        if (!Addon.works(context)) return Bundle.EMPTY;
        try {
            Bundle b = context.getContentResolver().call(new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(Contract.ADDON).build(), what, null, more);
            return b == null ? Bundle.EMPTY : b;
        } catch (RuntimeException e) {
            return Bundle.EMPTY;
        }
    }
}
