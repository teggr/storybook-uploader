#!/usr/bin/env bash
set -euo pipefail

# Unique host keys per container, kept for that container's lifetime.
ssh-keygen -A >&2

if [ -n "${ORCA_SSH_PUBLIC_KEY:-}" ]; then
  install -d -m 0700 -o orca -g orca /home/orca/.ssh
  printf '%s\n' "$ORCA_SSH_PUBLIC_KEY" > /home/orca/.ssh/authorized_keys
  chown orca:orca /home/orca/.ssh/authorized_keys
  chmod 0600 /home/orca/.ssh/authorized_keys
fi

python3 /usr/local/libexec/orca-credentials.py serve &

exec /usr/sbin/sshd -D -e \
  -o PasswordAuthentication=no -o PermitRootLogin=no -o AllowUsers=orca
