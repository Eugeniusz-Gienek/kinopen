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

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;

import io.github.eugeniusz_gienek.kinopen.common.Language;

/** What it says on buttons of the phone itself. It speaks its own language there, which can be another one than Kinopen's */
final class PhoneWords {
    private PhoneWords() { }

    /** In the question about which app opens something */
    static String always(Context context) {
        return of(context, "android", "activity_resolver_use_always", R.string.always);
    }

    /** In the menu of the settings for all apps */
    static String resetApps(Context context) {
        return of(context, "com.android.settings", "reset_app_preferences", R.string.reset_apps);
    }

    /** Some phones call them something else inside: then it's a guess in Kinopen's language */
    @SuppressLint("DiscouragedApi")
    private static String of(Context context, String app, String name, int guess) {
        try {
            Resources r = context.createPackageContext(app, 0).createConfigurationContext(Language.only(Language.phones(context))).getResources();
            int id = r.getIdentifier(name, "string", app);
            String s = id == 0 ? "" : r.getString(id).trim();
            if (!s.isEmpty()) return s;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            Now.INSTANCE.note("the phone doesn't say what it calls " + name);
        }
        return context.getString(guess);
    }
}
