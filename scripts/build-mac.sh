#!/bin/zsh
# Compila NCI Dock para macOS y crea build/NCIDock.app (firma ad hoc, uso local).
# Uso: scripts/build-mac.sh [--install] [--universal]
#   --install    copia a /Applications/NCIDock.app
#   --universal  binario para Macs Intel y Apple Silicon (arm64 + x86_64)
#   NCI_UPDATE_URL=https://github.com/<dueño>/<repo>/releases/latest/download/update.json activa el aviso de actualizaciones.
set -euo pipefail
ROOT="${0:A:h:h}"
source "$ROOT/scripts/env.sh"
INSTALL=0; UNIVERSAL=0
for a in "$@"; do case "$a" in --install) INSTALL=1;; --universal) UNIVERSAL=1;; *) echo "Opción desconocida: $a"; exit 2;; esac; done
cd "$ROOT/mac"
if [[ $UNIVERSAL == 1 ]]; then
  swift build -c release --arch arm64 --arch x86_64
  BIN=".build/apple/Products/Release"
else
  swift build -c release
  BIN=".build/release"
fi
# La autoprueba corre en este equipo: con binario universal se ejecuta la parte que corresponde a su procesador.
"./$BIN/dockcore-selftest"
APP="$ROOT/build/NCIDock.app"
rm -rf "$APP"; mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp Resources/Info.plist "$APP/Contents/Info.plist"
[[ -n "${NCI_UPDATE_URL:-}" ]] && /usr/libexec/PlistBuddy -c "Set :NCIUpdateURL $NCI_UPDATE_URL" "$APP/Contents/Info.plist"
cp "$BIN/NCIDockHelper" "$BIN/ncidock-hook" "$APP/Contents/MacOS/"
mkdir -p "$APP/Contents/Library/LaunchAgents"
cp Resources/com.nciautomation.dock.agent.plist "$APP/Contents/Library/LaunchAgents/"
# La app del teléfono viaja dentro de la del Mac para poder copiarla por cable desde el menú.
PHONE_VERSION="$(sed -nE 's/.*versionName = "([^"]+)".*/\1/p' "$ROOT/android/app/build.gradle.kts")"
PHONE_APK="$ROOT/build/android/NCI-Dock-$PHONE_VERSION-sideload-release.apk"
if [[ -f "$PHONE_APK" ]]; then mkdir -p "$APP/Contents/Resources/phone"; cp "$PHONE_APK" "$APP/Contents/Resources/phone/"
else echo "Aviso: no está compilada la app del teléfono $PHONE_VERSION; el menú no ofrecerá copiarla."; fi
# Traducciones compartidas con el teléfono.
python3 "$ROOT/scripts/i18n-check.py" >/dev/null || { python3 "$ROOT/scripts/i18n-check.py"; exit 1; }
cp -R "$ROOT/i18n/lang" "$APP/Contents/Resources/lang"
# Explicaciones de permisos que muestra macOS: siguen el idioma del sistema.
cp -R Resources/es.lproj Resources/en.lproj "$APP/Contents/Resources/"
[[ -f Resources/AppIcon.icns ]] && cp Resources/AppIcon.icns "$APP/Contents/Resources/"
# Si existe la identidad local «NCI Dock Local Signing» (autofirmada, solo en este Mac) se usa: así macOS
# conserva los permisos (Accesibilidad, Llavero) entre compilaciones. Sin ella, firma ad hoc.
# 1) «Apple Development» (gratuito, creado desde Xcode): incluye identificador de equipo, así que el Llavero
#    recuerda «Permitir siempre» entre versiones. 2) identidad local autofirmada. 3) firma ad hoc.
IDENTITY="-"
APPLE_ID_CERT="$(security find-identity -v -p codesigning | sed -nE 's/.*"(Apple Development: [^"]+)".*/\1/p' | head -1)"
if [[ -n "$APPLE_ID_CERT" ]]; then IDENTITY="$APPLE_ID_CERT"
elif security find-identity -p codesigning | grep -q "NCI Dock Local Signing"; then IDENTITY="NCI Dock Local Signing"; fi
codesign --force --sign "$IDENTITY" "$APP/Contents/MacOS/ncidock-hook"
codesign --force --sign "$IDENTITY" --identifier com.nciautomation.dock.helper "$APP"
echo "Firma: ${IDENTITY%% \(*}"
codesign --verify --strict "$APP" && echo "OK: $APP"
if [[ $INSTALL == 1 ]]; then
  AGENT="gui/$(id -u)/com.nciautomation.dock.autostart"
  # Retirar el registro antiguo, que macOS bloquea tras actualizar la app.
  launchctl bootout "gui/$(id -u)/com.nciautomation.dock.agent" 2>/dev/null || true
  rm -rf /Applications/NCIDock.app && cp -R "$APP" /Applications/NCIDock.app
  pkill -x NCIDockHelper 2>/dev/null || true; sleep 1
  if launchctl print "$AGENT" >/dev/null 2>&1; then launchctl kickstart -k "$AGENT" >/dev/null 2>&1 || true
  else open /Applications/NCIDock.app; fi
  # Comprobar que de verdad quedó corriendo.
  for _ in {1..20}; do pgrep -x NCIDockHelper >/dev/null && break; sleep 1; done
  sleep 8
  if ! pgrep -x NCIDockHelper >/dev/null; then open /Applications/NCIDock.app; sleep 8; fi
  pgrep -x NCIDockHelper >/dev/null || { echo "ERROR: NCI Dock no quedó en ejecución"; exit 1; }
  echo "Instalado y abierto: /Applications/NCIDock.app"
fi
