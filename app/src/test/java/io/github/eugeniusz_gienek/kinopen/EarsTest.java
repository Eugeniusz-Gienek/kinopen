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

import android.media.AudioDeviceInfo;

import org.junit.Test;

public class EarsTest {
    @Test
    public void whatItComesOutOf() {
        assertEquals(Ears.Kind.SPEAKER, Ears.kind(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER));
        assertEquals(Ears.Kind.SPEAKER, Ears.kind(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE));
        assertEquals(Ears.Kind.SPEAKER, Ears.kind(AudioDeviceInfo.TYPE_UNKNOWN));
        assertEquals(Ears.Kind.CABLE, Ears.kind(AudioDeviceInfo.TYPE_WIRED_HEADPHONES));
        assertEquals(Ears.Kind.CABLE, Ears.kind(AudioDeviceInfo.TYPE_WIRED_HEADSET));
        assertEquals(Ears.Kind.CABLE, Ears.kind(AudioDeviceInfo.TYPE_USB_HEADSET));
        assertEquals(Ears.Kind.BLUETOOTH, Ears.kind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP));
        assertEquals(Ears.Kind.BLUETOOTH, Ears.kind(AudioDeviceInfo.TYPE_BLE_HEADSET));
        assertEquals(Ears.Kind.BLUETOOTH, Ears.kind(AudioDeviceInfo.TYPE_HEARING_AID));
        assertEquals(Ears.Kind.SCREEN, Ears.kind(AudioDeviceInfo.TYPE_HDMI));
    }

    /** The one for sound delays stays the same, whether the address is known or not */
    @Test
    public void anAddressIsNoOtherDevice() {
        assertEquals(new SoundDelay.Output("WH-1000XM4", AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).key(),
                     new SoundDelay.Output("WH-1000XM4", AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "00:11:22:33:44:55").key());
    }
}
