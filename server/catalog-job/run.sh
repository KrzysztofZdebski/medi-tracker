#!/bin/sh
# Builds the drug catalog now (if missing or BUILD_ON_START is set) and then daily at 05:17 UTC.
# A failed build is logged and the previous files stay in place.
set -eu

CATALOG_DIR=${CATALOG_DIR:-/catalog}
RPL_URL=${RPL_URL:-https://rejestry.ezdrowie.gov.pl/api/rpl/medicinal-products/public-pl-report/6.0.0/overall.xml}
OFF_URL=${OFF_URL:-https://static.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz}
# Supplements extracted from the ~1.5 GB Open Food Facts dump; a private volume, not served publicly.
OFF_CACHE=${OFF_CACHE:-/cache/off-supplements.tsv}

# Best effort: refreshes the supplements cache when it is missing or 7+ days old.
# The caller treats a failure as non-fatal (the previous cache, if any, is still used).
off_refresh() {
  if [ -n "$(find "$OFF_CACHE" -mtime -7 2>/dev/null)" ]; then
    return 0
  fi
  rc=0
  curl -fsSL --retry 3 --retry-delay 60 --max-time 3600 -A "mediTracker-catalog/1.0" \
    -o /tmp/off.csv.gz "$OFF_URL" || rc=1
  if [ "$rc" = 0 ]; then
    python off.py /tmp/off.csv.gz /tmp/off-supplements.tsv || rc=1
  fi
  if [ "$rc" = 0 ]; then
    mv /tmp/off-supplements.tsv "$(dirname "$OFF_CACHE")/.off.tmp" || rc=1
  fi
  if [ "$rc" = 0 ]; then
    mv "$(dirname "$OFF_CACHE")/.off.tmp" "$OFF_CACHE" || rc=1
  fi
  rm -f /tmp/off.csv.gz /tmp/off-supplements.tsv /tmp/off-supplements.tsv.tmp
  return $rc
}

# Every step must succeed or the function fails: `if build` disables `set -e`,
# so failures are propagated explicitly. Publishing happens only after all steps passed.
build() {
  python test_build.py || return 1
  off_refresh || echo "OFF refresh failed, using previous cache if any"
  curl -fsSL --retry 5 --retry-delay 30 --max-time 600 -o /tmp/overall.xml "$RPL_URL" || return 1
  rm -rf /tmp/out
  if [ -f "$OFF_CACHE" ]; then
    python build.py /tmp/overall.xml /tmp/out "$OFF_CACHE" || return 1
  else
    python build.py /tmp/overall.xml /tmp/out || return 1
  fi
  [ -s /tmp/out/leki.sqlite.gz ] && [ -s /tmp/out/version.json ] || return 1
  # database first, then version.json: clients never see a version pointing at an old file
  mv /tmp/out/leki.sqlite.gz "$CATALOG_DIR/.leki.tmp" || return 1
  mv "$CATALOG_DIR/.leki.tmp" "$CATALOG_DIR/leki.sqlite.gz" || return 1
  mv /tmp/out/version.json "$CATALOG_DIR/.version.tmp" || return 1
  mv "$CATALOG_DIR/.version.tmp" "$CATALOG_DIR/version.json" || return 1
  rm -f /tmp/overall.xml
  return 0
}

run_build() {
  echo "$(date -u +%FT%TZ) catalog build starting"
  if (build); then
    echo "$(date -u +%FT%TZ) catalog build ok"
  else
    echo "$(date -u +%FT%TZ) catalog build FAILED, keeping previous files"
  fi
}

seconds_until_next_run() {
  now=$(date -u +%s)
  target=$(date -u -d "$(date -u +%F) 05:17:00" +%s)
  if [ "$target" -le "$now" ]; then
    target=$((target + 86400))
  fi
  echo $((target - now))
}

mkdir -p "$CATALOG_DIR" "$(dirname "$OFF_CACHE")"
# BUILD_ON_START (any non-empty value) forces a build on every container start.
if [ ! -f "$CATALOG_DIR/version.json" ] || [ -n "${BUILD_ON_START:-}" ]; then
  run_build
fi
while true; do
  wait_s=$(seconds_until_next_run)
  echo "$(date -u +%FT%TZ) next build in ${wait_s}s"
  sleep "$wait_s"
  run_build
done
