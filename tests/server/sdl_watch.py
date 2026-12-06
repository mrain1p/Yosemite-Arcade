# sdl_watch.py : while you press things on a phone pad or a controller, which of a stream seat's four virtual
# pads moved, and which SDL button, hat (D-pad) or axis (stick, trigger)? This is the far end of the path a
# press takes (phone or TV -> stream -> seat -> SDL -> emulator), so it tells you whether a press that the
# game ignores reached the seat at all, on which player, and under which number.
# sdl_pads.py (next to this file) lists the pads themselves.
#
# Runs INSIDE a seat container, with the seat's own python and the same input libraries the emulators get.
# From the PC, one ssh call to the server host (the ssh alias and the seat container names are in
# .claude/OPERATOR.local.md; skill: arcade-server):
#
#   ssh <server host> "docker exec -i -u abc \
#     -e LD_PRELOAD=/usr/lib/selkies_input_interposer.so:/opt/lib/libudev.so.1.0.0-fake \
#     -e HOME=/config -e XDG_RUNTIME_DIR=/config/.XDG <seat container> /lsiopy/bin/python3 - [seconds]" < tests/server/sdl_watch.py
#
# seconds: how long it watches, default 14. Start it, then press within that time.
#
# It only reads: it starts one python process in the seat for that long, reads the pads' state, writes no
# file and changes no setting. The emulator keeps its pads; both see the same presses. The four virtual pads
# are always there, idle seat included, but presses only arrive while someone is streaming from that seat, so
# run it during a stream. "opened 0" (or fewer than 4) means SDL found no pads: usually the input hook did not
# load (check the LD_PRELOAD part of the command), or the seat is broken. sdl_pads.py says more.
#
# A healthy run prints "opened 4", then one line each time a pad's state changes, then "end":
#   opened 4
#   4.7 pad0 buttons=[1] hat=0 axes=(...)
#   5.0 pad0 buttons=[] hat=0 axes=(...)
#   end
# The first number is seconds since the start; padN is SDL's pad number N (normally player N+1); buttons
# lists the SDL button numbers held; hat is the D-pad (1 up, 2 right, 4 down, 8 left, added together on
# diagonals); axes are the stick and trigger values in tenths of full travel (-10..10; up and left are
# negative, a trigger at rest reads -10), so small wobbles don't print.
# Seen on the seats' Xbox 360 pads: A -> button 0, B -> 1, X -> 2, D-pad down -> hat 4.
# It proves what reached SDL in the seat, not what the emulator has mapped those numbers to.
import ctypes, sys, time

try:
    secs = float(sys.argv[1]) if len(sys.argv) > 1 else 14
except ValueError:
    print("seconds must be a number; watching for 14", flush=True)
    secs = 14
s = ctypes.CDLL("/usr/lib/x86_64-linux-gnu/libSDL2-2.0.so.0")
s.SDL_SetHint(b"SDL_JOYSTICK_ALLOW_BACKGROUND_EVENTS", b"1")
s.SDL_Init(0x200)  # SDL_INIT_JOYSTICK
s.SDL_JoystickOpen.restype = ctypes.c_void_p
# axes are signed 16-bit: without this, ctypes reads "up" and a resting trigger as large positive numbers
s.SDL_JoystickGetAxis.restype = ctypes.c_int16
s.SDL_JoystickGetAxis.argtypes = [ctypes.c_void_p, ctypes.c_int]
n = s.SDL_NumJoysticks()
js = [ctypes.c_void_p(s.SDL_JoystickOpen(i)) for i in range(n)]
print("opened", n, flush=True)
last = {}
end = time.time() + secs
while time.time() < end:
    s.SDL_JoystickUpdate()
    for i, j in enumerate(js):
        nb = s.SDL_JoystickNumButtons(j)
        btn = tuple(s.SDL_JoystickGetButton(j, b) for b in range(nb))
        hat = s.SDL_JoystickGetHat(j, 0) if s.SDL_JoystickNumHats(j) else 0
        # in tenths of full travel, -10..10 (a resting trigger reads -10)
        ax = tuple(int(s.SDL_JoystickGetAxis(j, a) * 10 / 32767) for a in range(s.SDL_JoystickNumAxes(j)))
        cur = (btn, hat, ax)
        if last.get(i) != cur:
            if i in last:  # the first reading is the starting state, not a press
                print("%.1f pad%d buttons=%s hat=%d axes=%s" % (secs - (end - time.time()), i, [k for k, v in enumerate(btn) if v], hat, ax), flush=True)
            last[i] = cur
    time.sleep(0.01)
print("end", flush=True)
