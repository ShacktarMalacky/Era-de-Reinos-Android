import http from 'node:http';
import { computeCommandHash, PROTOCOL_VERSION, replayAndScore, RULES_VERSION } from './engine.js';
import { SlidingWindowRateLimiter } from './rateLimit.js';
import {
  MAX_BODY_BYTES,
  parsePagination,
  sanitizeAlias,
  validateCommands,
  validateIdempotencyKey,
  validateProtocolVersion,
} from './validation.js';

function sendJson(res, status, payload, extraHeaders = {}) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'X-Content-Type-Options': 'nosniff',
    'X-Protocol-Version': String(PROTOCOL_VERSION),
    'Cache-Control': 'no-store',
    ...extraHeaders,
  });
  res.end(body);
}

function readJsonBody(req, maxBytes = MAX_BODY_BYTES) {
  return new Promise((resolve, reject) => {
    let bytes = 0;
    const chunks = [];
    let tooLarge = false;
    let aborted = false;
    req.on('data', (chunk) => {
      bytes += chunk.length;
      if (bytes > maxBytes * 16) {
        aborted = true;
        reject({ status: 413, code: 'PAYLOAD_TOO_LARGE', message: 'La solicitud excede el tamaño máximo.' });
        req.destroy();
        return;
      }
      if (bytes > maxBytes) {
        tooLarge = true;
        chunks.length = 0;
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (aborted) return;
      if (tooLarge) {
        reject({ status: 413, code: 'PAYLOAD_TOO_LARGE', message: 'La solicitud excede el tamaño máximo.' });
        return;
      }
      if (chunks.length === 0) {
        resolve({});
        return;
      }
      try {
        const parsed = JSON.parse(Buffer.concat(chunks).toString('utf8'));
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
          reject({ status: 400, code: 'INVALID_JSON', message: 'Se esperaba un objeto JSON.' });
          return;
        }
        resolve(parsed);
      } catch {
        reject({ status: 400, code: 'INVALID_JSON', message: 'JSON mal formado.' });
      }
    });
    req.on('error', () => {
      if (!aborted) reject({ status: 400, code: 'READ_ERROR', message: 'Error leyendo la solicitud.' });
    });
  });
}

function getBearerToken(req) {
  const header = req.headers.authorization;
  if (!header || typeof header !== 'string') return null;
  if (!header.startsWith('Bearer ')) return null;
  const token = header.slice(7).trim();
  return token.length >= 20 ? token : null;
}

function getClientIp(req) {
  return req.socket?.remoteAddress || 'unknown';
}

export function createCompetitiveApp({
  db,
  nowFn = () => Date.now(),
  registerLimiter = new SlidingWindowRateLimiter({ windowMs: 60_000, maxRequests: 10, nowFn }),
  submitLimiter = new SlidingWindowRateLimiter({ windowMs: 60_000, maxRequests: 15, nowFn }),
  readLimiter = new SlidingWindowRateLimiter({ windowMs: 60_000, maxRequests: 60, nowFn }),
  logger = () => {},
}) {
  const server = http.createServer(async (req, res) => {
    const startMs = nowFn();
    const ip = getClientIp(req);
    const url = new URL(req.url || '/', 'http://localhost');
    const method = req.method || 'GET';
    const path = url.pathname;

    try {
      if (method === 'GET' && path === '/health') {
        return sendJson(res, 200, {
          ok: true,
          protocolVersion: PROTOCOL_VERSION,
          rulesVersion: RULES_VERSION,
          serverTime: nowFn(),
        });
      }

      if (method === 'GET' && path === '/v1/seasons/active') {
        const rl = readLimiter.check(`read:${ip}`);
        if (!rl.allowed) {
          return sendJson(
            res,
            429,
            { code: 'RATE_LIMITED', message: 'Demasiadas consultas. Intenta de nuevo en unos segundos.' },
            { 'Retry-After': String(rl.retryAfterSec) },
          );
        }
        const season = db.getActiveSeason();
        if (!season) {
          return sendJson(res, 404, { code: 'NO_ACTIVE_SEASON', message: 'No hay temporada activa.' });
        }
        return sendJson(res, 200, {
          protocolVersion: PROTOCOL_VERSION,
          serverTime: nowFn(),
          season,
        });
      }

      if (method === 'POST' && path === '/v1/players/register') {
        const rl = registerLimiter.check(`reg:${ip}`);
        if (!rl.allowed) {
          return sendJson(
            res,
            429,
            { code: 'RATE_LIMITED', message: 'Límite de registros alcanzado.' },
            { 'Retry-After': String(rl.retryAfterSec) },
          );
        }
        const body = await readJsonBody(req, 4096);
        const headerVersion = req.headers['x-protocol-version'] ?? body.protocolVersion ?? PROTOCOL_VERSION;
        const verCheck = validateProtocolVersion(headerVersion);
        if (!verCheck.ok) {
          return sendJson(res, verCheck.status, { code: verCheck.code, message: verCheck.message });
        }
        const alias = sanitizeAlias(body.alias);
        const player = db.createPlayer(alias);
        logger({ event: 'player_registered', playerId: player.playerId, status: 201 });
        return sendJson(res, 201, {
          protocolVersion: PROTOCOL_VERSION,
          serverTime: nowFn(),
          playerId: player.playerId,
          alias: player.alias,
          token: player.token,
        });
      }

      const submitMatch = path.match(/^\/v1\/seasons\/([A-Za-z0-9._-]+)\/submissions$/);
      if (method === 'POST' && submitMatch) {
        const seasonId = submitMatch[1];
        const ipRl = submitLimiter.check(`sub-ip:${ip}`);
        if (!ipRl.allowed) {
          return sendJson(
            res,
            429,
            { code: 'RATE_LIMITED', message: 'Demasiados envíos. Espera antes de reintentar.' },
            { 'Retry-After': String(ipRl.retryAfterSec) },
          );
        }

        const token = getBearerToken(req);
        const player = db.findPlayerByToken(token);
        if (!player) {
          return sendJson(res, 401, { code: 'UNAUTHORIZED', message: 'Token inválido o ausente.' });
        }

        const playerRl = submitLimiter.check(`sub-player:${player.playerId}`);
        if (!playerRl.allowed) {
          return sendJson(
            res,
            429,
            { code: 'RATE_LIMITED', message: 'Demasiados envíos para este jugador.' },
            { 'Retry-After': String(playerRl.retryAfterSec) },
          );
        }

        const body = await readJsonBody(req);
        const verCheck = validateProtocolVersion(req.headers['x-protocol-version'] ?? body.protocolVersion);
        if (!verCheck.ok) {
          return sendJson(res, verCheck.status, { code: verCheck.code, message: verCheck.message });
        }

        const season = db.getSeasonById(seasonId);
        if (!season) {
          return sendJson(res, 404, { code: 'SEASON_NOT_FOUND', message: 'Temporada no encontrada.' });
        }

        const now = nowFn();
        if (!season.active || now < season.startsAt || now > season.endsAt) {
          return sendJson(res, 409, { code: 'SEASON_CLOSED', message: 'La temporada no está abierta a envíos.' });
        }

        if (body.rulesVersion !== undefined && Number(body.rulesVersion) !== season.rulesVersion) {
          return sendJson(res, 426, {
            code: 'INCOMPATIBLE_VERSION',
            message: `Reglas incompatibles. Se requiere versión ${season.rulesVersion}.`,
          });
        }

        const rawKey = req.headers['idempotency-key'] ?? body.idempotencyKey;
        const idempotencyKey = validateIdempotencyKey(rawKey);
        if (!idempotencyKey) {
          return sendJson(res, 400, {
            code: 'INVALID_IDEMPOTENCY_KEY',
            message: 'Se requiere una clave de idempotencia válida (12-100 caracteres seguros).',
          });
        }

        const existing = db.findSubmissionByIdempotencyKey(idempotencyKey);
        if (existing) {
          if (existing.playerId !== player.playerId || existing.seasonId !== seasonId) {
            return sendJson(res, 409, {
              code: 'DUPLICATE_SUBMISSION',
              message: 'Clave de idempotencia ya utilizada.',
            });
          }
          const rank = db.getPlayerRank(seasonId, player.playerId);
          return sendJson(res, 200, {
            protocolVersion: PROTOCOL_VERSION,
            serverTime: now,
            submissionId: existing.submissionId,
            seasonId,
            playerId: player.playerId,
            alias: player.alias,
            score: existing.score,
            rank,
            duplicate: true,
            status: existing.status,
            breakdown: existing.breakdown,
          });
        }

        const cmdCheck = validateCommands(body.commands);
        if (!cmdCheck.ok) {
          return sendJson(res, 422, { code: 'INVALID_SUBMISSION', message: cmdCheck.message });
        }

        const commandHash = computeCommandHash(cmdCheck.commands);
        if (db.hasIdenticalCommandHash(player.playerId, seasonId, commandHash)) {
          return sendJson(res, 409, {
            code: 'DUPLICATE_SUBMISSION',
            message: 'Ya enviaste una partida idéntica en esta temporada.',
          });
        }

        // El servidor ignora explícitamente cualquier score, rank o timestamp enviado por el cliente.
        const replay = replayAndScore(season, cmdCheck.commands);
        if (!replay.valid) {
          return sendJson(res, 422, {
            code: 'INVALID_SUBMISSION',
            message: `Partida rechazada en comando #${replay.failedAtIndex}: ${replay.error}`,
          });
        }

        const saved = db.saveSubmission({
          seasonId,
          playerId: player.playerId,
          idempotencyKey,
          commandHash,
          commands: cmdCheck.commands,
          protocolVersion: PROTOCOL_VERSION,
          rulesVersion: season.rulesVersion,
          score: replay.breakdown.totalScore,
          breakdown: replay.breakdown,
          yearsPlayed: replay.breakdown.yearsPlayed,
          provincesOwned: replay.breakdown.provincesOwned,
          won: replay.breakdown.won,
          receivedAt: now,
          status: 'VERIFIED',
        });
        const rank = db.getPlayerRank(seasonId, player.playerId);
        logger({
          event: 'submission_verified',
          seasonId,
          playerId: player.playerId,
          score: saved.score,
          durationMs: nowFn() - startMs,
        });
        return sendJson(res, 201, {
          protocolVersion: PROTOCOL_VERSION,
          serverTime: now,
          submissionId: saved.submissionId,
          seasonId,
          playerId: player.playerId,
          alias: player.alias,
          score: saved.score,
          rank,
          duplicate: false,
          status: saved.status,
          breakdown: saved.breakdown,
        });
      }

      const lbMatch = path.match(/^\/v1\/seasons\/([A-Za-z0-9._-]+)\/leaderboard$/);
      if (method === 'GET' && lbMatch) {
        const seasonId = lbMatch[1];
        const rl = readLimiter.check(`read:${ip}`);
        if (!rl.allowed) {
          return sendJson(
            res,
            429,
            { code: 'RATE_LIMITED', message: 'Demasiadas consultas de clasificación.' },
            { 'Retry-After': String(rl.retryAfterSec) },
          );
        }
        const season = db.getSeasonById(seasonId);
        if (!season) {
          return sendJson(res, 404, { code: 'SEASON_NOT_FOUND', message: 'Temporada no encontrada.' });
        }
        const { page, pageSize } = parsePagination(url.searchParams);
        const lb = db.getLeaderboard(seasonId, page, pageSize);
        return sendJson(res, 200, {
          protocolVersion: PROTOCOL_VERSION,
          serverTime: nowFn(),
          seasonId,
          seasonName: season.name,
          rulesVersion: season.rulesVersion,
          ...lb,
        });
      }

      return sendJson(res, 404, { code: 'NOT_FOUND', message: 'Ruta no encontrada.' });
    } catch (err) {
      if (err && typeof err.status === 'number' && err.code) {
        return sendJson(res, err.status, { code: err.code, message: err.message });
      }
      // Nunca registrar cabeceras Authorization, tokens ni cuerpos con datos del jugador.
      logger({ event: 'server_error', method, path, message: err?.message || 'unknown' });
      return sendJson(res, 500, { code: 'INTERNAL_ERROR', message: 'Error interno del servidor.' });
    }
  });

  return server;
}
