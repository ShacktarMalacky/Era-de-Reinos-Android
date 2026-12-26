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
- Gana controlando once provincias; la campaña termina si pierdes todas las tuyas.

## Competencia mundial asincrónica (modo separado)

- Desde la pantalla principal puedes entrar a **Competencia mundial** sin afectar la campaña offline ni sus partidas guardadas.
- Funciona por temporadas con la misma semilla y reglas para todos (`shared/competitive-golden.json`).
- El servidor (`server/`, Node.js 22 + SQLite nativo) reproduce la partida y calcula puntuación y rango; la app nunca puede alterar su rango localmente.
- La interfaz diferencia claramente **CLASIFICACIÓN REAL CONECTADA** del **MODO LOCAL DE PRUEBA (NO ES CLASIFICACIÓN MUNDIAL REAL)**.
- Consulta [`docs/competitive-architecture.md`](../docs/competitive-architecture.md) y [`server/README.md`](../server/README.md) para la fórmula de puntuación, API, antitrampa y pasos de despliegue.

## Construcción

Requiere JDK 17, Android SDK 35 y Gradle 8.9 (más Node.js >= 22.5 para el backend). Desde la raíz:

```sh
npm --prefix server test
gradle --no-daemon -p android testDebugUnitTest
gradle --no-daemon -p android assembleRelease
```

Para apuntar a un servidor real con HTTPS al compilar: `-PcompetitiveApiBaseUrl=https://tu-servidor.ejemplo`. Por defecto queda vacío (sin servidor desplegado ni secretos en el APK).

APK instalable: `android/app/build/outputs/apk/release/app-release.apk`.

GitHub Actions compila la variante `release` y publica el APK como artefacto descargable. La build de CI usa la llave debug automática de Gradle para firmar el APK y poder instalarlo; **no es una firma de Play Store**. Para publicar en Google Play hacen falta la llave privada de firma del propietario, revisión de políticas, pruebas en dispositivos y un proceso de publicación separado.
