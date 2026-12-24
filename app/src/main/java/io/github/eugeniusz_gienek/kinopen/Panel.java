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
import android.os.Build;
import android.os.SystemClock;
import android.view.Display;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The display's sizes. Phones with a 4K panel run it at a lower one to save power, and an app has to ask for the full
 * one. It's asked for only while a video has more detail than the normal size can show.
 */
final class Panel {
    private final Activity activity;
    /** The size it runs at normally and the biggest one it has (null: there's just one) */
    private Display.Mode normal, high;
    private static final long TRY_AGAIN_MS = 3000;
    private static final int TRIES = 3;
    private long askedAt;
    private int tries;

    Panel(Activity activity) {
        this.activity = activity;
        Display.Mode now = display().getMode();
        for (Display.Mode m : display().getSupportedModes()) {
            if (normal == null || area(m) < area(normal) || (area(m) == area(normal) && closer(m, normal, now))) normal = m;
            if (high == null || area(m) > area(high) || (area(m) == area(high) && closer(m, high, now))) high = m;
        }
        if (normal == null || high == null || area(high) <= area(normal)) high = null;
    }

    private static boolean closer(Display.Mode a, Display.Mode b, Display.Mode to) {
        return Math.abs(a.getRefreshRate() - to.getRefreshRate()) < Math.abs(b.getRefreshRate() - to.getRefreshRate());
    }

    @SuppressWarnings("deprecation")
    private Display display() {
        return activity.getWindowManager().getDefaultDisplay();
    }

    private static int area(Display.Mode m) {
        return m.getPhysicalWidth() * m.getPhysicalHeight();
    }

    static int longSide(Display.Mode m) {
        return Math.max(m.getPhysicalWidth(), m.getPhysicalHeight());
    }

    static int shortSide(Display.Mode m) {
        return Math.min(m.getPhysicalWidth(), m.getPhysicalHeight());
    }

    /** For a picture that has a pixel for each of the screen's */
    int longest() {
        return longSide(high != null ? high : display().getMode());
    }

    int shortest() {
        return shortSide(high != null ? high : display().getMode());
    }

    /** All that the screen can do, biggest first: "3840×1644: 60, 120 Hz" */
    static List<String> modes(Display display) {
        TreeMap<Long, TreeSet<Integer>> rates = new TreeMap<>(Collections.reverseOrder());
        for (Display.Mode m : display.getSupportedModes())
            rates.computeIfAbsent((long) longSide(m) << 32 | shortSide(m), size -> new TreeSet<>()).add(Math.round(m.getRefreshRate()));
        List<String> all = new ArrayList<>();
        for (Map.Entry<Long, TreeSet<Integer>> size : rates.entrySet()) {
            String s = size.getValue().toString();
            all.add(String.format(Locale.US, "%d×%d: %s Hz", size.getKey() >> 32, size.getKey() & 0xffffffffL, s.substring(1, s.length() - 1)));
        }
        return all;
    }

    /** "HDR10, HLG", or nothing */
    @SuppressWarnings("deprecation")
    static String hdr(Display display) {
        int[] types = {};
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) types = display.getMode().getSupportedHdrTypes();
        else if (display.getHdrCapabilities() != null) types = display.getHdrCapabilities().getSupportedHdrTypes();
        List<String> names = new ArrayList<>();
        for (int t : types)
            names.add(t == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION ? "Dolby Vision" : t == Display.HdrCapabilities.HDR_TYPE_HDR10 ? "HDR10"
                      : t == Display.HdrCapabilities.HDR_TYPE_HLG ? "HLG" : t == Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS ? "HDR10+" : "?" + t);
        return String.join(", ", names);
    }

    boolean hasHigh() {
        return high != null;
    }

    /** The video, filling the screen as far as it goes, has more pixels than the normal size has for it */
    boolean worthIt(int videoW, int videoH) {
        return high != null && worthIt(videoW, videoH, longSide(normal), shortSide(normal));
    }

    static boolean worthIt(int videoW, int videoH, int screenLong, int screenShort) {
        int l = Math.max(videoW, videoH), s = Math.min(videoW, videoH);
        return Fit.inside(l, s, screenLong, screenShort).width < l * 0.97;
    }

    void ask(boolean forHigh) {
        int id = forHigh && high != null ? high.getModeId() : 0;
        WindowManager.LayoutParams p = activity.getWindow().getAttributes();
        if (p.preferredDisplayModeId == id) return;
        p.preferredDisplayModeId = id;
        activity.getWindow().setAttributes(p);
        askedAt = SystemClock.uptimeMillis();
    }

    /**
     * Asked for the full size, but it isn't there: Android was busy with something else at that moment, or has dropped it
     * since. Taken back, so that the next ask() is a new one. Not forever, there may be a reason (like saving power)
     */
    void insist() {
        if (isHigh()) tries = 0;
        else if (activity.getWindow().getAttributes().preferredDisplayModeId != 0 && tries < TRIES
                 && SystemClock.uptimeMillis() - askedAt > TRY_AGAIN_MS) {
            tries++;
            Now.INSTANCE.note("asking for the screen's full size again");
            ask(false);
        }
    }

    /** What it really runs at now, not what was asked for */
    boolean isHigh() {
        return high != null && area(display().getMode()) >= area(high);
    }

    String now() {
        Display.Mode m = display().getMode();
        return String.format(Locale.US, "%d×%d @ %.0f Hz", longSide(m), shortSide(m), m.getRefreshRate());
    }
}
