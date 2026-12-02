# Modos del dock y recuperación

## 1 · Prueba (activo hoy)
NCI Dock es una app normal: se abre, se cierra y se desinstala como cualquier otra.

## 2 · Escritorio
Ajustes › Modo › «2 · Escritorio» habilita el alias `HomeAlias` (categoría HOME) y abre la elección de pantalla de inicio. Elige NCI Dock: el botón Inicio vuelve al tablero y MIUI no se toca.

**Volver atrás:** Ajustes › Modo › «1 · Prueba» deshabilita el alias, o elige otro inicio en Ajustes de Android › Apps › Apps predeterminadas.

## 3 · Quiosco
### 3a · Sin propietario de dispositivo (no borra nada)
Ajustes › Modo › «3 · Quiosco» pide un PIN de mantenimiento y activa la **fijación de pantalla** de Android, que pide confirmación al usuario.
- **Salir:** mantén pulsados **Atrás + Recientes**, o mantén pulsado el logo en el tablero › PIN.
- **Limitación:** las apps que abras (Claude, ChatGPT) no forman parte de la tarea fijada. Para usarlas hay que salir de la fijación.

### 3b · Quiosco administrado (propietario de dispositivo)
Es la experiencia completa. Solo se permiten NCI Dock, Claude, ChatGPT, Ajustes y el teclado activo; Inicio siempre vuelve al dock y los avisos del sistema siguen visibles.

**Requisito de Android:** `dpm set-device-owner` solo funciona **sin cuentas** en el teléfono. Este Redmi tiene 1 cuenta, según `dumpsys account`.

**No exige borrar el teléfono** si eliminas temporalmente las cuentas. Lo que cambia:
- **Se pierde mientras no haya cuentas:** la sincronización de Google (contactos, fotos, Play Store) y de la cuenta Mi (Find Device, nube Mi). Los datos locales no se borran.
- Al volver a añadir las cuentas, sigue siendo propietario. Algunas apps de Google pueden avisar de «dispositivo administrado».
- Si MIUI se niega («already some accounts» con cuentas ocultas de Xiaomi), la única vía es restablecer a fábrica: **se perdería todo el contenido del teléfono**. **No lo haré sin tu autorización expresa y por separado.**

**Pasos, solo tras tu autorización:**
1. Instala la variante con salida de emergencia por ADB:

   ```bash
   cd android && ./gradlew :app:assembleFullDebug -PkioskSafe
   ```

   ```bash
   adb install -r -t app/build/outputs/apk/full/debug/app-full-debug.apk
   ```

   `testOnly` permite retirar el propietario por ADB sin borrar el teléfono.
2. Define el PIN en Ajustes › Modo y **prueba la salida** con «NCI» mantenido + PIN.
3. Retira las cuentas: Ajustes › Cuentas y sincronización.
4. Activa el propietario:

   ```bash
   adb shell dpm set-device-owner com.nciautomation.dock/.kiosk.DockAdminReceiver
   ```

5. Ajustes › Modo › «3 · Quiosco». Comprueba: llega un aviso, abres Claude o ChatGPT, escribes con el teclado, pulsas Inicio y vuelves al panel.
6. Vuelve a añadir tus cuentas si lo deseas.

**Recuperación:**
- Desde el dock: «NCI» mantenido › PIN › Ajustes › Mantenimiento › «Quitar propietario».
- Por ADB, con la compilación `-PkioskSafe`:

  ```bash
  adb shell dpm remove-active-admin com.nciautomation.dock/.kiosk.DockAdminReceiver
  ```

- Sin PIN ni ADB: Modo seguro de Android (mantén «Apagar» › «Reiniciar en modo seguro»), y desde Ajustes › Apps desactiva NCI Dock como inicio.

**Lo que no se puede evitar:** el logotipo de arranque de Xiaomi y el desbloqueo con PIN o patrón que exige Android tras reiniciar.

## MIUI en este equipo (MIUI 12.0.23, Android 10)
- **Inicio automático y ahorro de batería:** Seguridad › Permisos › Inicio automático › NCI Dock = activado, y Batería › NCI Dock = «Sin restricciones». Sin esto MIUI cierra el servicio en segundo plano.
- **Notificaciones:** MIUI silenció las notificaciones de la app sideload (`muted=4/4` en `dumpsys notification`). Actívalas en Ajustes › Notificaciones › NCI Dock. Mientras tanto, el dock avisa en pantalla y con un tono propio.
- **Instalar vía USB:** Opciones de desarrollador (requiere cuenta Mi). Sin ello, `adb install` se cancela.
