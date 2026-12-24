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

import org.junit.Test;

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
}
