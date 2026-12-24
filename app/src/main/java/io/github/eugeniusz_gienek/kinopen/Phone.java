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

import android.app.ActivityManager;
import android.content.Context;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;

import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Which phone it is, as somebody would describe it, and with the names its makers use */
final class Phone {
    /** Where makers put the name that's on the box. Android itself has no place for it */
    private static final String[] NAMES = {"ro.semc.product.name", "ro.product.marketname", "ro.product.odm.marketname", "ro.product.vendor.marketname",
            "ro.config.marketing_name", "ro.vendor.oplus.market.name", "ro.oppo.market.name", "ro.vivo.market.name", "ro.product.nickname",
            "ro.config.devicename", "ro.display.series", "ro.vendor.product.display", "ro.boot.vendor.product.display"};

    private Phone() { }

    /** Name and value, in the order they're shown. Not on the main thread */
    static List<String[]> facts(Context context, Display display) {
        List<String[]> all = new ArrayList<>();
        Map<String, String> system = system();
        add(all, context.getString(R.string.phone_name), name(system));
        String given = given(context);
        // Often it's just the model once more
        if (given != null && !given.equals(name(system)) && !given.equals(Build.MODEL)) add(all, context.getString(R.string.phone_given_name), given);
        add(all, context.getString(R.string.phone_model), Build.MODEL);
        add(all, context.getString(R.string.phone_code), both(Build.DEVICE, Build.BOARD));
        add(all, context.getString(R.string.phone_android), Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), " + Build.DISPLAY);
        add(all, context.getString(R.string.phone_chip), chip(system));
        add(all, context.getString(R.string.phone_cores), cores(context));
        String[] gl = graphics();
        add(all, context.getString(R.string.phone_gpu), gl[0]);
        add(all, "OpenGL ES", gl[1]);
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ActivityManager am = context.getSystemService(ActivityManager.class);
        if (am != null) {
            am.getMemoryInfo(m);
            add(all, context.getString(R.string.phone_memory), String.format(Locale.getDefault(), "%.1f GB", m.totalMem / 1e9));
        }
        add(all, context.getString(R.string.phone_screen), screen(context, display));
        return all;
    }

    static String text(List<String[]> facts) {
        StringBuilder b = new StringBuilder();
        for (String[] f : facts) b.append(f[0]).append(": ").append(f[1]).append('\n');
        return b.toString();
    }

    private static void add(List<String[]> all, String what, @Nullable String is) {
        if (is != null && !is.trim().isEmpty() && !is.equalsIgnoreCase(Build.UNKNOWN)) all.add(new String[]{what, is.trim()});
    }

    @Nullable
    private static String both(String a, String b) {
        return b == null || b.equalsIgnoreCase(a) || b.equalsIgnoreCase(Build.UNKNOWN) ? a : a + ", " + b;
    }

    /** "Sony Xperia 1 V" */
    private static String name(Map<String, String> system) {
        String maker = Build.MANUFACTURER.isEmpty() || Build.MANUFACTURER.equalsIgnoreCase(Build.UNKNOWN) ? "" : Build.MANUFACTURER.substring(0, 1).toUpperCase(Locale.ROOT) + Build.MANUFACTURER.substring(1);
        String model = Build.MODEL;
        for (String n : NAMES) {
            String v = system.get(n);
            if (v == null || v.trim().isEmpty()) continue;
            model = v.trim();
            break;
        }
        return maker.isEmpty() || model.toLowerCase(Locale.ROOT).startsWith(maker.toLowerCase(Locale.ROOT)) ? model : maker + " " + model;
    }

    /** What its owner calls it */
    @Nullable
    private static String given(Context context) {
        try {
            return Settings.Global.getString(context.getContentResolver(), Settings.Global.DEVICE_NAME);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static String chip(Map<String, String> system) {
        String chip = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !Build.SOC_MODEL.equalsIgnoreCase(Build.UNKNOWN))
            chip = (Build.SOC_MANUFACTURER.equalsIgnoreCase(Build.UNKNOWN) ? "" : Build.SOC_MANUFACTURER + " ") + Build.SOC_MODEL;
        if (chip == null) chip = system.get("ro.soc.model");
        if (chip == null) chip = system.get("ro.board.platform");
        return chip == null || chip.isEmpty() ? Build.HARDWARE : chip;
    }

    private static String cores(Context context) {
        Map<Integer, Integer> speeds = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        int count = Runtime.getRuntime().availableProcessors();
        for (int n = 0; n < count; n++) {
            try (BufferedReader r = new BufferedReader(new java.io.FileReader("/sys/devices/system/cpu/cpu" + n + "/cpufreq/cpuinfo_max_freq"))) {
                int mhz = Integer.parseInt(r.readLine().trim()) / 1000;
                if (mhz > 0) speeds.merge(mhz, 1, Integer::sum);
            } catch (IOException | RuntimeException e) {
                // Not every phone tells
            }
        }
        List<String> kinds = new ArrayList<>();
        for (Map.Entry<Integer, Integer> s : speeds.entrySet()) kinds.add(String.format(Locale.getDefault(), "%d × %.2f GHz", s.getValue(), s.getKey() / 1000f));
        String abi = Build.SUPPORTED_ABIS.length == 0 ? "" : ", " + Build.SUPPORTED_ABIS[0];
        return kinds.isEmpty() ? count + abi : String.join(" + ", kinds) + abi;
    }

    /** In inches: that's how phones are sold everywhere. And in cm */
    @SuppressWarnings("deprecation")
    private static String screen(Context context, Display display) {
        DisplayMetrics m = new DisplayMetrics();
        display.getRealMetrics(m);
        if (m.xdpi <= 0 || m.ydpi <= 0) return "";
        double inches = Math.hypot(m.widthPixels / m.xdpi, m.heightPixels / m.ydpi);
        long best = 0;
        for (Display.Mode mode : display.getSupportedModes()) best = Math.max(best, Math.round(Math.hypot(mode.getPhysicalWidth(), mode.getPhysicalHeight()) / inches));
        return String.format(Locale.getDefault(), "%.1f″ (%.1f cm), %s", inches, inches * 2.54, context.getString(R.string.phone_ppi, best));
    }

    /** What the system says about itself, as far as apps may know */
    private static Map<String, String> system() {
        Map<String, String> all = new HashMap<>();
        Process p = null;
        try {
            p = new ProcessBuilder("getprop").redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String l; (l = r.readLine()) != null; ) {
                    int at = l.indexOf("]: [");
                    if (at > 1 && l.startsWith("[") && l.endsWith("]")) all.put(l.substring(1, at), l.substring(at + 4, l.length() - 1));
                }
            }
        } catch (IOException | RuntimeException e) {
            // Then there's what Android itself says
        } finally {
            if (p != null) p.destroy();
        }
        return all;
    }

    /** The graphics chip and its OpenGL ES: only something that draws gets to know */
    private static String[] graphics() {
        String[] none = {null, null};
        EGLDisplay d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2], count = new int[1];
        if (d == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(d, version, 0, version, 1)) return none;
        EGLConfig[] config = new EGLConfig[1];
        EGL14.eglChooseConfig(d, new int[]{EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE}, 0,
                              config, 0, 1, count, 0);
        if (count[0] == 0) return none;
        EGLContext c = EGL14.eglCreateContext(d, config[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        EGLSurface s = EGL14.eglCreatePbufferSurface(d, config[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        try {
            if (c == EGL14.EGL_NO_CONTEXT || s == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(d, s, s, c)) return none;
            String gl = GLES20.glGetString(GLES20.GL_VERSION);
            return new String[]{GLES20.glGetString(GLES20.GL_RENDERER), gl == null ? null : gl.replace("OpenGL ES ", "")};
        } finally {
            // Not eglTerminate: the display is the same one for the whole app
            EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (s != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(d, s);
            if (c != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(d, c);
        }
    }
}
