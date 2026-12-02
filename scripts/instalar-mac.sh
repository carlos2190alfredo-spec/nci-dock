#!/bin/sh
# Instala NCI Dock en este Mac: descarga la última versión, comprueba su huella SHA-256 y la deja en Aplicaciones.
# Se ejecuta en Terminal con una sola línea (ver docs/INSTALAR.md). Como lo descarga curl y no el navegador, el
# sistema no marca la app como «descargada de Internet»; sigue sin estar notarizada por Apple, y por eso este
# archivo es corto y legible: léelo antes de ejecutarlo.
set -eu
MANIFEST="${NCI_UPDATE_URL:-@@MANIFEST_URL@@}"   # release.sh sustituye esta dirección al publicar
DEST="${NCI_INSTALL_DIR:-/Applications}"
case "$MANIFEST" in @@*) echo "Este archivo no está preparado: falta la dirección de la versión."; exit 1;; esac
fail() { echo "ERROR: $1" >&2; exit 1; }
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT

echo "Buscando la última versión…"
curl -fsSL --max-time 20 "$MANIFEST" -o "$tmp/update.json" || fail "no se pudo descargar $MANIFEST"
version="$(plutil -extract version raw -o - "$tmp/update.json")" || fail "archivo de versión no válido"
url="$(plutil -extract mac.url raw -o - "$tmp/update.json")" || fail "la versión no incluye el Mac"
sha="$(plutil -extract mac.sha256 raw -o - "$tmp/update.json")" || fail "falta la huella"
case "$url" in https://*|http://127.0.0.1:*|http://localhost:*) ;; *) fail "dirección de descarga no permitida: $url";; esac
case "$sha" in *[!0-9a-f]*|"") fail "huella no válida";; esac
[ "${#sha}" -eq 64 ] || fail "huella no válida"

echo "Descargando NCI Dock $version…"
curl -fSL --progress-bar --max-time 300 "$url" -o "$tmp/app.zip" || fail "falló la descarga"
got="$(shasum -a 256 "$tmp/app.zip" | cut -d' ' -f1)"
[ "$got" = "$sha" ] || fail "la descarga no coincide con la huella publicada; se descartó"

mkdir "$tmp/x"; ditto -x -k "$tmp/app.zip" "$tmp/x" || fail "no se pudo descomprimir"
[ -d "$tmp/x/NCIDock.app" ] || fail "el archivo no contiene NCIDock.app"
# Si ya hay una copia en marcha en esa carpeta, se cierra para reemplazarla.
pkill -f "$DEST/NCIDock.app/Contents/MacOS/NCIDockHelper" 2>/dev/null || true
sleep 1
rm -rf "$DEST/NCIDock.app"
mv "$tmp/x/NCIDock.app" "$DEST/NCIDock.app" || fail "no se pudo copiar a $DEST (¿permisos?)"
xattr -dr com.apple.quarantine "$DEST/NCIDock.app" 2>/dev/null || true
echo "Instalado: $DEST/NCIDock.app (versión $version)"
if [ "${NCI_NO_OPEN:-}" != 1 ]; then open "$DEST/NCIDock.app"; echo "Se abrirá el asistente de configuración."; fi
