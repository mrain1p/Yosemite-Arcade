#!/bin/sh
# Same-host test, inside the test container: (re)start sound + RetroArch, load the bench state.
export XDG_RUNTIME_DIR=/tmp/xdg WAYLAND_DISPLAY=wayland-1 PULSE_SERVER=unix:/tmp/pulse.sock
# LAT_X11=1: draw on the Xorg display :5 instead of sway (Steam Remote Play captures X, not Wayland).
[ "$LAT_X11" = 1 ] && { unset WAYLAND_DISPLAY; export DISPLAY=:5; }
pkill -f '[r]etroarch -v' ; sleep 1
if ! pgrep -x pulseaudio >/dev/null; then
  nohup pulseaudio --system --disallow-exit --exit-idle-time=-1 -n \
    --load="module-native-protocol-unix auth-anonymous=1 socket=/tmp/pulse.sock" \
    --load="module-null-sink sink_name=out" --load="module-always-sink" > /tmp/pa.log 2>&1 &
  sleep 3
fi
pactl info 2>&1 | grep -E "Default Sink" 
cd /tmp
nohup retroarch -v -L /config/.config/retroarch/cores/mupen64plus_next_libretro.so \
  --config /config/.config/retroarch/retroarch.cfg --appendconfig "/config/.retroarch/broker.cfg|/tmp/lat.cfg" \
  --fullscreen "/romm/library/roms/n64/Mario Kart 64 (USA).z64" > /tmp/ra.log 2>&1 &
sleep 10
echo LOAD_STATE | nc -u -w1 127.0.0.1 55355
sleep 2
grep -E "PulseAudio|audio driver|Loading state|Vendor" /tmp/ra.log | head -5
