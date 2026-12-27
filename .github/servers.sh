#!/bin/bash
# Servers for the tests of the add-on, on the computer the emulator runs on. From inside, that one is 10.0.2.2
#   2222  SFTP with a password, with a key, and for the user "open" without anything
#   2223  SFTP that asks for the password as if somebody sat there
#    445  SMB: the share "Videos" for the user, "Open" for everybody
#   8080  WebDAV
#   8098, 8099  no servers, but a way for a test to change what's in a folder
#   2049  NFS (4, and 3 with 111 and another one): the videos for everybody, and /srv/closed only for ports that apps can't use
# The user is "tester" with the password "a secret", the key is ~/id_test with the passphrase "opens it"
set -eu
sudo apt-get update -qq
sudo apt-get install -y -qq openssh-server samba rclone nfs-kernel-server > /dev/null
sudo useradd -m -s /bin/bash tester && echo 'tester:a secret' | sudo chpasswd
sudo useradd -m -s /bin/bash open && sudo passwd -d open > /dev/null
home=/home/tester
sudo mkdir -p "$home/Videos/Clips" "$home/Videos/Żółć & Co #1 100% [4K]" "$home/Videos/odd"
sudo cp app/src/androidTest/assets/{wide,444,broken}.mp4 app/src/androidTest/assets/dts.mkv "$home/Videos/Clips/"
sudo cp app/src/androidTest/assets/wide.mp4 "$home/Videos/Żółć & Co #1 100% [4K]/Ünï + çödé; 50%20 it's.mp4"
sudo cp app/src/androidTest/assets/wide.mp4 "$home/Videos/odd/What? Really * [yes] \\o.mp4"
sudo touch "$home/Videos/notes.txt" "$home/Videos/.hidden.mp4"
sudo ln -s Clips "$home/Videos/Link to clips"
sudo ln -s nowhere "$home/Videos/Broken link"
# At any place one can tell what has to be there: the number of the eight bytes
sudo python3 - "$home/Videos/big.mkv" <<'PY'
import array, sys
with open(sys.argv[1], 'wb') as f:
    for part in range(48):
        a = array.array('Q', range(part * 131072, (part + 1) * 131072)); a.byteswap(); f.write(a.tobytes())
    f.write(b'end')
PY
# A picture next to a video, as Kodi has them
sudo python3 - "$home/Videos/Clips/wide-poster.png" <<'PY'
import struct, sys, zlib
w, h = 600, 338
rows = b''.join(b'\0' + bytes(v for x in range(w) for v in (255 * x // w, 160, 255 * y // h)) for y in range(h))
part = lambda kind, data: struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
open(sys.argv[1], 'wb').write(b'\x89PNG\r\n\x1a\n' + part(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 2, 0, 0, 0)) + part(b'IDAT', zlib.compress(rows)) + part(b'IEND', b''))
PY
echo '<musicvideo><title>All the colours</title><artist>The Testers</artist><year>2026</year></musicvideo>' | sudo tee "$home/Videos/Clips/wide.nfo" > /dev/null
sudo mkdir -p "$home/Videos/odd/Later/More"
sudo cp app/src/androidTest/assets/wide.mp4 "$home/Videos/odd/Later/late.mp4"
# A playlist, with music that has its picture next to it
sudo mkdir -p "$home/Videos/odd/Lists"
sudo cp app/src/androidTest/assets/plain.ogg "$home/Videos/odd/Lists/"
sudo cp "$home/Videos/Clips/wide-poster.png" "$home/Videos/odd/Lists/cover.png"
sudo tee "$home/Videos/odd/Lists/mix.m3u8" > /dev/null <<'M3U'
#EXTM3U
#PLAYLIST:Mixed one
#EXTINF:60,First one
../../Clips/wide.mp4
plain.ogg
/home/tester/Videos/odd/What? Really * [yes] \o.mp4
not-here.mp4
http://example.org/somewhere.mp4
../../notes.txt
../../Clips/444.mp4
M3U
# Subtitles, one from the days before Unicode and one in a folder of its own
sudo mkdir -p "$home/Videos/odd/Texts/Subs"
sudo cp app/src/androidTest/assets/wide.mp4 "$home/Videos/odd/Texts/film.mp4"
printf '1\r\n00:00:00,000 --> 00:00:59,000\r\nZażółć gęślą jaźń\r\n' | iconv -f UTF-8 -t CP1250 | sudo tee "$home/Videos/odd/Texts/film.pl.srt" > /dev/null
printf '{0}{1475}From the folder\n' | sudo tee "$home/Videos/odd/Texts/Subs/2_German.sub" > /dev/null
# A long list, with one that nobody can get a picture out of
sudo mkdir -p "$home/Videos/odd/Many/Album" "$home/Videos/odd/Many/Zoo"
for name in {A..Z}" clip" "2 fast" "Łódź"; do sudo cp app/src/androidTest/assets/wide.mp4 "$home/Videos/odd/Many/$name.mp4"; done
sudo cp app/src/androidTest/assets/broken.mp4 "$home/Videos/odd/Many/Y broken.mp4"
sudo chown -R tester: "$home"; sudo chmod -R a+rX "$home"
sudo cp -r "$home/Videos" /home/open/; sudo chown -R open: /home/open; sudo chmod -R a+rX /home/open

# One can see them, but not look into them
sudo mkdir -p "$home/Videos/Locked/Closed"
for clip in locked fine; do sudo cp app/src/androidTest/assets/wide.mp4 "$home/Videos/Locked/$clip.mp4"; done
sudo chown root: "$home/Videos/Locked/locked.mp4" "$home/Videos/Locked/Closed"
sudo chmod 000 "$home/Videos/Locked/locked.mp4" "$home/Videos/Locked/Closed"

# Somebody puts a picture next to a video while the tests are running: whoever knocks at 8099 gets it, 8098 takes it away
sudo tee /tmp/later.py > /dev/null <<'PY'
import os, select, shutil, socket, sys
clips, art = sys.argv[1] + '/Clips/wide-poster.png', sys.argv[1] + '/odd/Later/late-thumb.png'
doors = {socket.create_server(('', port)): port for port in (8098, 8099)}
while True:
    for door in select.select(doors, [], [])[0]:
        guest, _ = door.accept()
        if doors[door] == 8099: shutil.copy(clips, art)
        elif os.path.exists(art): os.remove(art)
        guest.close()
PY
nohup sudo python3 /tmp/later.py "$home/Videos" > /tmp/later.log 2>&1 &

ssh-keygen -q -t ed25519 -N 'opens it' -f ~/id_test
sudo mkdir -p "$home/.ssh" /run/sshd
sudo cp ~/id_test.pub "$home/.ssh/authorized_keys"
sudo chown -R tester: "$home/.ssh"; sudo chmod 700 "$home/.ssh"; sudo chmod 600 "$home/.ssh/authorized_keys"
sudo ssh-keygen -A > /dev/null
common="Subsystem sftp internal-sftp
HostKey /etc/ssh/ssh_host_ed25519_key
HostKey /etc/ssh/ssh_host_rsa_key
MaxStartups 100"
printf 'Port 2222\n%s\nPasswordAuthentication yes\nPermitEmptyPasswords yes\nKbdInteractiveAuthentication no\nUsePAM no\nPidFile /run/sshd-1.pid\n' "$common" | sudo tee /etc/ssh/test-1 > /dev/null
printf 'Port 2223\n%s\nPasswordAuthentication no\nPubkeyAuthentication no\nKbdInteractiveAuthentication yes\nUsePAM yes\nPidFile /run/sshd-2.pid\n' "$common" | sudo tee /etc/ssh/test-2 > /dev/null
for n in 1 2; do sudo /usr/sbin/sshd -f /etc/ssh/test-$n -E /tmp/sshd-$n.log; done

sudo systemctl stop smbd nmbd || true
sudo tee /etc/samba/smb.conf > /dev/null <<'SMB'
[global]
server role = standalone server
map to guest = Bad User
log file = /tmp/samba.log
[Videos]
path = /home/tester/Videos
read only = yes
valid users = tester
[Open]
path = /home/open/Videos
read only = yes
guest ok = yes
SMB
printf 'a secret\na secret\n' | sudo smbpasswd -s -a tester > /dev/null
sudo smbd -D

nohup rclone serve webdav "$home/Videos" --copy-links --addr :8080 --user tester --pass 'a secret' > /tmp/webdav.log 2>&1 &
for try in $(seq 1 20); do curl -s -o /dev/null -u 'tester:a secret' -X PROPFIND -H 'Depth: 1' http://127.0.0.1:8080/ && break; sleep 0.5; done
sudo mkdir -p /srv/closed
printf '/home/tester/Videos *(ro,insecure,no_subtree_check)\n/srv/closed *(ro,no_subtree_check)\n' | sudo tee /etc/exports > /dev/null
sudo systemctl restart rpcbind nfs-server || { sudo journalctl -n 30 --no-pager; exit 1; }
sudo exportfs -v
ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub
sudo ss -ltnp | grep -E ':(2222|2223|445|8080|2049|111) '
