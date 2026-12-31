#!/data/data/com.termux/files/usr/bin/bash
# Makes a ROOTED Android phone the room, with no website and no internet involved: the phone's
# own hotspot, open, where joining is enough to have the room open by itself, and guests can
# reach the room and nothing else.
#
# Once, in Termux (from F-Droid):   pkg install nodejs tsu iproute2
# Each time:
#   1. Settings > Hotspot: name it what you like (the name is the sign), Security: None, turn it on.
#   2. In Termux, in this folder:   sudo bash phone.sh
#   Ctrl-C or typing quit puts the phone back as it was. Turning the hotspot off ends the room too.
#
# NOT YET RUN ON A REAL PHONE. It only adds firewall rules, which it removes again on the way
# out and which a restart clears in any case.
set -u
[ "$(id -u)" = 0 ] || { echo "run it with: sudo bash phone.sh"; exit 1; }
HERE=$(cd "$(dirname "$0")" && pwd)
NODE=$(command -v node || echo /data/data/com.termux/files/usr/bin/node)
[ -x "$NODE" ] || { echo "node is not installed: pkg install nodejs"; exit 1; }

# The hotspot's interface: named as the first word, or else the Wi-Fi interface that is not the
# phone's own connection and has an address.
IF=${1:-$(ip -o -4 addr show | awk '$2 ~ /^(wlan[1-9]|ap[0-9]|swlan[0-9]|softap[0-9]|wlan0-ap)/ {print $2; exit}')}
[ -n "$IF" ] || { echo "The hotspot does not seem to be on. Turn it on, or name its interface: sudo bash phone.sh wlan1   (ip addr lists them)"; exit 1; }
ADDR=$(ip -o -4 addr show dev "$IF" | awk '{print $4}' | cut -d/ -f1 | head -n 1)
[ -n "$ADDR" ] || { echo "$IF has no address"; exit 1; }
echo "Hotspot is $IF, this phone is $ADDR there."

rules() {  # $1 is -I to add or -D to take away
  iptables -t nat "$1" PREROUTING -i "$IF" -p udp --dport 53 -j REDIRECT --to-ports 5353   # every name asked for -> the room's name service
  iptables -t nat "$1" PREROUTING -i "$IF" -p tcp --dport 53 -j REDIRECT --to-ports 5353
  iptables -t nat "$1" PREROUTING -i "$IF" -p tcp --dport 80 -j REDIRECT --to-ports 8040   # every web page asked for -> the room
  iptables "$1" INPUT -i "$IF" -p tcp --dport 8040 -j ACCEPT
  iptables "$1" INPUT -i "$IF" -p udp --dport 5353 -j ACCEPT
  iptables "$1" FORWARD -i "$IF" -j DROP                                                   # and nothing gets out to the internet
  ip6tables "$1" FORWARD -i "$IF" -j DROP 2>/dev/null
}
cleanup() { rules -D 2>/dev/null; echo "The room is gone and the phone is as it was."; }
trap cleanup EXIT
rules -D 2>/dev/null   # in case a last run was cut short
rules -I || { echo "Could not set the firewall rules. Is the phone rooted and is this run with sudo?"; exit 1; }

PORT=8040 ECHO_DNS_PORT=5353 ECHO_DNS_ADDR="$ADDR" "$NODE" "$HERE/server.js"
