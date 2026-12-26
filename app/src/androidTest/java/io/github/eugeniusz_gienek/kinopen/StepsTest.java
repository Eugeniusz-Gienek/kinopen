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
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.Player;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * One picture back or on, and what can be done with it. Each picture of these clips has its number in it, as black and white
 * blocks, so it's the screen that says which one it is. They have 120 of them. "count-odd" has them at very different
 * distances, and "count-444" is for Kinopen's own decoder.
 */
@RunWith(AndroidJUnit4.class)
public class StepsTest {
    private static final int LAST = 119;
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();
    private Activity activity;

    @Before
    public void empty() {
        app.getSharedPreferences("recent", Context.MODE_PRIVATE).edit().clear().commit();
        on.runOnMainSync(() -> Queue.of(app).clear());
        // Asked and answered (see PlacesTest)
        Spots.choose(app, Spots.byId(app, "phone", "a.png", true), true);
    }

    @After
    public void close() {
        if (activity != null) on.runOnMainSync(activity::finish);
        activity = null;
        on.runOnMainSync(() -> Queue.of(app).clear());
        on.waitForIdleSync();
    }

    private Uri clip(String name) throws IOException {
        File to = new File(app.getFilesDir(), name);
        try (InputStream in = on.getContext().getAssets().open(name); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        return Uri.fromFile(to);
    }

    private void start(Intent i) {
        on.runOnMainSync(Now.INSTANCE::newVideo);
        activity = on.startActivitySync(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Paused, and at this place */
    private void open(String name, long ms) throws Exception {
        start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip(name)));
        until("a picture", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        on.runOnMainSync(() -> {
            PlayingTest.player().pause();
            PlayingTest.player().seekTo(ms);
        });
        until("the buttons", () -> {
            // They're gone again if it takes long to get there
            if (PlayingTest.player().getPlaybackState() == androidx.media3.common.Player.STATE_READY && !activity.findViewById(R.id.controls).isShown()) ((PlayerActivity) activity).tap();
            return activity.findViewById(R.id.frames).isShown();
        });
        SystemClock.sleep(500);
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
        for (int n = 0; n < 300; n++) {
            if (main(happens)) return;
            Thread.sleep(50);
        }
        picture("failed-" + what.replaceAll("[^a-z]", "-"));
        throw new AssertionError("Didn't happen: " + what + "\n" + String.join("\n", main(Now.INSTANCE::events)));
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

    private void press(int button, int times) {
        // As quick as it gets, and quicker than any finger
        for (int n = 0; n < times; n++) on.runOnMainSync(() -> activity.findViewById(button).performClick());
    }

    /** Which one is on the screen, when nothing is on its way anymore */
    private int number() throws Exception {
        until("all steps done", () -> PlayerService.steps() != null && PlayerService.steps().left() == 0 && PlayerService.steps().waitsMs() == 0);
        // Until the screen has it
        int before = -2;
        for (int n = 0; n < 40; n++) {
            SystemClock.sleep(80);
            int now = look();
            if (now >= 0 && now == before) return now;
            before = now;
        }
        picture("failed-no-number");
        throw new AssertionError("No picture with a number");
    }

    private int look() throws Exception {
        SurfaceView stage = activity.findViewById(R.id.stage);
        Bitmap b = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
        int[] answer = {-1};
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        PixelCopy.request(stage, b, r -> {
            answer[0] = r;
            done.countDown();
        }, new Handler(Looper.getMainLooper()));
        done.await();
        return answer[0] == PixelCopy.SUCCESS ? number(b) : -1;
    }

    /** -1: that isn't one of these pictures, or it's a mixture of two */
    private static int number(Bitmap b) {
        int code = 0;
        for (int n = 0; n < 10; n++) {
            int up = Color.green(b.getPixel((n * 64 + 32) * b.getWidth() / 640, b.getHeight() / 6)), down = Color.green(b.getPixel((n * 64 + 32) * b.getWidth() / 640, b.getHeight() * 5 / 6));
            if (up > 128 != down > 128) return -1;
            code = code << 1 | (up > 128 ? 1 : 0);
        }
        int is = code & 511;
        return Integer.bitCount(is) % 2 == code >> 9 ? is : -1;
    }

    private void walks(String clip) throws Exception {
        open(clip, 2000);
        press(R.id.frame_on, 1);
        int from = number();
        assertTrue(clip + " " + from, from > 5 && from < 110);
        long began = SystemClock.elapsedRealtime();
        for (int n = 1; n <= 12; n++) {
            press(R.id.frame_on, 1);
            assertEquals(clip + ", on", from + n, number());
        }
        long on = SystemClock.elapsedRealtime() - began;
        // Over more than one full picture
        press(R.id.frame_on, 45);
        assertEquals(clip + ", 45 on", from + 57, number());
        began = SystemClock.elapsedRealtime();
        for (int n = 1; n <= 40; n++) {
            press(R.id.frame_back, 1);
            assertEquals(clip + ", back", from + 57 - n, number());
        }
        Log.i("KinopenNetwork", "Steps: " + clip + ": 12 on in " + on + " ms, 40 back in " + (SystemClock.elapsedRealtime() - began) + " ms, with the looks at them");
        // Quicker than they come, and both ways
        press(R.id.frame_back, 9);
        press(R.id.frame_on, 20);
        press(R.id.frame_back, 4);
        assertEquals(clip + ", to and fro", from + 24, number());

        // The ends: nothing goes further, and it's still the same video
        press(R.id.frame_on, 200);
        assertEquals(clip + ", the end", LAST, number());
        until("it says so", () -> says(R.string.last_picture));
        press(R.id.frame_on, 3);
        if (clip.equals("count.mp4")) picture("c3-last");
        assertEquals(LAST, number());
        press(R.id.frame_back, 1);
        assertEquals(clip + ", back from the end", LAST - 1, number());
        press(R.id.frame_back, 300);
        assertEquals(clip + ", the beginning", 0, number());
        until("it says so", () -> says(R.string.first_picture));
        press(R.id.frame_back, 3);
        assertEquals(0, number());
        press(R.id.frame_on, 100);
        assertEquals(clip + ", a hundred", 100, number());
        assertFalse(main(() -> PlayingTest.player().getPlayWhenReady()));
    }

    private boolean says(int text) {
        return ((TextView) activity.findViewById(R.id.bubble)).getText().toString().equals(app.getString(text));
    }

    @Test
    public void walksThroughAnOrdinaryOne() throws Exception {
        walks("count.mp4");
        // 25 a second
        assertEquals("0:04.000", main(() -> ((TextView) activity.findViewById(R.id.frame_time)).getText().toString()));
        assertEquals(4000, (int) main(() -> ((SeekBar) activity.findViewById(R.id.bar)).getProgress()));
        assertTrue(main(() -> ((TextView) activity.findViewById(R.id.time)).getText().toString()).startsWith("0:04 "));
        picture("c1-frames");
        press(R.id.frame_back, 1);
        assertEquals(99, number());
        assertEquals("0:03.960", main(() -> ((TextView) activity.findViewById(R.id.frame_time)).getText().toString()));

        // And then it just goes on from there, with its sound
        on.runOnMainSync(() -> activity.findViewById(R.id.play).performClick());
        until("it plays", () -> PlayingTest.player().isPlaying() && !PlayerService.steps().active());
        assertTrue(main(() -> PlayingTest.player().getCurrentPosition()) >= 3900);
        until("with sound", () -> Now.INSTANCE.audioDecoder != null);
        assertFalse(main(() -> activity.findViewById(R.id.frames).isShown()));
        // At its end it's possible, too: to the one before the last
        until("the end", () -> PlayingTest.player().getPlaybackState() == Player.STATE_ENDED);
        until("the buttons again", () -> activity.findViewById(R.id.frames).isShown());
        press(R.id.frame_back, 1);
        assertEquals(LAST - 1, number());
        SystemClock.sleep(1000);
        assertEquals("It doesn't play", LAST - 1, number());
    }

    @Test
    public void walksThroughOddDistances() throws Exception {
        walks("count-odd.mkv");
    }

    @Test
    public void walksWithItsOwnDecoder() throws Exception {
        walks("count-444.mp4");
        assertTrue(main(() -> Now.INSTANCE.videoDecoder).startsWith(Soft.NAME));
    }

    /** Held: one after the other, and it stops with the finger */
    @Test
    public void goesOnWhileHeld() throws Exception {
        open("count.mp4", 400);
        press(R.id.frame_on, 1);
        int from = number();
        View b = activity.findViewById(R.id.frame_on);
        int[] at = new int[2];
        on.runOnMainSync(() -> b.getLocationOnScreen(at));
        long down = SystemClock.uptimeMillis();
        touch(down, android.view.MotionEvent.ACTION_DOWN, at[0] + b.getWidth() / 2f, at[1] + b.getHeight() / 2f);
        SystemClock.sleep(2500);
        touch(down, android.view.MotionEvent.ACTION_UP, at[0] + b.getWidth() / 2f, at[1] + b.getHeight() / 2f);
        int to = number();
        assertTrue(from + " to " + to, to > from + 5 && to < LAST);
        SystemClock.sleep(700);
        assertEquals("It has stopped", to, number());
    }

    private void touch(long down, int what, float x, float y) {
        android.view.MotionEvent e = android.view.MotionEvent.obtain(down, SystemClock.uptimeMillis(), what, x, y, 0);
        e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        on.getUiAutomation().injectInputEvent(e, true);
        e.recycle();
    }

    /** The last picture of one isn't followed by the next one, and it isn't played either */
    @Test
    public void staysInTheVideoOfAQueue() throws Exception {
        List<Entry> two = new ArrayList<>();
        two.add(new Entry(clip("count.mp4"), "count.mp4", null, 0));
        two.add(new Entry(clip("count-odd.mkv"), "count-odd.mkv", null, 0));
        on.runOnMainSync(() -> Queue.of(app).put(two, 0, null));
        start(PlayerActivity.queue(app));
        until("a picture", () -> String.join(" ", Now.INSTANCE.events()).contains("first picture shown"));
        on.runOnMainSync(() -> {
            PlayingTest.player().pause();
            PlayingTest.player().seekTo(4300);
        });
        until("the buttons", () -> activity.findViewById(R.id.frames).isShown());
        SystemClock.sleep(1000);
        press(R.id.frame_on, 60);
        assertEquals(LAST, number());
        assertEquals(0, (int) main(() -> Queue.of(app).at()));
        press(R.id.frame_back, 7);
        assertEquals(LAST - 7, number());
        // The other one, from its beginning: nothing leads back into the first one
        on.runOnMainSync(() -> PlayingTest.player().seekTo(1, 0));
        until("the second one", () -> Queue.of(app).at() == 1);
        SystemClock.sleep(1500);
        press(R.id.frame_on, 4);
        assertEquals(4, number());
        press(R.id.frame_back, 9);
        assertEquals(0, number());
        assertEquals(1, (int) main(() -> Queue.of(app).at()));
        on.runOnMainSync(() -> activity.findViewById(R.id.play).performClick());
        until("it plays", () -> PlayingTest.player().isPlaying());
    }

    /** Whoever jumps somewhere else meanwhile stays there */
    @Test
    public void jumpsInBetween() throws Exception {
        open("count.mp4", 1000);
        press(R.id.frame_on, 3);
        number();
        press(R.id.frame_back, 30);
        on.runOnMainSync(() -> PlayingTest.player().seekTo(3000));
        until("not one by one anymore", () -> !PlayerService.steps().active());
        SystemClock.sleep(3000);
        assertEquals(75, look());
        assertEquals("0:03.000", main(() -> ((TextView) activity.findViewById(R.id.frame_time)).getText().toString()));
        press(R.id.frame_back, 2);
        assertEquals(73, number());
    }

    // ---- What one can do with it

    /** Filmed upright, as phones do it: the picture isn't lying on its side */
    @Test
    public void savesATurnedOne() throws Exception {
        open("count-turned.mp4", 2000);
        press(R.id.frame_on, 3);
        until("all steps done", () -> PlayerService.steps().left() == 0 && PlayerService.steps().waitsMs() == 0);
        SystemClock.sleep(700);
        long shown = Frames.INSTANCE.shown();
        press(R.id.shot_copy, 1);
        until("it's copied", () -> says(R.string.shot_copied));
        picture("c4-turned");
        try (InputStream in = app.getContentResolver().openInputStream(main(() -> app.getSystemService(ClipboardManager.class).getPrimaryClip()).getItemAt(0).getUri())) {
            Bitmap b = BitmapFactory.decodeStream(in);
            assertEquals("360x640", b.getWidth() + "x" + b.getHeight());
            android.graphics.Matrix back = new android.graphics.Matrix();
            back.postRotate(90);
            assertEquals(Math.round(shown / 40000f), number(Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), back, true)));
        }
    }

    /**
     * What's red in an HDR video is red in the picture, too, and white is white: not grey, dark or neon. With a decoder of the
     * phone, which doesn't tell what its colours mean, and with Kinopen's own, on a screen that can show HDR and on one that
     * can't. And more than once: with some kinds of pictures only the first copy isn't empty
     */
    @Test
    public void savesHdrAsItsMeant() throws Exception {
        List<String> wrong = new ArrayList<>();
        try {
            for (String which : new String[]{"own, bright", "the phone's", "own, bright, again", "the phone's, again", "own"}) {
                boolean own = which.startsWith("own"), bright = which.contains("bright");
                if (bright && android.os.Build.VERSION.SDK_INT < 34) continue;
                open(own ? "hdr.mp4" : "hdr-vp9.mp4", 2000);
                Soft.bright = bright;
                press(R.id.frame_on, 1);
                until("all steps done", () -> PlayerService.steps().left() == 0 && PlayerService.steps().waitsMs() == 0);
                SystemClock.sleep(1500);
                assertEquals(Now.INSTANCE.videoDecoder, own, Now.INSTANCE.videoDecoder.startsWith(Soft.NAME));
                press(R.id.shot_copy, 1);
                until("it's copied", () -> says(R.string.shot_copied));
                picture("c5-hdr-" + which.replaceAll("[^a-z]+", "-"));
                try (InputStream in = app.getContentResolver().openInputStream(main(() -> app.getSystemService(ClipboardManager.class).getPrimaryClip()).getItemAt(0).getUri())) {
                    Bitmap b = BitmapFactory.decodeStream(in);
                    assertEquals(own ? "3840x2160" : "1920x1080", b.getWidth() + "x" + b.getHeight());
                    chart(which + " (" + Now.INSTANCE.videoDecoder + ")", b, wrong);
                }
                close();
            }
        } finally {
            Soft.bright = false;
        }
        assertTrue(String.join("\n", wrong), wrong.isEmpty());
    }

    private static void chart(String which, Bitmap b, List<String> wrong) {
        int[][] patches = {{200, 30, 30}, {230, 130, 30}, {235, 205, 40}, {40, 150, 60}, {77, 208, 196}, {40, 80, 190}, {140, 60, 170}, {224, 172, 140}};
        StringBuilder is = new StringBuilder(which);
        int far = 0, last = 0;
        for (int n = 0; n < 8; n++) {
            int x = (160 + n * 445 + 200) * b.getWidth() / 3840, u = b.getHeight(), grey = Math.round(n * 255 / 7f);
            int c = b.getPixel(x, 700 * u / 2160), w = b.getPixel(x, 1260 * u / 2160), h = b.getPixel(x, 1680 * u / 2160);
            is.append(String.format(java.util.Locale.ROOT, "; %d,%d,%d is %d,%d,%d; grey %d is %d,%d,%d; bright %d,%d,%d", patches[n][0], patches[n][1], patches[n][2], Color.red(c), Color.green(c), Color.blue(c),
                                    grey, Color.red(w), Color.green(w), Color.blue(w), Color.red(h), Color.green(h), Color.blue(h)));
            far = Math.max(far, Math.max(Math.abs(Color.red(c) - patches[n][0]), Math.max(Math.abs(Color.green(c) - patches[n][1]), Math.abs(Color.blue(c) - patches[n][2]))));
            // White leaves some room for what's brighter
            far = Math.max(far, Math.abs(Color.green(w) - Math.min(grey, 230)));
            // One colour can be off a little: the phone's decoder can have as few as 8 bits for each
            int most = Math.max(Color.red(h), Math.max(Color.green(h), Color.blue(h)));
            if (most < last - 3) far = 255;
            last = most;
        }
        Log.i("KinopenNetwork", "Steps: HDR " + is);
        if (far > 25) wrong.add(is.toString());
    }

    /** As it's seen: without the bars if they're cut off */
    @Test
    public void savesWithoutBars() throws Exception {
        // Under another name, so nobody knows it yet
        File bars = new File(app.getFilesDir(), "bars " + SystemClock.uptimeMillis() + ".mp4");
        assertTrue(new File(clip("bars.mp4").getPath()).renameTo(bars));
        on.runOnMainSync(() -> Choices.set(app, Choices.CUT_BARS, true));
        start(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(bars)));
        until("without bars", () -> String.join("\n", Now.INSTANCE.events()).contains("black bars at"));
        SystemClock.sleep(1500);
        on.runOnMainSync(() -> PlayingTest.player().pause());
        until("the buttons", () -> {
            if (!activity.findViewById(R.id.controls).isShown()) ((PlayerActivity) activity).tap();
            return activity.findViewById(R.id.frames).isShown();
        });
        press(R.id.shot_copy, 1);
        until("it's copied", () -> says(R.string.shot_copied));
        try (InputStream in = app.getContentResolver().openInputStream(main(() -> app.getSystemService(ClipboardManager.class).getPrimaryClip()).getItemAt(0).getUri())) {
            Bitmap b = BitmapFactory.decodeStream(in);
            assertEquals(640, b.getWidth());
            assertTrue("" + b.getHeight(), Math.abs(b.getHeight() - 268) <= 6);
        }
        assertTrue(bars.delete());
    }

    /** Before Android 10 it needs a permission, and it's asked for just then */
    @Test
    public void savesOnOldAndroids() throws Exception {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT < 29);
        open("count.mp4", 2000);
        press(R.id.shot_save, 1);
        picture("e1-asks");
        answer("DENY");
        picture("e2-why");
        answer(app.getString(R.string.access_allow));
        SystemClock.sleep(1000);
        picture("e3-again");
        answer("ALLOW");
        until("it's saved", () -> activity.findViewById(R.id.saved).isShown());
        File dir = new File(android.os.Environment.getExternalStorageDirectory(), "Pictures/Kinopen");
        assertEquals(1, dir.list().length);
        assertTrue(dir.list()[0], dir.list()[0].startsWith("count 0-02"));
        // The other app may read what's shared from there
        assertTrue(Share.intent(activity, main(() -> androidx.core.content.FileProvider.getUriForFile(app, Share.files(app), dir.listFiles()[0])), null, "image/png") != null);

        Uri from = androidx.core.content.FileProvider.getUriForFile(app, Share.files(app), dir.listFiles()[0]);
        on.runOnMainSync(() -> Saving.start(activity, from, "a: film?.mp4"));
        answer(app.getString(R.string.save));
        File film = new File(android.os.Environment.getExternalStorageDirectory(), "Movies/Kinopen/a_ film_.mp4");
        for (int n = 0; n < 50 && !(film.exists() && film.length() == dir.listFiles()[0].length()); n++) SystemClock.sleep(200);
        SystemClock.sleep(1000);
        picture("e4-saved");
        assertEquals(dir.listFiles()[0].length(), film.length());
        assertTrue(film.delete() && dir.listFiles()[0].delete());
    }

    private void answer(String button) {
        for (int n = 0; n < 50; n++, SystemClock.sleep(200)) {
            android.view.accessibility.AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow();
            if (root == null) continue;
            for (android.view.accessibility.AccessibilityNodeInfo b : root.findAccessibilityNodeInfosByText(button))
                if (b.isClickable() && button.equalsIgnoreCase(String.valueOf(b.getText()))) {
                    b.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
                    return;
                }
        }
        throw new AssertionError("No button " + button);
    }

    private void uncovered() throws Exception {
        until("the message gone", () -> !activity.findViewById(R.id.saved).isShown());
    }

    @Test
    public void savesAndCopiesThePicture() throws Exception {
        for (String name : new String[]{"count.mp4", "count-444.mp4"}) {
            open(name, 2000);
            press(R.id.frame_on, 3);
            int is = number();
            press(R.id.shot_save, 1);
            until("it's saved", () -> activity.findViewById(R.id.saved).isShown());
            assertEquals(app.getString(R.string.saved_in, app.getString(R.string.phone_name) + " · Pictures/Kinopen"), main(() -> ((TextView) activity.findViewById(R.id.saved_text)).getText().toString()));
            if (name.equals("count.mp4")) picture("c2-saved");
            String called = main(() -> Shot.name(name, Frames.INSTANCE.shown() / 1000));
            assertTrue(called, called.startsWith(name.replace(".mp4", " 0-0")) && called.endsWith(".png"));
            try (Cursor c = app.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH},
                                                           MediaStore.Images.Media.DISPLAY_NAME + "=?", new String[]{called}, null)) {
                assertTrue(called, c != null && c.moveToFirst());
                assertEquals("Pictures/Kinopen/", c.getString(1));
                Uri picture = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getString(0));
                check(picture, is);
                app.getContentResolver().delete(picture, null, null);
            }
            uncovered();
            press(R.id.frame_back, 1);
            assertEquals(is - 1, number());
            press(R.id.shot_copy, 1);
            until("it's copied", () -> says(R.string.shot_copied));
            ClipData clip = main(() -> app.getSystemService(ClipboardManager.class).getPrimaryClip());
            assertNotNull(clip);
            assertEquals("image/png", clip.getDescription().getMimeType(0));
            check(clip.getItemAt(0).getUri(), is - 1);
            // Just the last one is kept
            assertEquals(1, new File(app.getCacheDir(), "pictures").list().length);
            close();
        }
    }

    private void check(Uri picture, int number) throws IOException {
        try (InputStream in = app.getContentResolver().openInputStream(picture)) {
            Bitmap b = BitmapFactory.decodeStream(in);
            assertEquals("As big as the video", "640x360", b.getWidth() + "x" + b.getHeight());
            assertEquals(number, number(b));
        }
    }
}
