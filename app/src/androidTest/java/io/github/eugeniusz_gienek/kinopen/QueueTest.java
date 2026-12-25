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
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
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
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

/** One video or song after the other, in the player and on the pages for it */
@RunWith(AndroidJUnit4.class)
public class QueueTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();
    private final List<Activity> open = new ArrayList<>();
    private Activity activity;

    @Before
    public void empty() {
        app.getSharedPreferences("recent", Context.MODE_PRIVATE).edit().clear().commit();
        on.runOnMainSync(() -> {
            Queue.of(app).clear();
            Queue.of(app).repeat(false);
        });
    }

    @After
    public void close() {
        Collections.reverse(open);
        on.runOnMainSync(() -> open.forEach(Activity::finish));
        open.clear();
        on.waitForIdleSync();
    }

    private Entry clip(String name) throws IOException {
        File to = new File(app.getExternalFilesDir("clips"), name);
        if (!to.exists()) try (InputStream in = on.getContext().getAssets().open(name); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        return new Entry(Uri.fromFile(to), name, null, 0);
    }

    private List<Entry> clips(String... names) throws IOException {
        List<Entry> all = new ArrayList<>();
        for (String n : names) all.add(clip(n));
        return all;
    }

    private void start(Intent i) {
        // What the video before has left there isn't about this one
        on.runOnMainSync(Now.INSTANCE::newVideo);
        activity = on.startActivitySync(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        open.add(activity);
    }

    private void play(String... names) throws IOException {
        List<Entry> all = clips(names);
        on.runOnMainSync(() -> Queue.of(app).put(all, 0, null));
        start(PlayerActivity.queue(app));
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
        for (int n = 0; n < 150; n++) {
            if (main(happens)) return;
            Thread.sleep(200);
        }
        picture("failed-queue-" + what.replaceAll("[^a-z]", "-"));
        throw new AssertionError("Didn't happen: " + what + "\n" + main(() -> texts(activity.getWindow().getDecorView())) + "\nin the player: "
                                 + main(PlayerService::names) + " at " + main(PlayerService::index) + "\n" + String.join("\n", main(Now.INSTANCE::events)));
    }

    private static String texts(View v) {
        if (v.getVisibility() != View.VISIBLE) return "";
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder all = new StringBuilder();
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) all.append(texts(((ViewGroup) v).getChildAt(n)));
        return all.toString();
    }

    private String text(int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }

    private boolean shown(int id) {
        View v = activity.findViewById(id);
        return v != null && v.isShown();
    }

    /** Where it is. The screen only says so as long as its buttons are there, and on a slow phone they can be gone by now */
    private String time() {
        if (!shown(R.id.controls)) ((PlayerActivity) activity).tap();
        return ((TextView) activity.findViewById(R.id.time)).getText().toString();
    }

    private void click(int id) {
        on.runOnMainSync(() -> activity.findViewById(id).performClick());
        on.waitForIdleSync();
    }

    private void showControls() throws Exception {
        until("the controls", () -> {
            if (!shown(R.id.controls)) ((PlayerActivity) activity).tap();
            return shown(R.id.controls);
        });
    }

    private void picture(String name) throws Exception {
        Thread.sleep(1000);
        Bitmap b = null;
        for (int k = 0; k < 5 && b == null; k++) b = on.getUiAutomation().takeScreenshot();
        File dir = new File(app.getExternalFilesDir(null), "pictures");
        if (b == null || (!dir.exists() && !dir.mkdirs())) return;
        try (OutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) {
            b.compress(Bitmap.CompressFormat.JPEG, 60, o);
        }
    }

    private boolean happened(String what) {
        for (String e : Now.INSTANCE.events()) if (e.contains(what)) return true;
        return false;
    }

    private List<String> queued() {
        return Queue.of(app).all().stream().map(e -> e.name).collect(Collectors.toList());
    }

    /** By itself from a video to music, which has a cover, and on to another video */
    @Test
    public void goesOnByItself() throws Exception {
        play("pcm.mp4", "song.mp3", "plain.ogg", "wide.mp4");
        until("the first one", () -> happened("first picture shown") && text(R.id.title).equals("1/4   pcm.mp4"));
        assertFalse(main(() -> shown(R.id.cover_part)));
        showControls();
        assertTrue(main(() -> shown(R.id.next) && shown(R.id.previous) && shown(R.id.queue)));
        picture("a1-first");
        until("the song", () -> text(R.id.title).equals("2/4   song.mp3") && shown(R.id.cover_part));
        until("what it says about itself", () -> text(R.id.cover_title).equals("Blue Song") && text(R.id.cover_artist).equals("The Testers"));
        until("its cover", () -> Boolean.TRUE.equals(activity.findViewById(R.id.cover).getTag()));
        assertNotNull(main(() -> Now.INSTANCE.audioDecoder));
        showControls();
        assertFalse(main(() -> shown(R.id.fill) || shown(R.id.turn)));
        picture("a2-song");
        until("the one that says nothing", () -> text(R.id.title).equals("3/4   plain.ogg") && text(R.id.cover_title).equals("plain") && !shown(R.id.cover_artist));
        picture("a3-plain");
        until("the last one", () -> text(R.id.title).equals("4/4   wide.mp4") && !shown(R.id.cover_part) && Now.INSTANCE.videoFormat != null);
        until("its picture", () -> activity.findViewById(R.id.stage).getWidth() == activity.findViewById(R.id.root).getWidth());
        String details = main(() -> Now.INSTANCE.videoDecoder + " " + Now.INSTANCE.videoFormat);
        assertTrue(details, details.contains("1280") && !details.startsWith("null"));
        showControls();
        assertFalse("Nothing comes after it", main(() -> activity.findViewById(R.id.next).isEnabled()));
        picture("a4-last");
        // Back: first to its start, and then to the one before
        click(R.id.previous);
        Thread.sleep(500);
        click(R.id.previous);
        until("the one before", () -> text(R.id.title).startsWith("3/4") && shown(R.id.cover_part));
        assertTrue("They have a place of their own", Recent.all(app).isEmpty());
    }

    /** Whatever somebody does with it, the player and the list have the same in the same order */
    @Test
    public void staysTheSameInThePlayer() throws Exception {
        play("wide.mp4", "bars.mp4", "pcm.mp4", "song.mp3", "444.mp4");
        until("a picture", () -> happened("first picture shown") && PlayerService.names().size() == 5);
        showControls();
        click(R.id.queue);
        until("the list", () -> text(R.id.sheet_title).equals(app.getString(R.string.queue_count, 1, 5)) && shown(R.id.sheet_entries));
        picture("a5-queue");
        List<Entry> more = clips("plain.ogg", "wide.mp4");
        Random r = new Random(7);
        for (int n = 0; n < 120; n++) {
            int what = r.nextInt(7);
            String says = main(() -> {
                Queue q = Queue.of(app);
                String before = queued() + " at " + q.at();
                int a = r.nextInt(q.size()), b = r.nextInt(q.size());
                Entry now = q.current();
                switch (what) {
                    case 0: q.move(a, b); break;
                    case 1: if (q.size() > 2) q.remove(a); break;
                    case 2: q.next(more.subList(0, 1 + r.nextInt(2))); break;
                    case 3: q.add(more); break;
                    case 4: q.shuffle(); break;
                    case 5: PlayerService.goTo(a); break;
                    default: q.repeat(r.nextBoolean());
                }
                String after = queued() + " at " + q.at();
                boolean stays = what == 1 || what == 5 || now == q.current();
                return queued().equals(PlayerService.names()) && q.at() == PlayerService.index() && stays ? null
                        : what + "(" + a + ", " + b + "): " + before + " -> " + after + ", but " + PlayerService.names() + " at " + PlayerService.index();
            });
            assertEquals(null, says);
            if (n % 20 == 0) Thread.sleep(300);
        }
        assertTrue(main(() -> !activity.isFinishing() && queued().equals(PlayerService.names())));
        // What's playing goes on when the rest is cleared
        String plays = main(() -> Queue.of(app).current().name);
        on.runOnMainSync(() -> Queue.of(app).clear());
        until("just that one", () -> PlayerService.names().equals(Collections.singletonList(plays)) && text(R.id.title).equals(plays) && !shown(R.id.sheet));
        showControls();
        until("nothing to go on to", () -> shown(R.id.play) && !shown(R.id.next) && !shown(R.id.queue));
    }

    @Test
    public void skipsWhatCantBePlayed() throws Exception {
        List<Entry> all = clips("broken.mp4", "wide.mp4");
        all.add(1, new Entry(Uri.fromFile(new File(app.getExternalFilesDir("clips"), "nowhere.mp4")), "nowhere.mp4", null, 0));
        on.runOnMainSync(() -> Queue.of(app).put(all, 0, null));
        start(PlayerActivity.queue(app));
        until("the one that works", () -> text(R.id.title).equals("3/3   wide.mp4") && happened("first picture shown"));
        until("that it says so", () -> text(R.id.bubble).contains("mp4"));
        assertFalse(main(() -> shown(R.id.problem)));
    }

    /** Closed in the middle of it, and on from there. A video by itself doesn't change anything about it */
    @Test
    public void waitsWhereItWasLeft() throws Exception {
        play("pcm.mp4", "wide.mp4", "bars.mp4");
        until("a picture", () -> happened("first picture shown"));
        showControls();
        click(R.id.next);
        until("the second one", () -> text(R.id.title).equals("2/3   wide.mp4") && happened("first picture shown"));
        on.runOnMainSync(() -> {
            ((PlayerActivity) activity).jump(true, 1);
            ((PlayerActivity) activity).jump(true, 2);
        });
        until("the jump", () -> time().startsWith("0:2"));
        on.runOnMainSync(activity::finish);
        until("closed", () -> !Queue.of(app).playing());
        assertTrue(main(() -> Queue.of(app).waits() && Queue.of(app).at() == 1 && Queue.of(app).position() > 15_000));

        start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip("444.mp4").uri));
        until("another one", () -> text(R.id.title).equals("444.mp4") && happened("first picture shown"));
        assertTrue(main(() -> !Queue.of(app).playing() && Queue.of(app).at() == 1 && Queue.of(app).size() == 3));
        on.runOnMainSync(activity::finish);

        start(new Intent(app, StartActivity.class));
        until("it's offered there", () -> shown(R.id.queue_bar) && text(R.id.queue_name).equals("wide.mp4") && text(R.id.queue_count).contains("2 of 3"));
        picture("a6-start");
        Instrumentation.ActivityMonitor next = on.addMonitor(PlayerActivity.class.getName(), null, false);
        click(R.id.queue_bar);
        activity = on.waitForMonitorWithTimeout(next, 10_000);
        on.removeMonitor(next);
        open.add(activity);
        until("where it was", () -> time().startsWith("0:2") && text(R.id.title).equals("2/3   wide.mp4"));
    }

    /** "Play next" while a video plays by itself: that one becomes the first of the queue, without a break */
    @Test
    public void joinsWhatPlaysAlone() throws Exception {
        start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip("wide.mp4").uri));
        until("a picture", () -> happened("first picture shown") && happened(" ready"));
        List<Entry> more = clips("pcm.mp4", "bars.mp4");
        on.runOnMainSync(() -> Queue.of(app).next(more.subList(0, 1)));
        on.runOnMainSync(() -> Queue.of(app).add(more.subList(1, 2)));
        until("the title", () -> text(R.id.title).equals("1/3   wide.mp4"));
        assertEquals(Arrays.asList("wide.mp4", "pcm.mp4", "bars.mp4"), main(PlayerService::names));
        assertFalse("It didn't start over", main(() -> happened("stopped")));
        showControls();
        click(R.id.next);
        until("the next one", () -> text(R.id.title).equals("2/3   pcm.mp4"));
        click(R.id.next);
        until("the last one", () -> text(R.id.title).equals("3/3   bars.mp4"));
        showControls();
        click(R.id.turn);
        until("standing", () -> activity.findViewById(R.id.root).getWidth() < activity.findViewById(R.id.root).getHeight());
        showControls();
        picture("b6-standing");
        for (int id : new int[]{R.id.previous, R.id.next, R.id.queue, R.id.settings}) {
            View v = activity.findViewById(id);
            android.graphics.Rect seen = new android.graphics.Rect();
            assertTrue("All of it is on the screen", main(() -> v.getGlobalVisibleRect(seen) && seen.width() == v.getWidth()));
        }
        click(R.id.queue);
        picture("b7-standing-queue");
    }

    @Test
    public void goesOnInTheSmallWindow() throws Exception {
        play("pcm.mp4", "song.mp3", "wide.mp4");
        until("a picture", () -> happened("first picture shown"));
        until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight());
        showControls();
        if (!main(() -> shown(R.id.small_window))) return;
        int wide = activity.findViewById(R.id.root).getWidth();
        click(R.id.small_window);
        until("the small window", () -> activity.isInPictureInPictureMode() && activity.findViewById(R.id.root).getWidth() < wide / 2);
        until("the song in it", () -> Queue.of(app).at() == 1 && shown(R.id.cover_part));
        picture("a7-small-song");
        until("the video in it", () -> Queue.of(app).at() == 2 && !shown(R.id.cover_part) && Now.INSTANCE.videoFormat != null);
        picture("a8-small-video");
        app.startActivity(PlayerActivity.queue(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until("the whole screen", () -> activity.hasWindowFocus() && activity.findViewById(R.id.root).getWidth() > wide / 2);
        assertEquals("3/3   wide.mp4", main(() -> text(R.id.title)));
    }

    /** Saved in Kinopen, opened, and removed again */
    @Test
    public void becomesAPlaylist() throws Exception {
        List<Entry> all = clips("wide.mp4", "song.mp3");
        all.add(new Entry(Uri.fromFile(new File(app.getExternalFilesDir("clips"), "nowhere.mp4")), "nowhere.mp4", "Gone, but not forgotten", 61_000));
        String name = "Śpiewy / №1";
        Playlists.save(app, name, all);
        on.runOnMainSync(() -> Queue.of(app).put(all, 0, name));
        start(new Intent(app, PlaylistsActivity.class));
        until("its name", () -> texts(activity.findViewById(R.id.playlists)).contains(name + "\n3 videos"));
        picture("a9-playlists");
        Instrumentation.ActivityMonitor next = on.addMonitor(PlaylistActivity.class.getName(), null, false);
        on.runOnMainSync(() -> {
            ListView list = activity.findViewById(R.id.playlists);
            list.performItemClick(list.getChildAt(0), 0, 0);
        });
        activity = on.waitForMonitorWithTimeout(next, 10_000);
        on.removeMonitor(next);
        open.add(activity);
        until("what's in it", () -> texts(activity.findViewById(R.id.entries)).contains("wide.mp4\n"));
        String in = main(() -> texts(activity.findViewById(R.id.entries)));
        assertFalse(in, in.contains("wide.mp4\n" + app.getString(R.string.entry_missing)));
        assertTrue(in, in.contains("song.mp3\n") && in.contains("Gone, but not forgotten\n" + app.getString(R.string.entry_missing)));
        assertEquals(name, main(() -> text(R.id.folder_name)));
        picture("b1-playlist");
        // There's a queue already, so it asks
        click(R.id.play_all);
        picture("b2-replace");
        on.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        until("the page again", () -> activity.hasWindowFocus());
        assertEquals(3, (int) main(() -> Queue.of(app).size()));

        start(PlaylistActivity.queue(app));
        until("the queue", () -> text(R.id.folder_name).equals(app.getString(R.string.queue_count, 1, 3)) && shown(R.id.hint));
        picture("b3-queue-page");
        on.runOnMainSync(() -> Queue.of(app).clear());
        until("nothing in it", () -> shown(R.id.message) && !shown(R.id.play_all));
        for (Playlists.Saved s : Playlists.all(app)) assertTrue(s.file.delete());
    }

    /** In a file next to its videos, as other players write them */
    @Test
    public void readsAFile() throws Exception {
        clips("wide.mp4", "song.mp3", "plain.ogg");
        File list = new File(app.getExternalFilesDir("clips"), "list.m3u");
        try (OutputStream o = new FileOutputStream(list)) {
            o.write(("#EXTM3U\n#EXTINF:60,One\nwide.mp4\n./song%2Emp3\nD:\\Music\\plain.ogg\nhttp://example.org/a.mp4\nlist.txt\n").getBytes());
        }
        Playlist p = Playlist.read(app, Uri.fromFile(list));
        assertEquals(5, p.rows.size());
        assertEquals("One", p.rows.get(0).name);
        List<Integer> why = p.rows.stream().map(r -> r.why).collect(Collectors.toList());
        assertEquals(Playlist.ELSEWHERE, (int) why.get(3));
        assertEquals(Playlist.UNKNOWN, (int) why.get(4));
        // From a Windows computer, but it's right here
        assertEquals("plain.ogg", p.rows.get(2).entry.name);
        assertEquals("song.mp3", p.rows.get(1).entry.name);
        Choices.set(app, Choices.SKIP_MUSIC, true);
        try {
            assertEquals(Playlist.LEFT_OUT, Playlist.read(app, Uri.fromFile(list)).rows.get(2).why);
        } finally {
            Choices.set(app, Choices.SKIP_MUSIC, false);
        }
    }

    /** The way back is at the same place everywhere */
    @Test
    public void allPagesHaveAWayBack() throws Exception {
        for (Class<? extends Activity> page : Arrays.asList(SettingsActivity.class, PhoneActivity.class, PlaylistsActivity.class, PlaylistActivity.class,
                VideosActivity.class, NetworkActivity.class, WhereActivity.class)) {
            start(new Intent(app, page));
            until("the arrow on " + page.getSimpleName(), () -> shown(R.id.back));
            int[] at = new int[2];
            on.runOnMainSync(() -> activity.findViewById(R.id.back).getLocationInWindow(at));
            assertTrue(page + " " + at[0], at[0] < activity.getResources().getDisplayMetrics().density * 12);
            assertTrue("The row at the bottom of " + page, main(() -> shown(R.id.nav)));
            if (page == SettingsActivity.class) picture("b4-settings");
            if (page == PhoneActivity.class) picture("b5-phone");
            Activity a = activity;
            click(R.id.back);
            until("gone", a::isFinishing);
        }
    }
}
