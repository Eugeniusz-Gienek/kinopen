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
package io.github.eugeniusz_gienek.kinopen.common;

import android.net.Uri;

/** What Kinopen and its add-on for network videos agree on. Both are built with it */
public final class Contract {
    public static final String ADDON = "io.github.eugeniusz_gienek.kinopen.network", KINOPEN = "io.github.eugeniusz_gienek.kinopen";
    /** The add-on's pages: its list of servers, and the form for one (without the extra: a new one) */
    public static final String START = ADDON + ".StartActivity", FORM = ADDON + ".ServerActivity", SERVER = "server";

    private static final String AUTHORITY = ADDON, SERVERS = "servers", FOLDER = "folder", FILE = "file";

    /** Columns of the servers, and of what's in a folder. The time is in seconds */
    public static final String ID = "id", NAME = "name", ABOUT = "about", IS_FOLDER = "folder", SIZE = "size", CHANGED = "changed";
    /** With what's in a folder: why there's nothing, in words. And whether the connection is one that may cost money */
    public static final String PROBLEM = "problem", METERED = "metered";

    private Contract() { }

    public static Uri servers() {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(SERVERS).build();
    }

    /** Where one gets to on this server without going into any folder */
    public static Uri server(String id) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(FOLDER).appendPath(id).build();
    }

    public static Uri inside(Uri folder, String name, boolean isFolder) {
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(isFolder ? FOLDER : FILE);
        for (String s : folder.getPathSegments().subList(1, folder.getPathSegments().size())) b.appendPath(s);
        return b.appendPath(name).build();
    }

    public static boolean isServers(Uri uri) {
        return isOurs(uri) && uri.getPathSegments().size() == 1 && uri.getPathSegments().get(0).equals(SERVERS);
    }

    public static boolean isFolder(Uri uri) {
        return isOurs(uri) && uri.getPathSegments().size() > 1 && uri.getPathSegments().get(0).equals(FOLDER);
    }

    public static boolean isFile(Uri uri) {
        return isOurs(uri) && uri.getPathSegments().size() > 2 && uri.getPathSegments().get(0).equals(FILE);
    }

    public static boolean isOurs(Uri uri) {
        return uri != null && "content".equals(uri.getScheme()) && AUTHORITY.equals(uri.getAuthority());
    }
}
