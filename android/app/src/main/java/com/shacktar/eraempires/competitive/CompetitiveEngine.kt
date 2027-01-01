package com.shacktar.eraempires.competitive

import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

data class CompProvince(
    val id: Int,
    val name: String,
    val x: Int,
    val y: Int,
    val terrain: String,
    val neighbours: List<Int>,
    var owner: Int,
    var development: Int,
    var troops: Int,
    var fort: Int = 0,
    var morale: Int = 70
)

data class CompRealm(
    val id: Int,
    val name: String,
    var gold: Int,
    var manpower: Int,
    var relation: Int = 0,
    var war: Boolean = false,
    var stability: Int = 70,
    var prestige: Int = 10,
    var warWeariness: Int = 0
)

private data class ProvinceTemplate(
    val name: String,
    val x: Int,
    val y: Int,
    val terrain: String,
    val neighbours: List<Int>,
    val owner: Int,
    val dev: Int
)

private val PROVINCE_TEMPLATES = listOf(
    ProvinceTemplate("Altacosta", 0, 0, "Bosque", listOf(1, 4), 1, 1),
    ProvinceTemplate("Riscoalto", 1, 0, "Montaña", listOf(0, 2, 4, 5), 1, 1),
    ProvinceTemplate("Río Claro", 2, 0, "Llanura", listOf(1, 3, 5, 6), 2, 2),
    ProvinceTemplate("Punta Gris", 3, 0, "Costa", listOf(2, 6, 7), 2, 1),
    ProvinceTemplate("Canto Norte", 0, 1, "Colinas", listOf(0, 1, 5, 8, 9), 0, 1),
    ProvinceTemplate("Valdoria", 1, 1, "Capital", listOf(1, 2, 4, 6, 9, 10), 0, 3),
    ProvinceTemplate("Llanos Dorados", 2, 1, "Llanura", listOf(2, 3, 5, 7, 10), 0, 2),
    ProvinceTemplate("Puerto Bruma", 3, 1, "Costa", listOf(3, 6, 11), 5, 1),
    ProvinceTemplate("Bosque Viejo", 0, 2, "Bosque", listOf(4, 9, 12), 3, 1),
    ProvinceTemplate("Paso del Rey", 1, 2, "Montaña", listOf(4, 5, 8, 10, 12, 13), 3, 1),
    ProvinceTemplate("Aurel", 2, 2, "Capital", listOf(5, 6, 9, 11, 13, 14), 2, 3),
    ProvinceTemplate("Dorn", 3, 2, "Capital", listOf(6, 7, 10, 14, 15), 4, 2),
    ProvinceTemplate("Marjal", 0, 3, "Pantano", listOf(8, 9, 13), 3, 1),
    ProvinceTemplate("Karsovia", 1, 3, "Capital", listOf(9, 10, 12, 14), 1, 3),
    ProvinceTemplate("Nemeria", 2, 3, "Capital", listOf(10, 11, 13, 15), 4, 2),
    ProvinceTemplate("Islas de Bruma", 3, 3, "Capital", listOf(11, 14), 5, 1)
)

private val MISSIONS = listOf(
    "Murallas que desafían reinos" to 8,
    "Canción de prestigio" to 60,
    "Pueblo de corazón valiente" to 10,
    "Corona de once provincias" to 11
)

private fun sha256Hex(input: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(bytes.size * 2)
    for (b in bytes) {
        val v = b.toInt() and 0xFF
        sb.append("0123456789abcdef"[v ushr 4])
        sb.append("0123456789abcdef"[v and 0x0F])
    }
    return sb.toString()
}

private fun escapeJsonString(value: String): String =
    buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
        append('"')
    }

fun computeCompetitiveConfigHash(config: CompetitiveConfig): String {
    val canonical = buildString {
        append('{')
        append("\"seasonId\":").append(escapeJsonString(config.seasonId)).append(',')
        append("\"seed\":").append(config.seed).append(',')
        append("\"rulesVersion\":").append(config.rulesVersion).append(',')
        append("\"maxYears\":").append(config.maxYears).append(',')
        append("\"targetProvinces\":").append(config.targetProvinces).append(',')
        append("\"startingGold\":").append(config.startingGold).append(',')
        append("\"startingManpower\":").append(config.startingManpower)
        append('}')
    }
    return sha256Hex(canonical)
}

fun computeCompetitiveCommandHash(commands: List<CompetitiveCommand>): String {
    val canonical = commands.joinToString(prefix = "[", postfix = "]", separator = ",") { cmd ->
        "{\"t\":${escapeJsonString(cmd.type.name)},\"p\":${cmd.normalizedProvinceId()}}"
    }
    return sha256Hex(canonical)
}

/**
 * Motor determinista puro de Kotlin para el modo competitivo asincrónico.
 * Espejo exacto de server/src/engine.js: no usa reloj del teléfono ni Random global.
 */
class CompetitiveEngine(val config: CompetitiveConfig) {
    var year: Int = COMPETITIVE_START_YEAR
        private set
    var yearsPlayed: Int = 0
        private set
    var over: Boolean = false
        private set
    var won: Boolean = false
        private set
    var actions: Int = COMPETITIVE_ACTIONS_PER_YEAR
        private set
    var completedMissions: Int = 0
        private set
    var missionName: String = "La corona sin frontera"
        private set
    var missionTarget: Int = 6
        private set
    var missionProgress: Int = 3
        private set
    var legacyScore: Int = 0
        private set
    var crisisName: String = ""
        private set
    var crisisTurns: Int = 0
        private set
    var crisisSeverity: Int = 0
        private set
    var lastEventYear: Int = COMPETITIVE_START_YEAR
        private set
    var lastReport: String = "Temporada lista. Selecciona una provincia y da tus órdenes."
        private set

    val realms = mutableListOf<CompRealm>()
    val provinces = mutableListOf<CompProvince>()
    val commandLog = mutableListOf<CompetitiveCommand>()

    init {
        reset()
    }

    fun reset() {
        year = COMPETITIVE_START_YEAR
        yearsPlayed = 0
        over = false
        won = false
        actions = COMPETITIVE_ACTIONS_PER_YEAR
        completedMissions = 0
        missionName = "La corona sin frontera"
        missionTarget = 6
        missionProgress = 3
        legacyScore = 0
        crisisName = ""
        crisisTurns = 0
        crisisSeverity = 0
        lastEventYear = COMPETITIVE_START_YEAR
        lastReport = "Año $COMPETITIVE_START_YEAR. Mismas condiciones iniciales para todos los jugadores."
        commandLog.clear()
        realms.clear()
        provinces.clear()

        val rng = DeterministicRng(config.seed)
        fun rivalJitter() = rng.nextInt(-5, 6)

        realms += CompRealm(0, "Valdoria", config.startingGold, config.startingManpower)
        realms += CompRealm(1, "Karsovia", 95 + rivalJitter(), 65 + rivalJitter())
        realms += CompRealm(2, "Aurel", 105 + rivalJitter(), 72 + rivalJitter())
        realms += CompRealm(3, "Nemeria", 90 + rivalJitter(), 60 + rivalJitter())
        realms += CompRealm(4, "Dorn", 100 + rivalJitter(), 70 + rivalJitter())
        realms += CompRealm(5, "Islas de Bruma", 80 + rivalJitter(), 55 + rivalJitter())

        PROVINCE_TEMPLATES.forEachIndexed { id, t ->
            provinces += CompProvince(
                id = id,
                name = t.name,
                x = t.x,
                y = t.y,
                terrain = t.terrain,
                neighbours = t.neighbours,
                owner = t.owner,
                development = t.dev,
                troops = if (t.owner >= 0) 9 + t.dev * 3 else 0,
                fort = if (t.terrain == "Capital") 1 else 0,
                morale = 70
            )
        }
    }

    fun ownerProvinces(owner: Int): List<CompProvince> = provinces.filter { it.owner == owner }

    fun adjacentOwned(target: CompProvince, owner: Int = COMPETITIVE_PLAYER_ID): List<CompProvince> =
        target.neighbours.map { provinces[it] }.filter { it.owner == owner }

    fun realmName(id: Int): String = if (id < 0) "Tierras libres" else realms.getOrNull(id)?.name ?: "Desconocido"

    fun isFrontier(p: CompProvince): Boolean =
        p.owner == COMPETITIVE_PLAYER_ID && p.neighbours.any { provinces[it].owner != COMPETITIVE_PLAYER_ID }

    fun canAttack(p: CompProvince): Boolean =
        p.owner >= 0 && p.owner != COMPETITIVE_PLAYER_ID && adjacentOwned(p).isNotEmpty() && realms[p.owner].war

    fun projectedGoldChange(): Int {
        val r = realms[COMPETITIVE_PLAYER_ID]
        val stabilityBonus = (r.stability - 50) / 10
        val owned = ownerProvinces(COMPETITIVE_PLAYER_ID)
        val income = owned.sumOf { 4 + it.development * 3 } + stabilityBonus
        val upkeep = owned.sumOf { it.troops / 20 }
        return income - upkeep
    }

    fun projectedManpowerGain(): Int {
        val r = realms[COMPETITIVE_PLAYER_ID]
        val owned = ownerProvinces(COMPETITIVE_PLAYER_ID)
        val base = owned.sumOf { 4 + it.development }
        val stabilityBonus = if (r.stability >= 75) 2 else if (r.stability < 40) -2 else 0
        return base + stabilityBonus
    }

    fun battleForecast(target: CompProvince): String {
        if (target.owner < 0 || target.owner == COMPETITIVE_PLAYER_ID) return ""
        val source = bestAttackSource(target) ?: return ""
        val moraleBonus = (source.morale - 70) / 10
        val defenseMorale = (target.morale - 70) / 10
        val attackMin = source.troops + 1 + moraleBonus
        val attackMax = source.troops + 8 + moraleBonus
        val defenseMin = target.troops + target.fort * 7 + 1 + defenseMorale
        val defenseMax = target.troops + target.fort * 7 + 8 + defenseMorale
        return "Ataque $attackMin-$attackMax  ·  Defensa $defenseMin-$defenseMax"
    }

    private fun bestAttackSource(target: CompProvince): CompProvince? {
        val candidates = adjacentOwned(target)
        if (candidates.isEmpty()) return null
        var best = candidates[0]
        for (i in 1 until candidates.size) {
            if (candidates[i].troops > best.troops) best = candidates[i]
        }
        return best
    }

    private fun missionProgressValue(): Int = when (completedMissions % 4) {
        0 -> ownerProvinces(COMPETITIVE_PLAYER_ID).size
        1 -> ownerProvinces(COMPETITIVE_PLAYER_ID).sumOf { it.fort }
        2 -> realms[COMPETITIVE_PLAYER_ID].prestige
        else -> provinces.count { it.owner == COMPETITIVE_PLAYER_ID && it.morale >= 75 }
    }

    private fun refreshMission() {
        missionProgress = missionProgressValue()
        if (missionProgress >= missionTarget) {
            val r = realms[COMPETITIVE_PLAYER_ID]
            val goldReward = 40 + completedMissions * 10
            r.gold += goldReward
            r.prestige = min(100, r.prestige + 8)
            r.stability = min(100, r.stability + 8)
            legacyScore += 50
            completedMissions++
            val (nextName, nextTarget) = MISSIONS[completedMissions % 4]
            missionName = nextName
            missionTarget = nextTarget
            missionProgress = missionProgressValue()
            lastReport = "¡Hazaña completada! Recompensa: $goldReward oro, prestigio y estabilidad."
        }
    }

    fun executeCommand(command: CompetitiveCommand, record: Boolean = true): CommandResult {
        if (over) return CommandResult.Rejected("La partida competitiva ya terminó.")
        if (command.type == CommandType.END_YEAR) {
            endYear()
            if (record) commandLog += CompetitiveCommand(CommandType.END_YEAR, -1)
            return CommandResult.Ok
        }

        if (command.provinceId !in provinces.indices) {
            return CommandResult.Rejected("Provincia inválida: ${command.provinceId}")
        }
        if (actions <= 0) {
            return CommandResult.Rejected("Sin puntos de acción disponibles.")
        }

        val p = provinces[command.provinceId]
        val r = realms[COMPETITIVE_PLAYER_ID]

        val result = when (command.type) {
            CommandType.IMPROVE -> {
                if (p.owner != COMPETITIVE_PLAYER_ID || r.gold < 30 || p.development >= 5) {
                    CommandResult.Rejected("No es válido mejorar esta provincia.")
                } else {
                    r.gold -= 30
                    r.stability = min(100, r.stability + 2)
                    actions--
                    p.development++
                    lastReport = "${p.name}: desarrollo aumentado a ${p.development}."
                    CommandResult.Ok
                }
            }

            CommandType.RECRUIT -> {
                if (p.owner != COMPETITIVE_PLAYER_ID || r.gold < 20 || r.manpower < 15 || p.troops >= 100) {
                    CommandResult.Rejected("No es válido reclutar en esta provincia.")
                } else {
                    val recruits = min(12, 100 - p.troops)
                    r.gold -= 20
                    r.manpower -= 15
                    actions--
                    p.troops += recruits
                    p.morale = min(100, p.morale + 3)
                    lastReport = "$recruits regimientos reclutados en ${p.name}."
                    CommandResult.Ok
                }
            }

            CommandType.FORTIFY -> {
                if (p.owner != COMPETITIVE_PLAYER_ID || r.gold < 25 || p.fort >= 3) {
                    CommandResult.Rejected("No es válido fortificar esta provincia.")
                } else {
                    r.gold -= 25
                    r.stability = min(100, r.stability + 1)
                    actions--
                    p.fort++
                    lastReport = "${p.name}: fortaleza elevada a nivel ${p.fort}."
                    CommandResult.Ok
                }
            }

            CommandType.DIPLOMACY -> {
                val enemy = p.owner
                if (enemy < 0 || enemy == COMPETITIVE_PLAYER_ID || realms[enemy].war) {
                    CommandResult.Rejected("Diplomacia inválida en esta provincia.")
                } else {
                    val er = realms[enemy]
                    if (er.relation >= 50) {
                        er.relation = 0
                        actions--
                        r.stability = max(0, r.stability - 1)
                        lastReport = "Alianza disuelta con ${er.name}."
                        CommandResult.Ok
                    } else if (r.gold < 20) {
                        CommandResult.Rejected("Oro insuficiente para alianza.")
                    } else {
                        r.gold -= 20
                        er.relation = 60
                        actions--
                        r.prestige = min(100, r.prestige + 2)
                        lastReport = "${er.name} acepta una alianza."
                        CommandResult.Ok
                    }
                }
            }

            CommandType.DECLARE_WAR -> {
                val enemy = p.owner
                if (enemy < 0 || enemy == COMPETITIVE_PLAYER_ID || realms[enemy].relation >= 50 || realms[enemy].war) {
                    CommandResult.Rejected("No puedes declarar la guerra a este reino.")
                } else {
                    val er = realms[enemy]
                    er.war = true
                    er.relation = min(er.relation, -50)
                    actions--
                    r.prestige = min(100, r.prestige + 3)
                    lastReport = "¡Guerra declarada contra ${er.name}!"
                    CommandResult.Ok
                }
            }

            CommandType.MAKE_PEACE -> {
                val enemy = p.owner
                if (enemy < 0 || enemy == COMPETITIVE_PLAYER_ID || !realms[enemy].war) {
                    CommandResult.Rejected("No estás en guerra con este reino.")
                } else {
                    val er = realms[enemy]
                    er.war = false
                    er.relation = -10
                    actions--
                    r.warWeariness = max(0, r.warWeariness - 10)
                    lastReport = "Paz firmada con ${er.name}."
                    CommandResult.Ok
                }
            }

            CommandType.ATTACK -> {
                if (!canAttack(p)) {
                    CommandResult.Rejected("No puedes atacar esta provincia.")
                } else {
                    val source = bestAttackSource(p)
                    if (source == null) {
                        CommandResult.Rejected("Sin provincia adyacente propia.")
                    } else {
                        val mixSeed = config.seed + year * 97 + p.id * 13 + source.troops * 7
                        val rng = DeterministicRng(mixSeed)
                        val attackPower = source.troops + (source.morale - 70) / 10 + rng.nextInt(1, 9)
                        val defensePower = p.troops + p.fort * 7 + (p.morale - 70) / 10 + rng.nextInt(1, 9)
                        val enemy = p.owner
                        source.troops = max(2, source.troops - max(3, p.troops / 3))
                        actions--
                        r.warWeariness = min(100, r.warWeariness + 4)
                        if (attackPower > defensePower) {
                            p.owner = COMPETITIVE_PLAYER_ID
                            p.troops = max(3, (attackPower - defensePower) / 2 + 4)
                            realms[enemy].relation = -15
                            p.morale = 60
                            source.morale = min(100, source.morale + 8)
                            r.prestige = min(100, r.prestige + 5)
                            r.stability = min(100, r.stability + 1)
                            lastReport = "Victoria en ${p.name}."
                        } else {
                            p.troops = max(3, p.troops - max(2, source.troops / 4))
                            source.morale = max(20, source.morale - 12)
                            p.morale = min(100, p.morale + 5)
                            r.prestige = max(0, r.prestige - 3)
                            r.stability = max(0, r.stability - 2)
                            lastReport = "Derrota ante ${p.name}."
                        }
                        checkEnd()
                        CommandResult.Ok
                    }
                }
            }

            CommandType.END_YEAR -> CommandResult.Ok
        }

        if (result is CommandResult.Ok && record) {
            commandLog += CompetitiveCommand(command.type, command.normalizedProvinceId())
        }
        return result
    }

    private fun endYear() {
        if (over) return
        val r = realms[COMPETITIVE_PLAYER_ID]
        val stabilityBonus = (r.stability - 50) / 10
        val owned = ownerProvinces(COMPETITIVE_PLAYER_ID)
        val income = owned.sumOf { 4 + it.development * 3 } + stabilityBonus
        val upkeep = owned.sumOf { it.troops / 20 }
        val manpowerGain = projectedManpowerGain()
        r.gold = max(0, r.gold + income - upkeep)
        r.manpower = min(150, r.manpower + manpowerGain)
        for (p in owned) {
            p.troops = min(100, p.troops + max(1, p.development / 2))
            p.morale = min(100, p.morale + 3)
        }
        val atWar = realms.count { it.id != COMPETITIVE_PLAYER_ID && it.war }
        r.warWeariness = max(0, min(100, r.warWeariness + if (atWar > 0) atWar * 3 else -8))
        r.stability = min(100, max(0, r.stability + if (atWar > 0) -(r.warWeariness / 25) else 3))
        actions = COMPETITIVE_ACTIONS_PER_YEAR
        year++
        yearsPlayed++
        applyEraEvent()
        aiTurns()
        legacyScore += ownerProvinces(COMPETITIVE_PLAYER_ID).size * 2 + r.prestige / 5
        refreshMission()
        val yearReport = "Año $year ($yearsPlayed/${config.maxYears}): +$income oro, −$upkeep mant., +$manpowerGain reservas."
        lastReport = if (lastReport.contains("Hazaña completada")) "$yearReport\n$lastReport" else yearReport
        checkEnd()
    }

    private fun applyEraEvent() {
        val r = realms[COMPETITIVE_PLAYER_ID]
        if (crisisTurns > 0) {
            r.stability = max(0, r.stability - crisisSeverity)
            r.gold = max(0, r.gold - crisisSeverity * 2)
            for (p in ownerProvinces(COMPETITIVE_PLAYER_ID)) {
                p.morale = max(20, p.morale - crisisSeverity)
            }
            crisisTurns--
            return
        }
        if (year == lastEventYear || (year - COMPETITIVE_START_YEAR) % 5 != 0) return
        lastEventYear = year
        val rng = DeterministicRng(config.seed + year * 31 + r.stability)
        when (rng.nextInt(0, 5)) {
            0 -> {
                crisisName = "Invierno de Ceniza"
                crisisTurns = 2
                crisisSeverity = 4
                r.stability = max(0, r.stability - 3)
            }
            1 -> {
                crisisName = "Gran Rebelión"
                crisisTurns = 2
                crisisSeverity = 5
                val owned = ownerProvinces(COMPETITIVE_PLAYER_ID)
                if (owned.isNotEmpty()) {
                    owned[rng.nextInt(0, owned.size)].morale = 35
                }
                r.prestige = max(0, r.prestige - 5)
            }
            2 -> {
                crisisName = "Marea Dorada"
                r.gold += 60
                r.prestige = min(100, r.prestige + 6)
                r.stability = min(100, r.stability + 5)
            }
            3 -> {
                crisisName = "Peste del Nueve"
                crisisTurns = 1
                crisisSeverity = 7
                r.manpower = max(0, r.manpower - 20)
            }
            else -> {
                crisisName = "Festival de los Clanes"
                for (p in ownerProvinces(COMPETITIVE_PLAYER_ID)) {
                    p.morale = min(100, p.morale + 10)
                }
                r.stability = min(100, r.stability + 6)
            }
        }
    }

    private fun aiTurns() {
        for (r in realms) {
            if (r.id == COMPETITIVE_PLAYER_ID) continue
            val lands = ownerProvinces(r.id)
            if (lands.isEmpty()) continue
            val income = lands.sumOf { 3 + it.development * 2 }
            val upkeep = lands.sumOf { it.troops / 25 }
            r.gold = max(0, r.gold + income - upkeep)
            r.manpower = min(120, r.manpower + lands.size * 4)
            for (p in lands) {
                if (p.troops < 100 && r.gold >= 8 && r.manpower >= 5) {
                    p.troops = min(100, p.troops + if (p.development >= 3) 4 else 3)
                    p.morale = min(100, p.morale + 2)
                    r.gold -= 8
                    r.manpower -= 5
                }
            }
            val borderProvince = lands.firstOrNull { land ->
                land.neighbours.any { provinces[it].owner == COMPETITIVE_PLAYER_ID }
            }
            if (borderProvince != null && borderProvince.fort < 3 && r.gold >= 25) {
                r.gold -= 25
                borderProvince.fort++
            }
            if (!r.war && r.relation < 50) {
                val border = lands
                    .flatMap { l -> l.neighbours.map { provinces[it] } }
                    .firstOrNull { it.owner == COMPETITIVE_PLAYER_ID }
                if (border != null) {
                    val warRng = DeterministicRng(config.seed + year * 71 + r.id)
                    if (warRng.nextInt(100) < 24) {
                        r.war = true
                        r.relation = -40
                    }
                }
            }
            if (r.war) {
                val target = lands
                    .flatMap { l -> l.neighbours.map { provinces[it] } }
                    .firstOrNull { it.owner == COMPETITIVE_PLAYER_ID }
                if (target != null) {
                    val source = lands.firstOrNull { target.id in it.neighbours && it.troops > target.troops + 5 }
                    if (source != null) {
                        val enemyMorale = (source.morale - 70) / 10
                        val defenderMorale = (target.morale - 70) / 10
                        if (source.troops + 5 + enemyMorale > target.troops + target.fort * 7 + defenderMorale) {
                            target.owner = r.id
                            target.troops = max(4, source.troops / 3)
                            source.troops = max(3, source.troops / 2)
                            target.morale = 60
                            source.morale = min(100, source.morale + 5)
                        } else {
                            target.troops = max(3, target.troops - 2)
                            source.troops = max(2, source.troops - 3)
                            source.morale = max(20, source.morale - 8)
                            target.morale = min(100, target.morale + 4)
                        }
                    }
                }
            }
        }
    }

    private fun checkEnd() {
        val owned = ownerProvinces(COMPETITIVE_PLAYER_ID).size
        when {
            owned == 0 -> {
                over = true
                won = false
                lastReport = "Derrota competitiva: perdiste todas tus provincias. Ya puedes enviar el resultado."
            }
            owned >= config.targetProvinces -> {
                over = true
                won = true
                lastReport = "¡Victoria competitiva en $yearsPlayed años! Envía tu partida para verificación."
            }
            yearsPlayed >= config.maxYears -> {
                over = true
                won = false
                lastReport = "Fin de la temporada (${config.maxYears} años). Envía tu partida para puntuación oficial."
            }
        }
    }

    fun calculateScore(): ScoreBreakdown {
        val r = realms[COMPETITIVE_PLAYER_ID]
        val owned = ownerProvinces(COMPETITIVE_PLAYER_ID)
        val ownedCount = owned.size
        val totalDev = owned.sumOf { it.development }
        val totalForts = owned.sumOf { it.fort }

        val provincePoints = ownedCount * 100
        val developmentPoints = totalDev * 20
        val fortPoints = totalForts * 25
        val prestigePoints = r.prestige * 5
        val stabilityPoints = r.stability * 3
        val legacyPoints = legacyScore * 2
        val missionPoints = completedMissions * 150
        val goldPoints = min(r.gold, 500)
        val victoryBonus = if (won) max(0, (config.maxYears - yearsPlayed) * 80) + 500 else 0
        val defeatPenalty = if (ownedCount == 0) -300 else 0

        val rawTotal = provincePoints + developmentPoints + fortPoints +
            prestigePoints + stabilityPoints + legacyPoints + missionPoints +
            goldPoints + victoryBonus + defeatPenalty

        return ScoreBreakdown(
            rulesVersion = config.rulesVersion,
            totalScore = max(0, rawTotal),
            provincePoints = provincePoints,
            developmentPoints = developmentPoints,
            fortPoints = fortPoints,
            prestigePoints = prestigePoints,
            stabilityPoints = stabilityPoints,
            legacyPoints = legacyPoints,
            missionPoints = missionPoints,
            goldPoints = goldPoints,
            victoryBonus = victoryBonus,
            defeatPenalty = defeatPenalty,
            provincesOwned = ownedCount,
            yearsPlayed = yearsPlayed,
            won = won,
            over = over
        )
    }

    fun stateSummary(): StateSummary {
        val r = realms[COMPETITIVE_PLAYER_ID]
        return StateSummary(
            year = year,
            yearsPlayed = yearsPlayed,
            over = over,
            won = won,
            ownedProvinces = ownerProvinces(COMPETITIVE_PLAYER_ID).size,
            gold = r.gold,
            manpower = r.manpower,
            prestige = r.prestige,
            stability = r.stability,
            legacyScore = legacyScore,
            completedMissions = completedMissions
        )
    }
}

fun replayAndScore(config: CompetitiveConfig, commands: List<CompetitiveCommand>): ReplayResult {
    val engine = CompetitiveEngine(config)
    for (i in commands.indices) {
        val res = engine.executeCommand(commands[i], record = false)
        if (res is CommandResult.Rejected) {
            return ReplayResult(valid = false, failedAtIndex = i, error = res.message)
        }
    }
    return ReplayResult(
        valid = true,
        breakdown = engine.calculateScore(),
        stateSummary = engine.stateSummary()
    )
}
