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
package io.github.eugeniusz_gienek.kinopen.network;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;

/** The servers somebody has set up. All of it is locked away (see Safe) */
final class Servers {
    private Servers() { }

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), "servers"));
    }

    static synchronized List<Server> all(Context context) {
        List<Server> all = new ArrayList<>();
        AtomicFile f = file(context);
        if (!f.getBaseFile().exists()) return all;
        try {
            JSONArray a = new JSONArray(new String(Safe.unlock(f.readFully()), StandardCharsets.UTF_8));
            for (int n = 0; n < a.length(); n++) all.add(Server.load(a.getJSONObject(n)));
        } catch (IOException | GeneralSecurityException | JSONException e) {
            // The phone's safe was emptied, for example. Nobody can open it anymore
            Log.w("KinopenNetwork", "The servers can't be read", e);
        }
        return all;
    }

    @Nullable
    static Server one(Context context, @Nullable String id) {
        for (Server s : all(context)) if (s.id.equals(id)) return s;
        return null;
    }

    static synchronized void put(Context context, Server server) throws IOException {
        List<Server> all = all(context);
        put(all, server);
        write(context, all);
        Connections.forget(server.id);
    }

    private static void put(List<Server> all, Server server) {
        int at = 0;
        while (at < all.size() && !all.get(at).id.equals(server.id)) at++;
        if (at < all.size()) all.set(at, server);
        else all.add(server);
    }

    static synchronized void remove(Context context, String id) throws IOException {
        List<Server> all = all(context);
        all.removeIf(s -> s.id.equals(id));
        write(context, all);
        Connections.forget(id);
    }

    static synchronized String save(Context context) throws JSONException {
        JSONArray a = new JSONArray();
        for (Server s : all(context)) a.put(s.save());
        return a.toString();
    }

    /** One that's there already is replaced, the others stay */
    static synchronized int add(Context context, String saved) throws JSONException, IOException {
        JSONArray a = new JSONArray(saved);
        List<Server> all = all(context);
        for (int n = 0; n < a.length(); n++) {
            Server s = Server.load(a.getJSONObject(n));
            put(all, s);
            Connections.forget(s.id);
        }
        if (a.length() > 0) write(context, all);
        return a.length();
    }

    private static void write(Context context, List<Server> all) throws IOException {
        AtomicFile f = file(context);
        FileOutputStream out = null;
        try {
            JSONArray a = new JSONArray();
            for (Server s : all) a.put(s.save());
            byte[] locked = Safe.lock(a.toString().getBytes(StandardCharsets.UTF_8));
            out = f.startWrite();
            out.write(locked);
            f.finishWrite(out);
        } catch (GeneralSecurityException | JSONException | IOException e) {
            if (out != null) f.failWrite(out);
            throw new IOException(e);
        }
        context.getContentResolver().notifyChange(io.github.eugeniusz_gienek.kinopen.common.Contract.servers(), null);
    }
}
