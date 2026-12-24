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

import android.util.Xml;

import androidx.annotation.Nullable;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** WebDAV: files over the web, as Nextcloud and many network drives have them */
final class Dav extends Connection {
    private static final String WANTED = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop>"
                                         + "<d:resourcetype/><d:getcontentlength/><d:getlastmodified/></d:prop></d:propfind>";
    private static final String DAV = "DAV:";

    private final OkHttpClient client;
    private final HttpUrl base;
    @Nullable private final String login;

    Dav(Server s) throws IOException {
        HttpUrl url = HttpUrl.parse(address(s.address));
        if (url == null) throw new Problem(Problem.What.REACH, s.address);
        base = url;
        login = s.user.isEmpty() ? null : Credentials.basic(s.user, s.password, StandardCharsets.UTF_8);
        client = new OkHttpClient.Builder().connectTimeout(PATIENCE_MS, TimeUnit.MILLISECONDS).readTimeout(PATIENCE_MS * 2, TimeUnit.MILLISECONDS)
                // To where it leads, but the password only goes to where it was meant for
                .followRedirects(true).followSslRedirects(false)
                // One that nobody has used for a while may be gone without a word. A new one is quicker than finding out
                .connectionPool(new ConnectionPool(4, 5, TimeUnit.SECONDS)).build();
        // Nothing is open here all the time, so this is how one sees if it works
        ask(base, 0);
    }

    /** As people type it */
    static String address(String typed) {
        String a = typed.trim();
        if (a.startsWith("dav://") || a.startsWith("webdav://")) return "http" + a.substring(a.indexOf(':'));
        if (a.startsWith("davs://") || a.startsWith("webdavs://")) return "https" + a.substring(a.indexOf(':'));
        return a.contains("://") ? a : "https://" + a;
    }

    private HttpUrl url(String path, boolean folder) {
        HttpUrl.Builder b = base.newBuilder();
        // Its last one is empty if it ends with a slash
        List<String> there = base.pathSegments();
        if (there.get(there.size() - 1).isEmpty()) b.removePathSegment(there.size() - 1);
        if (!path.isEmpty()) for (String s : path.split("/")) b.addPathSegment(s);
        if (folder) b.addPathSegment("");
        return b.build();
    }

    private Request.Builder request(HttpUrl url) {
        Request.Builder b = new Request.Builder().url(url).header("User-Agent", "Kinopen Network");
        return login == null ? b : b.header("Authorization", login);
    }

    private static Problem why(int code, String says) {
        return new Problem(code == 401 ? Problem.What.LOGIN : code == 403 ? Problem.What.DENIED : code == 404 || code == 410 ? Problem.What.GONE
                                                                                                    : Problem.What.OTHER, code + " " + says);
    }

    private List<Found> ask(HttpUrl url, int depth) throws IOException {
        Request r = request(url).header("Depth", String.valueOf(depth))
                .method("PROPFIND", RequestBody.create(WANTED, MediaType.get("application/xml; charset=utf-8"))).build();
        try (Response a = client.newCall(r).execute()) {
            if (a.code() == 405 || a.code() == 501 || a.code() == 200) throw new Problem(Problem.What.OTHER, "No WebDAV at " + url);
            if (!a.isSuccessful() || a.body() == null) throw why(a.code(), a.message());
            return read(a.body().byteStream());
        } catch (XmlPullParserException e) {
            throw new Problem(Problem.What.OTHER, "No WebDAV at " + url, e);
        } catch (IOException e) {
            throw e instanceof Problem ? e : e instanceof javax.net.ssl.SSLException ? new Problem(Problem.What.OTHER, e.getMessage(), e)
                                                                                      : new Problem(Problem.What.REACH, e.getMessage(), e);
        }
    }

    static final class Found {
        String path = "";
        boolean folder;
        long size, changed;
    }

    static List<Found> read(InputStream in) throws IOException, XmlPullParserException {
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        x.setInput(in, null);
        List<Found> all = new ArrayList<>();
        Found now = null;
        boolean inType = false;
        for (int e = x.getEventType(); e != XmlPullParser.END_DOCUMENT; e = x.next()) {
            if (e != XmlPullParser.START_TAG && e != XmlPullParser.END_TAG) continue;
            if (!DAV.equals(x.getNamespace())) continue;
            boolean start = e == XmlPullParser.START_TAG;
            switch (x.getName()) {
                case "response":
                    if (start) all.add(now = new Found());
                    break;
                case "resourcetype":
                    inType = start;
                    break;
                case "collection":
                    if (start && inType && now != null) now.folder = true;
                    break;
                case "href":
                    if (start && now != null && now.path.isEmpty()) now.path = x.nextText().trim();
                    break;
                case "getcontentlength":
                    if (start && now != null) now.size = number(x.nextText().trim());
                    break;
                case "getlastmodified":
                    if (start && now != null) now.changed = time(x.nextText().trim());
                    break;
                default:
            }
        }
        return all;
    }

    private static long number(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long time(String s) {
        SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("GMT"));
        Date d = f.parse(s, new ParsePosition(0));
        return d == null ? 0 : d.getTime() / 1000;
    }

    /** An address or just a path, and with "%20" for a space: its parts as people read them */
    @Nullable
    private List<String> parts(String href) {
        HttpUrl u = base.resolve(href);
        if (u == null) return null;
        List<String> all = new ArrayList<>(u.pathSegments());
        all.removeIf(String::isEmpty);
        return all;
    }

    @Override
    List<Entry> list(String path) throws IOException {
        HttpUrl url = url(path, true);
        List<String> itself = parts(url.toString());
        List<Entry> all = new ArrayList<>();
        for (Found f : ask(url, 1)) {
            List<String> parts = parts(f.path);
            // The folder is in its own list, too
            if (parts == null || parts.isEmpty() || parts.equals(itself)) continue;
            String name = parts.get(parts.size() - 1);
            if (!hidden(name)) all.add(new Entry(name, f.folder, f.size, f.changed));
        }
        return all;
    }

    /** What's above the address isn't necessarily something with folders */
    @Nullable
    @Override
    String place(String path) {
        return null;
    }

    @Override
    Source open(String path) throws IOException {
        HttpUrl url = url(path, false);
        List<Found> found = ask(url, 0);
        if (found.isEmpty() || found.get(0).folder) throw new Problem(Problem.What.GONE, path);
        long size = found.get(0).size;
        return new Source() {
            @Nullable private Call call;
            @Nullable private Response answer;
            @Nullable private InputStream in;
            private long at;

            @Override
            public long size() {
                return size;
            }

            @Override
            public int read(long from, byte[] into, int offset, int length) throws IOException {
                if (from >= size) return -1;
                if (in == null || from != at) {
                    close();
                    call = client.newCall(request(url).header("Range", "bytes=" + from + "-").header("Accept-Encoding", "identity").build());
                    answer = call.execute();
                    if (!answer.isSuccessful() || answer.body() == null) {
                        Problem p = why(answer.code(), answer.message());
                        close();
                        throw p;
                    }
                    // All of it, although only a part was wanted
                    if (from > 0 && answer.code() != 206) {
                        close();
                        throw new Problem(Problem.What.NO_JUMPING, url.host());
                    }
                    in = answer.body().byteStream();
                    at = from;
                }
                int n = in.read(into, offset, length);
                if (n < 0) throw new Problem(Problem.What.OTHER, "The file ends at " + at + " instead of " + size);
                at += n;
                return n;
            }

            @Override
            public void close() {
                // Otherwise it tries to take in the rest first
                if (call != null && at < size) call.cancel();
                if (answer != null) answer.close();
                call = null;
                answer = null;
                in = null;
            }
        };
    }

    @Override
    boolean alive() {
        return true;
    }

    /** Each request can get a connection of its own */
    @Override
    void probe() { }

    @Override
    void close() {
        client.connectionPool().evictAll();
        client.dispatcher().executorService().shutdown();
    }
}
