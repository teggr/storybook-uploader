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

# Tokens arrive as ephemeral container env and are exposed to SSH sessions via ~/.ssh/environment.
install -d -m 0700 -o orca -g orca /home/orca/.ssh
: > /home/orca/.ssh/environment
for v in GH_TOKEN GITHUB_TOKEN COPILOT_GITHUB_TOKEN; do
  [ -z "${!v:-}" ] || printf '%s=%s\n' "$v" "${!v}" >> /home/orca/.ssh/environment
done
chown orca:orca /home/orca/.ssh/environment
chmod 0600 /home/orca/.ssh/environment
if [ -n "${GH_TOKEN:-}${GITHUB_TOKEN:-}" ]; then
  su orca -c "git config --global credential.https://github.com.helper '!gh auth git-credential'"
fi

exec /usr/sbin/sshd -D -e -o PermitUserEnvironment=yes \
  -o PasswordAuthentication=no -o PermitRootLogin=no -o AllowUsers=orca
