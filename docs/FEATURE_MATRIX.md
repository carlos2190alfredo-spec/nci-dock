# Matriz de funciones — NCI Dock 0.4.1 (Android y Mac) · 30‑nov‑2026

✅ verificado en real · 🟡 parcial o solo con demostración · ⏳ sin probar · ❌ no es posible

| Función | Dónde se probó | Resultado | Pendiente |
|---|---|---|---|
| Límites 5 h y semanal (Claude y Codex) | Mac + Redmi | ✅ En el Redmi: Claude 7 % / 23 %, Codex 0 % / 11 %, leídos hacía 12 s | Se actualizan cada 60 s y al terminar un turno (no al instante) |
| Lanzador de apps | Redmi | ✅ 86 apps con sus iconos | Abrir una desde el dock y fijar favoritas |
| Reproducir / pausar | Redmi + YouTube en Chrome | ✅ Confirmado por el usuario; el dock mostró el título real y «sonando» | Netflix y Spotify |
| «Siguiente» en YouTube | — | ⏳ La tecla multimedia no funcionaba en un video suelto; ahora envía Mayús+N | Probar |
| Saltar anuncio | Redmi | ⏳ El usuario informó que saltó, pero el registro de esa versión no muestra ninguna pulsación desde el dock. Se añadió registro de cada paso | Repetir y comprobar `skip scan` / `skip pressed` |
| Saltar intro / resumen / siguiente episodio (Netflix) | Autoprueba del reconocedor | ⏳ | Probar con una serie |
| Modo al aprobar (Manual, Ediciones, Plan, Auto) | Emulador + autoprueba | 🟡 `updatedPermissions/setMode` según la documentación; en la app de escritorio no está documentado | Aprobar un permiso real eligiendo modo |
| «Omitir permisos» | Autoprueba | 🟡 Rechazado salvo que se habilite en el Mac; pide doble confirmación. Solo surte efecto si la sesión lo admite | — |
| Modelo / esfuerzo / razonamiento | — | ⏳ Atajos documentados (⌘⇧I, ⌘⇧E, ⌃⇧M) + números. Actúan sobre la conversación abierta | Probar |
| Compactar y control remoto de la sesión | — | ⏳ Escribe `/compact` y `/remote-control` en la app | Probar en una sesión que no importe |
| Mantener el Mac despierto | — | ⏳ Aserción de energía de macOS | Probar |
| Suspender, reiniciar, apagar | Emulador | ⏳ No ejecutado. Reiniciar y apagar requieren permiso de Automatización (menú › Integraciones › «Preparar permiso…») | Preparar permiso y probar |
| Inicio automático | Mac | ✅ Se mantiene tras actualizar y se reabre al forzar el cierre. ❌ La primera versión (SMAppService) dejaba la app sin poder arrancar tras actualizar: sustituida | Probar tras reiniciar el Mac y tras reposo |
| Diálogos «Cristal» | Emulador | ✅ Confirmación y panel de sesión, sin barras del sistema | Verlos en el Redmi |
| Permisos entre actualizaciones | Mac | ✅ Accesibilidad conservada en cada reinstalación | — |
| Rendimiento | Redmi / Mac | ✅ Arranque 833–898 ms · 41 MB · CPU 0–0,3 % · Mac 58 MB, CPU 0–0,6 % en reposo | Medir con video sonando (búsqueda de botones) |

Pendientes heredados: Bluetooth desde el teléfono, aprobar un permiso real, ventana flotante del Mac, ventana sobre otras apps, Codex con hooks confirmados.

---

# Matriz anterior (0.3)

✅ verificado en real · 🟡 parcial, simulado o con demostración · ⏳ sin probar · ❌ no es posible

## Novedades 0.3
| Función | Dónde se probó | Resultado | Pendiente |
|---|---|---|---|
| Responder preguntas de Claude desde el dock | Sesión real de Claude (app de escritorio) + Redmi | ✅ `question answered from dock`; Claude recibió la respuesta. Antes falló: el filtro del hook borraba las opciones (corregido, con prueba de regresión) | Varias preguntas y selección múltiple, en real |
| Ventana de decisiones a pantalla completa | Redmi (pregunta real) + emulador | ✅ Pregunta · 🟡 permiso solo en demostración | Aprobar y rechazar un permiso real |
| Ventana sobre otras apps del teléfono | — | ⏳ Requiere «Mostrar sobre otras apps» y el ajuste de MIUI | Conceder y probar |
| Ventana flotante en el Mac | — | ⏳ Compilada y activa por defecto; sin confirmación visual | Responder desde ella |
| Aprobar planes (ExitPlanMode) | — | ⏳ | Probar en modo plan |
| Acciones recortadas | Autoprueba | ✅ Se marcan y no se pueden aprobar desde el dock (antes se podía aprobar algo no visto entero) | — |
| Preguntas de Codex | — | ❌ Codex no admite respuesta por hook; el dock muestra y abre Codex | — |
| Cambiar el razonamiento de una sesión en curso | — | ❌ Sin interfaz oficial. ✅ El nivel de Claude se ve en el Redmi · ⏳ botón que escribe `/effort` | Probar el botón |
| Cable USB | Redmi real | ✅ Cambio automático Wi‑Fi → cable en unos 10 s; túnel `adb reverse` | Desconectar y medir la vuelta a Wi‑Fi |
| Bluetooth | Mac | 🟡 El Mac publica el servicio (`bt listening channel=15`). ⏳ Sin conexión del teléfono | Pasos en README §9 |
| Reconexión tras reiniciar la app del Mac | Redmi | ✅ Wi‑Fi en unos 5 s y cable en unos 15 s | — |
| Apps abiertas | Redmi real | ✅ Lista con iconos; el usuario confirmó minimizar y abrir. «Ocultar» sobre una app ya oculta daba error (corregido) | Cerrar una app |
| Control remoto | Redmi real | ✅ El usuario confirmó cursor, clic y desplazamiento | Teclado, arrastre, diapositivas |
| Control permanente | Mac | ✅ Se reactiva al arrancar la app | Bloqueo, desbloqueo y reposo |
| Avisos del Mac (experimental) | Mac | ✅ Aviso de prueba captado | Verlo en el Redmi y probar con otras apps |
| Firma local estable | Mac | ✅ Accesibilidad se conservó tras varias actualizaciones | — |
| Pantalla siempre encendida | — | ⏳ | Dejarlo enchufado varios minutos |
| Rendimiento 0.3.1 release | Redmi | Arranque 960–1034 ms · PSS 42 MB · CPU 0–1 % en reposo | Latencia: Ajustes › Cable, Wi‑Fi y Bluetooth |

---

# Matriz anterior (0.2.0)

## Novedades 0.2 (rediseño «Cristal»)
✅ verificado en real · 🟡 parcial o con datos de demostración · ⏳ sin probar

| Función | Dónde se probó | Resultado | Pendiente |
|---|---|---|---|
| Rediseño y 6 páginas | Emulador 800×360 + Redmi | ✅ Redmi real: Inicio y Sistema. 🟡 Las seis revisadas en emulador con demostración | Revisar las otras cuatro en el teléfono |
| Configurar páginas y widgets | Emulador | 🟡 Pantalla de Ajustes vista; widgets alternativos cargados por preferencias | Reordenar y ocultar con el dedo |
| Temas y noche cálida | Emulador | 🟡 Hielo y Noche cálida vistos | Violeta, Menta y Rosa |
| Modo ambiente | Emulador | 🟡 Se activa tras 1 min y despierta con un toque | En el Redmi |
| Métricas ampliadas | Mac + Redmi | ✅ 12 núcleos, historial, memoria desglosada, red, disco 239 de 500 GB, salud y 266 ciclos (ciclos y disco coinciden con el sistema) | — |
| Estadísticas de agentes | Mac | ✅ Se acumulan con eventos reales (`stats.json`). Son aproximadas | — |
| Teclas multimedia y bloqueo | Mac | ⏳ macOS informa «Denied (System Set)» para Accesibilidad | Conceder el permiso (README §8) |
| Volumen y silencio del Mac | Mac (lectura) | 🟡 Lectura real; cambiarlo desde el dock sin probar | Mover el deslizador |
| Música del teléfono | — | ⏳ | Reproducir algo en el Redmi y usar los botones |
| Mandos (micrófono, apps, atajos) | Emulador (demo) | ⏳ Sin ejecución real | Añadirlos en el menú del Mac y probarlos |
| Próxima reunión | Emulador (demo) | ⏳ Desactivada por defecto | Activarla en el menú del Mac |
| Pomodoro 4×25 | Emulador (demo) | ⏳ Encadenado compilado, sin ciclo real | Iniciar uno |
| Rendimiento release en Redmi | Redmi | Arranque 862–1151 ms (0.1.5: 766–824) · PSS 43 MB · CPU 0–3 % en reposo · 9 fotogramas en 30 s (p50 22 ms, 6 lentos) | — |
| Compatibilidad | Redmi 0.1.5 ↔ Mac 0.2.0 | ✅ La app antigua siguió funcionando | — |

---

# Matriz anterior (0.1.5)

Dispositivos: **Redmi** = Xiaomi Redmi 9C M2006C3MG, Android 10, MIUI 12.0.23 (físico, USB + Wi‑Fi). **Emulador** = AVD Android 10 x86_64, 720×1600 a 320 dpi y 2 GB. **Mac** = MacBook Pro Intel, macOS 26.7.3.
Resultados: ✅ verificado en real · 🟡 verificado en parte o con simulación (se indica) · ⏳ sin probar.

| Función | Qué hace | Dónde se probó | Resultado observado | Pendiente |
|---|---|---|---|---|
| Compilación | Swift release + Gradle (full/sideload, debug/release) | Mac | ✅ Compilan las dos apps; autoprueba Swift 13/13; JUnit 5/5, incluidos vectores cruzados Swift↔Kotlin | — |
| Instalación Mac | `/Applications/NCIDock.app`, barra de menús, Bonjour, puerto 47420 | Mac | ✅ Escucha en 47420 y socket de hooks 0600 | Tras cada recompilación ad hoc, aceptar el Llavero una vez |
| Instalación Android | APK en el Redmi | Redmi | ✅ `sideload` desde Archivos. ❌ La variante `full` la bloqueó Play Protect desde Archivos y `adb install` lo cancela MIUI | Activar «Instalar vía USB» (cuenta Mi) para usar la variante `full` |
| Emparejamiento QR | ECDH + código único + huella | Redmi ↔ Mac | ✅ Emparejado por QR dos veces (credenciales aa33…, 3d90…) | Revocar en el menú la credencial antigua aa33… |
| Cifrado y anti‑repetición | AES‑GCM, contador y claves por sentido | Autoprueba + JUnit | ✅ Repetición y manipulación rechazadas; vectores idénticos en ambas plataformas | — |
| Revocación | Corta y borra la credencial | Código revisado | ⏳ No se ejecutó en el Redmi para no romper el emparejamiento en uso | Probar: menú › Revocar «aa33…» (la antigua) |
| Conexión manual / descubrimiento | IP + código / Bonjour | Emulador (pantalla) | 🟡 Pantalla verificada; emparejamiento manual sin ejecutar | — |
| Estado de agentes Claude | Sesión, proyecto, estado, última actividad, origen (escritorio/VS Code) | Redmi ↔ Mac | ✅ Sesiones reales (android, Politica, seo‑web, papel‑ahu…) en Trabajando y Finalizado | — |
| Solicitud de permiso en el dock | Tarjeta central, «+N más», acción completa | Redmi | ✅ Solicitudes reales de Claude (preguntas y permisos) mostradas. 🟡 Captura de la tarjeta Aprobar con una solicitud **simulada** inyectada por el hook real | — |
| Aprobar desde el dock → hook | Decisión cifrada → hook → JSON oficial `decision.behavior` | Redmi → Mac | 🟡 **Simulada de punta a punta**: toque en el Redmi → hook devolvió `{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"allow"}}}` en unos 5 s | **Con agente real:** sesión nueva de Claude en modo «Ask permissions» que pida permiso, y aprobar en el Redmi. No se observó en esta sesión |
| Rechazar desde el dock | `behavior: deny` + mensaje | Código | ⏳ | Igual que el anterior, con Rechazar |
| Codex | Hooks en `~/.codex/hooks.json`; retención solo con el Mac inactivo | Mac | 🟡 Instalados con copia; sin eventos todavía | Confiar en los hooks en Codex › Ajustes › Hooks y usar Codex una vez |
| Solicitudes simultáneas / duplicados | id = sesión + hash de entrada; no se ocultan entre sí | Redmi | ✅ «9 decisiones» simultáneas de la misma sesión, deduplicadas por entrada; contador visible | — |
| Decisiones antiguas tras reconectar | El teléfono solo muestra la instantánea nueva del Mac | Redmi | ✅ Tras 6 reinicios del Mac no reaparecieron solicitudes resueltas | — |
| «Abrir Claude/Codex/VS Code» en el Mac | Abre la app correcta y muestra el proyecto a elegir | Código | ⏳ Botón visible; apertura sin observar | `codex://threads/<id>`: verificar y activar «Abrir solicitud» |
| Apps oficiales en el teléfono | Claude / ChatGPT para Android | Redmi | ⏳ No instaladas en el Redmi (armeabi‑v7a). Requisitos según soporte: Claude Android 8+, ChatGPT 7+ (fuentes PARCIALES). Alternativa web: claude.ai/code (Remote Control) y chatgpt.com/codex | Instalar desde Play y comprobar que aparecen |
| Métricas del Mac | Batería, carga, CPU, presión de memoria, hora de lectura | Redmi | ✅ Valores reales cada 5 s con un dock conectado (60 s sin dock) | — |
| Procesos con mayor consumo | Vista secundaria bajo demanda | Código | ⏳ | Tocar la tarjeta MacBook |
| Sin conexión vs Mac en reposo | Banner y valores atenuados con hora de última lectura | Código + reconexión real | 🟡 Pérdida de conexión real observada; reposo del Mac sin probar | Cerrar la tapa del Mac y comprobar «Mac en reposo» |
| Reinicio del Mac | Reconexión automática | Redmi | ✅ 0.1.4+: **6–9 s** (antes 42–58 s; corregido con latido de 5 s) | — |
| Cambio de IP / Wi‑Fi | Bonjour cada 2 fallos; callback de red | Código | ⏳ | Apagar y encender el Wi‑Fi del Redmi |
| Multimedia | Música (AppleScript) y Spotify si existe | Mac | ⏳ Desactivado por defecto (pide Automatización); Spotify no instalado; audio del navegador no disponible (sin API pública) | Activar en el menú y reproducir algo en Música |
| Temporizador compartido | Iniciar, pausar, reanudar y cancelar desde el dock o el Mac; persistente con hora de vencimiento | Mac + Redmi | ✅ Iniciado por URL de Siri, cuenta regresiva en el Redmi, vencimiento a su hora en el Mac (+0,4 s) y «¡Tiempo!» en el dock | Vencimiento con el Mac en reposo: ⏳ |
| Aviso de temporizador en el dock | Alarma local + tono propio | Redmi | 🟡 La notificación la silenció MIUI (`muted`); añadido un tono propio en 0.1.2+ sin verificación auditiva | Activar Notificaciones de NCI Dock en MIUI |
| Siri / Atajos | 3 atajos firmados que abren `ncidock://timer/...` | Mac | 🟡 URL verificada (origen «siri»); atajos firmados con `shortcuts sign`; voz de Siri sin probar | Importar los atajos y decir la frase |
| Temporizadores de Reloj | — | — | No disponible: Reloj no tiene API pública | — |
| Clima | Open‑Meteo, Ciudad de Panamá editable, hora de actualización | Redmi | ✅ «26° Llovizna/Tormenta · Ciudad de Panamá · Open‑Meteo 21:28» | — |
| Avisos del teléfono | NotificationListener, apps elegidas, contenido oculto por defecto | — | ⏳ No incluido en `sideload` (Play Protect); el Redmi no es de poca RAM, así que la variante `full` sí podría usarlo | Instalar `full` por USB |
| Diseño horizontal 800×360 dp | Grafito, cian, ámbar, objetivos ≥ 48 dp | Redmi | ✅ Capturas reales en docs/screenshots | — |
| Diseño vertical 360×800 dp y giro según el sensor (0.7.1) | Mismas páginas en columnas; barra de páginas en dos filas | Emulador Redmi 9C | ⏳ Capturas con datos de demostración; falta el teléfono real | Girar el Redmi con la 0.7.1 |
| Atenuación, brillo y pantalla encendida al cargar | Brillo de ventana gradual | Código | ⏳ | Esperar 5 min sin tocar |
| Modo escritorio / quiosco | Alias HOME; lock task; PIN | Código | ⏳ No activado (requiere tu decisión; ver KIOSK.md) | — |
| Rendimiento (release 0.1.5) | — | Redmi | ✅ Arranque en frío 766–824 ms · PSS 41 MB · reposo: 8 fotogramas en 30 s, p50 13 ms, CPU ≈ 0 % | — |
| Rendimiento (debug 0.1.4) | — | Redmi | Arranque 2,26–2,29 s · PSS 57 MB · 22 fotogramas en 30 s con p50 de 65 ms (corregido en 0.1.5) | — |
| Desinstalar | `scripts/uninstall.sh`, hooks retirados con copia | Código | ⏳ No ejecutado (la app está en uso) | — |

**Comando reproducible de medición en el teléfono:** `scripts/measure-android.sh`.

## 0.5.0 — permiso de 5 días y un solo teléfono

| Función | Resultado | Pendiente |
|---|---|---|
| Regla de vencimiento (5 días, reloj atrasado, plazo alterado) | ✅ Autoprueba Swift | — |
| Compilación Mac y Android 0.5.0 | ✅ | — |
| Bloqueo al vencer, renovación con Touch ID/contraseña, aviso en el dock | ⏳ Implementado, sin probar en equipos reales | Instalar y probar con «Bloquear el teléfono ahora» |
| Un solo teléfono y limpieza de la credencial antigua | ⏳ Sin probar | Revisar registro tras instalar |
| «Permitir siempre» persistente tras actualizar | ⏳ Falta el certificado Apple Development | Crearlo en Xcode, instalar dos veces y revisar que no pregunte |
| Persistencia tras reiniciar Mac y teléfono | ⏳ | Probar |

## 0.5.1 — conexión automática en otra Wi‑Fi

| Prueba | Estado | Nota |
|---|---|---|
| Compilación y pruebas JUnit (8/8; 3 nuevas de exploración de red) | ✅ | La exploración se probó contra 127.0.0.1 |
| Reconexión en una Wi‑Fi distinta, en el Redmi | ⏳ | Falta instalar la 0.5.1 |
| Red que filtra Bonjour | ⏳ | — |

## 0.6.0 — correcciones y funciones nuevas

| Prueba | Estado | Nota |
|---|---|---|
| Compilación Mac y Android 0.6.0 | ✅ | — |
| Autoprueba Swift | ✅ | Incluye permisos en paralelo, ocultación de secretos, enlaces de reunión y perfiles |
| Pruebas JUnit 12/12 | ✅ | 4 nuevas de avisos |
| Revisión independiente de código | ✅ | 8 hallazgos, corregidos después; las correcciones no pasaron una segunda revisión |
| Fuga de conexiones | ✅ | App instalada, 1-dic: 200 conexiones locales abiertas y cerradas sin autenticar → 0 en CLOSED, 47 archivos antes y después. Falta medirlo tras horas de uso real |
| Instalación Mac 0.6.0 | ✅ | Firma local; «listener ready» en 1 s, Accesibilidad conservada, teléfono 0.4.1 conectado por cable |
| Un solo teléfono (migración) | ✅ | Registro: «removed 2 old credential(s)» |
| Permiso pendiente con órdenes en paralelo | 🟡 | Regla probada en la autoprueba; no reproducido con un agente real |
| Avisos, historial, detener, controles por app, unirse, diagnóstico, copiar APK | ⏳ | Sin probar en los equipos |
| Instalación Android 0.6.0 en el Redmi | ✅ | 1-dic 09:14: versión 0.6.0-sideload, emparejamiento conservado, conectado por cable, sin errores en el registro. El tablero muestra «Historial», el botón Detener (sin pulsarlo) y los límites |
