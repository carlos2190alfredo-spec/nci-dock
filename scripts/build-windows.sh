#!/bin/zsh
# Compila NCI Dock para Windows (beta) desde cualquier sistema con Go y crea dist/windows/NCIDock-windows.zip.
# Uso: scripts/build-windows.sh [versión]     (NCI_UPDATE_URL fija la dirección del update.json)
# No hace falta una PC con Windows para compilar; sí para probar el programa (ver docs/WINDOWS.md).
set -euo pipefail
ROOT="${0:A:h:h}"; cd "$ROOT"
VERSION="${1:-$(sed -nE 's/.*versionName = "([^"]+)".*/\1/p' android/app/build.gradle.kts)}"
OUT="$ROOT/dist/windows"; rm -rf "$OUT"; mkdir -p "$OUT/pkg"
# Las traducciones del programa son una copia de i18n/lang: se sincronizan antes de compilar.
python3 scripts/i18n-check.py >/dev/null || { python3 scripts/i18n-check.py; exit 1; }
rm -rf windows/internal/i18n/lang && mkdir -p windows/internal/i18n/lang && cp i18n/lang/*.json windows/internal/i18n/lang/
cd windows
go vet ./... && GOOS=windows go vet ./...
go test ./... 2>&1 | grep -v "no test files"
export GOOS=windows CGO_ENABLED=0
LD="-s -w -X main.version=$VERSION -X main.updateURL=${NCI_UPDATE_URL:-}"
# x64 (la mayoría de los PC) y ARM64 (Surface, portátiles Snapdragon): dos carpetas, dos zips.
for ARCH in amd64 arm64; do
  PKG="$OUT/pkg"; [[ $ARCH == arm64 ]] && PKG="$OUT/pkg-arm64"
  mkdir -p "$PKG"
  GOARCH=$ARCH go build -trimpath -ldflags "-H=windowsgui $LD" -o "$PKG/ncidock.exe" ./cmd/ncidock
  GOARCH=$ARCH go build -trimpath -ldflags "-s -w" -o "$PKG/ncidock-hook.exe" ./cmd/ncidock-hook
done
cat > "$OUT/pkg/LEEME.txt" <<TXT
NCI Dock para Windows $VERSION (BETA, sin probar todavía en un equipo real)

1. Abre ncidock.exe. Se abre un panel en tu navegador (solo en este equipo).
2. Instala la app en el teléfono, empareja con el código QR y conecta Claude Code y Codex desde el panel.
3. Para abrirlo otra vez, ejecuta ncidock.exe de nuevo.

Es gratis y de código abierto (MIT). No está firmado: Windows puede mostrar «SmartScreen» la primera vez
(Más información › Ejecutar de todos modos). Mantén ncidock.exe y ncidock-hook.exe en la misma carpeta.

NCI Dock for Windows $VERSION (BETA, not tested on a real computer yet)
Open ncidock.exe: a panel opens in your browser (this computer only). Install the phone app, pair with the QR
code and connect Claude Code and Codex from the panel. It is free and open source (MIT). It is not signed, so
Windows SmartScreen may warn the first time (More info › Run anyway). Keep both .exe files in the same folder.
TXT

cp "$OUT/pkg/LEEME.txt" "$OUT/pkg-arm64/LEEME.txt"
(cd "$OUT/pkg" && ditto -c -k --norsrc --noextattr . "$OUT/NCIDock-$VERSION-windows.zip")
(cd "$OUT/pkg-arm64" && ditto -c -k --norsrc --noextattr . "$OUT/NCIDock-$VERSION-windows-arm64.zip")
cp "$OUT/NCIDock-$VERSION-windows.zip" "$OUT/NCIDock-windows.zip"
cp "$OUT/NCIDock-$VERSION-windows-arm64.zip" "$OUT/NCIDock-windows-arm64.zip"
(cd "$OUT" && shasum -a 256 "NCIDock-$VERSION-windows.zip" "NCIDock-$VERSION-windows-arm64.zip" | tee SHA256SUMS)
file "$OUT/pkg/ncidock.exe" "$OUT/pkg/ncidock-hook.exe" "$OUT/pkg-arm64/ncidock.exe" "$OUT/pkg-arm64/ncidock-hook.exe" | sed 's#.*/dist/windows/##'
