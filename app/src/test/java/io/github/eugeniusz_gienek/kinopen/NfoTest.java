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

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public class NfoTest {
    private static String title(String xml, String name) {
        return Nfo.title(xml.getBytes(StandardCharsets.UTF_8), name);
    }

    @Test
    public void aSong() {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\" ?>\n<musicvideo>\n  <title>Nowhere  &amp;\n Back</title><artist>The Făkes</artist>"
                     + "<artist>Someone</artist><album>One</album><year>1999</year><fileinfo><streamdetails><video><title>no</title></video></streamdetails></fileinfo></musicvideo>";
        assertEquals("The Făkes, Someone – Nowhere & Back (1999)", title(xml, "track01.mkv"));
        // It's all in the name already
        assertNull(title(xml, "The_Făkes, someone - NOWHERE and Back! [4K].mkv"));
    }

    @Test
    public void aFilmAndASeries() {
        assertEquals("A film", title("<movie><title>A film</title><year>0</year></movie>", "vts_01.mkv"));
        assertEquals("Long ago 1×02 – The end", title("<episodedetails><title>The end</title><showtitle>Long ago</showtitle><season>1</season><episode>2</episode></episodedetails>", "s01e02.mkv"));
    }

    @Test
    public void withAnAddressAfterIt() {
        assertEquals("A film", title("<movie><title>A film</title></movie>\nhttps://example.org/tt123", "x.mkv"));
        assertNull(title("https://example.org/tt123", "x.mkv"));
    }

    @Test
    public void otherLetters() {
        assertEquals("Żółć", Nfo.title("<?xml version=\"1.0\" encoding=\"ISO-8859-2\"?><movie><title>Żółć</title></movie>".getBytes(Charset.forName("ISO-8859-2")), "x.mkv"));
        assertEquals("Їжак", title("\uFEFF<movie><title>Їжак</title></movie>", "x.mkv"));
    }

    @Test
    public void brokenOrBad() {
        assertNull(title("", "x.mkv"));
        assertNull(title("<movie><title>A fi", "x.mkv"));
        assertNull(title("<movie><title></title></movie>", "x.mkv"));
        assertNull(title("<!DOCTYPE m [<!ENTITY a \"b\">]><movie><title>&a;</title></movie>", "x.mkv"));
        assertNull(title("<!DOCTYPE m [<!ENTITY a SYSTEM \"file:///etc/passwd\">]><movie><title>&a;</title></movie>", "x.mkv"));
    }

    @Test
    public void whichOne() {
        Map<String, String> there = new HashMap<>();
        there.put("movie.nfo", "folder");
        assertEquals("folder", Nfo.find("Film.mkv", there, 1));
        assertNull(Nfo.find("Film.mkv", there, 2));
        there.put("film.nfo", "own");
        assertEquals("own", Nfo.find("Film.mkv", there, 1));
    }
}
