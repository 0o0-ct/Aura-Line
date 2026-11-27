# Medición de frames del arrastre de faders (JankStats)

Se añadió `FaderJankMonitor` (app) sobre `androidx.metrics:metrics-performance:1.0.0-alpha04`
(versión compatible con AGP 8.5). El monitor solo escribe en logcat si se habilita:

```
adb shell setprop log.tag.FaderJank DEBUG
```

Cada línea es `FaderJank: frameMs=<ms>,jank=<bool>`; se filtran las líneas emitidas
durante la ráfaga de 20 arrastres (`adb shell input swipe ...`).

## Dispositivo

Samsung SM-G998U1 (S21 Ultra), Android 15 / API 35, 1440×3200, conexión USB.

## Protocolo

1. `adb install -r <apk>; adb shell am force-stop com.auraline.app; monkey -p ...`
2. Ajustar → pestaña «Faders».
3. `adb logcat -c`
4. 20swipes alternating `input swipe 608 2100 608 1800 200` / inverso, con `sleep 0.15` entre ellos.
5. `adb logcat -d -s FaderJank:D > jank.txt` y cálculo de media, p50, p95, p99, máx y n.º de janks.

El mismo monitor y protocolo se aplicaron al baseline `b526971` (worktree temporal),
recompilado con el mismo artifacto de JankStats y firmado con el mismo keystore debug.

## Resultados (JankStats `frameDurationUiNanos`)

| Versión | Build | frames | media | p50 | p95 | p99 | máx | jank |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Nueva (6e87694 + fix) | release (R8) | 465 | 5,094 ms | 4,586 | 9,088 | 12,428 | 13,925 | 0 |
| Nueva (6e87694 + fix) | debug | 183 | 33,968 ms | 33,081 | 55,085 | 63,032 | 67,888 | 21 |
| Baseline b526971 | release (R8) | 588 | 2,880 ms | 2,745 | 4,812 | 6,798 | 13,407 | 0 |
| Baseline b526971 | debug | 250 | 5,317 ms | 4,472 | 11,579 | 19,689 | 24,439 | 0 |

## Limitaciones

- Con `adb shell input swipe` no se logró arrastrar de forma fiable el `BandFader` de
  `b526971`: el scroll vertical de la página se quedaba el gesto y el valor de ganancia
  no cambiaba. Por tanto, las cifras del baseline corresponden en gran medida a frames
  de scroll, no a 20 arrastres de fader confirmados. Sí se confirma el arrastre en la
  versión nueva: el valor pasó a -0,1 dB en la banda 27 Hz y el panel mostró exactamente
  el mismo valor, sin desplazamiento de página.
- La pantalla nueva muestra los 25 faders a la vez; la antigua mostraba 8 por página
  («Página 1/4»), por lo que la comparación no es estrictamente la de un único componente.
- No se ejecutó Macrobenchmark: el módulo `benchmark` no existe en este repositorio
  y AGP 8.5 / compose-bom 2024.03.00 no lo tienen configurado. JankStats es la medición
  disponible.
- El dispositivo estaba conectado por USB y con el motor de audio activo; no se controló
  la temperatura, la carga de la batería ni otras apps en segundo plano.
