import { createHash, randomBytes, randomUUID } from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { computeConfigHash, RULES_VERSION } from './engine.js';

export function hashToken(token) {
  return createHash('sha256').update(token).digest('hex');
}

export class CompetitiveDatabase {
  constructor(dbPath = ':memory:', nowFn = () => Date.now()) {
    this.db = new DatabaseSync(dbPath);
    this.nowFn = nowFn;
    this.initSchema();
  }

  initSchema() {
    this.db.exec(`
      PRAGMA journal_mode = WAL;
      PRAGMA foreign_keys = ON;

      CREATE TABLE IF NOT EXISTS seasons (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        seed INTEGER NOT NULL,
        rules_version INTEGER NOT NULL,
        max_years INTEGER NOT NULL,
        target_provinces INTEGER NOT NULL,
        starting_gold INTEGER NOT NULL,
        starting_manpower INTEGER NOT NULL,
        config_hash TEXT NOT NULL,
        starts_at INTEGER NOT NULL,
        ends_at INTEGER NOT NULL,
        active INTEGER NOT NULL DEFAULT 0
      );

      CREATE TABLE IF NOT EXISTS players (
        id TEXT PRIMARY KEY,
        token_hash TEXT UNIQUE NOT NULL,
        alias TEXT NOT NULL,
        created_at INTEGER NOT NULL
      );

      CREATE TABLE IF NOT EXISTS submissions (
        id TEXT PRIMARY KEY,
        season_id TEXT NOT NULL,
        player_id TEXT NOT NULL,
        idempotency_key TEXT UNIQUE NOT NULL,
        command_hash TEXT NOT NULL,
        commands_json TEXT NOT NULL,
        protocol_version INTEGER NOT NULL,
        rules_version INTEGER NOT NULL,
        score INTEGER NOT NULL,
        breakdown_json TEXT NOT NULL,
        years_played INTEGER NOT NULL,
        provinces_owned INTEGER NOT NULL,
        won INTEGER NOT NULL,
        received_at INTEGER NOT NULL,
        status TEXT NOT NULL,
        FOREIGN KEY (season_id) REFERENCES seasons(id),
        FOREIGN KEY (player_id) REFERENCES players(id)
      );

      CREATE INDEX IF NOT EXISTS idx_submissions_season_score
        ON submissions(season_id, score DESC, years_played ASC, received_at ASC);
      CREATE INDEX IF NOT EXISTS idx_submissions_player_season_hash
        ON submissions(player_id, season_id, command_hash);
    `);
  }

  ensureDefaultSeason() {
    const existing = this.db.prepare('SELECT id FROM seasons WHERE active = 1 LIMIT 1').get();
    if (existing) return this.getSeasonById(existing.id);
    const now = this.nowFn();
    const season = {
      id: '2026-S1',
      name: 'Temporada 1 · Alba de las Coronas',
      seed: 14440101,
      rulesVersion: RULES_VERSION,
      maxYears: 15,
      targetProvinces: 11,
      startingGold: 125,
      startingManpower: 85,
      startsAt: now - 60_000,
      endsAt: now + 30 * 24 * 60 * 60 * 1000,
      active: 1,
    };
    this.upsertSeason(season);
    return this.getSeasonById(season.id);
  }

  upsertSeason(season) {
    const configHash = computeConfigHash({
      seasonId: season.id,
      seed: season.seed,
      rulesVersion: season.rulesVersion,
      maxYears: season.maxYears,
      targetProvinces: season.targetProvinces,
      startingGold: season.startingGold,
      startingManpower: season.startingManpower,
    });
    this.db
      .prepare(
        `INSERT OR REPLACE INTO seasons
         (id, name, seed, rules_version, max_years, target_provinces, starting_gold, starting_manpower, config_hash, starts_at, ends_at, active)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        season.id,
        season.name,
        season.seed | 0,
        season.rulesVersion,
        season.maxYears,
        season.targetProvinces,
        season.startingGold,
        season.startingManpower,
        configHash,
        season.startsAt,
        season.endsAt,
        season.active ? 1 : 0,
      );
  }

  mapSeasonRow(row) {
    if (!row) return null;
    return {
      seasonId: row.id,
      name: row.name,
      seed: row.seed,
      rulesVersion: row.rules_version,
      maxYears: row.max_years,
      targetProvinces: row.target_provinces,
      startingGold: row.starting_gold,
      startingManpower: row.starting_manpower,
      configHash: row.config_hash,
      startsAt: row.starts_at,
      endsAt: row.ends_at,
      active: row.active === 1,
    };
  }

  getActiveSeason() {
    const row = this.db.prepare('SELECT * FROM seasons WHERE active = 1 ORDER BY starts_at DESC LIMIT 1').get();
    return this.mapSeasonRow(row);
  }

  getSeasonById(seasonId) {
    const row = this.db.prepare('SELECT * FROM seasons WHERE id = ?').get(seasonId);
    return this.mapSeasonRow(row);
  }

  createPlayer(alias) {
    const playerId = randomUUID();
    const token = randomBytes(32).toString('base64url');
    const tokenHash = hashToken(token);
    const createdAt = this.nowFn();
    this.db
      .prepare('INSERT INTO players (id, token_hash, alias, created_at) VALUES (?, ?, ?, ?)')
      .run(playerId, tokenHash, alias, createdAt);
    return { playerId, token, alias, createdAt };
  }

  findPlayerByToken(token) {
    if (!token || typeof token !== 'string') return null;
    const row = this.db.prepare('SELECT id, alias, created_at FROM players WHERE token_hash = ?').get(hashToken(token));
    if (!row) return null;
    return { playerId: row.id, alias: row.alias, createdAt: row.created_at };
  }

  findSubmissionByIdempotencyKey(idempotencyKey) {
    const row = this.db.prepare('SELECT * FROM submissions WHERE idempotency_key = ?').get(idempotencyKey);
    return this.mapSubmissionRow(row);
  }

  hasIdenticalCommandHash(playerId, seasonId, commandHash) {
    const row = this.db
      .prepare('SELECT id FROM submissions WHERE player_id = ? AND season_id = ? AND command_hash = ? LIMIT 1')
      .get(playerId, seasonId, commandHash);
    return Boolean(row);
  }

  saveSubmission(entry) {
    const id = randomUUID();
    this.db
      .prepare(
        `INSERT INTO submissions
         (id, season_id, player_id, idempotency_key, command_hash, commands_json, protocol_version, rules_version, score, breakdown_json, years_played, provinces_owned, won, received_at, status)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      )
      .run(
        id,
        entry.seasonId,
        entry.playerId,
        entry.idempotencyKey,
        entry.commandHash,
        JSON.stringify(entry.commands),
        entry.protocolVersion,
        entry.rulesVersion,
        entry.score,
        JSON.stringify(entry.breakdown),
        entry.yearsPlayed,
        entry.provincesOwned,
        entry.won ? 1 : 0,
        entry.receivedAt,
        entry.status,
      );
    return this.mapSubmissionRow(this.db.prepare('SELECT * FROM submissions WHERE id = ?').get(id));
  }

  mapSubmissionRow(row) {
    if (!row) return null;
    return {
      submissionId: row.id,
      seasonId: row.season_id,
      playerId: row.player_id,
      idempotencyKey: row.idempotency_key,
      commandHash: row.command_hash,
      protocolVersion: row.protocol_version,
      rulesVersion: row.rules_version,
      score: row.score,
      breakdown: JSON.parse(row.breakdown_json),
      yearsPlayed: row.years_played,
      provincesOwned: row.provinces_owned,
      won: row.won === 1,
      receivedAt: row.received_at,
      status: row.status,
    };
  }

  getRankedRowsForSeason(seasonId) {
    // Mantiene la mejor puntuación verificada por jugador en la temporada.
    // Desempate determinista: menos años jugados, luego envío más temprano.
    return this.db
      .prepare(
        `WITH ranked_per_player AS (
           SELECT
             s.id,
             s.season_id,
             s.player_id,
             p.alias,
             s.score,
             s.years_played,
             s.provinces_owned,
             s.won,
             s.received_at,
             ROW_NUMBER() OVER (
               PARTITION BY s.player_id
               ORDER BY s.score DESC, s.years_played ASC, s.received_at ASC
             ) AS rn
           FROM submissions s
           JOIN players p ON p.id = s.player_id
           WHERE s.season_id = ? AND s.status = 'VERIFIED'
         )
         SELECT * FROM ranked_per_player
         WHERE rn = 1
         ORDER BY score DESC, years_played ASC, received_at ASC`,
      )
      .all(seasonId);
  }

  getPlayerRank(seasonId, playerId) {
    const rows = this.getRankedRowsForSeason(seasonId);
    const idx = rows.findIndex((r) => r.player_id === playerId);
    return idx >= 0 ? idx + 1 : null;
  }

  getLeaderboard(seasonId, page = 1, pageSize = 20) {
    const rows = this.getRankedRowsForSeason(seasonId);
    const total = rows.length;
    const totalPages = Math.max(1, Math.ceil(total / pageSize));
    const safePage = Math.min(Math.max(1, page), totalPages);
    const start = (safePage - 1) * pageSize;
    const slice = rows.slice(start, start + pageSize);
    const entries = slice.map((r, idx) => ({
      rank: start + idx + 1,
      playerId: r.player_id,
      alias: r.alias,
      score: r.score,
      yearsPlayed: r.years_played,
      provincesOwned: r.provinces_owned,
      won: r.won === 1,
      receivedAt: r.received_at,
    }));
    return { entries, page: safePage, pageSize, total, totalPages };
  }

  close() {
    this.db.close();
  }
}
