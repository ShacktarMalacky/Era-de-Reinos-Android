# AGENTS.md

Guía rápida para agentes de código que trabajen en **Era de Reinos — Android** (`com.shacktar.eraempires`).

## Comando de compilación

No hay `./gradlew` en este repositorio. Desde la raíz (requiere JDK 17, Android SDK 35 y Gradle 8.9):

```sh
gradle --no-daemon -p android assembleRelease
```

Artefacto: `android/app/build/outputs/apk/release/app-release.apk` (firmado con llave debug de Gradle para instalación directa; no es firma de Google Play).

## Reglas esenciales

- **Original y offline**: sin referencias a EU4, sin permiso `INTERNET` y sin dependencias externas nuevas salvo petición explícita.
- **Idioma**: UI, mensajes de crónica, READMEs y notas de release en **español**.
- **Código fuente**: toda la aplicación vive en `android/app/src/main/java/com/shacktar/eraempires/MainActivity.kt`.
- **Guardado compatible**: en `Campaign.load()` usa siempre `opt*` con valores por defecto y `.coerceIn(...)` para no romper partidas guardadas.
- **Fórmulas sincronizadas**: mantén alineados `projectedGoldChange()`/`projectedManpowerGain()` con `endYear()`, y `battleForecast()` con `attack()`.
- **Tests**: aún no hay suite de pruebas ni lint configurados en CI.

## Documentación detallada

- `.github/copilot-instructions.md` — contexto general del repositorio.
- `.github/instructions/` — reglas específicas para Kotlin Android y Gradle/CI.
- `.github/skills/` — procedimientos para compilar el APK, añadir mecánicas y preparar releases.
- `.github/agents/game-reviewer.agent.md` — agente de revisión especializado en el proyecto.
