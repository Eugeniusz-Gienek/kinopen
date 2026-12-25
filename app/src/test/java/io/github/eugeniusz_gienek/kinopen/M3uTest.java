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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class M3uTest {
    private static M3u read(String s) {
        return M3u.read(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    @Test
    public void readsWhatOthersWrite() {
        M3u m = read("\uFEFF#EXTM3U\r\n#PLAYLIST:For the kitchen\r\n#EXTINF:215,TARJA - Jingle Bells\r\nTARJA - Jingle Bells.mkv\r\n\r\n"
                     + "#EXTINF:-1 tvg-name=\"a, b\" group-title=\"x\",Żółć, live\r\n../Metal/b.mp4\r\nplain.mp3");
        assertEquals("For the kitchen", m.name);
        assertFalse(m.stream);
        assertEquals(3, m.lines.size());
        assertEquals("TARJA - Jingle Bells", m.lines.get(0).title);
        assertEquals(215_000, m.lines.get(0).ms);
        assertEquals("Żółć, live", m.lines.get(1).title);
        assertEquals(0, m.lines.get(1).ms);
        assertEquals("../Metal/b.mp4", m.lines.get(1).path);
        assertNull(m.lines.get(2).title);
    }

    /** Written on a Windows computer of long ago, without a word about its characters */
    @Test
    public void readsOldOnes() {
        byte[] b = "Żółć.mp3\nb.mp3".getBytes(Charset.forName("windows-1250"));
        assertEquals("Żółć.mp3", M3u.read(b, M3u.old("pl")).lines.get(0).path);
        assertEquals("Їжак.mp3", M3u.read("Їжак.mp3".getBytes(Charset.forName("windows-1251")), M3u.old("uk")).lines.get(0).path);
        assertEquals("ä.mp3", M3u.read("ä.mp3".getBytes(StandardCharsets.UTF_16), M3u.old("de")).lines.get(0).path);
    }

    @Test
    public void knowsAStreamFromAList() {
        assertTrue(read("#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:9.9,\npiece1.ts").stream);
    }

    @Test
    public void comesBackAsItWas() {
        List<M3u.Line> all = Arrays.asList(new M3u.Line("/media/#1.mkv", "One\nmore", 61_000, "content://x/file/1/a?top=1"), new M3u.Line("#2.mkv", null, 0, null));
        M3u m = M3u.read(M3u.write("Mix, №1", all), StandardCharsets.ISO_8859_1);
        assertEquals("Mix, №1", m.name);
        assertEquals("One more", m.lines.get(0).title);
        assertEquals(61_000, m.lines.get(0).ms);
        assertEquals("content://x/file/1/a?top=1", m.lines.get(0).own);
        assertEquals("/media/#1.mkv", m.lines.get(0).path);
        assertEquals("./#2.mkv", m.lines.get(1).path);
        assertNull(m.lines.get(1).own);
    }

    @Test
    public void findsTheWay() {
        List<String> in = Arrays.asList("media", "Lists");
        assertEquals("[media, Lists, a.mkv]", String.valueOf(M3u.way(in, "a.mkv")));
        assertEquals("[media, Wideo, a.mkv]", String.valueOf(M3u.way(in, "../Wideo/./a.mkv")));
        assertEquals("[x, a.mkv]", String.valueOf(M3u.way(in, "/x//a.mkv")));
        assertNull(M3u.way(in, "../../../a.mkv"));
        assertNull(M3u.way(Collections.emptyList(), "/"));
        assertEquals("../Metal/a b.mkv", M3u.slashes("..\\Metal\\a b.mkv"));
        // That's a part of the name
        assertEquals("odd/a\\b.mkv", M3u.slashes("odd/a\\b.mkv"));
    }

    @Test
    public void tellsAddressesAndCodesFromNames() {
        assertTrue(M3u.isAddress("http://radio.example/a.mp3"));
        assertTrue(M3u.isAddress("smb://nas/Videos/a.mkv"));
        assertFalse(M3u.isAddress("C:\\Music\\a.mp3"));
        assertFalse(M3u.isAddress("a://b.mkv"));
        assertFalse(M3u.isAddress("What is this://.mkv"));
        assertTrue(M3u.isEncoded("Song%20one.mkv"));
        assertFalse(M3u.isEncoded("100% pure.mkv"));
        assertFalse(M3u.isEncoded("50%20 it's.mp4"));
        assertFalse(M3u.isEncoded("a%zz%20.mkv"));
        assertFalse(M3u.isEncoded("a.mkv"));
    }
}
