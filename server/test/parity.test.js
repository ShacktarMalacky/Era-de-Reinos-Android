import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { DeterministicRng, computeConfigHash, replayAndScore } from '../src/engine.js';

test('Paridad con shared/competitive-golden.json', () => {
  const golden = JSON.parse(
    fs.readFileSync(new URL('../../shared/competitive-golden.json', import.meta.url), 'utf8'),
  );

  const rng = new DeterministicRng(golden.rngSeed);
  const samples = Array.from({ length: golden.rngSamples.length }, () => rng.nextInt(golden.rngBound));
  assert.deepEqual(samples, golden.rngSamples);

  assert.equal(computeConfigHash(golden.config), golden.configHash);

  const replay = replayAndScore(golden.config, golden.commands);
  assert.equal(replay.valid, true);
  assert.deepEqual(replay.breakdown, golden.expectedBreakdown);
  assert.deepEqual(replay.stateSummary, golden.expectedSummary);
});
