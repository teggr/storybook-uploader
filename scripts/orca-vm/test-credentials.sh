#!/usr/bin/env bash
set -euo pipefail

image="${ORCA_BASE_IMAGE:-orca-storybook-base:local}"
id="$(docker run -d "$image")"
trap 'docker rm -f "$id" >/dev/null 2>&1 || true' EXIT

ready=
for _ in $(seq 1 30); do
  if docker exec "$id" python3 /usr/local/libexec/orca-credentials.py ping >/dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 1
done
[ -n "$ready" ] || { docker logs "$id" >&2; echo "Credential broker did not start" >&2; exit 1; }

printf '%s' '{"GH_TOKEN":"dummy-git-token","COPILOT_GITHUB_TOKEN":"dummy-copilot-token"}' |
  docker exec -i "$id" python3 /usr/local/libexec/orca-credentials.py set

if printf '%s' '{"GH_TOKEN":"replacement","COPILOT_GITHUB_TOKEN":""}' |
  docker exec -i "$id" python3 /usr/local/libexec/orca-credentials.py set >/dev/null 2>&1; then
  echo "Credential broker allowed credentials to be replaced" >&2
  exit 1
fi

if docker exec -u nobody "$id" python3 -c \
  'import runpy; b=runpy.run_path("/usr/local/libexec/orca-credentials.py"); b["request"]({"action":"get"})' \
  >/dev/null 2>&1; then
  echo "Credential broker allowed an unauthorized user" >&2
  exit 1
fi

docker exec -u orca "$id" sh -c \
  'printf "protocol=https\nhost=github.com\n\n" | git credential fill | grep -qx "password=dummy-git-token"'
docker exec -u orca "$id" sh -c \
  'gh auth token | grep -qx "dummy-git-token" && copilot --version >/dev/null'
docker exec -i -u orca "$id" python3 - <<'PY'
import runpy
import sys
from unittest.mock import patch

module = runpy.run_path("/usr/local/libexec/orca-credentials.py")
with patch.object(sys, "argv", ["copilot", "--version"]), patch.object(module["os"], "execve") as run:
    module["main"]()
    executable, arguments, env = run.call_args.args
    assert executable.endswith("/@github/copilot/npm-loader.js")
    assert arguments == ["copilot", "--version"]
    assert env["GH_TOKEN"] == "dummy-git-token"
    assert env["COPILOT_GITHUB_TOKEN"] == "dummy-copilot-token"
PY
docker inspect "$id" --format '{{json .Config.Env}}' | python3 -c \
  'import json,sys; assert not any("dummy-" in value for value in json.load(sys.stdin))'
docker exec "$id" test ! -e /home/orca/.ssh/environment
echo "Credential broker checks passed."
