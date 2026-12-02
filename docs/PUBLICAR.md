# Publicar una versión (guía para quien publica)

Nada de esto se ejecuta solo ni publica sin que tú lo ordenes.

## Una sola vez
1. Crea la clave de firma de Android: `scripts/crear-clave-android.sh` (la contraseña la escribes tú; **haz copia del
   archivo y de la contraseña fuera del Mac**: sin ella nadie podrá actualizar sin desinstalar).
2. Crea el repositorio público en GitHub, activa la verificación en dos pasos y decide el nombre.
3. Revisa antes de subir: el historial de git lleva el correo del autor (usar el correo `noreply` de GitHub o publicar
   un historial nuevo), y las capturas de `docs/` no deben mostrar datos privados.

## En cada versión
1. Sube las versiones (`android/app/build.gradle.kts` y `mac/Resources/Info.plist`: deben coincidir) y escribe las notas
   en `docs/releases/<versión>.es.txt` y `.en.txt`.
2. `export NCI_KEYSTORE=~/.nci-dock/release-key.p12` y `NCI_REPO=carlos2190alfredo-spec/nci-dock scripts/release.sh`
   (pide la contraseña). Genera `dist/<versión>/`: APK de Android, .zip del Mac universal (Intel + Apple Silicon),
   `update.json` y `SHA256SUMS`.
3. Prueba en un teléfono y un Mac limpios.
4. Publica con el comando que imprime el script (`gh release create …`). Que `update.json` esté entre los archivos de
   la versión es lo que activa el aviso a las personas que ya usan la app.

`scripts/release.sh --allow-debug-key` es un ensayo con firma de depuración: deja `NO-PUBLICABLE` en la carpeta.

## Pruebas de actualización sin publicar
Servidor local: `python3 -m http.server 8765 --bind 127.0.0.1` con un `update.json` de versión mayor.
- Mac: `NCIDockHelper --update-selftest http://127.0.0.1:8765/update.json` (busca, descarga y verifica).
- Android (compilación de depuración): `./gradlew assembleSideloadDebug -PupdateUrl=http://10.0.2.2:8765/update.json`.
