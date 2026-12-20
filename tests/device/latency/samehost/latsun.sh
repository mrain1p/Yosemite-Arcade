#!/bin/sh
# Same-host test, inside the test container: start Sunshine in arcade-lat-test (Wayland capture of the headless display, NVENC).
export XDG_RUNTIME_DIR=/tmp/xdg WAYLAND_DISPLAY=wayland-1 PULSE_SERVER=unix:/tmp/pulse.sock HOME=/root QT_QPA_PLATFORM=offscreen
mkdir -p /root/.config/sunshine
cat > /root/.config/sunshine/sunshine.conf <<C
capture = wlr
encoder = nvenc
audio_sink = out.monitor
origin_web_ui_allowed = lan
min_log_level = info
system_tray = disabled
adapter_name = /dev/dri/renderD129
C
if [ ! -f /root/.config/sunshine/creds.done ]; then
  P=$(head -c 12 /dev/urandom | od -An -tx1 | tr -d ' \n')
  echo "$P" > /root/.config/sunshine/webpass && chmod 600 /root/.config/sunshine/webpass
  /tmp/squashfs-root/AppRun --creds lattest "$P" >/dev/null 2>&1 && touch /root/.config/sunshine/creds.done
fi
pkill -f '[s]quashfs-root/usr/bin/sunshine'; sleep 1
cd /tmp && nohup /tmp/squashfs-root/AppRun > /tmp/sun.log 2>&1 &
sleep 8
grep -i -E "error|fatal|wlr|wayland|nvenc|encoder|found|Configuration UI|listening" /tmp/sun.log | head -20
