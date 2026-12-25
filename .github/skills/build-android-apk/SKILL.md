---
name: build-android-apk
description: Compila y verifica el APK release instalable de Era de Reinos Android con Gradle 8.9, JDK 17 y Android SDK 35. Úsalo cuando el usuario pida compilar, verificar errores de Kotlin/Gradle o generar el APK.
---

# Compilar APK de Era de Reinos

## Cuándo usar este skill

- Compilar el proyecto tras modificar código en `android/`.
- Diagnosticar errores de Kotlin, AGP o Android SDK.
- Verificar la existencia y tamaño del APK `release`.

## Prerrequisitos

- JDK 17 (`java -version`).
- Gradle 8.9 (`gradle --version`).
- Android SDK 35 con `ANDROID_HOME` o `ANDROID_SDK_ROOT` configurado.

## Flujo paso a paso

1. Verifica las herramientas disponibles en el entorno (`java -version`, `gradle --version`, `echo "$ANDROID_HOME $ANDROID_SDK_ROOT"`).
2. Ejecuta la compilación desde la raíz del repositorio:
   ```sh
   gradle --no-daemon -p android assembleRelease
   ```
3. Comprueba que el artefacto exista:
   ```sh
   ls -lh android/app/build/outputs/apk/release/app-release.apk
   ```
4. Si no existe Android SDK o Gradle 8.9 en el entorno actual, informa claramente qué requisito falta y no des por verificada la compilación.

## Gotchas

- **No existe `./gradlew`**: ejecutar `./gradlew assembleRelease` fallará; usa siempre `gradle --no-daemon -p android assembleRelease`.
- **Firma debug en `release`**: el APK generado se firma automáticamente con la llave debug de Gradle para instalación directa; no es una firma de producción de Google Play.
- **Sin tests en CI**: `assembleRelease` solo valida compilación y empaquetado; no hay pruebas unitarias configuradas actualmente.

## Solución de problemas

| Síntoma | Solución |
| --- | --- |
| `SDK location not found` | Define `ANDROID_HOME` / `ANDROID_SDK_ROOT` apuntando al Android SDK con API 35 instalada. |
| Error de versión de Java | Asegúrate de usar JDK 17 (`sourceCompatibility`, `targetCompatibility` y `jvmTarget` están fijados a `17`). |
| `gradlew: No such file or directory` | Usa `gradle --no-daemon -p android assembleRelease` desde la raíz. |
