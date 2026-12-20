# JecAgent — icono de la app Android

_20/12/2026. Encargo de Pino. Marca: JEC Global (casa de Streaming, Servicio Técnico y Gestión)._

## Concepto
La **J del icono oficial de JEC Global** (misma geometría del icono del sitio, trazo redondo 64) en blanco
+ una **chispa cian de 4 puntas** = el "agente" de IA. Regla de casa: las letras nunca llevan color, el acento
va solo en el punto. Se lee "J" (JEC) y "chispa" (IA) sin texto largo, y sobrevive a 16 px.

## Colores

| Rol | Hex | Uso |
|---|---|---|
| **Fondo (color del icono adaptativo)** | **`#0A1622`** | `background` del adaptive icon; esquina del lienzo |
| Halo centro (solo en el PNG completo) | `#14405E` → `#0C1E2E` → `#0A1622` | degradado radial, centro (512,512), r 620 |
| Letra J | `#FFFFFF` | — |
| Chispa (arriba) | `#00F0FF` | cian de casa |
| Chispa (abajo) | `#00A5C8` | cian profundo (solo en el PNG completo) |

Medido: J blanca sobre `#0A1622` = **18,25:1**; cian puro sobre `#0A1622` = **12,95:1**; cian profundo = 6,27:1.
Todo por encima de AA.

## Archivos

| archivo | qué es |
|---|---|
| `jecagent-icon-1024.png` | icono completo 1024×1024, RGBA opaco (fondo con halo + marca) |
| `jecagent-adaptive-foreground-1024.png` | foreground adaptativo 1024×1024, RGBA con transparencia (solo marca) |
| `jecagent-icon-1024.svg`, `jecagent-adaptive-foreground-1024.svg` | fuentes vectoriales editables |
| `preview.png` | 552×304: círculo y squircle a 192 px, con el recorte real del sistema (72/108 del lienzo) |
| `qa-hoja.png` | QA: oscuro / claro / ajedrez, 48-32-24-16 px, una tinta, anillo guía 66dp |
| `build_icono.py` | regenera todo (Inkscape headless + PIL) |

## Medidas (sobre 1024)
- Círculo seguro del adaptive icon: 66/108 del lienzo = **radio 312,9 px**. La marca se encajó por su
  circunferencia mínima: radio real de tinta **302,3 px** → entra con 10,6 px de aire.
- Alto de la J: 565 px. Chispa: radio 108 px (diámetro 216). Luz entre J y chispa: 35 px.
- Zona visible del sistema: 72/108 (66,7 % del lienzo).

## Para Android (lo aplica quien toque el código)
- `ic_launcher_background` = `#0A1622` (plano). Foreground = `jecagent-adaptive-foreground-1024.png`.
- Si se quiere el halo: usar `jecagent-icon-1024.png` como foreground a sangre (ya trae el degradado
  hasta `#0A1622` en los bordes, así que el fondo plano no se nota).
- Legacy `ic_launcher`: `jecagent-icon-1024.png`.

## QA
- Hoja en oscuro, claro y ajedrez: sin recortes ni halos sucios; la marca no toca el borde del círculo.
- 48 / 32 / 24 / 16 px: J y chispa siguen legibles por separado a 16 px (la chispa queda como punto cian).
- Una tinta: el alfa del foreground pasa a negro sobre blanco sin perder las dos formas.
- Pendiente de probar en el celular: el launcher real (tema claro/oscuro del sistema, iconos temáticos).
