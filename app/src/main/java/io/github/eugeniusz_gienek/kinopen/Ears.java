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

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/** What the sound comes out of, and if that's something with Bluetooth, how much charge it has left */
final class Ears {
    enum Kind { SPEAKER, CABLE, BLUETOOTH, SCREEN }

    /** Instead of a charge in percent: it doesn't tell. Or Kinopen may not ask */
    static final int UNKNOWN = -1, MAY_NOT = -2;
    /** From here on down it's shown like the phone's temperature when that's warm, and hot */
    static final int LOW = 20, EMPTY = 10;

    static final class Reading {
        final SoundDelay.Output to;
        final Kind kind;
        final int charge;

        Reading(SoundDelay.Output to, int charge) {
            this.to = to;
            this.kind = kind(to.type);
            this.charge = charge;
        }
    }

    private Ears() { }

    static Kind kind(int type) {
        if (SoundDelay.isBluetooth(type)) return Kind.BLUETOOTH;
        switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                return Kind.BLUETOOTH;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_ACCESSORY:
            case AudioDeviceInfo.TYPE_LINE_ANALOG:
            case AudioDeviceInfo.TYPE_AUX_LINE:
                return Kind.CABLE;
            case AudioDeviceInfo.TYPE_HDMI:
            case AudioDeviceInfo.TYPE_HDMI_ARC:
            case AudioDeviceInfo.TYPE_HDMI_EARC:
            case AudioDeviceInfo.TYPE_DOCK:
            case AudioDeviceInfo.TYPE_LINE_DIGITAL:
            case AudioDeviceInfo.TYPE_IP:
            case AudioDeviceInfo.TYPE_REMOTE_SUBMIX:
                return Kind.SCREEN;
            default:
                return Kind.SPEAKER;
        }
    }

    @VisibleForTesting
    @Nullable static volatile Reading pretended;

    /** Not on the main thread: Bluetooth can take its time */
    static Reading read(Context context) {
        Reading p = pretended;
        if (p != null) return p;
        SoundDelay.Output to = SoundDelay.output(context);
        return new Reading(to, to.bluetooth ? charge(context, to) : UNKNOWN);
    }

    /** Older Androids give it to every app that has it in its list */
    static boolean allowed(Context context) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    private static int charge(Context context, SoundDelay.Output of) {
        if (!allowed(context)) return MAY_NOT;
        try {
            BluetoothManager m = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter a = m == null ? null : m.getAdapter();
            if (a == null) return UNKNOWN;
            int is = BluetoothAdapter.checkBluetoothAddress(of.address) ? charge(a.getRemoteDevice(of.address)) : UNKNOWN;
            if (is != UNKNOWN) return is;
            // Sound can have another address than the rest of it, and some phones don't tell this one. The name is the same
            for (BluetoothDevice d : a.getBondedDevices())
                if (of.name.equals(d.getName()) || Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && of.name.equals(d.getAlias())) is = Math.max(is, charge(d));
            return is;
        } catch (RuntimeException e) {
            Now.INSTANCE.later("no charge: " + e);
            return UNKNOWN;
        }
    }

    /** Android has that since 8.1, and lets apps use it, but it isn't in its documentation */
    @SuppressLint({"DiscouragedPrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi", "PrivateApi"})
    @VisibleForTesting
    static int charge(BluetoothDevice device) {
        try {
            Object is = BluetoothDevice.class.getMethod("getBatteryLevel").invoke(device);
            return is instanceof Integer && (Integer) is >= 0 && (Integer) is <= 100 ? (Integer) is : UNKNOWN;
        } catch (ReflectiveOperationException e) {
            return UNKNOWN;
        }
    }

    /** Looks right away when something is plugged in or connected, and now and then for the charge. It answers on the main thread */
    static final class Watch {
        interface Then {
            void is(Reading r);
        }

        private static final int EACH_MS = 5000;
        private final Context app;
        private final AudioManager sound;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Then then;
        private boolean on;
        /** Only the last question gets an answer */
        private int asked;
        private String said = "";

        Watch(Context context, Then then) {
            app = context.getApplicationContext();
            sound = app.getSystemService(AudioManager.class);
            this.then = then;
        }

        void start() {
            if (on) return;
            on = true;
            // It also tells what's there already, so this is the first look
            if (sound != null) sound.registerAudioDeviceCallback(news, main);
            ask();
        }

        void stop() {
            if (!on) return;
            on = false;
            asked++;
            main.removeCallbacksAndMessages(null);
            if (sound != null) sound.unregisterAudioDeviceCallback(news);
        }

        void ask() {
            if (!on) return;
            int mine = ++asked;
            main.removeCallbacks(again);
            Thread t = new Thread(() -> {
                Reading r = read(app);
                main.post(() -> {
                    if (!on || mine != asked) return;
                    String says = r.kind + (r.charge >= 0 ? ", tells its charge" : r.charge == MAY_NOT ? ", no permission for its charge" : "");
                    if (!says.equals(said)) Now.INSTANCE.note("the sound goes to " + says);
                    said = says;
                    then.is(r);
                    main.postDelayed(again, EACH_MS);
                });
            }, "ears");
            t.setDaemon(true);
            t.start();
        }

        private final Runnable again = this::ask;

        private final AudioDeviceCallback news = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                soon();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                soon();
            }

            private void soon() {
                ask();
                // The sound moves over a moment after the news
                main.postDelayed(again, 1500);
            }
        };
    }
}
