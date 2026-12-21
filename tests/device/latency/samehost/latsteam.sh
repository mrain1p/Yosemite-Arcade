#!/bin/sh
# Same-host test (Steam), inside the test container (as root): NVIDIA's Xorg/32-bit driver files for the host's
# driver version, the Steam client, and the 32-bit libraries it wants. Then latxorg.sh, then latsteamrun.sh.
# The container must run with --security-opt seccomp=unconfined and apparmor=unconfined (latsetup.sh does):
# Steam's runtime needs user namespaces ("Steam now requires user namespaces to be enabled").
export DEBIAN_FRONTEND=noninteractive
V=$(nvidia-smi --query-gpu=driver_version --format=csv,noheader | head -1)
if [ ! -d /tmp/nv ]; then
  cd /tmp && curl -sSL -o nv.run "https://download.nvidia.com/XFree86/Linux-x86_64/$V/NVIDIA-Linux-x86_64-$V.run"
  sh nv.run --extract-only --target /tmp/nv >/dev/null 2>&1; rm -f nv.run
fi
dpkg --add-architecture i386; apt-get update -qq >/dev/null 2>&1
cd /tmp && curl -sSL -o steam.deb https://cdn.akamai.steamstatic.com/client/installer/steam.deb
apt-get install -y -qq ./steam.deb libgl1:i386 libegl1:i386 libglx0:i386 libc6:i386 libvulkan1:i386 libgbm1:i386 \
  libgl1-mesa-dri:i386 libgl1-mesa-dri xdg-utils zenity xterm dbus-x11 >/tmp/steam-apt.log 2>&1; echo apt=$?
L=/usr/lib/i386-linux-gnu; mkdir -p $L
for f in /tmp/nv/32/*.so.$V; do cp "$f" $L/; done
ln -sf libGLX_nvidia.so.$V $L/libGLX_nvidia.so.0; ln -sf libEGL_nvidia.so.$V $L/libEGL_nvidia.so.0
ln -sf libcuda.so.$V $L/libcuda.so.1 2>/dev/null; ldconfig
mkdir -p /tmp/sh && chown abc:abc /tmp/sh
