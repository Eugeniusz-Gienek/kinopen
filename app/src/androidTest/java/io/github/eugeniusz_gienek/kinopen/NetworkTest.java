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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** With the add-on, and the servers its own tests have added (FormTest) */
@RunWith(AndroidJUnit4.class)
public class NetworkTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();
    private final List<Activity> open = new ArrayList<>();
    private Activity activity;

    @Before
    public void isThere() {
        // Android only keeps track of what opens from the first time on that somebody asks
        windows();
        Assume.assumeTrue("Without the add-on", Addon.installed(app));
        app.getSharedPreferences("recent", Context.MODE_PRIVATE).edit().clear().commit();
        for (String c : new String[]{Choices.WIDE, Choices.WIDE_THREE}) Choices.set(app, c, false);
    }

    @After
    public void finish() {
        Choices.set(app, Choices.WIDE, false);
        java.util.Collections.reverse(open);
        on.runOnMainSync(() -> open.forEach(Activity::finish));
        on.waitForIdleSync();
    }

    private <T> T main(Callable<T> what) throws Exception {
        List<T> got = new ArrayList<>();
        Exception[] e = new Exception[1];
        on.runOnMainSync(() -> {
            try {
                got.add(what.call());
            } catch (Exception x) {
                e[0] = x;
            }
        });
        if (e[0] != null) throw e[0];
        return got.get(0);
    }

    private void until(String what, Callable<Boolean> happens) throws Exception {
        for (int n = 0; n < 200; n++) {
            if (main(happens)) return;
            Thread.sleep(200);
        }
        picture("failed-" + what.replaceAll("[^a-z]", "-"));
        // It writes down what each of its threads is doing (see .github/play-on-phone.sh)
        String addon = io.github.eugeniusz_gienek.kinopen.common.Contract.ADDON;
        shell("run-as " + addon + " kill -3 " + shell("pidof " + addon).trim());
        Thread.sleep(3000);
        throw new AssertionError("Didn't happen: " + what + "\n" + main(() -> texts(activity.getWindow().getDecorView())) + "\n"
                                 + String.join("\n", main(Now.INSTANCE::events)));
    }

    private String shell(String command) throws Exception {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                on.getUiAutomation().executeShellCommand(command))))) {
            StringBuilder b = new StringBuilder();
            for (String l; (l = r.readLine()) != null; ) b.append(l).append('\n');
            return b.toString();
        }
    }

    private static String texts(View v) {
        if (v.getVisibility() != View.VISIBLE) return "";
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder all = new StringBuilder();
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) all.append(texts(((ViewGroup) v).getChildAt(n)));
        return all.toString();
    }

    private void picture(String name) throws Exception {
        Thread.sleep(1200);
        Bitmap b = null;
        for (int k = 0; k < 5 && b == null; k++) b = on.getUiAutomation().takeScreenshot();
        File dir = new File(app.getExternalFilesDir(null), "pictures");
        if (b == null || (!dir.exists() && !dir.mkdirs())) return;
        try (OutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) {
            b.compress(Bitmap.CompressFormat.JPEG, 60, o);
        }
    }

    private void start(Intent i) {
        activity = Cells.standing(on, on.startActivitySync(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        open.add(activity);
    }

    /** Taps what's called like that in the list, and waits for the page it leads to */
    private void into(String name, Class<? extends Activity> to) throws Exception {
        until(name, () -> texts(activity.findViewById(R.id.videos)).contains(name + "\n"));
        Instrumentation.ActivityMonitor next = on.addMonitor(to.getName(), null, false);
        if (to == PlayerActivity.class) on.runOnMainSync(Now.INSTANCE::newVideo);
        assertTrue(main(() -> {
            ListView list = activity.findViewById(R.id.videos);
            for (int n = 0; n < list.getChildCount(); n++)
                if (texts(list.getChildAt(n)).startsWith(name + "\n") || texts(list.getChildAt(n)).contains("\n" + name + "\n"))
                    return list.performItemClick(list.getChildAt(n), list.getFirstVisiblePosition() + n, 0);
            return false;
        }));
        activity = on.waitForMonitorWithTimeout(next, 15_000);
        on.removeMonitor(next);
        assertTrue(name, activity != null);
        open.add(activity);
    }

    private void plays() throws Exception {
        until("the picture", () -> {
            String all = String.join("\n", Now.INSTANCE.events());
            return all.contains("first picture shown") && (all + "\n").contains(" ready\n") && !all.contains("stopped");
        });
    }

    @Test
    public void playsFromAllServers() throws Exception {
        StringBuilder kept = new StringBuilder();
        for (String server : new String[]{"Basement", "Cloud", "Shelf", "10.0.2.2"}) {
            boolean first = kept.length() == 0;
            start(new Intent(app, StartActivity.class));
            Instrumentation.ActivityMonitor next = on.addMonitor(NetworkActivity.class.getName(), null, false);
            on.runOnMainSync(() -> activity.findViewById(R.id.network).performClick());
            activity = on.waitForMonitorWithTimeout(next, 10_000);
            on.removeMonitor(next);
            open.add(activity);
            until("the servers", () -> texts(activity.findViewById(R.id.videos)).contains(server + "\n"));
            if (first) picture("50-servers");

            into(server, NetworkActivity.class);
            until("the folders", () -> texts(activity.findViewById(R.id.videos)).contains("Clips\n"));
            String all = main(() -> texts(activity.findViewById(R.id.videos)));
            assertTrue(all, all.contains("big.mkv") && !all.contains("notes.txt") && !all.contains("hidden"));
            if (first) picture("51-folder");

            android.util.Log.i("KinopenNetwork", "Into the clips of " + server);
            into("Clips", NetworkActivity.class);
            // Without playing it: it only takes the beginning
            until("details", () -> texts(activity.findViewById(R.id.videos)).contains("1280×536"));
            if (first) picture("52-clips");
            into("wide.mp4", PlayerActivity.class);
            plays();
            if (first) picture("53-playing");
            // Read from the server a second time, next to the player
            on.runOnMainSync(() -> Waves.clear(app));
            WaveBar bar = activity.findViewById(R.id.bar);
            main(() -> {
                Waves.leave();
                return true;
            });
            until("the wave, from " + server, () -> bar.wave() != null && bar.wave().state() == Wave.State.DONE);
            plays();
            // Far ahead and back, as fast as somebody can tap
            for (int n = 0; n < 6; n++) {
                boolean ahead = n < 3;
                on.runOnMainSync(() -> ((PlayerActivity) activity).jump(ahead, 1));
                SystemClock.sleep(150);
            }
            SystemClock.sleep(1000);
            plays();

            Recent.Video v = main(() -> Recent.all(app).get(0));
            assertEquals("wide.mp4", v.name);
            assertTrue(v.uri.toString(), io.github.eugeniusz_gienek.kinopen.common.Contract.isFile(v.uri));
            kept.append(v.uri).append('\n');
            finish();
            open.clear();
        }

        // Those from the network are among the last ones, too, and lead back there
        start(new Intent(app, StartActivity.class));
        until("the last ones", () -> texts(activity.getWindow().getDecorView()).contains(" · Clips\n") && !texts(activity.getWindow().getDecorView()).contains(app.getString(R.string.network_from)));
        picture("54-last-ones");
        // For the release build (.github/play-on-phone.sh)
        try (OutputStream o = new FileOutputStream(new File(app.getExternalFilesDir(null), "network.txt"))) {
            o.write(kept.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    /** A name with everything that could go wrong in an address */
    /** As a file manager opens a video that's on one of its servers */
    @Test
    public void opensLinksFromOtherApps() throws Exception {
        String addon = io.github.eugeniusz_gienek.kinopen.common.Contract.ADDON;
        Intent open = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(android.net.Uri.parse("http://tester:a%20secret@10.0.2.2:8080/Clips/wide.mp4?id=7"), "video/mp4").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        List<String> names = new ArrayList<>();
        for (android.content.pm.ResolveInfo r : app.getPackageManager().queryIntentActivities(open, 0))
            names.add(r.activityInfo.packageName + " " + r.loadLabel(app.getPackageManager()));
        assertTrue(names.toString(), names.contains(addon + " Kinopen"));

        Instrumentation.ActivityMonitor next = on.addMonitor(PlayerActivity.class.getName(), null, false);
        on.runOnMainSync(Now.INSTANCE::newVideo);
        app.startActivity(new Intent(open).setPackage(addon));
        activity = on.waitForMonitorWithTimeout(next, 15_000);
        on.removeMonitor(next);
        assertTrue("The player", activity != null);
        this.open.add(activity);
        plays();
        until("its name", () -> texts(activity.findViewById(R.id.title)).contains("wide.mp4"));
        // Into the middle of it
        on.runOnMainSync(() -> ((PlayerActivity) activity).jump(true, 1));
        until("the jump", () -> {
            if (!activity.findViewById(R.id.controls).isShown()) ((PlayerActivity) activity).tap();
            return ((TextView) activity.findViewById(R.id.time)).getText().toString().matches("0:[1-5].*");
        });
        on.runOnMainSync(activity::finish);
        Thread.sleep(1500);
        List<String> kept = new ArrayList<>();
        for (Recent.Video v : Recent.all(app)) kept.add(v.name + " " + v.uri + " at " + v.position);
        assertEquals("The address is gone tomorrow, so it isn't in the list", new ArrayList<>(), kept);
    }

    @Test
    public void playsOddNames() throws Exception {
        for (String server : new String[]{"Basement", "Cloud", "Shelf", "10.0.2.2"}) {
            start(NetworkActivity.at(app, null, null));
            into(server, NetworkActivity.class);
            into("Żółć & Co #1 100% [4K]", NetworkActivity.class);
            into("Ünï + çödé; 50%20 it's.mp4", PlayerActivity.class);
            plays();
            finish();
            open.clear();
        }
    }

    /** Up from where the server starts, to its top, and down again on another way */
    @Test
    public void goesUpToTheTop() throws Exception {
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into(app.getString(R.string.up_to, "tester"), NetworkActivity.class);
        until("the user's folder", () -> texts(activity.findViewById(R.id.videos)).contains("Videos\n"));
        assertEquals("/home/tester", main(() -> ((TextView) activity.findViewById(R.id.folder_path)).getText().toString()));
        into(app.getString(R.string.up_to, "home"), NetworkActivity.class);
        into(app.getString(R.string.up_to, "/"), NetworkActivity.class);
        until("the top", () -> texts(activity.findViewById(R.id.videos)).contains("etc\n"));
        assertFalse(main(() -> texts(activity.findViewById(R.id.videos)).contains("Up to")));
        picture("56-top");
        into("home", NetworkActivity.class);
        into("open", NetworkActivity.class);
        into("Videos", NetworkActivity.class);
        into("Clips", NetworkActivity.class);
        into("wide.mp4", PlayerActivity.class);
        plays();
        finish();
        open.clear();

        start(NetworkActivity.at(app, null, null));
        into("10.0.2.2", NetworkActivity.class);
        into(app.getString(R.string.up_to, "All shares"), NetworkActivity.class);
        until("the shares", () -> texts(activity.findViewById(R.id.videos)).contains("Open\n"));
        picture("57-shares");
        into("Open", NetworkActivity.class);
        until("the other share", () -> texts(activity.findViewById(R.id.videos)).contains("big.mkv\n"));
    }

    private boolean press(String text) {
        for (long until = SystemClock.uptimeMillis() + 20_000; SystemClock.uptimeMillis() < until; SystemClock.sleep(300))
            for (android.view.accessibility.AccessibilityNodeInfo root : windows()) {
                if (root != null) for (android.view.accessibility.AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text)) {
                    if (n.getText() == null || !n.getText().toString().equalsIgnoreCase(text)) continue;
                    while (n != null && !n.isClickable()) n = n.getParent();
                    if (n != null && n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return true;
                }
            }
        return false;
    }

    /** What's in each of them. Android's own list of them is sometimes an old one, so also the one in front */
    private List<android.view.accessibility.AccessibilityNodeInfo> windows() {
        if (android.os.Build.VERSION.SDK_INT >= 34) on.getUiAutomation().clearCache();
        android.accessibilityservice.AccessibilityServiceInfo i = on.getUiAutomation().getServiceInfo();
        i.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        on.getUiAutomation().setServiceInfo(i);
        List<android.view.accessibility.AccessibilityNodeInfo> all = new ArrayList<>();
        all.add(on.getUiAutomation().getRootInActiveWindow());
        for (android.view.accessibility.AccessibilityWindowInfo w : on.getUiAutomation().getWindows()) all.add(w.getRoot());
        return all;
    }

    private void holds(String name) throws Exception {
        until(name, () -> texts(activity.findViewById(R.id.videos)).contains(name + "\n"));
        assertTrue(name, main(() -> {
            ListView list = activity.findViewById(R.id.videos);
            for (int n = 0; n < list.getChildCount(); n++)
                if (texts(list.getChildAt(n)).startsWith(name + "\n") || texts(list.getChildAt(n)).contains("\n" + name + "\n")) return list.getChildAt(n).performLongClick() || list.showContextMenuForChild(list.getChildAt(n));
            return false;
        }));
    }

    @Test
    public void menuWithALongPress() throws Exception {
        start(NetworkActivity.at(app, null, null));
        Activity servers = activity;
        holds("Spare");
        picture("58-menu");
        assertTrue(press(app.getString(R.string.network_remove)));
        SystemClock.sleep(1000);
        picture("59-remove");
        assertTrue(press(app.getString(R.string.network_remove)));
        until("one less", () -> !texts(activity.findViewById(R.id.videos)).contains("Spare\n") && texts(activity.findViewById(R.id.videos)).contains("Cloud\n"));

        // Another folder to start in, and what was open before doesn't come back
        into("Basement", NetworkActivity.class);
        holds("Clips");
        assertTrue(press(app.getString(R.string.network_start_here)));
        SystemClock.sleep(2000);
        on.runOnMainSync(activity::finish);
        activity = servers;
        until("the new start", () -> activity.hasWindowFocus() && texts(activity.findViewById(R.id.videos)).contains("/home/tester/Videos/Clips\n"));
        into("Basement", NetworkActivity.class);
        until("the clips", () -> texts(activity.findViewById(R.id.videos)).contains("dts.mkv\n"));

        // And back, for the others
        into(app.getString(R.string.up_to, "Videos"), NetworkActivity.class);
        into(app.getString(R.string.up_to, "tester"), NetworkActivity.class);
        holds("Videos");
        assertTrue(press(app.getString(R.string.network_start_here)));
        SystemClock.sleep(2000);
        finish();
        open.clear();
        start(NetworkActivity.at(app, null, null));
        until("the old start", () -> texts(activity.findViewById(R.id.videos)).contains(":2222/home/tester/Videos\n"));
        holds("Basement");
        assertTrue(press(app.getString(R.string.network_change)));
        SystemClock.sleep(3000);
        android.view.accessibility.AccessibilityNodeInfo form = on.getUiAutomation().getRootInActiveWindow();
        assertEquals(io.github.eugeniusz_gienek.kinopen.common.Contract.ADDON, String.valueOf(form.getPackageName()));
        on.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
        SystemClock.sleep(1000);
    }

    private boolean hasPicture(String name) {
        ListView list = activity.findViewById(R.id.videos);
        for (int n = 0; n < list.getChildCount(); n++) {
            android.widget.ImageView p = list.getChildAt(n).findViewById(R.id.item_picture);
            if (p != null && texts(list.getChildAt(n)).contains(name + "\n")) return p.getScaleType() == android.widget.ImageView.ScaleType.CENTER_CROP;
        }
        return false;
    }

    /** One that's next to the video, and one from the video itself after it was played. Both are there without the server the next time */
    @Test
    public void hasPreviews() throws Exception {
        java.util.concurrent.CountDownLatch empty = new java.util.concurrent.CountDownLatch(1);
        Previews.clear();
        Facts.clear();
        Kept.clear(app, empty::countDown);
        empty.await();
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("Clips", NetworkActivity.class);
        until("the picture next to it", () -> hasPicture("wide.mp4"));
        until("details", () -> texts(activity.findViewById(R.id.videos)).contains("1280×536"));
        until("the title next to it", () -> texts(activity.findViewById(R.id.videos)).contains("The Testers – All the colours (2026)"));
        assertFalse(main(() -> hasPicture("444.mp4")));
        picture("60-preview");
        finish();
        open.clear();

        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("Żółć & Co #1 100% [4K]", NetworkActivity.class);
        Activity folder = activity;
        String name = "Ünï + çödé; 50%20 it's.mp4";
        until("the video", () -> texts(activity.findViewById(R.id.videos)).contains(name + "\n"));
        assertFalse(main(() -> hasPicture(name)));
        into(name, PlayerActivity.class);
        plays();
        // Past the beginning: the emulator takes its time to get there
        on.runOnMainSync(() -> ((PlayerActivity) activity).jump(true, 1));
        until("a picture for next time", () -> String.join("\n", Now.INSTANCE.events()).contains("preview kept"));
        on.runOnMainSync(activity::finish);
        activity = folder;
        until("the picture from the video", () -> hasPicture(name));
        picture("61-preview-played");
    }

    /** The folder is known already when somebody puts a picture next to the video. Nobody has to pull anything down for it */
    @Test
    public void findsPicturesThatComeLater() throws Exception {
        java.util.concurrent.CountDownLatch empty = new java.util.concurrent.CountDownLatch(1);
        Previews.clear();
        Facts.clear();
        Kept.clear(app, empty::countDown);
        empty.await();
        // Takes it away (see .github/servers.sh)
        shell("nc 10.0.2.2 8098");
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("odd", NetworkActivity.class);
        Activity odd = activity;
        into("Later", NetworkActivity.class);
        Activity later = activity;
        until("details", () -> texts(activity.findViewById(R.id.videos)).contains("1280×536"));
        assertFalse(main(() -> hasPicture("late.mp4")));
        picture("65-no-picture-yet");
        shell("nc 10.0.2.2 8099");
        into("More", NetworkActivity.class);
        SystemClock.sleep(10_500);
        on.runOnMainSync(activity::finish);
        activity = later;
        until("the picture that came later", () -> hasPicture("late.mp4"));
        picture("66-picture-came");
        on.runOnMainSync(activity::finish);

        // There's none next to this one, so it's from the video
        activity = odd;
        String name = "What? Really * [yes] \\o.mp4";
        until("the other folder", () -> activity.hasWindowFocus() && texts(activity.findViewById(R.id.videos)).contains(name + "\n"));
        assertFalse(main(() -> hasPicture(name)));
        holds(name);
        picture("67-menu-video");
        assertTrue(press(app.getString(R.string.refresh_video)));
        until("a picture from the video", () -> hasPicture(name));
        until("its details again", () -> texts(activity.findViewById(R.id.videos)).contains("1280×536"));
        picture("68-picture-from-video");
    }

    private void touch(View v, int what, float y) {
        long now = SystemClock.uptimeMillis();
        android.view.MotionEvent e = android.view.MotionEvent.obtain(now, now, what, v.getWidth() / 2f, y, 0);
        on.runOnMainSync(() -> v.dispatchTouchEvent(e));
        e.recycle();
    }

    private String status() {
        return texts(activity.findViewById(R.id.status)).trim();
    }

    interface Shell {
        String run(String command) throws Exception;
    }

    /** As if somebody had chosen that one. And: one that it isn't given */
    static Intent toOther(String id, Intent chooser, android.net.Uri also) {
        Intent i = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        return i.setClassName(InstrumentationRegistry.getInstrumentation().getContext().getPackageName(), "io.github.eugeniusz_gienek.kinopen.OtherGets").putExtra(OtherGets.ALSO, also).putExtra(OtherGets.ID, id);
    }

    static String otherGot(String id, Shell shell) throws Exception {
        String got = "";
        for (int n = 0; n < 60 && !got.contains(id + " also "); n++) {
            SystemClock.sleep(500);
            got = shell.run("logcat -d -s " + OtherGets.TAG + ":I");
        }
        return got;
    }

    private static String sha(java.io.InputStream in) throws Exception {
        java.security.MessageDigest d = java.security.MessageDigest.getInstance("SHA-256");
        byte[] p = new byte[1 << 16];
        for (int n; (n = in.read(p)) > 0; ) d.update(p, 0, n);
        StringBuilder b = new StringBuilder();
        for (byte x : d.digest()) b.append(String.format("%02x", x));
        return b.toString();
    }

    /** Folders that were found by their whole way have it in their address */
    private static android.net.Uri inside(android.net.Uri folder, String name) {
        return io.github.eugeniusz_gienek.kinopen.common.Contract.inside(folder, io.github.eugeniusz_gienek.kinopen.common.Contract.isFromTop(folder)
                ? io.github.eugeniusz_gienek.kinopen.common.Contract.path(folder) : null, name, false);
    }

    /** The other app reads it from the server through the add-on. It learns the name and the size, and not where it's from */
    @Test
    public void sharesFromAServer() throws Exception {
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("Clips", NetworkActivity.class);
        until("the videos", () -> Cells.named(activity, "wide.mp4") != null);
        String id = "server" + SystemClock.uptimeMillis();
        android.net.Uri folder = activity.getIntent().getData();
        android.net.Uri video = inside(folder, "wide.mp4"), other = inside(folder, "444.mp4");
        on.runOnMainSync(() -> activity.startActivity(toOther(id, Share.intent(app, video, "wide.mp4", "video/mp4"), other)));
        String got = otherGot(id, this::shell);
        String is;
        try (java.io.InputStream in = on.getContext().getAssets().open("wide.mp4")) {
            is = sha(in);
        }
        assertTrue(got, got.contains("got _display_name=wide.mp4 _size=1114122 1114122 bytes " + is + " type video/mp4 as video/mp4"));
        assertTrue(got, got.contains("also refused SecurityException"));
        assertFalse(got, got.contains("origin"));

        // In the player. It's paused first: the other app comes in front
        into("wide.mp4", PlayerActivity.class);
        plays();
        on.runOnMainSync(() -> activity.findViewById(R.id.share).performClick());
        SystemClock.sleep(1000);
        assertFalse(main(() -> PlayingTest.player().getPlayWhenReady()));
        picture("d0-player");
        assertTrue(seen(app.getString(R.string.save_as), 5));
        on.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);

        // An address from a file manager can have a password in it: that one is never given away
        on.runOnMainSync(() -> Share.video(activity, io.github.eugeniusz_gienek.kinopen.common.Contract.link("http://tester:a%20secret@10.0.2.2:8080/Clips/wide.mp4", "wide.mp4"), "wide.mp4"));
        SystemClock.sleep(1000);
        picture("d3-save-first");
        assertTrue(press(app.getString(R.string.cancel)));
    }

    /** To the phone, with how far it is. And stopped in the middle, or without the file, nothing of it stays */
    @Test
    public void savesToThePhone() throws Exception {
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        until("the videos", () -> Cells.named(activity, "big.mkv") != null);
        android.net.Uri folder = activity.getIntent().getData(), big = inside(folder, "big.mkv");
        long size = 48L * 131072 * 8 + 3;
        on.runOnMainSync(() -> {
            ListView list = activity.findViewById(R.id.videos);
            View v = Cells.named(activity, "big.mkv");
            assertTrue(list.getOnItemLongClickListener().onItemLongClick(list, v, list.getPositionForView(v), 0));
        });
        picture("d4-menu");
        assertTrue(press(app.getString(R.string.save_as)));
        assertTrue(seen(app.getString(R.string.save_folder), 10));
        picture("d4b-save-as");
        assertTrue(press(app.getString(R.string.save)));
        assertTrue(seen(app.getString(R.string.watched_of, "", Words.size(app, size)).trim(), 30));
        picture("d5-saving");
        String saved = app.getString(R.string.saved_in, app.getString(R.string.phone_name) + " · Movies/Kinopen");
        assertTrue("It's there", seen(saved, 120));
        picture("d6-saved");
        try (android.database.Cursor c = saved("big%")) {
            assertEquals(1, c.getCount());
            assertTrue(c.moveToFirst());
            assertEquals(size, c.getLong(1));
            try (java.io.InputStream a = app.getContentResolver().openInputStream(uri(c)); java.io.InputStream b = app.getContentResolver().openInputStream(big)) {
                assertEquals(sha(b), sha(a));
            }
            // It's easy to find
            on.getUiAutomation().grantRuntimePermission(app.getPackageName(), android.os.Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.READ_MEDIA_VIDEO : android.Manifest.permission.READ_EXTERNAL_STORAGE);
            Instrumentation.ActivityMonitor m = on.addMonitor(VideosActivity.class.getName(), null, false);
            assertTrue(press(app.getString(R.string.open_folder)));
            Activity found = on.waitForMonitorWithTimeout(m, 20_000);
            until("it's in there", () -> Cells.named(found, "big.mkv") != null);
            picture("d6b-its-folder");
            on.runOnMainSync(found::finish);
            app.getContentResolver().delete(uri(c), null, null);
        }
        until("the page again", () -> activity.hasWindowFocus());

        // Stopped
        on.runOnMainSync(() -> Saving.start(activity, big, "big.mkv"));
        assertTrue(press(app.getString(R.string.save)));
        assertTrue(press(app.getString(R.string.stop)));
        SystemClock.sleep(3000);
        try (android.database.Cursor c = saved("%big%")) {
            assertEquals(0, c.getCount());
        }
        // In the background, and back
        until("the page", () -> activity.hasWindowFocus());
        on.runOnMainSync(() -> Saving.start(activity, big, "big.mkv"));
        assertTrue(press(app.getString(R.string.save)));
        on.getUiAutomation().grantRuntimePermission(app.getPackageName(), android.os.Build.VERSION.SDK_INT >= 33 ? android.Manifest.permission.POST_NOTIFICATIONS : android.Manifest.permission.READ_EXTERNAL_STORAGE);
        assertTrue(press(app.getString(R.string.in_background)));
        assertTrue("It says when it's done", seen(saved, 120));
        assertTrue(press(app.getString(R.string.close)));
        try (android.database.Cursor c = saved("big%")) {
            assertTrue(c.moveToFirst());
            assertEquals(size, c.getLong(1));
            app.getContentResolver().delete(uri(c), null, null);
        }
        // Gone meanwhile: it says why, and offers another try
        until("the page", () -> activity.hasWindowFocus());
        on.runOnMainSync(() -> Saving.start(activity, inside(folder, "nowhere.mp4"), "nowhere.mp4"));
        assertTrue(press(app.getString(R.string.save)));
        assertTrue(seen(app.getString(R.string.try_again), 90));
        picture("d7-not-saved");
        assertTrue(press(app.getString(R.string.close)));
        // Other tests count the folders
        shell("rmdir /sdcard/Movies/Kinopen");
    }

    private boolean seen(String text, int seconds) {
        for (long until = SystemClock.uptimeMillis() + seconds * 1000L; SystemClock.uptimeMillis() < until; SystemClock.sleep(300))
            for (android.view.accessibility.AccessibilityNodeInfo root : windows()) {
                if (root != null && !root.findAccessibilityNodeInfosByText(text).isEmpty()) return true;
            }
        return false;
    }

    private android.database.Cursor saved(String like) {
        android.os.Bundle how = new android.os.Bundle();
        how.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, android.provider.MediaStore.MediaColumns.DISPLAY_NAME + " like ? and " + android.provider.MediaStore.MediaColumns.RELATIVE_PATH + "=?");
        how.putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{like, "Movies/Kinopen/"});
        // Also what isn't complete
        how.putInt(android.provider.MediaStore.QUERY_ARG_MATCH_PENDING, android.provider.MediaStore.MATCH_INCLUDE);
        return app.getContentResolver().query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, new String[]{android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.SIZE}, how, null);
    }

    private static android.net.Uri uri(android.database.Cursor c) {
        return android.net.Uri.withAppendedPath(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getString(0));
    }

    /** The previews from before there was the wide view are too small for it. Those next to a video come again, the others are offered */
    @Test
    public void sharpPreviewsForTheWideView() throws Exception {
        java.util.concurrent.CountDownLatch empty = new java.util.concurrent.CountDownLatch(1);
        Previews.clear();
        Facts.clear();
        Kept.clear(app, empty::countDown);
        empty.await();
        String odd = "What? Really * [yes] \\o.mp4";
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        Activity top = activity;
        into("Clips", NetworkActivity.class);
        until("the picture next to it", () -> Cells.pixels(activity, "wide.mp4") > 0);
        on.runOnMainSync(activity::finish);
        activity = top;
        // A monitor also sees those that come back
        until("the folder before", () -> activity.hasWindowFocus());
        into("odd", NetworkActivity.class);
        java.lang.reflect.Field tried = Making.class.getDeclaredField("TRIED");
        tried.setAccessible(true);
        ((java.util.Set<?>) tried.get(null)).clear();
        until("none yet", () -> status().equals(app.getString(R.string.previews_missing, 1)));
        on.runOnMainSync(() -> activity.findViewById(R.id.status).performClick());
        until("one from the video", () -> Cells.pixels(activity, odd) > 0 && !activity.findViewById(R.id.status).isShown());
        on.runOnMainSync(activity::finish);
        activity = top;
        // A monitor also sees those that come back
        until("the folder before", () -> activity.hasWindowFocus());

        // As they were before
        int n = 0;
        for (File server : new File(app.getCacheDir(), "network").listFiles()) for (File f : server.listFiles()) {
            if (!f.getName().endsWith(".jpg")) continue;
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            String from = Kept.note(b);
            assertTrue(from, from != null && from.charAt(0) == 1);
            java.io.ByteArrayOutputStream small = new java.io.ByteArrayOutputStream();
            Bitmap.createScaledBitmap(android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length), 384, 216, true).compress(Bitmap.CompressFormat.JPEG, 80, small);
            java.nio.file.Files.write(f.toPath(), Kept.noted(small.toByteArray(), from.substring(1)));
            n++;
        }
        assertEquals(2, n);
        Previews.clear();
        ((java.util.Set<?>) tried.get(null)).clear();

        // In the normal view they're as good as before
        into("odd", NetworkActivity.class);
        until("the small one", () -> Cells.pixels(activity, odd) == 384);
        SystemClock.sleep(1500);
        assertFalse(main(() -> activity.findViewById(R.id.status).isShown()));
        on.runOnMainSync(() -> activity.findViewById(R.id.more).performClick());
        assertTrue(press(app.getString(R.string.wide)));
        until("the offer", () -> status().equals(app.getString(R.string.previews_small, 1)));
        until("wide", () -> Cells.width(activity, odd) > activity.findViewById(R.id.videos).getWidth() * 0.8f);
        assertEquals(384, (int) main(() -> Cells.pixels(activity, odd)));
        picture("a1-blurry");
        on.runOnMainSync(() -> activity.findViewById(R.id.status).performClick());
        until("a sharp one", () -> Cells.pixels(activity, odd) >= 900 && !activity.findViewById(R.id.status).isShown());
        picture("a2-sharp");
        on.runOnMainSync(activity::finish);
        activity = top;
        // A monitor also sees those that come back
        until("the folder before", () -> activity.hasWindowFocus());
        into("Clips", NetworkActivity.class);
        until("the videos", () -> Cells.named(activity, "444.mp4") != null);
        on.runOnMainSync(() -> ((ListView) activity.findViewById(R.id.videos)).setSelection(4));
        until("the whole picture that's next to it", () -> Cells.pixels(activity, "wide.mp4") == 600);
        picture("a3-wide-server");
    }

    /** Many of them lying: two per row, the letters lead to the right one, and turning the phone keeps the place */
    @Test
    public void manyInTheWideView() throws Exception {
        Choices.set(app, Choices.WIDE, true);
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("odd", NetworkActivity.class);
        into("Many", NetworkActivity.class);
        until("the videos", () -> Cells.named(activity, "2 fast.mp4") != null);
        activity = Cells.turn(on, activity, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        open.add(activity);
        until("the videos lying", () -> Cells.named(activity, "Album") != null && activity.findViewById(R.id.letters).isShown());
        // Nobody is that quick after turning it, and a slow phone is still busy with the new page
        SystemClock.sleep(1500);
        View letters = activity.findViewById(R.id.letters);
        float step = (letters.getHeight() - letters.getPaddingTop() - letters.getPaddingBottom()) / 29f;
        touch(letters, android.view.MotionEvent.ACTION_DOWN, letters.getPaddingTop() + step * 14.5f);
        touch(letters, android.view.MotionEvent.ACTION_UP, letters.getPaddingTop() + step * 14.5f);
        until("the row with the L", () -> {
            View l = Cells.named(activity, "L clip.mp4");
            return l != null && ((View) l.getParent()).getTop() == 0;
        });
        View list = activity.findViewById(R.id.videos);
        int wide = main(() -> Cells.width(activity, "L clip.mp4"));
        assertTrue(wide + " of " + list.getWidth(), wide > list.getWidth() * 0.4f && wide < list.getWidth() / 2);
        picture("a4-many-lying");
        String first = main(() -> ((TextView) Cells.all(activity).get(0).findViewById(R.id.item_name)).getText().toString());
        activity = Cells.turn(on, activity, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        open.add(activity);
        until("the same place", () -> !Cells.all(activity).isEmpty() && ((TextView) Cells.all(activity).get(0).findViewById(R.id.item_name)).getText().toString().equals(first));
        picture("a5-many-standing");
        // One further, and back again: from the settings for example
        Choices.set(app, Choices.WIDE, false);
        into(first, PlayerActivity.class);
        on.runOnMainSync(activity::finish);
        activity = open.get(open.size() - 2);
        until("the small ones, at the same place", () -> Cells.width(activity, first) > 0 && Cells.width(activity, first) < activity.findViewById(R.id.videos).getWidth() / 2
                                                         && ((TextView) Cells.all(activity).get(0).findViewById(R.id.item_name)).getText().toString().equals(first));
    }

    /** A folder with many videos and no pictures: letters to get around in it, and previews for all of them at once */
    @Test
    public void manyVideos() throws Exception {
        java.util.concurrent.CountDownLatch empty = new java.util.concurrent.CountDownLatch(1);
        Previews.clear();
        Facts.clear();
        Kept.clear(app, empty::countDown);
        empty.await();
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("odd", NetworkActivity.class);
        into("Many", NetworkActivity.class);
        until("how many there are", () -> status().equals(app.getString(R.string.previews_missing, 29)));
        until("details", () -> texts(activity.findViewById(R.id.videos)).contains("1280×536"));
        View letters = activity.findViewById(R.id.letters), letter = activity.findViewById(R.id.letter);
        assertTrue(main(letters::isShown));
        picture("70-many");

        // A finger on the last letter, and then on the first one, which is that of a folder
        touch(letters, android.view.MotionEvent.ACTION_DOWN, letters.getHeight() - letters.getPaddingBottom() - 5);
        until("the end of the list", () -> texts(activity.findViewById(R.id.videos)).contains("Z clip.mp4\n"));
        assertEquals("Z\n", main(() -> texts(letter)));
        picture("71-letter");
        float step = (letters.getHeight() - letters.getPaddingTop() - letters.getPaddingBottom()) / 29f;
        // Two folders, the digits, and A to L
        touch(letters, android.view.MotionEvent.ACTION_MOVE, letters.getPaddingTop() + step * 14.5f);
        until("the L", () -> texts(((ListView) activity.findViewById(R.id.videos)).getChildAt(0)).contains("L clip.mp4\n"));
        assertTrue("Ł is next to it", main(() -> texts(((ListView) activity.findViewById(R.id.videos)).getChildAt(1))).contains("Łódź.mp4\n"));
        touch(letters, android.view.MotionEvent.ACTION_MOVE, letters.getPaddingTop() + 2);
        until("the first folder", () -> texts(((ListView) activity.findViewById(R.id.videos)).getChildAt(0)).startsWith("Album\n"));
        picture("72-letter-folder");
        touch(letters, android.view.MotionEvent.ACTION_UP, letters.getPaddingTop() + 2);
        until("the big letter gone", () -> !letter.isShown());

        on.runOnMainSync(() -> activity.findViewById(R.id.status).performClick());
        until("the first ones", () -> status().matches(".*[1-9][0-9]* of 29.*"));
        picture("73-making");
        // Stopped, and the rest is still there to do
        on.runOnMainSync(() -> activity.findViewById(R.id.status).performClick());
        until("the rest", () -> status().startsWith("Without a preview") && !status().contains("29"));
        SystemClock.sleep(2000);
        on.runOnMainSync(() -> activity.findViewById(R.id.status).performClick());
        // The emulator takes its time for each of them
        for (long end = SystemClock.uptimeMillis() + 180_000; SystemClock.uptimeMillis() < end && main(this::status).startsWith("Making"); ) SystemClock.sleep(500);
        until("one that didn't work", () -> status().equals(app.getString(R.string.previews_failed, 1)));
        until("a preview", () -> hasPicture("2 fast.mp4"));
        picture("74-made");
        on.runOnMainSync(() -> activity.findViewById(R.id.status).performClick());
        SystemClock.sleep(1000);
        picture("75-failed");
        assertTrue(press(app.getString(R.string.close)));
        until("nothing to do", () -> !activity.findViewById(R.id.status).isShown());
        Activity many = activity;
        into("Zoo", NetworkActivity.class);
        on.runOnMainSync(activity::finish);
        activity = many;
        SystemClock.sleep(2000);
        assertFalse("It isn't offered again", main(() -> activity.findViewById(R.id.status).isShown()));
        android.util.Log.i("KinopenNetwork", "How long they took:\n" + shell("logcat -d -s Kinopen:I"));

        // Asked first, and only then played
        on.runOnMainSync(() -> Choices.set(app, Choices.ASK_PLAY, true));
        try {
            until("the first one", () -> {
                ListView list = activity.findViewById(R.id.videos);
                for (int n = 0; n < list.getChildCount(); n++)
                    if (texts(list.getChildAt(n)).contains("2 fast.mp4\n")) return list.performItemClick(list.getChildAt(n), list.getFirstVisiblePosition() + n, 0);
                return false;
            });
            SystemClock.sleep(1000);
            picture("76-ask");
            assertTrue(press(app.getString(R.string.cancel)));
            SystemClock.sleep(1000);
            assertTrue("Still here", main(() -> activity.hasWindowFocus()));
            Instrumentation.ActivityMonitor next = on.addMonitor(PlayerActivity.class.getName(), null, false);
            on.runOnMainSync(Now.INSTANCE::newVideo);
            on.runOnMainSync(() -> ((NetworkActivity) activity).tapped(Uri.parse("file:///nothing.mp4"), "nothing.mp4", "1 MB"));
            assertTrue(press(app.getString(R.string.play)));
            Activity player = on.waitForMonitorWithTimeout(next, 15_000);
            on.removeMonitor(next);
            assertTrue("The player", player != null);
            open.add(player);
        } finally {
            on.runOnMainSync(() -> Choices.set(app, Choices.ASK_PLAY, false));
        }
    }

    /** A playlist on the server, with paths from its own folder and from the top, music, and things that don't work */
    @Test
    public void playsAPlaylist() throws Exception {
        on.runOnMainSync(() -> Queue.of(app).clear());
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("odd", NetworkActivity.class);
        into("Lists", NetworkActivity.class);
        until("what kind of thing it is", () -> texts(activity.findViewById(R.id.videos)).contains("mix.m3u8\n" + app.getString(R.string.playlist)));
        picture("77-lists");
        into("mix.m3u8", PlaylistActivity.class);
        until("what's in it", () -> texts(activity.findViewById(R.id.entries)).contains("First one\n"));
        String all = main(() -> texts(activity.findViewById(R.id.entries)));
        assertTrue(all, all.contains("What? Really * [yes] \\o.mp4\n") && all.contains(app.getString(R.string.entry_elsewhere)) && all.contains(app.getString(R.string.entry_unknown)));
        assertEquals("Mixed one", main(() -> ((TextView) activity.findViewById(R.id.folder_name)).getText().toString()));
        picture("78-playlist");
        Instrumentation.ActivityMonitor next = on.addMonitor(PlayerActivity.class.getName(), null, false);
        on.runOnMainSync(Now.INSTANCE::newVideo);
        on.runOnMainSync(() -> activity.findViewById(R.id.play_all).performClick());
        activity = on.waitForMonitorWithTimeout(next, 15_000);
        on.removeMonitor(next);
        open.add(activity);
        plays();
        java.util.function.Supplier<String> title = () -> ((TextView) activity.findViewById(R.id.title)).getText().toString();
        until("its title", () -> title.get().equals("1/5   First one"));
        on.runOnMainSync(() -> PlayerService.goTo(1));
        until("music from the server, with the picture next to it", () -> title.get().equals("2/5   plain.ogg") && activity.findViewById(R.id.cover_part).isShown()
                                                                           && Boolean.TRUE.equals(activity.findViewById(R.id.cover).getTag()));
        picture("79-cover");
        // It isn't there, so it goes on with the one after it
        on.runOnMainSync(() -> PlayerService.goTo(3));
        until("the last one", () -> title.get().startsWith("5/5"));
        plays();
        on.runOnMainSync(() -> Queue.of(app).clear());
    }

    /** For a playlist made in Kinopen: what gets a tick there is in it, and can be played from it */
    @Test
    public void choosesOnAServer() throws Exception {
        Playlists.save(app, "From afar", new ArrayList<>());
        File list = null;
        for (Playlists.Saved s : Playlists.all(app)) if (s.name.equals("From afar")) list = s.file;
        assertTrue(list != null);
        start(Choosing.on(NetworkActivity.at(app, null, null), list, "From afar"));
        into("Basement", NetworkActivity.class);
        into("Clips", NetworkActivity.class);
        until("the videos, and none in it yet", () -> texts(activity.findViewById(R.id.videos)).contains("wide.mp4\n")
                                                       && texts(activity.findViewById(R.id.choose_bar)).startsWith("From afar\nNo videos\n"));
        assertTrue(main(() -> {
            ListView all = activity.findViewById(R.id.videos);
            for (int n = 0; n < all.getChildCount(); n++)
                if (texts(all.getChildAt(n)).contains("wide.mp4\n")) return all.performItemClick(all.getChildAt(n), all.getFirstVisiblePosition() + n, 0);
            return false;
        }));
        until("one in it", () -> texts(activity.findViewById(R.id.choose_count)).equals("1 video\n"));
        until("its details", () -> texts(activity.findViewById(R.id.videos)).contains("1280×536"));
        picture("7e-choosing");
        List<Entry> in = Playlist.read(app, android.net.Uri.fromFile(list)).entries();
        assertEquals(1, in.size());
        assertTrue(in.get(0).uri.toString(), io.github.eugeniusz_gienek.kinopen.common.Contract.isFile(in.get(0).uri));
        // Lists without its folder know what kind of video it is, too, also after the app was closed
        Facts.clear();
        String[] kind = new String[1];
        on.runOnMainSync(() -> Facts.last(app, in.get(0).uri, f -> kind[0] = f.picture));
        until("what's known about it", () -> kind[0] != null && kind[0].startsWith("1280×536"));
        Instrumentation.ActivityMonitor next = on.addMonitor(PlaylistActivity.class.getName(), null, false);
        on.runOnMainSync(() -> activity.findViewById(R.id.choose_done).performClick());
        activity = on.waitForMonitorWithTimeout(next, 15_000);
        on.removeMonitor(next);
        open.add(activity);
        // With the title that's next to it on the server
        until("the playlist", () -> texts(activity.findViewById(R.id.entries)).contains("The Testers – All the colours (2026)\n"));
        assertTrue(list.delete());
    }

    /** All of a folder from its menu, and only after a question if there's something waiting already */
    @Test
    public void playsAFolder() throws Exception {
        on.runOnMainSync(() -> Queue.of(app).clear());
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("odd", NetworkActivity.class);
        holds("Many");
        picture("7a-menu-folder");
        assertTrue(press(app.getString(R.string.queue_add_all)));
        until("all of them", () -> Queue.of(app).size() == 29 && activity.findViewById(R.id.queue_bar).isShown());
        assertEquals("2 fast.mp4", main(() -> Queue.of(app).current().name));
        picture("7b-bar");
        into("Many", NetworkActivity.class);
        until("the button", () -> activity.findViewById(R.id.play_all).isShown());
        on.runOnMainSync(() -> activity.findViewById(R.id.play_all).performClick());
        SystemClock.sleep(1000);
        picture("7c-replace");
        assertTrue(press(app.getString(R.string.queue_append)));
        until("twice as many", () -> Queue.of(app).size() == 58);
        on.runOnMainSync(() -> Queue.of(app).clear());
        until("no bar", () -> !activity.findViewById(R.id.queue_bar).isShown());
    }

    @Test
    public void newPicturesComeFirst() {
        assertTrue("Another one", Previews.wants("a.jpg|1|2", "a.jpg|1|3"));
        assertTrue("One since it was played", Previews.wants("played", "a.jpg|1|2"));
        assertFalse("The same", Previews.wants("a.jpg|1|2", "a.jpg|1|2"));
        assertFalse("It's gone, but it was the right one", Previews.wants("a.jpg|1|2", null));
        assertFalse("Nobody knows", Previews.wants(null, "a.jpg|1|2"));
    }

    /** They're in the list, but this user may not read them */
    @Test
    public void saysWhatIsLocked() throws Exception {
        for (String server : new String[]{"Basement", "10.0.2.2", "Shelf", "Cloud"}) {
            start(NetworkActivity.at(app, null, null));
            into(server, NetworkActivity.class);
            into("Locked", NetworkActivity.class);
            Activity folder = activity;
            until("what can be read, and what can't", () -> {
                String all = texts(activity.findViewById(R.id.videos));
                return all.contains("1280×536") && all.contains(app.getString(R.string.facts_unreadable));
            });
            if (server.equals("Basement")) picture("62-locked");
            into("locked.mp4", PlayerActivity.class);
            until("the reason", () -> activity.findViewById(R.id.problem_text).isShown());
            String why = main(() -> texts(activity.findViewById(R.id.problem_text)));
            android.util.Log.i("KinopenNetwork", server + " says about a locked video: " + why.trim());
            assertTrue(why, why.trim().length() > 10);
            if (server.equals("Basement")) picture("63-locked");
            assertFalse("It's not the connection", why.contains(app.getString(R.string.problem_network)));
            on.runOnMainSync(activity::finish);
            activity = folder;
            until("the folder again", () -> activity.hasWindowFocus());
            into("Closed", NetworkActivity.class);
            until("the reason", () -> activity.findViewById(R.id.message).isShown());
            finish();
            open.clear();
        }
    }

    /** Servers on the phone itself work without any network, so nothing is switched off. The others can't be reached */
    @Test
    public void withoutANetwork() throws Exception {
        start(NetworkActivity.at(app, null, null));
        Activity servers = activity;
        try {
            shell("cmd connectivity airplane-mode enable");
            SystemClock.sleep(5000);
            for (String server : new String[]{"Basement", "10.0.2.2", "Shelf", "Cloud"}) {
                into(server, NetworkActivity.class);
                // What was open before is still there. Pulling the list down asks again
                on.runOnMainSync(() -> ((NetworkActivity) activity).read());
                until("the reason", () -> texts(activity.findViewById(R.id.message_part)).contains("airplane mode"));
                if (server.equals("Basement")) picture("64-no-network");
                on.runOnMainSync(activity::finish);
                activity = servers;
                until("the servers", () -> activity.hasWindowFocus());
            }
        } finally {
            shell("cmd connectivity airplane-mode disable");
        }
        into("Basement", NetworkActivity.class);
        for (int n = 0; n < 30 && !main(() -> texts(activity.findViewById(R.id.videos)).contains("Clips\n")); n++) {
            on.runOnMainSync(() -> ((NetworkActivity) activity).read());
            SystemClock.sleep(2000);
        }
        until("the folder again", () -> texts(activity.findViewById(R.id.videos)).contains("Clips\n"));
        // First it's the phone network, and that costs money. The others go on with the Wi-Fi
        shell("svc wifi enable");
        boolean costs = true;
        for (int n = 0; n < 40 && costs; n++) {
            SystemClock.sleep(1500);
            try (android.database.Cursor c = app.getContentResolver().query(activity.getIntent().getData(), null, null, null, null)) {
                costs = c == null || c.getExtras().getBoolean(io.github.eugeniusz_gienek.kinopen.common.Contract.METERED);
            }
        }
        assertFalse("Still not in the Wi-Fi", costs);
    }

    @Test
    public void saysWhenItsGone() throws Exception {
        start(NetworkActivity.at(app, null, null));
        until("the servers", () -> texts(activity.findViewById(R.id.videos)).contains("Cloud\n"));
        finish();
        open.clear();
        Uri nowhere = io.github.eugeniusz_gienek.kinopen.common.Contract.server("no-such-server");
        start(NetworkActivity.at(app, nowhere, "Old one"));
        until("the reason", () -> activity.findViewById(R.id.message).isShown());
        assertFalse(main(() -> texts(activity.findViewById(R.id.message_part))).isEmpty());
        picture("55-gone");
    }

    /** Beside a video on a server, and in a folder of their own there */
    @Test
    public void findsSubtitlesOnTheServer() throws Exception {
        for (String c : new String[]{"subtitles", "subtitle_look"}) app.getSharedPreferences(c, Context.MODE_PRIVATE).edit().clear().commit();
        start(NetworkActivity.at(app, null, null));
        into("Basement", NetworkActivity.class);
        into("odd", NetworkActivity.class);
        into("Texts", NetworkActivity.class);
        on.runOnMainSync(Now.INSTANCE::newVideo);
        into("film.mp4", PlayerActivity.class);
        plays();
        PlayerActivity p = (PlayerActivity) activity;
        Captions says = activity.findViewById(R.id.subtitles);
        until("both of them", () -> p.subtitles().found().files.size() == 2);
        // The phone speaks English, and nobody has asked for these languages
        assertEquals("", main(says::shown));
        on.runOnMainSync(() -> p.subtitles().file(p.subtitles().found().files.get(0)));
        until("Polish ones, from before Unicode", () -> says.shown().equals("Zażółć gęślą jaźń"));
        picture("s1-subtitles");
        on.runOnMainSync(() -> p.subtitles().file(p.subtitles().found().files.get(1)));
        until("the ones from the folder", () -> says.shown().equals("From the folder"));
        assertEquals("de", main(() -> p.subtitles().file().language));
        app.getSharedPreferences("subtitles", Context.MODE_PRIVATE).edit().clear().commit();
    }
}
