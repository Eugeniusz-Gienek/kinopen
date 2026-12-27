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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Language;
import io.github.eugeniusz_gienek.kinopen.common.Match;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

/** The start page, the row at the bottom, and playlists that are made and changed in Kinopen */
@RunWith(AndroidJUnit4.class)
public class PagesTest {
    private static final File CLIPS = new File("/storage/emulated/0/Movies/Clips");

    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();

    @Before
    public void fresh() throws Exception {
        on.getUiAutomation().grantRuntimePermission(app.getPackageName(), Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_VIDEO
                                                                                                         : Manifest.permission.READ_EXTERNAL_STORAGE);
        app.getSharedPreferences("recent", Context.MODE_PRIVATE).edit().clear().commit();
        for (String c : new String[]{Choices.TURNS, Choices.LIBRARY, Choices.PHONES_PICKER, Choices.ASK_PLAY}) Choices.set(app, c, false);
        Choices.sort(app, Folders.BY_NAME);
        Choices.folder(app, CLIPS);
        on.runOnMainSync(() -> {
            Queue.of(app).clear();
            Library.of(app).where(new Where());
        });
        for (Playlists.Saved s : Playlists.all(app)) assertTrue(s.file.delete());
        Folders.forgetAll();
    }

    @After
    public void close() {
        on.runOnMainSync(() -> {
            for (Stage s : new Stage[]{Stage.STOPPED, Stage.PAUSED, Stage.RESUMED})
                for (Activity a : new ArrayList<>(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(s))) a.finish();
        });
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

    /** The page somebody sees now. On the main thread */
    private Activity front() {
        Collection<Activity> all = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED);
        return all.isEmpty() ? null : all.iterator().next();
    }

    private void until(String what, Callable<Boolean> happens) throws Exception {
        for (int n = 0; n < 100; n++) {
            if (main(() -> front() != null && happens.call())) return;
            Thread.sleep(200);
        }
        picture("failed-pages-" + what.replaceAll("[^a-z]", "-"));
        throw new AssertionError("Didn't happen: " + what + "\n" + main(() -> front() == null ? "nothing in front" : front() + "\n" + texts(front().getWindow().getDecorView())));
    }

    private static String texts(View v) {
        if (v.getVisibility() != View.VISIBLE) return "";
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder all = new StringBuilder();
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) all.append(texts(((ViewGroup) v).getChildAt(n)));
        return all.toString();
    }

    private String said(int id) {
        View v = front().findViewById(id);
        return v == null || !v.isShown() ? "" : texts(v);
    }

    private boolean is(Class<? extends Activity> page) {
        return page.isInstance(front());
    }

    private void click(int id) throws Exception {
        assertTrue(main(() -> front().findViewById(id).performClick()));
        on.waitForIdleSync();
    }

    /** In a menu or a question that's in front */
    private void tapText(String text) throws Exception {
        for (int n = 0; n < 50; n++) {
            AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow();
            if (root != null) for (AccessibilityNodeInfo i : root.findAccessibilityNodeInfosByText(text)) {
                // The buttons of a question have it in capital letters
                if (!text.equalsIgnoreCase(String.valueOf(i.getText()))) continue;
                AccessibilityNodeInfo at = i;
                while (at != null && !at.isClickable()) at = at.getParent();
                if (at != null && at.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    on.waitForIdleSync();
                    return;
                }
            }
            Thread.sleep(200);
        }
        picture("failed-pages-tap");
        throw new AssertionError("There's no " + text);
    }

    private void start(Intent i) {
        on.startActivitySync(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        on.waitForIdleSync();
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

    private static Entry clip(String name) {
        return new Entry(Uri.fromFile(new File(CLIPS, name)), new File(name).getName(), null, 0);
    }

    // ---- An add-on that isn't for this Kinopen

    /** In a question that's in front, too */
    private void seen(String text) throws Exception {
        for (int n = 0; n < 50; n++) {
            AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow();
            if (root != null) for (AccessibilityNodeInfo i : root.findAccessibilityNodeInfosByText(text)) if (text.equalsIgnoreCase(String.valueOf(i.getText()))) return;
            Thread.sleep(200);
        }
        picture("failed-pages-seen");
        throw new AssertionError("Not to be seen: " + text);
    }

    private void leaveAndOpen() throws Exception {
        on.getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
        for (int n = 0; n < 50 && main(() -> front() != null); n++) Thread.sleep(200);
        Thread.sleep(1000);
        on.getUiAutomation().executeShellCommand("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n " + app.getPackageName() + "/.StartActivity").close();
    }

    /** Each time Kinopen is opened, and nothing from a server until they're the same */
    @Test
    public void warnsAboutAnAddonThatDoesntMatch() throws Exception {
        Assume.assumeTrue("Without the add-on", Addon.installed(app));
        Match m = Match.now(app);
        assertEquals("Android tells about the other one", BuildConfig.VERSION_NAME + " " + BuildConfig.VERSION_NAME, m.kinopen + " " + m.addon);
        assertTrue(m.fits() && Addon.works(app));
        Uri video = Contract.inside(Contract.server("nobody"), null, "From a server.mp4", false);
        Recent.note(app, video, "From a server.mp4", 0, 60_000);
        String says = app.getString(R.string.match_about, BuildConfig.VERSION_NAME, "1.2.0");
        try {
            Match.pretended = "1.2.0 28";
            start(new Intent(app, StartActivity.class));
            seen(says);
            seen(app.getString(R.string.match_remove));
            picture("n1-other-version");
            tapText(app.getString(R.string.close));
            // It's still in the list, but it doesn't play
            until("the list", () -> is(StartActivity.class) && front().hasWindowFocus() && said(R.id.recent).contains("From a server.mp4"));
            on.runOnMainSync(() -> ((ViewGroup) front().findViewById(R.id.recent)).getChildAt(0).performClick());
            seen(says);
            tapText(app.getString(R.string.close));
            until("still there", () -> is(StartActivity.class) && front().hasWindowFocus());

            // Once is enough while one looks around
            click(R.id.nav_network);
            until("the page about it", () -> is(NetworkActivity.class) && said(R.id.message).equals(says + "\n") && said(R.id.message_does).equals(app.getString(R.string.match_update_addon) + "\n")
                                             && said(R.id.message_remove).equals(app.getString(R.string.match_remove) + "\n") && said(R.id.servers).isEmpty());
            picture("n2-network-page");
            assertTrue("No question in front of it", main(() -> front().hasWindowFocus()));

            // But next time it's there again
            leaveAndOpen();
            seen(says);
            tapText(app.getString(R.string.close));
            // The other way round it's Kinopen that has to be updated
            Match.pretended = "9.0.0 999";
            leaveAndOpen();
            seen(app.getString(R.string.match_about, BuildConfig.VERSION_NAME, "9.0.0"));
            seen(app.getString(R.string.match_update_app));
            tapText(app.getString(R.string.close));

            try {
                Reading.whole(app, video, 1000);
                throw new AssertionError("It was read");
            } catch (java.io.FileNotFoundException e) {
                assertEquals(Addon.says(app), e.getMessage());
            }
        } finally {
            Match.pretended = null;
        }
        // Everything is fine again, without a word
        leaveAndOpen();
        until("the start page", () -> front() != null && front().hasWindowFocus());
        Thread.sleep(1000);
        assertTrue(main(() -> front().hasWindowFocus()));
        start(NetworkActivity.at(app, null, null));
        until("the servers, or none", () -> is(NetworkActivity.class) && !said(R.id.message).contains("1.2.0") && !said(R.id.message).contains("9.0.0") && said(R.id.message_remove).isEmpty());
    }

    // ---- The row at the bottom

    private int pages() {
        int most = 0;
        for (ActivityManager.AppTask t : app.getSystemService(ActivityManager.class).getAppTasks()) most = Math.max(most, t.getTaskInfo().numActivities);
        return most;
    }

    private void goes(int button, Class<? extends Activity> to) throws Exception {
        click(button);
        until(to.getSimpleName(), () -> is(to) && front().findViewById(button).isSelected());
        // One place, and only one, is where one is
        assertEquals(1, (int) main(() -> {
            int n = 0;
            for (int id : new int[]{R.id.nav_home, R.id.nav_network, R.id.nav_playlists, R.id.nav_library, R.id.nav_open}) if (front().findViewById(id).isSelected()) n++;
            return n;
        }));
        until("only the start page behind it", () -> pages() == (button == R.id.nav_home ? 1 : 2));
    }

    /** From each place to each other one, and always back to the start page */
    @Test
    public void rowLeadsEverywhere() throws Exception {
        start(new Intent(app, StartActivity.class));
        Activity first = main(this::front);
        int[] at = new int[2], x = new int[5];
        int[] row = {R.id.nav_home, R.id.nav_network, R.id.nav_playlists, R.id.nav_library, R.id.nav_open};
        on.runOnMainSync(() -> {
            for (int n = 0; n < row.length; n++) {
                front().findViewById(row[n]).getLocationInWindow(at);
                x[n] = at[0];
            }
        });
        assertTrue("From left to right " + Arrays.toString(x), x[0] < x[1] && x[1] < x[2] && x[2] < x[3] && x[3] < x[4]);
        assertTrue("This is where one is", main(() -> front().findViewById(R.id.nav_home).isSelected()));

        goes(R.id.nav_library, VideosActivity.class);
        picture("c2-no-library");
        goes(R.id.nav_playlists, PlaylistsActivity.class);
        goes(R.id.nav_network, NetworkActivity.class);
        goes(R.id.nav_open, VideosActivity.class);
        until("the folder", () -> said(R.id.videos).contains("wide.mp4\n"));
        picture("c3-folder");
        // Once more: to the top of this place
        goes(R.id.nav_open, VideosActivity.class);
        until("the top folder", () -> said(R.id.videos).contains("Movies\n") && !said(R.id.videos).contains("wide.mp4\n"));
        // Home, also from further inside
        on.runOnMainSync(() -> front().startActivity(VideosActivity.at(app, CLIPS)));
        until("the folder again", () -> said(R.id.folder_name).equals("Clips\n") && pages() == 3);
        goes(R.id.nav_home, StartActivity.class);
        assertSame("The one from the beginning", first, main(this::front));
        goes(R.id.nav_home, StartActivity.class);
        goes(R.id.nav_playlists, PlaylistsActivity.class);
        on.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        until("the start page", () -> is(StartActivity.class));
        assertSame("Still the same one", first, main(this::front));
        assertEquals(1, pages());

        // And with the buttons of the start page
        for (Object[] b : new Object[][]{{R.id.library, VideosActivity.class}, {R.id.network, NetworkActivity.class}, {R.id.playlists, PlaylistsActivity.class},
                {R.id.settings_tile, SettingsActivity.class}, {R.id.settings, SettingsActivity.class}, {R.id.info, PhoneActivity.class}, {R.id.open, VideosActivity.class}}) {
            click((int) b[0]);
            Class<?> page = (Class<?>) b[1];
            until(page.getSimpleName(), () -> page.isInstance(front()) && front().findViewById(R.id.nav).isShown());
            click(R.id.back);
            until("the start page again", () -> is(StartActivity.class));
        }
    }

    /** For whoever doesn't find the "i" */
    @Test
    public void settingsLeadToThePhone() throws Exception {
        start(new Intent(app, SettingsActivity.class));
        on.runOnMainSync(() -> {
            android.widget.ScrollView s = front().findViewById(R.id.scroll);
            s.scrollTo(0, s.getChildAt(0).getHeight());
        });
        until("it's the last one", () -> {
            ViewGroup list = front().findViewById(R.id.list);
            View phone = list.findViewById(R.id.phone);
            return phone.getGlobalVisibleRect(new android.graphics.Rect()) && list.indexOfChild(phone) == list.getChildCount() - 2
                   && texts(phone).startsWith(app.getString(R.string.phone) + "\n") && texts(list.getChildAt(list.getChildCount() - 1)).contains(BuildConfig.VERSION_NAME);
        });
        picture("c6-settings-end");
        click(R.id.phone);
        until("the page", () -> is(PhoneActivity.class));
        click(R.id.back);
        until("the settings again", () -> is(SettingsActivity.class));
    }

    /** The small window goes on playing, whatever is tapped behind it */
    @Test
    public void rowLeavesTheSmallWindowAlone() throws Exception {
        start(new Intent(app, StartActivity.class));
        on.runOnMainSync(() -> {
            // Those of the video before aren't about this one
            Now.INSTANCE.newVideo();
            ((Page) front()).play(clip("wide.mp4").uri);
        });
        until("the video", () -> is(PlayerActivity.class) && String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        PlayerActivity player = (PlayerActivity) main(this::front);
        if (!main(() -> {
            if (!player.findViewById(R.id.controls).isShown()) player.tap();
            return player.findViewById(R.id.small_window).isShown();
        })) return;
        on.runOnMainSync(() -> player.findViewById(R.id.small_window).performClick());
        for (int n = 0; n < 100 && !main(player::isInPictureInPictureMode); n++) Thread.sleep(200);
        Activity[] behind = new Activity[1];
        for (int n = 0; n < 100 && behind[0] == null; n++) {
            Thread.sleep(200);
            on.runOnMainSync(() -> {
                for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) if (a instanceof StartActivity) behind[0] = a;
            });
        }
        if (behind[0] == null) picture("failed-pages-behind");
        assertNotNull("The start page behind it. " + main(() -> player.isInPictureInPictureMode() + " " + app.getSystemService(ActivityManager.class).getAppTasks().stream()
                .map(t -> t.getTaskInfo().numActivities + " " + t.getTaskInfo().topActivity).collect(Collectors.toList()) + "\n" + String.join("\n", Now.INSTANCE.events())), behind[0]);
        for (int button : new int[]{R.id.nav_library, R.id.nav_playlists, R.id.nav_open}) {
            on.runOnMainSync(() -> {
                for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED))
                    if (a instanceof Page) {
                        a.findViewById(button).performClick();
                        break;
                    }
            });
            Thread.sleep(1500);
            assertTrue("Still there", main(() -> player.isInPictureInPictureMode() && !player.isFinishing() && !player.isDestroyed()));
        }
        picture("c4-small-window");
        assertFalse(String.join("\n", main(Now.INSTANCE::events)).contains("stopped"));
    }

    // ---- The start page

    @Test
    public void lastOnesHavePictures() throws Exception {
        Recent.note(app, clip("dts.mkv").uri, "dts.mkv", 0, 3000);
        Recent.note(app, clip("Odd ones/pcm.mp4").uri, "Ein sehr langer Name, der nicht in eine Zeile passt - Live 2026.mp4", 0, 4000);
        Recent.note(app, clip("wide.mp4").uri, "wide.mp4", 23_000, 60_000);
        start(new Intent(app, StartActivity.class));
        until("their pictures", () -> {
            ViewGroup last = front().findViewById(R.id.recent);
            if (last.getChildCount() != 3) return false;
            for (int n = 0; n < 3; n++) if (!(((ImageView) last.getChildAt(n).findViewById(R.id.video_picture)).getDrawable() instanceof BitmapDrawable)) return false;
            return true;
        });
        until("how far it was watched", () -> said(R.id.recent).contains("0:23 of 1:00\n"));
        picture("c1-start");
        for (String l : new String[]{"pl", "de", "el", "tr", "ar"}) {
            on.runOnMainSync(() -> Language.set(app, l));
            Thread.sleep(1500);
            until("the page in " + l, () -> is(StartActivity.class) && front().findViewById(R.id.nav).isShown());
            picture("c1-start-" + l);
        }
        on.runOnMainSync(() -> Language.set(app, Language.PHONE));
        Thread.sleep(1500);
        on.runOnMainSync(() -> front().setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        until("lying", () -> is(StartActivity.class) && front().getWindow().getDecorView().getWidth() > front().getWindow().getDecorView().getHeight());
        picture("c1-start-lying");
    }

    private File uhd() throws Exception {
        File to = new File(app.getExternalFilesDir("sharp"), "sharp.mp4");
        try (java.io.InputStream in = on.getContext().getAssets().open("sharp.mp4"); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        return to;
    }

    private String mark(int list, String name) {
        ViewGroup l = front().findViewById(list);
        for (int n = 0; n < l.getChildCount(); n++) if (texts(l.getChildAt(n)).contains(name + "\n")) {
            TextView m = l.getChildAt(n).findViewById(R.id.mark);
            return m != null && m.isShown() ? m.getText().toString() : "";
        }
        return "no such row";
    }

    /** In all the lists, and only on those that are */
    @Test
    public void marks4K() throws Exception {
        File sharp = uhd();
        Entry e = new Entry(Uri.fromFile(sharp), "sharp.mp4", null, 0);
        Recent.note(app, clip("wide.mp4").uri, "wide.mp4", 0, 60_000);
        Recent.note(app, e.uri, "sharp.mp4", 0, 2000);
        start(new Intent(app, StartActivity.class));
        until("the mark on the start page", () -> mark(R.id.recent, "sharp.mp4").equals("4K") && said(R.id.recent).contains("1280×536"));
        assertEquals("", main(() -> mark(R.id.recent, "wide.mp4")));
        picture("c7-4k");
        start(VideosActivity.at(app, sharp.getParentFile()));
        until("the mark in its folder", () -> is(VideosActivity.class) && mark(R.id.videos, "sharp.mp4").equals("4K"));
        Playlists.save(app, "Sharp", Arrays.asList(clip("wide.mp4"), e));
        start(PlaylistActivity.at(app, Uri.fromFile(Playlists.all(app).get(0).file), "Sharp"));
        until("the mark in a playlist", () -> is(PlaylistActivity.class) && mark(R.id.entries, "sharp.mp4").equals("4K"));
        assertEquals("", main(() -> mark(R.id.entries, "wide.mp4")));
        assertTrue(sharp.delete());
    }

    /** From the phone's file picker: there's an address, but no file */
    @Test
    public void picturesWithoutAFile() throws Exception {
        Uri[] known = new Uri[1];
        java.util.concurrent.CountDownLatch there = new java.util.concurrent.CountDownLatch(1);
        MediaScannerConnection.scanFile(app, new String[]{clip("wide.mp4").file().getPath()}, null, (path, uri) -> {
            known[0] = uri;
            there.countDown();
        });
        assertTrue(there.await(20, java.util.concurrent.TimeUnit.SECONDS));
        assertNotNull(known[0]);
        ImageView in = new ImageView(app);
        Uri video = known[0];
        on.runOnMainSync(() -> Thumbnails.show(in, video));
        for (int n = 0; n < 50 && !(in.getDrawable() instanceof BitmapDrawable); n++) Thread.sleep(200);
        String why = "";
        if (!(in.getDrawable() instanceof BitmapDrawable)) try {
            why = " " + app.getContentResolver().loadThumbnail(video, new android.util.Size(384, 216), null);
        } catch (Exception e) {
            why = " " + e;
        }
        assertTrue(video + why, in.getDrawable() instanceof BitmapDrawable);
    }

    /** Nothing is searched before somebody says so */
    @Test
    public void libraryAsksFirst() throws Exception {
        start(VideosActivity.all(app));
        until("the button", () -> front().findViewById(R.id.search_first).isShown() && !front().findViewById(R.id.look_for).isShown());
        assertFalse(main(() -> Library.of(app).searching()));
        click(R.id.search_first);
        tapText(app.getString(R.string.cancel));
        assertFalse(Choices.on(app, Choices.LIBRARY));
        until("the page again", () -> front().hasWindowFocus());
        click(R.id.search_first);
        until("the question", () -> !front().hasWindowFocus());
        tapText(app.getString(R.string.search));
        until("the videos", () -> said(R.id.videos).contains("wide.mp4\n") && !Library.of(app).searching() && !front().findViewById(R.id.search_first).isShown());
        assertTrue(Choices.on(app, Choices.LIBRARY));
        picture("c5-library");
        Choices.set(app, Choices.LIBRARY, false);
        on.runOnMainSync(() -> Library.of(app).remove());
    }

    // ---- Playlists

    private void tapRow(String name) throws Exception {
        until(name, () -> said(R.id.videos).contains(name + "\n"));
        assertTrue(main(() -> {
            ListView list = front().findViewById(R.id.videos);
            for (int n = 0; n < list.getChildCount(); n++)
                if (texts(list.getChildAt(n)).contains(name + "\n")) return list.performItemClick(list.getChildAt(n), list.getFirstVisiblePosition() + n, 0);
            return false;
        }));
        on.waitForIdleSync();
    }

    private List<String> written(File list) throws Exception {
        // After everything that's still on its way there
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        Playlists.later(done::countDown);
        done.await();
        List<String> names = new ArrayList<>();
        for (Playlist.Row r : Playlist.read(app, Uri.fromFile(list)).rows) names.add(r.name);
        return names;
    }

    private static List<String> rows(PlaylistActivity in) {
        return in.names();
    }

    @Test
    public void createsAPlaylist() throws Exception {
        start(new Intent(app, StartActivity.class));
        click(R.id.playlists);
        until("the page", () -> is(PlaylistsActivity.class) && said(R.id.message).contains(app.getString(R.string.playlist_add)));
        picture("d1-no-playlists");
        click(R.id.create);
        on.sendStringSync("Loud ones");
        picture("d2-name");
        tapText(app.getString(R.string.save));
        until("the empty playlist", () -> is(PlaylistActivity.class) && said(R.id.folder_name).equals("Loud ones\n") && said(R.id.message).contains(app.getString(R.string.playlist_add_videos)));
        picture("d3-empty");
        File list = Playlists.all(app).get(0).file;
        click(R.id.add_videos);
        if (Addon.installed(app)) {
            picture("d4-where-from");
            tapText(app.getString(R.string.playlist_from_phone));
        }
        until("the folder", () -> is(VideosActivity.class) && said(R.id.choose_bar).startsWith("Loud ones\nNo videos\n") && !front().findViewById(R.id.nav).isShown());
        assertFalse("Only videos to choose from", main(() -> said(R.id.videos)).contains("list.m3u8"));
        tapRow("wide.mp4");
        tapRow("dts.mkv");
        until("two of them", () -> said(R.id.choose_count).equals("2 videos\n"));
        picture("d5-choosing");
        tapRow("dts.mkv");
        until("one of them", () -> said(R.id.choose_count).equals("1 video\n"));
        tapRow("Odd ones");
        until("the next folder", () -> said(R.id.folder_name).equals("Odd ones\n") && said(R.id.choose_count).equals("1 video\n"));
        click(R.id.play_all);
        until("all of these", () -> said(R.id.choose_count).equals("4 videos\n"));
        picture("d6-all-ticked");
        click(R.id.choose_done);
        until("the playlist", () -> is(PlaylistActivity.class) && rows((PlaylistActivity) front()).size() == 4 && said(R.id.play_all).length() > 0);
        assertEquals(Arrays.asList("wide.mp4", "422-10.mkv", "444.mp4", "pcm.mp4"), written(list));
        until("its videos can be played", () -> !said(R.id.entries).contains(app.getString(R.string.entry_missing)));
        picture("d7-playlist");
        assertEquals("Start page, playlists, this one", 3, pages());

        // Another name
        click(R.id.more);
        tapText(app.getString(R.string.playlist_rename));
        until("the question", () -> !front().hasWindowFocus());
        on.sendKeyDownUpSync(KeyEvent.KEYCODE_MOVE_END);
        on.sendStringSync(" 2");
        tapText(app.getString(R.string.save));
        until("the new name", () -> said(R.id.folder_name).equals("Loud ones 2\n"));
        assertEquals(Collections.singletonList("Loud ones 2"), Playlists.all(app).stream().map(s -> s.name).collect(Collectors.toList()));
        click(R.id.back);
        until("the list of them", () -> is(PlaylistsActivity.class) && said(R.id.playlists).equals("Loud ones 2\n4 videos\n"));
        picture("d8-playlists");
    }

    /** Whatever somebody does with it, the page and the file have the same in the same order */
    @Test
    public void staysTheSameInTheFile() throws Exception {
        List<Entry> all = new ArrayList<>();
        for (int n = 0; n < 12; n++) all.add(new Entry(Uri.fromFile(new File(CLIPS, "Clip " + n + ".mp4")), "Clip " + n + ".mp4", null, 0));
        all.set(3, clip("wide.mp4"));
        all.set(5, new Entry(Uri.parse("content://somewhere/else/7"), "Seven", "Seven", 0));
        Playlists.save(app, "Order", all);
        File list = Playlists.all(app).get(0).file;
        start(PlaylistActivity.at(app, Uri.fromFile(list), "Order"));
        until("all of them", () -> rows((PlaylistActivity) front()).size() == 12);
        Random r = new Random(3);
        for (int n = 0; n < 80; n++) {
            int what = r.nextInt(5);
            on.runOnMainSync(() -> {
                PlaylistActivity p = (PlaylistActivity) front();
                int size = rows(p).size();
                if (what < 2) p.moved(r.nextInt(size), r.nextInt(size));
                else if (what == 2 && size > 6) p.removed(r.nextInt(size));
                else if (what == 3 && p.findViewById(R.id.undo_bar).getVisibility() == View.VISIBLE) p.findViewById(R.id.undo).performClick();
                // In the middle of it
                else if (what == 4) on.callActivityOnResume(p);
            });
            if (n % 20 == 0) assertEquals(main(() -> rows((PlaylistActivity) front())), written(list));
        }
        assertEquals(main(() -> rows((PlaylistActivity) front())), written(list));
        on.runOnMainSync(() -> ((PlaylistActivity) front()).removed(1));
        until("the way back", () -> front().findViewById(R.id.undo_bar).isShown());
        picture("d9-undo");
    }

    /** With a long press somewhere else: into one that's there, or a new one. Nothing gets in twice */
    @Test
    public void addsFromElsewhere() throws Exception {
        start(VideosActivity.at(app, CLIPS));
        until("the folder", () -> said(R.id.videos).contains("wide.mp4\n"));
        on.runOnMainSync(() -> ((Page) front()).toPlaylist(Collections.singletonList(clip("wide.mp4"))));
        // There's none yet, so it asks for a name right away
        until("the question", () -> !front().hasWindowFocus());
        on.sendStringSync("One");
        tapText(app.getString(R.string.save));
        until("the page again", () -> front().hasWindowFocus());
        File one = null;
        for (int n = 0; n < 50 && one == null; n++) {
            Thread.sleep(100);
            for (Playlists.Saved s : Playlists.all(app)) one = s.file;
        }
        assertEquals(Collections.singletonList("wide.mp4"), written(one));
        on.runOnMainSync(() -> ((Page) front()).toPlaylist(Arrays.asList(clip("wide.mp4"), clip("dts.mkv"))));
        until("which one", () -> !front().hasWindowFocus());
        picture("e1-which");
        tapText("One");
        until("the page once more", () -> front().hasWindowFocus());
        assertEquals(Arrays.asList("wide.mp4", "dts.mkv"), written(one));
        // As it's kept, it's what others can read, too
        String content = new String(Playlists.read(one), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(content, content.startsWith("#EXTM3U\n#PLAYLIST:One\n") && content.contains("\n" + CLIPS.getPath() + "/dts.mkv\n"));
    }
}
