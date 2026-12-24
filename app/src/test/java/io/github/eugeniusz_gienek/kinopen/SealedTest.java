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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class SealedTest {
    private static final byte[] WHAT = "{\"sound\":-10}".getBytes(StandardCharsets.UTF_8);

    private static byte[] sealed() throws Exception {
        return Sealed.seal(WHAT, "Żółć & co".toCharArray(), 1000);
    }

    @Test
    public void opensWithTheSamePassword() throws Exception {
        byte[] file = sealed();
        assertTrue(Sealed.is(file));
        assertArrayEquals(WHAT, Sealed.open(file, "Żółć & co".toCharArray()));
        assertFalse(new String(file, StandardCharsets.ISO_8859_1).contains("sound"));
    }

    @Test
    public void staysShutOtherwise() throws Exception {
        assertThrows(Sealed.Shut.class, () -> Sealed.open(sealed(), "Zolc & co".toCharArray()));
        // Any byte that's another one, also in the part anybody can read
        for (int at : new int[]{11, 15, 30, 45, 60}) {
            byte[] file = sealed();
            file[at] ^= 1;
            assertThrows("" + at, Sealed.Shut.class, () -> Sealed.open(file, "Żółć & co".toCharArray()));
        }
    }

    @Test
    public void neverTheSameTwice() throws Exception {
        assertFalse(Arrays.equals(sealed(), sealed()));
    }

    @Test
    public void otherFiles() {
        assertFalse(Sealed.is(new byte[0]));
        assertFalse(Sealed.is(new byte[1000]));
        assertThrows(IOException.class, () -> Sealed.open(new byte[1000], new char[]{'x'}));
        // So many rounds would keep the phone busy for hours
        byte[] file = new byte[100];
        System.arraycopy("KINOPEN1".getBytes(StandardCharsets.US_ASCII), 0, file, 0, 8);
        file[8] = 0x7f;
        assertThrows(IOException.class, () -> Sealed.open(file, new char[]{'x'}));
    }
}
