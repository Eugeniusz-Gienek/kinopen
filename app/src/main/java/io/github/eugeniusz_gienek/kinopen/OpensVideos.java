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
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import androidx.annotation.Nullable;

/**
 * Which app opens the videos of other apps. Android has no switch for that, only its own question "Open with" and the
 * answer "Always". So it's made to ask that question, with a video that isn't one.
 */
final class OpensVideos {
    private static final Uri NOTHING = Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".question/video");
    /** The way in for other apps, twice. Just one of them is there at a time */
    private static final String[] WAYS = {".OpenVideos", ".OpenVideosAgain"};
    /** What most videos are. An old answer can be for just one of them */
    private static final String[] KINDS = {"video/mp4", "video/x-matroska"};

    private OpensVideos() { }

    /** The question led to Kinopen, but it can have been "Just once" */
    private static boolean answered;
    /** How often in a row */
    private static int times;

    /** The player got the video that isn't one */
    static boolean isQuestion(@Nullable Intent intent) {
        boolean is = intent != null && NOTHING.equals(intent.getData());
        answered |= is;
        return is;
    }

    /**
     * Kinopen was chosen just once. That's easily done: when there was another app before, Android offers "Always" for
     * that one only. From the second time on it's for Kinopen
     */
    static boolean onlyOnce(Context context) {
        boolean once = answered && !kinopen(context);
        if (once) times++;
        else if (answered) times = 0;
        answered = false;
        return once;
    }

    /** Again just once, so Android has kept the other app at the top. It will do that forever (see MakeDefault) */
    static boolean stuck() {
        return times > 1;
    }

    private static Intent video(String kind) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(NOTHING, kind);
    }

    static boolean kinopen(Context context) {
        for (String kind : KINDS) {
            ResolveInfo r = chosen(context, kind);
            if (r == null || !r.activityInfo.packageName.equals(context.getPackageName())) return false;
        }
        return true;
    }

    /** The name of another app that has been chosen for it, or null */
    @Nullable
    static String another(Context context) {
        for (String kind : KINDS) {
            ResolveInfo r = chosen(context, kind);
            if (r != null && !r.activityInfo.packageName.equals(context.getPackageName())) return r.loadLabel(context.getPackageManager()).toString();
        }
        return null;
    }

    /** Null: Android asks each time */
    @Nullable
    private static ResolveInfo chosen(Context context, String kind) {
        PackageManager m = context.getPackageManager();
        ResolveInfo r = m.resolveActivity(video(kind), PackageManager.MATCH_DEFAULT_ONLY);
        if (r == null || r.activityInfo == null) return null;
        // With no answer it's Android's question itself, which isn't one of the apps
        for (ResolveInfo app : m.queryIntentActivities(video(kind), PackageManager.MATCH_DEFAULT_ONLY))
            if (app.activityInfo.packageName.equals(r.activityInfo.packageName)) return app;
        return null;
    }

    /** Android's question. The answer brings back the page it was asked from */
    static void ask(Activity from) {
        // Android only asks when the apps to choose from aren't the same anymore as when it was answered
        if (another(from) != null) comeInAnotherWay(from);
        from.startActivity(video("video/*"));
    }

    static void comeInAnotherWay(Context context) {
        PackageManager m = context.getPackageManager();
        ComponentName first = new ComponentName(context, BuildConfig.APPLICATION_ID + WAYS[0]);
        ComponentName second = new ComponentName(context, BuildConfig.APPLICATION_ID + WAYS[1]);
        boolean onSecond = m.getComponentEnabledSetting(second) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        // There's always one of them
        m.setComponentEnabledSetting(onSecond ? first : second, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        m.setComponentEnabledSetting(onSecond ? second : first, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }
}
