#!/usr/bin/env bash
# Switch the live Minecraft resource allowance without a restart.
#   scripts/allowance.sh day    generous: matches compose.yaml and pack/config/DistantHorizons.toml
#   scripts/allowance.sh night  quieter: fewer CPUs and lighter Distant Horizons work
# A deploy always restores the day values from the repo.
set -euo pipefail
container="brainmeth1211-prod"
case "${1:-}" in
  day)   cpus=10; threads=4; ratio=0.75; distance=4096 ;;
  night) cpus=4;  threads=2; ratio=0.4;  distance=2048 ;;
  *) echo "usage: $0 day|night" >&2; exit 2 ;;
esac
docker update --cpus "$cpus" "$container" >/dev/null
for setting in "threading.numberOfThreads $threads" "threading.threadRunTimeRatio $ratio" "generation.maxRequestDistance $distance"; do
  docker exec "$container" rcon-cli "dh config $setting" | grep -v '^$' || true
done
echo "$(date -Is) allowance=$1 cpus=$cpus dh_threads=$threads ratio=$ratio distance=$distance"
