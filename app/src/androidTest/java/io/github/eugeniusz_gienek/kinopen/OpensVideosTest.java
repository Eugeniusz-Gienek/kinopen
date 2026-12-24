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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** With Android's own question "Open with" and another app to choose from (OtherPlayer) */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class OpensVideosTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();

    private boolean tap(String text, int within) {
        long until = SystemClock.uptimeMillis() + within;
        while (SystemClock.uptimeMillis() < until) {
            AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow();
            if (root != null) for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text)) {
                if (n.getText() == null || !n.getText().toString().equalsIgnoreCase(text)) continue;
                for (AccessibilityNodeInfo up = n; up != null; up = up.getParent())
                    if (up.isClickable() && up.isEnabled() && up.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            }
            SystemClock.sleep(300);
        }
        return false;
    }

    private void choose(String who) throws Exception {
        SystemClock.sleep(2500);
        picture("24-" + who.replace(' ', '-'));
        // It's marked first, and then it's about how often. When it's the one from the last time, it's marked already
        tap(who, 5000);
        SystemClock.sleep(1000);
        // There was another one before: it went to Kinopen just once, and that isn't the end of it
        if (tap(app.getString(R.string.go_on), 3000)) {
            SystemClock.sleep(2500);
            picture("24b-" + who);
        }
        assertTrue("Always", tap("Always", 8000));
        SystemClock.sleep(2500);
    }

    private void picture(String name) throws Exception {
        Bitmap b = null;
        for (int k = 0; k < 5 && b == null; k++) b = on.getUiAutomation().takeScreenshot();
        File dir = new File(app.getExternalFilesDir(null), "pictures");
        if (b == null || (!dir.exists() && !dir.mkdirs())) return;
        try (OutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) {
            b.compress(Bitmap.CompressFormat.JPEG, 60, o);
        }
    }

    @Test
    public void becomesTheOneAlsoAfterAnother() throws Exception {
        assertFalse(OpensVideos.kinopen(app));
        assertNull(OpensVideos.another(app));
        Activity settings = on.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));

        // Somebody has chosen another one before
        on.runOnMainSync(() -> OpensVideos.ask(settings));
        choose("Other player");
        assertEquals("Other player", OpensVideos.another(app));

        // Now with the setting
        assertTrue(tap(app.getString(R.string.opens_videos), 5000));
        assertTrue(tap(app.getString(R.string.go_on), 5000));
        choose("Kinopen");
        assertTrue(OpensVideos.kinopen(app));
        assertNull(OpensVideos.another(app));
        picture("25-chosen");

        leadsToKinopen(settings);
        on.runOnMainSync(settings::finish);
    }

    /** Whatever Android has kept from before */
    @Test
    public void inTheEndAdbCanDoItToo() throws Exception {
        Activity settings = on.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        // Takes away an answer that's there already
        on.runOnMainSync(() -> OpensVideos.comeInAnotherWay(app));
        // And here's a good one for another app
        on.runOnMainSync(() -> settings.startActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(android.net.Uri.parse("content://" + app.getPackageName() + ".test/some"), "video/webm")));
        SystemClock.sleep(2500);
        tap("Other player", 5000);
        SystemClock.sleep(1000);
        assertTrue("Always", tap("Always", 8000));
        SystemClock.sleep(2000);
        String path = app.getApplicationInfo().sourceDir, says;
        // The way it's done here knows no quotes and no variables, and the rest is the same
        File script = new File(app.getExternalFilesDir(null), "default.sh");
        try (OutputStream o = new FileOutputStream(script)) {
            o.write(("CLASSPATH=" + path + " app_process / " + MakeDefault.class.getName() + "\n").getBytes());
        }
        try (java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(on.getUiAutomation().executeShellCommand("sh " + script))) {
            java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[1000];
            for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            says = all.toString();
        }
        assertTrue(says, says.contains("Kinopen opens videos now"));
        assertTrue(OpensVideos.kinopen(app));
        leadsToKinopen(settings);
        on.runOnMainSync(settings::finish);
    }

    private void leadsToKinopen(Activity settings) {
        // A real one really goes there, without a question
        Instrumentation.ActivityMonitor player = on.addMonitor(PlayerActivity.class.getName(), null, false);
        on.runOnMainSync(() -> settings.startActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(android.net.Uri.parse("content://" + app.getPackageName() + ".test/some.mkv"), "video/x-matroska")));
        Activity opened = on.waitForMonitorWithTimeout(player, 15_000);
        assertTrue(opened instanceof PlayerActivity);
        on.runOnMainSync(opened::finish);
        on.removeMonitor(player);
    }
}
