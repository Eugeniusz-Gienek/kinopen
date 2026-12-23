[![Build](https://github.com/Eugeniusz-Gienek/kinopen/actions/workflows/build.yml/badge.svg)](https://github.com/Eugeniusz-Gienek/kinopen/actions/workflows/build.yml)
# Kinopen – open 4K video player

A video player for Android that shows 4K videos in real 4K.

Some phones have a 4K screen but run it in a lower mode to save power, and most players never ask for the full one. Your 4K video gets shrunk on the way to the screen and you'd never know. Kinopen asks for it when a video has more detail than the normal mode can show, and goes back afterwards.

## What it does

- **Real 4K** on phones that have the mode, with a button to switch it off and on while the video plays, so you can compare
- **Every video as big as the screen lets it be**, whatever its resolution. Two fingers fill the screen completely, and once more zoom in as far as you like
- **Tells you what's going on**: hardware or software decoder, the real screen mode, the picture's size, skipped frames. Plus a list of what your phone can decode
- **Hardware decoders first**, software only when there's no other way. Kinopen brings some of its own (FFmpeg) for what the phone doesn't take: DTS, AC-3 and TrueHD sound, H.264 in 4:4:4 or 10 bits, old formats
- **Sound delay per Bluetooth device** (or one for all of them), never per video
- Double tap to jump, hold for double speed, drag down for a small window
- Says it when a part of a video can't be played, with a report you can copy

It has no internet permission, no ads and no accounts. See [PRIVACY.md](PRIVACY.md).

## Building

`./gradlew assembleDebug`, or open the folder in Android Studio.

That's without Kinopen's own decoders. `native/build.sh` builds them first (Linux, needs the Android NDK), and the app takes them along.

## Licence

[Apache License 2.0](LICENSE.txt). The software decoders contain parts of FFmpeg under the [LGPL 2.1 or later](native/LICENSE-FFmpeg.txt)
