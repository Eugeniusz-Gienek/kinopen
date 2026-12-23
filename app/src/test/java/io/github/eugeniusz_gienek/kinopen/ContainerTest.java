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

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;

/** Small files made with ffmpeg, whole and damaged */
public class ContainerTest {
    private static byte[] file(String name) throws IOException {
        try (InputStream in = ContainerTest.class.getResourceAsStream("/" + name)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) all.write(b, 0, n);
            return all.toByteArray();
        }
    }

    private static String read(byte[] b) {
        List<String> lines = Container.describe(new Container.Source() {
            @Override
            public long size() {
                return b.length;
            }

            @Override
            public int read(long at, byte[] into, int offset, int length) {
                if (at >= b.length) return -1;
                int n = (int) Math.min(length, b.length - at);
                System.arraycopy(b, (int) at, into, offset, n);
                return n;
            }
        });
        return String.join("\n", lines);
    }

    private static void has(String all, String... parts) {
        for (String p : parts) assertTrue("\"" + p + "\" isn't in:\n" + all, all.contains(p));
    }

    @Test
    public void mp4() throws IOException {
        String s = read(file("h264-aac.mp4"));
        has(s, "MP4/MOV", "video, avc1, 320x136", "(25.000 fps)", "sound, mp4a", "44100 Hz");
        assertTrue(s, !s.contains("PROBLEM"));
    }

    @Test
    public void matroska() throws IOException {
        String s = read(file("h264-dts.mkv"));
        has(s, "Matroska (MKV)", "V_MPEG4/ISO/AVC, 320x136", "A_DTS");
        assertTrue(s, !s.contains("PROBLEM"));
    }

    @Test
    public void avi() throws IOException {
        has(read(file("xvid-mp3.avi")), "AVI", "video, XVID, 320x136", "format 0x0055");
    }

    @Test
    public void transportStream() throws IOException {
        has(read(file("h264-ac3.ts")), "MPEG transport stream", "video, H.264", "sound, AC-3");
    }

    @Test
    public void cutShort() throws IOException {
        for (String name : new String[]{"h264-aac.mp4", "h264-dts.mkv", "xvid-mp3.avi"}) {
            byte[] whole = file(name);
            has(read(Arrays.copyOf(whole, whole.length * 2 / 3)), "PROBLEM: cut short");
        }
    }

    @Test
    public void nonsenseDoesntBreakIt() throws IOException {
        assertEquals("Size: 0 bytes\nPROBLEM: the file is nearly empty", read(new byte[0]));
        has(read("Hello, this is no video at all".getBytes("UTF-8")), "not recognised");
        // Every file, damaged in many places: whatever it says, it has to come back and say something
        for (String name : new String[]{"h264-aac.mp4", "h264-dts.mkv", "xvid-mp3.avi", "h264-ac3.ts"}) {
            java.util.Random r = new java.util.Random(7);
            for (int n = 0; n < 300; n++) {
                byte[] b = file(name);
                for (int k = 0; k < 12; k++) b[r.nextInt(Math.min(b.length, 2000))] = (byte) r.nextInt(256);
                has(read(b), "Size: ");
            }
        }
    }
}
