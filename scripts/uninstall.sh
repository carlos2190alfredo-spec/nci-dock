#!/bin/zsh
# Desinstala NCI Dock del Mac de forma reversible: retira hooks (con copia), quita la app y el inicio automático.
# Los datos (registro, copias de hooks, temporizadores) quedan en ~/Library/Application Support/NCIDock
# salvo que pases --purge. Las claves del Llavero se borran con --purge.
set -euo pipefail
APP=/Applications/NCIDock.app
if [[ -x "$APP/Contents/MacOS/NCIDockHelper" ]]; then
  "$APP/Contents/MacOS/NCIDockHelper" --uninstall-hooks all || true
fi
launchctl bootout "gui/$(id -u)/com.nciautomation.dock.agent" 2>/dev/null || true
launchctl bootout "gui/$(id -u)/com.nciautomation.dock.autostart" 2>/dev/null || true
rm -f "$HOME/Library/LaunchAgents/com.nciautomation.dock.autostart.plist"
osascript -e 'tell application id "com.nciautomation.dock.helper" to quit' 2>/dev/null || true
pkill -x NCIDockHelper 2>/dev/null || true
rm -rf "$APP"
if [[ "${1:-}" == "--purge" ]]; then
  rm -rf "$HOME/Library/Application Support/NCIDock"
  while security delete-generic-password -s com.nciautomation.dock >/dev/null 2>&1; do :; done
  defaults delete com.nciautomation.dock.helper 2>/dev/null || true
fi
echo "NCI Dock retirado del Mac. En Android: Ajustes › Apps › NCI Dock › Desinstalar (o: adb uninstall com.nciautomation.dock)."
# La regla de ahorro de batería pertenece a root: este script no usa sudo.
if [[ -e /private/etc/sudoers.d/nci-dock-lowpower ]]; then
  echo "Queda el permiso de ahorro de batería. Para quitarlo: sudo /bin/sh \"${0:A:h}/permiso-ahorro.sh\" quitar"
fi
