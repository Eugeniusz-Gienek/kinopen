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
package io.github.eugeniusz_gienek.kinopen.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Adds servers as somebody would do it. They stay, and Kinopen's own tests look for them afterwards */
@RunWith(AndroidJUnit4.class)
public class FormTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();

    @Before
    public void isThere() throws IOException {
        Assume.assumeFalse("No servers to try it with", ServersTest.host().isEmpty());
        for (Server s : Servers.all(app)) Servers.remove(app, s.id);
    }

    /** The page with the passwords can't be photographed from outside, so it paints itself */
    private void picture(Activity a, String name) throws IOException {
        View v = a.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        on.runOnMainSync(() -> v.draw(new Canvas(b)));
        File dir = new File(app.getExternalFilesDir(null), "pictures");
        if (!dir.exists() && !dir.mkdirs()) return;
        try (OutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) {
            b.compress(Bitmap.CompressFormat.JPEG, 60, o);
        }
    }

    private boolean tap(String text) {
        for (long until = SystemClock.uptimeMillis() + 10_000; SystemClock.uptimeMillis() < until; SystemClock.sleep(300)) {
            AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow();
            if (root != null) for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text))
                if (n.isClickable() && n.getText() != null && n.getText().toString().equalsIgnoreCase(text)
                    && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return false;
    }

    private void type(Activity a, int id, String text) {
        on.runOnMainSync(() -> ((EditText) a.findViewById(id)).setText(text));
    }

    private void gone(Activity a) {
        for (int n = 0; n < 100 && !a.isFinishing(); n++) SystemClock.sleep(200);
        TextView problem = a.findViewById(R.id.problem);
        assertTrue("Still there: " + problem.getText(), a.isFinishing());
    }

    @Test
    public void addsServers() throws Exception {
        Activity start = on.startActivitySync(new Intent(app, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(1000);
        picture(start, "40-no-servers");

        // SFTP with a key file
        File key = new File(app.getFilesDir(), "id_test");
        Files.write(key.toPath(), ServersTest.key().getBytes(StandardCharsets.UTF_8));
        Activity form = on.startActivitySync(new Intent(app, ServerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(1000);
        picture(form, "41-form");
        type(form, R.id.address, "sftp://" + ServersTest.host() + "/Videos");
        type(form, R.id.port, "2222");
        type(form, R.id.user, "tester ");
        type(form, R.id.folder, "Videos");
        type(form, R.id.name, "Big box");
        IntentFilter picker = new IntentFilter(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.addDataType("*/*");
        on.addMonitor(picker, new Instrumentation.ActivityResult(Activity.RESULT_OK, new Intent().setData(Uri.fromFile(key))), true);
        on.runOnMainSync(() -> form.findViewById(R.id.key).performClick());
        SystemClock.sleep(1500);
        // First the wrong passphrase, and nothing is saved
        type(form, R.id.passphrase, "wrong");
        on.runOnMainSync(() -> form.findViewById(R.id.save).performClick());
        for (int n = 0; n < 60 && form.findViewById(R.id.problem).getVisibility() != View.VISIBLE; n++) SystemClock.sleep(200);
        assertEquals(app.getString(R.string.problem_key), ((TextView) form.findViewById(R.id.problem)).getText().toString());
        assertTrue(Servers.all(app).isEmpty());
        picture(form, "42-wrong");
        type(form, R.id.passphrase, "opens it");
        on.runOnMainSync(() -> form.findViewById(R.id.save).performClick());
        assertTrue("The question about the fingerprint", tap(app.getString(R.string.identity_right)));
        gone(form);

        Server s = Servers.all(app).get(0);
        assertEquals("Big box", s.name);
        assertEquals(ServersTest.host(), s.address);
        assertEquals("sftp://tester@" + ServersTest.host() + ":2222/Videos", s.about());
        assertFalse(s.identity.isEmpty());

        // Nothing readable in the file
        String kept = new String(Files.readAllBytes(new File(app.getNoBackupFilesDir(), "servers").toPath()), StandardCharsets.ISO_8859_1);
        for (String secret : new String[]{"tester", "opens it", "PRIVATE", "Big box"}) assertFalse(secret, kept.contains(secret));

        // The others
        for (int kind : new int[]{R.id.kind_smb, R.id.kind_dav, R.id.kind_nfs}) {
            boolean dav = kind == R.id.kind_dav, nfs = kind == R.id.kind_nfs;
            Activity f = on.startActivitySync(new Intent(app, ServerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            on.runOnMainSync(() -> ((RadioGroup) f.findViewById(R.id.kind)).check(kind));
            type(f, R.id.address, dav ? "http://" + ServersTest.host() + ":8080" : nfs ? ServersTest.host() + ":/home/tester/Videos" : "\\\\" + ServersTest.host() + "\\Videos");
            type(f, R.id.user, nfs ? "1000:1000" : "tester");
            type(f, R.id.password, "a secret");
            type(f, R.id.name, dav ? "Cloud" : nfs ? "Shelf" : "");
            SystemClock.sleep(500);
            picture(f, dav ? "44-webdav" : nfs ? "44b-nfs" : "43-smb");
            on.runOnMainSync(() -> f.findViewById(R.id.save).performClick());
            gone(f);
        }
        assertEquals(4, Servers.all(app).size());
        assertEquals("smb://tester@" + ServersTest.host() + "/Videos", Servers.all(app).get(1).about());
        SystemClock.sleep(1500);
        picture(start, "45-servers");

        // A change keeps the secrets that aren't touched
        Activity again = on.startActivitySync(new Intent(app, ServerActivity.class).putExtra(Contract.SERVER, s.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(1000);
        picture(again, "46-change");
        type(again, R.id.name, "Basement");
        on.runOnMainSync(() -> again.findViewById(R.id.save).performClick());
        gone(again);
        Server changed = Servers.one(app, s.id);
        assertNotNull(changed);
        assertEquals("Basement", changed.name);
        assertEquals(s.key, changed.key);
        assertEquals(4, Servers.all(app).size());
        on.runOnMainSync(start::finish);

        // One that Kinopen's tests may take away
        Server spare = ServersTest.smb("", "", "Open");
        spare.name = "Spare";
        Servers.put(app, spare);
    }
}
