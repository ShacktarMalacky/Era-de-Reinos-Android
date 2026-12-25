---
name: add-game-mechanic
description: Guía para añadir o ajustar mecánicas de campaña en Era de Reinos (economía, diplomacia, combate, misiones, eventos de era o IA rival) dentro de MainActivity.kt sin romper partidas guardadas ni el balance.
---

# Añadir o ajustar una mecánica de campaña

## Cuándo usar este skill

- Añadir nuevas acciones del jugador, recursos, edificios, crisis/eventos, misiones o comportamientos de IA.
- Modificar fórmulas de economía, moral, estabilidad, prestigio, desgaste bélico o combate.
- Cambiar el grafo de provincias o el mapa hexagonal en `RealmMap`.

## Flujo paso a paso

1. **Identifica los puntos afectados en `android/app/src/main/java/com/shacktar/eraempires/MainActivity.kt`**:
   - Modelo de datos (`Province`, `Realm`, propiedades de `Campaign`).
   - Inicialización (`newGame()`).
   - Regla o acción (`improve()`, `recruit()`, `fortify()`, `diplomacy()`, `declareWar()`, `makePeace()`, `attack()`, `endYear()`, `applyEraEvent()`, `aiTurns()`, `refreshMission()`).
   - Persistencia (`save()` y `load()`).
   - Interfaz y mapa (`refresh()`, `buildUi()`, `RealmMap`).
2. **Preserva invariantes**:
   - Respeta el presupuesto `actions` y la condición `!over`.
   - Mantén alineados los pronósticos (`projectedGoldChange()`, `projectedManpowerGain()`, `battleForecast()`) con los cálculos reales en `endYear()` y `attack()`.
   - Usa `Random(seed)` para mantener aleatoriedad determinista.
   - Escribe todos los textos de UI, reportes y `addLog()` en español.
3. **Actualiza la persistencia de forma retrocompatible**:
   - Serializa campos nuevos en `save()`.
   - Deserialízalos en `load()` con `optInt` / `optBoolean` / `optString`, valor por defecto y `.coerceIn(...)`.
4. **Revisa la UI vertical (`portrait`)**:
   - Si agregas botones o líneas en `resourcesView` / `report`, verifica que las alturas `dp(...)` y `ScrollView` no recorten contenido.
   - Si modificas posiciones o hitboxes en `RealmMap.onDraw()`, aplica el mismo cambio en `RealmMap.onTouchEvent()`.
5. **Actualiza documentación si cambia la experiencia de juego**: ajusta la lista de características en `android/README.md`.
6. **Compila para verificar**: usa el skill `build-android-apk` (`gradle --no-daemon -p android assembleRelease`).

## Gotchas

- **Textos de recompensa sincronizados**: en `refreshMission()`, usa siempre la variable calculada (`goldReward`) tanto para sumar oro como en `lastReport` y `addLog()`.
- **No añadas dependencias ni red**: mantén el juego offline y basado únicamente en Android SDK + Kotlin stdlib + `org.json`.
- **Propiedad intelectual original**: evita nombres o referencias de *Europa Universalis IV*.
