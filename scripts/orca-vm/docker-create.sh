#!/usr/bin/env bash
set -euo pipefail
base_image="${ORCA_BASE_IMAGE:-orca-storybook-base:local}"
repo_url="${ORCA_REPO_URL:-https://github.com/teggr/storybook-uploader.git}"
repo_ref="${ORCA_REPO_REF:-main}"
project_root="/workspace/storybook-uploader"
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
key="$here/.keys/id_ed25519"
known_hosts="${ORCA_KNOWN_HOSTS:-$HOME/.ssh/known_hosts}"

docker image inspect "$base_image" >/dev/null 2>&1 || {
  echo "Missing $base_image: run scripts/orca-vm/docker-base-build.sh first" >&2; exit 1; }

export GH_TOKEN="${GH_TOKEN:-${GITHUB_TOKEN:-$(gh auth token 2>/dev/null || true)}}"
[ -n "$GH_TOKEN" ] || { echo "No git token: set GH_TOKEN/GITHUB_TOKEN or run gh auth login" >&2; exit 1; }

if [ ! -f "$key" ]; then
  mkdir -p "$here/.keys"; chmod 700 "$here/.keys"
  ssh-keygen -q -t ed25519 -N '' -f "$key" >&2
fi
pubkey="$(cat "$key.pub")"

name="orca-$(printf '%s-%s' "${ORCA_RECIPE_ID:-storybook}" "${ORCA_VM_INSTANCE_ID:-$$}" | tr -c 'a-zA-Z0-9_.-' '-' | cut -c1-60)"
docker rm -f "$name" >/dev/null 2>&1 || true
trap 'rc=$?; [ $rc -eq 0 ] || docker rm -f "$name" >/dev/null 2>&1 || true' EXIT

docker run -d --name "$name" -p 127.0.0.1::22 -e "ORCA_SSH_PUBLIC_KEY=$pubkey" "$base_image" >/dev/null
port="$(docker port "$name" 22/tcp | head -n1 | sed 's/.*://')"

broker_ready=
for _ in $(seq 1 30); do
  if docker exec "$name" python3 /usr/local/libexec/orca-credentials.py ping >/dev/null 2>&1; then
    broker_ready=1
    break
  fi
  sleep 1
done
[ -n "$broker_ready" ] || { docker logs "$name" >&2; echo "Credential broker did not start" >&2; exit 1; }

python3 -c 'import json,os,sys; json.dump({
    "GH_TOKEN": os.environ["GH_TOKEN"],
    "COPILOT_GITHUB_TOKEN": os.environ.get("COPILOT_GITHUB_TOKEN", "")
}, sys.stdout)' | docker exec -i "$name" python3 /usr/local/libexec/orca-credentials.py set

for _ in $(seq 1 30); do
  hostkey="$(docker exec "$name" cat /etc/ssh/ssh_host_ed25519_key.pub 2>/dev/null | awk '{print $1" "$2}')" && [ -n "$hostkey" ] && break
  sleep 1
done
[ -n "${hostkey:-}" ] || { docker logs "$name" >&2; echo "sshd did not start" >&2; exit 1; }

endpoint="[127.0.0.1]:$port"
mkdir -p "$(dirname "$known_hosts")"; touch "$known_hosts"
ssh-keygen -q -R "$endpoint" -f "$known_hosts" >/dev/null 2>&1 || true
printf '%s %s\n' "$endpoint" "$hostkey" >> "$known_hosts"

ssh_opts=(-i "$key" -p "$port" -o IdentitiesOnly=yes -o BatchMode=yes -o StrictHostKeyChecking=yes -o UserKnownHostsFile="$known_hosts")
for _ in $(seq 1 30); do ssh "${ssh_opts[@]}" orca@127.0.0.1 true 2>/dev/null && break; sleep 1; done

remote_sync='set -euo pipefail
  export GIT_TERMINAL_PROMPT=0
  [ -d "$project_root/.git" ] || git clone "$repo_url" "$project_root"
  cd "$project_root" && git fetch origin "$repo_ref" && git checkout -B "$repo_ref" FETCH_HEAD'
ssh "${ssh_opts[@]}" orca@127.0.0.1 "$(printf 'project_root=%q repo_url=%q repo_ref=%q bash -lc %q' \
  "$project_root" "$repo_url" "$repo_ref" "$remote_sync")" >&2

python3 -c 'import json,sys
port,key,root,rid=sys.argv[1:]
print(json.dumps({"schemaVersion":1,"connection":{"type":"ssh","projectRoot":root,"target":{
  "label":"storybook-docker","host":"127.0.0.1","port":int(port),"username":"orca","identityFile":key,"identitiesOnly":True}},
  "userData":{"provider":"docker","resourceId":rid}}))' "$port" "$key" "$project_root" "$name"
