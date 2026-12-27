#!/usr/bin/env bash
# Two networks for the emulator, as for a tablet with a SIM card in a school Wi-Fi without internet: "guppy0" leads only
# to this computer; the emulator's own Wi-Fi leads to the internet, and Android prefers it. Only the roles of the two
# kinds are swapped. Start the emulator with "-net-tap guppy0" afterwards. Needs sudo and dnsmasq.
set -euo pipefail
sudo ip tuntap add dev guppy0 mode tap user "$USER"
sudo ip address add 192.168.77.1/24 dev guppy0
sudo ip link set guppy0 up multicast on
# No way to anywhere else: Android sees that there is no internet.
# Its name server knows one name, which nobody else knows. Android 16 always asks 10.0.2.3 in this network.
sudo ip address add 10.0.2.3/32 dev lo
sudo ip route add 10.0.2.15/32 dev guppy0 src 10.0.2.3
sudo dnsmasq --conf-file=/dev/null --listen-address=192.168.77.1,10.0.2.3 --bind-interfaces --no-resolv \
    --address=/drive.schule.test/192.168.77.1 --dhcp-range=192.168.77.70,192.168.77.99,1h
# A public address for the tests of the internet block. Both networks lead to it.
sudo ip address add 198.51.100.7/32 dev lo
# The same for IPv6, which only the network of the school has here.
sudo ip address add 2001:db8:77::1/64 dev guppy0 nodad
sudo ip address add 2001:db8:99::7/128 dev lo
sudo iptables -I FORWARD -i guppy0 -j DROP
# The emulator would carry connections out of its Wi-Fi to every address of this computer.
sudo iptables -I OUTPUT -d 192.168.77.1 -m owner --uid-owner "$USER" -j REJECT
# Only the address in the network of the school is announced; the others of this computer lead to it over the internet.
sudo sed -i 's/^#\?allow-interfaces=.*/allow-interfaces=guppy0/' /etc/avahi/avahi-daemon.conf
grep -q '^allow-interfaces=guppy0' /etc/avahi/avahi-daemon.conf
sudo systemctl restart avahi-daemon
