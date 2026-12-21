#!/bin/sh
# Same-host test (Steam), inside the test container: start Steam as abc on display :5 with its own home (/tmp/sh).
# First run: /usr/bin/steam unpacks Steam into /tmp/sh (its dependency prompt in an xterm can hang: kill it and use
# steam.sh as below). Sign-in: the QR on the login window, scanned with the Steam app by the owner (never type a
# password). Picture: DISPLAY=:5 import -window root /tmp/x5.png. Then run RetroArch on :5 (latrun.sh with
# LAT_X11=1) and stream "Desktop" from Steam Link.
pkill -u abc 2>/dev/null; sleep 2
S=/tmp/sh/.local/share/Steam/steam.sh; [ -x $S ] || S=steam
su abc -s /bin/sh -c "cd /tmp/sh; HOME=/tmp/sh DISPLAY=:5 PULSE_SERVER=unix:/tmp/pulse.sock nohup dbus-launch --exit-with-session $S > /tmp/steam.out 2>&1 &"
echo "steam starting ($S); log /tmp/steam.out"
