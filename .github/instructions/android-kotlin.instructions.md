---
applyTo: "android/**/*.kt"
---

# Convenciones Kotlin y Android (`MainActivity.kt`)

## Arquitectura actual

- **Campaña clásica offline** en `android/app/src/main/java/com/shacktar/eraempires/MainActivity.kt`:
  - `Province` y `Realm`: modelos de datos (`data class`) con estado mutable para campaña en memoria.
  - `Campaign`: estado completo del juego, acciones del jugador, `endYear()`, `applyEraEvent()`, `aiTurns()`, `refreshMission()`, `save()` y `load()`.
  - `MainActivity`: interfaz programática (`LinearLayout`, `ScrollView`, `TextView`, `Button`), paleta oscura/dorada y persistencia en `SharedPreferences` (`getPreferences(MODE_PRIVATE)`, clave `"campaign"`).
  - `RealmMap`: `View` personalizado que dibuja la cuadrícula hexagonal escalonada de 4×4 (16 provincias) y gestiona toques en `onTouchEvent`.
- **Modo competitivo asincrónico** en `android/app/src/main/java/com/shacktar/eraempires/competitive/`:
  - `CompetitiveModels.kt`, `CompetitiveEngine.kt` (puro Kotlin, espejo de `server/src/engine.js` con PRNG `xorshift32`), `CompetitiveStorage.kt` (preferencias aisladas `"era_de_reinos_competitive"`), `CompetitiveService.kt` y `CompetitiveActivity.kt`.
  - Nunca mezcles `SharedPreferences` del modo competitivo con `"campaign"`, ni uses reloj local para validar temporadas o puntuaciones.

## Persistencia JSON (`Campaign.save` / `Campaign.load`)

Claves existentes (no las renombres sin migración):

- Raíz: `year`, `selected`, `over`, `result`, `lastReport`, `actions`, `missions`, `missionName`, `missionProgress`, `missionTarget`, `legacy`, `crisisName`, `crisisTurns`, `crisisSeverity`, `lastEventYear`, `realms`, `provinces`, `log`.
- Cada reino en `realms`: `gold`, `manpower`, `relation`, `war`, `stability`, `prestige`, `weariness`.
- Cada provincia en `provinces`: `owner`, `dev`, `troops`, `fort`, `morale`.

Al añadir un campo nuevo:
1. Dale un valor por defecto en el constructor o propiedad.
2. Escríbelo en `save()`.
3. Léelo en `load()` con `optInt` / `optBoolean` / `optString` y `.coerceIn(...)` si aplica.

## Invariantes de juego y balance

- **Acciones y límites**: la mayoría de órdenes requieren `!over && actions > 0`, validan dueño/recursos y decrementan `actions`. Límites actuales: `development <= 5`, `fort <= 3`, `troops <= 100`, `manpower <= 150`, `morale in 20..100`, `stability/prestige/warWeariness in 0..100`, victoria en `>= 11` provincias y derrota en `0`.
- **Sincronía vista previa ↔ cálculo real**:
  - Si cambias impuestos, bono de estabilidad o mantenimiento en `endYear()`, actualiza `projectedGoldChange()` y `projectedManpowerGain()`.
  - Si cambias moral, fortificación o rango aleatorio en `attack()`, actualiza `battleForecast()`.
- **Recompensas de misiones**: en `refreshMission()`, el mensaje de `lastReport` y el registro de crónica usan `goldReward` (`40 + completedMissions * 10`); mantén texto y cálculo alineados al modificar recompensas.
- **RNG determinista**: usa `Random(seed)` para combate, eventos de era y declaraciones de guerra de la IA.
- **Límites de `log`**: `addLog()` antepone eventos nuevos y mantiene máximo 8 entradas (`MainActivity.refresh()` muestra las primeras 5).

## UI y mapa (`MainActivity` y `RealmMap`)

- No uses Compose ni XML salvo solicitud explícita; reutiliza los helpers `text()`, `dp()` y `button()`.
- `MainActivity` está bloqueada en `portrait`. Revisa las alturas fijas (`dp(58)`, `dp(310)`, `dp(88)`, `dp(164)`) dentro de `ScrollView` si agregas filas de información o botones.
- Mantén sincronizada la geometría de `RealmMap.onDraw()` y `RealmMap.onTouchEvent()` (`cols = 4`, `rows = 4`, desplazamiento `cellW * 0.06f` en filas impares, radio `min(cellW * 0.47f, cellH * 0.47f)`, tolerancia `size * size * 1.8f`).
- Conserva `performClick()` en `onTouchEvent()` por accesibilidad Android.
