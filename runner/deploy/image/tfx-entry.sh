#!/bin/sh
# Entry point of the tfx work image.
#   job:         arguments given  -> exec them
#   interactive: no arguments     -> non-root sshd on $TFX_SSH_PORT, and JupyterLab on
#                                    $TFX_NB_PORT when the runner sets it
#
# sshd does not pass the container environment to login sessions, but the
# HAMi limit variables must reach every process the user starts. They are
# copied into SetEnv so even `ssh host cmd` (no profile) gets them.
set -eu

# Started as root with TFX_UID set (an instance whose user may use sudo): the session user is added to the account
# files of the image, which stay ordinary files so that packages can add their own users, and this script starts
# again as that user. Everything below always runs as the session user. An account of the image that has the same
# name or number (Ubuntu's "ubuntu" is 1000) gives way to the session user.
if [ "$(id -u)" = 0 ] && [ -n "${TFX_UID:-}" ]; then
	login=${USER:-user}
	gid=${TFX_GID:-$TFX_UID}
	sed -i -e "/^$login:/d" -e "/^[^:]*:[^:]*:$TFX_UID:/d" /etc/passwd
	sed -i -e "/^$login:/d" -e "/^[^:]*:[^:]*:$gid:/d" /etc/group
	echo "$login:x:$gid:" >>/etc/group
	echo "$login:x:$TFX_UID:$gid::${HOME:-/tmp}:/bin/bash" >>/etc/passwd
	if [ -f /etc/shadow ]; then
		sed -i -e "/^$login:/d" /etc/shadow
		echo "$login:*:19000:0:99999:7:::" >>/etc/shadow
	fi
	exec setpriv --reuid "$TFX_UID" --regid "$gid" --init-groups "$0" "$@"
fi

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

# JupyterLab next to sshd, as the same (non-root) user, in the home. JUPYTER_TOKEN comes from the
# backend (per instance); the platform's proxy adds it as an Authorization header, so the browser
# never sees it, and Jupyter reads it from the environment, so it is not in `ps`.
# base_url is the instance's path on the notebook host. If Jupyter fails, SSH still works.
if [ -n "${TFX_NB_PORT:-}" ] && [ -n "${JUPYTER_TOKEN:-}" ]; then
	JUPYTER_RUNTIME_DIR=/tmp/jupyter-runtime \
		jupyter lab --no-browser --ip=0.0.0.0 --port="$TFX_NB_PORT" \
		--ServerApp.base_url="${TFX_NB_BASE:-/}" \
		--ServerApp.root_dir="${HOME:-/tmp}" \
		--ServerApp.allow_remote_access=True \
		--ServerApp.trust_xheaders=True \
		--ServerApp.quit_button=False \
		>/tmp/jupyter.log 2>&1 &
fi

exec /usr/sbin/sshd -D -e -f "$d/sshd_config"
