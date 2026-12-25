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

import org.junit.Test;

public class LetterTest {
    /** Folders begin with a slash here */
    private static String of(String... names) {
        return Letter.of(names.length, n -> names[n].replace("/", ""), n -> names[n].startsWith("/")).toString();
    }

    @Test
    public void eachOnceAndWhereItBegins() {
        assertEquals("[#0, A2, B4]", of("(live) x", "2 fast", "a", "Abc", "b"));
        assertEquals("[]", of());
    }

    @Test
    public void foldersHaveTheirOwn() {
        assertEquals("[/A0, /Z1, A2, Z3]", of("/album", "/Zoo", "abc", "z"));
        // Nothing to tell apart
        assertEquals("[A0, Z1]", of("/album", "/Zoo"));
    }

    @Test
    public void lettersWithSomethingOnThem() {
        assertEquals("L", Letter.first("Łzy"));
        assertEquals("Z", Letter.first("  żółć"));
        assertEquals("O", Letter.first("Øystein"));
        // Another letter, and not one with something on it
        assertEquals("Й", Letter.first("йорк"));
        assertEquals("Ї", Letter.first("їжак"));
        assertEquals("#", Letter.first("…"));
        assertEquals("#", Letter.first(""));
    }
}
