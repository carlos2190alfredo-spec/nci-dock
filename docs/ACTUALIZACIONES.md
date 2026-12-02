# Actualizaciones

## Cómo funciona
Cada versión publicada en GitHub lleva adjunto un archivo `update.json`. La app del teléfono y la del Mac lo
leen al abrir y cada 12 horas (se puede apagar en Ajustes / en el menú). Si hay una versión mayor:

- **Android:** en Ajustes › Actualizaciones aparece «Hay una versión nueva» y la etiqueta «↑ Nueva versión» junto al
  botón de ajustes. «Descargar» baja el APK, comprueba su huella SHA-256 y lo guarda en Descargas. La persona lo
  abre desde Archivos y confirma: Android solo acepta la actualización si está firmada con la misma clave que la
  instalada, y la app **nunca instala sola**.
- **Mac:** el menú muestra «⬆ Hay una versión nueva». «Descargar» baja el .zip a Descargas, comprueba la huella y
  lo muestra en Finder con los pasos para reemplazar la app. **No se reemplaza sola**: la app no está notarizada
  por Apple y un reemplazo automático reiniciaría los permisos de macOS.

## Privacidad
Solo se pide `update.json` (y, si la persona lo ordena, el archivo de la versión) a GitHub. No se envía ningún dato
de la persona ni del equipo; GitHub ve la dirección IP, como en cualquier descarga.

## Formato de `update.json` (esquema 1)
```json
{ "schema": 1, "version": "0.8.0",
  "notes": { "es": "…", "en": "…" },
  "android": { "sideload": { "url": "https://github.com/<dueño>/<repo>/releases/download/v0.8.0/NCI-Dock-0.8.0-android.apk", "sha256": "<64 hex>", "versionCode": 25 } },
  "mac": { "url": "https://github.com/<dueño>/<repo>/releases/download/v0.8.0/NCIDock-0.8.0-macos.zip", "sha256": "<64 hex>" } }
```
Reglas que aplican las apps: solo HTTPS; las descargas deben estar en la misma publicación que el manifiesto
(`…/releases/…`); versión con formato `n.n[.n[.n]]`; huella de 64 caracteres hexadecimales; esquema desconocido o
archivo mal formado = se ignora. Lo genera `scripts/release.sh`.

## Límites conocidos
- La autenticidad del `update.json` depende de HTTPS y de la cuenta de GitHub del propietario (activar verificación
  en dos pasos). En Android la firma del APK es la garantía final. En el Mac, la huella solo protege contra una
  descarga dañada o cambiada, no contra una cuenta comprometida. Un manifiesto firmado con clave propia queda como mejora.
- Ya instalada la versión que trae esta función, las siguientes se avisan solas; **las versiones anteriores a la 0.7.5
  no tienen el aviso** y hay que actualizarlas a mano una vez.
- Si se cambia la clave de firma de Android, las actualizaciones dejan de poder instalarse sobre la anterior.
