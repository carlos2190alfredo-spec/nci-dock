# Sistema visual «Cristal» → «Prisma» (NCI Dock 0.7.12; bocetos de Prisma en conceptos-v3/)

Dirección elegida por el usuario entre tres (bocetos en `conceptos/`: A Órbita, B Cristal, C Telemetría).

**Idea rectora:** un instrumento de vidrio sobre una aurora quieta. La profundidad separa información y el único bloque cálido es lo que espera una decisión.

| Elemento | Regla |
|---|---|
| Lienzo | 800×360 dp (Redmi 9C). Área de página + barra inferior de 48 dp |
| Fondo | Color base + tres degradados radiales estáticos y cacheados. Sin desenfoque ni animación continua |
| Panel | Radio 22 dp, degradado blanco 11 % → 4 %, filo superior 30 %. Con acento: borde y velo del color |
| Tipografía | Manrope variable (SIL OFL, `assets/licenses/Manrope-OFL.txt`): 200 relojes, 700–800 títulos y cifras (`tnum`). Comandos en monoespaciada |
| Color semántico | Ámbar = requiere atención · rojo = error o destructivo · verde = normal. Siempre con texto o icono |
| Temas | Hielo (por defecto), Violeta, Menta, Rosa y Noche cálida (20:00–7:00, opcional) |
| Iconos | Propios, rejilla de 24, trazo 1,8 (`Graphics.kt`) |
| Gráficas | Solo datos reales: historial de CPU y red, núcleos, memoria, batería, disco, actividad de agentes |
| Táctil | Controles principales de 48 dp o más |
| Movimiento | Entrada animada (3,65 s, se omite sin animaciones del sistema), paso entre páginas con profundidad, escala al pulsar e inercia del desplazamiento |

