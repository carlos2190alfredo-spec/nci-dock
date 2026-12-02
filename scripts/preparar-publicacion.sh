#!/bin/bash
# Prepara una copia limpia del proyecto para publicarla. NO sube nada, NO crea claves ni repositorios.
#   scripts/preparar-publicacion.sh            comprobaciones + copia limpia en dist/publicacion-limpia/
#   scripts/preparar-publicacion.sh --solo-comprobar
# Variables opcionales: NCI_AUTOR (nombre del autor del commit nuevo), NCI_AUTOR_EMAIL (por defecto un correo noreply).
set -u
cd "$(dirname "$0")/.."
ROOT=$(pwd)
SOLO=0; [ "${1:-}" = "--solo-comprobar" ] && SOLO=1
FALLOS=0; AVISOS=0
ok()   { printf '  OK     %s\n' "$1"; }
mal()  { printf '  FALLA  %s\n' "$1"; FALLOS=$((FALLOS+1)); }
aviso(){ printf '  AVISO  %s\n' "$1"; AVISOS=$((AVISOS+1)); }

echo "== Comprobaciones"
if [ -z "$(git status --porcelain)" ]; then ok "árbol de trabajo limpio"
elif [ "${NCI_ENSAYO:-}" = 1 ]; then aviso "hay cambios sin guardar: la copia usa solo lo guardado en el último commit (ensayo)"
else mal "hay cambios sin guardar en git"; fi

V_AND=$(sed -n 's/.*versionName = "\([0-9.]*\)".*/\1/p' android/app/build.gradle.kts | head -1)
V_MAC=$(/usr/libexec/PlistBuddy -c "Print CFBundleShortVersionString" mac/Resources/Info.plist 2>/dev/null)
[ -n "$V_AND" ] && [ "$V_AND" = "$V_MAC" ] && ok "versión Android y Mac coinciden ($V_AND)" || mal "versiones distintas: Android=$V_AND Mac=$V_MAC"
[ -f "docs/releases/$V_AND.es.txt" ] && [ -f "docs/releases/$V_AND.en.txt" ] && ok "notas de versión es/en" || mal "faltan docs/releases/$V_AND.{es,en}.txt"
[ -f LICENSE ] && ok "LICENSE presente" || mal "falta LICENSE"

if git ls-files | grep -Eiq '\.(jks|keystore|p12|pfx|pem|key)$|local\.properties|\.env$'; then mal "hay claves o credenciales versionadas"; else ok "sin claves ni credenciales versionadas"; fi
if git ls-files | grep -Eq '\.exe$|\.apk$|\.zip$'; then mal "hay binarios versionados"; else ok "sin binarios versionados"; fi

if git grep -nIE '/Users/[a-z]|@gmail\.com|@icloud\.com|@outlook\.com' -- . ':!windows/internal/hooks/hooks_test.go' >/dev/null; then
  mal "rutas personales o correos en el texto:"; git grep -nIE '/Users/[a-z]|@gmail\.com|@icloud\.com|@outlook\.com' -- . ':!windows/internal/hooks/hooks_test.go' | head -5
else ok "sin rutas personales ni correos en el texto"; fi

N=$(git log --format='%ae' | grep -vc 'noreply'); [ "$N" -gt 0 ] && aviso "$N commits del historial llevan un correo real: la copia limpia no los incluye" || ok "historial sin correos reales"
[ -n "${NCI_KEYSTORE:-}" ] && [ -f "$NCI_KEYSTORE" ] && ok "clave de firma de Android encontrada" || aviso "falta la clave de firma de Android (NCI_KEYSTORE): créala con scripts/crear-clave-android.sh antes de lanzar"
grep -q 'NCI Automation' LICENSE && aviso "titular de la licencia: «NCI Automation» (confirma que es correcto)"

if [ "$SOLO" = 1 ]; then echo; echo "Fallos: $FALLOS · Avisos: $AVISOS"; [ "$FALLOS" = 0 ]; exit $?; fi
[ "$FALLOS" != 0 ] && { echo; echo "Corrige los fallos antes de preparar la copia."; exit 1; }

echo; echo "== Copia limpia sin historial"
OUT="$ROOT/dist/publicacion-limpia"
rm -rf "$OUT"; mkdir -p "$OUT"
git archive HEAD | tar -x -C "$OUT"
# Quita referencias a las capturas eliminadas en los documentos.
done
if grep -rIE '/Users/[a-z]|@gmail\.com' "$OUT" --exclude=hooks_test.go >/dev/null; then echo "  FALLA  la copia aún contiene datos personales"; exit 1; fi
ok "copia sin datos personales"

AUTOR="${NCI_AUTOR:-NCI Dock}"; EMAIL="${NCI_AUTOR_EMAIL:-noreply@users.noreply.github.com}"
( cd "$OUT" && git init -q -b main && git add -A \
  && GIT_AUTHOR_NAME="$AUTOR" GIT_AUTHOR_EMAIL="$EMAIL" GIT_COMMITTER_NAME="$AUTOR" GIT_COMMITTER_EMAIL="$EMAIL" \
     git commit -q -m "NCI Dock $V_AND" && git log --format='  commit %h por %an <%ae>' )
echo
echo "Listo: $OUT"
echo "Siguiente (lo haces tú o me lo ordenas): crear el repositorio público, subir esta carpeta y lanzar con scripts/release.sh."
echo "Con el correo noreply de GitHub, pon NCI_AUTOR_EMAIL=<id>+<usuario>@users.noreply.github.com antes de ejecutar."
