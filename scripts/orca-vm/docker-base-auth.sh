#!/usr/bin/env bash
# INTERACTIVE, run by the user in a terminal. Starts a container from the base image, opens a shell
# for `gh auth login`, `gh auth setup-git` and `copilot login`, then commits the authenticated image.
set -euo pipefail
base_image="${ORCA_BASE_IMAGE:-orca-storybook-base:local}"
auth_image="${ORCA_AUTH_IMAGE:-orca-storybook-auth:local}"
name="orca-storybook-auth-$$"
trap 'docker rm -f "$name" >/dev/null 2>&1 || true' EXIT

docker run -d --name "$name" --entrypoint sleep "$base_image" infinity >/dev/null
echo "Inside the shell run: gh auth login --web && gh auth setup-git && copilot login (device flow), then exit." >&2
docker exec -it -u orca "$name" bash -l

docker exec -u orca "$name" gh auth status >&2 || { echo "gh is not authenticated; refusing to commit" >&2; exit 1; }
docker exec -u orca "$name" bash -lc 'test -d ~/.copilot' || { echo "copilot is not logged in; refusing to commit" >&2; exit 1; }
docker exec "$name" bash -c 'rm -f /etc/ssh/ssh_host_*'

docker commit --change='ENTRYPOINT ["/usr/local/bin/orca-docker-ssh-entrypoint"]' --change='CMD []' "$name" "$auth_image" >/dev/null
echo "{\"authImage\":\"$auth_image\"}"
