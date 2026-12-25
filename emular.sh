#!/usr/bin/env bash
set -eo pipefail
cd "$(dirname "$0")"
source android-env.sh
case "${1:-15}" in
    15) avd=Central15; port=5562; gpu=host ;;
    11) avd=Central; port=5560; gpu=swiftshader_indirect ;;
    *) echo "Uso: ./emular.sh [15|11]" >&2; exit 2 ;;
esac
log=".tools/$avd.log"
device() { adb -s "emulator-$port" "$@"; }
adb start-server
if ! adb devices | grep -q "^emulator-$port[[:space:]]"; then
    emulator "@$avd" -port "$port" -no-audio -no-snapshot -gpu "$gpu" -feature -Vulkan > "$log" 2>&1 &
    pid=$!
fi
for i in {1..150}; do
    if [[ "$(device shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
    if [[ -n "${pid:-}" ]] && ! kill -0 "$pid" 2>/dev/null; then tail "$log"; exit 1; fi
    sleep 2
done
[[ "$(device emu avd name | head -1 | tr -d '\r')" == "$avd" ]] || exit 1
device install -r app/build/outputs/apk/debug/app-debug.apk
device shell am start -n br.radio.central/br.radio.MainActivity
if [[ -n "${pid:-}" ]]; then wait "$pid"; fi
