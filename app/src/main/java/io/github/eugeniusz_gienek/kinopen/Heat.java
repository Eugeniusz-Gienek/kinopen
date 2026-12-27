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

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * How hot the phone is. Every phone tells the battery's temperature, and Android 10 and newer has an opinion on whether
 * it's too much: that one knows the phone's own limits. The processor's and the graphics chip's are only there on phones
 * that let apps see them, and most don't.
 */
final class Heat {
    /** In °C, or NaN: the phone doesn't say */
    static final class Reading {
        final float battery, cpu, gpu;
        /** PowerManager.THERMAL_STATUS_*, or -1: not known */
        final int status;
        /** How full the battery is in percent, or -1. Comes along with its temperature */
        final int level;
        final boolean charging;

        Reading(float battery, float cpu, float gpu, int status) {
            this(battery, cpu, gpu, status, -1, false);
        }

        Reading(float battery, float cpu, float gpu, int status, int level, boolean charging) {
            this.level = level;
            this.charging = charging;
            this.battery = battery;
            this.cpu = cpu;
            this.gpu = gpu;
            this.status = status;
        }

        boolean isThere() {
            return !Float.isNaN(battery) || status >= 0;
        }
    }

    /** How bad it is */
    static final int FINE = 0, WARM = 1, HOT = 2;
    /** Of the battery, in °C. Most phones slow themselves down somewhere around the second one, and stop charging */
    static final int WARN = 42, ALERT = 46, LEAST = 34, MOST = 60;
    /** It has to get cooler by that much before there's a new warning, or it would come again and again */
    private static final float BACK = 1.5f;

    private Heat() { }

    /** Not on the main thread: it's a few dozen files on some phones */
    static Reading read(Context context) {
        Intent b = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int tenths = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        int status = -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PowerManager p = context.getSystemService(PowerManager.class);
            if (p != null) status = p.getCurrentThermalStatus();
        }
        int full = b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), of = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int does = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        // Full, and still at the cable: it doesn't get any emptier
        boolean charging = does == BatteryManager.BATTERY_STATUS_CHARGING || does == BatteryManager.BATTERY_STATUS_FULL && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        return new Reading(tenths == 0 ? Float.NaN : tenths / 10f, hottest(chips(false)), hottest(chips(true)), status,
                           full < 0 || of <= 0 ? -1 : Math.round(100f * full / of), charging);
    }

    // ---- What Linux calls thermal zones

    private static List<File> cpu, gpu;

    private static synchronized List<File> chips(boolean graphics) {
        if (cpu == null) {
            cpu = new ArrayList<>();
            gpu = new ArrayList<>();
            File[] zones = new File("/sys/class/thermal").listFiles((dir, name) -> name.startsWith("thermal_zone"));
            if (zones != null) for (File z : zones) {
                String type = line(new File(z, "type"));
                File temp = new File(z, "temp");
                if (type == null || Float.isNaN(celsius(line(temp)))) continue;
                if (isGpu(type)) gpu.add(temp);
                else if (isCpu(type)) cpu.add(temp);
            }
        }
        return graphics ? gpu : cpu;
    }

    static boolean isGpu(String type) {
        return type.toLowerCase(Locale.ROOT).contains("gpu");
    }

    static boolean isCpu(String type) {
        String t = type.toLowerCase(Locale.ROOT);
        return !isGpu(t) && (t.contains("cpu") || t.contains("soc_thermal") || t.contains("apc"));
    }

    private static float hottest(List<File> zones) {
        float most = Float.NaN;
        for (File z : zones) {
            float c = celsius(line(z));
            if (!Float.isNaN(c) && !(c <= most)) most = c;
        }
        return most;
    }

    /** Some phones say 47123, some 471, and some 47. NaN: that can't be one */
    static float celsius(String says) {
        if (says == null) return Float.NaN;
        try {
            float c = Float.parseFloat(says.trim());
            if (c > 2000) c /= 1000;
            else if (c > 200) c /= 10;
            return c > 5 && c < 150 ? c : Float.NaN;
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }

    private static String line(File f) {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            return r.readLine();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ---- Is it too much?

    /** The worse of what the battery says and what Android says */
    static int level(Reading r, int warn, int alert) {
        int byBattery = Float.isNaN(r.battery) ? FINE : r.battery >= alert ? HOT : r.battery >= warn ? WARM : FINE;
        // MODERATE: it slows down. SEVERE: it slows down a lot, and more than that is worse
        int byAndroid = r.status >= 3 ? HOT : r.status == 2 ? WARM : FINE;
        return Math.max(byBattery, byAndroid);
    }

    /** Says each thing once, and again only after it has been better in between */
    static final class Watch {
        private int said = FINE;

        /** WARM or HOT: tell them now. FINE: nothing new */
        int next(Reading r, int warn, int alert) {
            int now = level(r, warn, alert);
            if (now > said) return said = now;
            // Cooler by enough?
            int still = level(new Reading(r.battery + BACK, Float.NaN, Float.NaN, r.status), warn, alert);
            if (still < said) said = still;
            return FINE;
        }
    }

    /** Asks now and then while somebody wants to know, and answers on the main thread */
    static final class Meter {
        interface Then {
            void is(Reading r);
        }

        private static final int EACH_MS = 3000;
        private final Context app;
        private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        private final Then then;
        private boolean on;
        private long began;

        Meter(Context context, Then then) {
            app = context.getApplicationContext();
            this.then = then;
        }

        void start() {
            if (on) return;
            on = true;
            ask(began = SystemClock.elapsedRealtime());
        }

        void stop() {
            on = false;
        }

        private void ask(long of) {
            // Not from a time before somebody stopped it
            if (!on || of != began) return;
            Thread t = new Thread(() -> {
                Reading r = read(app);
                main.post(() -> {
                    if (!on || of != began) return;
                    then.is(r);
                    main.postDelayed(() -> ask(of), EACH_MS);
                });
            }, "heat");
            t.setDaemon(true);
            t.start();
        }
    }
}
