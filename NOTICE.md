# Avisos / Notices

**NCI Dock** se distribuye bajo la licencia MIT (archivo `LICENSE`).

**Marca / Trademark.** El nombre «NCI Automation», el símbolo N de NCI y el logotipo
(`android/app/src/main/res/drawable-nodpi/nci_*.png`, `mac/Resources/AppIcon.icns`) son marcas de sus
titulares y **no** se licencian bajo MIT. Quien publique una versión modificada debe cambiar el nombre y el
icono. The NCI Automation name and logo are not covered by the MIT license; forks must use their own name and icon.

**Marcas de terceros.** «Claude», «Claude Code», «Anthropic», «ChatGPT», «Codex» y «OpenAI» son marcas de sus
dueños. NCI Dock es un proyecto independiente, sin afiliación ni respaldo de esas empresas, y solo usa sus
interfaces públicas (hooks) y archivos locales del propio equipo. Claude, Codex, ChatGPT, macOS, Windows y Android
are trademarks of their respective owners; this project is independent and unaffiliated.

## Componentes de terceros

| Componente | Uso | Licencia |
|---|---|---|
| AndroidX, Jetpack Compose, Material 3, Kotlin, kotlinx.serialization, kotlinx.coroutines | App del teléfono | Apache 2.0 |
| zxing-android-embedded (ZXing) | Lector de QR | Apache 2.0 |
| Manrope (`android/app/src/main/res/font/manrope.ttf`) | Tipografía | SIL Open Font License 1.1 |
| Open-Meteo | Clima (sin clave) | Datos CC BY 4.0; el uso gratuito es **solo no comercial** (https://open-meteo.com/en/terms) |
| Swift, Apple frameworks | App del Mac | Propios de Apple / Apache 2.0 (Swift) |

Las versiones exactas de las dependencias de Android están en `android/app/build.gradle.kts`. La app del Mac no
incluye bibliotecas de terceros.
