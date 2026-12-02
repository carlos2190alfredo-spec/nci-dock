# NCI Dock público: decisiones y entregas

Fecha: 2026-12-01. Estado de cada entrega: **pendiente** salvo que se indique otra cosa.

## Decisiones del propietario
| Tema | Decisión |
|---|---|
| Plataformas | Mac y Windows salen juntos, con Android. No hay PC con Windows para probar: Windows saldrá como **beta sin probar en un PC real**. |
| Publicación | Gratis, código abierto, licencia MIT, descargas en GitHub Releases. |
| Gasto | US$0: sin firma de Apple, sin certificado de Windows, cuenta Android gratuita. |
| Idiomas | **Varios idiomas** (ampliado el 2026-12-01). Primero español e inglés; el resto, por confirmar. |

## Decisiones técnicas
1. **No se reescribe el Mac.** La app Swift se conserva. Windows será una app nativa aparte (C#/.NET) que implementa el mismo protocolo; los vectores de cifrado de `dockcore-selftest` sirven de contrato. Descartado: reescribir ambas en un marco multiplataforma (repetiría las ~4.500 líneas que ya funcionan y casi todo lo específico del sistema seguiría siendo nativo).
2. **Actualizaciones sin servidor propio:** archivo `update.json` adjunto a la última versión en GitHub. La app solo lo lee, compara versiones y ofrece actualizar; nunca instala sin que la persona lo confirme.
3. **Autenticidad:** en Android el sistema exige que la actualización tenga la misma firma que la instalada. En el Mac, la integridad se comprueba con SHA-256 y la autenticidad depende de HTTPS y de la cuenta de GitHub (activar verificación en dos pasos). Un manifiesto firmado con clave propia queda como mejora.
4. **Clave de firma de Android:** la crea el propietario (`scripts/crear-clave-android.sh`). Si se pierde, nadie podrá actualizar sin desinstalar.
5. **Traducciones compartidas:** `i18n/lang/<código>.json`, un archivo por idioma para las tres apps; el texto en español es la clave y `tr("…", dato)` lo traduce. Idioma automático según el equipo, elegible a mano; si no hay traducción del idioma del equipo se usa inglés. `scripts/i18n-check.py` falla si falta un texto o no coinciden los datos. Añadir un idioma = añadir un archivo (y recompilar).
   - Pendiente: plurales por idioma (hoy solo hay formas de uno/varios escritas aparte) e idiomas de derecha a izquierda (sin probar).

## Riesgos
- **Android 2027:** según Google, la verificación de desarrolladores se amplía en 2027; la cuenta gratuita de distribución limitada admite hasta 50 dispositivos. Con US$0 la difusión queda limitada. Fuente (consultada el 2026-12-01): https://developer.android.com/blog/posts/android-developer-verification-2027 y https://developer.android.com/developer-verification/guides/faq
- **Mac sin notarizar:** cada persona tendrá que autorizar la app en Ajustes › Privacidad y seguridad; los permisos (Accesibilidad, Llavero) pueden volver a pedirse al actualizar.
- **Windows sin PC:** se puede compilar y probar lógica en GitHub Actions, no el uso real (hooks, audio, teclas, Bluetooth, bandeja).
- **Clima:** Open-Meteo gratis es para uso no comercial.
- **Historial de Git:** los commits llevan el correo personal del autor. Antes de publicar se decide si se publica un historial nuevo con el correo noreply.

## Entregas
| # | Entrega | Termina cuando |
|---|---|---|
| 1 | Base pública: binario universal, aviso de actualización (Android y Mac), MIT, firma propia, paquete de versión, CI | Pruebas en verde y paquete generado en local |
| 2 | Configuración fácil: asistente de primer uso en Mac y teléfono, sin pasos por Terminal en lo básico, valores sin datos de una persona, pantallas no solo para Redmi 9C | Instalación desde cero probada en este Mac |
| 3 | Español e inglés (**implementada**, falta verla en los equipos) | Ninguna pantalla con texto fijo; cada idioma revisado |
| 4 | Windows beta: emparejamiento, cifrado, estado y permisos de Claude/Codex, métricas, batería, multimedia, volumen, apps, energía | Compila y pasa pruebas de protocolo en CI; uso real SIN PROBAR |
| 5 | Publicación: repositorio público, primera versión, guía de instalación, capturas sin datos privados | Autorización expresa del propietario |

Orden: nada se publica hasta cerrar la entrega 4 (decisión de salir juntos).

## Estado a 2026-12-01
- **Entrega 3 (implementada, 0.7.0):** teléfono y Mac en español e inglés, 861 textos; revisión independiente de regresiones con sus hallazgos corregidos (la corrección no se volvió a revisar). Pruebas automáticas en verde. **Sin verificar en pantalla** en ninguno de los dos idiomas al cerrar la 0.7.0.
- **0.7.1 (solo Android):** selector de idioma «English · Español · Automático» con botones visibles; todas las pantallas siguen la posición del teléfono (aunque el giro automático esté apagado) y el tablero tiene diseño propio en vertical. Revisado con capturas en el emulador del Redmi 9C (720×1600, Android 10, datos de demostración) en los dos idiomas y las dos posiciones. **Sin verificar en el teléfono real** ni en otros tamaños de pantalla.
- **0.7.2 (solo Android):** en horizontal, las tarjetas de agentes dejan la primera línea al nombre del proyecto (en el Redmi con la 0.7.1 salía cortado). Revisado en el emulador con nombres largos temporales. En el Redmi real, la 0.7.2 se vio en Inicio, horizontal y en español, con los nombres completos y sin cierres; vertical e inglés **sin verificar en el teléfono**.
- **0.7.3 (solo Android):** la barra de páginas en vertical pasa de dos filas a una: cuatro primeras páginas y «Más», que abre una hoja con todas; la página elegida de la hoja se muestra en la quinta posición. Probado en el emulador (español e inglés, Atrás, tocar fuera, girar). **Sin verificar en el teléfono.**
- **0.7.4 (Mac y Android):** tarjetas «Actividad reciente» de ChatGPT y Codex desde el catálogo local de la app ChatGPT (solo lectura, formato no oficial: puede romperse con una actualización y no aplica a Windows sin investigarlo). En una prueba en este Mac la hora cambió entre 1 y 4 s después del cambio; la tabla de turnos activos nunca tuvo datos, así que no se afirma «Trabajando». Hilos locales de Codex por esta vía: sin probar con una sesión real. **Verificado en el Redmi real (horizontal, español):** dos tarjetas CHATGPT con «Actividad reciente» y título oculto.
- La comprobación `i18n-check.py` solo cubre textos marcados: un texto nuevo sin `tr(...)` no se detecta.
- Los textos que ya estaban guardados (historial, tarjetas abiertas) conservan el idioma con el que se crearon.
- **Entrega 1 (0.7.5, en el repositorio; nada publicado):**
  - Hecho y probado: licencia MIT y avisos de terceros; aviso de actualización en Android (probado en el emulador con un servidor local: busca, descarga, comprueba la huella y guarda en Descargas; el filtro rechazó un manifiesto con otra dirección) y en el Mac (prueba por terminal: versión nueva, huella incorrecta descartada, misma versión); pruebas automáticas del formato y de las reglas de procedencia; `scripts/release.sh` ensayado de principio a fin con firma de depuración (APK, .zip del Mac, `update.json`, `SHA256SUMS`).
  - **Sin probar:** el binario del Mac compila para arm64 + x86_64, pero solo se ejecutó la parte Intel (no hay un Mac Apple Silicon); el CI de GitHub (`.github/workflows/ci.yml`) está escrito pero no se ha ejecutado; el aviso no se ha visto en el Redmi real (las compilaciones locales no llevan dirección de actualizaciones).
  - **Pendiente del propietario:** crear la clave de Android (`scripts/crear-clave-android.sh`), decidir el nombre del repositorio, confirmar el titular de los derechos de la licencia (se puso «NCI Automation») y la política de marca (`NOTICE.md`).
  - Las versiones anteriores a la 0.7.5 no tienen el aviso; la 0.7.5 hay que instalarla a mano en el Mac y en el teléfono.
- **Entrega 2 (0.7.6, en el repositorio; nada publicado):**
  - Mac: asistente de primer uso (teléfono, emparejar con QR protegido por Touch ID/contraseña, conectar Claude Code y Codex con copia de seguridad, ajustes básicos y permisos solo si se marcan); ofrece mover la app a Aplicaciones; se salta si la persona ya lo configuró. **Revisado solo con capturas generadas con datos de ejemplo** (`--wizard-snapshot`), en español e inglés; **no se ha recorrido el asistente real** (emparejar, conectar y permisos) en este Mac.
  - Teléfono: enlace `ncidock://pair` (cualquier lector de QR) con diálogo de confirmación, búsqueda automática del Mac al emparejar, «Primeros pasos» con permisos y ciudad, sin ciudad por defecto. Probado en el emulador (el enlace abre el diálogo; sin Mac el emparejamiento no se pudo completar); **no probado con una cámara real**.
  - `scripts/instalar-mac.sh` probado contra un servidor local (instala, rechaza huella incorrecta y direcciones no permitidas); `release.sh` genera nombres fijos de descarga.
  - Sin hacer: instalación desde cero en un Mac limpio y revisión de otros tamaños de pantalla del teléfono.
- **Entrega 4, Windows beta (0.7.6, en el repositorio; nada publicado):** decisión cambiada respecto al plan inicial: **Go en lugar de C#/.NET**, porque Go ya está en el Mac, compila los `.exe` desde aquí sin descargar un SDK de 250 MB, no exige instalar un runtime en el PC de quien lo use, y permite probar el protocolo de verdad. Qué incluye y qué falta: `docs/WINDOWS.md`.
  - **Verificado (en macOS):** cifrado idéntico al del Mac (vectores fijos); la app Android real (emulador) se emparejó con el programa en Go, recibió datos y sesiones, y una aprobación del teléfono llegó al hook con la misma salida que el Mac; QR descodificado con un lector real; mDNS descubierto por `dns-sd`; 32 pruebas.
  - **NO verificado:** ejecución en Windows (arranque, DPAPI, hooks de Claude/Codex con rutas de Windows, teclas multimedia, bloqueo, inicio automático, SmartScreen, `instalar-windows.ps1`). CI de Windows escrito, sin ejecutar.
