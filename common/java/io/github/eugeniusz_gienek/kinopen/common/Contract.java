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
import android.util.Base64;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** What Kinopen and its add-on for network videos agree on. Both are built with it */
public final class Contract {
    public static final String ADDON = "io.github.eugeniusz_gienek.kinopen.network", KINOPEN = "io.github.eugeniusz_gienek.kinopen";
    /** The add-on's pages: its list of servers, and the form for one (without the extra: a new one) */
    public static final String START = ADDON + ".StartActivity", FORM = ADDON + ".ServerActivity", SERVER = "server";
    /** Kinopen's player */
    public static final String PLAYER = KINOPEN + ".PlayerActivity";

    /** Calls for a backup: all servers with everything that's known of them, and back again. The answer to that is how many */
    public static final String GIVE_ALL = "give_all", TAKE_ALL = "take_all", ALL = "all", COUNT = "count";
    /** Another call: the language Kinopen speaks, or nothing for the phone's */
    public static final String SPEAK = "speak";
    /** Only for apps with the same signature */
    public static final String PERMISSION = KINOPEN + ".NETWORK";

    private static final String AUTHORITY = ADDON, SERVERS = "servers", FOLDER = "folder", FILE = "file", TOP = "top", LINK = "=";
    private static final int BASE64 = Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING;

    /** Columns of the servers, and of what's in a folder. The time is in seconds */
    public static final String ID = "id", NAME = "name", ABOUT = "about", IS_FOLDER = "folder", SIZE = "size", CHANGED = "changed";
    /** With what's in a folder: why there's nothing, in words. And whether the connection is one that may cost money */
    public static final String PROBLEM = "problem", METERED = "metered";
    /**
     * Also with it: where this folder is, from the top of the server ("/srv/videos"), and what the top is called. Not there
     * if one can't go any further up than where the server starts
     */
    public static final String PLACE = "place", TOP_NAME = "top_name";
    /**
     * Also with it: the same for the same server and user, however often somebody adds and removes them, and nothing one could
     * read them from. For what's kept about a video
     */
    public static final String ORIGIN = "origin";
    /** To change with an update of the server: the place where it starts */
    public static final String STARTS = "starts";

    private Contract() { }

    public static Uri servers() {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(SERVERS).build();
    }

    /** Where one gets to on this server without going into any folder */
    public static Uri server(String id) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(FOLDER).appendPath(id).build();
    }

    /** By its place, so it stays the same wherever the server starts */
    public static Uri at(Uri server, String place, boolean isFolder) {
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(isFolder ? FOLDER : FILE).appendPath(id(server));
        for (String s : place.split("/")) if (!s.isEmpty()) b.appendPath(s);
        return b.appendQueryParameter(TOP, "1").build();
    }

    /** Place: that of the folder, or null if there's none */
    public static Uri inside(Uri folder, @Nullable String place, String name, boolean isFolder) {
        if (place != null) return at(folder, place + "/" + name, isFolder);
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(isFolder ? FOLDER : FILE);
        for (String s : folder.getPathSegments().subList(1, folder.getPathSegments().size())) b.appendPath(s);
        return b.appendPath(name).build();
    }

    /** As a line in a playlist on a server has it: from the playlist's folder, or from the top. Null: it leads to nowhere */
    @Nullable
    public static Uri near(Uri file, String path) {
        boolean top = isFromTop(file);
        // Where the top is can only be told if the playlist itself is by its place
        if (path.startsWith("/") && !top) return null;
        List<String> way = new ArrayList<>(file.getPathSegments().subList(2, path.startsWith("/") ? 2 : file.getPathSegments().size() - 1));
        for (String s : path.split("/")) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (!s.equals("..")) way.add(s);
            else if (way.isEmpty()) return null;
            else way.remove(way.size() - 1);
        }
        if (way.isEmpty()) return null;
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(FILE).appendPath(id(file));
        for (String s : way) b.appendPath(s);
        return (top ? b.appendQueryParameter(TOP, "1") : b).build();
    }

    /** The folder a file is in */
    @Nullable
    public static Uri folderOf(Uri file) {
        List<String> all = file.getPathSegments();
        if (!isFile(file) || isLink(file)) return null;
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(FOLDER);
        for (String s : all.subList(1, all.size() - 1)) b.appendPath(s);
        return (isFromTop(file) ? b.appendQueryParameter(TOP, "1") : b).build();
    }

    /** Where a file is on its server */
    public static String path(Uri file) {
        List<String> all = file.getPathSegments();
        return (isFromTop(file) ? "/" : "") + String.join("/", all.subList(Math.min(2, all.size()), all.size()));
    }

    /** The folder this one is in, or null at the top */
    @Nullable
    public static Uri above(Uri folder, @Nullable String place) {
        if (place != null) return place.equals("/") ? null : at(folder, place.substring(0, place.lastIndexOf('/')), true);
        int n = folder.getPathSegments().size();
        if (n < 3) return null;
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY);
        for (String s : folder.getPathSegments().subList(0, n - 1)) b.appendPath(s);
        return b.build();
    }

    /** Of a server, or of anything on it */
    public static String id(Uri uri) {
        return uri.getPathSegments().get(1);
    }

    /** Whether it's by its place, and not from where the server starts */
    public static boolean isFromTop(Uri uri) {
        return uri.getQueryParameter(TOP) != null;
    }

    public static boolean isServer(Uri uri) {
        return isFolder(uri) && uri.getPathSegments().size() == 2 && !isFromTop(uri);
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

    /** A video that isn't on any of the servers, but has an address of its own ("http://127.0.0.1:1234/video.mkv") */
    public static Uri link(String address, String name) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(FILE)
                .appendPath(LINK + Base64.encodeToString(address.getBytes(StandardCharsets.UTF_8), BASE64)).appendPath(name).build();
    }

    public static boolean isLink(Uri uri) {
        return isFile(uri) && id(uri).startsWith(LINK);
    }

    /** Empty if somebody has made up one that isn't right */
    public static String address(Uri link) {
        try {
            return new String(Base64.decode(id(link).substring(LINK.length()), BASE64), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    public static boolean isOurs(Uri uri) {
        return uri != null && "content".equals(uri.getScheme()) && AUTHORITY.equals(uri.getAuthority());
    }
}
