# Seguridad

| Amenaza | Control |
|---|---|
| Alguien en la misma Wi‑Fi intenta conectarse | Sin credencial por dispositivo no pasa del saludo. El servidor rechaza orígenes que no sean de red local y cierra en 10 s las conexiones no autenticadas |
| Captura o manipulación del tráfico | AES‑256‑GCM por trama, claves distintas por sentido derivadas por sesión (HKDF con nonces de ambos lados) y contador monotónico contra repeticiones. Autoprueba: repetición y manipulación rechazadas |
| Suplantación durante el emparejamiento | Código de un solo uso de 80 bits, 5 min y 3 intentos, demostrado por ambos lados (HMAC); el QR fija además la huella de la clave del Mac |
| Teléfono perdido | Revocación desde el menú del Mac: corte inmediato y credencial borrada |
| Ejecución remota de comandos (hasta 0.2) | **No existía.** El teléfono solo envía comandos tipados de una lista cerrada: snapshot, decision, open, timer, media, processes, ping. `open` solo abre apps fijas del Mac. `decision` solo resuelve una solicitud pendiente que tiene un hook oficial esperando |
| Aprobación falsa | La decisión solo llega a la sesión y solicitud exactas (id = sesión + hash de la entrada). Hay que confirmarla tras ver la acción completa y el **comando literal**: la descripción del agente se marca como «no verificada». Sin hook esperando, el dock no ofrece Aprobar |
| Clics automatizados o respuestas automáticas | Ninguno. El hook nunca decide por su cuenta: sin decisión humana devuelve «sin decisión» y el agente sigue su flujo normal. Las políticas de permisos existentes no se modifican |
| Otros procesos locales | Socket Unix 0600 en un directorio 0700, con comprobación del uid del par |
| Fuga de datos en registros | Registro acotado (256 KB + 1 rotación) sin tokens, claves, prompts, transcripciones ni contenido de avisos. El hook descarta `prompt`, `transcript_path`, `last_assistant_message` y `tool_response` |
| Exposición a Internet | Ninguna: solo LAN y Bonjour, sin servicios externos (salvo el clima en el teléfono) |
| Copias de seguridad en la nube | `allowBackup=false`; credenciales cifradas con Android Keystore |
| Mandos del dock (0.2) | Lista creada solo en el Mac; el teléfono envía un id. Atajos con `/usr/bin/shortcuts run` sin intérprete de comandos; el dock pide confirmación para bloqueo y atajos; mínimo 0,8 s entre ejecuciones del mismo botón. Quien controle el teléfono emparejado puede pulsarlos |
| Permiso de Accesibilidad (0.2) | Da a la app capacidad de simular teclado en general; el código solo envía 6 teclas multimedia fijas y ⌃⌘Q. Es opcional y revocable |
| Calendario (0.2) | Opcional, solo lee el próximo evento; título oculto por defecto en el dock |
| Estadísticas (0.2) | Nombres de proyecto, duraciones y recuentos en `stats.json` (0600), 14 días |

## Cambios de la 0.3: leer antes de usar

**Desde la 0.3 la garantía «el teléfono no puede ejecutar comandos» deja de cumplirse cuando el control remoto está activo.** Con teclado y ratón se puede abrir Terminal y escribir. Lo pidió el usuario, que además eligió el modo permanente.

| Riesgo | Control actual | Cómo cortarlo |
|---|---|---|
| Teléfono emparejado en manos ajenas con el Mac desbloqueado | Credencial por dispositivo; sin órdenes con el Mac bloqueado o en reposo; icono en la barra de menús | Menú › detener control remoto, o revocar el teléfono |
| Modo permanente | No caduca; el aviso grande solo dura 6 s | Desmarcar «Control remoto permanente» |
| Texto sensible escrito desde el dock | Va cifrado y no se registra | — |
| Cable USB | La depuración USB queda activa: este Mac autorizado tiene acceso ADB al teléfono | Desactivar la depuración USB |
| Bluetooth | Solo dispositivos vinculados; mismo cifrado; no permite emparejar | Menú › Conexión › desmarcar |
| Responder preguntas y aprobar | Solo la solicitud concreta con hook en espera; respuestas validadas (una por pregunta, máx. 1000 caracteres) | Menú › desmarcar «Responder a Claude desde el dock» |
| Ventana del Mac | No roba el foco, sin botón por defecto, ignora clics los primeros 0,6 s | Menú › desmarcar la ventana |
| Avisos del Mac | Solo en memoria (15), nunca en registros; ocultos por defecto en el dock; viajan cifrados | Desmarcar la opción |
| Permiso de Accesibilidad | Amplio por diseño de macOS | Ajustes del Sistema › Accesibilidad |
| Identidad de firma local | Clave privada solo en el Llavero; quien pueda usarla podría firmar un binario que herede los permisos de NCI Dock | Borrarla del Llavero |

No hubo revisión de seguridad independiente de la 0.3.

## Cambios de la 0.4

| Riesgo | Control actual |
|---|---|
| Cambiar el modo de permisos desde el teléfono | Modos normales solo junto a una aprobación (lista cerrada, validada en el Mac). «Omitir permisos» y el menú de modos requieren habilitarse en el Mac, con aviso crítico. **Con el control remoto activo el teléfono puede pulsar cualquier cosa, incluido ese menú en la app** |
| Escribir `/compact` o `/remote-control` en la ventana equivocada | Solo si la app quedó en primer plano; no se garantiza que el cursor esté en el cuadro de texto. `/remote-control` expone la sesión a tu app de Claude en el celular |
| Apagar o reiniciar desde el teléfono | Pulsación mantenida en el dock; cierre normal; permiso de Automatización de macOS. Sin confirmación en el Mac (decisión del usuario) |
| Abrir apps | Solo las de la lista que construye el Mac, por identificador |
| Botones de saltar | Solo coincidencias exactas o la clase propia del reproductor; clic real únicamente tras tu toque. Para leer la página, NCI Dock activa el modo de accesibilidad de Chrome (puede aumentar su consumo) |
| Consulta de límites | Ejecuta las herramientas con tu sesión, con los hooks desactivados. El texto de `/usage` no se guarda; solo porcentajes y reinicios |
| Sesión de Claude Code en el Mac | El inicio de sesión que hiciste queda guardado por Claude Code. Para cerrarlo: `claude auth logout` |

## Cambios de la 0.5: permiso temporal

| Riesgo | Control | Límite |
|---|---|---|
| Teléfono olvidado o robado semanas después | El permiso vence a los 5 días; renovar exige Touch ID o contraseña en el Mac | Dentro de los 5 días sigue siendo válido: usa «Bloquear el teléfono ahora» o «Revocar» |
| Varios teléfonos con acceso | Solo existe una credencial; emparejar otra elimina la anterior | — |
| Alguien con el Mac abierto muestra un código y empareja su teléfono | Mostrar o renovar el código exige autenticación del propietario | — |
| Atrasar el reloj para alargar el permiso | Se rechaza si el reloj queda antes de la autorización o si el plazo guardado supera 5 días | Atrasarlo dentro del propio plazo no se detecta; requiere control de administrador del Mac |

El plazo lo comprueba el Mac en cada orden recibida, antes de cada envío y cada 15 s. La fecha se guarda en el Llavero junto a la credencial.

## Cambios de la 0.5.1: otras redes Wi‑Fi

- El teléfono puede probar el puerto de NCI Dock en su subred privada /24. A un equipo con ese puerto abierto solo le envía el saludo (identificador del dispositivo, no secreto, y un número aleatorio); la clave nunca sale.
- Una dirección descubierta se guarda solo si desde ella llega una trama que se descifra con la credencial del dispositivo.
- Una respuesta «revocado» desde una dirección recién descubierta se ignora, para que otro Mac con NCI Dock no deje el teléfono bloqueado.

## Cambios de la 0.6

- Órdenes nuevas del teléfono, todas de lista cerrada: `history`, `context` (id de perfil y de botón; el Mac elige la tecla y comprueba que esa app siga delante), `join` (sin parámetros), `session`/`interrupt`.
- `join` abre solo el enlace que el Mac extrajo del próximo evento, de Zoom, Meet, Teams o Webex por HTTPS y sin usuario en la URL. Una invitación puede traer el enlace de una reunión ajena en esos servicios: la app de videollamada sigue pidiendo confirmar la entrada según su configuración.
- El historial guarda en disco el resumen de cada solicitud (hasta 120 caracteres), con un filtro que oculta credenciales reconocibles. **No garantiza ocultar cualquier secreto.**
- `appVersion` que informa el teléfono solo se muestra en el menú y se valida por formato.

## Cambios de la 0.6.4: ahorro de batería

- Regla opcional `/etc/sudoers.d/nci-dock-lowpower`, instalada por la persona con su contraseña (`scripts/permiso-ahorro.sh`; la valida con `visudo` antes y después).
- Permite sin contraseña **solo** `/usr/bin/pmset -a lowpowermode 0` y `... 1`, como root. No cubre otras órdenes ni otros argumentos.
- Riesgo aceptado: **cualquier proceso del mismo usuario** puede activar o quitar el ahorro de batería sin contraseña.
- El teléfono solo envía `lowpower` con nivel 0 o 1; el Mac usa `sudo -n` con argumentos fijos. NCI Dock no pide ni guarda la contraseña.
- Se quita con `sudo /bin/sh scripts/permiso-ahorro.sh quitar`. Desinstalar la app no borra la regla.

## Endurecimiento posterior a la 0.7.10 (revisión de seguridad)

Revisión defensiva del código del Mac, de Android y de Windows, hecha por lectura y por pruebas automáticas. **No es una auditoría independiente ni una certificación**, y ningún software es «imposible de hackear»: lo que sigue son defectos reales que se encontraron y se corrigieron, y los límites que quedan.

| Hallazgo | Corrección |
|---|---|
| **Permitir desde un aviso o un widget aprobaba un comando que se veía recortado** (el Mac recorta el resumen a 160 caracteres: lo peligroso podía ir al final) | El aviso y el widget ofrecen **Permitir** solo si lo que se ve es la acción entera (comando o dirección de una sola línea y hasta 90 caracteres, para que quepa entero en el widget). En cualquier otro caso solo **Rechazar** y abrir el dock, donde se ve la acción completa. Se aplica también al recibir el toque |
| Un QR o un enlace `ncidock://pair` podía emparejar con un equipo ajeno sin comprobar su identidad | La huella del Mac es **obligatoria** en el enlace y en el QR; el escáner usa la misma validación y el mismo diálogo de confirmación que un enlace |
| Cualquier equipo de la Wi‑Fi podía anular el código de emparejamiento abriendo 3 conexiones | Los intentos se gastan solo cuando una **prueba de código falla** (5 como máximo), no al abrir una conexión |
| Sin tope de conexiones sin autenticar | Tope de 24 en el Mac y de 64 en Windows |
| Windows: otro proceso podía ocupar el puerto del hook, recibir el código y contestar «allow» | El hook ya **no envía el código**: demuestra conocerlo con un HMAC y exige otro HMAC en la respuesta; sin él se descarta. `hook.json` se borra al cerrar la app (solo el propio) y la lectura antes de autenticar tiene tope |
| Windows: tramas cifradas escritas fuera de orden cortaban la sesión | El sellado y la escritura van bajo un único bloqueo |
| Windows: el instalador aceptaba direcciones del tipo `http://127.0.0.1:@otro-host/` | La dirección se analiza como URL: HTTPS siempre (HTTP solo hacia este equipo), sin usuario y en el mismo servidor que el manifiesto |
| Windows: al instalar los hooks se podían alterar enteros grandes del `settings.json` de la persona o sobrescribir un `hooks` con forma inesperada | Se conservan los números tal cual y, con forma inesperada, no se modifica nada |
| Mac: copias de seguridad de la configuración de los agentes con permisos abiertos y sin límite | Permisos 0600, directorio 0700 y solo las 20 más recientes |
| Mac: registro con saltos de línea de datos externos; ruta de socket demasiado larga; comilla simple en la ruta del hook | Saneado, comprobación de longitud y escape |
| Avisos secundarios del teléfono visibles en pantalla bloqueada | Contenido privado con versión pública genérica |
| La firma de publicación podía caer en la clave de depuración | `scripts/release.sh` exige la clave y Gradle se niega a firmar con la de depuración |
| CI con permisos amplios y acciones sin fijar | Permisos de solo lectura, acciones fijadas por commit, Dependabot |

**Límites conocidos que NO se han cambiado** (decisión o coste): un equipo de la misma red sigue pudiendo molestar (llenar los topes de conexiones o gastar los 5 intentos de un código con pruebas erróneas), aunque no consigue acceso: se repite el código desde el menú del Mac; la integridad de las actualizaciones depende de HTTPS y de la huella del mismo manifiesto, sin firma independiente (la app nunca instala sola); los permisos `0600` de Go no valen en Windows y dependen de la ACL de `%LOCALAPPDATA%`; el panel de Windows lleva su código en la URL local; con el teléfono emparejado y vigente, quien lo tenga puede aprobar cualquier solicitud que cumpla las reglas anteriores; el comportamiento real en Windows y el instalador de PowerShell siguen **sin probarse en un equipo real**.

Para avisar de una vulnerabilidad: ver [.github/SECURITY.md](../.github/SECURITY.md).
