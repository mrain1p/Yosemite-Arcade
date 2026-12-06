# sdl_pads.py : which game pads does a stream seat see, as SDL (the library most emulators read pads with)
# sees them? It lists the seat's virtual pads: index, GUID, name and device path. A seat should show four,
# one per player, all the same kind (an Xbox 360 pad). Use it when a console ignores a phone or a controller,
# before blaming the app: if SDL lists no pads, or fewer than four, no press can reach the game.
# sdl_watch.py (next to this file) then shows which pad and which button moved.
#
# Runs INSIDE a seat container, with the seat's own python and the same input libraries the emulators get.
# From the PC, one ssh call to the server host (the ssh alias and the seat container names are in
# .claude/OPERATOR.local.md; skill: arcade-server):
#
#   ssh <server host> "docker exec -i -u abc \
#     -e LD_PRELOAD=/usr/lib/selkies_input_interposer.so:/opt/lib/libudev.so.1.0.0-fake \
#     -e HOME=/config -e XDG_RUNTIME_DIR=/config/.XDG <seat container> /lsiopy/bin/python3 -" < tests/server/sdl_pads.py
#
# It only reads: it starts one short python process in the seat, opens nothing for writing, changes no file
# and no setting, and exits. The four virtual pads are always there (the seat's log calls them persistent
# gamepad slots), so it also works on an idle seat with no stream. Fewer than four means SDL did not find
# them: usually the input hook did not load (check the LD_PRELOAD part of the command), or the seat is broken.
#
# A healthy run prints:
#   lib /usr/lib/x86_64-linux-gnu/libSDL2-2.0.so...
#   sdl 2 <minor> <patch>
#   init 0
#   joysticks 4
#   0 <guid hex> b'<pad name, an Xbox 360 pad>' b'/dev/input/...'
#   ... (one line each for 1, 2, 3)
# "no system SDL2" = the seat image has no SDL2 where this looks; "init" other than 0 = SDL could not start.
# It proves what SDL sees inside the seat, not what a given emulator has mapped to those pads.
import ctypes, glob, sys

cands = sorted(glob.glob("/usr/lib/x86_64-linux-gnu/libSDL2-2.0.so*")) + sorted(glob.glob("/usr/lib/libSDL2-2.0.so*"))
if not cands:
    sys.exit("no system SDL2")
s = ctypes.CDLL(cands[0])
print("lib", cands[0])


class Ver(ctypes.Structure):
    _fields_ = [("major", ctypes.c_uint8), ("minor", ctypes.c_uint8), ("patch", ctypes.c_uint8)]


v = Ver()
s.SDL_GetVersion(ctypes.byref(v))
print("sdl", v.major, v.minor, v.patch)


class GUID(ctypes.Structure):
    _fields_ = [("data", ctypes.c_uint8 * 16)]


s.SDL_JoystickGetDeviceGUID.restype = GUID
s.SDL_JoystickNameForIndex.restype = ctypes.c_char_p
s.SDL_JoystickPathForIndex.restype = ctypes.c_char_p
s.SDL_SetHint(b"SDL_JOYSTICK_ALLOW_BACKGROUND_EVENTS", b"1")
print("init", s.SDL_Init(0x200))  # SDL_INIT_JOYSTICK
n = s.SDL_NumJoysticks()
print("joysticks", n)
for i in range(n):
    g = s.SDL_JoystickGetDeviceGUID(i)
    try:
        path = s.SDL_JoystickPathForIndex(i)
    except Exception:
        path = None  # SDL older than 2.24 has no device path
    print(i, bytes(g.data).hex(), s.SDL_JoystickNameForIndex(i), path)
s.SDL_Quit()
