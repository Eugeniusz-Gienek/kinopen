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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.UUID;

/** How to get to a server, with everything it wants to know */
final class Server {
    static final String SFTP = "sftp", SMB = "smb", DAV = "webdav", NFS = "nfs";
    /** Not one of the list, just for a video that has an address of its own */
    static final String LINK = "link";

    String id = UUID.randomUUID().toString(), kind = SFTP, name = "", address = "", user = "", password = "";
    /** 0: the usual one */
    int port;
    /** For NFS the user is a number, or two with the group: "1000:100". For SFTP: the content of a key file, what it's called, and the passphrase that opens it */
    String key = "", keyName = "", passphrase = "";
    /** Where to start. Empty: the user's own folder, or all there is */
    String folder = "";
    /** SFTP: what the server identified itself with the first time (base64). It has to be the same from then on */
    String identity = "";

    JSONObject save() throws JSONException {
        return new JSONObject().put("id", id).put("kind", kind).put("name", name).put("address", address).put("port", port)
                .put("user", user).put("password", password).put("key", key).put("keyName", keyName).put("passphrase", passphrase)
                .put("folder", folder).put("identity", identity);
    }

    static Server link(String address) {
        Server s = new Server();
        s.id = s.kind = LINK;
        s.id += " " + address;
        s.address = address;
        return s;
    }

    static Server load(JSONObject o) {
        Server s = new Server();
        s.id = o.optString("id", s.id);
        s.kind = o.optString("kind", SFTP);
        s.name = o.optString("name");
        s.address = o.optString("address");
        s.port = o.optInt("port");
        s.user = o.optString("user");
        s.password = o.optString("password");
        s.key = o.optString("key");
        s.keyName = o.optString("keyName");
        s.passphrase = o.optString("passphrase");
        s.folder = o.optString("folder");
        s.identity = o.optString("identity");
        return s;
    }

    int realPort() {
        return port > 0 ? port : SMB.equals(kind) ? 445 : NFS.equals(kind) ? 2049 : 22;
    }

    String title() {
        return name.isEmpty() ? address : name;
    }

    /** "sftp://me@192.168.0.10/Videos", never with anything secret */
    @NonNull
    String about() {
        if (DAV.equals(kind)) return address;
        return kind + "://" + (user.isEmpty() ? "" : user + "@") + (address.contains(":") ? "[" + address + "]" : address) + (port > 0 ? ":" + port : "")
               + (folder.isEmpty() || folder.startsWith("/") ? folder : "/" + folder);
    }

    /**
     * From an address as people copy it from other places: "sftp://me@nas:2222/srv/videos", "\\nas\Videos\Clips" or just "nas".
     * What the form has on its own stays as it is there
     */
    void typed(String all) {
        String a = all.trim();
        int at = a.indexOf("://");
        if (at >= 0) a = a.substring(at + 3);
        a = a.replaceFirst("^[/\\\\]+", "");
        String rest = "";
        for (int n = 0; n < a.length(); n++) if (a.charAt(n) == '/' || a.charAt(n) == '\\') {
            rest = a.substring(n);
            a = a.substring(0, n);
            break;
        }
        at = a.lastIndexOf('@');
        if (at >= 0) {
            // Never a password: one that's in an address has been seen by too many already
            if (user.isEmpty()) user = a.substring(0, at).replaceFirst(":.*", "");
            a = a.substring(at + 1);
        }
        // "[fe80::1]:22", but "fe80::1" has no port
        at = a.lastIndexOf(':');
        if (at > 0 && (a.indexOf(':') == at || a.charAt(at - 1) == ']') && a.substring(at + 1).matches("\\d{1,5}")) {
            if (port == 0) port = Integer.parseInt(a.substring(at + 1));
            a = a.substring(0, at);
        }
        // "nas:/srv/videos", as it's written for NFS
        if (a.endsWith(":") && a.indexOf(':') == a.length() - 1) a = a.substring(0, a.length() - 1);
        if (a.startsWith("[") && a.endsWith("]")) a = a.substring(1, a.length() - 1);
        address = a;
        // With SFTP it's from the top of the server, with SMB it starts with the share
        String path = join(rest, "");
        if (folder.isEmpty() && !path.isEmpty()) folder = SFTP.equals(kind) || NFS.equals(kind) ? "/" + path : path;
    }

    /** Always the same for the same address and user, and nobody can tell from it which ones they are */
    String origin() {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest((kind + "|" + address + "|" + port + "|" + user).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int n = 0; n < 12; n++) b.append(String.format(Locale.ROOT, "%02x", h[n]));
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The same from the top, or null if one has to ask the server for that */
    @Nullable
    String start() {
        return DAV.equals(kind) ? null : SMB.equals(kind) ? "/" + join(folder, "") : NFS.equals(kind) ? clean(folder) : folder.startsWith("/") ? clean(folder) : null;
    }

    /** From the top: "/srv/videos" for "/srv//clips/../videos/", and "/" for the top itself */
    static String clean(String path) {
        ArrayDeque<String> parts = new ArrayDeque<>();
        for (String part : path.split("/")) {
            if (part.equals("..")) parts.pollLast();
            else if (!part.isEmpty() && !part.equals(".")) parts.addLast(part);
        }
        return "/" + String.join("/", parts);
    }

    /** Parts of a path without empty ones in between, and without a way out of it */
    static String join(String a, String b) {
        StringBuilder s = new StringBuilder();
        for (String part : (a.replace('\\', '/') + "/" + b).split("/"))
            if (!part.isEmpty() && !part.equals(".") && !part.equals("..")) s.append(s.length() == 0 ? "" : "/").append(part);
        return s.toString();
    }
}
