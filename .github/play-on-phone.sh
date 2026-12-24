#!/bin/bash
# Runs the tests on the phone that's connected and brings back the screenshots they take
set -u
# The emulator is too slow for its own home screen and complains over the videos: the tests don't need one
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
for home in com.android.launcher3 com.google.android.apps.nexuslauncher; do
    adb shell pm disable-user --user 0 $home > /dev/null 2>&1
done
./gradlew --no-daemon installDebug installDebugAndroidTest || exit 1
# Some videos in the phone's own folders, put there by somebody else
for in in "Movies/Clips" "Movies/Clips/Odd ones"; do adb shell mkdir -p "'/sdcard/$in'"; done
for clip in wide.mp4 dts.mkv broken.mp4; do adb push app/src/androidTest/assets/$clip "/sdcard/Movies/Clips/$clip" > /dev/null; done
for clip in 444.mp4 422-10.mkv pcm.mp4; do adb push app/src/androidTest/assets/$clip "/sdcard/Movies/Clips/Odd ones/$clip" > /dev/null; done
# "... isn't responding" from the start of the phone: wait, please
for try in 1 2 3 4 5 6; do
    sleep 5
    adb shell uiautomator dump /sdcard/window.xml > /dev/null 2>&1
    wait=$(adb shell cat /sdcard/window.xml | grep -o 'text="Wait"[^>]*' | grep -o '\[[0-9]*,[0-9]*\]' | tr -d '[]' | tr '\n' ',')
    [ -z "$wait" ] && break
    IFS=, read -r left top right bottom _ <<< "$wait"
    echo "Closing a dialog at $wait"
    adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
done
adb logcat -G 16M; adb logcat -c
adb shell am instrument -w -r io.github.eugeniusz_gienek.kinopen.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt
mkdir -p pictures
adb pull /sdcard/Android/data/io.github.eugeniusz_gienek.kinopen/files/pictures/. pictures/ || true
adb logcat -d -v time AndroidRuntime:E ExoPlayerImplInternal:E MediaCodecVideoRenderer:E '*:S' > pictures/errors.txt || true
if ! grep -q '^OK (' result.txt; then
    echo "::group::Errors on the phone"; cat pictures/errors.txt; echo "::endgroup::"
    exit 1
fi

# The release build is a shrunk one, so something could be missing there and only there. Signed with the debug key,
# it takes the tested one's place and plays the clip the tests left behind
app=io.github.eugeniusz_gienek.kinopen
adb install -r app/build/outputs/apk/release/app-release.apk || exit 1
adb logcat -c
# With the phone's decoder, and with Kinopen's own
for clip in wide 444; do
    playing=
    adb shell am start -W -n $app/.PlayerActivity -a android.intent.action.VIEW -t video/mp4 -d file:///data/user/0/$app/files/$clip.mp4
    for try in $(seq 1 15); do
        sleep 1
        session=$(adb shell dumpsys media_session | grep -A20 "$app")
        [[ $session == *state=PLAYING* && $session == *"$clip.mp4"* ]] && playing=yes && break
    done
    [ -n "$playing" ] || break
done
sleep 1
adb exec-out screencap -p > pictures/9-release.png
adb logcat -d -v time AndroidRuntime:E ExoPlayerImplInternal:E '*:S' | tee pictures/release-errors.txt
if [ -n "$playing" ]; then
    echo "The release build plays"
    # The command from the settings, as somebody would run it
    adb shell 'CLASSPATH=$(pm path io.github.eugeniusz_gienek.kinopen | head -n 1 | cut -d: -f2) app_process / io.github.eugeniusz_gienek.kinopen.MakeDefault' | tee default.txt
    grep -q "Kinopen opens videos now" default.txt && exit 0
    echo "::error::It can't become the default player with adb"
    exit 1
fi
echo "::error::The release build doesn't play $clip.mp4"
adb shell dumpsys media_session | head -60
exit 1
