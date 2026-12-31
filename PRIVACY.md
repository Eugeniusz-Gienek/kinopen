# Privacy policy

Kinopen plays videos that are on your phone. It doesn't collect anything about you, and it can't send anything anywhere: it has no internet permission. The add-on for videos on the network has one, and has its own part below.

## What stays on the phone

- The videos you played last, where they are and where you stopped, so you can go on from there. You can remove them from the list.
- The queue, with the place where you left it, and the playlists you save in Kinopen. The queue is there until it has been played to the end or you clear it, a playlist until you remove it.
- Sound delays you set, with the names of the headphones or speakers they're for.
- A few settings.
- Whether a video you played has black bars, so Kinopen doesn't have to look again. That's kept under a number made from the video's name, length and size, not under the name itself.
- How loud a video is where, for the waveform on the slider. That's about 1 kB for each video you played, in Android's cache folder, and also under such a number.
- Details and small previews of videos on servers, if you use the add-on. They're in Android's cache folder, you set how much there may be, and you can delete all of it in the settings.
- If you let it search for the library: where your videos are on the phone and what kind of video each one is. Switching the library off in the settings deletes that.

None of it goes into Android's cloud backup.

## The settings in a file

You can save the settings to a file, and bring them back from there. With the add-on, the servers go into it, too, with their passwords and keys. The file is encrypted with a password you choose, and it goes where you put it and nowhere else. The queue and your playlists are in it, too. The list of what you've watched isn't.

## The report

If a video doesn't play right, you can make a report about it. It has the file's name, technical details of the file, your phone's model, Android version and decoders. Nothing happens with it until you copy, save or share it yourself.

The page "What this phone can do" shows your phone's name, model and chips, and its temperature. You can copy that, too, and it goes nowhere by itself.

## Sharing and saving

When you share a video, the app you choose gets to read this one file and nothing else. Frames you save go to "Pictures/Kinopen", and videos you save from a server to "Movies/Kinopen", on the phone or on a memory card, or to another folder you choose. Other apps with permission for your pictures and videos see them there like any others. Kinopen remembers the last few folders you chose, and may only read and write in these. A frame you copy is kept in Kinopen's cache until you copy the next one, and only the app you paste it into can read it.

An address that a file manager gives Kinopen can have a password in it, so Kinopen never passes it on. It saves the video to the phone first, if you want that.

## Subtitles

Kinopen looks for files with subtitles in the folder of the video that's open, and in a folder like "Subs" in there. It remembers which ones you chose for a video, and when they should come. If you allow a folder for that, Kinopen can read what's in it, looks only for subtitles there, and changes nothing. You can take that back in the phone's settings for the app. A font of your own is copied into the app.

## Permissions

- Foreground service and wake lock: playing on in a small window, and with the screen locked or in another app if you choose that. And saving a video from a server while you do something else.

- Notifications: only to tell how far that is, and when it's done. It's asked for when you send it to the background for the first time, and it works without it.

- Saving files: only on Android 9 and older. Newer ones don't need it.

- Music: only if you want playlists on the phone. Android counts them as music, so Kinopen can't see them without it. It's asked for when you tap the line or the menu entry about that, and otherwise not at all.

- Nearby devices: only for the charge of Bluetooth headphones and speakers. It's asked for when you tap the question mark next to the Bluetooth symbol in the player, and otherwise not at all. Kinopen looks for the device the sound goes to, and doesn't search for others or connect to any. The charge isn't kept anywhere.

- Videos: only for Kinopen's own list of them. It's asked for when you open that list for the first time. From Android 14 on you can also pick some of them only. If you say no, you can still open videos with the phone's file picker or from a file manager, and Kinopen sees only those.

## The add-on Kinopen Network

It's a separate app, and nothing of this is there if you don't install it.

- It connects to the servers you add yourself, and to nothing else, except when you open a video with an address in another app and choose Kinopen for it: then it gets that one video from there, and doesn't keep the address. The servers see what any server sees: your address in the network, the user name, and which files are read.
- It keeps the servers' addresses, user names, passwords and keys on the phone, encrypted with a key in the Android Keystore. They don't go into Android's backup, only into the encrypted file with settings if you make one, and removing a server deletes them from the phone.
- Only Kinopen can ask it for folders, videos and what goes into that file. Android checks that by the signature. When you share a video from a server, the app you choose may read this one video through the add-on. It gets the name and the size, and not where it's from.
- Kinopen reads the beginning of the videos in a folder you open to show what they are, except on connections that cost money. Videos you've played appear in Kinopen's list with their address in the add-on, without user name and password.
- Its permissions: internet, seeing if the connection is one that costs money, and keeping the Wi-Fi awake while a video plays or gets saved.

## Contact

Questions go to the issue tracker: https://github.com/Eugeniusz-Gienek/kinopen/issues
