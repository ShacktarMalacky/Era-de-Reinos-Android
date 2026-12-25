import { createHash } from 'node:crypto';

export const PROTOCOL_VERSION = 1;
export const RULES_VERSION = 1;
export const PLAYER_ID = 0;
export const START_YEAR = 1444;
export const ACTIONS_PER_YEAR = 3;

export const COMMAND_TYPES = Object.freeze({
  IMPROVE: 'IMPROVE',
  RECRUIT: 'RECRUIT',
  FORTIFY: 'FORTIFY',
  DIPLOMACY: 'DIPLOMACY',
  DECLARE_WAR: 'DECLARE_WAR',
  MAKE_PEACE: 'MAKE_PEACE',
  ATTACK: 'ATTACK',
  END_YEAR: 'END_YEAR',
});

export function idiv(a, b) {
  return Math.trunc(a / b);
}

/**
 * PRNG determinista de 32 bits (xorshift32), idéntico bit a bit
 * a DeterministicRng en Kotlin (CompetitiveModels.kt).
 */
export class DeterministicRng {
  constructor(seed) {
    const s = seed | 0;
    this.state = s === 0 ? 0x6d2b79f5 : s;
  }

  nextRaw() {
    let x = this.state | 0;
    x = x ^ (x << 13);
    x = x ^ (x >>> 17);
    x = x ^ (x << 5);
    this.state = x | 0;
    return x >>> 0;
  }

  nextInt(boundOrFrom, until) {
    if (until === undefined) {
      if (boundOrFrom <= 0) throw new Error(`bound debe ser > 0, recibido ${boundOrFrom}`);
      return this.nextRaw() % boundOrFrom;
    }
    const range = until - boundOrFrom;
    if (range <= 0) throw new Error(`rango inválido [${boundOrFrom}, ${until})`);
    return boundOrFrom + (this.nextRaw() % range);
  }
}

export function computeConfigHash(config) {
  const canonical = JSON.stringify({
    seasonId: config.seasonId,
    seed: config.seed | 0,
    rulesVersion: config.rulesVersion,
    maxYears: config.maxYears,
    targetProvinces: config.targetProvinces,
    startingGold: config.startingGold,
    startingManpower: config.startingManpower,
  });
  return createHash('sha256').update(canonical).digest('hex');
}

export function computeCommandHash(commands) {
  const normalized = commands.map((c) => ({
    t: c.type,
    p: c.type === COMMAND_TYPES.END_YEAR ? -1 : c.provinceId,
  }));
  return createHash('sha256').update(JSON.stringify(normalized)).digest('hex');
}

const PROVINCE_DEFS = [
  ['Altacosta', 0, 0, 'Bosque', [1, 4], 1, 1],
  ['Riscoalto', 1, 0, 'Montaña', [0, 2, 4, 5], 1, 1],
  ['Río Claro', 2, 0, 'Llanura', [1, 3, 5, 6], 2, 2],
  ['Punta Gris', 3, 0, 'Costa', [2, 6, 7], 2, 1],
  ['Canto Norte', 0, 1, 'Colinas', [0, 1, 5, 8, 9], 0, 1],
  ['Valdoria', 1, 1, 'Capital', [1, 2, 4, 6, 9, 10], 0, 3],
  ['Llanos Dorados', 2, 1, 'Llanura', [2, 3, 5, 7, 10], 0, 2],
  ['Puerto Bruma', 3, 1, 'Costa', [3, 6, 11], 5, 1],
  ['Bosque Viejo', 0, 2, 'Bosque', [4, 9, 12], 3, 1],
  ['Paso del Rey', 1, 2, 'Montaña', [4, 5, 8, 10, 12, 13], 3, 1],
  ['Aurel', 2, 2, 'Capital', [5, 6, 9, 11, 13, 14], 2, 3],
  ['Dorn', 3, 2, 'Capital', [6, 7, 10, 14, 15], 4, 2],
  ['Marjal', 0, 3, 'Pantano', [8, 9, 13], 3, 1],
  ['Karsovia', 1, 3, 'Capital', [9, 10, 12, 14], 1, 3],
  ['Nemeria', 2, 3, 'Capital', [10, 11, 13, 15], 4, 2],
  ['Islas de Bruma', 3, 3, 'Capital', [11, 14], 5, 1],
];

const MISSIONS = [
  ['Murallas que desafían reinos', 8],
  ['Canción de prestigio', 60],
  ['Pueblo de corazón valiente', 10],
  ['Corona de once provincias', 11],
];

export class CompetitiveEngine {
  constructor(config) {
    this.config = {
      seasonId: config.seasonId,
      seed: config.seed | 0,
      rulesVersion: config.rulesVersion ?? RULES_VERSION,
      maxYears: config.maxYears ?? 15,
      targetProvinces: config.targetProvinces ?? 11,
      startingGold: config.startingGold ?? 125,
      startingManpower: config.startingManpower ?? 85,
    };
    this.reset();
  }

  reset() {
    this.year = START_YEAR;
    this.yearsPlayed = 0;
    this.over = false;
    this.won = false;
    this.actions = ACTIONS_PER_YEAR;
    this.completedMissions = 0;
    this.missionName = 'La corona sin frontera';
    this.missionTarget = 6;
    this.missionProgress = 3;
    this.legacyScore = 0;
    this.crisisName = '';
    this.crisisTurns = 0;
    this.crisisSeverity = 0;
    this.lastEventYear = START_YEAR;

    const rng = new DeterministicRng(this.config.seed);
    const rivalJitter = () => rng.nextInt(-5, 6);

    this.realms = [
      { id: 0, name: 'Valdoria', gold: this.config.startingGold, manpower: this.config.startingManpower, relation: 0, war: false, stability: 70, prestige: 10, warWeariness: 0 },
      { id: 1, name: 'Karsovia', gold: 95 + rivalJitter(), manpower: 65 + rivalJitter(), relation: 0, war: false, stability: 70, prestige: 10, warWeariness: 0 },
      { id: 2, name: 'Aurel', gold: 105 + rivalJitter(), manpower: 72 + rivalJitter(), relation: 0, war: false, stability: 70, prestige: 10, warWeariness: 0 },
      { id: 3, name: 'Nemeria', gold: 90 + rivalJitter(), manpower: 60 + rivalJitter(), relation: 0, war: false, stability: 70, prestige: 10, warWeariness: 0 },
      { id: 4, name: 'Dorn', gold: 100 + rivalJitter(), manpower: 70 + rivalJitter(), relation: 0, war: false, stability: 70, prestige: 10, warWeariness: 0 },
      { id: 5, name: 'Islas de Bruma', gold: 80 + rivalJitter(), manpower: 55 + rivalJitter(), relation: 0, war: false, stability: 70, prestige: 10, warWeariness: 0 },
    ];

    this.provinces = PROVINCE_DEFS.map(([name, x, y, terrain, neighbours, owner, dev], id) => ({
      id,
      name,
      x,
      y,
      terrain,
      neighbours: [...neighbours],
      owner,
      development: dev,
      troops: owner >= 0 ? 9 + dev * 3 : 0,
      fort: terrain === 'Capital' ? 1 : 0,
      morale: 70,
    }));
  }

  ownerProvinces(owner) {
    return this.provinces.filter((p) => p.owner === owner);
  }

  adjacentOwned(target, owner = PLAYER_ID) {
    return target.neighbours.map((idx) => this.provinces[idx]).filter((p) => p.owner === owner);
  }

  canAttack(p) {
    return p.owner >= 0 && p.owner !== PLAYER_ID && this.adjacentOwned(p).length > 0 && this.realms[p.owner].war;
  }

  projectedGoldChange() {
    const r = this.realms[PLAYER_ID];
    const stabilityBonus = idiv(r.stability - 50, 10);
    const owned = this.ownerProvinces(PLAYER_ID);
    const income = owned.reduce((acc, p) => acc + 4 + p.development * 3, 0) + stabilityBonus;
    const upkeep = owned.reduce((acc, p) => acc + idiv(p.troops, 20), 0);
    return income - upkeep;
  }

  projectedManpowerGain() {
    const r = this.realms[PLAYER_ID];
    const owned = this.ownerProvinces(PLAYER_ID);
    const base = owned.reduce((acc, p) => acc + 4 + p.development, 0);
    const stabilityBonus = r.stability >= 75 ? 2 : r.stability < 40 ? -2 : 0;
    return base + stabilityBonus;
  }

  missionProgressValue() {
    const mod = this.completedMissions % 4;
    if (mod === 0) return this.ownerProvinces(PLAYER_ID).length;
    if (mod === 1) return this.ownerProvinces(PLAYER_ID).reduce((a, p) => a + p.fort, 0);
    if (mod === 2) return this.realms[PLAYER_ID].prestige;
    return this.provinces.filter((p) => p.owner === PLAYER_ID && p.morale >= 75).length;
  }

  refreshMission() {
    this.missionProgress = this.missionProgressValue();
    if (this.missionProgress >= this.missionTarget) {
      const r = this.realms[PLAYER_ID];
      const goldReward = 40 + this.completedMissions * 10;
      r.gold += goldReward;
      r.prestige = Math.min(100, r.prestige + 8);
      r.stability = Math.min(100, r.stability + 8);
      this.legacyScore += 50;
      this.completedMissions++;
      const [nextName, nextTarget] = MISSIONS[this.completedMissions % 4];
      this.missionName = nextName;
      this.missionTarget = nextTarget;
      this.missionProgress = this.missionProgressValue();
    }
  }

  bestAttackSource(target) {
    const candidates = this.adjacentOwned(target);
    if (candidates.length === 0) return null;
    let best = candidates[0];
    for (let i = 1; i < candidates.length; i++) {
      if (candidates[i].troops > best.troops) best = candidates[i];
    }
    return best;
  }

  executeCommand(command) {
    if (this.over) return { ok: false, error: 'La partida competitiva ya terminó.' };
    if (!command || typeof command !== 'object') return { ok: false, error: 'Comando inválido.' };
    const { type, provinceId } = command;

    if (type === COMMAND_TYPES.END_YEAR) {
      this.endYear();
      return { ok: true };
    }

    if (!Number.isInteger(provinceId) || provinceId < 0 || provinceId >= this.provinces.length) {
      return { ok: false, error: `Provincia inválida: ${provinceId}` };
    }

    const p = this.provinces[provinceId];
    const r = this.realms[PLAYER_ID];

    if (this.actions <= 0) return { ok: false, error: 'Sin puntos de acción disponibles.' };

    switch (type) {
      case COMMAND_TYPES.IMPROVE:
        if (p.owner !== PLAYER_ID || r.gold < 30 || p.development >= 5) {
          return { ok: false, error: 'No es válido mejorar esta provincia.' };
        }
        r.gold -= 30;
        r.stability = Math.min(100, r.stability + 2);
        this.actions--;
        p.development++;
        return { ok: true };

      case COMMAND_TYPES.RECRUIT: {
        if (p.owner !== PLAYER_ID || r.gold < 20 || r.manpower < 15 || p.troops >= 100) {
          return { ok: false, error: 'No es válido reclutar en esta provincia.' };
        }
        const recruits = Math.min(12, 100 - p.troops);
        r.gold -= 20;
        r.manpower -= 15;
        this.actions--;
        p.troops += recruits;
        p.morale = Math.min(100, p.morale + 3);
        return { ok: true };
      }

      case COMMAND_TYPES.FORTIFY:
        if (p.owner !== PLAYER_ID || r.gold < 25 || p.fort >= 3) {
          return { ok: false, error: 'No es válido fortificar esta provincia.' };
        }
        r.gold -= 25;
        r.stability = Math.min(100, r.stability + 1);
        this.actions--;
        p.fort++;
        return { ok: true };

      case COMMAND_TYPES.DIPLOMACY: {
        const enemy = p.owner;
        if (enemy < 0 || enemy === PLAYER_ID || this.realms[enemy].war) {
          return { ok: false, error: 'Diplomacia inválida en esta provincia.' };
        }
        const er = this.realms[enemy];
        if (er.relation >= 50) {
          er.relation = 0;
          this.actions--;
          r.stability = Math.max(0, r.stability - 1);
          return { ok: true };
        }
        if (r.gold < 20) return { ok: false, error: 'Oro insuficiente para alianza.' };
        r.gold -= 20;
        er.relation = 60;
        this.actions--;
        r.prestige = Math.min(100, r.prestige + 2);
        return { ok: true };
      }

      case COMMAND_TYPES.DECLARE_WAR: {
        const enemy = p.owner;
        if (enemy < 0 || enemy === PLAYER_ID || this.realms[enemy].relation >= 50 || this.realms[enemy].war) {
          return { ok: false, error: 'No puedes declarar la guerra a este reino.' };
        }
        const er = this.realms[enemy];
        er.war = true;
        er.relation = Math.min(er.relation, -50);
        this.actions--;
        r.prestige = Math.min(100, r.prestige + 3);
        return { ok: true };
      }

      case COMMAND_TYPES.MAKE_PEACE: {
        const enemy = p.owner;
        if (enemy < 0 || enemy === PLAYER_ID || !this.realms[enemy].war) {
          return { ok: false, error: 'No estás en guerra con este reino.' };
        }
        const er = this.realms[enemy];
        er.war = false;
        er.relation = -10;
        this.actions--;
        r.warWeariness = Math.max(0, r.warWeariness - 10);
        return { ok: true };
      }

      case COMMAND_TYPES.ATTACK: {
        if (!this.canAttack(p)) return { ok: false, error: 'No puedes atacar esta provincia.' };
        const source = this.bestAttackSource(p);
        if (!source) return { ok: false, error: 'Sin provincia adyacente propia.' };
        const mixSeed = (this.config.seed + this.year * 97 + p.id * 13 + source.troops * 7) | 0;
        const rng = new DeterministicRng(mixSeed);
        const attackPower = source.troops + idiv(source.morale - 70, 10) + rng.nextInt(1, 9);
        const defensePower = p.troops + p.fort * 7 + idiv(p.morale - 70, 10) + rng.nextInt(1, 9);
        const enemy = p.owner;
        source.troops = Math.max(2, source.troops - Math.max(3, idiv(p.troops, 3)));
        this.actions--;
        r.warWeariness = Math.min(100, r.warWeariness + 4);
        if (attackPower > defensePower) {
          p.owner = PLAYER_ID;
          p.troops = Math.max(3, idiv(attackPower - defensePower, 2) + 4);
          this.realms[enemy].relation = -15;
          p.morale = 60;
          source.morale = Math.min(100, source.morale + 8);
          r.prestige = Math.min(100, r.prestige + 5);
          r.stability = Math.min(100, r.stability + 1);
        } else {
          p.troops = Math.max(3, p.troops - Math.max(2, idiv(source.troops, 4)));
          source.morale = Math.max(20, source.morale - 12);
          p.morale = Math.min(100, p.morale + 5);
          r.prestige = Math.max(0, r.prestige - 3);
          r.stability = Math.max(0, r.stability - 2);
        }
        this.checkEnd();
        return { ok: true };
      }

      default:
        return { ok: false, error: `Tipo de comando desconocido: ${type}` };
    }
  }

  endYear() {
    if (this.over) return;
    const r = this.realms[PLAYER_ID];
    const stabilityBonus = idiv(r.stability - 50, 10);
    const owned = this.ownerProvinces(PLAYER_ID);
    const income = owned.reduce((acc, p) => acc + 4 + p.development * 3, 0) + stabilityBonus;
    const upkeep = owned.reduce((acc, p) => acc + idiv(p.troops, 20), 0);
    const manpowerGain = this.projectedManpowerGain();
    r.gold = Math.max(0, r.gold + income - upkeep);
    r.manpower = Math.min(150, r.manpower + manpowerGain);
    for (const p of owned) {
      p.troops = Math.min(100, p.troops + Math.max(1, idiv(p.development, 2)));
      p.morale = Math.min(100, p.morale + 3);
    }
    const atWar = this.realms.filter((x) => x.id !== PLAYER_ID && x.war).length;
    r.warWeariness = Math.max(0, Math.min(100, r.warWeariness + (atWar > 0 ? atWar * 3 : -8)));
    r.stability = Math.min(100, Math.max(0, r.stability + (atWar > 0 ? -idiv(r.warWeariness, 25) : 3)));
    this.actions = ACTIONS_PER_YEAR;
    this.year++;
    this.yearsPlayed++;
    this.applyEraEvent();
    this.aiTurns();
    this.legacyScore += this.ownerProvinces(PLAYER_ID).length * 2 + idiv(r.prestige, 5);
    this.refreshMission();
    this.checkEnd();
  }

  applyEraEvent() {
    const r = this.realms[PLAYER_ID];
    if (this.crisisTurns > 0) {
      r.stability = Math.max(0, r.stability - this.crisisSeverity);
      r.gold = Math.max(0, r.gold - this.crisisSeverity * 2);
      for (const p of this.ownerProvinces(PLAYER_ID)) {
        p.morale = Math.max(20, p.morale - this.crisisSeverity);
      }
      this.crisisTurns--;
      return;
    }
    if (this.year === this.lastEventYear || (this.year - START_YEAR) % 5 !== 0) return;
    this.lastEventYear = this.year;
    const rng = new DeterministicRng((this.config.seed + this.year * 31 + r.stability) | 0);
    const roll = rng.nextInt(0, 5);
    if (roll === 0) {
      this.crisisName = 'Invierno de Ceniza';
      this.crisisTurns = 2;
      this.crisisSeverity = 4;
      r.stability = Math.max(0, r.stability - 3);
    } else if (roll === 1) {
      this.crisisName = 'Gran Rebelión';
      this.crisisTurns = 2;
      this.crisisSeverity = 5;
      const owned = this.ownerProvinces(PLAYER_ID);
      if (owned.length > 0) {
        owned[rng.nextInt(0, owned.length)].morale = 35;
      }
      r.prestige = Math.max(0, r.prestige - 5);
    } else if (roll === 2) {
      this.crisisName = 'Marea Dorada';
      r.gold += 60;
      r.prestige = Math.min(100, r.prestige + 6);
      r.stability = Math.min(100, r.stability + 5);
    } else if (roll === 3) {
      this.crisisName = 'Peste del Nueve';
      this.crisisTurns = 1;
      this.crisisSeverity = 7;
      r.manpower = Math.max(0, r.manpower - 20);
    } else {
      this.crisisName = 'Festival de los Clanes';
      for (const p of this.ownerProvinces(PLAYER_ID)) {
        p.morale = Math.min(100, p.morale + 10);
      }
      r.stability = Math.min(100, r.stability + 6);
    }
  }

  aiTurns() {
    for (const r of this.realms) {
      if (r.id === PLAYER_ID) continue;
      const lands = this.ownerProvinces(r.id);
      if (lands.length === 0) continue;
      const income = lands.reduce((acc, p) => acc + 3 + p.development * 2, 0);
      const upkeep = lands.reduce((acc, p) => acc + idiv(p.troops, 25), 0);
      r.gold = Math.max(0, r.gold + income - upkeep);
      r.manpower = Math.min(120, r.manpower + lands.length * 4);
      for (const p of lands) {
        if (p.troops < 100 && r.gold >= 8 && r.manpower >= 5) {
          p.troops = Math.min(100, p.troops + (p.development >= 3 ? 4 : 3));
          p.morale = Math.min(100, p.morale + 2);
          r.gold -= 8;
          r.manpower -= 5;
        }
      }
      const borderProvince = lands.find((land) =>
        land.neighbours.some((n) => this.provinces[n].owner === PLAYER_ID),
      );
      if (borderProvince && borderProvince.fort < 3 && r.gold >= 25) {
        r.gold -= 25;
        borderProvince.fort++;
      }
      if (!r.war && r.relation < 50) {
        const border = lands
          .flatMap((l) => l.neighbours.map((n) => this.provinces[n]))
          .find((p) => p.owner === PLAYER_ID);
        if (border) {
          const warRng = new DeterministicRng((this.config.seed + this.year * 71 + r.id) | 0);
          if (warRng.nextInt(100) < 24) {
            r.war = true;
            r.relation = -40;
          }
        }
      }
      if (r.war) {
        const target = lands
          .flatMap((l) => l.neighbours.map((n) => this.provinces[n]))
          .find((p) => p.owner === PLAYER_ID);
        if (target) {
          const source = lands.find(
            (l) => l.neighbours.includes(target.id) && l.troops > target.troops + 5,
          );
          if (source) {
            const enemyMorale = idiv(source.morale - 70, 10);
            const defenderMorale = idiv(target.morale - 70, 10);
            if (source.troops + 5 + enemyMorale > target.troops + target.fort * 7 + defenderMorale) {
              target.owner = r.id;
              target.troops = Math.max(4, idiv(source.troops, 3));
              source.troops = Math.max(3, idiv(source.troops, 2));
              target.morale = 60;
              source.morale = Math.min(100, source.morale + 5);
            } else {
              target.troops = Math.max(3, target.troops - 2);
              source.troops = Math.max(2, source.troops - 3);
              source.morale = Math.max(20, source.morale - 8);
              target.morale = Math.min(100, target.morale + 4);
            }
          }
        }
      }
    }
  }

  checkEnd() {
    const owned = this.ownerProvinces(PLAYER_ID).length;
    if (owned === 0) {
      this.over = true;
      this.won = false;
    } else if (owned >= this.config.targetProvinces) {
      this.over = true;
      this.won = true;
    } else if (this.yearsPlayed >= this.config.maxYears) {
      this.over = true;
      this.won = false;
    }
  }

  calculateScore() {
    const r = this.realms[PLAYER_ID];
    const owned = this.ownerProvinces(PLAYER_ID);
    const ownedCount = owned.length;
    const totalDev = owned.reduce((acc, p) => acc + p.development, 0);
    const totalForts = owned.reduce((acc, p) => acc + p.fort, 0);

    const provincePoints = ownedCount * 100;
    const developmentPoints = totalDev * 20;
    const fortPoints = totalForts * 25;
    const prestigePoints = r.prestige * 5;
    const stabilityPoints = r.stability * 3;
    const legacyPoints = this.legacyScore * 2;
    const missionPoints = this.completedMissions * 150;
    const goldPoints = Math.min(r.gold, 500);
    const victoryBonus = this.won ? Math.max(0, (this.config.maxYears - this.yearsPlayed) * 80) + 500 : 0;
    const defeatPenalty = ownedCount === 0 ? -300 : 0;

    const rawTotal =
      provincePoints +
      developmentPoints +
      fortPoints +
      prestigePoints +
      stabilityPoints +
      legacyPoints +
      missionPoints +
      goldPoints +
      victoryBonus +
      defeatPenalty;

    return {
      rulesVersion: this.config.rulesVersion,
      totalScore: Math.max(0, rawTotal),
      provincePoints,
      developmentPoints,
      fortPoints,
      prestigePoints,
      stabilityPoints,
      legacyPoints,
      missionPoints,
      goldPoints,
      victoryBonus,
      defeatPenalty,
      provincesOwned: ownedCount,
      yearsPlayed: this.yearsPlayed,
      won: this.won,
      over: this.over,
    };
  }
}

export function replayAndScore(config, commands) {
  const engine = new CompetitiveEngine(config);
  for (let i = 0; i < commands.length; i++) {
    const cmd = commands[i];
    const res = engine.executeCommand(cmd);
    if (!res.ok) {
      return {
        valid: false,
        failedAtIndex: i,
        error: res.error,
      };
    }
  }
  const breakdown = engine.calculateScore();
  return {
    valid: true,
    breakdown,
    stateSummary: {
      year: engine.year,
      yearsPlayed: engine.yearsPlayed,
      over: engine.over,
      won: engine.won,
      ownedProvinces: breakdown.provincesOwned,
      gold: engine.realms[PLAYER_ID].gold,
      manpower: engine.realms[PLAYER_ID].manpower,
      prestige: engine.realms[PLAYER_ID].prestige,
      stability: engine.realms[PLAYER_ID].stability,
      legacyScore: engine.legacyScore,
      completedMissions: engine.completedMissions,
    },
  };
}
