#!/usr/bin/env bash
# A network that the emulator shares with this computer, with multicast, which the emulator's own network does not
# have. Start the emulator with "-net-tap guppy0" afterwards. Needs sudo and dnsmasq.
set -euo pipefail
sudo ip tuntap add dev guppy0 mode tap user "$USER"
sudo ip address add 192.168.77.1/24 dev guppy0
sudo ip link set guppy0 up multicast on
sudo dnsmasq --conf-file=/dev/null --interface=guppy0 --bind-interfaces --port=0 --dhcp-range=192.168.77.70,192.168.77.99,1h
sudo systemctl restart avahi-daemon
