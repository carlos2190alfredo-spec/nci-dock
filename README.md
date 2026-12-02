# NCI Dock

Dock táctil para el MacBook Pro: un Xiaomi Redmi 9C, en horizontal o en vertical, muestra qué hacen Claude Code y Codex, las decisiones que esperan, el estado del Mac, la reproducción multimedia, los temporizadores, el clima y los avisos seleccionados.

Consta de dos piezas conectadas solo por la red local:

| Pieza | Tecnología | Carpeta |
|---|---|---|
| **App Android** («NCI Dock») | Kotlin + Jetpack Compose, minSdk 26, objetivo API 35 | `android/` |
| **Auxiliar del Mac** (barra de menús) | Swift + AppKit, Network.framework, CryptoKit | `mac/` |

```
Claude Code / Codex ──hooks oficiales──▶ ncidock-hook ──socket Unix 0600──▶ NCIDock.app ──TCP LAN cifrado──▶ Redmi
                       (JSON stdin)                                          │  métricas, Música, temporizadores
                                                                             └─ Bonjour _ncidock._tcp (puerto 47420)
```

Estado de la entrega: el resultado real de cada función está en [docs/FEATURE_MATRIX.md](docs/FEATURE_MATRIX.md). Decisiones y fuentes: [docs/DECISIONS.md](docs/DECISIONS.md). Modo quiosco: [docs/KIOSK.md](docs/KIOSK.md). Seguridad: [docs/SECURITY.md](docs/SECURITY.md).

---

## 1. Compilar (reproducible)

Requisitos detectados y usados en este Mac (Intel, macOS 26.7.3):
- Xcode 26.5 en `/Applications/Xcode.app` (no hace falta cambiar `xcode-select`: `scripts/env.sh` exporta `DEVELOPER_DIR`).
- OpenJDK 17 Temurin, Gradle 8.10.2 y Android SDK (platform 35, build-tools 35, platform-tools) en carpetas de usuario. `scripts/env.sh` los localiza.

```bash
source scripts/env.sh
```

```bash
./scripts/build-mac.sh --install
```

Compila el paquete Swift en modo release, ejecuta la autoprueba criptográfica (`dockcore-selftest`), crea `build/NCIDock.app`, la firma ad hoc y la instala en `/Applications`.

```bash
cd android && ./gradlew :app:testFullDebugUnitTest :app:assembleFullDebug :app:assembleSideloadDebug :app:assembleFullRelease :app:assembleSideloadRelease
```

Variantes de Android:

| Variante | Para qué | Notas |
|---|---|---|
| `full` | Instalar por USB (`adb install`) | Incluye la lectura de avisos (NotificationListenerService) |
| `sideload` | Instalar desde «Archivos» del teléfono | Sin lectura de avisos: Play Protect bloquea fuera de la tienda las apps con ese permiso |

Artefactos ya compilados: `build/NCIDock.app` y `build/android/NCI-Dock-0.4.1-*.apk`.

**Firma:** el Mac usa firma **ad hoc** (sin certificado, válida solo en este equipo). Los APK usan la **clave de depuración local** del SDK (`~/.android/debug.keystore`, CN=Android Debug), también para las release. No se creó ni publicó ningún certificado.

## 2. Instalar

**Mac.** `./scripts/build-mac.sh --install`. Después, en el icono de NCI Dock de la barra de menús:
1. Integraciones › «Claude Code: instalar hooks» y «Codex: instalar hooks». Por terminal: `/Applications/NCIDock.app/Contents/MacOS/NCIDockHelper --install-hooks all`.
2. En Codex: **Ajustes › Hooks**, revisa y confía en los hooks de NCI Dock. Codex no ejecuta hooks sin confianza.
3. Opcional: «Abrir al iniciar sesión» y «Música y Spotify». Esta última pide el permiso de Automatización en el momento de activarla.
4. Siri: abre los atajos de `mac/Shortcuts/` (doble clic › Añadir). Después di, por ejemplo, «Oye Siri, iniciar enfoque de 25 minutos».

Al recompilar una versión firmada ad hoc, macOS vuelve a preguntar por el Llavero. Responde **«Permitir siempre»** con tu contraseña. Los hooks siguen funcionando mientras tanto.

**Redmi.**
- Con «Instalar vía USB» activo en Opciones de desarrollador (MIUI lo exige y puede pedir la cuenta Mi):

  ```bash
  adb install -r build/android/NCI-Dock-0.4.1-full-debug.apk
  ```

- Sin esa opción: copia el APK `sideload` a Descargas y ábrelo desde «Archivos»:

  ```bash
  adb push build/android/NCI-Dock-0.4.1-sideload-debug.apk /sdcard/Download/
  ```

## 3. Emparejar

1. Mac: menú NCI Dock › **Emparejar dispositivo…** (o `open ncidock://pair`). La ventana muestra un QR, un código manual `XXXX-XXXX-XXXX-XXXX`, las IP del Mac y la huella de su clave. El código vale 5 minutos y admite 3 intentos.
2. Redmi: **Escanear código QR**. Sin cámara, «Buscar el Mac en la red» o escribe la IP y el código.
3. El emparejamiento es una ECDH P‑256 autenticada con el código de un solo uso; el QR fija además la huella del Mac. Cada teléfono recibe su propia credencial: en el Mac se guarda en el Llavero y en el teléfono se cifra con Android Keystore.

**Revocar:** menú › Dispositivos emparejados › «Revocar …». La conexión se corta al instante y el teléfono muestra «Acceso revocado».

## 4. Actualizar

- Mac: `./scripts/build-mac.sh --install` (acepta el Llavero una vez).
- Android: instala el APK nuevo encima del anterior. Se conserva el emparejamiento porque la firma es la misma.
- Hooks: reinstalarlos no duplica entradas; se sustituyen las de NCI Dock y se respetan las tuyas.

## 5. Desinstalar

```bash
./scripts/uninstall.sh
```

Retira los hooks (con copia), cierra y borra la app. Con `--purge` borra además los datos y las claves del Llavero.

En Android: Ajustes › Apps › NCI Dock › Desinstalar. Si activaste el modo escritorio o quiosco, primero vuelve al modo Prueba.

Copias de seguridad de la configuración de los agentes: `~/Library/Application Support/NCIDock/backups/` (una por cada escritura).

## 6. Recuperar el acceso de mantenimiento

- En el tablero, **mantén pulsado el logo** y escribe el PIN. Sin PIN definido, la entrada a Ajustes es directa.
- Pantalla fijada sin propietario de dispositivo: mantén pulsados **Atrás + Recientes**.
- PIN olvidado o pantalla bloqueada en quiosco: procedimiento completo en [docs/KIOSK.md](docs/KIOSK.md).

## 7. Pruebas

```bash
mac/.build/release/dockcore-selftest
```

13 comprobaciones: Base32, ECDH, código erróneo, anti‑repetición, manipulación, HKDF RFC 5869, filtro de privacidad de hooks.

```bash
cd android && ./gradlew :app:testFullDebugUnitTest
```

5 pruebas, incluida la compatibilidad byte a byte con los vectores generados por Swift.

```bash
scripts/measure-android.sh
```

Mide arranque, memoria y fluidez en el teléfono conectado.

## 8. Funciones de la versión 0.2

- **Páginas:** Inicio, Agentes, Sistema, Música, Mandos y Enfoque. En el teléfono, Ajustes permite ocultarlas, reordenarlas, elegir los 4 widgets de Inicio, el tema, la noche cálida y el modo ambiente.
- **Mandos del dock (menú del Mac):** micrófono, silencio, bloqueo, apps y atajos de Atajos. El teléfono solo envía el identificador de un botón que hayas añadido en el Mac.
- **Teclas multimedia y bloqueo:** necesitan Accesibilidad. Menú › Mandos del dock › «Permitir…» y enciende NCIDock en Ajustes del Sistema › Privacidad y seguridad › Accesibilidad. Si el menú no lo marca, borra la entrada antigua y vuelve a concederlo:

  ```bash
  tccutil reset Accessibility com.nciautomation.dock.helper
  ```

  Con la firma ad hoc, cada recompilación que cambie la app invalida este permiso (y vuelve a pedir el Llavero).
- **Próxima reunión:** menú › «Mostrar próxima reunión» (permiso de Calendario). El título queda oculto en el dock salvo que lo actives.
- **Diagnóstico de lecturas del Mac:** `/Applications/NCIDock.app/Contents/MacOS/NCIDockHelper --diag`
- Sistema visual: [docs/design/SISTEMA_VISUAL.md](docs/design/SISTEMA_VISUAL.md).

## 9. Funciones de la versión 0.3

- **Decisiones y preguntas:** se abre una ventana en el dock (y otra flotante en el Mac). En Claude se pueden aprobar permisos y planes y responder preguntas. En Codex solo permisos, y por defecto solo con el Mac inactivo; menú › Integraciones › «Retener SIEMPRE…» lo cambia. Codex no admite responder preguntas.
- **Sobre otras apps del teléfono:** Ajustes del dock › Ventana de decisiones › conceder «Mostrar sobre otras apps»; en MIUI, además, «Mostrar ventanas emergentes en segundo plano».
- **Razonamiento:** el nivel de Claude se ve en cada sesión. Tocarlo permite escribir `/effort …` en la ventana activa del Mac (con el control remoto). No es una integración oficial.
- **Cable:** depuración USB activa y menú › Conexión › «Cable USB». Usa el `adb` de `~/Library/Android/sdk`.
- **Bluetooth:** 1) vincula Mac y teléfono; 2) menú del Mac › Conexión › «Bluetooth» (permite Bluetooth si macOS pregunta); 3) dock › Ajustes › «Usar Bluetooth como respaldo» › «Elegir el Mac vinculado»; 4) para probarlo, desactiva el cable en el dock y apaga el Wi‑Fi. El emparejamiento inicial siempre es por Wi‑Fi o cable.
- **Apps:** abrir, minimizar, ocultar y cerrar (cierre normal; no hay forzar salida).
- **Control remoto:** menú › «Activar control remoto». «Permanente» no caduca, se reanuda tras desbloquear o despertar y arranca con la sesión. Con el Mac bloqueado no admite órdenes.
- **Avisos del Mac (experimental):** menú › Integraciones. Solo los emergentes visibles; no los silenciados ni el historial.
- **Firma:** `build-mac.sh` usa la identidad local «NCI Dock Local Signing» del Llavero si existe (autofirmada, no publicada). Para quitarla: Acceso a Llaveros › Mis certificados › borrar.

## 10. Funciones de la versión 0.4

- **Límites:** widget en Inicio y panel en Agentes. Claude se lee con `/usage` (requiere haber iniciado sesión una vez con «Iniciar sesion Claude.command»); Codex con su `app-server`. NCI Dock no lee credenciales.
- **Sesiones:** botón «⚙ Sesión» (en cada agente y en la ventana de decisiones): modelo, esfuerzo, compactar, control remoto, Mac despierto. Actúa sobre la conversación **abierta** en la app.
- **Modos:** al aprobar un permiso de Claude se puede elegir el modo. Cambiarlo en cualquier momento, u «omitir permisos», exige activar en el Mac «Cambiar modo desde el dock».
- **Apps › Todas las apps:** tocar abre; mantener pulsado fija como favorita.
- **Reproductor:** muestra qué app suena. «Saltar anuncio / intro / resumen» aparece cuando el botón está en la página del navegador. Nada se salta solo.
- **Energía:** página Mandos; mantener pulsado para confirmar.
- **Inicio automático:** `~/Library/LaunchAgents/com.nciautomation.dock.autostart.plist`. Menú › «Iniciar siempre». No actúa antes de que inicies sesión en el Mac.

## 11. Permiso de 5 días y un solo teléfono (0.5.0)

- **Un solo teléfono.** Emparejar otro sustituye al anterior y corta su conexión. Al actualizar desde 0.4 se conserva el usado más recientemente.
- **Permiso temporal.** Dura 5 días. Apagar o reiniciar el teléfono o el Mac no lo borra ni lo alarga.
- **Al vencer**, el Mac no envía datos ni ejecuta órdenes. El dock muestra «Permiso vencido» y reintenta solo. No hay que volver a emparejar.
- **Renovar:** en el Mac aparece la ventana del sistema (Touch ID o contraseña), o menú › «Autorizar 5 días más…». NCI Dock no recibe la contraseña. El aviso automático sale como mucho cada 10 minutos y nunca con la pantalla bloqueada.
- **Aviso previo:** con menos de 24 h, el dock muestra una franja ámbar. «Renovar en el Mac» solo abre la ventana en el Mac; el teléfono no puede autorizarse.
- **Cortar al momento:** menú › «Bloquear el teléfono ahora».
- **Emparejar** también pide Touch ID o contraseña.

### Firma para que «Permitir siempre» se conserve

La pregunta del Llavero se repetía en cada actualización porque la firma local no tiene identificador de equipo. Con un certificado gratuito **Apple Development**, `build-mac.sh` lo usa automáticamente. Lo creas tú: Xcode › Settings › Accounts › añadir tu Apple ID › Manage Certificates › + › Apple Development. Caduca al año. La primera instalación con la firma nueva vuelve a pedir los permisos una vez.

## 12. Cambiar de Wi‑Fi (0.5.1)

El teléfono no necesita volver a emparejarse al cambiar de red: la confianza está en su credencial, no en la IP ni en la Wi‑Fi. Si la última dirección del Mac no responde, busca primero por Bonjour y, si el router lo filtra, explora su subred /24 (solo redes privadas, como máximo una vez por minuto o al cambiar de red). Una dirección nueva se guarda únicamente después de descifrar una trama del Mac emparejado.

No funciona en redes que aíslan a los equipos entre sí (redes de invitados, hoteles, algunas oficinas). Ahí queda el cable USB o Bluetooth. En subredes mayores que /24 la exploración solo cubre el bloque del teléfono.

El permiso de 5 días (sección 11) no cambia: cambiar de red no lo reinicia ni pide autorización.

## 13. Versión 0.6

| Función | Dónde | Notas |
|---|---|---|
| Avisos de límite 80 % y 95 % | Teléfono (Ajustes › Avisos de Claude y Codex) | Un aviso por ventana, nivel y periodo, con la hora de reinicio |
| Aviso de trabajo terminado | Teléfono, mismos ajustes (1, 3 o 10 min; 3 por defecto) | Solo turnos que empezaron con la app del Mac abierta |
| Historial de decisiones | Agentes › «Historial» | Últimas 100 en el Mac (`history.json`, 0600). Si se cerró en la app oficial no se sabe la respuesta |
| Detener al agente | «■» en la tarjeta o en la hoja de sesión | **Experimental.** Pulsa Esc en la conversación abierta en la app de escritorio; no se envía si hay una decisión pendiente |
| Controles según la app | Página Mandos | Zoom, Google Meet, Teams, YouTube, Netflix y VS Code, solo cuando están delante. Requiere Accesibilidad. Si el cursor está en un campo de texto, los atajos de una sola tecla escriben la letra |
| Unirse a la reunión | Mandos y widget de reunión | Desde 10 min antes. El enlace (Zoom, Meet, Teams, Webex por HTTPS) se queda en el Mac. Requiere activar Calendario |
| Diagnóstico | Ajustes › Diagnóstico de la conexión | Medio, IP, respuesta, último error y versiones |
| Actualizar el teléfono | Menú del Mac › «Copiar la app al teléfono por cable…» | Copia el APK a Descargas; la instalación la confirmas en el teléfono. Requiere depuración USB |

Correcciones: la app del Mac ya libera cada conexión que se cierra, y un permiso pendiente ya no se retira cuando termina otra orden de la misma herramienta. Las notificaciones del teléfono ya no incluyen el comando.

`scripts/build-mac.sh` incluye en la app del Mac el APK `sideload` de la versión indicada en `android/app/build.gradle.kts`: compila primero Android y copia el APK a `build/android/`.

## 14. Versiones 0.6.1 a 0.6.4

- **Compactar:** el Mac envía un segundo Intro para que `/compact` no quede escrito sin enviar. No compacta si hay un permiso o una pregunta pendiente.
- **Windows (beta, 0.7.6):** programa aparte en `windows/` (Go), con panel local en el navegador. **Sin probar en un equipo con Windows**; ver `docs/WINDOWS.md`.
- **Instalación y primer uso (0.7.6):** guía en `docs/INSTALAR.md`; asistente de configuración en el Mac, instalador de una línea (`scripts/instalar-mac.sh`), enlace de emparejamiento y «Primeros pasos» en el teléfono.
- **Licencia y actualizaciones (0.7.5):** código bajo MIT (`LICENSE`, `NOTICE.md`; el nombre y el logotipo de NCI Automation no entran en la licencia). Aviso de versiones nuevas en Android y Mac: `docs/ACTUALIZACIONES.md`. Cómo preparar una versión: `docs/PUBLICAR.md`.
- **ChatGPT y Codex sin hooks (0.7.4, experimental):** el panel Agentes muestra como «Actividad reciente» las conversaciones que cambiaron en las últimas 3 horas, leyendo en solo lectura el catálogo local de la app ChatGPT (`~/.codex/sqlite/codex.db`, no es una interfaz oficial). No indica si siguen en curso. Los títulos no salen del Mac salvo que actives «Mostrar en el dock los títulos…» en Integraciones.
- **✕ en Agentes y Avisos:** quita sesiones inactivas y avisos del Mac solo de las listas del dock. No borra nada en Claude, Codex ni en macOS.
- **Batería:** aviso cuando el Mac baja al 20 % sin cargador (se puede apagar en Ajustes › Avisos).
- **Horas** en formato de 12 horas y **logo** de nciautomation.com (solo el símbolo).
- **Ahorro de batería** (Mandos › Energía del Mac). macOS exige administrador para cambiarlo. Se autoriza una sola vez, en la Terminal del Mac, desde la carpeta del proyecto:

  ```bash
  sudo /bin/sh scripts/permiso-ahorro.sh
  ```

  Para quitar el permiso:

  ```bash
  sudo /bin/sh scripts/permiso-ahorro.sh quitar
  ```

  La acción de bajo consumo de Atajos no es compatible con este Mac (macOS 26.7.3, MacBookPro16,1), por eso no se usa.
