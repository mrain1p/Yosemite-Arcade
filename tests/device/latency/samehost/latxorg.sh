#!/bin/sh
# Same-host test (Steam), inside the test container: headless Xorg :5 on the NVIDIA card, 1920x1080, for Steam Remote Play to capture.
export DEBIAN_FRONTEND=noninteractive
# The driver's Xorg parts come from NVIDIA's installer for the HOST's driver version, unpacked to /tmp/nv
# (latsteam.sh fetches it). The seat image has no Xorg driver of its own.
if [ ! -f /usr/lib/xorg/modules/drivers/nvidia_drv.so ]; then
  mkdir -p /usr/lib/xorg/modules/drivers /usr/lib/xorg/modules/extensions
  cp /tmp/nv/nvidia_drv.so /usr/lib/xorg/modules/drivers/
  cp /tmp/nv/libglxserver_nvidia.so.595.91.07 /usr/lib/xorg/modules/extensions/libglxserver_nvidia.so
fi
# nvidia-smi says 00000000:01:00.0 (hex); Xorg wants PCI:1:0:0 (decimal).
B=$(nvidia-smi --query-gpu=pci.bus_id --format=csv,noheader | head -1 | tr '.' ':')
BUS=$(echo "$B" | awk -F: '{print $2, $3, $4}' | { read b d f; printf 'PCI:%d:%d:%d' 0x$b 0x$d 0x$f; })
cat > /tmp/xorg.conf <<C
Section "ServerLayout"
  Identifier "L"
  Screen "S"
EndSection
Section "Device"
  Identifier "D"
  Driver "nvidia"
  BusID "$BUS"
  Option "AllowEmptyInitialConfiguration" "True"
  # No screen of its own: on image v0.18.0 the seats' stream servers hold the card's modesetting, and an X screen
  # that wants it fails with "Failed to acquire modesetting permission". Drawing and capture still use the card.
  Option "UseDisplayDevice" "None"
EndSection
Section "Screen"
  Identifier "S"
  Device "D"
  DefaultDepth 24
  SubSection "Display"
    Depth 24
    Virtual 1920 1080
  EndSubSection
EndSection
C
echo "bus $BUS"
# Start the display (sudo-less: we are root in the container).
rm -f /tmp/.X5-lock /tmp/.X11-unix/X5
nohup Xorg :5 -config /tmp/xorg.conf -noreset -nolisten tcp -novtswitch -sharevts +extension GLX +extension RANDR > /tmp/xorg.out 2>&1 &
sleep 5; chmod 1777 /tmp/.X11-unix; DISPLAY=:5 xrandr | head -1
