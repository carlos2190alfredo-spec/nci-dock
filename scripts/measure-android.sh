#!/bin/zsh
# Mide arranque en frío, memoria y fluidez de NCI Dock en un dispositivo conectado por ADB.
# Uso: scripts/measure-android.sh [SERIAL]   (sin serial: el primer dispositivo físico)
set -euo pipefail
source "${0:A:h}/env.sh"
S="${1:-$(adb devices | awk 'NR>1 && $2=="device" && $1!~/emulator/{print $1; exit}')}"
P=com.nciautomation.dock
echo "Dispositivo: $(adb -s $S shell getprop ro.product.model | tr -d '\r') · Android $(adb -s $S shell getprop ro.build.version.release | tr -d '\r')"
echo "Versión app: $(adb -s $S shell dumpsys package $P | grep -m1 versionName | tr -d ' \r')"
for i in 1 2 3; do
  adb -s $S shell am force-stop $P; sleep 2
  adb -s $S shell am start -W -n $P/.MainActivity | grep TotalTime
done
sleep 5
adb -s $S shell dumpsys gfxinfo $P reset >/dev/null
echo "Interactúa 20 s con el tablero (abrir Ajustes y volver)…"; sleep 20
adb -s $S shell dumpsys meminfo $P | grep -E 'TOTAL PSS|TOTAL:' | head -1
adb -s $S shell dumpsys gfxinfo $P | grep -E 'Total frames|Janky|50th|90th|99th'
