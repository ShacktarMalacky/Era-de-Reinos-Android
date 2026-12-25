---
name: prepare-release
description: Prepara una nueva versión y release de Era de Reinos Android sincronizando versionCode/versionName en Gradle, el tag/título/notas en GitHub Actions y la documentación. Úsalo al publicar o planear una nueva release.
---

# Preparar una release de Era de Reinos

## Cuándo usar este skill

- Incrementar `versionCode` o `versionName`.
- Actualizar el tag, título o notas de release en `.github/workflows/android.yml`.
- Preparar un PR de lanzamiento con cambios de versión.

## Flujo paso a paso

1. **Incrementa la versión en `android/app/build.gradle.kts`**:
   - Aumenta `versionCode` en +1 (entero estrictamente mayor que el anterior).
   - Actualiza `versionName` siguiendo versionado semántico (por ejemplo, `"1.5.0"` → `"1.6.0"`).
2. **Actualiza `.github/workflows/android.yml`**:
   - Reemplaza el tag de release en `gh release view <tag>` y `gh release create <tag>` (actualmente `v0.6.0`).
   - Actualiza `--title` y `--notes` en español reflejando los cambios reales incluidos desde la release anterior.
   - Mantén la advertencia de que el APK está firmado con la llave debug de CI y **no** es una firma de Google Play.
3. **Revisa `android/README.md`**: verifica que las características de campaña y requisitos de compilación coincidan con el código actual.
4. **Compila y valida** usando el skill `build-android-apk` antes de abrir el PR o hacer merge a `main`.

## Gotchas

- **El workflow ignora tags existentes**: si no cambias el tag en `.github/workflows/android.yml`, el push a `main` imprimirá `already exists; leaving it unchanged` y no publicará una nueva release.
- **No es publicación de Google Play**: nunca commitees keystores privados ni elimines el aviso de firma debug de CI.
- **Desfase actual entre `versionName` y tag**: el código actual tiene `versionName = "1.5.0"` (`versionCode = 6`) mientras que el tag en `android.yml` es `v0.6.0`; confirma con el propietario qué convención de tag desea antes de cambiarla.
