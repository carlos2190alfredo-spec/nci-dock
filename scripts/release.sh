#!/bin/zsh
# Prepara los archivos de una versión pública en dist/<versión>/. NO publica nada: al final muestra el comando.
#   NCI_REPO=<dueño>/<repositorio>   obligatorio (de ahí salen las direcciones de descarga y del update.json)
#   NCI_KEYSTORE / NCI_KEYSTORE_PASSWORD   clave de firma de Android (scripts/crear-clave-android.sh)
#   --allow-debug-key   solo para ensayos: firma con la clave de depuración y deja el resultado como NO PUBLICABLE
#   NCI_DOWNLOAD_BASE   solo para ensayos locales: sustituye la dirección base de las descargas
set -euo pipefail
ROOT="${0:A:h:h}"; cd "$ROOT"
source scripts/env.sh
DEBUGKEY=0; [[ "${1:-}" == "--allow-debug-key" ]] && DEBUGKEY=1
: "${NCI_REPO:?Falta NCI_REPO=<dueño>/<repositorio>}"
VERSION="$(sed -nE 's/.*versionName = "([^"]+)".*/\1/p' android/app/build.gradle.kts)"
MACV="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' mac/Resources/Info.plist)"
[[ "$VERSION" == "$MACV" ]] || { echo "Las versiones no coinciden: Android $VERSION, Mac $MACV"; exit 1; }
if [[ -z "${NCI_KEYSTORE:-}" ]]; then
  [[ $DEBUGKEY == 1 ]] || { echo "Falta la clave de firma de Android (scripts/crear-clave-android.sh). Para un ensayo: --allow-debug-key"; exit 1; }
  echo "AVISO: firma de depuración. El resultado NO se puede publicar."
elif [[ -z "${NCI_KEYSTORE_PASSWORD:-}" ]]; then
  read -s "NCI_KEYSTORE_PASSWORD?Contraseña de la clave de Android: "; echo; export NCI_KEYSTORE_PASSWORD
fi
[[ -n "${NCI_KEYSTORE:-}" ]] && export NCI_REQUIRE_RELEASE_KEY=1   # Gradle se niega a firmar la publicación con la clave de depuración
[[ -z "$(git status --porcelain)" ]] || echo "AVISO: hay cambios sin guardar en git; la versión no corresponde a un commit."
OUT="dist/$VERSION"; rm -rf "$OUT"; mkdir -p "$OUT" build/android
BASE="${NCI_DOWNLOAD_BASE:-https://github.com/$NCI_REPO/releases/download/v$VERSION}"
MANIFEST_URL="https://github.com/$NCI_REPO/releases/latest/download/update.json"
[[ -n "${NCI_DOWNLOAD_BASE:-}" ]] && MANIFEST_URL="$NCI_DOWNLOAD_BASE/update.json"

echo "== Comprobaciones"; python3 scripts/i18n-check.py
( cd android && ./gradlew --offline -q testSideloadDebugUnitTest testFullDebugUnitTest )
echo "== Android"
( cd android && ./gradlew --offline -q assembleSideloadRelease -PupdateUrl="$MANIFEST_URL" )
cp android/app/build/outputs/apk/sideload/release/app-sideload-release.apk "build/android/NCI-Dock-$VERSION-sideload-release.apk"
cp "build/android/NCI-Dock-$VERSION-sideload-release.apk" "$OUT/NCI-Dock-$VERSION-android.apk"
echo "== Mac (Intel y Apple Silicon)"
NCI_UPDATE_URL="$MANIFEST_URL" scripts/build-mac.sh --universal
ARCHS="$(lipo -archs build/NCIDock.app/Contents/MacOS/NCIDockHelper)"; echo "Arquitecturas: $ARCHS"
[[ "$ARCHS" == *arm64* && "$ARCHS" == *x86_64* ]] || { echo "El binario no es universal"; exit 1; }
ditto -c -k --norsrc --noextattr --keepParent build/NCIDock.app "$OUT/NCIDock-$VERSION-macos.zip"
# Nombres fijos: la dirección «…/releases/latest/download/<nombre>» no cambia de una versión a otra
# (la usan el QR del asistente y la guía de instalación).
cp "$OUT/NCI-Dock-$VERSION-android.apk" "$OUT/NCI-Dock-android.apk"
cp "$OUT/NCIDock-$VERSION-macos.zip" "$OUT/NCIDock-macos.zip"
sed "s#@@MANIFEST_URL@@#$MANIFEST_URL#" scripts/instalar-mac.sh > "$OUT/instalar-mac.sh"; chmod +x "$OUT/instalar-mac.sh"
echo "== Windows (beta)"
NCI_UPDATE_URL="$MANIFEST_URL" scripts/build-windows.sh "$VERSION" | tail -4
cp "dist/windows/NCIDock-$VERSION-windows.zip" "dist/windows/NCIDock-$VERSION-windows-arm64.zip" "dist/windows/NCIDock-windows.zip" "dist/windows/NCIDock-windows-arm64.zip" "$OUT/"
sed "s#@@MANIFEST_URL@@#$MANIFEST_URL#" scripts/instalar-windows.ps1 > "$OUT/instalar-windows.ps1"
echo "== update.json y huellas"
export VERSION BASE OUT DEBUGKEY
python3 - <<'PY'
import hashlib, json, os, pathlib
v, base, out = os.environ['VERSION'], os.environ['BASE'], pathlib.Path(os.environ['OUT'])
def sha(p): return hashlib.sha256(p.read_bytes()).hexdigest()
apk = out / f'NCI-Dock-{v}-android.apk'; zp = out / f'NCIDock-{v}-macos.zip'; wz = out / f'NCIDock-{v}-windows.zip'; wa = out / f'NCIDock-{v}-windows-arm64.zip'
code = int(__import__('re').search(r'versionCode = (\d+)', open('android/app/build.gradle.kts').read())[1])
notes = {}
for lang in ('es', 'en'):
    f = pathlib.Path(f'docs/releases/{v}.{lang}.txt')
    notes[lang] = f.read_text().strip() if f.exists() else ''
m = {'schema': 1, 'version': v, 'notes': notes,
     'android': {'sideload': {'url': f'{base}/{apk.name}', 'sha256': sha(apk), 'versionCode': code, 'size': apk.stat().st_size}},
     'mac': {'url': f'{base}/{zp.name}', 'sha256': sha(zp), 'size': zp.stat().st_size},
     'windows': {'url': f'{base}/{wz.name}', 'sha256': sha(wz), 'size': wz.stat().st_size},
     'windowsArm64': {'url': f'{base}/{wa.name}', 'sha256': sha(wa), 'size': wa.stat().st_size}}
(out / 'update.json').write_text(json.dumps(m, indent=2, ensure_ascii=False) + '\n')
(out / 'SHA256SUMS').write_text(''.join(f'{sha(p)}  {p.name}\n' for p in (apk, zp, wz, wa)))
if not any(notes.values()): print('AVISO: faltan las notas docs/releases/%s.es.txt y .en.txt' % v)
PY
[[ $DEBUGKEY == 1 ]] && touch "$OUT/NO-PUBLICABLE-firma-de-depuracion"
echo; ls -l "$OUT"
if [[ $DEBUGKEY == 0 ]]; then cat <<MSG

Listo para publicar (NO se ha publicado nada). Cuando quieras:
  gh release create v$VERSION $OUT/* --repo $NCI_REPO --title "NCI Dock $VERSION" --notes-file docs/releases/$VERSION.es.txt
MSG
fi
