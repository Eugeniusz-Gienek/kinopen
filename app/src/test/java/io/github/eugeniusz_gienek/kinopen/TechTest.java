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
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class TechTest {
    @Test
    public void ratesAsTheyAreMeant() {
        assertEquals("50", Tech.rate(50.003f));
        assertEquals("23.976", Tech.rate(23.976f));
        assertEquals("24", Tech.rate(24.002f));
        assertEquals("29.97", Tech.rate(29.9698f));
        assertEquals("59.94", Tech.rate(59.94f));
        assertEquals("17.5", Tech.rate(17.4988f));
    }

    @Test
    public void whatHardwareOftenRefuses() {
        assertEquals(" 4:4:4", Tech.special("video/avc", "avc1.F40034", 8));
        assertEquals(" 4:2:2 10 bit", Tech.special("video/avc", "avc1.7A001F", 10));
        assertEquals(" 10 bit", Tech.special("video/avc", "avc1.6E001F", 0));
        assertEquals("", Tech.special("video/avc", "avc1.640033", 8));
        assertEquals(" 10 bit", Tech.special("video/hevc", "hvc1.2.4.L153", 10));
        assertEquals("", Tech.special("video/avc", null, 0));
    }

    @Test
    public void marksWhatIs4K() {
        for (String p : new String[]{"3840×2160 · 50 fps · H.264", "3840×1600 · AV1", "4096×2160", "2160×3840 · HEVC", "2880×2160", "3832×2152"}) assertEquals(p, "4K", Tech.mark(p));
        for (String p : new String[]{"1920×1080 · H.264", "2560×1440", "3440×1440", "1280×536 · 25 fps", "H.264", ""}) assertNull(p, Tech.mark(p));
        assertEquals("8K", Tech.mark("7680×4320 · 60 fps"));
        assertEquals("4K HDR", Tech.mark("3840×2160 · 50 fps · HEVC 10 bit · HDR10"));
        assertEquals("4K HDR", Tech.mark("3840×2160 · Dolby Vision 10 bit"));
        assertEquals("HDR", Tech.mark("1920×1080 · 25 fps · HEVC 10 bit · HLG"));
    }
}
