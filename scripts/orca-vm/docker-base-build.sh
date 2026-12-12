#!/usr/bin/env bash
# Builds the base image (sshd, JDK 17, git, gh, Copilot CLI). Run by hand; no secrets involved. Auth is injected per container by docker-create.sh.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
base_image="${ORCA_BASE_IMAGE:-orca-storybook-base:local}"
docker build -t "$base_image" "$here/docker" >&2
echo "{\"baseImage\":\"$base_image\"}"
