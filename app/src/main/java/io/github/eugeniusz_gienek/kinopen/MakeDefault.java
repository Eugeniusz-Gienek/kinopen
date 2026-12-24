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
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Makes Kinopen the app that opens videos, from a computer (see COMMAND). It runs as adb, not as the app: adb may do that.
 *
 * It's for phones where Android's question "Open with" doesn't get there. Newer versions work with a copy of the answers,
 * and when an old one should go, it only goes from the copy. So the first app that ever was chosen "just once" stays at the
 * top, and "Always" is only offered for that one. What does work is to put a new answer in place of the same old one.
 */
public final class MakeDefault {
    static final String COMMAND = "adb shell 'CLASSPATH=$(pm path " + BuildConfig.APPLICATION_ID + " | head -n 1 | cut -d: -f2) app_process / "
                                  + BuildConfig.APPLICATION_ID + ".MakeDefault'";
    /** An answer is only good for as long as the apps to choose from are the same, and they can be others for each kind */
    private static final String[] KINDS = {
            "video/mp4", "video/x-matroska", "video/webm", "video/mpeg", "video/3gpp", "video/3gpp2", "video/quicktime", "video/x-m4v", "video/avi",
            "video/x-msvideo", "video/msvideo", "video/divx", "video/x-ms-wmv", "video/x-ms-asf", "video/x-flv", "video/ogg", "video/mp2t", "video/mp2ts",
            "video/mp2p", "video/vnd.dlna.mpeg-tts"};
    /** Whatever else there is */
    private static final String REST = "video/*";
    /** Some apps look at where a video is and at the end of its name. One more to choose from, and the answer isn't good anymore */
    private static final String[] PLACES = {
            "content://" + BuildConfig.APPLICATION_ID + "/video", "content://media/external/video/media/1", "content://com.example.files/Movies/video.mp4",
            "content://com.example.files/Movies/video.mkv", "file:///storage/emulated/0/Movies/video.mp4", "file:///storage/emulated/0/Movies/video.mkv"};
    /** Before the copies, each look took away one that isn't good anymore */
    private static final int LOOKS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? 1 : 8;

    private MakeDefault() { }

    public static void main(String[] args) {
        try {
            PackageManager m = context().getPackageManager();
            // In place of what's there, whoever it's for
            List<IntentFilter> earlier = new ArrayList<>();
            m.getPreferredActivities(earlier, new ArrayList<>(), null);
            for (IntentFilter f : earlier) if (isForVideos(f)) for (int n = 0; n < f.countDataTypes(); n++) choose(m, f, whole(f.getDataType(n)));
            for (String kind : KINDS) choose(m, filter(kind), kind);
            choose(m, filter(REST), REST);

            int done = 0;
            for (String kind : KINDS) if (isKinopen(m, kind)) done++;
            System.out.println(done == KINDS.length ? "Kinopen opens videos now" : "Kinopen opens " + done + " of " + KINDS.length + " kinds of video now");
            System.exit(done > 0 ? 0 : 1);
        } catch (Throwable e) {
            System.out.println("It didn't work: " + (e.getCause() == null ? e : e.getCause()));
            System.exit(1);
        }
    }

    /** And for nothing else. An answer for videos on some website stays as it is */
    private static boolean isForVideos(IntentFilter f) {
        if (!f.hasAction(Intent.ACTION_VIEW) || f.countDataTypes() == 0 || f.countDataAuthorities() > 0) return false;
        for (int n = 0; n < f.countDataTypes(); n++) if (!whole(f.getDataType(n)).startsWith("video/")) return false;
        for (int n = 0; n < f.countDataSchemes(); n++) if (!f.getDataScheme(n).equals("content") && !f.getDataScheme(n).equals("file")) return false;
        return true;
    }

    /** Android keeps "video/*" as "video" */
    private static String whole(String type) {
        return type.contains("/") ? type : type + "/*";
    }

    @SuppressWarnings("deprecation")
    private static void choose(PackageManager m, IntentFilter f, String kind) {
        Set<ComponentName> choice = new LinkedHashSet<>();
        ComponentName kinopen = null;
        int match = 0;
        for (String place : PLACES) for (ResolveInfo r : m.queryIntentActivities(video(place, kind), PackageManager.MATCH_DEFAULT_ONLY)) {
            ComponentName c = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
            choice.add(c);
            if (c.getPackageName().equals(BuildConfig.APPLICATION_ID)) kinopen = c;
            match = Math.max(match, r.match);
        }
        if (kinopen == null) return;
        put(m, f, match, choice.toArray(new ComponentName[0]), kinopen);
    }

    /** In place of all with the same filter. It's what the question does after "Always" */
    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi"})
    @SuppressWarnings("deprecation")
    private static void put(PackageManager m, IntentFilter f, int match, ComponentName[] choice, ComponentName kinopen) {
        try {
            PackageManager.class.getMethod("addUniquePreferredActivity", IntentFilter.class, int.class, ComponentName[].class, ComponentName.class)
                                .invoke(m, f, match, choice, kinopen);
        } catch (ReflectiveOperationException e) {
            // Older ones don't have it, and don't need it
            m.addPreferredActivity(f, match, choice, kinopen);
        }
    }

    private static IntentFilter filter(String kind) throws IntentFilter.MalformedMimeTypeException {
        IntentFilter f = new IntentFilter(Intent.ACTION_VIEW);
        f.addCategory(Intent.CATEGORY_DEFAULT);
        f.addDataType(kind);
        return f;
    }

    private static boolean isKinopen(PackageManager m, String kind) {
        ResolveInfo r = null;
        for (int n = 0; n < LOOKS; n++) {
            r = m.resolveActivity(video(PLACES[0], kind), PackageManager.MATCH_DEFAULT_ONLY);
            if (r != null && r.activityInfo.packageName.equals(BuildConfig.APPLICATION_ID)) return true;
        }
        System.out.println(kind + ": still " + (r == null ? "nobody" : r.activityInfo.packageName.equals("android") ? "asks" : r.activityInfo.packageName));
        return false;
    }

    private static Intent video(String place, String kind) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(place), kind);
    }

    /** There's none outside of an app, so it's put together from what the system itself uses */
    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi"})
    private static Context context() throws ReflectiveOperationException {
        Looper.prepareMainLooper();
        Class<?> threads = Class.forName("android.app.ActivityThread");
        Constructor<?> make = threads.getDeclaredConstructor();
        make.setAccessible(true);
        Object thread = make.newInstance();
        Field current = threads.getDeclaredField("sCurrentActivityThread");
        current.setAccessible(true);
        current.set(null, thread);
        Field system = threads.getDeclaredField("mSystemThread");
        system.setAccessible(true);
        system.setBoolean(thread, true);
        return (Context) threads.getDeclaredMethod("getSystemContext").invoke(thread);
    }
}
