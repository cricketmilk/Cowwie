#!/usr/bin/env bash
# Turns a Linux laptop into the room: its own open Wi-Fi network with no internet behind it,
# where joining is enough to have the room open by itself. Needs NetworkManager (nmcli), node,
# and a Wi-Fi card that can be an access point. While it runs, that card is the room's and the
# laptop is off Wi-Fi itself. Ctrl-C (or typing quit) puts everything back.
#
#   sudo pocket/laptop-hotspot.sh "SPEQI FREQI"            the network's name
#   sudo pocket/laptop-hotspot.sh "SPEQI FREQI" wlan0      naming the Wi-Fi card
#
# NOT YET RUN ON A REAL LAPTOP: written from NetworkManager's documented behaviour.
set -euo pipefail
[ "$(id -u)" = 0 ] || { echo "run it with sudo"; exit 1; }
NAME=${1:-SPEQI FREQI}
DEV=${2:-$(nmcli -t -f DEVICE,TYPE device | awk -F: '$2=="wifi"{print $1; exit}')}
[ -n "$DEV" ] || { echo "no Wi-Fi card found"; exit 1; }
HERE=$(cd "$(dirname "$0")" && pwd)
CATCH=/etc/NetworkManager/dnsmasq-shared.d/speqi-freqi.conf

cleanup() {
  nmcli connection down speqi-freqi >/dev/null 2>&1 || true
  nmcli connection delete speqi-freqi >/dev/null 2>&1 || true
  rm -f "$CATCH"
  command -v iptables >/dev/null && iptables -D FORWARD -i "$DEV" -j DROP 2>/dev/null || true
}
trap cleanup EXIT

# Every name a phone asks for is answered with this laptop, which is what opens the room unasked.
mkdir -p "$(dirname "$CATCH")"
echo 'address=/#/10.42.0.1' > "$CATCH"
nmcli connection delete speqi-freqi >/dev/null 2>&1 || true
nmcli connection add type wifi ifname "$DEV" con-name speqi-freqi autoconnect no ssid "$NAME" \
  802-11-wireless.mode ap 802-11-wireless.band bg ipv4.method shared ipv4.addresses 10.42.0.1/24 ipv6.method disabled
nmcli connection up speqi-freqi
# Guests reach the room and nothing else, even if the laptop is also on a cable.
command -v iptables >/dev/null && iptables -I FORWARD -i "$DEV" -j DROP

PORT=80 node "$HERE/server.js"
