# Instalar NCI Dock / Installing NCI Dock

NCI Dock convierte un teléfono Android en un dock táctil para tu Mac. Necesitas: un Mac (Intel o Apple Silicon,
macOS 13 o más nuevo) o un PC con Windows 10/11 (beta), y un teléfono Android 8 o más nuevo, en la misma red Wi‑Fi. Todo es gratis.
*NCI Dock turns an Android phone into a touch dock for your Mac. You need a Mac (Intel or Apple Silicon, macOS 13+)
and an Android 8+ phone on the same Wi‑Fi. It's free.*

> **Compatibilidad / Compatibility:** teléfono Android 8 o más nuevo (todas las marcas); Mac con macOS 13 o más nuevo (Intel y Apple Silicon); PC con Windows 10/11 (x64 y ARM64, beta). **iPhone y iPad todavía no son compatibles**: iOS no instala archivos APK y una app para iPhone exige una cuenta de pago de Apple, que este proyecto gratuito no usa.
> *Android 8+ phones; macOS 13+ (Intel and Apple Silicon); Windows 10/11 (x64 and ARM64, beta). **iPhone and iPad are not supported yet.***

## 1. En el Mac / On the Mac

**Opción A — una línea en Terminal (la más fácil).** Abre Terminal y pega:

```sh
curl -fsSL https://github.com/carlos2190alfredo-spec/nci-dock/releases/latest/download/instalar-mac.sh | sh
```

Descarga la última versión, comprueba su huella y la instala en Aplicaciones. Puedes leer el script antes
(`scripts/instalar-mac.sh`): es corto. Como lo baja `curl`, macOS no muestra el aviso de «app descargada de Internet».

**Opción B — arrastrar.** Descarga `NCIDock-macos.zip` de la página de versiones, ábrelo y arrastra **NCIDock** a
Aplicaciones. La primera vez, ábrelo con **clic derecho › Abrir** (la app no está notarizada por Apple; eso cuesta
US$99 al año y el proyecto es gratuito). Si no aparece «Abrir»: Ajustes del Sistema › Privacidad y seguridad › «Abrir de todos modos».
Si la abres desde Descargas, ofrece moverse sola a Aplicaciones.

Al abrirla aparece el **asistente de configuración**: te guía para instalar la app del teléfono, emparejarlo,
conectar Claude Code y Codex y elegir ajustes básicos. Puedes repetirlo desde el menú (icono de la barra superior ›
«Asistente de configuración…»).

**Windows (beta, sin probar todavía en un equipo real).** En PowerShell:

```powershell
irm https://github.com/carlos2190alfredo-spec/nci-dock/releases/latest/download/instalar-windows.ps1 | iex
```

O descarga `NCIDock-windows.zip` (PC normales) o `NCIDock-windows-arm64.zip` (Surface y portátiles con Snapdragon), descomprímelo y abre `ncidock.exe`: se abre un panel en el navegador con los pasos. La línea de PowerShell elige sola el que corresponde.
Detalles y límites en `docs/WINDOWS.md`.

## 2. En el teléfono / On the phone

El asistente del Mac muestra un **código QR**: escanéalo con la cámara, descarga el archivo y ábrelo. Android pedirá
permiso para instalar desde esa fuente (un solo permiso). También puedes descargar `NCI-Dock-android.apk` de la
página de versiones.

Después abre **NCI Dock** y toca **«Escanear código QR»** para apuntar al QR de emparejamiento que muestra el
asistente (pide tu contraseña o Touch ID en el Mac). Tras emparejar, la app te lleva por los **«Primeros pasos»**: un botón, **«Conceder lo que falta»**, abre una tras otra las pantallas de
avisos, mostrar sobre otras apps y batería sin restricciones (y, en Xiaomi, el inicio automático). Si ya estaba todo concedido, se salta sola.

## 3. Actualizar / Updating

Si hay una versión nueva, la app del teléfono y la del Mac lo avisan. Ver `docs/ACTUALIZACIONES.md`. La primera
versión con aviso es la 0.7.5; las anteriores se actualizan a mano una vez.

## Problemas frecuentes / Troubleshooting

| Síntoma | Qué hacer |
|---|---|
| El teléfono no encuentra el Mac | Deben estar en la misma Wi‑Fi (algunas redes de invitados aíslan los equipos). Escribe la IP que muestra el Mac en «Emparejar» o conecta el teléfono por cable USB. |
| macOS pide «Permitir siempre» el Llavero | Escribe tu contraseña y elige **Permitir siempre**: guarda la clave de emparejamiento. Con firma local puede volver a pedirse al actualizar. |
| Codex no muestra nada de NCI Dock | En Codex › Ajustes › Hooks, confía en los hooks de NCI Dock. Aun sin eso verás la actividad reciente de ChatGPT/Codex. |
| Xiaomi/MIUI cierra la app | Ajustes › Apps › NCI Dock: «Inicio automático» y batería «Sin restricciones». |
| Quiero desinstalar | Mac: `scripts/uninstall.sh` (quita hooks, inicio automático y datos). Teléfono: desinstala la app. |
