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

import java.util.HashMap;
import java.util.Map;

public class ArtTest {
    private static Map<String, String> there(String... names) {
        Map<String, String> m = new HashMap<>();
        for (String n : names) m.put(n.toLowerCase(java.util.Locale.ROOT), n);
        return m;
    }

    @Test
    public void namesFromKodi() {
        assertEquals("Song-thumb.jpg", Art.find("Song.mkv", there("Song-poster.jpg", "Song-thumb.jpg", "Other-thumb.jpg"), 494));
        assertEquals("SONG-Poster.PNG", Art.find("Song.mkv", there("SONG-Poster.PNG"), 494));
        assertEquals("Song.tbn", Art.find("Song.mkv", there("Song.tbn"), 494));
        assertEquals("A. B. - C (4K).jpg", Art.find("A. B. - C (4K).mp4", there("A. B. - C (4K).jpg"), 494));
        assertNull(Art.find("Song.mkv", there("Song 2.jpg", "Son.jpg"), 494));
    }

    @Test
    public void oneForTheFolder() {
        assertEquals("folder.jpg", Art.find("Film.mkv", there("folder.jpg"), 1));
        // The same one hundreds of times says nothing
        assertNull(Art.find("Song.mkv", there("folder.jpg"), 494));
    }

    @Test
    public void onlyPictures() {
        assertTrue(Art.is("a.JPG"));
        assertFalse(Art.is("a.nfo"));
        assertFalse(Art.is("jpg"));
    }
}
