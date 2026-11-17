#!/bin/sh
# Entry point of the tfx work image.
#   job:         arguments given  -> exec them
#   interactive: no arguments     -> non-root sshd on $TFX_SSH_PORT
#
# sshd does not pass the container environment to login sessions, but the
# HAMi limit variables must reach every process the user starts. They are
# copied into SetEnv so even `ssh host cmd` (no profile) gets them.
set -eu

if [ "$#" -gt 0 ]; then
	exec "$@"
fi

d=/run/tfx-sshd
mkdir -p "$d"
chmod 700 "$d"
ssh-keygen -q -t ed25519 -N '' -f "$d/host_ed25519"

setenv=""
for name in $(env | sed -n 's/^\([A-Za-z_][A-Za-z0-9_]*\)=.*/\1/p'); do
	case "$name" in
	HOSTNAME | PWD | OLDPWD | SHLVL | _ | TERM) continue ;;
	esac
	val=$(printenv "$name")
	case "$val" in
	*'"'* | *'
'*) continue ;;
	esac
	setenv="$setenv \"$name=$val\""
done

cat >"$d/sshd_config" <<EOF
Port ${TFX_SSH_PORT:-2222}
ListenAddress 0.0.0.0
HostKey $d/host_ed25519
PidFile $d/sshd.pid
AuthorizedKeysFile /etc/tfx/authorized_keys
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
UsePAM no
PermitRootLogin no
StrictModes no
AllowAgentForwarding no
AllowTcpForwarding local
X11Forwarding no
PermitUserEnvironment no
AcceptEnv LANG LC_*
PrintMotd no
Subsystem sftp internal-sftp
SetEnv$setenv
EOF

exec /usr/sbin/sshd -D -e -f "$d/sshd_config"
