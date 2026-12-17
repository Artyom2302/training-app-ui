#!/usr/bin/env bash
# Copies every debug record kept on the phone into debug_dumps/<time>/ next to this script's
# parent folder. The phone must be connected by USB with USB debugging on, and the debug build
# of the app installed: the records are private to the app and only a debug build lets them out.
#
#   tools/pull_debug.sh              every record
#   ADB=/path/to/adb tools/pull_debug.sh
set -euo pipefail
export MSYS_NO_PATHCONV=1

PACKAGE="${PACKAGE:-com.example.kbell}"
if [ -z "${ADB:-}" ]; then
  if command -v adb >/dev/null 2>&1; then
    ADB=adb
  elif [ -x "$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" ]; then
    ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
  else
    echo "adb is not found: set ADB=/path/to/adb" >&2
    exit 1
  fi
fi

if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "No phone is connected, or USB debugging is not allowed for this computer." >&2
  exit 1
fi

OUT="$(cd "$(dirname "$0")/.." && pwd)/debug_dumps/$(date +%Y%m%d_%H%M%S)"
mkdir -p "$OUT"

# The whole command is one argument, so the phone's shell keeps the quotes.
"$ADB" exec-out "run-as $PACKAGE sh -c 'cd files/debug 2>/dev/null && tar -cf - .'" > "$OUT/records.tar"

if [ ! -s "$OUT/records.tar" ]; then
  rm -f "$OUT/records.tar"
  rmdir "$OUT" 2>/dev/null || true
  echo "The app has no debug records yet. Do an exercise with the debug mode on first."
  exit 0
fi

tar -xf "$OUT/records.tar" -C "$OUT"
rm "$OUT/records.tar"
echo "Records copied to $OUT"
for record in "$OUT"/*/; do
  name="$(basename "$record")"
  stills=0
  if [ -d "$record/frames" ]; then
    stills="$(ls "$record/frames" | wc -l)"
  fi
  if [ -f "$record/report.txt" ]; then
    echo "  $name: report $(wc -c < "$record/report.txt") bytes, stills $stills"
  else
    echo "  $name: no report (an unfinished record), stills $stills"
  fi
done
