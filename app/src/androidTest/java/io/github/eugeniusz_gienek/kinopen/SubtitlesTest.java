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

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.media3.common.text.Cue;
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
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

/** Subtitles: inside a video, beside it, and what somebody does with them */
@RunWith(AndroidJUnit4.class)
public class SubtitlesTest {
    private static final String TEXTS = "/storage/emulated/0/Movies/Texts";
    private static final Charset OLD = Charset.forName("windows-1250");
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();
    private Activity activity;

    @Before
    public void clean() throws Exception {
        for (String s : new String[]{"recent", "subtitles", "subtitle_look", "bars"}) app.getSharedPreferences(s, Context.MODE_PRIVATE).edit().clear().commit();
        Choices.set(app, Choices.TURNS, false);
        shell("pm grant " + app.getPackageName() + " android.permission." + (Build.VERSION.SDK_INT >= 33 ? "READ_MEDIA_VIDEO" : "READ_EXTERNAL_STORAGE"));
        shell("rm -rf " + TEXTS);
        shell("mkdir -p " + TEXTS);
    }

    @After
    public void close() throws Exception {
        done();
        shell("rm -rf " + TEXTS);
        for (String s : new String[]{"subtitles", "subtitle_look"}) app.getSharedPreferences(s, Context.MODE_PRIVATE).edit().clear().commit();
    }

    private void done() {
        if (activity != null) on.runOnMainSync(activity::finish);
        activity = null;
        on.waitForIdleSync();
    }

    private String shell(String command) throws IOException {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(on.getUiAutomation().executeShellCommand(command))) {
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            return all.toString();
        }
    }

    /** Somebody else puts it there, not Kinopen: otherwise it would be allowed to read everything */
    @SuppressWarnings("deprecation")
    private void put(String name, byte[] what) throws IOException {
        // On Android 11 the shell can't look into the other folder an app has there
        File mine = new File(app.getExternalMediaDirs()[0], "put");
        try (OutputStream o = new FileOutputStream(mine)) {
            o.write(what);
        }
        shell("cp " + mine.getPath() + " " + TEXTS + "/" + name);
        assertTrue(mine.delete());
    }

    private void video(String asset, String name) throws IOException {
        try (InputStream in = on.getContext().getAssets().open(asset)) {
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            put(name, all.toByteArray());
        }
    }

    private static byte[] srt(String... lines) {
        return srt(StandardCharsets.UTF_8, lines);
    }

    /** Ten seconds for each */
    private static byte[] srt(Charset in, String... lines) {
        StringBuilder s = new StringBuilder();
        for (int n = 0; n < lines.length; n++) s.append(n + 1).append("\r\n").append(String.format("00:00:%02d,000 --> 00:00:%02d,900\r\n", n * 10, n * 10 + 9)).append(lines[n]).append("\r\n\r\n");
        return s.toString().getBytes(in);
    }

    private void play(String name) throws Exception {
        on.runOnMainSync(Now.INSTANCE::newVideo);
        File f = new File(TEXTS, name);
        for (int n = 0; n < 50 && !f.canRead(); n++) Thread.sleep(100);
        activity = on.startActivitySync(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.fromFile(f)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        // So that everything stays where it is
        on.runOnMainSync(() -> player().player().pause());
        go(1000);
    }

    private PlayerActivity player() {
        return (PlayerActivity) activity;
    }

    private void go(long ms) throws Exception {
        on.runOnMainSync(() -> player().player().seekTo(ms));
        until("there", () -> player().player().getCurrentPosition() == ms && player().player().getPlaybackState() == androidx.media3.common.Player.STATE_READY);
    }

    private Captions captions() {
        return activity.findViewById(R.id.subtitles);
    }

    private void says(String what) throws Exception {
        until("“" + what + "”", () -> captions().shown().equals(what));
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
        for (int n = 0; n < 100; n++) {
            if (main(happens)) return;
            Thread.sleep(200);
        }
        picture("failed");
        throw new AssertionError("Didn't happen: " + what + "\nThey say: " + main(() -> captions().shown()) + "\n" + main(() -> texts(activity.findViewById(R.id.sheet))) + "\n" + String.join("\n", main(Now.INSTANCE::events)));
    }

    private static boolean happened(String what) {
        for (String e : Now.INSTANCE.events()) if (e.contains(what)) return true;
        return false;
    }

    private static String texts(View v) {
        if (v == null || !v.isShown()) return "";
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

    // ---- The box on the side

    private boolean visible(int id) {
        View v = activity.findViewById(id);
        return v != null && v.isShown();
    }

    private void showControls() throws Exception {
        until("the controls", () -> {
            if (visible(R.id.sheet) || !visible(R.id.controls)) player().tap();
            return visible(R.id.controls) && !visible(R.id.sheet);
        });
    }

    private void open() throws Exception {
        showControls();
        until("the button", () -> visible(R.id.captions));
        on.runOnMainSync(() -> activity.findViewById(R.id.captions).performClick());
        until("the list", () -> visible(R.id.sheet) && !player().subtitles().looking());
    }

    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    private boolean sheetHas(String text) {
        return texts(activity.findViewById(R.id.sheet)).contains(text + "\n");
    }

    private static View clickable(View v, String text) {
        if (!v.isShown()) return null;
        boolean it = v instanceof TextView && ((TextView) v).getText().toString().equals(text) || text.contentEquals(String.valueOf(v.getContentDescription()));
        if (it) {
            View c = v;
            while (c != null && !c.hasOnClickListeners()) c = c.getParent() instanceof View ? (View) c.getParent() : null;
            return c;
        }
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) {
            View c = clickable(((ViewGroup) v).getChildAt(n), text);
            if (c != null) return c;
        }
        return null;
    }

    private void tap(String text) throws Exception {
        until("something to tap: " + text, () -> clickable(activity.findViewById(R.id.sheet), text) != null);
        on.runOnMainSync(() -> clickable(activity.findViewById(R.id.sheet), text).performClick());
        on.waitForIdleSync();
    }

    private String text(int id, Object... with) {
        return activity.getString(id, with);
    }

    // ---- And now

    @Test
    public void findsThemBesideTheVideo() throws Exception {
        video("wide.mp4", "film.mp4");
        video("wide.mp4", "other.mp4");
        put("film.pl.srt", srt(OLD, "Zażółć gęślą jaźń", "<i>Druga</i> linijka"));
        put("film_eng.srt", srt("Hello", "<i>Second</i> line"));
        put("other.srt", srt("Other"));
        // The phone speaks English
        play("film.mp4");
        says("Hello");
        go(10_000);
        says("Second line");
        go(9_950);
        says("");
        go(1000);
        open();
        assertTrue(main(() -> sheetHas("Polish") && sheetHas("English") && sheetHas("film.pl.srt") && !sheetHas("other.srt")));
        picture("u1-list");
        tap("Polish");
        // From the days before Unicode
        says("Zażółć gęślą jaźń");
        picture("u2-polish");

        // The next time it's the same one, and for the next video it's Polish, too, if there is one
        done();
        play("film.mp4");
        says("Zażółć gęślą jaźń");
        done();
        play("other.mp4");
        says("Other");
        open();
        tap(text(R.string.off));
        says("");
        assertFalse(main(() -> player().subtitles().on()));
        // Off stays off, but what was chosen for a video stays, too
        done();
        put("third.srt", srt("Third"));
        video("wide.mp4", "third.mp4");
        play("third.mp4");
        until("found, but not wanted", () -> visible(R.id.captions) || player().subtitles().any());
        says("");
        done();
        play("film.mp4");
        says("Zażółć gęślą jaźń");
        // Gone meanwhile
        done();
        shell("rm " + TEXTS + "/film.pl.srt");
        play("film.mp4");
        until("said", () -> texts(activity.findViewById(R.id.bubble)).contains("film.pl.srt"));
        says("");
    }

    @Test
    public void showsTheOnesInside() throws Exception {
        video("texts.mkv", "texts.mkv");
        play("texts.mkv");
        // Nobody has asked for them, and the video doesn't either
        says("");
        open();
        assertTrue(main(() -> texts(activity.findViewById(R.id.sheet)), t -> t.contains("Polish") && t.contains("Signs and all") && t.contains(app.getString(R.string.sub_inside))));
        tap("Polish");
        says("Zażółć gęślą jaźń");
        go(6000);
        says("Druga linijka");
        go(1000);
        says("Zażółć gęślą jaźń");
        // Also while it plays
        on.runOnMainSync(() -> player().player().play());
        says("Druga linijka");
        on.runOnMainSync(() -> player().player().pause());

        // Later, and earlier
        go(6000);
        on.runOnMainSync(() -> player().subtitles().shift(5000));
        says("Zażółć gęślą jaźń");
        on.runOnMainSync(() -> player().subtitles().shift(0));
        says("Druga linijka");
        on.runOnMainSync(() -> player().subtitles().shift(-5000));
        says("Trzecia");
        on.runOnMainSync(() -> player().subtitles().shift(0));

        open();
        tap("Signs and all · English");
        says("EXIT\nFirst line");
        // Its sign is where the file wants it
        RectF all = main(() -> captions().where());
        int w = main(() -> captions().getWidth()), h = main(() -> captions().getHeight());
        assertTrue(all + " in " + w + "x" + h, all.top < h * 0.3f && all.bottom > h * 0.6f && all.left < w * 0.45f);
        picture("u3-inside");
        done();
        play("texts.mkv");
        says("EXIT\nFirst line");
        go(21_000);
        says("Second line");
    }

    private interface Is<T> {
        boolean it(T t);
    }

    private <T> boolean main(Callable<T> what, Is<T> is) throws Exception {
        T t = main(what);
        if (!is.it(t)) throw new AssertionError(String.valueOf(t));
        return true;
    }

    @Test
    public void lookAndPlace() throws Exception {
        video("wide.mp4", "film.mp4");
        put("film.srt", srt("One line\nand another one"));
        play("film.mp4");
        says("One line\nand another one");
        // Above the buttons, and further down without them
        showControls();
        until("room for the buttons", () -> {
            int[] at = new int[2];
            activity.findViewById(R.id.frames).getLocationInWindow(at);
            return activity.findViewById(R.id.frames).isShown() && captions().where().bottom <= at[1] + 1;
        });
        float up = main(() -> captions().where().bottom);
        picture("u4-buttons");
        on.runOnMainSync(() -> player().tap());
        until("further down", () -> !visible(R.id.controls) && captions().where().bottom > up + 20);
        RectF first = main(() -> captions().where());
        picture("u5-usual");

        open();
        tap(text(R.string.sub_look));
        float small = main(() -> captions().where().height());
        for (int n = 0; n < 5; n++) tap(text(R.string.look_bigger));
        assertTrue(main(() -> captions().where().height()) > small * 1.3f);
        assertTrue(main(() -> sheetHas("150 %")));
        tap(text(R.string.look_yellow));
        picture("u6-look");
        tap(text(R.string.look_box));
        tap("Serif");
        for (int n = 0; n < 5; n++) tap(text(R.string.look_higher));
        CaptionLook now = CaptionLook.of(app);
        assertEquals("150 serif 10 " + CaptionLook.BOX, now.size + " " + now.font + " " + now.height + " " + now.edge);
        on.runOnMainSync(() -> player().closeSheet());
        on.runOnMainSync(() -> player().tap());
        until("higher than at first", () -> !visible(R.id.controls) && captions().where().bottom < first.bottom - 20);
        picture("u7-changed");

        // Standing, they're still on the picture and not at the end of the screen
        open();
        tap(text(R.string.sub_look));
        tap(text(R.string.delay_reset));
        on.runOnMainSync(() -> player().closeSheet());
        assertTrue(CaptionLook.of(app).same(CaptionLook.first(app)));
        main(() -> {
            activity.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            return null;
        });
        until("portrait", () -> activity.findViewById(R.id.root).getWidth() < activity.findViewById(R.id.root).getHeight());
        until("within the picture", () -> captions().where().bottom < captions().getHeight() * 0.65f && captions().where().top > captions().getHeight() * 0.4f);
        picture("u8-portrait");
        open();
        tap(text(R.string.sub_look));
        picture("u9-look-portrait");
    }

    @Test
    public void timesAndLetters() throws Exception {
        video("wide.mp4", "film.mp4");
        put("film.srt", srt(OLD, "Pierwsza część", "Druga część", "Trzecia część"));
        play("film.mp4");
        says("Pierwsza część");
        go(11_000);
        says("Druga część");
        open();
        tap(text(R.string.sub_timing));
        for (int n = 0; n < 2; n++) tap(String.format("%+.1f", 0.5));
        assertTrue(main(() -> sheetHas(text(R.string.sub_later, String.format("%.1f", 1.0)))));
        tap(String.format("%+.1f", 0.1));
        // Eleven seconds are 9.9 for them now
        says("");
        for (int n = 0; n < 2; n++) tap(String.format("%+.0f", -5.0));
        tap(String.format("%+.1f", -0.1));
        says("Trzecia część");
        picture("v1-timing");
        done();
        play("film.mp4");
        go(11_000);
        says("Trzecia część");
        open();
        tap(text(R.string.sub_timing));
        tap(text(R.string.delay_reset));
        says("Druga część");
        // They were made for a video that's faster than this one
        go(29_950);
        says("");
        on.runOnMainSync(() -> player().subtitles().drift(Subtitles.EARLIER));
        go(30_500);
        says("Trzecia część");
        on.runOnMainSync(() -> player().subtitles().drift(Subtitles.STAYS));
        go(1000);

        open();
        tap(text(R.string.sub_letters));
        picture("v2-letters");
        tap("windows-1251");
        until("wrong ones", () -> captions().shown().startsWith("Pierwsza cz") && !captions().shown().contains("ęść"));
        tap(text(R.string.sub_letters_auto));
        says("Pierwsza część");
    }

    @Test
    public void asksForTheFolder() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R);
        video("wide.mp4", "film.mp4");
        put("film.txt", "{0}{250}/Stary format|z napiprojektu\n{250}{1000}Dalej".getBytes(OLD));
        play("film.mp4");
        says("");
        // It's there, and Kinopen says why it isn't shown, and what to do
        open();
        assertTrue(main(() -> sheetHas(text(R.string.sub_folder_locked, "film.txt"))));
        picture("w1-locked");
        tap(text(R.string.sub_folder));
        until("Android's own page", () -> !activity.hasWindowFocus());
        Thread.sleep(3000);
        picture("w2-android");
        assertTrue("“Use this folder”", press("use this folder"));
        Thread.sleep(1500);
        press("allow");
        until("back", () -> activity.hasWindowFocus());
        says("Stary format\nz napiprojektu");
        until("in the list", () -> player().subtitles().found().folder == null && player().subtitles().found().files.size() == 1);
        // For good
        done();
        play("film.mp4");
        go(11_000);
        says("Dalej");
        for (android.content.UriPermission p : app.getContentResolver().getPersistedUriPermissions())
            if (p.getUri().toString().contains("Texts")) app.getContentResolver().releasePersistableUriPermission(p.getUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    /** In whatever is on the screen now */
    private boolean press(String text) throws Exception {
        for (int n = 0; n < 25; n++) {
            AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow(), it = root == null ? null : find(root, text);
            while (it != null && !it.isClickable()) it = it.getParent();
            if (it != null && it.isEnabled()) return it.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Thread.sleep(200);
        }
        return false;
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo in, String text) {
        if (in.getText() != null && in.getText().toString().equalsIgnoreCase(text)) return in;
        for (int n = 0; n < in.getChildCount(); n++) {
            AccessibilityNodeInfo c = in.getChild(n), it = c == null ? null : find(c, text);
            if (it != null) return it;
        }
        return null;
    }

    @Test
    public void saysWhatItCannotRead() throws Exception {
        video("wide.mp4", "film.mp4");
        put("film.srt", "This is no file with subtitles at all".getBytes(StandardCharsets.UTF_8));
        play("film.mp4");
        until("said", () -> texts(activity.findViewById(R.id.bubble)).startsWith(app.getString(R.string.sub_unreadable, "film.srt")));
        says("");
        // Any other file that somebody has chosen
        File own = new File(app.getFilesDir(), "from somewhere.vtt");
        java.nio.file.Files.write(own.toPath(), "WEBVTT\n\n00:00.000 --> 00:50.000\nFrom somewhere else".getBytes(StandardCharsets.UTF_8));
        on.runOnMainSync(() -> player().subtitles().picked(Uri.fromFile(own)));
        says("From somewhere else");
        open();
        assertTrue(main(() -> sheetHas("from somewhere.vtt")));
    }

    /** Pictures for text, as a DVD or a Blu-ray has them, and more than one at a time */
    @Test
    public void drawsEverything() throws Exception {
        video("wide.mp4", "film.mp4");
        play("film.mp4");
        Bitmap b = Bitmap.createBitmap(200, 50, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFFF00FF);
        Cue c = new Cue.Builder().setBitmap(b).setPosition(0.5f).setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE).setLine(0.9f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_END).setSize(0.4f).setBitmapHeight(0.1f).build();
        on.runOnMainSync(() -> player().tap());
        until("no buttons", () -> !visible(R.id.controls));
        // Otherwise there's nothing to say, again and again
        on.runOnMainSync(() -> player().subtitles().run(false));
        on.runOnMainSync(() -> captions().show(Collections.singletonList(Captions.Item.from(c))));
        RectF r = main(() -> captions().where());
        assertEquals("[picture]", main(() -> captions().shown()));
        float middle = main(() -> captions().getWidth()) / 2f;
        assertEquals(middle, r.centerX(), 3);
        picture("x1-picture");

        List<Captions.Item> many = new ArrayList<>();
        Lines l = Lines.read(String.join("\n", Arrays.asList("00:00:00,000 --> 00:00:09,000", "The first one", "", "00:00:00,000 --> 00:00:09,000", "The second one, <font color=\"#ff8800\">in color</font>", "",
                "00:00:00,000 --> 00:00:09,000", "{\\an8}At the top", "", "00:00:00,000 --> 00:00:09,000", "{\\an4}In the middle,\\Nat the left", "", "00:00:00,000 --> 00:00:09,000", "{\\an3}Bottom right, <b>fat</b>")), 25);
        assertNotNull(l);
        // As a file from another kind has it, with a new line that isn't one
        for (Lines.Line n : l.at(1000)) many.add(Captions.Item.of(n));
        on.runOnMainSync(() -> captions().show(many));
        // One above the other, and nothing on top of another one
        assertEquals("At the top", main(() -> captions().shown()).split("\n")[0]);
        assertEquals(5, many.size());
        picture("x2-many");
        assertNull(CaptionLook.save(app));
    }
}
