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
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import io.github.eugeniusz_gienek.kinopen.common.Contract;
import io.github.eugeniusz_gienek.kinopen.common.Language;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

/** Another language than the phone's */
@RunWith(AndroidJUnit4.class)
public class LanguageTest {
    private final Instrumentation on = InstrumentationRegistry.getInstrumentation();
    private final Context app = on.getTargetContext();

    @After
    public void backToThePhones() throws Exception {
        speak(Language.PHONE);
        on.runOnMainSync(() -> {
            for (Stage s : new Stage[]{Stage.RESUMED, Stage.PAUSED, Stage.STOPPED})
                for (Activity a : new ArrayList<>(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(s))) a.finish();
        });
        on.waitForIdleSync();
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

    /** All that's written on the page in front. It's another one after each change */
    private String page() throws Exception {
        return main(() -> {
            StringBuilder all = new StringBuilder();
            for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) all.append(texts(a.getWindow().getDecorView()));
            return all.toString();
        });
    }

    private static String texts(View v) {
        if (v.getVisibility() != View.VISIBLE) return "";
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder all = new StringBuilder();
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) all.append(texts(((ViewGroup) v).getChildAt(n)));
        return all.toString();
    }

    private void shows(String what) throws Exception {
        for (int n = 0; n < 100; n++) {
            if (page().contains(what)) return;
            Thread.sleep(200);
        }
        throw new AssertionError("Doesn't say \"" + what + "\", but\n" + page());
    }

    private void speak(String language) throws Exception {
        main(() -> {
            Language.set(app, language);
            NetworkActivity.speak(app);
            // Before Android 13 the page that changes it does that
            if (android.os.Build.VERSION.SDK_INT < 33)
                for (Activity a : new ArrayList<>(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED))) a.recreate();
            return null;
        });
    }

    /** As the page would have it in this language */
    private String text(String language, int id) {
        return app.createConfigurationContext(Language.only(android.os.LocaleList.forLanguageTags(language))).getString(id);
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

    private void start(Class<? extends Activity> page) {
        on.startActivitySync(new Intent(app, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Test
    public void speaksWhatIsChosen() throws Exception {
        start(SettingsActivity.class);
        shows("Settings\n");
        shows("The same as the phone");
        speak("pl");
        shows("Ustawienia\n");
        shows("Język (Language)\nPolski");
        // The phone still speaks English, and so do its buttons
        assertEquals("Always", PhoneWords.always(app));
        assertEquals("Reset app preferences", PhoneWords.resetApps(app));
        if (NetworkActivity.there(app)) {
            String says = null;
            for (int n = 0; n < 50 && !"Tego już tam nie ma.".equals(says); n++) {
                Thread.sleep(200);
                try (Cursor c = app.getContentResolver().query(Contract.server("nobody"), null, null, null, null)) {
                    says = c == null ? null : c.getExtras().getString(Contract.PROBLEM);
                }
            }
            assertEquals("Tego już tam nie ma.", says);
        }
        speak(Language.PHONE);
        shows("Settings\n");
    }

    @Test
    public void everyLanguageIsThere() throws Exception {
        List<String> all = Arrays.asList(app.getResources().getStringArray(R.array.languages));
        assertTrue(all.contains("en"));
        String english = text("en", R.string.watched_of);
        start(SettingsActivity.class);
        for (String l : all) {
            speak(l);
            shows(text(l, R.string.settings) + "\n" + text(l, R.string.language));
            assertTrue(l, l.equals("en") || !text(l, R.string.library_about).equals(text("en", R.string.library_about)));
            assertTrue(l, Language.name(l).length() > 1);
            picture("80-" + l);
        }
        assertEquals("%1$s of %2$s", english);
        for (String l : new String[]{"de", "ar"}) if (all.contains(l)) {
            speak(l);
            start(StartActivity.class);
            shows(text(l, R.string.open_video));
            picture("81-" + l);
            start(PhoneActivity.class);
            shows(text(l, R.string.phone));
            picture("82-" + l);
        }
    }
}
