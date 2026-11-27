# AuraKit: especificación visual e implementación de AuraLine

## Estado

Implementación de Rediseño de UI Completada. Esta especificación documenta el sistema de diseño visual de instrumentos de audio para AuraLine (Fases 0 a 6).

## Dirección de producto

AuraLine se siente y opera como un instrumento de audio profesional: oscuro, silencioso y preciso. La
interfaz reserva el contraste y el color para aquello que altera el sonido:
motor, selección, curva compuesta y valor que se está editando. El resto crea contexto sin competir.

No reproduce plataformas de consumo genéricas ni copia sistemas externos. Toma como referencias conceptuales
la jerarquía, el cuidado espacial y el cristal contenido en la instrumentación de audio moderna; todos los
componentes y tokens son propios y optimizados para Jetpack Compose y dibujado dinámico en Canvas.

## AuraKit

AuraKit vive en `:core:ui` y es un conjunto de componentes stateless. Los componentes reciben valores
y callbacks; no conocen ViewModel, repositorio, `AuraLineEngine` ni persistencia.

### Capas de profundidad

| Nivel | Uso | Tratamiento |
|---|---|---|
| L0 Canvas | Fondo | Glows de luz ambiental reactivos al acento |
| L1 Surface | Cards y grupos | Superficie tonal L1, borde sutil |
| L2 Raised | Faders, chips seleccionados, perilla y curva | Superficie elevada L2, borde de foco, sombra direccional |
| L3 Floating | Dock flotante inferior, Riel lateral | Cristal con gradientes y sombras suaves estilo instrumento |
| L4 Overlay | Bottom Sheets y Diálogos | Superficie opaca/translúcida controlada L4 con scrim |

### Capacidades por API

- API 33+: Rendimiento nativo de Compose y Canvas.
- API 31–32: Degradados de cristal sin sobrecoste de recomposición.
- API 28–30: Alternativa opaca/translúcida elegante sin blur rasterizado.
- Ningún blur afecta al espectro animado en vivo ni a la curva en movimiento.

## Tokens y Paletas

Los tokens se exponen desde `AuraColors` y `AuraTheme`. Todas las 30 paletas de `AuraPalettes` garantizan
contraste WCAG AA (≥ 4.5:1 para texto secundario en todas las superficies L0-L2 y `onAccent` ≥ 4.5:1).

### Geometría y Accesibilidad

- Área táctil mínima: 48 dp en todos los nodos, faders y botones.
- Tipografía: Barlow con cifras tabulares (`tnum`) para dB, Hz y frecuencias sin saltos.
- Semántica TalkBack completa en nodos y faders (`stateDescription` e incremental de ±0.5 dB).
