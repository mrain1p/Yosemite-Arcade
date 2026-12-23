#!/bin/sh
# Inside the test container (Xorg :5 up, latxorg.sh): start Mario Kart 64 with extra RetroArch settings, load the
# bench state, open the game's own pause menu. Settings come as arguments, written like a config line:
#   sh seattry.sh 'run_ahead_enabled = "true"' 'run_ahead_frames = "1"'
export DISPLAY=:5 XDG_RUNTIME_DIR=/tmp/xdg PULSE_SERVER=unix:/tmp/pulse.sock; unset WAYLAND_DISPLAY
for p in $(pgrep -x retroarch); do kill "$p" 2>/dev/null; done; sleep 2
{ echo 'input_auto_game_focus = "0"'; for a in "$@"; do echo "$a"; done; } > /tmp/try.cfg
cd /tmp; nohup retroarch -v -L /config/.config/retroarch/cores/mupen64plus_next_libretro.so \
  --config /config/.config/retroarch/retroarch.cfg --appendconfig "/config/.retroarch/broker.cfg|/tmp/lat.cfg|/tmp/try.cfg" \
  --fullscreen "/romm/library/roms/n64/Mario Kart 64 (USA).z64" > /tmp/ra.log 2>&1 &
sleep 7; echo LOAD_STATE | nc -u -w1 127.0.0.1 55355; sleep 1
R=$(xdotool search --name RetroArch | tail -1); xdotool windowraise "$R" windowfocus "$R" mousemove 1915 1075; sleep 1
xdotool keydown Return; sleep 0.1; xdotool keyup Return; sleep 1
