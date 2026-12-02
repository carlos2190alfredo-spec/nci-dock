#!/bin/zsh
# Crea la clave con la que se firman las versiones públicas de Android. LA EJECUTA QUIEN PUBLICA, en su Mac:
# la contraseña se escribe aquí mismo (keytool la pide) y no se guarda en ningún archivo ni pasa por el asistente.
#
# IMPORTANTE: si pierdes esta clave o su contraseña, nadie podrá actualizar la app sin desinstalarla antes
# (y perder el emparejamiento). Guarda una copia del archivo y de la contraseña fuera de este Mac.
set -euo pipefail
source "${0:A:h}/env.sh"
DIR="$HOME/.nci-dock"; KEY="$DIR/release-key.p12"
[[ -e "$KEY" ]] && { echo "Ya existe $KEY. No se sobrescribe."; exit 1; }
mkdir -p "$DIR"; chmod 700 "$DIR"
echo "keytool te pedirá una contraseña (mínimo 6 caracteres) y tus datos. Los datos aparecen en el certificado."
keytool -genkeypair -v -storetype PKCS12 -keystore "$KEY" -alias ncidock -keyalg RSA -keysize 4096 -validity 10950
chmod 600 "$KEY"
echo
echo "Clave creada: $KEY"
keytool -list -v -keystore "$KEY" -alias ncidock | grep -E "SHA256:|Valid"
cat <<MSG

Para publicar:
  export NCI_KEYSTORE="$KEY"
  read -s "NCI_KEYSTORE_PASSWORD?Contraseña de la clave: "; export NCI_KEYSTORE_PASSWORD
  NCI_REPO=carlos2190alfredo-spec/nci-dock scripts/release.sh
MSG
