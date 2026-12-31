[![Build](https://github.com/Eugeniusz-Gienek/kinopen/actions/workflows/build.yml/badge.svg)](https://github.com/Eugeniusz-Gienek/kinopen/actions/workflows/build.yml)

# Kinopen

<img src="fastlane/metadata/android/en-US/images/icon.png" width="96" align="right" alt="icon">

A video player for Android that shows 4K videos in real 4K.

[<img src=".github/badges/apk.png" alt="Download the APK" height="48" align="middle">](https://github.com/Eugeniusz-Gienek/kinopen/releases/latest)
[<img src=".github/badges/obtainium.png" alt="Get it on Obtainium" height="48" align="middle">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.eugeniusz_gienek.kinopen%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FEugeniusz-Gienek%2Fkinopen%22%2C%22author%22%3A%22Eugeniusz-Gienek%22%2C%22name%22%3A%22Kinopen%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22kinopen-%5B0-9%5D%5C%22%2C%5C%22includePrereleases%5C%22%3Afalse%7D%22%7D)
[<img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="72" align="middle">](https://eugeniusz-gienek.github.io/kinopen/fdroid/repo?fingerprint=BF1F6926E3036088CF75FCBBEE1DBF20053ACA84D9D2C954EF9311905DAA3B04)

The first button opens the newest release, tap `kinopen-….apk` there. It's for Android 7 or newer. `kinopen-network-….apk` is the [add-on](#videos-on-the-network) for videos on your server, only if you need that. With Obtainium or F-Droid you also get the updates. [More about that](#download)

My phone has a 4K screen, but it runs in a lower mode to save power, and the players I've tried never asked for more. So a 4K video got shrunk on its way to the screen and nobody told me. The one that came closest had the sound out of sync on Bluetooth headphones, with a setting for that in every single video. So here's one where both just work: it asks for the full screen when a video has more detail than the normal mode can show and goes back afterwards, and a sound delay belongs to the headphones.

No ads, no account, no tracking.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="160" alt="Start page with the videos watched last">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="160" alt="A folder with the details of the videos">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="160" alt="Choosing videos for a playlist">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="160" alt="A playlist">
</p>
<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="655" alt="The player">
</p>

## What it does

- **Real 4K** on phones that have the mode, with a button to switch it off and on while the video plays, so you can compare. And a test picture that shows what 4K makes of the finest lines on your screen
- **Every video as big as the screen lets it be**, whatever its resolution. Two fingers fill the screen completely, and once more zoom in as far as you like
- **Cuts off black bars** that are a part of the video itself, as many music videos and films have them. A logo over the whole screen at the start doesn't confuse it, and clips in which the bars come and go stay as they are. Two fingers or the button bring the bars back, which it remembers for that video, and there's a switch in the settings
- **The slider shows the sound**: a waveform instead of a plain line, so you see where a song gets loud and where it's quiet. It's made while you watch and kept for the next time. If you like the line better, there's a switch
- **Tells you what's going on**: hardware or software decoder, the real screen mode, the picture's size, skipped frames. Plus a list of what your phone can decode
- **Shows what a video is before you play it**: resolution, frame rate, codec, sound, and if your phone's hardware takes it. 4K and HDR videos have a mark on their preview. The file browser reads a folder only when you open it, there's no library that's always out of date. If you do want one with all your videos, start the search for it and choose the folders
- **Hardware decoders first**, software only when there's no other way. Kinopen brings some of its own (FFmpeg) for what the phone doesn't take: DTS, AC-3 and TrueHD sound, H.264 in 4:4:4 or 10 bits, old formats
- **Sound delay per Bluetooth device** (or one for all of them), never per video. Plus one for the 4K mode, where the screen itself takes a little longer
- **Subtitles**, the ones inside a video and files beside it, on the phone and on your servers: SRT, ASS/SSA, VTT, SMI, and the old ones, MicroDVD, MPL2, TMPlayer and SubViewer. `Film.srt`, `Film.pl.srt`, `Film_eng.srt` or a folder called `Subs`, it finds them by itself. Files from before Unicode get the right letters. Choose the size, the color, the place on the screen and the font, also one of your own. They can come earlier or later, and there's a remedy for those that drift further away from the picture all the time. Kinopen goes on as you left it: off stays off, and Polish stays Polish
- **Pictures on time**: where the phone tells when a picture really was on the screen, late ones are sent earlier
- **Plays from your own server or network drive** (SFTP, SMB, NFS, WebDAV) with a small add-on, see below
- **Shows where the sound goes**: Bluetooth, a cable, the phone's speaker or a screen, next to the temperature. With Bluetooth also how much charge the headphones have left, if they tell, and that can stay on the screen
- **The time and the battery** next to the buttons, or all the time if you tap on them. So a long movie doesn't end with an empty phone or a missed appointment
- **Watches the temperature**: shown next to the buttons, or all the time if you pin it, with a hint when the phone gets warm and an alert when it gets too hot. From how many degrees on is up to you
- **Playlists**: create one and tick the videos for it, in the phone's folders, in the library and on servers. Or long-press a video or a whole folder anywhere and add it. Reorder them with one finger, swipe one away, take that back. M3U files open from the phone and from servers, and yours can be saved as such. If there's music in a playlist it plays, too, with its cover, or you switch that off
- **A queue**: "Play all" for a folder, or a long press on a video for "Play next" and "Add to the queue". You can put it in another order while it plays, shuffle it and save it. It waits where you left it, and tapping a single video never replaces it
- **Everything one tap away**: a row at the bottom of every page, with what you need most next to the thumb
- **Wide view** for those who go by the picture: big previews, one per row in portrait, two or three in landscape. It's in the menu above each list, and in the settings
- **Letters next to long lists**, so you get from A to Z with one finger. Where the names are dates, as in a camera's folder, it's years and months instead. And it can ask before it plays something, if you often hit the wrong video
- **One frame at a time** when it's paused, forward and back, exactly and as often as you tap. Or keep the button pressed. Save the frame as a picture in the video's own size, or copy it. Frames of HDR videos get the colours they should have, not grey or dark ones
- **Share**: a video from the player or from any list, also one on a server, without saving it first. If you'd rather have it on the phone, that's one tap, too
- **Saves where you want it**: on the phone, on a memory card or in any other folder, and you see how much space is left there. For frames it asks the first time, and after that one tap is enough, unless there's no space left. Keep the camera button pressed for another place
- Double tap to jump, hold for double speed, drag down for a small window
- **Goes on when you leave**: in another app the video plays in a small window. Where there's none, or with the screen locked, it pauses or its sound goes on, as you like
- Turns with the phone if you want it to, or with a button
- **Speaks 37 languages**, and not necessarily the phone's: you can choose another one in the settings. Something sounds odd in yours? Corrections are welcome
- **Settings in a file** for the next phone, with your servers if you have the add-on. Encrypted with a password you choose (AES-256-GCM, PBKDF2)
- Says it when a part of a video can't be played, with a report you can copy

It has no internet permission. It asks to see your videos only for its own file browser, and you can use the phone's instead. Since Android 11 that covers the `.srt` files next to them, but no other subtitles: for those you allow the video's folder once, right in the player. For the charge of Bluetooth headphones it needs the one for nearby devices, and asks for it only if you tap on that. See [PRIVACY.md](PRIVACY.md).

## Videos on the network

Kinopen can't go online, and that stays like this. If you want to play videos from a server, install the add-on **Kinopen Network** next to it. It has the internet permission, goes only to the servers you add and to videos you open from other apps, and gives what's on them to Kinopen. Other apps only get a video that you share with them. The two only work together in the same version. If they ever differ, both say so and lead to the right one.

- **SFTP**: any computer with SSH, with a password, a key file or neither. It shows you the server's fingerprint the first time and refuses any other one from then on
- **SMB**: Windows shares, Samba, most network drives
- **NFS**: version 4, and 3 for older servers. NFS has no passwords: the server decides by the address. On Linux the export needs the option `insecure`, because apps on a phone can't use the ports a server expects by default
- **WebDAV**: Nextcloud, rclone and others
- **From other apps**: with the add-on, Kinopen is also there under "Open with" when a file manager shows a video that's on one of its own servers

Previews are pictures that are next to the videos already, with the names Kodi gives them (`Song-thumb.jpg`, `Song-poster.jpg`, `folder.jpg`), or what was on the screen when you played a video. If there's an `.nfo` file next to a video, you also see its title. The server never has to make pictures itself. Kinopen keeps all of that, together with the details of the videos, so it asks for it only once. When you come back to a folder it looks for new and changed files by itself. You choose how much space that may take.

If a folder has videos without a preview, a line above the list says how many. Tap it, and Kinopen takes a picture out of each of them, one after the other, and waits while you watch something. A long press on a video does it for just that one. The wide view needs sharper ones than Kinopen made before 1.1.0. If there are some of those left, the same line offers to make them again.

Passwords and keys are encrypted with a key that stays in the phone's own safe (Android Keystore). It reads ahead, and gets over a Wi-Fi that's gone for a moment.

Both have to come from the same place, because Android only lets them talk to each other when they have the same signature. The add-on needs Android 8 or newer.

## Download

The buttons are [at the top](#kinopen). APKs are attached to the [releases](https://github.com/Eugeniusz-Gienek/kinopen/releases): `kinopen` is the player (Android 7 or newer), `kinopen-network` the add-on for videos on your server (Android 8 or newer), which you only need for that. If you want updates without checking that page, [Obtainium](https://github.com/ImranR98/Obtainium) can follow the releases for you.

The Obtainium button at the top adds the player. For the add-on there's [a second one](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.eugeniusz_gienek.kinopen.network%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FEugeniusz-Gienek%2Fkinopen%22%2C%22author%22%3A%22Eugeniusz-Gienek%22%2C%22name%22%3A%22Kinopen%20Network%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22kinopen-network%5C%22%2C%5C%22includePrereleases%5C%22%3Afalse%7D%22%7D).

There's also an F-Droid repository with the same APKs (both apps), for F-Droid and the other apps that read F-Droid repos. [Open it on your phone](https://eugeniusz-gienek.github.io/kinopen/fdroid/repo?fingerprint=BF1F6926E3036088CF75FCBBEE1DBF20053ACA84D9D2C954EF9311905DAA3B04), or add it in the app under Settings → Repositories:

```
https://eugeniusz-gienek.github.io/kinopen/fdroid/repo?fingerprint=BF1F6926E3036088CF75FCBBEE1DBF20053ACA84D9D2C954EF9311905DAA3B04
```

It gets a new version a bit after the release is out, when all the tests on the emulated phone are through.

## Checking the APK

All releases of both apps are signed with the same key. To check one with [AppVerifier](https://github.com/soupslurpr/AppVerifier), copy this:

```
io.github.eugeniusz_gienek.kinopen
F9:E9:66:1A:E0:56:6A:0E:FD:7C:9A:5A:CC:37:C4:0E:32:F4:6D:ED:96:E6:30:E8:F4:6D:2B:DA:C6:ED:EE:12
```

(for the add-on it's `io.github.eugeniusz_gienek.kinopen.network` with the same digest)

Or on a computer: `apksigner verify --print-certs kinopen-*.apk` should show the SHA-256 digest `f9e9661ae0566a0efd7c9a5acc37c40e32f46ded96e630e8f46d2bdac6edee12`.

## Building

`./gradlew assembleDebug`, or open the folder in Android Studio. `app` is Kinopen, `network` is the add-on, and `common` is what both have.

That's without Kinopen's own decoders and without NFS. `native/build.sh` and `network/native/build.sh` build them first (Linux, need the Android NDK), and the apps take them along.

## Bugs and ideas

Please open an [issue](https://github.com/Eugeniusz-Gienek/kinopen/issues). If a video doesn't play right, the player has a report about it that you can copy, and that helps a lot.

## Licence

[Apache License 2.0](LICENSE.txt). The software decoders contain parts of FFmpeg under the [LGPL 2.1 or later](native/LICENSE-FFmpeg.txt). NFS in the add-on is [libnfs](https://github.com/sahlberg/libnfs), also under the [LGPL 2.1 or later](network/native/LICENSE-libnfs.txt). What else the add-on uses is listed [here](network/src/main/res/raw/licences.txt)
