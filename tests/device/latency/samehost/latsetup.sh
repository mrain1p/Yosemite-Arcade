#!/bin/sh
# Same-host test: (re)build the test container "arcade-lat-test" from the seats' CURRENT image and config,
# so the only difference from a seat is the streaming software. Run ON THE SERVER HOST (not inside a container):
#   sh latsetup.sh <idle seat container> [carry]
# The seat must be idle (its config is copied while nothing writes it). "carry" first saves Sunshine (with its
# pairings), its unpacked AppImage, the NVIDIA Xorg driver files and Steam's home from the old container to
# /tmp/lattest-carry, so TVs and phone stay paired and Steam stays installed (Steam still needs its sign-in).
# Scripts lat*.sh / latlisten.py and the bench state mk64.state must sit in /tmp/lattest-kit on the host.
set -e
SEAT=${1:?idle seat container, e.g. romm-webstation-3}
C=arcade-lat-test; K=/tmp/lattest-kit; CARRY=/tmp/lattest-carry
IMG=$(docker inspect "$SEAT" --format '{{.Config.Image}}')
if [ "$2" = carry ] && docker inspect $C >/dev/null 2>&1; then
  rm -rf $CARRY; mkdir -p $CARRY
  for p in /root/.config/sunshine /tmp/squashfs-root /tmp/nv /tmp/sh; do
    docker exec $C test -e $p && docker cp $C:$p $CARRY/$(echo $p | tr / _) || true
  done
fi
docker rm -f $C >/dev/null 2>&1 || true
# Every mount of the seat but its /config (NVIDIA libraries, the game library), read-only here.
set --
while IFS='|' read -r src dst; do [ -n "$src" ] && set -- "$@" -v "$src:$dst:ro"; done <<EOF2
$(docker inspect "$SEAT" --format '{{range .Mounts}}{{if ne .Destination "/config"}}{{.Source}}|{{.Destination}}{{println}}{{end}}{{end}}')
EOF2
docker run -d --name $C --network host --security-opt seccomp=unconfined --security-opt apparmor=unconfined \
  --device nvidia.com/gpu=all --device /dev/uinput --device /dev/nvidia-modeset -e NVIDIA_DRIVER_CAPABILITIES=all \
  --shm-size 1g "$@" --entrypoint sleep "$IMG" infinity >/dev/null
# The seat's RetroArch: config, cores, system files and the broker's own pacing keys (broker.cfg).
docker exec "$SEAT" tar -C /config -cf - .config/retroarch .retroarch | docker exec -i $C sh -c 'mkdir -p /config && tar -C /config -xf -'
docker exec $C sh -c 'chown -R abc:abc /config 2>/dev/null; mkdir -p /tmp/xdg && chmod 700 /tmp/xdg'
for f in $K/*; do docker cp "$f" $C:/tmp/; done
printf 'network_cmd_enable = "true"\nnetwork_cmd_port = "55355"\nmenu_pause_libretro = "false"\nstdin_cmd_enable = "false"\n' \
  | docker exec -i $C sh -c 'cat > /tmp/lat.cfg'
docker exec $C sh -c 'export DEBIAN_FRONTEND=noninteractive; apt-get update -qq >/dev/null 2>&1;
  apt-get install -y -qq sway netcat-openbsd curl pulseaudio xserver-xorg-core x11-xserver-utils imagemagick xdotool >/tmp/apt.log 2>&1; echo apt=$?'
if [ -d $CARRY ]; then
  [ -d $CARRY/_root_.config_sunshine ] && docker exec $C mkdir -p /root/.config && docker cp $CARRY/_root_.config_sunshine $C:/root/.config/sunshine
  [ -d $CARRY/_tmp_squashfs-root ] && docker cp $CARRY/_tmp_squashfs-root $C:/tmp/squashfs-root
  [ -d $CARRY/_tmp_nv ] && docker cp $CARRY/_tmp_nv $C:/tmp/nv
  [ -d $CARRY/_tmp_sh ] && docker cp $CARRY/_tmp_sh $C:/tmp/sh && docker exec $C chown -R abc:abc /tmp/sh
fi
echo "built $C from $IMG with $SEAT's config; next: latsway.sh, latrun.sh, latsun.sh (Moonlight) or latxorg.sh + latsteam.sh (Steam)"
