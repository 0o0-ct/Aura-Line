# Fuentes tipográficas de AuraLine

## Barlow (fuente propia de la app)

- Archivos: `core/ui/src/main/res/font/barlow_{regular,medium,semibold,bold}.ttf`
- Familia: `AuraFontFamily` en `core/ui/.../theme/AuraTheme.kt`
- Proyecto: https://github.com/jpt/barlow
- Licencia: SIL Open Font License 1.1 (OFL) — https://openfontlicense.org
- Uso: sustituye a Roboto en toda la UI (hallazgo 9 de la auditoría de UI).
  Todos los estilos de `AuraTypography` declaran `fontFeatureSettings = "tnum"`
  (cifras tabulares) para que los valores en dB/Hz no bailen al cambiar.
