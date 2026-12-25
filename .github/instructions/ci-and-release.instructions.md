---
applyTo: ".github/workflows/*.yml,android/**/build.gradle.kts,android/gradle.properties,android/settings.gradle.kts"
---

# Convenciones de Gradle, CI y Releases

- **Versiones sincronizadas**: mantén coherencia entre:
  - `.github/workflows/android.yml` (`java-version: '17'`, `gradle-version: '8.9'`).
  - `android/app/build.gradle.kts` (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 24`, Java/Kotlin target `17`).
  - `android/README.md` (requisitos de construcción).
- **Sin Gradle Wrapper**: CI usa `gradle/actions/setup-gradle@v4` con `gradle-version: '8.9'` y ejecuta `gradle --no-daemon -p android assembleRelease`. No cambies los comandos a `./gradlew` a menos que añadas el wrapper completo.
- **Firma de CI**: `signingConfig = signingConfigs.getByName("debug")` en `release` es intencional para generar un APK instalable en pruebas. Nunca commitees keystores privados ni contraseñas en el repositorio ni digas que este APK es apto para subir a Google Play.
- **Tag de release en CI**: `.github/workflows/android.yml` tiene fijado `v0.6.0` (con `if gh release view v0.6.0 ... exit 0`). Cuando subas `versionCode`/`versionName` en `android/app/build.gradle.kts`, actualiza también el tag, `--title` y `--notes` en el workflow si se espera una nueva release pública.
- **Filtros de `paths` en CI**: el workflow solo corre en cambios dentro de `android/**` o `.github/workflows/android.yml`. Cambios solo en `.github/instructions/**`, `.github/skills/**` o `AGENTS.md` no disparan la compilación.
- **Dependencias**: `android/settings.gradle.kts` usa `RepositoriesMode.FAIL_ON_PROJECT_REPOS`. No declares repositorios dentro de `android/app/build.gradle.kts`.
