# Era de Reinos

Juego original de gran estrategia por turnos para Android, completamente offline. Dirige una campaña en un mapa de 16 provincias, administra economía y ejércitos, negocia alianzas y compite con reinos rivales.

## Estado del proyecto

El repositorio contiene una campaña Android nativa jugable, guardado local con recuperación validada y un modo competitivo en desarrollo. La guía describe el alcance actual; el modo competitivo no debe confundirse con una función ya publicada.

## Probar y compilar

- **Guía completa de instalación, campaña, pruebas y compilación:** [android/README.md](android/README.md)
- **Pruebas autocontenidas de recuperación de guardados:** `bash android/scripts/test-save-transaction.sh`
- **Compilar APK release (requiere JDK 17, Android SDK 35 y Gradle 8.9):** `gradle --no-daemon -p android assembleRelease`
- El APK de CI se firma con una clave debug para instalación directa; no es una firma para Google Play.

## Tecnologías

Kotlin y Java para Android, Gradle para la compilación y pruebas de reglas/carga de guardados. La campaña es local y no requiere cuenta ni conexión a un servidor.

## Contribuir

Antes de cambiar reglas de campaña o formatos de guardado, revisa [android/README.md](android/README.md) y ejecuta las pruebas de recuperación. Los cambios se validan con el workflow de Android en GitHub Actions.
