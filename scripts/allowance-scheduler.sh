#!/bin/sh
# Runs inside the allowance container. Applies the day or night allowance by
# local (UK) time, and again whenever the Minecraft server restarts, since a
# restart or redeploy brings back the day values from compose.yaml.
day_start="${ALLOWANCE_DAY_START:-9}"
night_start="${ALLOWANCE_NIGHT_START:-0}"
container="${ALLOWANCE_CONTAINER:-brainmeth1211-prod}"
applied=""
echo "Allowance schedule: day from ${day_start}:00, night from ${night_start}:00 ($(date +%Z))"
while :; do
  hour=$(date +%H); hour=${hour#0}
  if [ "$night_start" -gt "$day_start" ]; then
    { [ "$hour" -ge "$day_start" ] && [ "$hour" -lt "$night_start" ]; } && mode=day || mode=night
  else
    { [ "$hour" -ge "$day_start" ] || [ "$hour" -lt "$night_start" ]; } && mode=day || mode=night
  fi
  health=$(docker inspect -f '{{.State.Health.Status}}' "$container" 2>/dev/null || echo missing)
  started=$(docker inspect -f '{{.State.StartedAt}}' "$container" 2>/dev/null || echo missing)
  if [ "$health" = healthy ] && [ "$applied" != "$mode $started" ]; then
    /scripts/allowance.sh "$mode" && applied="$mode $started"
  fi
  sleep 60
done
