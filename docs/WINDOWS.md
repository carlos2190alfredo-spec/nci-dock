# NCI Dock para Windows (BETA)

> **Estado honesto:** esta versión **no se ha probado todavía en un equipo con Windows**. Se escribió y se probó en un
> Mac: el protocolo y la lógica se verificaron de verdad (ver abajo) y los programas de Windows se **compilan**, pero
> nadie los ha ejecutado en Windows. Úsala como beta y avisa de lo que falle.

## Qué es
Un programa nativo (Go, un solo `.exe`, sin instalar nada más) que hace en Windows lo que la app del Mac hace en macOS:
habla con el teléfono por la red local, cifrado, y muestra el estado de Claude Code y Codex. Se maneja desde un **panel
local en el navegador** (solo en este equipo, no hay icono en la bandeja todavía).

## Qué incluye
- Emparejamiento con QR o código de un solo uso (5 min, 3 intentos), cifrado de extremo a extremo, permiso temporal de
  5 días, un solo teléfono, revocación. Las claves se guardan protegidas con DPAPI de Windows.
- Estado de **Claude Code** y **Codex** con sus hooks oficiales: sesiones, permisos y preguntas. Los permisos de Claude
  se pueden aprobar o rechazar desde el dock; los de Codex solo si lo activas. Nunca se aprueba nada solo.
- Métricas: procesador, memoria, batería, disco, tiempo encendido.
- Teclas multimedia, volumen (+ / − / silenciar), bloquear pantalla, mantener despierto; suspender, reiniciar y apagar
  solo si lo activas en el panel.
- Temporizadores y Pomodoro. Español e inglés (los mismos archivos de traducción que el Mac y el teléfono).
- Anuncio en la red (mDNS) para que el teléfono lo encuentre, y aviso de versiones nuevas (mismo `update.json`).

## Qué NO incluye todavía
Control remoto del ratón y el teclado, apps abiertas y lanzador, límites de uso de Claude/Codex, actividad reciente de
ChatGPT, calendario, avisos del sistema, conexión por USB y Bluetooth, icono en la bandeja, firma de código (Windows
SmartScreen avisará la primera vez). En el teléfono, algunos textos todavía dicen «Mac».

## Instalar
Una línea en PowerShell (ver `docs/INSTALAR.md`; elige sola x64 o ARM64) o descargar `NCIDock-windows.zip` (x64) o `NCIDock-windows-arm64.zip` (ARM64), descomprimirlo y abrir `ncidock.exe`.
Se abre el panel en el navegador. Para abrirlo de nuevo, vuelve a ejecutar `ncidock.exe`.

## Seguridad
- El panel solo escucha en `127.0.0.1`, con un código aleatorio por ejecución, comprobación del encabezado `Host` y
  `Origin`, y un encabezado propio en cada acción: una página web cualquiera no puede accionarlo.
- Los hooks hablan con la app por un puerto local protegido con otro código aleatorio guardado en un archivo de tu usuario.
- No hay terminal remota ni ruta que ejecute órdenes enviadas por el teléfono: solo una lista cerrada de acciones.
- Diferencia con el Mac: allí «mostrar el código» y «autorizar 5 días» piden Touch ID o contraseña; aquí basta con
  tener el panel abierto en tu sesión de Windows (no hay una verificación equivalente todavía).

## Qué se verificó (en macOS, con Go)
- El cifrado coincide byte a byte con el del Mac y el teléfono (vectores fijos).
- La app Android real, en el emulador, se emparejó con este programa (con comprobación de huella y prueba mutua),
  recibió datos, mostró sesiones creadas por el hook, y una aprobación hecha en el teléfono llegó al hook con la
  misma salida que produce el Mac.
- El generador de QR se comprobó descodificando 12 imágenes con un lector de QR real.
- El paquete mDNS lo descubrió y resolvió `dns-sd` de macOS.
- 32 pruebas automáticas (`go test ./...`); los `.exe` de 64 bits se generan con `scripts/build-windows.sh`.

## Qué falta verificar en Windows
Arranque del `.exe`, DPAPI, que Claude Code y Codex ejecuten los hooks con rutas de Windows (se escriben con `/`; hay
informes de fallos de hooks en Windows en esas herramientas), teclas multimedia, bloqueo, suspensión, inicio
automático (clave `Run` del usuario), el anuncio mDNS junto al servicio DNS de Windows, el instalador `instalar-windows.ps1`
y el comportamiento de SmartScreen.

## Compilar
`scripts/build-windows.sh` (necesita Go). Genera `dist/windows/NCIDock-windows.zip`. En un PC con Windows:
`cd windows && go test ./... && go build ./cmd/ncidock ./cmd/ncidock-hook`.
