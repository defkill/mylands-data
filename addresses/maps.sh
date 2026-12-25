#!/usr/bin/env bash
# maps.sh <regions.tsv> <folder>: the maps the regions are in, from download.openstreetmap.fr, two at a time, each checked by its sum.
set -euo pipefail
export base=https://download.openstreetmap.fr/extracts/europe/ukraine
mkdir -p "$2"

# One map: taken up where the connection broke off; from the start again if its sum is another, as when it was renewed meanwhile.
one() {
  local f=$1/$2.osm.pbf i j sum
  for i in 1 2 3; do
    rm -f "$f"
    for j in 1 2 3 4 5 6 7 8; do
      curl -fsSL -C - --connect-timeout 30 --speed-limit 1000 --speed-time 60 -o "$f" "$base/$2.osm.pbf" && break
      sleep 20
    done
    sum=$(curl -fsSL --retry 5 --retry-delay 20 --max-time 60 "$base/$2.osm.pbf.md5" | cut -c1-32) || continue
    [ "$(md5sum < "$f" | cut -c1-32)" = "$sum" ] && return 0
    echo "$2: not as it is there" >&2
    sleep 30
  done
  return 1
}
export -f one

grep -v '^#' "$1" | cut -f2 | sort -u | xargs -P 2 -I{} bash -c 'one "$0" "$1"' "$2" {}
ls -l "$2"
