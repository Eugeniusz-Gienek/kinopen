#!/bin/bash
# Runs the tests on the phone that's connected and brings back the screenshots they take
set -u
# The emulator is too slow for its own home screen and complains over the videos: the tests don't need one
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
for home in com.android.launcher3 com.google.android.apps.nexuslauncher; do
    adb shell pm disable-user --user 0 $home > /dev/null 2>&1
done
app=io.github.eugeniusz_gienek.kinopen
./gradlew --no-daemon installDebug installDebugAndroidTest || exit 1
# Some videos in the phone's own folders, put there by somebody else
for in in "Movies/Clips" "Movies/Clips/Odd ones"; do adb shell mkdir -p "'/sdcard/$in'"; done
for clip in wide.mp4 dts.mkv broken.mp4; do adb push app/src/androidTest/assets/$clip "/sdcard/Movies/Clips/$clip" > /dev/null; done
for clip in 444.mp4 422-10.mkv pcm.mp4; do adb push app/src/androidTest/assets/$clip "/sdcard/Movies/Clips/Odd ones/$clip" > /dev/null; done
adb push app/src/androidTest/assets/song.mp3 /sdcard/Movies/Clips/song.mp3 > /dev/null
printf '#EXTM3U\nwide.mp4\nsong.mp3\n#EXTINF:5,From the folder below\nOdd ones/444.mp4\n' > /tmp/list.m3u8; adb push /tmp/list.m3u8 /sdcard/Movies/Clips/list.m3u8 > /dev/null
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
mkdir -p pictures
# The add-on first, with the servers next door. Kinopen's tests go on with those it has added
adb shell am instrument -w -r -e host 10.0.2.2 -e key "$(base64 -w0 ~/id_test)" $app.network.test/androidx.test.runner.AndroidJUnitRunner | tee network.txt
adb pull /sdcard/Android/data/$app.network/files/pictures/. pictures/ || true
adb logcat -d -v time KinopenNetwork:V AndroidRuntime:E '*:S' > pictures/network-errors.txt || true
grep 'KinopenNetwork.* MB/s' pictures/network-errors.txt
for f in pictures/*.jpg pictures/90*.png; do [ -f "$f" ] || continue; echo "PICTURE $(basename $f)"; python3 -c "import base64,sys;d=base64.b64encode(open(sys.argv[1],'rb').read()).decode();[print('P64 '+d[i:i+4000]) for i in range(0,len(d),4000)]" $f; done  # TEMPORARY
if ! grep -q '^OK (' network.txt; then
    echo "::group::Errors of the add-on"; tail -n 300 pictures/network-errors.txt; echo "::endgroup::"
    exit 1
fi
adb logcat -c
adb shell am instrument -w -r $app.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt
adb pull /sdcard/Android/data/$app/files/pictures/. pictures/ || true
adb logcat -d -v time AndroidRuntime:E ExoPlayerImplInternal:E MediaCodecVideoRenderer:E KinopenNetwork:V '*:S' > pictures/errors.txt || true
grep -hE '(Previews|Steps): ' pictures/errors.txt
for f in pictures/*.jpg pictures/90*.png; do [ -f "$f" ] || continue; echo "PICTURE $(basename $f)"; python3 -c "import base64,sys;d=base64.b64encode(open(sys.argv[1],'rb').read()).decode();[print('P64 '+d[i:i+4000]) for i in range(0,len(d),4000)]" $f; done  # TEMPORARY
if ! grep -q '^OK (' result.txt; then
    echo "::group::Errors on the phone"; cat pictures/errors.txt; echo "::endgroup::"
    # What the add-on was waiting for (NetworkTest asks it when something takes too long)
    adb root > /dev/null; sleep 3
    echo "::group::What the add-on was doing"; adb shell 'cat /data/anr/* 2>/dev/null' | grep -B1 -A24 -E '^"(binder|connections|file|Ok|sftp|Packet|SMB|Connect)' | head -n 700; echo "::endgroup::"
    exit 1
fi
adb pull /sdcard/Android/data/$app/files/network.txt network-videos.txt || exit 1

# Two things that not every phone has: no permission to read the videos on it, and a memory card
for p in READ_MEDIA_VIDEO READ_MEDIA_VISUAL_USER_SELECTED READ_EXTERNAL_STORAGE; do adb shell pm revoke $app android.permission.$p > /dev/null 2>&1; done
adb logcat -c
adb shell am instrument -w -r -e class $app.PlacesTest#remembersWithoutPermission $app.test/androidx.test.runner.AndroidJUnitRunner | tee places.txt
adb shell sm set-virtual-disk true; sleep 5
adb shell sm partition "$(adb shell sm list-disks | head -n 1 | tr -d '\r')" public; sleep 8
adb shell sm list-volumes
adb shell am instrument -w -r -e class $app.PlacesTest#savesToACard $app.test/androidx.test.runner.AndroidJUnitRunner | tee -a places.txt
adb shell sm set-virtual-disk false
adb pull /sdcard/Android/data/$app/files/pictures/. pictures/ || true
if [ "$(grep -c '^OK (1 test)' places.txt)" != 2 ] || grep -q 'INSTRUMENTATION_STATUS_CODE: -[34]' places.txt; then
    echo "::group::Errors on the phone"; adb logcat -d -v time AndroidRuntime:E Kinopen:V KinopenNetwork:V '*:S'; echo "::endgroup::"
    exit 1
fi

# The release build is a shrunk one, so something could be missing there and only there. Signed with the debug key,
# it takes the tested one's place and plays the clip the tests left behind
adb install -r app/build/outputs/apk/release/app-release.apk || exit 1
adb install -r network/build/outputs/apk/release/network-release.apk || exit 1
adb logcat -c
# With the phone's decoder, and with Kinopen's own, and then from each server
for uri in file:///data/user/0/$app/files/{wide,444}.mp4 $(cat network-videos.txt); do
    clip=$(basename "${uri%%\?*}" .mp4)
    playing=
    echo "$uri"
    adb shell am force-stop $app
    adb shell am start -W -n $app/.PlayerActivity -a android.intent.action.VIEW -t video/mp4 -d "$uri"
    for try in $(seq 1 15); do
        sleep 1
        session=$(adb shell dumpsys media_session | grep -A20 "$app")
        [[ $session == *state=PLAYING* && $session == *"$clip.mp4"* ]] && playing=yes && break
    done
    [ -n "$playing" ] || break
done
sleep 1
adb exec-out screencap -p > pictures/9-release.png
adb logcat -d -v time AndroidRuntime:E ExoPlayerImplInternal:E KinopenNetwork:V '*:S' | tee pictures/release-errors.txt
if [ -n "$playing" ]; then
    echo "The release build plays"
    # The command from the settings, as somebody would run it
    adb shell 'CLASSPATH=$(pm path io.github.eugeniusz_gienek.kinopen | head -n 1 | cut -d: -f2) app_process / io.github.eugeniusz_gienek.kinopen.MakeDefault' | tee default.txt
    if ! grep -q "Kinopen opens videos now" default.txt; then echo "::error::It can't become the default player with adb"; exit 1; fi

    # A phone without any space left. Nothing works well then, but nothing may end because of it either
    adb root > /dev/null; sleep 3; adb wait-for-device
    adb shell "rm -rf /data/data/$app/cache/network"
    adb shell 'fallocate -l $(($(df -k /data | tail -n 1 | awk "{print \$4}") - 1024))k /data/local/tmp/full; dd if=/dev/zero of=/data/local/tmp/fuller bs=4k 2> /dev/null; df -k /data'
    adb logcat -c
    video=$(head -n 1 network-videos.txt)
    folder=$(sed 's#/file/\([^/]*\)/.*#/folder/\1#' <<< "$video")
    for page in "SettingsActivity" "PhoneActivity" "VideosActivity" "WhereActivity" "NetworkActivity" "NetworkActivity -d $folder" "PlayerActivity -d $video" "StartActivity"; do
        adb shell am start -W -n $app/.$page | grep -E 'Error|Status'
        sleep 6
        adb exec-out screencap -p > "pictures/90-full-$(tr -cd 'A-Za-z' <<< "${page%%content*}").png"
    done
    # And somebody who taps everything
    adb shell monkey -p $app -p $app.network --ignore-crashes -s 7 --throttle 150 --pct-syskeys 0 --pct-anyevent 0 --ignore-security-exceptions 600 | grep -vE '^ *// *(Rej|Allow)' | tail -n 5
    adb shell rm -f /data/local/tmp/full /data/local/tmp/fuller
    adb logcat -d -v time AndroidRuntime:E KinopenNetwork:V Kinopen:V '*:S' > pictures/full-errors.txt
    # Some of Android's own parts don't get over it, like the one for Bluetooth. That's not what this is about
    if grep -q "Process: $app" pictures/full-errors.txt; then
        echo "::error::It ends when the phone is full"; tail -n 200 pictures/full-errors.txt
        exit 1
    fi
    for f in pictures/*.jpg pictures/90*.png; do [ -f "$f" ] || continue; echo "PICTURE $(basename $f)"; python3 -c "import base64,sys;d=base64.b64encode(open(sys.argv[1],'rb').read()).decode();[print('P64 '+d[i:i+4000]) for i in range(0,len(d),4000)]" $f; done  # TEMPORARY
    echo "It lives with a full phone"
    exit 0
fi
echo "::error::The release build doesn't play $clip.mp4"
adb shell dumpsys media_session | head -60
exit 1
