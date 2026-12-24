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

import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** A file on the web, read from any place in it */
final class WebFile implements Connection.Source {
    private final OkHttpClient client;
    private final Request request;
    private final long size;
    @Nullable private Call call;
    @Nullable private Response answer;
    @Nullable private InputStream in;
    private long at;

    WebFile(OkHttpClient client, Request request, long size) {
        this.client = client;
        this.request = request;
        this.size = size;
    }

    /** Asks for its size, too. That comes with the beginning of the file, so it doesn't take any longer */
    WebFile(OkHttpClient client, Request request) throws IOException {
        this.client = client;
        this.request = request;
        ask(0);
        size = size(answer);
        if (size < 0) {
            close();
            throw new Problem(Problem.What.NO_JUMPING, request.url().host());
        }
    }

    private static long size(Response a) {
        // "bytes 0-99/100", but it can also be "bytes 0-99/*"
        String range = a.code() == 206 ? a.header("Content-Range", "") : "";
        try {
            return Long.parseLong(range.substring(range.lastIndexOf('/') + 1).trim());
        } catch (NumberFormatException e) {
            // From the beginning to the end is all of it
            return a.body() == null ? -1 : a.body().contentLength();
        }
    }

    static Problem why(Response a) {
        int code = a.code();
        return new Problem(code == 401 ? Problem.What.LOGIN : code == 403 ? Problem.What.DENIED : code == 404 || code == 410 ? Problem.What.GONE
                                                                                                    : Problem.What.OTHER, code + " " + a.message());
    }

    private void ask(long from) throws IOException {
        close();
        call = client.newCall(request.newBuilder().header("Range", "bytes=" + from + "-").header("Accept-Encoding", "identity").build());
        answer = call.execute();
        if (!answer.isSuccessful() || answer.body() == null) {
            Problem p = why(answer);
            close();
            throw p;
        }
        // All of it, although only a part was wanted
        if (from > 0 && answer.code() != 206) {
            close();
            throw new Problem(Problem.What.NO_JUMPING, request.url().host());
        }
        in = answer.body().byteStream();
        at = from;
    }

    @Override
    public long size() {
        return size;
    }

    @Override
    public int read(long from, byte[] into, int offset, int length) throws IOException {
        if (from >= size) return -1;
        if (in == null || from != at) ask(from);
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
}
