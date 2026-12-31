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
import android.media.AudioDeviceInfo;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.NonNull;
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
        app.getSharedPreferences("bars", Context.MODE_PRIVATE).edit().clear().commit();
        Choices.set(app, Choices.TURNS, false);
        Choices.set(app, Choices.CUT_BARS, true);
        Choices.set(app, Choices.WAVE, true);
        Choices.leaving(app, Choices.LEAVING_SMALL);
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
        // What the one before has left there isn't about this one
        on.runOnMainSync(Now.INSTANCE::newVideo);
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

    /** The player, and not just one of its decoders */
    private boolean ready() {
        for (String e : Now.INSTANCE.events()) if (e.endsWith(" ready")) return true;
        return false;
    }

    private boolean visible(int id) {
        View v = activity.findViewById(id);
        return v != null && v.isShown();
    }

    /** Where it is. The screen only says so as long as its buttons are there, and on a slow phone they can be gone by now */
    private String time() {
        if (!visible(R.id.controls)) ((PlayerActivity) activity).tap();
        return ((TextView) activity.findViewById(R.id.time)).getText().toString();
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

        showControls();
        click(R.id.fill);
        until("the picture filling the screen", () -> covers() && !animating());
        picture("4-fills");

        showControls();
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

    private void hideControls() throws Exception {
        until("no controls", () -> {
            if (visible(R.id.controls)) ((PlayerActivity) activity).tap();
            return !visible(R.id.controls);
        });
    }

    private void shell(String command) throws IOException {
        try (InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                on.getUiAutomation().executeShellCommand(command))) {
            byte[] b = new byte[1024];
            while (in.read(b) > 0) Thread.yield();
        }
    }

    /** The emulator's battery gets as hot as somebody says */
    @Test
    public void saysWhenThePhoneGetsHot() throws Exception {
        Choices.set(app, Choices.HEAT_PINNED, false);
        try {
            shell("dumpsys battery set temp 300");
            play("wide.mp4");
            until("a picture", () -> happened("first picture shown") && !happened("stopped"));
            showControls();
            until("the temperature", () -> visible(R.id.heat) && texts(activity.findViewById(R.id.heat)).startsWith("30") || texts(activity.findViewById(R.id.heat)).startsWith("86"));
            assertTrue(main(() -> !visible(R.id.heat_alert)));
            // Pinned, it's there without the buttons, too
            click(R.id.heat);
            on.runOnMainSync(() -> ((PlayerActivity) activity).tap());
            until("the pinned one", () -> visible(R.id.heat_pinned) && !visible(R.id.heat));
            picture("70-pinned");

            shell("dumpsys battery set temp 430");
            until("the hint", () -> texts(activity.findViewById(R.id.bubble)).startsWith(app.getString(R.string.heat_warning, "")));
            Thread.sleep(1500);
            assertTrue("Long enough to read it", main(() -> activity.findViewById(R.id.bubble).getAlpha() > 0.9f));
            picture("71-warm");
            assertTrue(main(() -> !visible(R.id.heat_alert)));
            shell("dumpsys battery set temp 480");
            until("the alert", () -> visible(R.id.heat_alert));
            picture("72-hot");
            click(R.id.heat_dismiss);
            Thread.sleep(4000);
            assertTrue("It's gone for good", main(() -> !visible(R.id.heat_alert)));
            // Cooler, and hot again: that's new
            shell("dumpsys battery set temp 380");
            until("cooler", () -> texts(activity.findViewById(R.id.heat_pinned)).startsWith("38") || texts(activity.findViewById(R.id.heat_pinned)).startsWith("100"));
            shell("dumpsys battery set temp 480");
            until("the alert again", () -> visible(R.id.heat_alert));
            click(R.id.heat_pause);
            until("a break", () -> happened("paused") || !visible(R.id.heat_alert));
        } finally {
            shell("dumpsys battery reset");
            Choices.set(app, Choices.HEAT_PINNED, false);
        }
    }

    /** Left of the temperature. The test phone has no headphones, so they're made up here, but the speaker is a real one */
    @Test
    public void showsWhereTheSoundGoes() throws Exception {
        Choices.set(app, Choices.CHARGE_PINNED, false);
        Choices.set(app, Choices.CHARGE_ASKED, false);
        Choices.set(app, Choices.HEAT_PINNED, false);
        try {
            play("wide.mp4");
            until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight());
            until("the speaker", () -> visible(R.id.charge) && texts(activity.findViewById(R.id.charge)).trim().isEmpty()
                    && String.valueOf(activity.findViewById(R.id.charge).getContentDescription()).equals(app.getString(R.string.output_now, app.getString(R.string.output_phone))));
            click(R.id.charge);
            until("said", () -> texts(activity.findViewById(R.id.bubble)).startsWith(app.getString(R.string.output_now, app.getString(R.string.output_phone))));

            headphones(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 80);
            showControls();
            assertTrue(main(() -> left(R.id.charge) < left(R.id.heat) && left(R.id.heat) < left(R.id.share)));
            assertTrue(main(() -> String.valueOf(activity.findViewById(R.id.charge).getContentDescription()).contains(called)));
            picture("e1-charge");
            click(R.id.charge);
            until("it stays", () -> texts(activity.findViewById(R.id.bubble)).startsWith(app.getString(R.string.charge_stays)) && activity.findViewById(R.id.charge).isSelected());
            click(R.id.heat);
            int at = main(() -> left(R.id.charge)), high = main(() -> top(R.id.charge));
            hideControls();
            until("the pinned one", () -> visible(R.id.charge_pinned) && visible(R.id.heat_pinned) && !visible(R.id.charge));
            assertTrue("At the same place", main(() -> Math.abs(left(R.id.charge_pinned) - at) <= 2 && Math.abs(top(R.id.charge_pinned) - high) <= 2));
            SystemClock.sleep(1500);
            picture("e2-charge-stays");
            headphones(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 10);
            assertEquals(app.getColor(R.color.danger), (int) main(() -> ((TextView) activity.findViewById(R.id.charge_pinned)).getCurrentTextColor()));
            // Nothing to show anymore
            headphones(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, Ears.UNKNOWN);
            until("no charge", () -> !visible(R.id.charge_pinned) && visible(R.id.heat_pinned));

            // It doesn't tell: that's what a tap says
            headphones(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, Ears.UNKNOWN);
            showControls();
            click(R.id.charge);
            until("that it doesn't tell", () -> texts(activity.findViewById(R.id.bubble)).startsWith(app.getString(R.string.charge_not_told, called)));

            // It may not ask: a question mark, and the way out
            headphones(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, Ears.MAY_NOT);
            showControls();
            assertTrue(main(() -> texts(activity.findViewById(R.id.charge)).startsWith("?")));
            click(R.id.charge);
            until("the question", () -> !activity.hasWindowFocus());
            SystemClock.sleep(500);
            picture("e3-charge-ask");
            on.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            until("just the icon", () -> activity.hasWindowFocus() && texts(activity.findViewById(R.id.charge)).trim().isEmpty());

            // A narrow screen: below, so there's room for the name
            headphones(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 80);
            main(() -> {
                activity.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                return null;
            });
            until("portrait", () -> activity.findViewById(R.id.root).getWidth() < activity.findViewById(R.id.root).getHeight());
            showControls();
            until("below", () -> top(R.id.charge) >= top(R.id.close) + activity.findViewById(R.id.close).getHeight());
            assertTrue(main(() -> activity.findViewById(R.id.title).getWidth() > activity.findViewById(R.id.root).getWidth() / 3));
            int x = main(() -> left(R.id.charge)), y = main(() -> top(R.id.charge));
            picture("e4-charge-portrait");
            hideControls();
            until("there, too", () -> visible(R.id.charge_pinned) && Math.abs(left(R.id.charge_pinned) - x) <= 2 && Math.abs(top(R.id.charge_pinned) - y) <= 2);
            picture("e5-charge-portrait-stays");
        } finally {
            Ears.pretended = null;
            Choices.set(app, Choices.CHARGE_PINNED, false);
            Choices.set(app, Choices.HEAT_PINNED, false);
        }
    }

    /** In a long movie nobody sees the ones of the phone */
    @Test
    public void saysTheTimeAndHowFullTheBatteryIs() throws Exception {
        String hours = android.provider.Settings.System.getString(app.getContentResolver(), android.provider.Settings.System.TIME_12_24);
        String[] pinned = {Choices.CHARGE_PINNED, Choices.HEAT_PINNED, Choices.BATTERY_PINNED, Choices.CLOCK_PINNED};
        for (String p : pinned) Choices.set(app, p, false);
        java.util.Date afternoon = new java.util.GregorianCalendar(2026, 11, 27, 14, 16).getTime();
        try {
            shell("settings put system time_12_24 24");
            until("24 hours", () -> Words.clock(app, afternoon).equals("14:16"));
            shell("settings put system time_12_24 12");
            until("12 hours", () -> Words.clock(app, afternoon).matches("2:16\\s[Pp].?[Mm].?"));
            shell("dumpsys battery unplug");
            shell("dumpsys battery set status 3");
            shell("dumpsys battery set level 57");
            play("wide.mp4");
            until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight());
            showControls();
            until("the battery", () -> visible(R.id.battery) && about(R.id.battery).equals(app.getString(R.string.heat_battery) + ": " + Words.percent(app, 57)));
            assertTrue(main(() -> visible(R.id.clock) && texts(activity.findViewById(R.id.clock)).matches("(?s)\\d+:\\d\\d\\s[AaPp].?[Mm].?\\s*")));
            assertTrue("In this order", main(() -> left(R.id.charge) < left(R.id.heat) && left(R.id.heat) < left(R.id.battery) && left(R.id.battery) < left(R.id.clock)));
            // The battery stays, the time goes
            click(R.id.battery);
            until("it says so", () -> texts(activity.findViewById(R.id.bubble)).startsWith(app.getString(R.string.battery_stays)) && activity.findViewById(R.id.battery).isSelected());
            hideControls();
            until("only the battery", () -> visible(R.id.battery_pinned) && !visible(R.id.clock_pinned) && !visible(R.id.heat_pinned));
            showControls();
            click(R.id.clock);
            until("it says so, too", () -> texts(activity.findViewById(R.id.bubble)).startsWith(app.getString(R.string.clock_stays)));
            int battery = main(() -> left(R.id.battery)), clock = main(() -> left(R.id.clock));
            picture("t1-time");
            hideControls();
            until("both", () -> visible(R.id.battery_pinned) && visible(R.id.clock_pinned));
            assertTrue("At the same place", main(() -> Math.abs(left(R.id.battery_pinned) - battery) <= 2 && Math.abs(left(R.id.clock_pinned) - clock) <= 2));
            SystemClock.sleep(1500);
            picture("t2-time-stays");

            shell("dumpsys battery set level 9");
            until("nearly empty", () -> about(R.id.battery_pinned).contains(Words.percent(app, 9)) && color(R.id.battery_pinned) == app.getColor(R.color.danger));
            shell("dumpsys battery set ac 1");
            shell("dumpsys battery set status 2");
            until("charging", () -> about(R.id.battery_pinned).endsWith(app.getString(R.string.charging)) && color(R.id.battery_pinned) == app.getColor(R.color.text));
            SystemClock.sleep(500);
            picture("t3-charging");

            // All four of them at their longest on a narrow screen
            for (String p : pinned) Choices.set(app, p, true);
            shell("dumpsys battery set level 100");
            headphones(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 100);
            main(() -> {
                activity.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                return null;
            });
            until("portrait", () -> activity.findViewById(R.id.root).getWidth() < activity.findViewById(R.id.root).getHeight());
            showControls();
            until("full", () -> about(R.id.battery).contains(Words.percent(app, 100)));
            for (int id : new int[]{R.id.charge, R.id.heat, R.id.battery, R.id.clock}) assertTrue(activity.getResources().getResourceEntryName(id), main(() -> {
                TextView t = activity.findViewById(id);
                return left(id) >= 0 && left(id) + t.getWidth() <= activity.findViewById(R.id.root).getWidth() && t.getLineCount() == 1
                        && t.getLayout().getLineWidth(0) <= t.getWidth() - t.getCompoundPaddingLeft() - t.getCompoundPaddingRight() + 1;
            }));
            picture("t4-narrow");
            hideControls();
            until("all of them", () -> visible(R.id.charge_pinned) && visible(R.id.heat_pinned) && visible(R.id.battery_pinned) && visible(R.id.clock_pinned));
            picture("t5-narrow-stays");
        } finally {
            Ears.pretended = null;
            shell("dumpsys battery reset");
            shell(hours == null ? "settings delete system time_12_24" : "settings put system time_12_24 " + hours);
            for (String p : pinned) Choices.set(app, p, false);
        }
    }

    private String about(int id) {
        return String.valueOf(activity.findViewById(id).getContentDescription());
    }

    private int color(int id) {
        return ((TextView) activity.findViewById(id)).getCurrentTextColor();
    }

    /** What Android really has to say about it: it isn't in its documentation, so it could go away one day */
    @Test
    public void androidTellsTheCharge() throws Exception {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P);
        assertEquals(int.class, android.bluetooth.BluetoothDevice.class.getMethod("getBatteryLevel").getReturnType());
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S)
            shell("pm grant " + app.getPackageName() + " android.permission.BLUETOOTH_CONNECT");
        until("allowed", () -> Ears.allowed(app));
        android.bluetooth.BluetoothAdapter a = app.getSystemService(android.bluetooth.BluetoothManager.class).getAdapter();
        Assume.assumeNotNull(a);
        // Nobody has ever heard of this one, so there's no charge, but no complaint either
        Object is = android.bluetooth.BluetoothDevice.class.getMethod("getBatteryLevel").invoke(a.getRemoteDevice("00:11:22:33:44:55"));
        Log.i("KinopenNetwork", "Charge of nobody: " + is);
        assertTrue(String.valueOf(is), (Integer) is < 0);
        assertEquals(Ears.UNKNOWN, Ears.charge(a.getRemoteDevice("00:11:22:33:44:55")));
        assertEquals(Ears.Kind.SPEAKER, Ears.read(app).kind);
    }

    private String called = "";

    /** Other ones each time, so it's clear which ones are shown */
    private void headphones(int type, int charge) throws Exception {
        called = "Ears " + SystemClock.uptimeMillis();
        Ears.pretended = new Ears.Reading(new SoundDelay.Output(called, type), charge);
        until("the headphones", () -> String.valueOf(activity.findViewById(R.id.charge).getContentDescription()).equals(
                app.getString(R.string.output_now, called) + (charge >= 0 ? ", " + Words.percent(activity, charge) : "")));
    }

    private int left(int id) {
        int[] at = new int[2];
        activity.findViewById(id).getLocationInWindow(at);
        return at[0];
    }

    private int top(int id) {
        int[] at = new int[2];
        activity.findViewById(id).getLocationInWindow(at);
        return at[1];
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
            until("the controls, as big as before", () -> {
                // So many pixels are a lot of work for a test phone, and they can be gone again before anybody has looked
                if (!visible(R.id.controls)) ((PlayerActivity) activity).tap();
                return visible(R.id.settings) && Math.abs(activity.findViewById(R.id.settings).getWidth() - 48 * density * 1.5f) < 3;
            });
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

    private boolean animating() {
        return Math.abs(stage().getScaleX() - ((PlayerActivity) activity).size()) > 0.001f;
    }

    private View stage() {
        return activity.findViewById(R.id.stage);
    }

    /** No black at any edge */
    private boolean covers() {
        View stage = stage(), root = activity.findViewById(R.id.root);
        return stage.getWidth() * stage.getScaleX() >= root.getWidth() - 1 && stage.getHeight() * stage.getScaleY() >= root.getHeight() - 1;
    }

    private void send(long down, int action, float[]... fingers) {
        MotionEvent.PointerProperties[] who = new MotionEvent.PointerProperties[fingers.length];
        MotionEvent.PointerCoords[] where = new MotionEvent.PointerCoords[fingers.length];
        for (int n = 0; n < fingers.length; n++) {
            who[n] = new MotionEvent.PointerProperties();
            who[n].id = n;
            who[n].toolType = MotionEvent.TOOL_TYPE_FINGER;
            where[n] = new MotionEvent.PointerCoords();
            where[n].x = fingers[n][0];
            where[n].y = fingers[n][1];
            where[n].pressure = where[n].size = 1;
        }
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, fingers.length, who, where, 0, 0, 1, 1, 0, 0,
                                           InputDevice.SOURCE_TOUCHSCREEN, 0);
        on.getUiAutomation().injectInputEvent(e, true);
        e.recycle();
    }

    /** Two fingers side by side around the middle of the screen, from this far apart to that far (parts of its width) */
    private void fingers(float from, float to) throws Exception {
        View root = activity.findViewById(R.id.root);
        float x = root.getWidth() / 2f, y = root.getHeight() / 2f, w = root.getWidth() / 2f;
        long down = SystemClock.uptimeMillis();
        int second = MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        float[] l = {x - w * from, y}, r = {x + w * from, y};
        send(down, MotionEvent.ACTION_DOWN, l);
        send(down, second, l, r);
        for (int n = 1; n <= 12; n++) {
            float apart = from + (to - from) * n / 12;
            l = new float[]{x - w * apart, y};
            r = new float[]{x + w * apart, y};
            send(down, MotionEvent.ACTION_MOVE, l, r);
        }
        send(down, MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT, l, r);
        send(down, MotionEvent.ACTION_UP, l);
        until("the picture at rest", () -> !animating());
    }

    @Test
    public void twoFingersFillThenZoomThenBack() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight());
        assertEquals(1, stage().getScaleX(), 0);
        fingers(0.1f, 0.4f);
        assertTrue(main(this::covers));
        float fills = main(() -> stage().getScaleX());
        assertTrue("" + fills, fills < 1.2f);
        fingers(0.1f, 0.3f);
        float big = main(() -> stage().getScaleX());
        assertTrue("" + big, big > fills * 1.8f);

        // One finger moves it now
        View root = activity.findViewById(R.id.root);
        float x = root.getWidth() / 2f, y = root.getHeight() / 2f, before = main(() -> stage().getTranslationX());
        float after = before;
        // When the emulator takes a break in between, that's a finger that stays where it is, and means something else
        for (int tries = 0; tries < 10 && after == before; tries++) {
            long down = SystemClock.uptimeMillis();
            send(down, MotionEvent.ACTION_DOWN, new float[]{x, y});
            for (int n = 1; n <= 10; n++) send(down, MotionEvent.ACTION_MOVE, new float[]{x + 30 * n, y + 10 * n});
            send(down, MotionEvent.ACTION_UP, new float[]{x + 300, y + 100});
            after = main(() -> stage().getTranslationX());
        }
        assertTrue(before + " " + after, after > before + 150);
        picture("4c-zoomed");
        assertTrue(main(this::covers));

        fingers(0.4f, 0.2f);
        fingers(0.4f, 0.25f);
        assertEquals(fills, main(() -> stage().getScaleX()), 0.01f);
        fingers(0.4f, 0.3f);
        assertEquals(1, main(() -> stage().getScaleX()), 0);
        assertEquals(0, main(() -> stage().getTranslationX()), 0);
    }

    @Test
    public void crossClosesAndArrowMakesItSmall() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        // Not while the screen is still turning
        until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight());
        showControls();
        if (main(() -> visible(R.id.small_window))) {
            int wide = activity.findViewById(R.id.root).getWidth();
            click(R.id.small_window);
            // Android says yes at once, but getting there takes it a while
            until("the small window", () -> activity.isInPictureInPictureMode() && happened("small window") && !visible(R.id.controls)
                    && activity.findViewById(R.id.root).getWidth() < wide / 2);
            picture("4d-small");
            assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("stopped") && !activity.isFinishing()));
            // And back, the way the notification does it
            app.startActivity(new Intent(app, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            until("the whole screen", () -> happened("back from the small window") && activity.hasWindowFocus());
            showControls();
            until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight());
            assertTrue(main(() -> !happened("stopped")));
            // The controls can be those from before the small window, and then their time is over any moment
            until("the buttons", () -> {
                if (!visible(R.id.controls)) ((PlayerActivity) activity).tap();
                return visible(R.id.small_window) && visible(R.id.turn);
            });
            close();
            play("wide.mp4");
            until("a picture", () -> happened("first picture shown") && !happened("stopped"));
            showControls();
        }
        click(R.id.close);
        assertTrue(main(() -> activity.isFinishing()));
    }

    @Test
    public void turnsWithTheButton() throws Exception {
        play("wide.mp4");
        View root = activity.findViewById(R.id.root);
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("lying", () -> root.getWidth() > root.getHeight());
        showControls();
        picture("4e-lying");
        click(R.id.turn);
        until("standing", () -> root.getWidth() < root.getHeight() && stage().getWidth() == root.getWidth());
        showControls();
        picture("4f-standing");
        click(R.id.turn);
        until("lying again", () -> root.getWidth() > root.getHeight());

        // It turns by itself: there's no button then
        on.runOnMainSync(() -> Choices.set(app, Choices.TURNS, true));
        close();
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        showControls();
        assertTrue(main(() -> !visible(R.id.turn)));
    }

    // ---- Black bars in the video

    /** Its picture is 640x268 in 640x360 */
    private static final float WITHOUT_BARS = 640 / 268f;

    private boolean cut() {
        View root = activity.findViewById(R.id.root);
        return stage().getScaleX() > 1.05f && Math.abs(stage().getWidth() * stage().getScaleX() - root.getWidth()) < root.getWidth() * 0.02f;
    }

    /** Into the test's output: how quick it was */
    private void tellAboutBars() throws Exception {
        android.os.Bundle b = new android.os.Bundle();
        b.putString("bars", main(() -> {
            StringBuilder all = new StringBuilder();
            for (String e : Now.INSTANCE.events()) if (e.contains("black bars")) all.append(e.trim()).append("; ");
            return all.toString();
        }));
        on.sendStatus(0, b);
    }

    private boolean asItIs() {
        return stage().getScaleX() == 1;
    }

    private void playLying(String clip) throws Exception {
        play(clip);
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("landscape", () -> activity.findViewById(R.id.root).getWidth() > activity.findViewById(R.id.root).getHeight()
                                 && stage().getHeight() == activity.findViewById(R.id.root).getHeight());
    }

    @Test
    public void cutsOffBlackBars() throws Exception {
        playLying("bars.mp4");
        until("without bars", this::cut);
        assertTrue(texts(activity.findViewById(R.id.bubble)).contains(app.getString(R.string.bubble_cut)));
        tellAboutBars();
        Thread.sleep(400);
        showControls();
        picture("90-bars-cut");
        // Round once with the button: over the edge, with the bars, and without them again
        click(R.id.fill);
        until("over the edge", () -> !animating() && stage().getScaleX() > 1.25f);
        click(R.id.fill);
        until("with its bars", () -> !animating() && asItIs());
        showControls();
        picture("90b-bars-there");
        click(R.id.fill);
        until("without them again", () -> !animating() && cut());
        if (main(() -> visible(R.id.small_window))) {
            int wide = activity.findViewById(R.id.root).getWidth();
            click(R.id.small_window);
            View root = activity.findViewById(R.id.root);
            until("the small window without bars", () -> activity.isInPictureInPictureMode() && root.getWidth() < wide / 2
                    && Math.abs((float) root.getWidth() / root.getHeight() - WITHOUT_BARS) < 0.05f && stage().getScaleX() > 1.25f);
            picture("90c-bars-small");
        }
        close();

        // It's known now, so there's nothing to look for and nothing to say
        playLying("bars.mp4");
        until("without bars, as known", this::cut);
        assertFalse(happened("black bars at"));

        // Somebody likes this one better with its bars, and later changes his mind
        for (int n = 0; n < 2; n++) click(R.id.fill);
        until("with its bars", () -> !animating() && asItIs());
        close();
        playLying("bars.mp4");
        Thread.sleep(3000);
        assertTrue(main(this::asItIs));
        click(R.id.fill);
        until("without them", () -> !animating() && cut());
        close();
        playLying("bars.mp4");
        assertTrue(main(this::cut));
        close();

        on.runOnMainSync(() -> Choices.set(app, Choices.CUT_BARS, false));
        playLying("bars.mp4");
        Thread.sleep(4000);
        assertTrue(main(this::asItIs));
    }

    /** All of the screen for the logo at the start and for who made it at the end, and bars in between */
    @Test
    public void logoAndCreditsDontCount() throws Exception {
        playLying("bars-logo.mp4");
        assertTrue(main(this::asItIs));
        until("without bars", this::cut);
        // Almost at the end
        for (int n = 0; n < 3; n++) on.runOnMainSync(() -> ((PlayerActivity) activity).jump(true, 1));
        Thread.sleep(2000);
        assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(this::cut));
        picture("91-credits");
        tellAboutBars();
    }

    /** They're there at first, and then come and go */
    @Test
    public void leavesBarsThatMove() throws Exception {
        playLying("bars-moving.mp4");
        until("without bars", this::cut);
        until("all of it", () -> happened("they come and go") && !animating() && asItIs());
        picture("92-moved");
        tellAboutBars();
        Thread.sleep(9000);
        assertTrue(main(this::asItIs));
        close();
        playLying("bars-moving.mp4");
        Thread.sleep(4000);
        assertTrue("Known from the last time", main(this::asItIs));
    }

    /** PCM sound in an MP4, which phones don't understand by themselves, and subtitles that claim to go on for much longer */
    @Test
    public void playsTheOddOnes() throws Exception {
        play("pcm.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        assertTrue(main(() -> !visible(R.id.banner)));
        assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> happened("sound format") && happened("audio/raw")));
        until("its real length", () -> ((TextView) activity.findViewById(R.id.time)).getText().toString().endsWith("0:04"));
        until("the end", () -> happened("the end"));
    }

    @Test
    public void jumpsAndRemembers() throws Exception {
        play("wide.mp4");
        // The first picture is there before it plays, and what never played doesn't get into the list
        until("a picture", () -> happened("first picture shown") && ready() && !happened("stopped"));
        on.runOnMainSync(() -> ((PlayerActivity) activity).jump(true, 1));
        until("the jump", () -> time().matches("0:[1-5].*"));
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

    /** Opened by mistake and closed right away: whenever that is, nothing may stay behind in the player */
    @Test
    public void closedWhileItOpens() throws Exception {
        Uri video = clip("wide.mp4");
        List<String> left = new ArrayList<>();
        java.util.concurrent.BlockingQueue<android.app.Activity> made = new java.util.concurrent.LinkedBlockingQueue<>();
        android.app.Application whole = (android.app.Application) app.getApplicationContext();
        Screens screens = new Screens(made);
        whole.registerActivityLifecycleCallbacks(screens);
        try {
            for (int n = 0; n < ROUNDS; n++) {
                // Around the moment when the video is handed over to the player
                int wait = 100 + n * 37 % 300;
                made.clear();
                on.runOnMainSync(Now.INSTANCE::newVideo);
                app.startActivity(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(video).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                android.app.Activity a = made.poll(10, java.util.concurrent.TimeUnit.SECONDS);
                assertTrue("No player in round " + n, a != null);
                Thread.sleep(wait);
                on.runOnMainSync(a::finish);
                for (int k = 0; k < 50 && !a.isDestroyed(); k++) Thread.sleep(100);
                Thread.sleep(300);
                if (!main(PlayerService::names).isEmpty()) left.add("after " + wait + " ms" + (main(PlayerService::busy) ? ", playing" : "") + ": " + main(() -> String.join(" / ", Now.INSTANCE.events())));
                on.runOnMainSync(PlayerService::close);
            }
        } finally {
            whole.unregisterActivityLifecycleCallbacks(screens);
        }
        assertEquals("Still in the player after it was closed: " + String.join("\n", left), 0, left.size());
    }

    /** Paused, and then something else for a while: the phone's decoder isn't kept for that, but the place is */
    @Test
    public void letsTheDecoderGo() throws Exception {
        long usual = PlayerService.letGoMs;
        Activity other = null;
        // One for the phone's decoder and one for Kinopen's own
        for (String name : new String[]{"wide.mp4", "444.mp4"}) try {
            play(name);
            until("a picture of " + name, () -> happened("first picture shown") && player().isPlaying());
            Thread.sleep(1000);
            on.runOnMainSync(() -> player().pause());
            // It takes a moment until it has really come to a stop
            Thread.sleep(1000);
            long at = main(() -> player().getCurrentPosition());

            // Not for long: everything's still there
            PlayerService.letGoMs = usual;
            other = on.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Thread.sleep(2000);
            assertTrue(main(this::pictureWanted));
            back(name);

            PlayerService.letGoMs = 500;
            other = on.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            until("no decoder", () -> !pictureWanted() && Now.INSTANCE.videoHeld == null);
            stillAt(at);
            back(name);
            until("a decoder", () -> Now.INSTANCE.videoHeld != null);
            stillAt(at);
            assertFalse(main(() -> player().isPlaying()));
            on.runOnMainSync(() -> player().play());
            until("it goes on", () -> player().isPlaying() && player().getCurrentPosition() > at + 300);
            assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("stopped")));

            // Closed while there's something in front of it
            on.runOnMainSync(() -> player().pause());
            other = on.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Thread.sleep(1500);
            assertFalse(main(PlayerService::names).isEmpty());
            on.runOnMainSync(activity::finish);
            until("nothing left in the player", () -> PlayerService.names().isEmpty());
        } finally {
            PlayerService.letGoMs = usual;
            if (other != null) on.runOnMainSync(other::finish);
            close();
        }
    }

    private void stillAt(long at) throws Exception {
        long now = main(() -> player().getCurrentPosition());
        // The picture that was there comes back, and that's the last one before that place
        assertTrue("From " + at + " to " + now, Math.abs(now - at) < 90);
    }

    /** The way back into the player, like from its notification */
    private void back(String name) throws Exception {
        on.runOnMainSync(Now.INSTANCE::newVideo);
        app.startActivity(new Intent(app, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until("the picture of " + name + " again", () -> activity.hasWindowFocus() && pictureWanted() && happened("first picture shown"));
    }

    private boolean pictureWanted() throws Exception {
        return !player().getTrackSelectionParameters().disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_VIDEO);
    }

    static androidx.media3.exoplayer.ExoPlayer player() {
        try {
            java.lang.reflect.Field service = PlayerService.class.getDeclaredField("running"), player = PlayerService.class.getDeclaredField("player");
            service.setAccessible(true);
            player.setAccessible(true);
            return (androidx.media3.exoplayer.ExoPlayer) player.get(service.get(null));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The size is only told when it changes, but it has to be known for each one: without it there's no 4K and no small window */
    @Test
    public void nextOneOfTheSameSize() throws Exception {
        // One for the phone's decoder and one for Kinopen's own
        for (String name : new String[]{"wide.mp4", "444.mp4"}) {
            play(name);
            until("the size of " + name, () -> width() > 0 && happened("first picture shown"));
            int first = main(this::width);
            Thread.sleep(1500);
            Intent again = new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip(name));
            next(again, name + " by itself", first);
            List<Entry> two = new ArrayList<>();
            for (int n = 0; n < 2; n++) two.add(new Entry(clip(name), name, null, 0));
            on.runOnMainSync(() -> Queue.of(app).put(two, 0, null));
            next(PlayerActivity.queue(app), name + " in a queue", first);
            next(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip("song.mp3")), "music", 0);
            next(again, name + " after music", first);
            on.runOnMainSync(() -> Queue.of(app).clear());
            close();
        }
    }

    /** Into the player that's open already */
    private void next(Intent which, String what, int wide) throws Exception {
        on.runOnMainSync(Now.INSTANCE::newVideo);
        app.startActivity(which.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until(what, () -> happened(wide > 0 ? "first picture shown" : " ready") && !happened("stopped"));
        Thread.sleep(1000);
        assertEquals("The width of " + what, wide, (int) main(this::width));
        assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("stopped")));
    }

    private int width() throws Exception {
        java.lang.reflect.Field f = PlayerActivity.class.getDeclaredField("videoWidth");
        f.setAccessible(true);
        return f.getInt(activity);
    }

    private static final int ROUNDS = 40;

    /** Tells which screens of the player come up */
    private static final class Screens implements android.app.Application.ActivityLifecycleCallbacks {
        private final java.util.Queue<android.app.Activity> made;

        Screens(java.util.Queue<android.app.Activity> made) {
            this.made = made;
        }

        @Override
        public void onActivityCreated(@NonNull android.app.Activity a, @Nullable android.os.Bundle state) {
            if (a instanceof PlayerActivity) made.add(a);
        }

        @Override
        public void onActivityStarted(@NonNull android.app.Activity a) {
        }

        @Override
        public void onActivityResumed(@NonNull android.app.Activity a) {
        }

        @Override
        public void onActivityPaused(@NonNull android.app.Activity a) {
        }

        @Override
        public void onActivityStopped(@NonNull android.app.Activity a) {
        }

        @Override
        public void onActivitySaveInstanceState(@NonNull android.app.Activity a, @NonNull android.os.Bundle out) {
        }

        @Override
        public void onActivityDestroyed(@NonNull android.app.Activity a) {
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
        // This screen has just one size. A tick puts that right again
        assertEquals(-320, (int) main(() -> {
            SoundDelay.setInFullSize(app, -20);
            SoundDelay.screen(app, true);
            return SoundDelay.now();
        }));
        until("its normal size", () -> SoundDelay.now() == -300);
        on.runOnMainSync(() -> SoundDelay.setInFullSize(app, SoundDelay.USUAL_IN_FULL_SIZE));
        assertTrue(main(() -> !happened("ERROR")));
    }

    /** The next video in the same player can keep the decoder, and it still has a name then */
    @Test
    public void keptDecoderHasAName() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        String first = main(() -> Now.INSTANCE.videoDecoder);
        assertNotNull(first);
        on.runOnMainSync(() -> Now.INSTANCE.note("the first one"));
        app.startActivity(new Intent(app, PlayerActivity.class).setAction(Intent.ACTION_VIEW).setData(clip("wide.mp4"))
                                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until("the next one", () -> !happened("the first one") && happened("video format") && ready());
        assertEquals(main(() -> String.join("\n", Now.INSTANCE.events())), first, main(() -> Now.INSTANCE.videoDecoder));
        assertNotNull(main(() -> Now.INSTANCE.audioDecoder));
        showControls();
        assertTrue(main(() -> visible(R.id.pill_decoder)));
    }

    /** Nobody's decoder takes this one */
    @Test
    public void saysWhatHasNoSound() throws Exception {
        play("wma.mkv");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("the note about the sound", () -> visible(R.id.banner));
        picture("6-no-sound");
    }

    private WaveBar bar() {
        return activity.findViewById(R.id.bar);
    }

    /** Ten seconds quiet, ten loud, ten in between, and the slider shows it */
    @Test
    public void showsHowLoudItIs() throws Exception {
        on.runOnMainSync(() -> Waves.clear(app));
        play("loud.mkv");
        until("the wave", () -> bar().wave() != null && bar().wave().state() == Wave.State.DONE);
        float[] b = main(() -> bar().wave().bars(3));
        assertTrue(java.util.Arrays.toString(b), b[0] < 0.3f && b[1] > 0.9f && b[2] > b[0] + 0.1f && b[2] < 0.7f);
        SystemClock.sleep(1500);
        showControls();
        picture("f1-wave");
        // Somebody likes the line better
        Choices.set(app, Choices.WAVE, false);
        until("a line", () -> !bar().isWave());
        showControls();
        picture("f2-no-wave");
        Choices.set(app, Choices.WAVE, true);
        until("the wave again", () -> bar().isWave() && bar().wave().state() == Wave.State.DONE);
        // Right to left, where people read like that
        on.runOnMainSync(() -> bar().setLayoutDirection(View.LAYOUT_DIRECTION_RTL));
        SystemClock.sleep(1000);
        showControls();
        picture("f3-wave-mirrored");
        close();

        // With Kinopen's own decoder, without any, only sound, and what nothing on this phone can play
        for (String name : new String[]{"dts.mkv", "pcm.mp4", "song.mp3", "plain.ogg"}) {
            play(name);
            until("the wave of " + name, () -> bar().wave() != null && bar().wave().state() == Wave.State.DONE);
            float[] all = main(() -> bar().wave().bars(10));
            int some = 0;
            for (float v : all) if (v > 0.2f) some++;
            assertTrue(name + " " + java.util.Arrays.toString(all), some >= 5);
            if (name.equals("song.mp3")) {
                showControls();
                picture("f4-song");
            }
            close();
        }
        play("wma.mkv");
        until("no wave, but a line", () -> bar().wave() != null && bar().wave().state() == Wave.State.NONE && !bar().isWave());
        showControls();
        picture("f5-none");
        close();
        assertEquals("kept for the next time", 5, new File(app.getCacheDir(), "waves").list().length);
    }

    /** To another app, or with the screen off: as set */
    @Test
    public void goesOnAsSet() throws Exception {
        assertFalse("locked: a pause", away(Choices.LEAVING_SMALL, true, false));
        assertTrue("locked: its sound", away(Choices.LEAVING_SMALL_SOUND, true, false));
        assertTrue("locked: its sound, too", away(Choices.LEAVING_SOUND, true, false));
        boolean can = main(() -> app.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE));
        if (can) {
            assertTrue("small", away(Choices.LEAVING_SMALL, false, true));
            assertTrue("small, too", away(Choices.LEAVING_SMALL_SOUND, false, true));
        }
        assertTrue("only its sound", away(Choices.LEAVING_SOUND, false, false));
        // Without a small window, switched off in the phone's settings
        shell("appops set " + app.getPackageName() + " PICTURE_IN_PICTURE ignore");
        try {
            assertFalse("a pause", away(Choices.LEAVING_SMALL, false, false));
            assertTrue("its sound", away(Choices.LEAVING_SMALL_SOUND, false, false));
        } finally {
            shell("appops set " + app.getPackageName() + " PICTURE_IN_PICTURE allow");
        }
        // It was a switch before, only for the locked screen
        app.getSharedPreferences("player", Context.MODE_PRIVATE).edit().remove("leaving").putBoolean("sound_when_locked", true).commit();
        assertEquals(Choices.LEAVING_SMALL_SOUND, Choices.leaving(app));
        app.getSharedPreferences("player", Context.MODE_PRIVATE).edit().putBoolean("sound_when_locked", false).commit();
        assertEquals(Choices.LEAVING_SMALL, Choices.leaving(app));
    }

    /** Whether it goes on meanwhile */
    private boolean away(String set, boolean locked, boolean small) throws Exception {
        Choices.leaving(app, set);
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("playing", this::ready);
        SystemClock.sleep(1500);
        Activity was = activity;
        if (locked) shell("input keyevent 223");
        else shell("am start -W -n com.android.settings/.Settings");
        SystemClock.sleep(4000);
        String what = set + (locked ? ", locked" : ", another app");
        assertEquals("a small window: " + what, small, main(was::isInPictureInPictureMode));
        boolean goesOn = main(PlayerService::playing);
        picture("g-" + what.replace(", ", "-").replace(' ', '-') + (small ? "-small" : ""));
        if (locked) {
            shell("input keyevent 224");
            shell("wm dismiss-keyguard");
        }
        app.startActivity(new Intent(app, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until("back: " + what, () -> was.hasWindowFocus() && !visible(R.id.problem));
        assertEquals("the same after it: " + what, goesOn, main(PlayerService::playing));
        close();
        SystemClock.sleep(500);
        return goesOn;
    }

    /** DTS: the phone's decoder if it has one, or Kinopen's */
    @Test
    public void playsSoundThePhoneDoesnt() throws Exception {
        assertTrue(Soft.THERE);
        play("dts.mkv");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("a decoder for the sound", () -> Now.INSTANCE.audioDecoder != null);
        if (!Decoders.sound("audio/vnd.dts")) assertEquals("FFmpeg dca", main(() -> Now.INSTANCE.audioDecoder));
        until("the end", () -> happened("the end"));
        assertTrue(main(() -> !visible(R.id.banner) && !happened("ERROR") && !happened("PROBLEM")));
    }

    /** The bars' colours on the screen, a little off is fine */
    private void bars() throws Exception {
        int[] want = {0xffffff, 0xc8c800, 0x00c8c8, 0x00c800, 0xc800c8, 0xc80000, 0x0000c8, 0x101010};
        on.runOnMainSync(() -> {
            if (visible(R.id.controls)) ((PlayerActivity) activity).tap();
        });
        String off = "";
        for (int tries = 0; tries < 10; tries++) {
            Thread.sleep(700);
            Bitmap b = on.getUiAutomation().takeScreenshot();
            if (b == null) continue;
            b = b.copy(Bitmap.Config.ARGB_8888, false);
            int w = b.getHeight() * 1280 / 720, left = (b.getWidth() - w) / 2;
            off = "";
            for (int n = 0; n < 8; n++) {
                int is = b.getPixel(left + w * (2 * n + 1) / 16, b.getHeight() / 4);
                for (int shift = 0; shift < 24; shift += 8)
                    if (Math.abs((is >> shift & 255) - (want[n] >> shift & 255)) > 14)
                        off += " bar " + n + " is " + Integer.toHexString(is) + " instead of " + Integer.toHexString(want[n]);
            }
            if (off.isEmpty()) return;
        }
        picture("failed");
        throw new AssertionError("Wrong colours:" + off + "\n" + String.join("\n", main(Now.INSTANCE::events)));
    }

    /** What no phone decodes, in the right colours, and still there after a jump */
    @Test
    public void playsPicturesThePhoneDoesnt() throws Exception {
        for (String clip : new String[]{"444.mp4", "422-10.mkv"}) {
            play(clip);
            until("a picture", () -> happened("first picture shown") && !happened("stopped"));
            assertEquals("FFmpeg h264", main(() -> Now.INSTANCE.videoDecoder));
            bars();
            if (clip.startsWith("444")) {
                showControls();
                picture("6b-software");
            }
            on.runOnMainSync(() -> ((PlayerActivity) activity).jump(false, 1));
            until("the start again", () -> ((TextView) activity.findViewById(R.id.time)).getText().toString().startsWith("0:0"));
            bars();
            until("the end", () -> happened("the end"));
            assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("ERROR") && !happened("PROBLEM")));
            close();
        }
    }

    /** Some headphones and parts of the system say "stop" when they mean something else: the video doesn't go away */
    @Test
    public void stopFromOutsideOnlyPauses() throws Exception {
        Thread.sleep(PlayerService.LEFTOVERS_MS);
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        until("playing", () -> ready());
        shell("cmd media_session dispatch stop");
        until("the pause", () -> happened(": paused"));
        Thread.sleep(500);
        assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("stopped")));
    }

    /** The system's "stop" for a closed video can come when the next one is already playing */
    @Test
    public void lateStopLeavesTheNextVideoAlone() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        close();
        play("wide.mp4");
        until("playing", () -> ready() && !happened("stopped"));
        shell("cmd media_session dispatch stop");
        until("the late stop", () -> happened(": ignored"));
        assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened(": paused") && !happened("stopped")));
    }

    /** What the system sends for the notification of a video that's been closed, while the next one is already playing */
    @Test
    public void goneNotificationLeavesTheVideoAlone() throws Exception {
        play("wide.mp4");
        until("playing", () -> ready() && !happened("stopped"));
        app.startService(new Intent(Intent.ACTION_MEDIA_BUTTON).setClass(app, PlayerService.class)
                .putExtra(Intent.EXTRA_KEY_EVENT, new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_STOP))
                .putExtra("androidx.media3.session.NOTIFICATION_DISMISSED_EVENT_KEY", true));
        Thread.sleep(2000);
        assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("stop")));
    }

    /** On the same surface, one after the other: the phone's decoder, Kinopen's, and the phone's again */
    @Test
    public void takesTurnsWithThePhonesDecoder() throws Exception {
        play("wide.mp4");
        until("a picture", () -> happened("first picture shown") && !happened("stopped"));
        String phones = main(() -> Now.INSTANCE.videoDecoder);
        for (boolean own : new boolean[]{true, false}) {
            on.runOnMainSync(() -> PlayerService.decodeOwn("video/avc", own));
            until("the other decoder", () -> (own ? "FFmpeg h264" : phones).equals(Now.INSTANCE.videoDecoder));
            Thread.sleep(2500);
            if (own) picture("6c-own");
            // The emulator's own decoder ends now and then all by itself
            assertTrue(main(() -> String.join("\n", Now.INSTANCE.events())), main(() -> !happened("ERROR") && !happened("PROBLEM") || happened("once more")));
        }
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
        activity = on.startActivitySync(new Intent(app, PhoneActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        until("which phone it is", () -> texts(activity.findViewById(R.id.phone_facts)).contains("OpenGL ES"));
        until("how hot it is", () -> texts(activity.findViewById(R.id.phone_heat)).contains(app.getString(R.string.heat_battery) + ": "));
        picture("8-decoders");
        on.runOnMainSync(() -> activity.findViewById(R.id.copy_all).performClick());
        assertTrue(main(() -> texts(activity.findViewById(R.id.list))).contains("H.264"));
        assertTrue(main(() -> texts(activity.findViewById(R.id.list))).contains("2400×1080: 60 Hz"));
        close();
        // This screen has one size only: the picture is there all the same
        activity = on.startActivitySync(new Intent(app, CompareActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        picture("23-compare");
    }

    private static String texts(View v) {
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder b = new StringBuilder();
        if (v instanceof android.view.ViewGroup)
            for (int n = 0; n < ((android.view.ViewGroup) v).getChildCount(); n++) b.append(texts(((android.view.ViewGroup) v).getChildAt(n)));
        return b.toString();
    }
}
