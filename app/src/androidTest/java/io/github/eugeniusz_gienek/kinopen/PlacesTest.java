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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.core.content.FileProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/** Where videos are, and where Kinopen saves something */
@RunWith(AndroidJUnit4.class)
public class PlacesTest {
    private static final File CLIPS = new File("/storage/emulated/0/Movies/Clips");
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();
    private Activity activity;

    @Before
    public void empty() {
        app.getSharedPreferences("recent", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("spots", Context.MODE_PRIVATE).edit().clear().commit();
        on.runOnMainSync(() -> Queue.of(app).clear());
        roots();
    }

    @After
    public void close() {
        if (activity != null) on.runOnMainSync(activity::finish);
        activity = null;
        app.getSharedPreferences("spots", Context.MODE_PRIVATE).edit().clear().commit();
        on.waitForIdleSync();
    }

    private String phone(String folder) {
        return app.getString(R.string.phone_name) + " · " + folder;
    }

    private void mayRead() {
        for (String p : Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.READ_MEDIA_VIDEO} : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE})
            on.getUiAutomation().grantRuntimePermission(app.getPackageName(), p);
    }

    private void start(Intent i) {
        on.runOnMainSync(Now.INSTANCE::newVideo);
        activity = on.startActivitySync(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private <T extends Activity> T opens(Class<T> page, Runnable by) throws Exception {
        Instrumentation.ActivityMonitor m = on.addMonitor(page.getName(), null, false);
        on.runOnMainSync(by);
        Activity a = on.waitForMonitorWithTimeout(m, 20_000);
        on.removeMonitor(m);
        assertNotNull(page.getSimpleName(), a);
        until("it's in front", a::hasWindowFocus);
        return page.cast(a);
    }

    private <R> R main(Callable<R> what) throws Exception {
        List<R> got = new ArrayList<>();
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
        for (int n = 0; n < 300; n++) {
            if (main(happens)) return;
            Thread.sleep(50);
        }
        picture("failed-" + what.replaceAll("[^a-z]", "-"));
        throw new AssertionError("Didn't happen: " + what + "\n" + String.join("\n", main(Now.INSTANCE::events)) + "\n" + main(() -> Recent.all(app).isEmpty() ? "" : Recent.all(app).get(0).uri));
    }

    private void picture(String name) throws Exception {
        Thread.sleep(700);
        Bitmap b = null;
        for (int k = 0; k < 5 && b == null; k++) b = on.getUiAutomation().takeScreenshot();
        File dir = new File(app.getExternalFilesDir(null), "pictures");
        if (b == null || (!dir.exists() && !dir.mkdirs())) return;
        try (OutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) {
            b.compress(Bitmap.CompressFormat.JPEG, 60, o);
        }
    }

    private static String texts(View v) {
        StringBuilder b = new StringBuilder();
        if (v instanceof TextView && v.isShown()) b.append(((TextView) v).getText()).append('\n');
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) b.append(texts(((ViewGroup) v).getChildAt(n)));
        return b.toString();
    }

    private List<AccessibilityNodeInfo> roots() {
        if (Build.VERSION.SDK_INT >= 34) on.getUiAutomation().clearCache();
        android.accessibilityservice.AccessibilityServiceInfo i = on.getUiAutomation().getServiceInfo();
        i.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        on.getUiAutomation().setServiceInfo(i);
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        all.add(on.getUiAutomation().getRootInActiveWindow());
        for (AccessibilityWindowInfo w : on.getUiAutomation().getWindows()) all.add(w.getRoot());
        return all;
    }

    /** Also on pages of Android itself */
    private void press(String text) throws Exception {
        for (long until = SystemClock.uptimeMillis() + 30_000; SystemClock.uptimeMillis() < until; SystemClock.sleep(300))
            for (AccessibilityNodeInfo root : roots())
                if (root != null) for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text)) {
                    if (n.getText() == null || !n.getText().toString().equalsIgnoreCase(text)) continue;
                    while (n != null && !n.isClickable()) n = n.getParent();
                    if (n != null && n.isEnabled() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
                }
        picture("failed-press-" + text.replaceAll("[^A-Za-z]", "-"));
        throw new AssertionError("Nothing to press: " + text);
    }

    private String shell(String command) throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new android.os.ParcelFileDescriptor.AutoCloseInputStream(on.getUiAutomation().executeShellCommand(command))))) {
            StringBuilder b = new StringBuilder();
            for (String l; (l = r.readLine()) != null; ) b.append(l).append('\n');
            return b.toString();
        }
    }

    private Uri clip(String name) throws IOException {
        File to = new File(app.getFilesDir(), name);
        try (InputStream in = on.getContext().getAssets().open(name); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        return Uri.fromFile(to);
    }

    // ---- Videos

    /** Its address in Android's index, as the gallery and most file managers have it */
    private Uri indexed(String name) throws Exception {
        String id = shell("content query --uri content://media/external/video/media --projection _id --where _display_name='" + name + "'");
        assertTrue(id, id.contains("_id="));
        return ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Long.parseLong(id.replaceAll("(?s).*?_id=(\\d+).*", "$1")));
    }

    @Test
    public void comesBackToVideosFromOtherApps() throws Exception {
        mayRead();
        Uri[] them = {indexed("wide.mp4"), FileProvider.getUriForFile(app, Share.files(app), new File(CLIPS, "dts.mkv"))};
        String[] names = {"wide.mp4", "dts.mkv"};
        for (int n = 0; n < them.length; n++) {
            Uri file = Uri.fromFile(new File(CLIPS, names[n]));
            start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setDataAndType(them[n], "video/*"));
            until("a picture", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
            until("where it is", () -> ((TextView) activity.findViewById(R.id.where)).getText().toString().equals(phone("Movies/Clips")));
            if (n == 0) picture("f1-where");
            close();
            until("it's one of the last", () -> !Recent.all(app).isEmpty() && Recent.all(app).get(0).uri.equals(file));
        }
        assertEquals(2, Recent.all(app).size());

        // One from before Kinopen looked for the file. It keeps its place, and how far it was watched
        Uri old = indexed("444.mp4"), file = Uri.fromFile(new File(CLIPS, "Odd ones/444.mp4"));
        Recent.note(app, old, "444.mp4", 6000, 60_000);
        start(new Intent(app, StartActivity.class));
        until("it's there", () -> Recent.all(app).get(0).uri.equals(file));
        assertEquals(3, Recent.all(app).size());
        assertEquals(6000, Recent.all(app).get(0).position);
        until("and one sees it", () -> {
            String t = texts(activity.findViewById(R.id.recent));
            return t.contains("444.mp4\n") && t.contains(phone("Movies/Clips/Odd ones") + "\n") && t.contains("wide.mp4\n") && t.contains(phone("Movies/Clips") + "\n");
        });
        picture("f2-last-ones");
    }

    @Test
    public void marksHdr() throws Exception {
        Facts f = Facts.read(app, clip("hdr.mp4"));
        assertEquals(f.picture, "4K HDR", f.mark());
        mayRead();
        start(VideosActivity.at(app, app.getFilesDir()));
        until("the mark", () -> Cells.named(activity, "hdr.mp4") != null && ((TextView) Cells.named(activity, "hdr.mp4").findViewById(R.id.mark)).getText().toString().equals("4K HDR"));
        SystemClock.sleep(2000);
        picture("f4-hdr");
    }

    /**
     * Kinopen only plays what others give it, and may not read the videos on the phone. They're among the last ones all the
     * same, and lead to the question for the permission. Only on a phone that's ready for it (see play-on-phone.sh)
     */
    @Test
    public void remembersWithoutPermission() throws Exception {
        Assume.assumeTrue(Access.now(app) == Access.NONE);
        Uri wide = indexed("wide.mp4");
        PlayerActivity p = opens(PlayerActivity.class, () -> {
            try {
                shell("am start -n " + app.getPackageName() + "/.PlayerActivity -a android.intent.action.VIEW -t video/mp4 --grant-read-uri-permission -d " + wide);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        until("a picture", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        until("where it is", () -> ((TextView) p.findViewById(R.id.where)).getText().toString().equals(phone("Movies/Clips")));
        on.runOnMainSync(p::finish);
        until("it's one of the last", () -> !Recent.all(app).isEmpty() && Recent.all(app).get(0).uri.equals(Uri.fromFile(new File(CLIPS, "wide.mp4"))));
        start(new Intent(app, StartActivity.class));
        until("it's there", () -> texts(activity.findViewById(R.id.recent)).contains("wide.mp4\n"));
        picture("f3-without-permission");
        // Android leaves that one open for a while, but not another one
        Recent.note(app, Uri.fromFile(new File(CLIPS, "dts.mkv")), "dts.mkv", 0, 3000);
        until("that one, too", () -> texts(((ViewGroup) activity.findViewById(R.id.recent)).getChildAt(0)).contains("dts.mkv\n"));
        VideosActivity v = opens(VideosActivity.class, () -> ((ViewGroup) activity.findViewById(R.id.recent)).getChildAt(0).performClick());
        assertTrue(main(() -> v.findViewById(R.id.no_access).isShown()));
        on.runOnMainSync(v::finish);
    }

    // ---- Saving

    private void paused() throws Exception {
        start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip("count.mp4")));
        until("a picture", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        on.runOnMainSync(() -> {
            PlayingTest.player().pause();
            PlayingTest.player().seekTo(2000);
        });
        until("the buttons", () -> activity.findViewById(R.id.frames).isShown());
        SystemClock.sleep(500);
    }

    private String box() throws Exception {
        until("it's saved", () -> activity.findViewById(R.id.saved).isShown());
        return main(() -> ((TextView) activity.findViewById(R.id.saved_text)).getText().toString());
    }

    private void choose(SaveActivity in, String place) throws Exception {
        assertTrue(place, main(() -> {
            RadioGroup g = in.findViewById(R.id.save_places);
            for (int n = 0; n < g.getChildCount(); n++) if (((RadioButton) g.getChildAt(n)).getText().toString().startsWith(place)) {
                g.getChildAt(n).performClick();
                return true;
            }
            return false;
        }));
    }

    private String listed(String folder) throws Exception {
        return shell("ls " + folder);
    }

    /** The first time it's asked, and nothing is saved before that. Then one tap is enough. If not: another name, another folder, and from then on it's that one */
    @Test
    public void savesFramesElsewhere() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= 29);
        paused();
        SaveActivity first = opens(SaveActivity.class, () -> activity.findViewById(R.id.shot_save).performClick());
        SystemClock.sleep(1000);
        picture("g0-first-time");
        assertFalse(main(() -> first.findViewById(R.id.save_gone).isShown()));
        assertFalse("Not before somebody has said where", listed("/sdcard/Pictures").contains("Kinopen"));
        on.runOnMainSync(first::finish);
        until("the player", () -> activity.hasWindowFocus());
        SystemClock.sleep(500);
        assertFalse("They didn't want it", listed("/sdcard/Pictures").contains("Kinopen") || activity.findViewById(R.id.saved).isShown());
        SaveActivity a = opens(SaveActivity.class, () -> activity.findViewById(R.id.shot_save).performClick());
        on.runOnMainSync(() -> a.findViewById(R.id.save).performClick());
        assertEquals(app.getString(R.string.saved_in, phone("Pictures/Kinopen")), box());
        // From now on it's known
        shell("rm -r /sdcard/Pictures/Kinopen");
        until("the player again", () -> activity.hasWindowFocus());
        on.runOnMainSync(() -> {
            activity.findViewById(R.id.saved_close).performClick();
            activity.findViewById(R.id.shot_save).performClick();
        });
        assertEquals(app.getString(R.string.saved_in, phone("Pictures/Kinopen")), box());
        picture("g1-saved");
        assertTrue(listed("/sdcard/Pictures/Kinopen"), listed("/sdcard/Pictures/Kinopen").contains("count 0-02.000.png"));

        SaveActivity s = opens(SaveActivity.class, () -> activity.findViewById(R.id.saved_as).performClick());
        assertEquals("count 0-02.000.png", main(() -> ((EditText) s.findViewById(R.id.save_name)).getText().toString()));
        picture("g2-save-as");
        on.runOnMainSync(() -> {
            ((EditText) s.findViewById(R.id.save_name)).setText("The best one");
            s.findViewById(R.id.save).performClick();
        });
        until("it's saved again", () -> activity.hasWindowFocus() && activity.findViewById(R.id.saved).isShown());
        String now = listed("/sdcard/Pictures/Kinopen");
        assertTrue(now, now.contains("The best one.png"));
        assertFalse("It isn't there twice", now.contains("count 0-02"));

        // Right away, and in a folder of one's own
        SaveActivity t = opens(SaveActivity.class, () -> activity.findViewById(R.id.shot_save).performLongClick());
        on.runOnMainSync(() -> t.findViewById(R.id.save_folder).performClick());
        SystemClock.sleep(1500);
        picture("g3-picker");
        press("Use this folder");
        picture("g4-allow");
        press("Allow");
        until("back", t::hasWindowFocus);
        until("the folder", () -> texts(t.findViewById(R.id.save_places)).contains(app.getString(R.string.phone_name) + "\nPictures · "));
        picture("g5-folder");
        on.runOnMainSync(() -> t.findViewById(R.id.save).performClick());
        until("in front", () -> activity.hasWindowFocus());
        assertEquals(app.getString(R.string.saved_in, phone("Pictures")), box());
        assertTrue(listed("/sdcard/Pictures"), listed("/sdcard/Pictures").contains("count 0-02.000.png"));
        // Nothing of it stays in Kinopen
        String[] left = new File(app.getCacheDir(), "saving").list();
        assertTrue(left == null || left.length == 0);

        // Meanwhile there was a page of Android itself, and it's still the same frame
        until("the same frame", () -> Frames.INSTANCE.shown() == 2_000_000);
        SystemClock.sleep(1000);
        assertEquals(2_000_000, (long) main(Frames.INSTANCE::shown));
        // And the next one goes there with one tap
        on.runOnMainSync(() -> PlayerService.step(1));
        SystemClock.sleep(1500);
        on.runOnMainSync(() -> activity.findViewById(R.id.shot_save).performClick());
        until("there, too", () -> listed("/sdcard/Pictures").contains("count 0-02.040.png"));
        shell("rm -r /sdcard/Pictures/Kinopen");
        for (String f : new String[]{"0-02.000", "0-02.040"}) shell("rm /sdcard/Pictures/count\\ " + f + ".png");
        for (android.content.UriPermission p : app.getContentResolver().getPersistedUriPermissions())
            app.getContentResolver().releasePersistableUriPermission(p.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }

    /** Only with one in the phone (see play-on-phone.sh) */
    @Test
    public void savesToACard() throws Exception {
        Spots.Spot card = null;
        for (Spots.Spot s : Spots.all(app, "a.png", true)) if (s.volume != null && !s.isPhone()) card = s;
        Assume.assumeTrue("No card", card != null);
        mayRead();
        assertTrue(card.says(), card.says().endsWith(" · Pictures/Kinopen") && card.free > 0);
        String label = card.label;
        paused();
        SaveActivity s = opens(SaveActivity.class, () -> activity.findViewById(R.id.shot_save).performLongClick());
        picture("h1-card");
        choose(s, label + "\n");
        on.runOnMainSync(() -> s.findViewById(R.id.save).performClick());
        until("in front", () -> activity.hasWindowFocus());
        assertEquals(app.getString(R.string.saved_in, card.says()), box());
        File picture = new File(card.dir, "count 0-02.000.png");
        assertTrue(picture.getPath(), picture.length() > 1000);
        assertNull("The videos still go to the phone", Spots.last(app, "a.mkv", false).tree);
        assertTrue(Spots.last(app, "a.mkv", false).isPhone());

        // A video, with the folder afterwards
        Uri wide = FileProvider.getUriForFile(app, Share.files(app), new File(CLIPS, "wide.mp4"));
        SaveActivity v = opens(SaveActivity.class, () -> Saving.start(activity, wide, "wide.mp4"));
        choose(v, label + "\n");
        until("how big it is", () -> v.findViewById(R.id.save_about).isShown());
        picture("h2-video-to-card");
        on.runOnMainSync(() -> v.findViewById(R.id.save).performClick());
        Instrumentation.ActivityMonitor m = on.addMonitor(VideosActivity.class.getName(), null, false);
        press(app.getString(R.string.open_folder));
        Activity folder = on.waitForMonitorWithTimeout(m, 20_000);
        assertNotNull(folder);
        until("it's in there", () -> texts(folder.findViewById(R.id.videos)).contains("wide.mp4\n"));
        picture("h3-folder-on-card");
        assertEquals(new File(CLIPS, "wide.mp4").length(), new File(Spots.byId(app, card.id, "wide.mp4", false).dir, "wide.mp4").length());
        on.runOnMainSync(folder::finish);

        // The usual place is the phone, and that's full. Nothing goes wrong then, it's asked again, with the card as the first choice
        until("the player", () -> activity.hasWindowFocus());
        Spots.choose(app, Spots.byId(app, "phone", "a.png", true), true);
        long free = new android.os.StatFs(app.getCacheDir().getPath()).getAvailableBytes();
        assertTrue(picture.delete());
        try {
            shell("fallocate -l " + (free - 60_000_000) + " /data/local/tmp/full");
            until("the phone is full", () -> !Spots.last(app, "a.png", true).takes(1_000_000));
            until("the buttons", () -> {
                if (!activity.findViewById(R.id.controls).isShown()) ((PlayerActivity) activity).tap();
                return activity.findViewById(R.id.frames).isShown();
            });
            SaveActivity full = opens(SaveActivity.class, () -> activity.findViewById(R.id.shot_save).performClick());
            until("the card", () -> ((RadioButton) ((RadioGroup) full.findViewById(R.id.save_places)).getChildAt(1)).isChecked());
            assertTrue(main(() -> full.findViewById(R.id.save_make_space).isShown()));
            picture("h5-phone-full");
            on.runOnMainSync(() -> full.findViewById(R.id.save).performClick());
            until("in front again", () -> activity.hasWindowFocus());
            assertEquals(app.getString(R.string.saved_in, card.says()), box());
        } finally {
            shell("rm -f /data/local/tmp/full");
        }
        String[] there = card.dir.list();
        assertTrue(String.join(", ", there == null ? new String[0] : there), there != null && there.length == 1 && there[0].startsWith("count 0-02"));
        for (File c : app.getExternalCacheDirs()) if (c != null) {
            String[] left = new File(c, "saving").list();
            assertTrue(c.getPath(), left == null || left.length == 0);
        }

        // Somebody takes it out: it isn't lost, and it isn't somewhere else without a word
        until("the player", () -> activity.hasWindowFocus());
        shell("sm unmount " + shell("sm list-volumes public").trim().split(" ")[0]);
        until("the card is out", () -> Spots.last(app, "a.png", true) == null);
        until("the buttons", () -> {
            if (!activity.findViewById(R.id.controls).isShown()) ((PlayerActivity) activity).tap();
            return activity.findViewById(R.id.frames).isShown();
        });
        SaveActivity g = opens(SaveActivity.class, () -> activity.findViewById(R.id.shot_save).performClick());
        assertTrue(main(() -> g.findViewById(R.id.save_gone).isShown()));
        picture("h4-card-gone");
        on.runOnMainSync(g::finish);
    }
}
