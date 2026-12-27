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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LinesTest {
    private static Lines read(String... rows) {
        Lines l = Lines.read(String.join("\n", rows), 25);
        assertNotNull(l);
        return l;
    }

    /** "1000-2000 Hello" for each, a new line as | */
    private static String all(Lines l) {
        StringBuilder b = new StringBuilder();
        for (Lines.Line n : l.all) b.append(b.length() == 0 ? "" : "\n").append(n.from).append('-').append(n.to).append(' ').append(n.text.replace('\n', '|'));
        return b.toString();
    }

    /** "i:Hello", for the parts that aren't plain */
    private static String looks(Lines.Line l) {
        StringBuilder b = new StringBuilder();
        for (Lines.Run r : l.runs) {
            b.append(b.length() == 0 ? "" : " ").append(r.look.bold ? "b" : "").append(r.look.italic ? "i" : "").append(r.look.underline ? "u" : "").append(r.look.strike ? "s" : "");
            if (r.look.color != 0) b.append(String.format("#%06x", r.look.color & 0xFFFFFF));
            if (Math.abs(r.look.size - 1) > 0.01) b.append("x").append(Math.round(r.look.size * 100));
            b.append(':').append(l.text, r.from, r.to);
        }
        return b.toString();
    }

    @Test
    public void subRip() {
        Lines l = Lines.read("\uFEFF1\r\n00:00:01,000 --> 00:00:02,500\r\nHello\r\nthere\r\n\r\n2\r\n01:00:00,040 --> 01:00:01,000\r\n<i>Slanted</i>\r\n", 0);
        assertNotNull(l);
        assertEquals("1000-2500 Hello|there\n3600040-3601000 Slanted", all(l));
        assertEquals("i:Slanted", looks(l.all.get(1)));
        assertEquals(2, l.all.get(0).place);
        assertFalse(l.counted);
    }

    /** As people's files really are: no numbers, points for commas, empty lines in the middle or none in between, short ends */
    @Test
    public void subRipAsItComes() {
        Lines l = read("0:0:1.5 --> 0:0:2.50", "No numbers", "00:00:03,000 --> 00:00:04,000", "No empty line", "", "3", "00:00:05,000 --> 00:00:06,000", "An empty one", "", "in the middle", "",
                "", "4", "00:00:07,000 --> 00:00:08,000", "42", "", "5", "00:00:09,000 --> 00:00:10,000", "", "6", "00:00:11,000 --> 00:00:11,000", "No time to read it", "7",
                "00:00:12,000 --> 00:00:13,000 X1:100 X2:200", "The last");
        assertEquals("1500-2500 No numbers\n3000-4000 No empty line\n5000-6000 An empty one||in the middle\n7000-8000 42\n11000-12000 No time to read it\n12000-13000 The last", all(l));
    }

    @Test
    public void marks() {
        Lines l = read("1", "00:00:01,000 --> 00:00:02,000", "{\\an8}<b>Fat <i>and slanted</i></b> <font color=\"#ff8800\">orange</font> <font color=yellow>y</font> &amp; 1 < 2, <3, <laughs>, {smiles}");
        Lines.Line a = l.all.get(0);
        assertEquals("Fat and slanted orange y & 1 < 2, <3, <laughs>, {smiles}", a.text);
        assertEquals("b:Fat  bi:and slanted #ff8800:orange #ffff00:y", looks(a));
        assertEquals(8, a.place);
        assertTrue(Float.isNaN(a.x));
        // Closed in the wrong order, or not at all
        assertEquals("a b c", read("00:00:01,000 --> 00:00:02,000", "<i>a <b>b</i> c").all.get(0).text);
        assertEquals("Tom & Jerry’s", read("00:00:01,000 --> 00:00:02,000", "Tom &amp; Jerry&#8217;s").all.get(0).text);
    }

    @Test
    public void webVtt() {
        Lines l = read("WEBVTT - with a title", "", "STYLE", "::cue { color: lime }", "", "NOTE nobody sees this", "", "intro", "00:01.000 --> 00:02.000 line:10% align:start", "At the <c.yellow>top</c>", "",
                "NOTE", "Also", "not this", "", "00:00:03.000 --> 00:00:04.000 line:90%", "<v Anna>At the <00:00:03.500>bottom", "- second");
        assertEquals("1000-2000 At the top\n3000-4000 At the bottom|- second", all(l));
        assertEquals("#ffff00:top", looks(l.all.get(0)));
        assertEquals(7, l.all.get(0).place);
        assertEquals(0.1f, l.all.get(0).y, 0.001f);
        assertEquals(2, l.all.get(1).place);
        assertTrue(Float.isNaN(l.all.get(1).y));
    }

    @Test
    public void microDvd() {
        Lines l = read("{25}{50}{y:i}Hello|{y:b}there", "{75}{}/Until the next|one", "{100}{125}{C:$0000FF}Red");
        assertEquals("1000-2000 Hello|there\n3000-4000 Until the next|one\n4000-5000 Red", all(l));
        assertEquals("i:Hello b:there", looks(l.all.get(0)));
        assertEquals("i:Until the next", looks(l.all.get(1)));
        assertEquals("#ff0000:Red", looks(l.all.get(2)));
        assertTrue(l.counted);
        // It says how many pictures there are in a second
        l = read("{1}{1}50", "{50}{100}Hello");
        assertEquals("1000-2000 Hello", all(l));
        assertFalse(l.counted);
    }

    @Test
    public void otherOldOnes() {
        assertEquals("1000-2500 Hello|there\n3000-4525 Again", all(read("[10][25]Hello|there", "[30][] Again")));
        assertEquals("1000-2500 One\n5000-6720 Two|more", all(read("00:00:01:One", "00:00:05:Two|more")));
        assertEquals("1000-2500 One\n5000-6000 Two|more", all(read("0:00:01=One", "00:00:05,1=Two", "00:00:05,2=more", "00:00:06,1=")));
        assertEquals("1000-2500 One|two\n3000-4000 Three", all(read("[INFORMATION]", "[TITLE]", "[END INFORMATION]", "00:00:01.00,00:00:02.50", "One[br]two", "", "00:00:03.00,00:00:04.00", "Three")));
        assertEquals("1000-2000 Hello|there\n3000-4525 Again", all(read("<SAMI><BODY>", "<SYNC Start=1000><P Class=KRCC>Hello<br>there", "<SYNC Start=2000><P Class=KRCC>&nbsp;", "<SYNC Start=3000><P>Again", "</BODY></SAMI>")));
    }

    private static final String[] HEAD = {"[Script Info]", "PlayResX: 1000", "PlayResY: 500", "", "[V4+ Styles]",
            "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding",
            "Style: Main,Arial,40,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,-1,0,0,0,100,100,0,0,1,2,2,2,10,10,10,1",
            "Style: Sign,Arial,20,&H000080FF,&H000000FF,&H00000000,&H00000000,0,-1,0,0,100,100,0,0,1,2,2,8,10,10,10,1", "", "[Events]",
            "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text"};

    private static Lines ass(String... events) {
        String[] all = java.util.Arrays.copyOf(HEAD, HEAD.length + events.length);
        System.arraycopy(events, 0, all, HEAD.length, events.length);
        return read(all);
    }

    @Test
    public void advancedSubStation() {
        Lines l = ass("Comment: 0,0:00:00.00,0:00:09.00,Main,,0,0,0,,Not this", "Dialogue: 0,0:00:01.00,0:00:02.50,Main,,0,0,0,,Hello, {\\i1}you{\\i0}{a comment}\\Nthere, and more of it",
                "Dialogue: 0,0:00:01.00,0:00:02.00,Sign,,0,0,0,,{\\pos(250,100)}Exit", "Dialogue: 1,0:00:01.00,0:00:02.00,Sign,,0,0,0,,{\\pos(250,100)}Exit",
                "Dialogue: 0,0:00:03.00,0:00:04.00,Main,,0,0,0,,{\\an8\\c&H0000FF&\\fs80}Big{\\r} and usual", "Dialogue: 0,0:00:03.00,0:00:04.00,Sign,,0,0,0,,{\\p1}m 0 0 l 100 0 100 100{\\p0}");
        // Bold is what the usual one has. That's no reason to lose it, but its color and its size are nothing special
        assertEquals("1000-2500 Hello, you|there, and more of it\n1000-2000 Exit\n3000-4000 Big and usual", all(l));
        assertEquals("b:Hello,  bi:you b:\nthere, and more of it", looks(l.all.get(0)));
        assertEquals("i#ff8000x50:Exit", looks(l.all.get(1)));
        assertEquals(0.25f, l.all.get(1).x, 0.001f);
        assertEquals(0.2f, l.all.get(1).y, 0.001f);
        assertEquals(8, l.all.get(1).place);
        assertEquals("b#ff0000x200:Big b: and usual", looks(l.all.get(2)));
        assertEquals(8, l.all.get(2).place);
    }

    /** As it comes out of a video: the beginning, and one line after the other with times of its own */
    @Test
    public void insideOfAVideo() {
        Ass a = Ass.inside("Format: Start, End, ReadOrder, Layer, Style, Name, MarginL, MarginR, MarginV, Effect, Text", String.join("\r\n", HEAD));
        Lines.Line l = a.line("Dialogue: 0:00:00:00,0:00:02:50,7,0,Main,,0,0,0,,Hello, {\\i1}you", true);
        assertNotNull(l);
        assertEquals("0-2500 Hello, you", l.from + "-" + l.to + " " + l.text);
        assertNull(a.line("Something else", true));
    }

    @Test
    public void whatIsThereWhen() {
        Lines l = read("00:00:01,000 --> 00:00:09,000", "Long", "", "00:00:02,000 --> 00:00:03,000", "Short", "", "00:00:20,000 --> 00:00:21,000", "Late");
        assertEquals(0, l.at(999).size());
        assertEquals("Long", l.at(1000).get(0).text);
        assertEquals(2, l.at(2500).size());
        assertEquals("Long", l.at(2500).get(0).text);
        assertEquals(1, l.at(3000).size());
        assertEquals(0, l.at(9000).size());
        assertEquals(1000, l.next(0));
        assertEquals(2000, l.next(1000));
        assertEquals(3000, l.next(2000));
        assertEquals(9000, l.next(3000));
        assertEquals(20000, l.next(9000));
        assertEquals(21000, l.next(20500));
        assertEquals(-1, l.next(21000));
    }

    @Test
    public void somethingElse() {
        assertNull(Lines.read("", 25));
        assertNull(Lines.read("Just a text\nabout this film, from 2019: 12:30\n[1] a note", 25));
        assertNull(Lines.read("[Script Info]\n[Events]\n", 25));
        assertNull(Lines.read("1\n00:00:01,000 --> 00:00:02,000\n\n", 25));
        StringBuilder b = new StringBuilder();
        for (int n = 0; n < 50_000; n++) b.append((char) (n * 7919 % 65536));
        Lines.read(b.toString(), 25);
    }
}
