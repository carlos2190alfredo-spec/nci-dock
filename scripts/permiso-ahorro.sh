#!/bin/sh
# NCI Dock: permiso para activar y quitar el ahorro de batería sin contraseña.
#
# Instala en /etc/sudoers.d una regla que permite a TU usuario ejecutar como administrador, sin contraseña,
# solo estas dos órdenes exactas:
#   /usr/bin/pmset -a lowpowermode 0
#   /usr/bin/pmset -a lowpowermode 1
#
# Instalar:  sudo /bin/sh scripts/permiso-ahorro.sh
# Quitar:    sudo /bin/sh scripts/permiso-ahorro.sh quitar
# Ver la regla sin instalar nada (sin sudo):  /bin/sh scripts/permiso-ahorro.sh ver
set -eu
PATH=/usr/bin:/bin:/usr/sbin:/sbin
TARGET=/private/etc/sudoers.d/nci-dock-lowpower
ACTION="${1:-instalar}"

rule() {
    echo "# NCI Dock: solo activar o quitar el ahorro de batería. Quitar con: scripts/permiso-ahorro.sh quitar"
    echo "$1 ALL=(root) NOPASSWD: /usr/bin/pmset -a lowpowermode 0, /usr/bin/pmset -a lowpowermode 1"
}

check_user() {
    case "$1" in
        ""|root|*[!A-Za-z0-9_-]*) echo "No reconozco el usuario «$1». Ejecútalo con sudo desde tu cuenta." >&2; exit 1 ;;
    esac
}

if [ "$ACTION" = "ver" ]; then
    check_user "$(id -un)"; rule "$(id -un)"; exit 0
fi

[ "$(id -u)" = "0" ] || { echo "Hace falta sudo." >&2; exit 1; }

case "$ACTION" in
    quitar)
        rm -f "$TARGET"
        echo "Permiso quitado."
        ;;
    instalar)
        check_user "${SUDO_USER:-}"
        TMP="$(mktemp /private/tmp/nci-lowpower.XXXXXX)"
        trap 'rm -f "$TMP"' EXIT
        rule "$SUDO_USER" > "$TMP"
        # Se valida antes de instalar: una regla mal escrita podría dejar sudo inservible.
        visudo -cf "$TMP" >/dev/null || { echo "La regla no pasó la validación; no se instaló." >&2; exit 1; }
        mkdir -p /private/etc/sudoers.d
        install -m 0440 -o root -g wheel "$TMP" "$TARGET"
        if ! visudo -c >/dev/null; then
            rm -f "$TARGET"
            echo "La configuración completa no pasó la validación; se retiró la regla." >&2
            exit 1
        fi
        echo "Permiso instalado para «$SUDO_USER»: solo activar y quitar el ahorro de batería."
        ;;
    *)
        echo "Uso: sudo /bin/sh scripts/permiso-ahorro.sh [quitar]" >&2; exit 2 ;;
esac
