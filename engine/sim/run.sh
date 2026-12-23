#!/usr/bin/env bash
# Build the app's engine for this computer and run it. See README.md.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
app="$root/android/app/src/main"
code="$app/java/com/iqra/quran"

: "${KOTLINC:=kotlinc}" "${JAVA:=java}"
: "${ANDROID_JAR:=${ANDROID_HOME:-/nonexistent}/platforms/android-36/android.jar}"
: "${APP_CLASSES:?the app as compiled: the classes directory, and R.jar if it is separate}"
: "${LIBS:?the libraries the app is compiled with, as a classpath}"
[ -f "$ANDROID_JAR" ] || { echo "no android.jar at $ANDROID_JAR" >&2; exit 2; }

out="${SIM_OUT:-$root/engine/sim/out}"
fakes="$out/fakes"        # stand-ins the engine is compiled against
phone="$out/phone"        # stand-ins it only meets when it runs
engine="$out/engine"

# The only changes to the app's source: whose clock, and whose threads.
borrow() { sed -E 's/System\.currentTimeMillis\(\)/sim.Clock.now/g; s/Dispatchers\.(IO|Main|Default)/sim.Clock/g' "$1" > "$2"; }

if [ "${REBUILD:-}" ] || [ ! -d "$engine" ] || [ -n "$(find "$code" "$here" -name '*.kt' -newer "$engine" -print -quit)" ]; then
  rm -rf "$out"; mkdir -p "$fakes" "$phone" "$engine" "$out/src"
  borrow "$code/audio/SessionWavWriter.kt" "$out/src/SessionWavWriter.kt"
  "$KOTLINC" -nowarn -cp "$LIBS" -d "$fakes" "$here"/fakes/*.kt "$out/src/SessionWavWriter.kt"
  # `android.*` and `org.json` are compiled against the real thing. A Kotlin stand-in
  # is not enough there: `context.filesDir` only means getFilesDir() on a Java class.
  mv "$fakes/android" "$fakes/org" "$phone/"
  rm "$out/src/SessionWavWriter.kt"
  for f in "$code/ui/PracticeViewModel.kt" "$code"/ml/*.kt "$code"/data/*.kt; do borrow "$f" "$out/src/$(basename "$f")"; done
  "$KOTLINC" -nowarn -cp "$fakes:$ANDROID_JAR:$APP_CLASSES:$LIBS" -d "$engine" "$out"/src/*.kt "$here"/*.kt
fi

home=$(mktemp -d)
trap 'rm -rf "$home"' EXIT
"$JAVA" -Xmx1200m -XX:-OmitStackTraceInFastThrow -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 ${SIM_OPTS:-} \
  ${SIM_PYTHON:+-Dsim.python="$SIM_PYTHON" -Dsim.ear="$here/ear.py"} ${SIM_MODELS:+-Dsim.models="$SIM_MODELS"} \
  -Dsim.home="$home" -Dsim.assets="$app/assets" -Dsim.records="$root/dashboard/records" \
  -cp "$engine:$phone:$fakes:$APP_CLASSES:$LIBS" MainKt "$@"
