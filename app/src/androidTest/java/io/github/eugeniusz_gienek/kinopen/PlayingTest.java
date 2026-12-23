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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.View;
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
import java.util.concurrent.Callable;

/** Real videos on a real (emulated) phone: they play, reach the edges, and what can't be played is said */
@RunWith(AndroidJUnit4.class)
public class PlayingTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();
    private Activity activity;

    @Before
    public void clean() {
        app.getSharedPreferences("recent", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("sound_delay", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @After
    public void close() {
        if (activity != null) on.runOnMainSync(activity::finish);
        activity = null;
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

    private void play(String name) throws IOException {
        activity = on.startActivitySync(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip(name))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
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
        throw new AssertionError("Didn't happen: " + what + "\n" + String.join("\n", main(Now.INSTANCE::events)));
    }

    private boolean happened(String what) {
        for (String e : Now.INSTANCE.events()) if (e.contains(what)) return true;
        return false;
    }

    private boolean visible(int id) {
        View v = activity.findViewById(id);
        return v != null && v.isShown();
    }

    private void click(int id) {
        on.runOnMainSync(() -> activity.findViewById(id).performClick());
        on.waitForIdleSync();
    }

    /** For looking at them afterwards */
    private void picture(String name) throws Exception {
        Thread.sleep(700);
        Bitmap b = null;
        for (int k = 0; k < 5 && b == null; k++) b = on.getUiAutomation().takeScreenshot(); // Sometimes too slow
        File dir = new File(app.getExternalFilesDir(null), "pictures");
        if (b == null || (!dir.exists() && !dir.mkdirs())) return;
        try (OutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) {
            b.compress(Bitmap.CompressFormat.JPEG, 60, o);
        }
    }

    @Test
    public void playsAndReachesTheEdges() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("the picture's place", () -> {
            View stage = activity.findViewById(R.id.stage), root = activity.findViewById(R.id.root);
            return root.getWidth() > root.getHeight()
                   && (stage.getWidth() == root.getWidth() || stage.getHeight() == root.getHeight());
        });
        assertNotNull(main(() -> Now.INSTANCE.videoDecoder));
        assertNotNull(main(() -> Now.INSTANCE.audioDecoder));
        showControls();
        picture("2-player");

        click(R.id.settings);
        assertTrue(main(() -> visible(R.id.sheet)));
        picture("3-settings");
        on.runOnMainSync(() -> ((android.view.ViewGroup) activity.findViewById(R.id.sheet_rows)).getChildAt(2).performClick());
        picture("3b-delay");
        on.runOnMainSync(() -> ((PlayerActivity) activity).tap());
        assertTrue(main(() -> !visible(R.id.sheet)));

        on.runOnMainSync(() -> ((PlayerActivity) activity).pinch(true));
        until("the picture filling the screen", () -> {
            View stage = activity.findViewById(R.id.stage), root = activity.findViewById(R.id.root);
            return stage.getWidth() >= root.getWidth() && stage.getHeight() >= root.getHeight();
        });
        picture("4-fills");

        click(R.id.pill_decoder);
        picture("5-details");
        String details = main(() -> texts(activity.findViewById(R.id.sheet_rows)));
        assertTrue(details, details.contains("H.264") && details.contains("1280×536"));
    }

    /** They hide by themselves after a while, and a tap closes the settings first */
    private void showControls() throws Exception {
        until("the controls", () -> {
            if (visible(R.id.sheet) || !visible(R.id.controls)) ((PlayerActivity) activity).tap();
            return visible(R.id.controls) && !visible(R.id.sheet);
        });
    }

    private void shell(String command) throws IOException {
        try (InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                on.getUiAutomation().executeShellCommand(command))) {
            byte[] b = new byte[1024];
            while (in.read(b) > 0) Thread.yield();
        }
    }

    /** What happens when a phone turns its panel to 4K and back in the middle of a video */
    @Test
    public void goesOnWhenTheScreenGetsMorePixels() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight());
        PlayerActivity before = (PlayerActivity) activity;
        int width = main(() -> activity.findViewById(R.id.root).getWidth());
        float density = app.getResources().getDisplayMetrics().density;
        try {
            shell("wm size 1644x3840");
            shell("wm density " + Math.round(density * 160 * 1.5f));
            until("more pixels", () -> activity.findViewById(R.id.root).getWidth() > width * 1.3
                                       && activity.getResources().getDisplayMetrics().density > density * 1.4);
            until("the picture at the new edges", () -> {
                View stage = activity.findViewById(R.id.stage), root = activity.findViewById(R.id.root);
                return stage.getWidth() == root.getWidth() || stage.getHeight() == root.getHeight();
            });
            showControls();
            until("the controls, as big as before", () -> visible(R.id.settings)
                    && Math.abs(activity.findViewById(R.id.settings).getWidth() - 48 * density * 1.5f) < 3);
            picture("4b-more-pixels");
            click(R.id.settings);
            assertTrue(main(() -> visible(R.id.sheet)));
            assertTrue(main(() -> !before.isDestroyed() && !happened("ERROR")));
        } finally {
            shell("wm size reset");
            shell("wm density reset");
        }
        until("the usual pixels", () -> activity.findViewById(R.id.root).getWidth() == width);
        showControls();
        String then = main(() -> ((TextView) activity.findViewById(R.id.time)).getText().toString());
        until("the video going on", () -> !((TextView) activity.findViewById(R.id.time)).getText().toString().equals(then));
        assertTrue(main(() -> !happened("ERROR")));
    }

    @Test
    public void jumpsAndRemembers() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        on.runOnMainSync(() -> ((PlayerActivity) activity).jump(true, 1));
        until("the jump", () -> ((TextView) activity.findViewById(R.id.time)).getText().toString().startsWith("0:1"));
        close();
        until("its place in the list", () -> !Recent.all(app).isEmpty());
        assertEquals("wide.mp4", main(() -> Recent.all(app).get(0).name));
    }

    /** The closed screen may still be tidying up when the next video is there: it has to leave that one alone */
    @Test
    public void oneVideoRightAfterAnother() throws Exception {
        for (int n = 0; n < 8; n++) {
            play("wide.mp4");
            until("a picture", () -> happened("first picture shown") && !happened("stopped"));
            android.app.Activity old = activity;
            on.runOnMainSync(old::finish);
            play("wide.mp4");
            until("the closed one gone", old::isDestroyed);
            // The list starts over with each video, so there's no "stopped" in it unless this one was
            until("a picture of the next one", () -> happened("first picture shown") && !happened("stopped"));
            Thread.sleep(1000);
            assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("stopped")));
            close();
        }
    }

    @Test
    public void soundDelayKeepsPlaying() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        SoundDelay.Output to = main(() -> SoundDelay.output(app));
        on.runOnMainSync(() -> SoundDelay.set(app, to, 300, true));
        Thread.sleep(1500);
        on.runOnMainSync(() -> SoundDelay.set(app, to, -300, true));
        Thread.sleep(1500);
        assertEquals(-300, (int) main(() -> SoundDelay.now()));
        assertTrue(main(() -> !happened("ERROR")));
    }

    @Test
    public void saysWhatHasNoSound() throws Exception {
        play("dts.mkv");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        // Some phones can play DTS
        if (main(() -> Now.INSTANCE.audioDecoder != null)) return;
        until("the note about the sound", () -> visible(R.id.banner));
        String text = main(() -> ((TextView) activity.findViewById(R.id.banner_text)).getText().toString());
        assertTrue(text, text.contains("DTS"));
        picture("6-no-sound");
    }

    @Test
    public void saysWhatIsDamaged() throws Exception {
        play("broken.mp4");
        until("the note about the problem", () -> visible(R.id.problem));
        picture("7-problem");
        String report = Report.make(app, main(() -> activity.getIntent().getData()), "broken.mp4", main(Now.INSTANCE::events), "", "");
        assertTrue(report, report.contains("not recognised") && report.contains("ERROR"));
    }

    @Test
    public void otherPages() throws Exception {
        Recent.note(app, clip("wide.mp4"), "wide.mp4", 60_000, 600_000);
        activity = on.startActivitySync(new Intent(app, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        picture("1-start");
        close();
        activity = on.startActivitySync(new Intent(app, DecodersActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        picture("8-decoders");
        assertTrue(main(() -> texts(activity.findViewById(R.id.list))).contains("H.264"));
    }

    private static String texts(View v) {
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder b = new StringBuilder();
        if (v instanceof android.view.ViewGroup)
            for (int n = 0; n < ((android.view.ViewGroup) v).getChildCount(); n++) b.append(texts(((android.view.ViewGroup) v).getChildAt(n)));
        return b.toString();
    }
}
