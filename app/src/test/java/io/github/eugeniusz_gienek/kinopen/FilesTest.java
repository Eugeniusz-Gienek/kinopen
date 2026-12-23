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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import androidx.media3.common.C;

import org.junit.Test;

public class FilesTest {
    /** The start of a real one, as ffmpeg 6.1 wrote it for 24 bits: it says 32 */
    private static final String STSD = "00000000000000010000005c6970636d000000000000000100000000000000000002001000000000bb800000"
            + "0000001663686e6c0000000001020000000000000000" + "0000000e70636d43000000000120" + "000000146274727400000000002328000023" + "2800";

    private static byte[] bytes(String hex) {
        byte[] b = new byte[hex.length() / 2];
        for (int n = 0; n < b.length; n++) b[n] = (byte) Integer.parseInt(hex.substring(2 * n, 2 * n + 2), 16);
        return b;
    }

    @Test
    public void bitsThatFitTheBitRate() {
        byte[] b = new byte[200], stsd = bytes(STSD);
        System.arraycopy(stsd, 0, b, 8, stsd.length);
        Files.repairPcm(b, 8, stsd.length);
        assertArrayEquals(bytes(STSD.replace("0120", "0118")), java.util.Arrays.copyOfRange(b, 8, 8 + stsd.length));
    }

    @Test
    public void leavesOthersAlone() {
        for (String s : new String[]{STSD.replace("6970636d", "6d703461"), STSD.replace("62747274", "66726565"),
                STSD.replace("bb800000", "00000000"), STSD.substring(0, 120), "00", STSD.replace("0000005c", "7fffffff")}) {
            byte[] b = bytes(s);
            Files.repairPcm(b, 0, b.length);
            if (!s.contains("7fffffff")) assertArrayEquals(bytes(s), b);
        }
    }

    @Test
    public void lengthWithoutOverlongSubtitles() {
        assertEquals(345_969_000, Files.trueLength(690_589_000, 345_969_000));
        assertEquals(C.TIME_UNSET, Files.trueLength(346_500_000, 345_969_000));
        assertEquals(C.TIME_UNSET, Files.trueLength(C.TIME_UNSET, 345_969_000));
        assertEquals(C.TIME_UNSET, Files.trueLength(690_589_000, C.TIME_UNSET));
    }
}
