#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# A Samba and a WebDAV server (Apache) on this computer for the tests of :drives. Needs root, and the packages
# samba and apache2. For tests only: it adds the system user "guppytest" with a public password.
#
#   sudo drives/test-servers.sh start NEW-DIRECTORY   then: GUPPY_DRIVE_SERVERS=127.0.0.1 ./gradlew :drives:test
#   sudo drives/test-servers.sh stop DIRECTORY
set -euo pipefail

user=guppytest
password='example-Pässwort "1"'
[ $# -eq 2 ] || { sed -n '4,9p' "$0"; exit 1; }
mkdir -p "$2"
dir=$(cd "$2" && pwd)

if [ "$1" = stop ]; then
    for file in "$dir/samba/pid/smbd.pid" "$dir/httpd.pid"; do
        if [ -s "$file" ]; then kill "$(cat "$file")" 2>/dev/null || true; fi
    done
    exit 0
fi
[ -z "$(ls -A "$dir")" ] || { echo "$dir is not empty: choose a new directory" >&2; exit 1; }

id "$user" >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin "$user"
mkdir -p "$dir"/samba/{private,lock,state,cache,pid,ncalrpc} "$dir"/files/{home,tausch,readonly,guest} "$dir/dav/$user" "$dir/lock"
mkdir -p "$dir/files/home/$user" "$dir/files/tausch/Klasse 7a"
# Symbolic links: to a folder beside it, and to one further away. The tablet sees plain folders.
mkdir -p "$dir/files/tausch/Ziel" "$dir/files/tausch/mit Link/tief"
echo "belongs to somebody else" > "$dir/files/tausch/Ziel/fremd.txt"
ln -s Ziel "$dir/files/tausch/daneben"
ln -s ../../Ziel "$dir/files/tausch/mit Link/tief/fern"
echo "read only" > "$dir/files/readonly/info.txt"
chown -R "$user" "$dir/files" "$dir/dav" "$dir/lock"
chmod 755 "$dir"

cat > "$dir/smb.conf" <<END
[global]
workgroup = SCHULE
server role = standalone server
smb ports = 1445
bind interfaces only = yes
interfaces = lo
disable netbios = yes
private dir = $dir/samba/private
lock directory = $dir/samba/lock
state directory = $dir/samba/state
cache directory = $dir/samba/cache
pid directory = $dir/samba/pid
ncalrpc dir = $dir/samba/ncalrpc
log file = $dir/smbd.log
passdb backend = tdbsam
load printers = no
# The trap of many school servers: an unknown name becomes a guest.
map to guest = Bad User
guest account = nobody
[homes]
path = $dir/files/home/%S
valid users = %S
read only = no
[tausch]
path = $dir/files/tausch
read only = no
[readonly]
path = $dir/files/readonly
read only = yes
[guest]
path = $dir/files/guest
guest ok = yes
read only = yes
END
printf '%s\n%s\n' "$password" "$password" | smbpasswd -c "$dir/smb.conf" -s -a "$user" >/dev/null
smbd -D -s "$dir/smb.conf"

htpasswd -cbB "$dir/htpasswd" "$user" "$password" 2>/dev/null
chmod 644 "$dir/htpasswd"
cat > "$dir/httpd.conf" <<END
ServerName 127.0.0.1
Listen 127.0.0.1:8085
PidFile $dir/httpd.pid
ErrorLog $dir/httpd.log
User $user
Group nogroup
$(for module in mpm_event authn_core authn_file authz_core authz_user auth_basic dav dav_fs dav_lock dir alias; do
    if [ -e "/usr/lib/apache2/modules/mod_$module.so" ]; then echo "LoadModule ${module}_module /usr/lib/apache2/modules/mod_$module.so"; fi
done)
DocumentRoot $dir/dav
DavLockDB $dir/lock/db
Redirect 302 /elsewhere http://localhost:8085/$user
<Directory $dir/dav>
    Dav On
    AuthType Basic
    AuthName Test
    AuthUserFile $dir/htpasswd
    Require user $user
</Directory>
END
apache2 -f "$dir/httpd.conf"
echo "Samba on 1445, WebDAV on 8085"
