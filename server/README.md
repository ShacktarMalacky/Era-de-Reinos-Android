# Servidor competitivo — Era de Reinos

Backend ligero y **sin dependencias externas** en **Node.js 22** (`node:http`, `node:sqlite`, `node:crypto`) para las temporadas asincrónicas mundiales de **Era de Reinos — Android**.

## Garantías de justicia y seguridad

- **Autoridad del servidor**: el cliente envía únicamente la secuencia ordenada de comandos (`commands`). El servidor valida cada movimiento desde la semilla oficial de la temporada, ejecuta la simulación determinista y calcula puntuación y rango. Cualquier campo `score`, `rank` o `timestamp` enviado por el cliente se ignora.
- **Mismas condiciones iniciales**: la temporada define `seed`, `rulesVersion`, `maxYears`, `targetProvinces`, `startingGold`, `startingManpower` y expone un `configHash` SHA-256 para verificación.
- **Antiduplicados e idempotencia**: cada envío requiere `idempotencyKey` (reintento seguro) y el servidor rechaza repetir la misma secuencia de comandos (`commandHash`).
- **Rate limiting**: ventana deslizante por IP y por jugador (`429 Too Many Requests` + `Retry-After`).
- **Privacidad**: registro anónimo sin correo, nombre real ni ubicación; los tokens bearer se almacenan **únicamente** como hash SHA-256 en SQLite y nunca se registran en logs.
- **Sin secretos en el repositorio**: puerto, host y ruta de SQLite se configuran con variables de entorno.

## Ejecución local

Requiere **Node.js >= 22.5**.

```sh
cd server
PORT=8080 DB_PATH=./data/competitive.sqlite npm start
```

Para pruebas automatizadas:

```sh
cd server
npm test
```

## Endpoints

| Método | Ruta | Auth | Descripción |
| --- | --- | --- | --- |
| `GET` | `/health` | No | Estado del servidor, `protocolVersion` y `serverTime` |
| `GET` | `/v1/seasons/active` | No | Temporada activa, reglas, `seed` y `configHash` |
| `POST` | `/v1/players/register` | No | Registro anónimo; devuelve `playerId` y `token` una sola vez |
| `POST` | `/v1/seasons/:seasonId/submissions` | Bearer | Re-simula `commands`, valida y guarda puntuación verificada |
| `GET` | `/v1/seasons/:seasonId/leaderboard?page=1&pageSize=20` | No | Clasificación paginada (mejor partida por jugador) |

## Bloqueo externo para producción

El backend está listo para desplegarse con `server/Dockerfile` en cualquier proveedor de bajo costo (VPS, Fly.io, Railway, Render) con volumen persistente para `DB_PATH` y **HTTPS** obligatorio. Este repositorio no incluye un endpoint desplegado ni credenciales.
