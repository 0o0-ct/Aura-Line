# AuraLine Expressive — Jetpack Compose Handoff Specification

This specification documents the design system, tokens, motion curves, custom component inventory, Material 3 window-size-class layouts, and Liquid Glass rendering strategy for porting **AuraLine Expressive** from the Next.js interactive reference (`src/`) to Jetpack Compose (`app/src/main/java/com/auraline/app/ui` and `core/ui`).

---

## 1. Color System & Roles

AuraLine uses **10 curated multi-accent palettes**. Every palette defines a deep chromatic background (`bg`), a structural surface (`surface`), and four high-energy accents (`A1..A4`) mapped to destinations and spectral regions.

### 1.1 Section & Spectral Mapping
- **Ahora** → `A1`
- **Ajustar** → `A2`
- **Sonido** → `A3`
- **Perfiles** → `A4`
- **Faders by frequency region**:
  - Sub-bass (`< 100 Hz`) → `A3`
  - Bass (`100 – 499 Hz`) → `A1`
  - Mids (`500 – 3999 Hz`) → `A2`
  - Highs (`≥ 4000 Hz`) → `A4`
- **Aura Line gradient**: continuous linear/sweep gradient `A1 → A2 → A3 → A4` used on EQ curve strokes, the Power Orb perimeter ring, active Dock/Rail aura glow, and patch-bay cables.
- **AA Contrast Rule**: When any accent is rendered as body/label text on `surface`, verify WCAG relative luminance contrast `>= 4.5:1`; if lower, mix 18–35% toward `#FFFFFF` (`ensureReadableAccent`).
- **Fixed Semantic Roles**: `ok = #22C55E`, `warning = #F59E0B`, `error = #EF4444`.

### 1.2 The 10 Palettes (Legacy `p1..p30` Migrated)
| Key | Name | BG | Surface | A1 | A2 | A3 | A4 |
|---|---|---|---|---|---|---|---|
| `cuadruple_dinamico` | Cuádruple Dinámico | `#061D34` | `#11395F` | `#EA0770` | `#FFCC33` | `#00A565` | `#3CB0B6` |
| `frambuesa` | Frambuesa | `#16122E` | `#2E2454` | `#EA4F88` | `#F6A97A` | `#C0369D` | `#FA7876` |
| `ambar_dorado` | Ámbar Dorado | `#181833` | `#312F5D` | `#FFB32B` | `#BB5098` | `#F47F6B` | `#9B72C0` |
| `sol_poniente` | Sol Poniente | `#06131E` | `#102736` | `#FFB701` | `#209EBB` | `#FC8500` | `#8ECAE6` |
| `azul_electrico` | Azul Eléctrico | `#081020` | `#14223B` | `#56E1E9` | `#BB63FF` | `#5B58EB` | `#8E8BFF` |
| `bruma_magenta` | Bruma Magenta | `#071C23` | `#133641` | `#F49BD5` | `#379FAC` | `#CFC0BD` | `#F1BFE2` |
| `esmeralda_menta` | Esmeralda Menta | `#071016` | `#122128` | `#7AB37C` | `#418B7E` | `#F7F4D1` | `#4E977A` |
| `lima_electrica` | Lima Eléctrica | `#05221D` | `#104234` | `#C1FF1C` | `#58BB43` | `#1E8C45` | `#9BE931` |
| `brisa_marina` | Brisa Marina | `#05252A` | `#10474D` | `#98FF98` | `#B39DDB` | `#ADD8E6` | `#4682B4` |
| `rosa_pastel` | Rosa Pastel | `#172739` | `#2F4B68` | `#FF6DA2` | `#4E8BC4` | `#97CBFB` | `#FFC2D9` |

---

## 2. Typography & Shapes

### 2.1 Type Pairing (`core/ui/.../Type.kt`)
- **Display / Headings**: `Space Grotesk` (weights 500, 700; tight tracking `-0.02em`)
- **Body / Controls**: `DM Sans` (weights 400, 500, 700)
- **Numeric Telemetry**: `JetBrains Mono` with `fontFeatureSettings = "tnum"` (all dB, Hz, ms, % readouts)

### 2.2 Mixed Expressive Shapes (`core/ui/.../Shapes.kt`)
- **Buttons / Filter Chips / Selected Dock Pill**: Full Capsule (`CircleShape` / `50%`)
- **Knobs / Power Orb / Palette Swatches**: Circle (`CircleShape`)
- **Bento Metric Tiles & Preset Cartridges**: Squircle `RoundedCornerShape(36.dp)` (continuous corners / G2 smoothing)
- **Asymmetric "Cut" Hero Panels (Stage & Ajustes Sheet)**: `RoundedCornerShape(topStart = 40.dp, topEnd = 8.dp, bottomEnd = 40.dp, bottomStart = 8.dp)`

---

## 3. Motion & Spring Physics

All animations use **transform/alpha/color** only (no layout re-measure during fader drag or spectrum ticks). Respect `LocalReducedMotion` / `Settings.Global.ANIMATOR_DURATION_SCALE`:

| Interaction | Spec | Compose Mapping |
|---|---|---|
| **Dock / Rail Pill Morph** | Expressive spring with slight overshoot | `spring(dampingRatio = 0.68f, stiffness = 420f)` |
| **Power Orb Toggle** | Tactile bounce + ring sweep | `spring(dampingRatio = 0.58f, stiffness = 360f)` |
| **Pressed Squish (Glass / Controls)** | Scale `0.98f` (Glass) / `0.95f` (Solid) | `spring(dampingRatio = 0.75f, stiffness = 600f)` |
| **Section Cross-Fade** | Accent color & stage transition | `tween(durationMillis = 280, easing = FastOutSlowInEasing)` |
| **60 fps Spectrum & Faders** | Direct `Canvas` draw / `graphicsLayer { translationY }` | `Choreographer` / `LaunchedEffect` frame loop, no `State` recomposition of parent tree |

---

## 4. Liquid Glass System (Android 9–15 Strategy)

Glass is reserved **strictly for floating layers** (Dock/Rail, Mini-player, Fader drag value bubbles, Selected-band inspector pill, Bottom sheets, Coach marks). Maximum **3 glass layers visible simultaneously**, never nested.

### 4.1 Parameter Mapping (`g = glassIntensity / 100f`, default `0.70f`)
- `blurRadius = (6f + 30f * g).dp` (`0.dp` when `g == 0f`)
- `saturation = 1f + 0.8f * g`
- `tintAlpha = if (g == 0f) 1f else 0.80f - 0.55f * g`
- `refractionPx = 26f * g`
- `specularRimAlpha = if (g == 0f) 0.14f else 0.15f + 0.65f * g`

### 4.2 Android API-Level Fallback Matrix (`minSdk = 28`, `targetSdk = 35`)
1. **API 33+ (Android 13–15) — Full Liquid Glass + Refraction**:
   - Real backdrop blur via `RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)` (or `Modifier.blur` on captured backdrop layer / Haze library).
   - Optional **AGSL `RuntimeShader`** edge refraction (`createRuntimeShaderEffect`) displacing UV coordinates near the perimeter by `refractionPx`, plus pointer-tracked radial specular glint.
2. **API 31–32 (Android 12–12L) — Real Blur + Specular Rim**:
   - `RenderEffect.createBlurEffect` + `ColorMatrixColorFilter` saturation boost (`1 + 0.8g`) + 1dp gradient specular rim (`topStart` bright → `bottomEnd` soft) + inner top highlight. No AGSL displacement.
3. **API 28–30 (Android 9–11) or `g == 0` / Reduce Transparency — Solid Translucent Fallback**:
   - Force `g = 0` or render solid `surface.copy(alpha = 0.94f)` (opaque `1f` when `g == 0`) with 1dp specular border and accent-tinted elevation shadow, zero blur cost.

---

## 5. Audio-Reactive Aura Backdrop

Four radial light orbs behind content driven directly on GPU (`graphicsLayer` / `Canvas` radial gradients):
- **Sub-bass (`bands 0..3`)** → `A3`
- **Low-mids (`bands 4..9`)** → `A1`
- **Mids (`bands 10..17`)** → `A2`
- **Highs (`bands 18..24`)** → `A4`

When audio is idle, orbs drift gently along Lissajous paths (`reactiveBackdrop = true`); when `prefers-reduced-motion` is active, orbs stay static.

---

## 6. Material 3 Window Size Classes & Canonical Layouts

| Width Breakpoint | Nav Chrome | Ahora | Ajustar | Sonido | Perfiles | Ajustes Sheet |
|---|---|---|---|---|---|---|
| **Compact (`< 600dp`)** | Floating glass bottom dock (4 pills) | Stage top + Bento grid below | Pinned MASTER + 8/12/25 paged faders + "Más" sheet | Patch bay top + selected panel below | Search/chips + cartridge carousel + rails | Single cut-corner sheet (1 col) |
| **Medium (`600–839dp`)** | Floating glass left rail | Stage top/left + 2-col Bento | 12/25 faders + inspector + landscape fullscreen | Patch bay + 2-col module grid | Carousel + 2-col output/bass focus | 2-col grouped rows |
| **Expanded (`≥ 840dp`)** | Floating glass left rail | Supporting pane: Stage left + Bento right | All 25 faders visible + pinned side inspector | Patch bay top + module panels side-by-side | List-detail (library left, live curve preview right) | Two-pane sheet (Appearance/Audio left, Diagnostics right) |

*(Phone landscape `< 500dp` height enters Medium rail + Fullscreen Faders mode automatically in `Ajustar`.)*

---

## 7. Component Inventory (`src/components/ui/` → `core/ui/components/`)

1. **`AuraIcons`**: Custom duotone SVG / Compose `ImageVector` icon family (`2.5.dp` rounded stroke, two accents).
2. **`GlassSurface`**: Specular rim, accent shadow, pointer glint, squish `0.98`, API-gated blur/refraction.
3. **`PowerOrb`**: 96–120dp circle with cycling `A1→A4` aura ring, overshoot spring, overlapping hero cut corner.
4. **`VerticalFader`**: Pointer-captured vertical track, center 0 dB fill colored by frequency region, capsule thumb, glass drag bubble, double-tap reset, keyboard arrows.
5. **`RotaryKnob`**: Drag + arrow rotary dial with arc gauge, center `JetBrains Mono` readout + units, double-tap reset.
6. **`XYPad`**: 2D stereo balance/width pad with aura crosshair puck.
7. **`NavigationDock` / `NavigationRail`**: Spring-morphing active pill (`layoutId` / `animateDpAsState`) with section accent glow.
8. **`CoachTour`**: 3-step glass coach marks (`Mueve un fader`, `Toca el orbe para encender`, `Elige tu color`).
