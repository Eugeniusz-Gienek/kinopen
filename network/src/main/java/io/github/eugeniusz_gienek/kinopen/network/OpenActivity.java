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

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

/** "Open with Kinopen" for videos that aren't files on the phone: Kinopen can't get at those without the add-on */
public class OpenActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri link = getIntent().getData();
        if (link != null) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW).setClassName(Contract.KINOPEN, Contract.PLAYER)
                                      .setDataAndType(Contract.link(link.toString(), name(getIntent(), link)), "video/*"));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.no_kinopen, Toast.LENGTH_LONG).show();
            }
        }
        finish();
    }

    /** What the other app calls it, or what it's called in the address */
    @NonNull
    static String name(Intent from, Uri link) {
        String name = null;
        try {
            for (String key : new String[]{Intent.EXTRA_TITLE, "title"}) {
                CharSequence title = from.getCharSequenceExtra(key);
                if (name == null && title != null) name = title.toString().trim();
            }
        } catch (RuntimeException e) {
            // Something in there that only the other app knows
        }
        if (name == null || name.isEmpty()) name = link.getLastPathSegment();
        // It becomes a part of an address itself
        name = name == null ? "" : name.replace('/', '_').trim();
        return name.isEmpty() || name.equals(".") || name.equals("..") ? "Video" : name;
    }
}
