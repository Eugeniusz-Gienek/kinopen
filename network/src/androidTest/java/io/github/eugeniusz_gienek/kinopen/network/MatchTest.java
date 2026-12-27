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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Match;

import org.junit.After;
import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The add-on says it, too: an older Kinopen doesn't know that it should */
@RunWith(AndroidJUnit4.class)
public class MatchTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();

    @After
    public void fits() {
        Match.pretended = null;
    }

    private String problem() {
        Uri folder = Contract.inside(Contract.server("nobody"), null, "Films", true);
        try (Cursor c = app.getContentResolver().query(folder, null, null, null, null)) {
            assertNotNull(c);
            return c.getExtras().getString(Contract.PROBLEM);
        }
    }

    private boolean seen(String text) {
        for (long until = SystemClock.uptimeMillis() + 10_000; SystemClock.uptimeMillis() < until; SystemClock.sleep(300)) {
            AccessibilityNodeInfo root = on.getUiAutomation().getRootInActiveWindow();
            if (root != null) for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByText(text)) if (text.equalsIgnoreCase(String.valueOf(n.getText()))) return true;
        }
        return false;
    }

    @Test
    public void saysThatTheyDontMatch() {
        Assume.assumeNotNull("Without Kinopen", Match.now(app).kinopen);
        assertTrue(Match.now(app).fits());
        assertEquals(BuildConfig.VERSION_NAME, Match.now(app).kinopen);
        Match.pretended = "1.2.0 28";
        String says = app.getString(R.string.match_about, "1.2.0", BuildConfig.VERSION_NAME);
        assertEquals(says, problem());
        Activity start = on.startActivitySync(new Intent(app, StartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        assertTrue(says, seen(says));
        assertTrue(seen(app.getString(R.string.match_update_app)));
        on.runOnMainSync(start::finish);
        Match.pretended = null;
        assertNotEquals(says, problem());
    }
}
