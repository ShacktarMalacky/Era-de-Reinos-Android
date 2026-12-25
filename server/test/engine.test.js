import test from 'node:test';
import assert from 'node:assert/strict';
import {
  COMMAND_TYPES,
  CompetitiveEngine,
  DeterministicRng,
  RULES_VERSION,
  computeCommandHash,
  computeConfigHash,
  replayAndScore,
} from '../src/engine.js';

const BASE_CONFIG = {
  seasonId: 'TEST-S1',
  seed: 14440101,
  rulesVersion: RULES_VERSION,
  maxYears: 15,
  targetProvinces: 11,
  startingGold: 125,
  startingManpower: 85,
};

test('DeterministicRng es reproducible y maneja semilla 0', () => {
  const a = new DeterministicRng(42);
  const b = new DeterministicRng(42);
  for (let i = 0; i < 20; i++) {
    assert.equal(a.nextInt(1000), b.nextInt(1000));
  }
  const z1 = new DeterministicRng(0);
  const z2 = new DeterministicRng(0);
  assert.equal(z1.nextInt(100), z2.nextInt(100));
  assert.ok(z1.nextInt(10, 20) >= 10 && z1.nextInt(10, 20) < 20);
});

test('configHash y commandHash cambian con cualquier alteración', () => {
  const h1 = computeConfigHash(BASE_CONFIG);
  const h2 = computeConfigHash({ ...BASE_CONFIG, seed: 14440102 });
  assert.notEqual(h1, h2);
  assert.equal(h1.length, 64);

  const c1 = computeCommandHash([{ type: COMMAND_TYPES.END_YEAR, provinceId: -1 }]);
  const c2 = computeCommandHash([{ type: COMMAND_TYPES.END_YEAR, provinceId: 99 }]);
  assert.equal(c1, c2, 'END_YEAR normaliza provinceId a -1');

  const c3 = computeCommandHash([{ type: COMMAND_TYPES.IMPROVE, provinceId: 5 }]);
  assert.notEqual(c1, c3);
});

test('El motor rechaza movimientos ilegales y respeta límite de acciones', () => {
  const engine = new CompetitiveEngine(BASE_CONFIG);

  assert.equal(engine.executeCommand({ type: COMMAND_TYPES.IMPROVE, provinceId: 0 }).ok, false, 'provincia enemiga');
  assert.equal(engine.executeCommand({ type: COMMAND_TYPES.ATTACK, provinceId: 1 }).ok, false, 'sin guerra');
  assert.equal(engine.executeCommand({ type: COMMAND_TYPES.IMPROVE, provinceId: 5 }).ok, true);
  assert.equal(engine.executeCommand({ type: COMMAND_TYPES.RECRUIT, provinceId: 4 }).ok, true);
  assert.equal(engine.executeCommand({ type: COMMAND_TYPES.FORTIFY, provinceId: 6 }).ok, true);
  assert.equal(engine.executeCommand({ type: COMMAND_TYPES.IMPROVE, provinceId: 6 }).ok, false, 'sin acciones');
});

test('projectedGoldChange y projectedManpowerGain coinciden exactamente con endYear()', () => {
  const engine = new CompetitiveEngine(BASE_CONFIG);
  const goldBefore = engine.realms[0].gold;
  const mpBefore = engine.realms[0].manpower;
  const expectedGoldDelta = engine.projectedGoldChange();
  const expectedMpGain = engine.projectedManpowerGain();

  // Anular eventos y ataques IA para aislar la economía del año 1
  engine.applyEraEvent = () => {};
  engine.aiTurns = () => {};
  engine.endYear();

  assert.equal(engine.realms[0].gold, goldBefore + expectedGoldDelta);
  assert.equal(engine.realms[0].manpower, Math.min(150, mpBefore + expectedMpGain));
});

test('Fórmula de puntuación es determinista y aplica victoria, derrota y piso en 0', () => {
  const engine = new CompetitiveEngine(BASE_CONFIG);
  engine.realms[0].gold = 999; // capped at 500
  engine.realms[0].prestige = 20;
  engine.realms[0].stability = 80;
  engine.legacyScore = 30;
  engine.completedMissions = 1;
  engine.yearsPlayed = 5;
  engine.won = true;
  engine.over = true;

  const owned = engine.ownerProvinces(0);
  const dev = owned.reduce((a, p) => a + p.development, 0);
  const forts = owned.reduce((a, p) => a + p.fort, 0);
  const expected =
    owned.length * 100 +
    dev * 20 +
    forts * 25 +
    20 * 5 +
    80 * 3 +
    30 * 2 +
    1 * 150 +
    500 +
    ((15 - 5) * 80 + 500);

  const score = engine.calculateScore();
  assert.equal(score.totalScore, expected);
  assert.equal(score.goldPoints, 500);
  assert.equal(score.victoryBonus, 1300);

  // Caso derrota total: penalización -300 y piso en 0
  for (const p of engine.provinces) p.owner = 1;
  engine.realms[0].gold = 0;
  engine.realms[0].prestige = 0;
  engine.realms[0].stability = 0;
  engine.legacyScore = 0;
  engine.completedMissions = 0;
  engine.won = false;
  const zeroScore = engine.calculateScore();
  assert.equal(zeroScore.defeatPenalty, -300);
  assert.equal(zeroScore.totalScore, 0);
});

test('replayAndScore detecta comando ilegal en índice exacto', () => {
  const res = replayAndScore(BASE_CONFIG, [
    { type: COMMAND_TYPES.IMPROVE, provinceId: 5 },
    { type: COMMAND_TYPES.ATTACK, provinceId: 1 },
  ]);
  assert.equal(res.valid, false);
  assert.equal(res.failedAtIndex, 1);
});
