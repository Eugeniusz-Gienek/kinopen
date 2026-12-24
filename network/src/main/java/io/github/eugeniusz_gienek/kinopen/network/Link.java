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
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.ConnectionPool;
import okhttp3.Credentials;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;

/**
 * Just one video with an address of its own, as another app hands it over. File managers do that with videos on the
 * servers they're connected to: the address leads to the file manager itself, which fetches the video from there
 */
final class Link extends Connection {
    private final OkHttpClient client;
    private final Request request;

    Link(Server s) throws IOException {
        HttpUrl url = HttpUrl.parse(s.address);
        if (url == null) throw new Problem(Problem.What.REACH, null);
        Request.Builder b = new Request.Builder().url(url.newBuilder().username("").password("").build()).header("User-Agent", "Kinopen Network");
        if (!url.username().isEmpty()) b.header("Authorization", Credentials.basic(url.username(), url.password(), StandardCharsets.UTF_8));
        request = b.build();
        client = new OkHttpClient.Builder().connectTimeout(PATIENCE_MS, TimeUnit.MILLISECONDS).readTimeout(PATIENCE_MS * 2, TimeUnit.MILLISECONDS)
                .connectionPool(new ConnectionPool(4, 5, TimeUnit.SECONDS)).build();
    }

    @Override
    List<Entry> list(String path) throws IOException {
        throw new Problem(Problem.What.GONE, null);
    }

    @Nullable
    @Override
    String place(String path) {
        return null;
    }

    @Override
    Source open(String path) throws IOException {
        return new WebFile(client, request);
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
