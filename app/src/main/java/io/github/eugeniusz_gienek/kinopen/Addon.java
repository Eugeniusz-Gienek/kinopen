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
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Match;

import java.lang.ref.WeakReference;

/** The add-on for videos on the network: whether it's there, and whether it's the one for this Kinopen */
final class Addon {
    private Addon() { }

    static boolean installed(Context context) {
        return context.getPackageManager().resolveContentProvider(Contract.ADDON, 0) != null;
    }

    /** It's there, and it may be used */
    static boolean works(Context context) {
        return installed(context) && Match.now(context).fits();
    }

    static boolean otherVersion(Context context) {
        return installed(context) && !Match.now(context).fits();
    }

    static String says(Context context) {
        Match m = Match.now(context);
        return context.getString(R.string.match_about, m.kinopen, m.addon);
    }

    /** Null: whatever it is, it isn't on a server, or the versions are the same */
    static boolean stops(Activity from, @Nullable Uri video) {
        return video != null && Contract.isOurs(video) && warn(from);
    }

    @Nullable private static WeakReference<AlertDialog> last;

    /** If they don't match, it says so, and what to do. False: they do, so go on */
    static boolean warn(Activity from) {
        if (!otherVersion(from)) return false;
        AlertDialog before = last == null ? null : last.get();
        if (before != null && before.isShowing() && before.getOwnerActivity() == from) return true;
        Match m = Match.now(from);
        AlertDialog d = new AlertDialog.Builder(from).setTitle(R.string.match_title).setMessage(says(from))
                .setPositiveButton(m.addonIsOlder() ? R.string.match_update_addon : R.string.match_update_app, (x, which) -> m.update(from))
                .setNeutralButton(R.string.match_remove, (x, which) -> Match.remove(from))
                .setNegativeButton(R.string.close, null).create();
        d.setOwnerActivity(from);
        d.show();
        last = new WeakReference<>(d);
        return true;
    }

    // ---- Each time Kinopen is opened

    private static boolean watching, turning;
    private static int open;

    /** Going from one page to another isn't opening it, and neither is turning the phone */
    static void watch(Activity from) {
        if (watching) return;
        watching = true;
        from.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(@NonNull Activity a) {
                boolean opened = open++ == 0 && !turning;
                turning = false;
                // Not over a video: if it's one from a server, the player says it itself
                if (opened && a instanceof Page) a.getWindow().getDecorView().post(() -> {
                    if (!a.isFinishing() && !a.isDestroyed()) warn(a);
                });
            }

            @Override
            public void onActivityStopped(@NonNull Activity a) {
                if (open > 0) open--;
                turning = a.isChangingConfigurations();
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity a) {
                AlertDialog d = last == null ? null : last.get();
                if (d != null && d.getOwnerActivity() == a && d.isShowing()) d.dismiss();
            }

            @Override
            public void onActivityCreated(@NonNull Activity a, @Nullable Bundle state) { }

            @Override
            public void onActivityResumed(@NonNull Activity a) { }

            @Override
            public void onActivityPaused(@NonNull Activity a) { }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity a, @NonNull Bundle out) { }
        });
    }
}
