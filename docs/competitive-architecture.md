# Arquitectura del modo competitivo asincrónico

## Separación entre modo offline y modo competitivo

- **Campaña clásica (`MainActivity.kt`)**: permanece **100 % offline** y conserva sin cambios su guardado local (`SharedPreferences` por defecto de `MainActivity`, clave `"campaign"`).
- **Competencia mundial asincrónica (`competitive/` + `server/`)**: modo separado por temporadas con reglas iguales para todos. Solo usa red al consultar la temporada activa, registrar un jugador anónimo, enviar una partida para verificación o leer la clasificación paginada.

## Arquitectura recomendada y implementada

```text
android/app/src/main/java/com/shacktar/eraempires/
  MainActivity.kt                        # Campaña clásica offline (sin cambios de reglas/guardado)
  competitive/
    CompetitiveModels.kt                 # Modelos puros, PRNG xorshift32, interfaces de servicio/almacenamiento
    CompetitiveEngine.kt                 # Simulación determinista y puntuación pura (Kotlin)
    CompetitiveStorage.kt                # Persistencia aislada ("era_de_reinos_competitive")
    CompetitiveService.kt                # CompetitiveService, HttpCompetitiveService, LocalSandboxCompetitiveService
    CompetitiveActivity.kt               # Pantalla competitiva con estados claros de conexión/carga/error/reintento
server/                                  # Backend autoritativo Node.js 22 (sin dependencias externas)
  src/engine.js                          # Espejo exacto de CompetitiveEngine.kt
  src/db.js                              # SQLite nativo (node:sqlite), tokens hasheados (SHA-256)
  src/validation.js                      # Sanitización de alias, límites, versiones y paginación
  src/rateLimit.js                       # Limitador por ventana deslizante (IP y jugador)
  src/app.js                             # API HTTP v1 (/health, /v1/seasons/active, /v1/players/register, submissions, leaderboard)
  src/index.js                           # Entrada configurable por env (PORT, HOST, DB_PATH)
shared/
  competitive-golden.json                # Vector compartido para garantizar paridad exacta Kotlin ↔ Node.js
```

**Costo operativo**: el backend no usa dependencias externas ni base de datos administrada; cabe en un contenedor mínimo (`server/Dockerfile`) con un volumen persistente para SQLite.

## Condiciones iniciales y verificación

Cada temporada define:
- `seasonId`, `seed`, `rulesVersion`, `maxYears` (`15`), `targetProvinces` (`11`), `startingGold` (`125`), `startingManpower` (`85`).
- `configHash`: hash **SHA-256** de esos parámetros en JSON canónico. Tanto Android (`computeCompetitiveConfigHash`) como el servidor (`computeConfigHash`) generan exactamente el mismo hash.
- El PRNG (`DeterministicRng`) usa **`xorshift32`** de 32 bits en ambas plataformas, validado contra `shared/competitive-golden.json`.

## Fórmula determinista de puntuación (`rulesVersion = 1`)

El servidor ejecuta la secuencia de comandos desde la semilla oficial e ignora cualquier `score`, `rank` o `timestamp` enviado por el cliente:

- `provincePoints = provincias_propias * 100`
- `developmentPoints = suma_desarrollo_propio * 20`
- `fortPoints = suma_fuertes_propios * 25`
- `prestigePoints = prestigio * 5`
- `stabilityPoints = estabilidad * 3`
- `legacyPoints = legado * 2`
- `missionPoints = misiones_completadas * 150`
- `goldPoints = min(oro, 500)`
- `victoryBonus = si_ganó ? max(0, (maxYears - yearsPlayed) * 80) + 500 : 0`
- `defeatPenalty = si_0_provincias ? -300 : 0`
- `totalScore = max(0, suma_de_todo)`

Criterios de desempate en clasificación:
1. Mayor `score` (mejor partida verificada del jugador en la temporada).
2. Menor `yearsPlayed`.
3. `receivedAt` del servidor más temprano.

## Medidas antitrampa y privacidad

- **Replay autoritativo**: editar el guardado local o enviar un `score` falso no sirve porque el servidor reproduce cada comando desde la semilla oficial y rechaza movimientos ilegales (`422`).
- **Reloj del teléfono irrelevante**: la duración de la partida depende solo de comandos `END_YEAR` y la apertura/cierre de temporada depende exclusivamente del reloj del servidor.
- **Idempotencia y antiduplicados**: reintentar con la misma `idempotencyKey` devuelve la respuesta original (`duplicate: true`); enviar la misma secuencia con otra clave devuelve `409 DUPLICATE_SUBMISSION`.
- **Rate limiting**: ventana deslizante por IP y por `playerId` (`429` + `Retry-After`).
- **Privacidad y secretos**: registro anónimo (sin correo, nombre real ni ubicación). Los tokens bearer se guardan solo como hash SHA-256 en SQLite, no se incluyen en logs y no hay secretos ni URLs privadas en el APK.
- **HTTPS estricto**: `network_security_config.xml` bloquea HTTP en producción y solo lo permite para `10.0.2.2`, `localhost` y `127.0.0.1` en pruebas locales.

## Riesgos y pendientes antes de abrir a usuarios reales

1. **Bloqueo externo**: aún falta desplegar `server/` en un servidor real con **HTTPS** y volumen persistente para SQLite, y compilar el APK pasando `-PcompetitiveApiBaseUrl=https://tu-dominio`.
2. **Limitador en memoria**: `SlidingWindowRateLimiter` es en proceso; si en el futuro se escalan múltiples réplicas, habrá que moverlo a almacenamiento compartido (p. ej. Redis o SQLite) y configurar `trust proxy` real.
3. **Recuperación de identidad**: el token anónimo vive solo en el dispositivo; si el usuario desinstala la app pierde acceso a esa identidad (para producción se puede añadir autenticación opcional o código de recuperación).
4. **Respaldo de `node:sqlite`**: `node:sqlite` en Node 22 emite `ExperimentalWarning`; conviene probar backups periódicos del archivo `.sqlite` y fijar la versión de Node al desplegar.
5. **Política de `allowBackup`**: `AndroidManifest.xml` mantiene `android:allowBackup="true"` para no alterar la campaña existente; conviene revisar si en producción se quiere excluir el archivo `"era_de_reinos_competitive"` del respaldo automático.
