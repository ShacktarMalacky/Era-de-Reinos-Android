# Era de Reinos — Instrucciones para GitHub Copilot

Juego original de gran estrategia por turnos **100 % nativo para Android**. La **campaña clásica permanece completamente offline**; el **modo competitivo asincrónico** es un módulo separado que usa red solo para temporadas, verificación en servidor y clasificación mundial.

## Reglas fundamentales del proyecto

- **Propiedad intelectual original**: nunca añadas código, nombres, marcas, mecánicas copiadas literalmente ni recursos de *Europa Universalis IV* u otras franquicias.
- **Idioma**: todo el texto visible al usuario (provincias, botones, informes, crónica, READMEs y mensajes de release) debe estar en **español**. Los identificadores de código y archivos siguen en inglés (salvo nombres propios del mapa y eventos).
- **Campaña offline intacta**: no rompas ni migres la campaña clásica ni su clave de guardado `"campaign"`. El permiso `INTERNET` se usa únicamente en el modo competitivo (`competitive/`), con HTTPS obligatorio en producción (`network_security_config.xml`). Sin SDKs de terceros innecesarios en el APK.
- **No hay Gradle Wrapper (`./gradlew`)**: ejecuta siempre Gradle del sistema desde la raíz del repositorio.

## Estructura del repositorio

- `android/settings.gradle.kts` — configuración del proyecto raíz (`EraDeReinos`, módulo único `:app`).
- `android/build.gradle.kts` — AGP `8.7.3` y Kotlin `2.0.21`.
- `android/app/build.gradle.kts` — `com.shacktar.eraempires`, `minSdk = 24`, `compileSdk/targetSdk = 35`, `versionCode = 6`, `versionName = "1.5.0"`, `BuildConfig.COMPETITIVE_API_BASE_URL` opcional (vacío por defecto).
- `android/app/src/main/AndroidManifest.xml` — actividades `MainActivity` (offline) y `competitive.CompetitiveActivity` (verticales).
- `android/app/src/main/java/com/shacktar/eraempires/MainActivity.kt` — campaña clásica offline (`Province`, `Realm`, `Campaign`, `MainActivity`, `RealmMap`).
- `android/app/src/main/java/com/shacktar/eraempires/competitive/` — modelos puros, `CompetitiveEngine`, `CompetitiveStorage`, `CompetitiveService` y `CompetitiveActivity`.
- `android/app/src/test/java/com/shacktar/eraempires/` — pruebas JVM (paridad, puntuación, validación, errores de red y almacenamiento aislado).
- `server/` — backend autoritativo sin dependencias externas en Node.js 22 (`node:http`, `node:sqlite`, `node:crypto`) y pruebas con `npm test`.
- `shared/competitive-golden.json` — vector compartido de paridad Kotlin ↔ Node.js.
- `docs/competitive-architecture.md` — reglas, fórmula de puntuación, antitrampa y pendientes de despliegue.
- `android/README.md` — documentación de campaña y construcción.
- `.github/workflows/android.yml` — CI para pruebas de backend, pruebas unitarias Android, compilación del APK `release` y publicación de release.

## Construcción y verificación

Requisitos: **JDK 17**, **Android SDK 35**, **Gradle 8.9** y **Node.js >= 22.5** (para backend).

```sh
cd server && npm test
gradle --no-daemon -p android testDebugUnitTest
gradle --no-daemon -p android assembleRelease
```

- APK generado: `android/app/build/outputs/apk/release/app-release.apk`.
- La variante `release` usa `signingConfigs.getByName("debug")` e `isMinifyEnabled = false` de forma intencional para generar un APK instalable desde CI (**no** es firma de Google Play).

## Invariantes que debes preservar

1. **Compatibilidad de guardado JSON**: `Campaign.save()` y `Campaign.load()` persisten la partida en `SharedPreferences` (`getPreferences(MODE_PRIVATE)`, clave `"campaign"`). Todo campo nuevo debe leerse con `optInt` / `optBoolean` / `optString`, valor por defecto seguro y `.coerceIn(...)`.
2. **Coherencia entre vista previa y ejecución**:
   - `projectedGoldChange()` y `projectedManpowerGain()` deben coincidir con los cálculos de `endYear()`.
   - `battleForecast()` debe reflejar la misma fórmula base y rangos que `attack()`.
3. **Aleatoriedad determinista**: usa `Random(seed)` como en `attack()`, `applyEraEvent()` y `aiTurns()`.
4. **Orientación y layout**: `MainActivity` es vertical (`portrait`) con alturas `dp(...)` fijas dentro de un `ScrollView`. Al añadir controles, revisa que quepan sin recortarse.
5. **Flujo de CI y releases**: `.github/workflows/android.yml` solo se dispara en cambios de `android/**` o `.github/workflows/android.yml`, y publica la release con un tag fijo (`v0.6.0`).

## Guías adicionales del repositorio

- Instrucciones por ruta: `.github/instructions/android-kotlin.instructions.md` y `.github/instructions/ci-and-release.instructions.md`.
- Skills para tareas repetibles: `.github/skills/build-android-apk/`, `.github/skills/add-game-mechanic/` y `.github/skills/prepare-release/`.
- Agente personalizado: `.github/agents/game-reviewer.agent.md` (revisión de cambios sin editar archivos).
