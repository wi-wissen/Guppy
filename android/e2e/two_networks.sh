#!/usr/bin/env bash
# Two networks for the emulator, as for a tablet with a SIM card in a school Wi-Fi without internet: "guppy0" leads only
# to this computer; the emulator's own Wi-Fi leads to the internet, and Android prefers it. Only the roles of the two
# kinds are swapped. Start the emulator with "-net-tap guppy0" afterwards. Needs sudo and dnsmasq.
set -euo pipefail
sudo ip tuntap add dev guppy0 mode tap user "$USER"
sudo ip address add 192.168.77.1/24 dev guppy0
sudo ip link set guppy0 up multicast on
# No way to anywhere else: Android sees that there is no internet.
sudo dnsmasq --conf-file=/dev/null --interface=guppy0 --bind-interfaces --port=0 --dhcp-range=192.168.77.70,192.168.77.99,1h
sudo iptables -I FORWARD -i guppy0 -j DROP
# The emulator would carry connections out of its Wi-Fi to every address of this computer.
sudo iptables -I INPUT -i lo -d 192.168.77.1 -p tcp -j REJECT --reject-with tcp-reset
sudo systemctl restart avahi-daemon
