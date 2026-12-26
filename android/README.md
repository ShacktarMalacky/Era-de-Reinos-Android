# Era de Reinos — Android

Juego original de gran estrategia por turnos, nativo para Android y completamente offline. No contiene código, marcas ni recursos de Europa Universalis IV.

## Campaña jugable

- Dirige Valdoria desde el año 1444 en un mapa original de 16 provincias y seis reinos.
- Toca provincias para inspeccionar sus fronteras, terreno, desarrollo, fortaleza y guarnición.
- Invierte oro en desarrollo y recluta regimientos usando reservas de mano de obra.
- Negocia alianzas; declarar la guerra habilita campañas de conquista por provincias vecinas.
- Las batallas comparan ejércitos, guarniciones, fortificaciones y un factor de combate variable.
- Fortifica tus provincias hasta nivel 3 para aumentar su defensa en asaltos y invasiones.
- Las coronas rivales mantienen guarniciones, reclutan tropas y fortifican sus fronteras durante la campaña.
- El desarrollo y el tamaño de los ejércitos tienen límites para mantener campañas equilibradas.
- Consulta ingresos netos, reservas previstas y defensa consolidada antes de pasar al año siguiente.
- Al seleccionar una provincia enemiga adyacente, consulta un rango estimado de ataque y defensa antes de combatir.
- Las órdenes consumen puntos de acción que se regeneran al pasar el año.
- La moral, la estabilidad, el prestigio y el desgaste bélico afectan ahora la economía y las campañas.
- Supera misiones legendarias, acumula legado y asciende a épocas sagradas.
- Cada cinco años pueden surgir crisis, eras doradas, rebeliones, pestes o festivales nacionales.
- Cada año recauda impuestos, paga mantenimiento, recupera reservas y mueve a las demás coronas.
- La partida y el registro de sucesos se guardan localmente entre sesiones.
- Los guardados tienen versión; una partida inválida no reemplaza los datos locales y requiere confirmación antes de iniciar una nueva.
- Gana controlando once provincias; la campaña termina si pierdes todas las tuyas.

## Arquitectura, pruebas y prioridades

- `Campaign` contiene el estado, las reglas y la serialización JSON; `MainActivity` construye la interfaz Android y conserva la campaña en `SharedPreferences`.
- Los guardados nuevos incluyen `saveVersion`. La carga valida su estructura y rangos antes de modificar el estado; los formatos previos sin versión se aceptan como versión 0, conservando el desarrollo y los ejércitos permitidos por versiones antiguas.
- Ejecuta las pruebas autocontenidas de recuperación con `bash android/scripts/test-save-transaction.sh`. Compila con el JDK, no requiere dependencias adicionales.
- La build Android completa requiere JDK 17, Android SDK 35 y Gradle 8.9: `gradle --no-daemon -p android assembleRelease`.

Pendientes priorizados detectados en el ciclo:

1. Rediseñar la misión de once provincias para que no compita con la condición de victoria de campaña.
2. Añadir una leyenda del mapa y etiquetas accesibles para las provincias y sus estados.
3. Incorporar un Gradle Wrapper para hacer reproducibles las builds sin instalar Gradle globalmente.

## Construcción

Requiere JDK 17, Android SDK 35 y Gradle 8.9. Desde la raíz:

```sh
gradle --no-daemon -p android assembleRelease
```

APK instalable: `android/app/build/outputs/apk/release/app-release.apk`.

GitHub Actions compila la variante `release` y publica el APK como artefacto descargable. La build de CI usa la llave debug automática de Gradle para firmar el APK y poder instalarlo; **no es una firma de Play Store**. Para publicar en Google Play hacen falta la llave privada de firma del propietario, revisión de políticas, pruebas en dispositivos y un proceso de publicación separado.
