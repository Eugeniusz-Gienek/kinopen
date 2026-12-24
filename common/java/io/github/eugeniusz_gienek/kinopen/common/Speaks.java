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
package io.github.eugeniusz_gienek.kinopen.common;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;

/** A page in the language that's chosen for the app */
public abstract class Speaks extends Activity {
    private String speaks = Language.PHONE;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        speaks = Language.now(base);
        Configuration c = Language.page(base);
        if (c != null) applyOverrideConfiguration(c);
        if (base.getApplicationContext() != null) Language.everywhere(base.getApplicationContext());
    }

    /** After a change on another page. From Android 13 on that happens by itself, and before one can see it */
    @Override
    protected void onResume() {
        super.onResume();
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU && !speaks.equals(Language.now(this))) recreate();
    }
}
