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
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.io.InputStream;
import java.security.MessageDigest;

/** Another app that one can share a video with, in the package of the tests: it isn't Kinopen, and may only have what it's given */
public class OtherGets extends Activity {
    static final String TAG = "OtherGets", ALSO = "also", ID = "id";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent i = getIntent();
        Uri uri = i.getParcelableExtra(Intent.EXTRA_STREAM), also = i.getParcelableExtra(ALSO);
        String id = i.getStringExtra(ID) + " ";
        // It may read them for as long as this page is there, so it closes after that
        new Thread(() -> {
            Log.i(TAG, id + "got " + read(uri) + " type " + getContentResolver().getType(uri) + " as " + i.getType());
            if (also != null) Log.i(TAG, id + "also " + read(also));
            runOnUiThread(this::finish);
        }).start();
    }

    private String read(Uri uri) {
        StringBuilder b = new StringBuilder();
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c == null || !c.moveToFirst()) return "nothing";
            for (String column : c.getColumnNames()) b.append(column).append('=').append(c.getString(c.getColumnIndex(column))).append(' ');
        } catch (RuntimeException e) {
            return "refused " + e.getClass().getSimpleName();
        }
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] p = new byte[1 << 16];
            long all = 0;
            for (int n; (n = in.read(p)) > 0; all += n) d.update(p, 0, n);
            b.append(all).append(" bytes ");
            for (byte x : d.digest()) b.append(String.format("%02x", x));
        } catch (Exception e) {
            Log.w(TAG, "After " + b, e);
            return "refused " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return b.toString();
    }
}
