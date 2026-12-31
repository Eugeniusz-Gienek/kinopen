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

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import io.github.eugeniusz_gienek.kinopen.common.Contract;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** All settings into a file, and back from there. With the servers, too, if the add-on is there and has some */
@RunWith(AndroidJUnit4.class)
public class BackupTest {
    private static final String HEADPHONES = "device:bluetooth:Test headphones";
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();

    private int delay(String key) {
        return app.getSharedPreferences("sound_delay", Context.MODE_PRIVATE).getInt(key, 0);
    }

    private int servers() {
        if (!Addon.installed(app)) return 0;
        try (Cursor c = app.getContentResolver().query(Contract.servers(), null, null, null, null)) {
            return c == null ? 0 : c.getCount();
        }
    }

    private AccessibilityNodeInfo find(String text) {
        for (long until = SystemClock.uptimeMillis() + 15_000; SystemClock.uptimeMillis() < until; SystemClock.sleep(300)) {
            AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow();
            if (root != null) for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text))
                if (n.getText() != null && n.getText().toString().equalsIgnoreCase(text)) return n;
        }
        throw new AssertionError("Not there: " + text);
    }

    private void tap(int text) {
        AccessibilityNodeInfo n = find(app.getString(text));
        while (n != null && !n.isClickable()) n = n.getParent();
        assertTrue(app.getString(text), n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        SystemClock.sleep(700);
    }

    private void type(int id, String what) {
        AccessibilityNodeInfo n = on.getUiAutomation().getRootInActiveWindow().findAccessibilityNodeInfosByViewId(app.getResources().getResourceName(id)).get(0);
        android.os.Bundle b = new android.os.Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, what);
        assertTrue(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b));
        SystemClock.sleep(300);
    }

    private final java.util.List<Instrumentation.ActivityMonitor> waiting = new java.util.ArrayList<>();

    /** Otherwise they'd catch what other tests start, too */
    @org.junit.After
    public void wantNoMore() {
        waiting.forEach(on::removeMonitor);
    }

    @Test
    public void goesToAFileAndComesBack() throws Exception {
        android.accessibilityservice.AccessibilityServiceInfo i = on.getUiAutomation().getServiceInfo();
        i.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        on.getUiAutomation().setServiceInfo(i);
        File file = new File(app.getFilesDir(), "test.backup");
        Instrumentation.ActivityResult there = new Instrumentation.ActivityResult(Activity.RESULT_OK, new Intent().setData(Uri.fromFile(file)));
        for (String action : new String[]{Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT}) {
            IntentFilter f = new IntentFilter(action);
            f.addCategory(Intent.CATEGORY_OPENABLE);
            f.addDataType("*/*");
            waiting.add(on.addMonitor(f, there, true));
        }
        Choices.set(app, Choices.TURNS, true);
        Choices.leaving(app, Choices.LEAVING_SOUND);
        app.getSharedPreferences("sound_delay", Context.MODE_PRIVATE).edit().putInt(HEADPHONES, 120).putInt("full_size", -15).commit();
        int servers = servers();
        java.util.List<Entry> list = java.util.Arrays.asList(new Entry(Uri.parse("file:///a.mp4"), "a.mp4", "A, or b", 61_000), new Entry(Uri.parse("file:///b.mp3"), "b.mp3", null, 0));
        Playlists.save(app, "In the backup", list);
        on.runOnMainSync(() -> Queue.of(app).put(list, 1, "In the backup"));

        Activity settings = on.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(1000);
        android.widget.ScrollView all = null;
        for (android.view.ViewParent p = settings.findViewById(R.id.list).getParent(); p != null; p = p.getParent())
            if (p instanceof android.widget.ScrollView) all = (android.widget.ScrollView) p;
        android.widget.ScrollView scroll = all;
        if (scroll != null) on.runOnMainSync(() -> scroll.fullScroll(android.view.View.FOCUS_DOWN));
        SystemClock.sleep(700);
        tap(R.string.backup_save);
        type(R.id.password, "a good one");
        type(R.id.password_again, "a good ome");
        tap(R.string.go_on);
        assertFalse(file.exists());
        type(R.id.password_again, "a good one");
        tap(R.string.go_on);
        find(app.getString(R.string.backup_saved));
        tap(R.string.close);
        byte[] saved = Files.readAllBytes(file.toPath());
        assertTrue(Sealed.is(saved));
        assertFalse(new String(saved, StandardCharsets.ISO_8859_1).contains("headphones"));
        assertFalse(new File(app.getNoBackupFilesDir(), "backup").exists());

        // Everything's different afterwards
        Choices.set(app, Choices.TURNS, false);
        Choices.leaving(app, Choices.LEAVING_SMALL);
        app.getSharedPreferences("sound_delay", Context.MODE_PRIVATE).edit().clear().putInt("bluetooth", 40).commit();
        for (Playlists.Saved s : Playlists.all(app)) assertTrue(s.file.delete());
        on.runOnMainSync(() -> Queue.of(app).clear());
        if (servers > 0) {
            String id;
            try (Cursor c = app.getContentResolver().query(Contract.servers(), null, null, null, null)) {
                assertTrue(c != null && c.moveToFirst());
                id = c.getString(c.getColumnIndexOrThrow(Contract.ID));
            }
            assertEquals(1, app.getContentResolver().delete(Contract.server(id), null, null));
            assertEquals(servers - 1, servers());
        }

        tap(R.string.backup_load);
        type(R.id.password, "a bad one");
        tap(R.string.go_on);
        find(app.getString(R.string.backup_wrong));
        assertEquals(40, delay("bluetooth"));
        type(R.id.password, "a good one");
        tap(R.string.go_on);
        find(servers > 0 ? app.getString(R.string.backup_loaded_servers, servers) : app.getString(R.string.backup_loaded_about));
        assertTrue(Choices.on(app, Choices.TURNS));
        assertEquals(Choices.LEAVING_SOUND, Choices.leaving(app));
        Choices.leaving(app, Choices.LEAVING_SMALL);
        Playlists.Saved back = Playlists.all(app).get(0);
        assertEquals("In the backup 2", back.name + " " + back.count);
        assertTrue(back.file.delete());
        on.runOnMainSync(() -> {
            Queue q = Queue.of(app);
            assertEquals("b.mp3 of 2", q.current().name + " of " + q.size());
            assertEquals("A, or b", q.all().get(0).title);
            q.clear();
        });
        assertEquals(120, delay(HEADPHONES));
        assertEquals(-15, delay("full_size"));
        assertEquals(0, delay("bluetooth"));
        assertEquals(servers, servers());
        tap(R.string.close);

        Choices.set(app, Choices.TURNS, false);
        app.getSharedPreferences("sound_delay", Context.MODE_PRIVATE).edit().clear().commit();
        assertTrue(file.delete());
        on.runOnMainSync(settings::finish);
    }
}
