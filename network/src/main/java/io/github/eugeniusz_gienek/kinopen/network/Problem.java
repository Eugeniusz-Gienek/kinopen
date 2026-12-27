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
import android.net.ConnectivityManager;

import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Match;

import java.io.IOException;

/** Why it doesn't work, in a way that somebody can do something about it */
final class Problem extends IOException {
    enum What { REACH, LOGIN, KEY, NEW_IDENTITY, OTHER_IDENTITY, GONE, DENIED, NOT_LET_IN, NO_SHARES, NO_JUMPING, OTHER_VERSION, OTHER }

    final What what;
    /** What the library or the server said, or the server's fingerprint */
    @Nullable final String detail;
    /** For NEW_IDENTITY: to be kept when somebody says it's right */
    @Nullable final String identity;

    Problem(What what, @Nullable String detail) {
        this(what, detail, null, null);
    }

    Problem(What what, @Nullable String detail, @Nullable Throwable cause) {
        this(what, detail, null, cause);
    }

    Problem(What what, @Nullable String detail, @Nullable String identity, @Nullable Throwable cause) {
        super(what + (detail == null ? "" : ": " + detail), cause);
        this.what = what;
        this.detail = detail;
        this.identity = identity;
    }

    /** The connection itself, not what was asked for. Trying it once more can help */
    boolean passing() {
        return what == What.REACH || what == What.OTHER;
    }

    static Problem of(Throwable e) {
        if (e instanceof Problem) return (Problem) e;
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof java.net.SocketException || c instanceof java.net.UnknownHostException || c instanceof java.net.SocketTimeoutException
                || c instanceof java.util.concurrent.TimeoutException) return new Problem(What.REACH, c.getMessage(), e);
        return new Problem(What.OTHER, e.getMessage() == null ? e.toString() : e.getMessage(), e);
    }

    static String says(Context c) {
        Match m = Match.now(c);
        return c.getString(R.string.match_about, m.kinopen, m.addon);
    }

    private static boolean offline(Context c) {
        ConnectivityManager m = c.getSystemService(ConnectivityManager.class);
        return m != null && m.getActiveNetwork() == null;
    }

    String words(Context c) {
        switch (what) {
            case REACH: return c.getString(offline(c) ? R.string.problem_offline : R.string.problem_reach);
            case LOGIN: return c.getString(R.string.problem_login);
            case KEY: return c.getString(R.string.problem_key);
            case NEW_IDENTITY: return c.getString(R.string.problem_new_identity);
            case OTHER_IDENTITY: return c.getString(R.string.problem_other_identity, detail);
            case GONE: return c.getString(R.string.problem_gone);
            case DENIED: return c.getString(R.string.problem_denied);
            case NOT_LET_IN: return c.getString(R.string.problem_not_let_in);
            case NO_SHARES: return c.getString(R.string.problem_no_shares);
            case NO_JUMPING: return c.getString(R.string.problem_no_jumping);
            case OTHER_VERSION: return says(c);
            default: return c.getString(R.string.problem_other, detail);
        }
    }
}
