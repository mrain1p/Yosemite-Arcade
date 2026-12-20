# Same-host test: UDP "D"/"U" on port 47777 -> RetroArch MENU_DOWN / MENU_UP on 127.0.0.1:55355.
# The same file runs beside the seat's RetroArch and beside the test container's, so both apps get one press path.
import socket, sys
port = int(sys.argv[1]) if len(sys.argv) > 1 else 47777
target = sys.argv[2] if len(sys.argv) > 2 else "127.0.0.1"
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind(("0.0.0.0", port))
ra = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
cmd = {b"D": b"MENU_DOWN", b"U": b"MENU_UP", b"S": b"MENU_TOGGLE"}
while True:
    m, _ = s.recvfrom(64); m = m.strip()
    if m == b"Q": break
    if m in cmd: ra.sendto(cmd[m], (target, 55355))
