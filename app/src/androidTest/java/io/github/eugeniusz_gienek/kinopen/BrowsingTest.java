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

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.concurrent.Callable;

/** With the clips that .github/play-on-phone.sh puts into Movies/Clips */
@RunWith(AndroidJUnit4.class)
public class BrowsingTest {
    private static final File CLIPS = new File("/storage/emulated/0/Movies/Clips");
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();
    private Activity activity;
    /** Those it leads back to */
    private final java.util.ArrayList<Activity> before = new java.util.ArrayList<>();

    @Before
    public void everythingAsAtFirst() throws Exception {
        for (String c : new String[]{Choices.TURNS, Choices.LIBRARY, Choices.PHONES_PICKER}) Choices.set(app, c, false);
        Choices.sort(app, Folders.BY_NAME);
        on.runOnMainSync(() -> Library.of(app).where(new Where()));
        if (Access.now(app) == Access.NONE) {
            // Before it's allowed: it says what for
            start(VideosActivity.at(app, null));
            assertTrue(main(() -> activity.findViewById(R.id.no_access).isShown()));
            picture("10-no-access");
            finish();
            on.getUiAutomation().grantRuntimePermission(app.getPackageName(), Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_VIDEO
                                                                                                             : Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        Folders.forgetAll();
    }

    @After
    public void finish() {
        if (activity != null) before.add(activity);
        // The one in front last, so that none of the others comes back
        on.runOnMainSync(() -> before.forEach(Activity::finish));
        before.clear();
        activity = null;
        on.waitForIdleSync();
    }

    private void start(Intent i) {
        // What was noted about the video before isn't about this one
        on.runOnMainSync(Now.INSTANCE::newVideo);
        activity = on.startActivitySync(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private <T> T main(Callable<T> what) throws Exception {
        Object[] got = new Object[2];
        on.runOnMainSync(() -> {
            try {
                got[0] = what.call();
            } catch (Exception e) {
                got[1] = e;
            }
        });
        if (got[1] != null) throw (Exception) got[1];
        @SuppressWarnings("unchecked") T t = (T) got[0];
        return t;
    }

    private void until(String what, Callable<Boolean> happens) throws Exception {
        for (int n = 0; n < 150; n++) {
            if (main(happens)) return;
            Thread.sleep(200);
        }
        picture("failed");
        throw new AssertionError("Didn't happen: " + what + "\n" + main(() -> texts(activity.getWindow().getDecorView())));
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

    private static String texts(View v) {
        if (!v.isShown()) return "";
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder b = new StringBuilder();
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) b.append(texts(((ViewGroup) v).getChildAt(n)));
        return b.toString();
    }

    /** All that's written in the row with this name */
    private String row(String name) {
        ListView list = activity.findViewById(R.id.videos);
        for (int n = 0; n < list.getChildCount(); n++) {
            String t = texts(list.getChildAt(n));
            if (t.contains(name + "\n")) return t;
        }
        return "";
    }

    /** Taps it, and waits for the page it leads to */
    private void tap(String name) throws Exception {
        Instrumentation.ActivityMonitor next = on.addMonitor((String) null, null, false);
        assertTrue(main(() -> {
            ListView list = activity.findViewById(R.id.videos);
            for (int n = 0; n < list.getChildCount(); n++)
                if (texts(list.getChildAt(n)).contains(name + "\n")) return list.performItemClick(list.getChildAt(n), n, n);
            return false;
        }));
        Activity a = on.waitForMonitorWithTimeout(next, 10_000);
        on.removeMonitor(next);
        if (a != null) {
            before.add(activity);
            activity = a;
        }
        on.waitForIdleSync();
    }

    @Test
    public void foldersSayWhatsInThem() throws Exception {
        start(VideosActivity.at(app, new File("/storage/emulated/0")));
        until("the folders", () -> row("Movies").contains("1 folder") && row("Alarms").contains("No videos"));
        assertFalse(main(() -> row("Android")).contains("Android"));
        picture("11-storage");
        tap("Movies");
        until("the folder in it", () -> row("Clips").contains("3 videos, 1 folder"));
        tap("Clips");
        until("the details", () -> row("wide.mp4").contains("1280×536 · 25 fps · H.264\nHW · AAC 1.0") && row("dts.mkv").contains("DTS"));
        until("the damaged one", () -> row("broken.mp4").contains(app.getString(R.string.facts_unreadable)));
        assertTrue(main(() -> row("wide.mp4")), main(() -> row("wide.mp4")).contains("1:00"));
        until("the folder there", () -> row("Odd ones").contains("3 videos"));
        picture("12-folder");
        on.runOnMainSync(() -> activity.findViewById(R.id.more).performClick());
        picture("12b-menu");
        on.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        tap("Odd ones");
        until("the details of these", () -> row("444.mp4").contains("1280×720 · 25 fps · H.264 4:4:4\nSW · FLAC") && row("pcm.mp4").contains("PCM 2.0"));
        assertTrue(main(() -> row("422-10.mkv")), main(() -> row("422-10.mkv")).contains("H.264 4:2:2 10 bit\nSW · AC-3 2.0"));
        assertTrue(main(() -> row("pcm.mp4")), main(() -> row("pcm.mp4")).contains("0:04"));
        picture("13-odd-ones");
        tap("444.mp4");
        assertTrue(activity.getClass().getName(), activity instanceof PlayerActivity);
        until("the video", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        finish();

        // The next time it starts there
        assertEquals(new File(CLIPS, "Odd ones"), Choices.folder(app));
    }

    /** Android counts playlists as music. They're there once somebody has allowed that, and so are the songs in them */
    @Test
    public void playlistsOnThePhone() throws Exception {
        if (!Access.music(app)) {
            start(VideosActivity.at(app, CLIPS));
            until("the videos", () -> !row("wide.mp4").isEmpty());
            assertTrue(main(() -> row("list.m3u8")).isEmpty());
            finish();
            on.getUiAutomation().grantRuntimePermission(app.getPackageName(), Manifest.permission.READ_MEDIA_AUDIO);
            Folders.forgetAll();
        }
        start(VideosActivity.at(app, CLIPS));
        until("the playlist", () -> row("list.m3u8").contains(app.getString(R.string.playlist)));
        assertTrue(main(() -> activity.findViewById(R.id.play_all).isShown()));
        tap("list.m3u8");
        until("what's in it", () -> texts(activity.findViewById(R.id.entries)).contains("From the folder below\n"));
        String all = main(() -> texts(activity.findViewById(R.id.entries)));
        assertFalse(all, all.contains(app.getString(R.string.entry_missing)) || all.contains(app.getString(R.string.entry_not_allowed)));
        assertTrue(all, all.contains("song.mp3\n") && all.contains("wide.mp4\n"));
        picture("13b-playlist");
    }

    /** Remembered while the app runs, and read again when it's pulled down */
    @Test
    public void readsAFolderOnlyOnce() throws Exception {
        start(VideosActivity.at(app, CLIPS));
        until("the videos", () -> !row("wide.mp4").isEmpty());
        java.util.List<Folders.Item> first = Folders.remembered(CLIPS);
        finish();
        start(VideosActivity.at(app, CLIPS));
        until("the videos again", () -> !row("wide.mp4").isEmpty());
        assertTrue(first == Folders.remembered(CLIPS));
        View list = activity.findViewById(R.id.videos);
        int[] at = new int[2];
        on.runOnMainSync(() -> list.getLocationOnScreen(at));
        float x = at[0] + list.getWidth() / 2f, y = at[1] + 40;
        long down = android.os.SystemClock.uptimeMillis();
        for (int n = 0; n <= 20; n++) touch(down, n == 0 ? android.view.MotionEvent.ACTION_DOWN : android.view.MotionEvent.ACTION_MOVE, x, y + n * 50);
        touch(down, android.view.MotionEvent.ACTION_UP, x, y + 1000);
        until("the folder read again", () -> first != Folders.remembered(CLIPS));
    }

    private void touch(long down, int action, float x, float y) {
        android.view.MotionEvent e = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0);
        e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        on.getUiAutomation().injectInputEvent(e, true);
        e.recycle();
    }

    @Test
    public void findsAllVideosWhenAsked() throws Exception {
        start(new Intent(app, SettingsActivity.class));
        picture("14-settings");
        Choices.set(app, Choices.LIBRARY, true);
        on.runOnMainSync(() -> {
            Library.of(app).open();
            ((SettingsActivity) activity).askToSearch(null);
        });
        picture("15-question");
        assertFalse(Library.of(app).searching());
        on.runOnMainSync(() -> Library.of(app).search());
        until("the end of the search", () -> Library.of(app).searchedAt() > 0 && !Library.of(app).searching());
        assertEquals(6, (int) main(() -> Library.of(app).videos().size()));
        finish();

        start(VideosActivity.all(app));
        until("all of them", () -> !row("wide.mp4").isEmpty() && !row("444.mp4").isEmpty());
        picture("16-all");
        on.runOnMainSync(() -> ((EditText) activity.findViewById(R.id.look_for)).setText("odd sw"));
        until("two of them", () -> row("wide.mp4").isEmpty() && !row("444.mp4").isEmpty() && !row("422-10.mkv").isEmpty() && row("pcm.mp4").isEmpty());
        finish();

        // Kept, also without the memory of this run
        start(new Intent(app, StartActivity.class));
        until("the number", () -> texts(activity.findViewById(R.id.library)).contains("Library\n6 files"));
        picture("1b-start");
        // Off: nothing stays
        Choices.set(app, Choices.LIBRARY, false);
        on.runOnMainSync(() -> Library.of(app).remove());
        assertEquals(0, (int) main(() -> Library.of(app).videos().size()));
        assertEquals(0, Library.of(app).searchedAt());
    }

    private void search() throws Exception {
        on.runOnMainSync(() -> Library.of(app).search());
        until("the end of the search", () -> Library.of(app).searchedAt() > 0 && !Library.of(app).searching() && !Library.of(app).wider());
    }

    private void tick(String name) throws Exception {
        assertTrue(main(() -> {
            ListView list = activity.findViewById(R.id.videos);
            for (int n = 0; n < list.getChildCount(); n++)
                if (texts(list.getChildAt(n)).contains(name + "\n")) return list.getChildAt(n).findViewById(R.id.item_check).performClick();
            return false;
        }));
    }

    private int found() throws Exception {
        return main(() -> Library.of(app).videos().size());
    }

    @Test
    public void searchesOnlyTheChosenFolders() throws Exception {
        Choices.set(app, Choices.LIBRARY, true);
        start(new Intent(app, SettingsActivity.class));
        on.runOnMainSync(() -> Library.of(app).open());
        search();
        assertEquals(6, found());
        finish();

        // Everything but one: the list follows at once
        start(WhereActivity.at(app, null));
        until("the folders", () -> row("Movies").contains("6 videos") && row("Alarms").contains("No videos"));
        picture("18-where");
        tap("Movies");
        tap("Clips");
        until("the folder there", () -> row("Odd ones").contains("3 videos"));
        tick("Odd ones");
        until("three of them", () -> Library.of(app).videos().size() == 3 && row("Odd ones").contains("3 videos, left out"));
        assertTrue(main(() -> row("Everything in “Clips”")), main(() -> row("Everything in “Clips”")).contains("3 of 6 videos"));
        picture("19-one-left-out");
        assertFalse(main(() -> Library.of(app).wider()));
        search();
        assertEquals(3, found());
        assertEquals(6, (int) main(() -> Library.of(app).known(CLIPS)));

        // Only that one: what isn't known has to be searched
        String phone = "/storage/emulated/0", odd = new File(CLIPS, "Odd ones").getPath();
        on.runOnMainSync(() -> Library.of(app).where(new Where().with(phone, false).with(odd, true)));
        assertEquals(3, found());
        assertTrue(main(() -> Library.of(app).wider()));
        search();
        assertEquals(3, found());
        finish();

        start(new Intent(app, SettingsActivity.class));
        until("it said in the settings", () -> texts(activity.findViewById(R.id.list)).contains("Only Odd ones"));
        assertTrue(main(() -> texts(activity.findViewById(R.id.list))).contains(BuildConfig.VERSION_NAME));
        picture("20-settings");
        on.runOnMainSync(() -> ((SettingsActivity) activity).askToSearch(null));
        picture("21-question");
        on.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);

        // Nothing: there's nothing to start, either
        finish();
        on.runOnMainSync(() -> Library.of(app).where(new Where().with(phone, false)));
        start(WhereActivity.at(app, null));
        assertEquals(0, found());
        assertFalse(main(() -> activity.findViewById(R.id.search).isEnabled()));
        Choices.set(app, Choices.LIBRARY, false);
        on.runOnMainSync(() -> Library.of(app).remove());
    }

    @Test
    public void startPageStaysShort() throws Exception {
        String[] clips = {"broken.mp4", "dts.mkv", "wide.mp4", "Odd ones/444.mp4", "Odd ones/pcm.mp4", "Odd ones/422-10.mkv"};
        for (String c : clips) Recent.note(app, android.net.Uri.fromFile(new File(CLIPS, c)), c, 0, 6000);
        start(new Intent(app, StartActivity.class));
        ViewGroup last = activity.findViewById(R.id.recent);
        until("the last ones", () -> last.getChildCount() == 5);
        picture("22-start");
        on.runOnMainSync(() -> activity.findViewById(R.id.recent_more).performClick());
        assertTrue(main(() -> last.getChildCount() > 5));
        for (String c : clips) Recent.remove(app, android.net.Uri.fromFile(new File(CLIPS, c)));
    }

    @Test
    public void turnsOnlyWhenAllowed() throws Exception {
        start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(android.net.Uri.fromFile(new File(CLIPS, "wide.mp4"))));
        until("the video", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        View root = activity.findViewById(R.id.root);
        until("lying, although the phone stands", () -> root.getWidth() > root.getHeight());
        finish();

        Choices.set(app, Choices.TURNS, true);
        start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(android.net.Uri.fromFile(new File(CLIPS, "wide.mp4"))));
        until("the video again", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        View r = activity.findViewById(R.id.root), s = activity.findViewById(R.id.stage);
        until("standing, like the phone", () -> r.getWidth() < r.getHeight() && s.getWidth() == r.getWidth());
        picture("17-standing");
        on.runOnMainSync(() -> activity.findViewById(R.id.settings).performClick());
        picture("17b-standing-settings");
    }
}
