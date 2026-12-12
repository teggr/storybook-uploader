#!/usr/bin/env bash
set -euo pipefail
payload="$(cat)"
resource_id="$(python3 -c 'import json,sys; d=json.loads(sys.argv[1]); print(((d.get("recipeResult") or {}).get("userData") or {}).get("resourceId",""))' "$payload")"
if [ -z "$resource_id" ]; then
  instance="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1]).get("instanceId",""))' "$payload")"
  [ -n "$instance" ] || { echo "No resource or instance id in lifecycle payload" >&2; exit 1; }
  resource_id="orca-$(printf '%s-%s' "${ORCA_RECIPE_ID:-storybook}" "$instance" | tr -c 'a-zA-Z0-9_.-' '-' | cut -c1-60)"
fi
docker rm -f "$resource_id" >&2
