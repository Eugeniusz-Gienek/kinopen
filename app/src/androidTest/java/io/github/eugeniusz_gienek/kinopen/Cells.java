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

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The videos in a list, in both views: each one may have a row for itself, or share it with others. All of it on the main thread */
final class Cells {
    private Cells() { }

    static List<View> all(Activity in) {
        List<View> found = new ArrayList<>();
        ListView list = in.findViewById(R.id.videos);
        for (int n = 0; n < list.getChildCount(); n++) {
            View row = list.getChildAt(n);
            boolean several = row.getId() == View.NO_ID && row instanceof ViewGroup && ((ViewGroup) row).getChildAt(0).findViewById(R.id.item_name) != null
                              && ((ViewGroup) row).getChildAt(0).isClickable();
            if (!several) found.add(row);
            else for (int k = 0; k < ((ViewGroup) row).getChildCount(); k++) {
                View cell = ((ViewGroup) row).getChildAt(k);
                if (cell.getVisibility() == View.VISIBLE && cell.findViewById(R.id.item_name) != null) found.add(cell);
            }
        }
        return found;
    }

    static View named(Activity in, String name) {
        for (View c : all(in)) if (((TextView) c.findViewById(R.id.item_name)).getText().toString().equals(name)) return c;
        return null;
    }

    /** How wide its preview is on the screen, or 0 */
    static int width(Activity in, String name) {
        View c = named(in, name), p = c == null ? null : c.findViewById(R.id.item_picture);
        return p == null ? 0 : p.getWidth();
    }

    /** And how many pixels wide the picture itself is, or 0 if there's none */
    static int pixels(Activity in, String name) {
        View c = named(in, name);
        ImageView p = c == null ? null : c.findViewById(R.id.item_picture);
        Drawable d = p == null || p.getScaleType() != ImageView.ScaleType.CENTER_CROP ? null : p.getDrawable();
        return d instanceof BitmapDrawable ? ((BitmapDrawable) d).getBitmap().getWidth() : 0;
    }

    /** The phone can still be lying from the video before. As soon as it stands the page is made again, and this is that one. Not on the main thread */
    static Activity standing(Instrumentation on, Activity page) {
        Activity[] now = {page};
        for (int n = 0; n < 30; n++) {
            android.os.SystemClock.sleep(200);
            on.runOnMainSync(() -> {
                for (Activity a : androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED))
                    if (a.getClass() == page.getClass()) now[0] = a;
            });
            if (!now[0].isDestroyed() && now[0].getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT) break;
        }
        return now[0];
    }

    /** Turns the phone. Not on the main thread. The page is made again for it */
    static Activity turn(Instrumentation on, Activity page, int how) {
        Instrumentation.ActivityMonitor next = on.addMonitor(page.getClass().getName(), null, false);
        on.runOnMainSync(() -> page.setRequestedOrientation(how));
        Activity a = on.waitForMonitorWithTimeout(next, 15_000);
        on.removeMonitor(next);
        if (a == null) throw new AssertionError("The phone didn't turn");
        on.waitForIdleSync();
        return a;
    }
}
