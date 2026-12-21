#!/bin/sh
# Same-host test, inside the test container: (re)start the headless sway display at 1080p60 on the NVIDIA render node.
export XDG_RUNTIME_DIR=/tmp/xdg
mkdir -p /tmp/xdg /root/.config/sway && chmod 700 /tmp/xdg
printf 'default_border none\nfocus_follows_mouse no\n' > /root/.config/sway/config
pkill -f '[s]quashfs-root/usr/bin/sunshine'; pkill -f '[r]etroarch -v'; pkill -x sway; sleep 2
rm -f /tmp/xdg/wayland-1* /tmp/xdg/sway-ipc.*
WLR_BACKENDS=headless WLR_LIBINPUT_NO_DEVICES=1 WLR_RENDERER=gles2 WLR_RENDER_DRM_DEVICE=/dev/dri/renderD129 nohup sway --unsupported-gpu > /tmp/sway.log 2>&1 &
sleep 4
swaymsg -s $(ls /tmp/xdg/sway-ipc.*.sock) output HEADLESS-1 mode 1920x1080@60Hz | grep -c true
ls /tmp/xdg | grep wayland
grep -i -E "error" /tmp/sway.log | grep -v -i -E "xwayland|dbus|bus" | head -3
