import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createCompetitiveApp } from '../src/app.js';
import { CompetitiveDatabase, hashToken } from '../src/db.js';
import { COMMAND_TYPES, PROTOCOL_VERSION, RULES_VERSION } from '../src/engine.js';
import { SlidingWindowRateLimiter } from '../src/rateLimit.js';

async function startTestServer({ dbPath = ':memory:', nowFn = () => Date.now(), submitMax = 15, logs = [] } = {}) {
  const db = new CompetitiveDatabase(dbPath, nowFn);
  const season = db.ensureDefaultSeason();
  const app = createCompetitiveApp({
    db,
    nowFn,
    submitLimiter: new SlidingWindowRateLimiter({ windowMs: 60_000, maxRequests: submitMax, nowFn }),
    logger: (entry) => logs.push(entry),
  });
  await new Promise((resolve) => app.listen(0, '127.0.0.1', resolve));
  const { port } = app.address();
  const baseUrl = `http://127.0.0.1:${port}`;
  return {
    db,
    season,
    baseUrl,
    logs,
    close: async () => {
      await new Promise((resolve) => app.close(resolve));
      db.close();
    },
  };
}

async function reqJson(url, opts = {}) {
  const res = await fetch(url, opts);
  const text = await res.text();
  return { status: res.status, headers: res.headers, body: JSON.parse(text) };
}

test('Flujo completo: health, temporada, registro anónimo, envío verificado y clasificación paginada', async () => {
  const srv = await startTestServer();
  try {
    const health = await reqJson(`${srv.baseUrl}/health`);
    assert.equal(health.status, 200);
    assert.equal(health.body.ok, true);
    assert.equal(health.body.protocolVersion, PROTOCOL_VERSION);

    const active = await reqJson(`${srv.baseUrl}/v1/seasons/active`);
    assert.equal(active.status, 200);
    assert.equal(active.body.season.seasonId, srv.season.seasonId);
    assert.equal(active.body.season.configHash.length, 64);

    // Registro con alias que contiene caracteres peligrosos -> sanitizado
    const p1 = await reqJson(`${srv.baseUrl}/v1/players/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Protocol-Version': String(PROTOCOL_VERSION) },
      body: JSON.stringify({ alias: 'Valdoria<script>' }),
    });
    assert.equal(p1.status, 201);
    assert.equal(p1.body.alias.includes('<'), false);

    // El token en SQLite debe estar hasheado, nunca en texto plano
    const storedPlayer = srv.db.db.prepare('SELECT token_hash FROM players WHERE id = ?').get(p1.body.playerId);
    assert.equal(storedPlayer.token_hash, hashToken(p1.body.token));
    assert.notEqual(storedPlayer.token_hash, p1.body.token);

    // El servidor ignora score/rank/timestamp falsos enviados por el cliente
    const sub1 = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p1.body.token}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'run-player1-attempt-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        score: 999999,
        rank: 1,
        timestamp: 1000,
        commands: [
          { type: COMMAND_TYPES.IMPROVE, provinceId: 5 },
          { type: COMMAND_TYPES.RECRUIT, provinceId: 4 },
          { type: COMMAND_TYPES.END_YEAR },
        ],
      }),
    });
    assert.equal(sub1.status, 201);
    assert.notEqual(sub1.body.score, 999999);
    assert.equal(sub1.body.duplicate, false);
    assert.equal(sub1.body.rank, 1);

    // Reintento idempotente con la misma clave devuelve resultado cacheado sin duplicar
    const retry = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p1.body.token}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'run-player1-attempt-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [{ type: COMMAND_TYPES.IMPROVE, provinceId: 5 }],
      }),
    });
    assert.equal(retry.status, 200);
    assert.equal(retry.body.duplicate, true);
    assert.equal(retry.body.score, sub1.body.score);

    // Repetir la misma secuencia con nueva clave de idempotencia -> 409
    const dupCmd = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p1.body.token}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'run-player1-attempt-0002',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [
          { type: COMMAND_TYPES.IMPROVE, provinceId: 5 },
          { type: COMMAND_TYPES.RECRUIT, provinceId: 4 },
          { type: COMMAND_TYPES.END_YEAR },
        ],
      }),
    });
    assert.equal(dupCmd.status, 409);

    // Segundo jugador para validar paginación
    const p2 = await reqJson(`${srv.baseUrl}/v1/players/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ alias: 'Karsovia' }),
    });
    const sub2 = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p2.body.token}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'run-player2-attempt-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [
          { type: COMMAND_TYPES.END_YEAR },
          { type: COMMAND_TYPES.END_YEAR },
        ],
      }),
    });
    assert.equal(sub2.status, 201);

    const page1 = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/leaderboard?page=1&pageSize=1`);
    assert.equal(page1.status, 200);
    assert.equal(page1.body.total, 2);
    assert.equal(page1.body.totalPages, 2);
    assert.equal(page1.body.entries.length, 1);
    assert.equal(page1.body.entries[0].rank, 1);

    const page2 = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/leaderboard?page=2&pageSize=1`);
    assert.equal(page2.body.entries[0].rank, 2);

    // Verificar que ningún log contiene tokens bearer
    const logBlob = JSON.stringify(srv.logs);
    assert.equal(logBlob.includes(p1.body.token), false);
    assert.equal(logBlob.includes(p2.body.token), false);
  } finally {
    await srv.close();
  }
});

test('Rechaza auth inválida, comando ilegal, versión incompatible, temporada cerrada y exceso de peticiones', async () => {
  let fakeNow = 1_700_000_000_000;
  const srv = await startTestServer({ nowFn: () => fakeNow, submitMax: 3 });
  try {
    // 401 sin token
    const noAuth = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({}),
    });
    assert.equal(noAuth.status, 401);

    const p = await reqJson(`${srv.baseUrl}/v1/players/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ alias: 'Tester' }),
    });

    // 426 versión incompatible
    const badVer = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p.body.token}`,
        'X-Protocol-Version': '99',
        'Idempotency-Key': 'key-bad-version-0001',
      },
      body: JSON.stringify({ commands: [{ type: COMMAND_TYPES.END_YEAR }] }),
    });
    assert.equal(badVer.status, 426);
    assert.equal(badVer.body.code, 'INCOMPATIBLE_VERSION');

    // 422 comando ilegal (atacar sin guerra)
    const illegal = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p.body.token}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'key-illegal-move-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [{ type: COMMAND_TYPES.ATTACK, provinceId: 1 }],
      }),
    });
    assert.equal(illegal.status, 422);

    // 429 rate limit al superar 3 envíos en la ventana
    const limited = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p.body.token}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'key-rate-limited-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [{ type: COMMAND_TYPES.END_YEAR }],
      }),
    });
    assert.equal(limited.status, 429);
    assert.ok(limited.headers.get('retry-after'));

    // Avanzar reloj del servidor fuera de ventana -> temporada cerrada (409)
    fakeNow += 31 * 24 * 60 * 60 * 1000;
    const closed = await reqJson(`${srv.baseUrl}/v1/seasons/${srv.season.seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${p.body.token}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'key-season-closed-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [{ type: COMMAND_TYPES.END_YEAR }],
      }),
    });
    assert.equal(closed.status, 409);
    assert.equal(closed.body.code, 'SEASON_CLOSED');
  } finally {
    await srv.close();
  }
});

test('Persistencia SQLite sobrevive reinicio del servidor y mantiene mejor puntuación por jugador', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'edr-test-'));
  const dbPath = path.join(tmpDir, 'test.sqlite');
  let playerToken;
  let seasonId;
  let bestScore;

  try {
    const srv1 = await startTestServer({ dbPath });
    seasonId = srv1.season.seasonId;
    const p = await reqJson(`${srv1.baseUrl}/v1/players/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ alias: 'Persiste' }),
    });
    playerToken = p.body.token;
    const runA = await reqJson(`${srv1.baseUrl}/v1/seasons/${seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${playerToken}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'persist-run-a-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [{ type: COMMAND_TYPES.IMPROVE, provinceId: 5 }, { type: COMMAND_TYPES.END_YEAR }],
      }),
    });
    const runB = await reqJson(`${srv1.baseUrl}/v1/seasons/${seasonId}/submissions`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${playerToken}`,
        'X-Protocol-Version': String(PROTOCOL_VERSION),
        'Idempotency-Key': 'persist-run-b-0001',
      },
      body: JSON.stringify({
        protocolVersion: PROTOCOL_VERSION,
        rulesVersion: RULES_VERSION,
        commands: [{ type: COMMAND_TYPES.END_YEAR }],
      }),
    });
    bestScore = Math.max(runA.body.score, runB.body.score);
    await srv1.close();

    // Reinicio con el mismo archivo SQLite
    const srv2 = await startTestServer({ dbPath });
    const lb = await reqJson(`${srv2.baseUrl}/v1/seasons/${seasonId}/leaderboard`);
    assert.equal(lb.status, 200);
    assert.equal(lb.body.total, 1, 'solo una entrada por jugador (su mejor marca)');
    assert.equal(lb.body.entries[0].score, bestScore);
    await srv2.close();
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test('Rechaza JSON mal formado (400) y payload demasiado grande (413)', async () => {
  const srv = await startTestServer();
  try {
    const badJson = await fetch(`${srv.baseUrl}/v1/players/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: '{no-es-json',
    });
    assert.equal(badJson.status, 400);

    const tooBig = await fetch(`${srv.baseUrl}/v1/players/register`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ alias: 'A'.repeat(10_000) }),
    });
    assert.equal(tooBig.status, 413);
  } finally {
    await srv.close();
  }
});
