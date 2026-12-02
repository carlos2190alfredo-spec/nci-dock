# Decisiones y fuentes (verificado el 30‑nov‑2026)

## Entorno real detectado
- **Mac:** MacBook Pro Intel i7‑9750H, 16 GB, macOS 26.7.3. Xcode 26.5 instalado, aunque `xcode-select` apunta a Command Line Tools: se usa `DEVELOPER_DIR` sin cambiar la configuración global.
- **Claude Code:** 2.1.220 (extensión de VS Code). La app de escritorio Claude trae su propio Claude Code (2.1.330). No hay CLI `claude` en el PATH, y la de VS Code no tiene sesión iniciada.
- **Codex:** integrado en ChatGPT.app 26.1111 (bundle `com.openai.codex`, esquema `codex://`). CLI `codex-cli 0.169.0-alpha` con `hooks` estable. La extensión de VS Code `openai.chatgpt` también está instalada. Antes de NCI Dock, `config.toml` ya tenía un `notify` (Computer Use), que **no se tocó**.
- **Redmi 9C:** M2006C3MG, Android 10 (API 29), MIUI 12.0.23, ABI armeabi‑v7a (32 bits), 2,8 GB de RAM, `ro.config.low_ram` vacío, 720×1600 a 320 dpi (800×360 dp en horizontal). Claude y ChatGPT **no** están instaladas en el teléfono.

## Agentes
| Decisión | Motivo | Fuente |
|---|---|---|
| Claude Code: hooks de usuario en `~/.claude/settings.json` (SessionStart, UserPromptSubmit, Pre/PostToolUse, PostToolUseFailure, PermissionRequest, PermissionDenied, Notification, Stop, SessionEnd) | La misma configuración aplica en terminal, IDE y escritorio | https://code.claude.com/docs/en/hooks |
| Respuesta desde el dock solo vía `PermissionRequest` → `hookSpecificOutput.decision.behavior` allow/deny | Es la interfaz documentada para decidir sobre esa sesión y esa solicitud | idem |
| En Claude, el hook espera hasta 585 s | En escritorio y VS Code el diálogo oficial se muestra en paralelo y «gana el primero que decide»: no se retrasa nada | idem (sección SDK/canUseTool) |
| `Notification`/`permission_prompt` solo como respaldo | En escritorio y VS Code no se emitía antes de v2.1.233; aquí hay 2.1.220 | idem |
| Codex: `~/.codex/hooks.json` con eventos async para el estado y `PermissionRequest` síncrono | Formato documentado. Los hooks requieren confianza en Codex › Ajustes › Hooks | https://learn.chatgpt.com/docs/hooks |
| Codex retiene el aviso para el dock **solo si el Mac lleva más de 60 s inactivo** (máx. 120 s; ajustable en el menú) | En Codex el aviso del Mac espera al hook. Retenerlo mientras trabajas sería un estorbo | idem |
| `notify` de Codex sin cambios | Admite un solo programa y ya estaba en uso | https://learn.chatgpt.com/docs/config-advanced |
| Botón «Abrir Claude / Abrir Codex / Abrir VS Code» en lugar de «Abrir solicitud» | `claude://resume?session=` solo aparece en un ejemplo de error, no como contrato. `codex://threads/<id>` está documentado, pero no se verificó que `session_id` sea el id del hilo. Se activará con `defaults write com.nciautomation.dock.helper codexThreadLinkVerified -bool true` cuando se compruebe | https://code.claude.com/docs/en/deep-links · https://learn.chatgpt.com/docs |
| Superficie (escritorio / VS Code / terminal) deducida de la ruta del proceso padre | Los hooks no la informan | — |
| Un proceso abierto no se considera actividad | El estado viene solo de eventos. Sin eventos durante 15 min, «Trabajando» pasa a «Estado desconocido» | requisito |

## Plataforma
| Decisión | Motivo | Fuente |
|---|---|---|
| Kotlin + Compose (sin animaciones continuas) | Rinde en el Helio G35 y acelera la iteración. APK release: 1,3 MB | — |
| Variante `sideload` sin NotificationListener | Google Play Protect bloqueó la instalación desde «Archivos» de la variante completa («bloqueada para proteger el dispositivo»), y MIUI cancela `adb install` sin «Instalar vía USB» | observado en el dispositivo |
| NotificationListener: comprobación `isLowRamDevice` en API ≤ 29 | El sistema no lo enlaza en equipos de poca RAM con Android ≤ 10 | https://developer.android.com/reference/android/service/notification/NotificationListenerService |
| Quiosco: lock task con `setLockTaskPackages`/`setLockTaskFeatures` y HOME persistente; sin propietario, «fijar pantalla» | API oficial de dispositivos dedicados | https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode |
| Propietario de dispositivo vía `dpm set-device-owner` | Requiere que no haya cuentas; ver KIOSK.md | https://developer.android.com/work/guide |
| Siri mediante Atajos firmados (`shortcuts sign`) que abren `ncidock://timer/...` | App Intents requiere el procesado de metadatos del proyecto Xcode; el URL scheme es público y estable | https://support.apple.com/guide/shortcuts-mac/run-shortcuts-from-a-url-apd624386f42/mac |
| Temporizadores de Reloj **no** sincronizados | Reloj no publica API (sin sdef ni App Intents en su bundle) | inspección local |
| Música por AppleScript, Spotify por AppleScript si está instalado (no lo está), navegador no disponible | MediaRemote es privado | https://developer.apple.com/documentation/scriptingbridge |
| Clima: Open‑Meteo, sin clave, CC BY 4.0, cada 30 min, Ciudad de Panamá editable | Gratuito para uso **no comercial**. Si NCI Dock se ofrece a clientes, revisar la licencia | https://open-meteo.com/en/terms |
| Transporte: TCP + tramas AES‑256‑GCM con contador y claves por sentido (HKDF) | Sin dependencias externas. TLS de Network.framework exige identidades de certificado | — |
| Llavero (Mac) y Android Keystore (teléfono) | Requisito | — |

## Supuestos
- El Mac y el teléfono comparten red Wi‑Fi sin aislamiento de clientes.
- Uso personal, no comercial (relevante para Open‑Meteo).
