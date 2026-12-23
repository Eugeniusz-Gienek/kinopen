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

public class WordsTest {
    @Test
    public void times() {
        assertEquals("0:00", Words.time(-5));
        assertEquals("1:05", Words.time(65_900));
        assertEquals("1:02:03", Words.time(3_723_000));
    }

    @Test
    public void whereToGoOn() {
        assertEquals(0, Recent.worthKeeping(3000, 600_000));
        assertEquals(60_000, Recent.worthKeeping(60_000, 600_000));
        assertEquals(0, Recent.worthKeeping(595_000, 600_000));
    }
}
