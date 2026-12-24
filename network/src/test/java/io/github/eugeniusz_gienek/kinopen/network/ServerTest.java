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
package io.github.eugeniusz_gienek.kinopen.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

public class ServerTest {
    private static String typed(String kind, String address) {
        Server s = new Server();
        s.kind = kind;
        s.typed(address);
        return s.user + "|" + s.address + "|" + s.port + "|" + s.folder;
    }

    @Test
    public void addressesFromAllKindsOfPlaces() {
        assertEquals("|nas|0|", typed(Server.SFTP, " nas "));
        assertEquals("me|nas|2222|/srv/my videos", typed(Server.SFTP, "sftp://me@nas:2222/srv//my videos/"));
        assertEquals("me|nas|0|", typed(Server.SFTP, "me@nas"));
        // A password in it doesn't get any further
        assertEquals("me|nas|0|", typed(Server.SFTP, "sftp://me:secret@nas"));
        assertEquals("|nas|0|Videos/Clips", typed(Server.SMB, "\\\\nas\\Videos\\Clips"));
        assertEquals("|192.168.0.10|0|Videos", typed(Server.SMB, "smb://192.168.0.10/Videos"));
        assertEquals("|nas|1445|", typed(Server.SMB, "nas:1445"));
        assertEquals("|nas|0|/srv/videos", typed(Server.NFS, "nas:/srv/videos"));
        assertEquals("|nas|2050|/srv/videos", typed(Server.NFS, "nfs://nas:2050/srv/videos"));
        assertEquals("|fe80::1|0|", typed(Server.SFTP, "fe80::1"));
        assertEquals("|fe80::1|22|/v", typed(Server.SFTP, "sftp://[fe80::1]:22/v"));
    }

    @Test
    public void theFormComesFirst() {
        Server s = new Server();
        s.user = "you";
        s.port = 22;
        s.folder = "Videos";
        s.typed("sftp://me@nas:2222/srv");
        assertEquals("sftp://you@nas:22/Videos", s.about());
    }

    @Test
    public void pathsStayInside() {
        assertEquals("Videos/a b", Server.join("Videos/", "/../a b/./"));
        assertEquals("", Server.join("", ""));
        assertEquals("Videos/Clips", Server.join("\\Videos", "Clips"));
    }

    @Test
    public void placesFromTheTop() {
        assertEquals("/srv/videos", Server.clean("/srv//clips/../videos/."));
        assertEquals("/", Server.clean("/"));
        assertEquals("/", Server.clean("/../.."));
        assertEquals("/a b/c\\d", Server.clean("a b/c\\d"));
    }

    @Test
    public void webAddresses() {
        assertEquals("https://cloud.example.com/dav", Dav.address("cloud.example.com/dav"));
        assertEquals("http://nas:8080", Dav.address(" dav://nas:8080 "));
        assertEquals("https://nas", Dav.address("davs://nas"));
        assertEquals("http://nas", Dav.address("http://nas"));
    }

    @Test
    public void oneTreeOfAllExports() {
        Set<String> all = new LinkedHashSet<>(Arrays.asList("/volume1/video", "/volume1/music", "/srv", "/srv/deep/er"));
        assertEquals(new LinkedHashSet<>(Arrays.asList("volume1", "srv")), Nfs.onTheWay(all, "/"));
        assertEquals(new LinkedHashSet<>(Arrays.asList("video", "music")), Nfs.onTheWay(all, "/volume1"));
        assertEquals(Collections.singleton("deep"), Nfs.onTheWay(all, "/srv"));
        assertTrue(Nfs.onTheWay(all, "/volume").isEmpty());
        assertNull(Nfs.export(all, "/volume1"));
        assertEquals("/srv", Nfs.export(all, "/srv/deep"));
        assertEquals("/srv/deep/er", Nfs.export(all, "/srv/deep/er/x"));
        assertEquals("/", Nfs.export(Collections.singleton("/"), "/a"));
        assertNull(Nfs.export(all, "/srv2"));
    }

    @Test
    public void userIds() {
        assertTrue(Nfs.isWho(""));
        assertTrue(Nfs.isWho("1000"));
        assertTrue(Nfs.isWho("1000:100"));
        assertFalse(Nfs.isWho("me"));
        assertEquals(1000, Nfs.number(" 1000 ", 1));
        assertEquals(-2, Nfs.number("4294967294", 1));
        assertEquals(7, Nfs.number("", 7));
    }
}
