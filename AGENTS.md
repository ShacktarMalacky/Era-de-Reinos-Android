# AGENTS.md

Guía rápida para agentes de código que trabajen en **Era de Reinos — Android** (`com.shacktar.eraempires`).

## Comandos de compilación y prueba

No hay `./gradlew` en este repositorio. Desde la raíz (requiere JDK 17, Android SDK 35, Gradle 8.9 y Node.js >= 22.5):

```sh
npm --prefix server test
gradle --no-daemon -p android testDebugUnitTest
gradle --no-daemon -p android assembleRelease
```

Artefacto: `android/app/build/outputs/apk/release/app-release.apk` (firmado con llave debug de Gradle para instalación directa; no es firma de Google Play).

## Reglas esenciales

- **Campaña offline intacta**: la campaña clásica (`MainActivity.kt`, guardado `"campaign"`) sigue siendo **100 % offline**. El permiso `INTERNET` se usa solo en el módulo separado de competencia asincrónica (`competitive/` + `server/`).
- **Original y sin secretos**: sin referencias a EU4, sin secretos en el APK/repo y sin dependencias de runtime externas nuevas salvo petición explícita.
- **Idioma**: UI, mensajes de crónica, READMEs y notas de release en **español**.
- **Paridad competitiva**: cualquier cambio en `competitive/CompetitiveEngine.kt` o `server/src/engine.js` debe mantener sincronizado `shared/competitive-golden.json`.
- **Guardado compatible**: en `Campaign.load()` usa siempre `opt*` con valores por defecto y `.coerceIn(...)` para no romper partidas guardadas; `CompetitiveStorage` usa su propio archivo de preferencias.
- **Fórmulas sincronizadas**: mantén alineados `projectedGoldChange()`/`projectedManpowerGain()` con `endYear()`, y `battleForecast()` con `attack()`.

## Documentación detallada

- `.github/copilot-instructions.md` — contexto general del repositorio.
- `.github/instructions/` — reglas específicas para Kotlin Android y Gradle/CI.
- `.github/skills/` — procedimientos para compilar el APK, añadir mecánicas y preparar releases.
- `.github/agents/game-reviewer.agent.md` — agente de revisión especializado en el proyecto.
