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

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class KeptTest {
    private static final String SERVER = "test0123456789";
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    @After
    public void empty() throws InterruptedException {
        Choices.keep(app, Kept.USUAL);
        CountDownLatch done = new CountDownLatch(1);
        Kept.clear(app, done::countDown);
        assertTrue(done.await(10, TimeUnit.SECONDS));
    }

    private static Facts some() {
        return Facts.load("{\"p\":\"3840×1644 · 24 fps · AV1\",\"s\":\"AAC 2.0\",\"n\":6312960,\"d\":1,\"ms\":240000}");
    }

    @Test
    public void comesBack() {
        assertNull(Kept.facts(app, SERVER, "a"));
        Kept.facts(app, SERVER, "a", some());
        Facts f = Kept.facts(app, SERVER, "a");
        assertNotNull(f);
        assertEquals("3840×1644 · 24 fps · AV1", f.picture);
        assertEquals(240_000, f.ms);
        assertNull(Kept.facts(app, SERVER, "b"));
        assertNull(Kept.facts(app, "another", "a"));

        Bitmap b = Bitmap.createBitmap(384, 216, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.RED);
        assertFalse(Kept.hasPicture(app, SERVER, "a"));
        Kept.picture(app, SERVER, "a", b, "Żółć-thumb.jpg|7|8");
        assertTrue(Kept.hasPicture(app, SERVER, "a"));
        Kept.Picture back = Kept.picture(app, SERVER, "a", true);
        assertNotNull(back);
        assertEquals("Żółć-thumb.jpg|7|8", back.from);
        assertTrue(Color.red(back.picture.getPixel(100, 100)) > 240);
        // As they were kept before there was a note in them
        assertNull(Kept.note(new byte[]{-1, -40, -1, -32, 0, 16, 74, 70, 73, 70}));
    }

    @Test
    public void nothingIfNobodyWantsIt() {
        Choices.keep(app, Kept.NOTHING);
        Kept.facts(app, SERVER, "a", some());
        assertNull(Kept.facts(app, SERVER, "a"));
    }

    /** No space, no right to write, damaged files: then it isn't kept, and that's all */
    @Test
    public void getsOverAnything() throws IOException {
        File dir = new File(new File(app.getCacheDir(), "network"), SERVER);
        assertTrue(dir.getParentFile() != null && (dir.getParentFile().isDirectory() || dir.getParentFile().mkdirs()));
        try (FileOutputStream out = new FileOutputStream(dir)) {
            out.write(1);
        }
        Kept.facts(app, SERVER, "a", some());
        assertNull(Kept.facts(app, SERVER, "a"));
        assertNull(Kept.picture(app, SERVER, "a", true));
        assertTrue(dir.delete());

        Kept.facts(app, SERVER, "a", some());
        File[] all = dir.listFiles();
        assertTrue(all != null && all.length == 1);
        for (String broken : new String[]{"", "{", "[]", "{}", "\u0000\u0000"}) {
            try (FileOutputStream out = new FileOutputStream(all[0])) {
                out.write(broken.getBytes());
            }
            assertNull(broken, Kept.facts(app, SERVER, "a"));
        }
    }

    @Test
    public void theOldestGoFirst() throws IOException {
        File all = new File(app.getCacheDir(), "trim"), server = new File(all, "s");
        assertTrue(server.isDirectory() || server.mkdirs());
        long now = System.currentTimeMillis(), day = 24 * 3600_000L;
        for (int n = 0; n < 20; n++) {
            File f = new File(server, "f" + n);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(new byte[8000]);
            }
            assertTrue(f.setLastModified(now - n * day));
        }
        // 20 × 8192, and everything fits
        Kept.trim(all, 200_000, now);
        assertEquals(20, count(server));
        // Down to nine tenths of what may be there
        Kept.trim(all, 100_000, now);
        assertEquals(10, count(server));
        assertTrue(new File(server, "f0").exists());
        assertFalse(new File(server, "f19").exists());
        // Nobody has looked at it for half a year
        assertTrue(new File(server, "f5").setLastModified(now - 200 * day));
        Kept.trim(all, 200_000, now);
        assertEquals(9, count(server));
        Kept.trim(all, 0, now);
        assertEquals(0, count(server));
        // The empty folder goes, too
        Kept.trim(all, 0, now);
        assertFalse(server.exists());
        assertTrue(all.delete());
    }

    private static int count(File dir) {
        String[] all = dir.list();
        return all == null ? 0 : all.length;
    }
}
