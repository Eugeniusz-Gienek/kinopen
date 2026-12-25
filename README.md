[![Build](https://github.com/Eugeniusz-Gienek/kinopen/actions/workflows/build.yml/badge.svg)](https://github.com/Eugeniusz-Gienek/kinopen/actions/workflows/build.yml)
# [WIP] Kinopen – open 4K video player

A video player for Android that shows 4K videos in real 4K.

> **Work in progress.** It plays videos already, but things still change from day to day, some parts are missing and there's no release yet.

Some phones have a 4K screen but run it in a lower mode to save power, and most players never ask for the full one. Your 4K video gets shrunk on the way to the screen and you'd never know. Kinopen asks for it when a video has more detail than the normal mode can show, and goes back afterwards.

## What it does

- **Real 4K** on phones that have the mode, with a button to switch it off and on while the video plays, so you can compare. And a test picture that shows what 4K makes of the finest lines on your screen
- **Every video as big as the screen lets it be**, whatever its resolution. Two fingers fill the screen completely, and once more zoom in as far as you like
- **Cuts off black bars** that are a part of the video itself, as many music videos and films have them. A logo over the whole screen at the start doesn't confuse it, and clips in which the bars come and go stay as they are. Two fingers or the button bring the bars back, which it remembers for that video, and there's a switch in the settings
- **Tells you what's going on**: hardware or software decoder, the real screen mode, the picture's size, skipped frames. Plus a list of what your phone can decode
- **Shows what a video is before you play it**: resolution, frame rate, codec, sound, and if your phone's hardware takes it. The file browser reads a folder only when you open it, there's no library that's always out of date. If you do want one with all your videos, start the search for it and choose the folders
- **Hardware decoders first**, software only when there's no other way. Kinopen brings some of its own (FFmpeg) for what the phone doesn't take: DTS, AC-3 and TrueHD sound, H.264 in 4:4:4 or 10 bits, old formats
- **Sound delay per Bluetooth device** (or one for all of them), never per video. Plus one for the 4K mode, where the screen itself takes a little longer
- **Pictures on time**: where the phone tells when a picture really was on the screen, late ones are sent earlier
- **Plays from your own server or network drive** (SFTP, SMB, NFS, WebDAV) with a small add-on, see below
- **Watches the temperature**: shown next to the buttons, or all the time if you pin it, with a hint when the phone gets warm and an alert when it gets too hot. From how many degrees on is up to you
- **Playlists**: create one and tick the videos for it, in the phone's folders, in the library and on servers. Or long-press a video or a whole folder anywhere and add it. Reorder them with one finger, swipe one away, take that back. M3U files open from the phone and from servers, and yours can be saved as such. If there's music in a playlist it plays, too, with its cover, or you switch that off
- **A queue**: "Play all" for a folder, or a long press on a video for "Play next" and "Add to the queue". You can put it in another order while it plays, shuffle it and save it. It waits where you left it, and tapping a single video never replaces it
- **Everything one tap away**: a row at the bottom of every page, with what you need most next to the thumb
- **Letters next to long lists**, so you get from A to Z with one finger. And it can ask before it plays something, if you often hit the wrong video
- Double tap to jump, hold for double speed, drag down for a small window
- Turns with the phone if you want it to, or with a button
- **Speaks 37 languages**, and not necessarily the phone's: you can choose another one in the settings. Something sounds odd in yours? Corrections are welcome
- **Settings in a file** for the next phone, with your servers if you have the add-on. Encrypted with a password you choose (AES-256-GCM, PBKDF2)
- Says it when a part of a video can't be played, with a report you can copy

It has no internet permission, no ads and no accounts. It asks to see your videos only for its own file browser, and you can use the phone's instead. See [PRIVACY.md](PRIVACY.md).

## Videos on the network

Kinopen can't go online, and that stays like this. If you want to play videos from a server, install the add-on **Kinopen Network** next to it. It has the internet permission, goes only to the servers you add and to videos you open from other apps, and gives what's on them to Kinopen and to no other app.

- **SFTP**: any computer with SSH, with a password, a key file or neither. It shows you the server's fingerprint the first time and refuses any other one from then on
- **SMB**: Windows shares, Samba, most network drives
- **NFS**: version 4, and 3 for older servers. NFS has no passwords: the server decides by the address. On Linux the export needs the option `insecure`, because apps on a phone can't use the ports a server expects by default
- **WebDAV**: Nextcloud, rclone and others
- **From other apps**: with the add-on, Kinopen is also there under "Open with" when a file manager shows a video that's on one of its own servers

Previews are pictures that are next to the videos already, with the names Kodi gives them (`Song-thumb.jpg`, `Song-poster.jpg`, `folder.jpg`), or what was on the screen when you played a video. If there's an `.nfo` file next to a video, you also see its title. The server never has to make pictures itself. Kinopen keeps all of that, together with the details of the videos, so it asks for it only once. When you come back to a folder it looks for new and changed files by itself. You choose how much space that may take.

If a folder has videos without a preview, a line above the list says how many. Tap it, and Kinopen takes a picture out of each of them, one after the other, and waits while you watch something. A long press on a video does it for just that one.

Passwords and keys are encrypted with a key that stays in the phone's own safe (Android Keystore). It reads ahead, and gets over a Wi-Fi that's gone for a moment.

Both have to come from the same place, because Android only lets them talk to each other when they have the same signature. The add-on needs Android 8 or newer.

## Building

`./gradlew assembleDebug`, or open the folder in Android Studio. `app` is Kinopen, `network` is the add-on, and `common` is what both have.

That's without Kinopen's own decoders and without NFS. `native/build.sh` and `network/native/build.sh` build them first (Linux, need the Android NDK), and the apps take them along.

## Licence

[Apache License 2.0](LICENSE.txt). The software decoders contain parts of FFmpeg under the [LGPL 2.1 or later](native/LICENSE-FFmpeg.txt). NFS in the add-on is [libnfs](https://github.com/sahlberg/libnfs), also under the [LGPL 2.1 or later](network/native/LICENSE-libnfs.txt). What else the add-on uses is listed [here](network/src/main/res/raw/licences.txt)
