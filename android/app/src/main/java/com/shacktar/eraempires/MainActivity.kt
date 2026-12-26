package com.shacktar.eraempires

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private data class Province(
    val id: Int, val name: String, val x: Int, val y: Int, val terrain: String,
    val neighbours: List<Int>, var owner: Int, var development: Int, var troops: Int,
    var fort: Int = 0, var morale: Int = 70
)
private data class Realm(
    val id: Int, val name: String, val color: Int, var gold: Int, var manpower: Int,
    var relation: Int = 0, var war: Boolean = false, var stability: Int = 70,
    var prestige: Int = 10, var warWeariness: Int = 0
)

private class Campaign {
    companion object {
        private const val SAVE_VERSION = 1
    }

    var year = 1444
    var selected = 5
    var player = 0
    var over = false
    var result = ""
    var actions = 3
    var completedMissions = 0
    var missionName = "La corona sin frontera"
    var missionProgress = 3
    var missionTarget = 6
    var legacyScore = 0
    var crisisName = ""
    var crisisTurns = 0
    var crisisSeverity = 0
    var lastEventYear = 1444
    val realms = mutableListOf<Realm>()
    val provinces = mutableListOf<Province>()
    val log = mutableListOf<String>()
    var lastReport = "La corona aguarda tus órdenes."
    var loadFailure: RuntimeException? = null
        private set

    init { newGame() }

    fun newGame() {
        year = 1444; selected = 5; over = false; result = ""; actions = 3
        completedMissions = 0; missionName = "La corona sin frontera"; missionProgress = 3; missionTarget = 6
        legacyScore = 0; crisisName = ""; crisisTurns = 0; crisisSeverity = 0; lastEventYear = 1444
        realms.clear(); provinces.clear(); log.clear()
        realms += Realm(0, "Valdoria", Color.rgb(75, 157, 190), 125, 85)
        realms += Realm(1, "Karsovia", Color.rgb(176, 83, 73), 95, 65)
        realms += Realm(2, "Aurel", Color.rgb(194, 158, 76), 105, 72)
        realms += Realm(3, "Nemeria", Color.rgb(112, 145, 93), 90, 60)
        realms += Realm(4, "Dorn", Color.rgb(135, 100, 157), 100, 70)
        realms += Realm(5, "Islas de Bruma", Color.rgb(80, 137, 157), 80, 55)
        val defs = listOf(
            arrayOf("Altacosta",0,0,"Bosque",0,2,5,4), arrayOf("Riscoalto",1,0,"Montaña",1,2,5,5), arrayOf("Río Claro",2,0,"Llanura",2,2,5,6), arrayOf("Punta Gris",3,0,"Costa",3,2,6,7),
            arrayOf("Canto Norte",0,1,"Colinas",4,1,5,8), arrayOf("Valdoria",1,1,"Capital",0,3,4,6), arrayOf("Llanos Dorados",2,1,"Llanura",2,2,5,6), arrayOf("Puerto Bruma",3,1,"Costa",5,2,6,7),
            arrayOf("Bosque Viejo",0,2,"Bosque",4,1,8,9), arrayOf("Paso del Rey",1,2,"Montaña",1,2,8,9), arrayOf("Aurel",2,2,"Capital",2,3,6,10), arrayOf("Dorn",3,2,"Capital",4,3,7,11),
            arrayOf("Marjal",0,3,"Pantano",4,1,8,9), arrayOf("Karsovia",1,3,"Capital",1,3,9,13), arrayOf("Nemeria",2,3,"Capital",3,3,10,13), arrayOf("Islas de Bruma",3,3,"Capital",5,3,11,13)
        )
        // A deliberate hex-like adjacency graph for 16 hand-authored provinces.
        val links = listOf(
            listOf(1,4),listOf(0,2,4,5),listOf(1,3,5,6),listOf(2,6,7),
            listOf(0,1,5,8,9),listOf(1,2,4,6,9,10),listOf(2,3,5,7,10),listOf(3,6,11),
            listOf(4,9,12),listOf(4,5,8,10,12,13),listOf(5,6,9,11,13,14),listOf(6,7,10,14,15),
            listOf(8,9,13),listOf(9,10,12,14),listOf(10,11,13,15),listOf(11,14)
        )
        val owners = listOf(1,1,2,2,0,0,0,5,3,3,2,4,3,1,4,5)
        val devs = listOf(1,1,2,1,1,3,2,1,1,1,3,2,1,3,2,1)
        defs.forEachIndexed { i, a ->
            provinces += Province(i, a[0] as String, a[1] as Int, a[2] as Int, a[3] as String,
                links[i], owners[i], devs[i], if (owners[i] >= 0) 9 + devs[i] * 3 else 0, if (a[3] == "Capital") 1 else 0)
        }
        selected = 5
        lastReport = "Año 1444. Valdoria empieza con 3 provincias. Elige una provincia y da órdenes."
        addLog("1444 · La corona de Valdoria inicia una nueva era.")
    }

    fun ownerProvinces(owner: Int) = provinces.filter { it.owner == owner }
    fun adjacentOwned(target: Province, owner: Int = player) = target.neighbours.map { provinces[it] }.filter { it.owner == owner }
    fun realmName(id: Int) = if (id < 0) "Tierras libres" else realms.getOrNull(id)?.name ?: "Desconocido"
    fun isAdjacentEnemy(p: Province) = p.owner >= 0 && p.owner != player && adjacentOwned(p).isNotEmpty()
    fun canAttack(p: Province) = p.owner >= 0 && p.owner != player && isAdjacentEnemy(p) && realms[p.owner].war
    fun projectedGoldChange(): Int {
        val stabilityBonus = (realms[player].stability - 50) / 10
        val income = ownerProvinces(player).sumOf { 4 + it.development * 3 } + stabilityBonus
        val upkeep = ownerProvinces(player).sumOf { it.troops / 20 }
        return income - upkeep
    }
    fun projectedManpowerGain(): Int {
        val base = ownerProvinces(player).sumOf { 4 + it.development }
        val stabilityBonus = if (realms[player].stability >= 75) 2 else if (realms[player].stability < 40) -2 else 0
        return base + stabilityBonus
    }
    fun isFrontier(p: Province): Boolean =
        p.owner == player && p.neighbours.any { provinces[it].owner != player }
    fun battleForecast(target: Province): String {
        if (target.owner < 0 || target.owner == player) return ""
        val source = adjacentOwned(target).maxByOrNull { it.troops } ?: return ""
        val moraleBonus = (source.morale - 70) / 10
        val defenseMorale = (target.morale - 70) / 10
        val attackMin = source.troops + 1 + moraleBonus
        val attackMax = source.troops + 8 + moraleBonus
        val defenseMin = target.troops + target.fort * 7 + 1 + defenseMorale
        val defenseMax = target.troops + target.fort * 7 + 8 + defenseMorale
        return "Ataque $attackMin-$attackMax  ·  Defensa $defenseMin-$defenseMax"
    }
    fun eraName(): String = when {
        legacyScore >= 300 -> "SAGRADA"
        legacyScore >= 180 -> "LEGENDARIA"
        legacyScore >= 90 -> "FORMIDABLE"
        legacyScore >= 40 -> "RESURGENTE"
        else -> "NOVATA"
    }
    fun missionProgressValue(): Int = when (completedMissions % 4) {
        0 -> ownerProvinces(player).size
        1 -> ownerProvinces(player).sumOf { it.fort }
        2 -> realms[player].prestige
        else -> provinces.count { it.owner == player && it.morale >= 75 }
    }
    fun refreshMission() {
        missionProgress = missionProgressValue()
        if (missionProgress >= missionTarget) {
            val r = realms[player]
            r.gold += 40 + completedMissions * 10
            r.prestige = min(100, r.prestige + 8)
            r.stability = min(100, r.stability + 8)
            legacyScore += 50
            completedMissions++
            addLog("$year · Hazaña legendaria completada: $missionName.")
            val missions = listOf(
                Triple("Murallas que desafían reinos", 8, "Fortifica y domina la defensa fronteriza"),
                Triple("Canción de prestigio", 60, "Eleva el prestigio de la corona"),
                Triple("Pueblo de corazón valiente", 10, "Mantén diez provincias con moral alta"),
                Triple("Corona de once provincias", 11, "Completa el objetivo final")
            )
            val next = missions[completedMissions % 4]
            missionName = next.first
            missionTarget = next.second
            missionProgress = missionProgressValue()
            lastReport = "¡Hazaña completada! Recompensa: 40 oro, prestigio y estabilidad."
        }
    }

    fun improve() {
        val p = provinces[selected]; val r = realms[player]
        if (over || actions <= 0 || p.owner != player || r.gold < 30 || p.development >= 5) return
        r.gold -= 30; r.stability = min(100, r.stability + 2); actions--; p.development++
        lastReport = "${p.name}: desarrollo aumentado. Generará más ingresos al pasar el año."
        addLog("Invertiste 30 de oro en ${p.name}.")
    }
    fun recruit() {
        val p = provinces[selected]; val r = realms[player]
        if (over || actions <= 0 || p.owner != player || r.gold < 20 || r.manpower < 15 || p.troops >= 100) return
        val recruits = min(12, 100 - p.troops)
        r.gold -= 20; r.manpower -= 15; actions--; p.troops += recruits; p.morale = min(100, p.morale + 3)
        lastReport = "$recruits regimientos reclutados en ${p.name}. Fuerza local: ${p.troops}."
        addLog("Reclutaste $recruits regimientos en ${p.name}.")
    }
    fun fortify() {
        val p = provinces[selected]; val r = realms[player]
        if (over || actions <= 0 || p.owner != player || r.gold < 25 || p.fort >= 3) return
        r.gold -= 25; r.stability = min(100, r.stability + 1); actions--; p.fort++
        lastReport = "${p.name}: fortaleza elevada a nivel ${p.fort}. Las guarniciones resistirán mejor."
        addLog("Fortificaste ${p.name} hasta el nivel ${p.fort}.")
    }
    fun diplomacy() {
        val p = provinces[selected]; val enemy = p.owner
        if (over || actions <= 0 || enemy < 0 || enemy == player || realms[enemy].war) return
        val r = realms[enemy]
        if (r.relation >= 50) {
            r.relation = 0; actions--; realms[player].stability = max(0, realms[player].stability - 1)
            lastReport = "La alianza con ${r.name} ha sido disuelta."
            addLog("Fin de la alianza con ${r.name}.")
        } else if (realms[player].gold >= 20) {
            realms[player].gold -= 20; r.relation = 60; actions--; realms[player].prestige = min(100, realms[player].prestige + 2)
            lastReport = "${r.name} acepta una alianza. No podrás atacarlo mientras dure."
            addLog("Alianza firmada con ${r.name} (-20 oro).")
        } else lastReport = "Necesitas 20 de oro para proponer una alianza."
    }
    fun declareWar() {
        val p = provinces[selected]
        if (over || actions <= 0 || p.owner < 0 || p.owner == player || realms[p.owner].relation >= 50) return
        val r = realms[p.owner]
        r.war = true; r.relation = min(r.relation, -50); actions--; realms[player].prestige = min(100, realms[player].prestige + 3)
        lastReport = "¡Guerra declarada contra ${r.name}! Selecciona una provincia enemiga limítrofe y pulsa Atacar."
        addLog("$year · Valdoria declaró la guerra a ${r.name}.")
    }
    fun makePeace() {
        val p = provinces[selected]
        if (over || actions <= 0 || p.owner < 0 || p.owner == player || !realms[p.owner].war) return
        val r=realms[p.owner]; r.war=false; r.relation=-10; actions--; realms[player].warWeariness = max(0, realms[player].warWeariness - 10)
        lastReport = "Paz firmada con ${r.name}. Las fronteras actuales quedan intactas."
        addLog("$year · Valdoria firmó la paz con ${r.name}.")
    }
    fun attack() {
        val target = provinces[selected]
        if (over || actions <= 0 || !canAttack(target)) return
        val source = adjacentOwned(target).maxByOrNull { it.troops } ?: return
        val rng = Random(year * 97 + target.id * 13 + source.troops)
        val attackPower = source.troops + (source.morale - 70) / 10 + rng.nextInt(1, 9)
        val defensePower = target.troops + target.fort * 7 + (target.morale - 70) / 10 + rng.nextInt(1, 9)
        val enemy = target.owner
        source.troops = max(2, source.troops - max(3, target.troops / 3))
        actions--; realms[player].warWeariness = min(100, realms[player].warWeariness + 4)
        if (attackPower > defensePower) {
            target.owner = player; target.troops = max(3, (attackPower - defensePower) / 2 + 4)
            realms[enemy].relation = -15
            target.morale = 60
            source.morale = min(100, source.morale + 8)
            realms[player].prestige = min(100, realms[player].prestige + 5)
            realms[player].stability = min(100, realms[player].stability + 1)
            lastReport = "Victoria en ${target.name}. La provincia pasa a tu reino; la guerra continúa hasta conquistar o pactar la paz."
            addLog("Conquistaste ${target.name} a ${realmName(enemy)}.")
            if (ownerProvinces(enemy).isEmpty()) { lastReport += " ${realmName(enemy)} ha caído."; addLog("${realmName(enemy)} dejó de existir.") }
        } else {
            target.troops = max(3, target.troops - max(2, source.troops / 4))
            source.morale = max(20, source.morale - 12)
            target.morale = min(100, target.morale + 5)
            realms[player].prestige = max(0, realms[player].prestige - 3)
            realms[player].stability = max(0, realms[player].stability - 2)
            lastReport = "Derrota ante ${target.name}. Reorganiza tus fuerzas y vuelve a intentarlo."
            addLog("El asalto a ${target.name} fracasó.")
        }
        checkEnd()
    }
    fun endYear() {
        if (over) return
        val r = realms[player]
        val stabilityBonus = (r.stability - 50) / 10
        val income = ownerProvinces(player).sumOf { 4 + it.development * 3 } + stabilityBonus
        val upkeep = ownerProvinces(player).sumOf { it.troops / 20 }
        val manpowerGain = projectedManpowerGain()
        r.gold = max(0, r.gold + income - upkeep)
        r.manpower = min(150, r.manpower + manpowerGain)
        provinces.filter { it.owner == player }.forEach {
            if (it.troops < 100) it.troops = min(100, it.troops + max(1, it.development / 2))
            it.morale = min(100, it.morale + 3)
        }
        val atWar = realms.count { it.id != player && it.war }
        r.warWeariness = min(100, r.warWeariness + if (atWar > 0) atWar * 3 else -8)
        r.warWeariness = max(0, r.warWeariness)
        r.stability = min(100, max(0, r.stability + if (atWar > 0) -(r.warWeariness / 25) else 3))
        actions = 3
        year++
        applyEraEvent()
        aiTurns()
        legacyScore += ownerProvinces(player).size * 2 + r.prestige / 5
        refreshMission()
        val yearReport = "Año $year: +$income oro, −$upkeep mantenimiento y +$manpowerGain reservas."
        lastReport = if (lastReport.contains("Hazaña completada")) "$yearReport\n$lastReport" else yearReport
        addLog("$year · Ingresos +$income oro; mantenimiento −$upkeep.")
        checkEnd()
    }
    private fun applyEraEvent() {
        if (crisisTurns > 0) {
            val r = realms[player]
            r.stability = max(0, r.stability - crisisSeverity)
            r.gold = max(0, r.gold - crisisSeverity * 2)
            provinces.filter { it.owner == player }.forEach {
                it.morale = max(20, it.morale - crisisSeverity)
            }
            crisisTurns--
            addLog("$year · Crisis activa: $crisisName.")
            if (crisisTurns == 0) addLog("$year · $crisisName queda atrás.")
            return
        }
        if (year == lastEventYear || (year - 1444) % 5 != 0) return
        lastEventYear = year
        val r = realms[player]
        val seed = Random(year * 31 + r.stability)
        when (seed.nextInt(0, 5)) {
            0 -> {
                crisisName = "Invierno de Ceniza"
                crisisTurns = 2; crisisSeverity = 4
                r.stability = max(0, r.stability - 3)
                addLog("$year · Crisis: Invierno de Ceniza.")
            }
            1 -> {
                crisisName = "Gran Rebelión"
                crisisTurns = 2; crisisSeverity = 5
                val rebelLands = provinces.filter { it.owner == player }
                if (rebelLands.isNotEmpty()) rebelLands.random(seed).morale = 35
                r.prestige = max(0, r.prestige - 5)
                addLog("$year · Crisis: Gran Rebelión.")
            }
            2 -> {
                crisisName = "Marea Dorada"
                r.gold += 60; r.prestige = min(100, r.prestige + 6)
                r.stability = min(100, r.stability + 5)
                addLog("$year · Edad dorada: Marea Dorada.")
            }
            3 -> {
                crisisName = "Peste del Nueve"
                crisisTurns = 1; crisisSeverity = 7
                r.manpower = max(0, r.manpower - 20)
                addLog("$year · Crisis: Peste del Nueve.")
            }
            else -> {
                crisisName = "Festival de los Clanes"
                provinces.filter { it.owner == player }.forEach { it.morale = min(100, it.morale + 10) }
                r.stability = min(100, r.stability + 6)
                addLog("$year · Fiesta nacional: Festival de los Clanes.")
            }
        }
    }
    private fun aiTurns() {
        realms.filter { it.id != player && ownerProvinces(it.id).isNotEmpty() }.forEach { r ->
            val lands = ownerProvinces(r.id)
            val income = lands.sumOf { 3 + it.development * 2 }
            val upkeep = lands.sumOf { it.troops / 25 }
            r.gold = max(0, r.gold + income - upkeep)
            r.manpower = min(120, r.manpower + lands.size * 4)
            lands.forEach {
                if (it.troops < 100 && r.gold >= 8 && r.manpower >= 5) {
                    it.troops = min(100, it.troops + if (it.development >= 3) 4 else 3)
                    it.morale = min(100, it.morale + 2)
                    r.gold -= 8
                    r.manpower -= 5
                }
            }
            val borderProvince = lands.firstOrNull { land ->
                land.neighbours.any { provinces[it].owner == player }
            }
            if (borderProvince != null && borderProvince.fort < 3 && r.gold >= 25) {
                r.gold -= 25
                borderProvince.fort++
                addLog("$year · ${r.name} fortificó ${borderProvince.name}.")
            }
            if (!r.war && r.relation < 50) {
                val border = lands.flatMap { it.neighbours.map(provinces::get) }.firstOrNull { it.owner == player }
                if (border != null && Random(year * 71 + r.id).nextInt(100) < 24) { r.war = true; r.relation = -40; addLog("$year · ${r.name} declaró la guerra a Valdoria.") }
            }
            if (r.war) {
                val borderTargets = lands.flatMap { it.neighbours.map(provinces::get) }.filter { it.owner == player }
                val target = borderTargets.firstOrNull()
                if (target != null) {
                    val source = lands.firstOrNull { target.id in it.neighbours && it.troops > target.troops + 5 }
                    if (source != null) {
                        val enemyMorale = (source.morale - 70) / 10
                        val defenderMorale = (target.morale - 70) / 10
                        if (source.troops + 5 + enemyMorale > target.troops + target.fort * 7 + defenderMorale) {
                            target.owner = r.id; target.troops = max(4, source.troops / 3); source.troops = max(3, source.troops / 2)
                            target.morale = 60
                            source.morale = min(100, source.morale + 5)
                            addLog("$year · ${r.name} tomó ${target.name}.")
                        } else {
                            target.troops = max(3, target.troops - 2); source.troops = max(2, source.troops - 3)
                            source.morale = max(20, source.morale - 8)
                            target.morale = min(100, target.morale + 4)
                        }
                    }
                }
            }
        }
    }
    private fun checkEnd() {
        val owned = ownerProvinces(player).size
        if (owned == 0) { over = true; result = "Tu capital ha caído. El reino de Valdoria termina aquí." }
        else if (owned >= 11) { over = true; result = "¡Victoria! Valdoria domina el continente en el año $year." }
        if (over) { lastReport = result; addLog(result) }
    }
    fun addLog(s: String) { log.add(0, s); while (log.size > 8) log.removeLast() }

    fun save(): String {
        val root = JSONObject().put("saveVersion", SAVE_VERSION).put("year", year).put("selected", selected).put("over", over).put("result", result)
            .put("lastReport", lastReport).put("actions", actions)
            .put("missions", completedMissions).put("missionName", missionName).put("missionProgress", missionProgress).put("missionTarget", missionTarget)
            .put("legacy", legacyScore).put("crisisName", crisisName).put("crisisTurns", crisisTurns).put("crisisSeverity", crisisSeverity).put("lastEventYear", lastEventYear)
        val rs = JSONArray(); realms.forEach { rs.put(JSONObject().put("gold", it.gold).put("manpower", it.manpower).put("relation", it.relation).put("war", it.war).put("stability", it.stability).put("prestige", it.prestige).put("weariness", it.warWeariness)) }; root.put("realms", rs)
        val ps = JSONArray(); provinces.forEach { ps.put(JSONObject().put("owner", it.owner).put("dev", it.development).put("troops", it.troops).put("fort", it.fort).put("morale", it.morale)) }; root.put("provinces", ps)
        root.put("log", JSONArray(log)); return root.toString()
    }
    fun load(data: String): Boolean {
        val backup = save()
        val failure = CampaignSaveTransaction.apply(
            { loadValidated(data) },
            { check(loadValidated(backup)) { "Could not restore the previous campaign state" } }
        )
        loadFailure = failure
        return failure == null
    }

    private fun loadValidated(data: String): Boolean {
        return try {
            if (data.length > 65_536) return false
            val root = JSONObject(data)
            val version = if (root.has("saveVersion")) root.getInt("saveVersion") else 0
            if (version !in 0..SAVE_VERSION) return false
            val savedRealms = root.optJSONArray("realms") ?: return false
            val savedProvinces = root.optJSONArray("provinces") ?: return false
            if (savedRealms.length() != realms.size || savedProvinces.length() != provinces.size) return false
            val savedYear = root.getInt("year")
            val savedLastEventYear = root.optInt("lastEventYear", 1444)
            if (!CampaignSaveTransaction.validHeader(
                    version, SAVE_VERSION, savedYear, savedLastEventYear,
                    root.getInt("selected"), savedProvinces.length(), root.optInt("actions", 3),
                    root.optInt("missionTarget", 6), root.optInt("missions", 0),
                    root.optInt("missionProgress", 0), root.optInt("legacy", 0),
                    root.optInt("crisisTurns", 0), root.optInt("crisisSeverity", 0)
                )) return false
            for (i in 0 until savedRealms.length()) {
                val saved = savedRealms.getJSONObject(i)
                if (!CampaignSaveTransaction.validRealm(
                        saved.getInt("gold"), saved.getInt("manpower"), saved.getInt("relation"),
                        saved.optInt("stability", 70), saved.optInt("prestige", 10), saved.optInt("weariness", 0)
                    )) return false
            }
            for (i in 0 until savedProvinces.length()) {
                val saved = savedProvinces.getJSONObject(i)
                if (!CampaignSaveTransaction.validProvince(
                        saved.getInt("owner"), realms.size, saved.getInt("dev"),
                        saved.getInt("troops"), saved.getInt("fort"), saved.optInt("morale", 70)
                    )) return false
            }

            newGame()
            year = savedYear; selected = root.getInt("selected")
            over = root.optBoolean("over", false); result = root.optString("result"); lastReport = root.optString("lastReport")
            actions = root.optInt("actions", 3)
            completedMissions = root.optInt("missions", 0)
            missionName = root.optString("missionName", "La corona sin frontera")
            missionProgress = root.optInt("missionProgress", ownerProvinces(player).size)
            missionTarget = root.optInt("missionTarget", 6)
            legacyScore = root.optInt("legacy", 0)
            crisisName = root.optString("crisisName")
            crisisTurns = root.optInt("crisisTurns", 0)
            crisisSeverity = root.optInt("crisisSeverity", 0)
            lastEventYear = savedLastEventYear
            val rs = root.getJSONArray("realms"); for (i in 0 until rs.length()) { val j=rs.getJSONObject(i); realms[i].gold=j.getInt("gold"); realms[i].manpower=j.getInt("manpower"); realms[i].relation=j.getInt("relation"); realms[i].war=j.optBoolean("war"); realms[i].stability=j.optInt("stability", 70); realms[i].prestige=j.optInt("prestige", 10); realms[i].warWeariness=j.optInt("weariness", 0) }
            val ps = root.getJSONArray("provinces"); for (i in 0 until ps.length()) { val j=ps.getJSONObject(i); provinces[i].owner=j.getInt("owner"); provinces[i].development=j.getInt("dev"); provinces[i].troops=j.getInt("troops"); provinces[i].fort=j.getInt("fort"); provinces[i].morale=j.optInt("morale", 70) }
            val ls=root.optJSONArray("log"); if (ls!=null) { log.clear(); for (i in 0 until ls.length()) log.add(ls.getString(i)) }
            true
        } catch (failure: org.json.JSONException) {
            throw IllegalArgumentException("Campaign save is malformed", failure)
        }
    }
}

class MainActivity : Activity() {
    private lateinit var game: Campaign
    private lateinit var root: LinearLayout
    private lateinit var header: TextView
    private lateinit var resourcesView: TextView
    private lateinit var map: RealmMap
    private lateinit var info: TextView
    private lateinit var report: TextView
    private lateinit var battleLog: TextView
    private lateinit var actions: LinearLayout
    private var saveRejected = false
    private val bg = Color.rgb(14, 18, 27)
    private val panel = Color.rgb(25, 32, 44)
    private val ivory = Color.rgb(238, 229, 204)
    private val gold = Color.rgb(226, 184, 99)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        game = Campaign()
        val saved = getPreferences(MODE_PRIVATE).getString("campaign", null)
        if (saved != null && !game.load(saved)) {
            saveRejected = true
            android.util.Log.w(
                "EraDeReinos",
                "Campaign save rejected; stored data retained (${game.loadFailure?.javaClass?.simpleName})"
            )
        }
        buildUi(); refresh()
        if (saveRejected) showSaveRecoveryDialog()
    }
    private fun showSaveRecoveryDialog() {
        AlertDialog.Builder(this)
            .setTitle("No se pudo cargar la partida")
            .setMessage("El guardado está dañado o pertenece a una versión incompatible. Se conservará sin cambios. Puedes salir o iniciar una campaña nueva.")
            .setPositiveButton("Iniciar campaña nueva") { _, _ ->
                saveRejected = false
                game.newGame()
                refresh()
            }
            .setNegativeButton("Salir") { _, _ -> finish() }
            .setCancelable(false)
            .show()
    }
    private fun buildUi() {
        root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setBackgroundColor(bg); setPadding(dp(14), dp(12), dp(14), dp(8)) }
        header = text("ERA DE REINOS  ·  1444", 21, gold, true).apply { gravity=Gravity.CENTER_VERTICAL }
        root.addView(header, LinearLayout.LayoutParams(-1, dp(36)))
        val sub = text("CRÓNICAS DEL CONTINENTE  /  CAMPAÑA DE VALDORIA", 10, Color.LTGRAY, false)
        root.addView(sub, LinearLayout.LayoutParams(-1, dp(22)))
        resourcesView = text("", 14, ivory, true).apply { setBackgroundColor(panel); setPadding(dp(10),dp(7),dp(10),dp(7)) }
        root.addView(resourcesView, LinearLayout.LayoutParams(-1, dp(58)))
        map = RealmMap(this, game).apply { onSelect = { game.selected=it; refresh() } }
        root.addView(map, LinearLayout.LayoutParams(-1, dp(310)))
        info = text("", 16, gold, true)
        root.addView(info, LinearLayout.LayoutParams(-1, dp(28)))
        report = text("", 12, ivory, false).apply { setBackgroundColor(panel); setPadding(dp(9),dp(7),dp(9),dp(7)) }
        root.addView(report, LinearLayout.LayoutParams(-1, dp(88)))
        actions = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(164)))
        val logTitle = text("CRÓNICA", 10, gold, true)
        root.addView(logTitle, LinearLayout.LayoutParams(-1, dp(22)))
        battleLog = text("", 11, Color.LTGRAY, false).apply { setBackgroundColor(panel); setPadding(dp(9),dp(7),dp(9),dp(7)) }
        root.addView(battleLog, LinearLayout.LayoutParams(-1, 0, 1f))
        val scroll = ScrollView(this).apply { isFillViewport=true; addView(root) }
        setContentView(scroll)
    }
    private fun text(s: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply {
        text=s; textSize=size.toFloat(); setTextColor(color); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }
    private fun dp(v: Int)= (v*resources.displayMetrics.density).toInt()
    private fun button(label: String, enabled: Boolean=true, action: ()->Unit): Button = Button(this).apply {
        text=label; isEnabled=enabled; textSize=12f; setTextColor(if(enabled) ivory else Color.GRAY)
        backgroundTintList=android.content.res.ColorStateList.valueOf(if(enabled) Color.rgb(54,67,78) else Color.rgb(38,42,47))
        setOnClickListener { action(); refresh() }
    }
    private fun refresh() {
        header.text="ERA DE REINOS  ·  ${game.year}"
        val me=game.realms[0]
        val goldDelta=game.projectedGoldChange()
        val manpowerGain=game.projectedManpowerGain()
        val crisis=if(game.crisisTurns>0) "  ⚠ ${game.crisisName} ${game.crisisTurns}" else ""
        resourcesView.text="◈ ${me.gold} (${if(goldDelta>=0) "+" else ""}$goldDelta)  ⚔ ${me.manpower} (+$manpowerGain)\n★ ${me.prestige}  ◆ ${me.stability}%  ⚑ ${game.actions}  ♛ ${game.legacyScore} ${game.eraName()}$crisis"
        val p=game.provinces[game.selected]
        info.text="${p.name}  ·  ${p.terrain}"
        val owner=game.realmName(p.owner)
        val realm=game.realms.getOrNull(p.owner)
        val relation=realm?.let { if(it.relation>=50) "  ·  ALIADO" else if(it.war) "  ·  EN GUERRA" else "" } ?: ""
        val frontier=if(game.isFrontier(p)) "  ·  FRONTERA" else ""
        val defense=p.troops+p.fort*7
        val forecast=game.battleForecast(p)
        val provinceStatus="$owner$relation$frontier   |   Desarrollo ${p.development}   |   Ejército ${p.troops}   |   Moral ${p.morale}%"
        val mission="${game.missionName}: ${game.missionProgress}/${game.missionTarget}"
        val details=if(forecast.isNotEmpty()) "$provinceStatus\n$forecast\n$mission\n${game.lastReport}" else "$provinceStatus\n$mission\n${game.lastReport}"
        report.text=details
        battleLog.text=game.log.take(5).joinToString("\n")
        map.invalidate()
        actions.removeAllViews()
        val own=p.owner==0
        val adjacent=game.isAdjacentEnemy(p)
        val act1=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        val hasActions=game.actions>0
        act1.addView(button("MEJORAR  ·  30 oro", hasActions && own && me.gold>=30 && p.development<5) { game.improve() }, LinearLayout.LayoutParams(0,dp(52),1f))
        act1.addView(button("RECLUTAR  ·  20 oro", hasActions && own && me.gold>=20 && me.manpower>=15 && p.troops<100) { game.recruit() }, LinearLayout.LayoutParams(0,dp(52),1f))
        act1.addView(button("FORTIFICAR  ·  25 oro", hasActions && own && me.gold>=25 && p.fort<3) { game.fortify() }, LinearLayout.LayoutParams(0,dp(52),1f))
        actions.addView(act1)
        val act2=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        val foreign=p.owner>=0 && p.owner!=0
        val allied = (realm?.relation ?: 0) >= 50
        val atWar = foreign && realm?.war == true
        val canOfferAlliance = foreign && !game.over && realm?.war != true && !allied && me.gold >= 20
        val canBreakAlliance = foreign && !game.over && allied
        val canDeclare = foreign && !game.over && !allied && realm?.war != true
        act2.addView(button(if(atWar) "FIRMAR LA PAZ" else if(allied) "DISOLVER ALIANZA" else "PROPONER ALIANZA · 20 oro", hasActions && (atWar || canOfferAlliance || canBreakAlliance)) { if(atWar) game.makePeace() else game.diplomacy() }, LinearLayout.LayoutParams(0,dp(50),1f))
        act2.addView(button("DECLARAR GUERRA", hasActions && canDeclare) { game.declareWar() }, LinearLayout.LayoutParams(0,dp(50),1f))
        actions.addView(act2)
        val act3=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        act3.addView(button("ATACAR PROVINCIA", hasActions && game.canAttack(p) && !game.over) { game.attack() }, LinearLayout.LayoutParams(0,dp(50),1f))
        act3.addView(button("PASAR AL AÑO  →", !game.over) { game.endYear() }, LinearLayout.LayoutParams(0,dp(50),1f))
        actions.addView(act3)
        if (game.over) actions.addView(button("NUEVA CAMPAÑA", true) { game.newGame() }, LinearLayout.LayoutParams(-1,dp(48)))
        if (!saveRejected) getPreferences(MODE_PRIVATE).edit().putString("campaign",game.save()).apply()
    }
    override fun onPause() { super.onPause(); if (::game.isInitialized && !saveRejected) getPreferences(MODE_PRIVATE).edit().putString("campaign",game.save()).apply() }
}

private class RealmMap(context: android.content.Context, private val game: Campaign) : View(context) {
    var onSelect: ((Int)->Unit)? = null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val centers= mutableListOf<Pair<Float,Float>>()
    private val radius= RectF()
    private fun dp(v:Float)=v*resources.displayMetrics.density
    private fun dp(v:Int)=v*resources.displayMetrics.density
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas); canvas.drawColor(Color.rgb(13,21,29)); centers.clear()
        val cols=4; val rows=4; val cellW=width.toFloat()/cols; val cellH=height.toFloat()/rows
        val size=min(cellW*0.47f,cellH*0.47f)
        for (p in game.provinces) {
            val cx=cellW*(p.x+0.5f)+if(p.y%2==1) cellW*0.06f else 0f
            val cy=cellH*(p.y+0.5f)
            centers += cx to cy
            val c=if(p.owner<0) Color.rgb(74,82,80) else game.realms[p.owner].color
            val hex=Path().apply { for(i in 0..5) { val a=Math.toRadians(60.0*i-30); val x=cx+size*kotlin.math.cos(a).toFloat(); val y=cy+size*kotlin.math.sin(a).toFloat(); if(i==0) moveTo(x,y) else lineTo(x,y) }; close() }
            paint.color=Color.rgb(4,8,12); paint.style=Paint.Style.FILL; canvas.drawPath(hex,paint)
            paint.color=c; paint.style=Paint.Style.FILL; val inner=Path().apply { for(i in 0..5) { val a=Math.toRadians(60.0*i-30); val x=cx+(size-dp(2))*kotlin.math.cos(a).toFloat(); val y=cy+(size-dp(2))*kotlin.math.sin(a).toFloat(); if(i==0) moveTo(x,y) else lineTo(x,y) }; close() }; canvas.drawPath(inner,paint)
            if(p.id==game.selected) { paint.color=Color.WHITE; paint.style=Paint.Style.STROKE; paint.strokeWidth=dp(3); canvas.drawPath(hex,paint); paint.style=Paint.Style.FILL }
            val font=dp(10); paint.textAlign=Paint.Align.CENTER; paint.typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD); paint.textSize=font; paint.color=Color.WHITE
            val lines=if(p.name.length>12) listOf(p.name.take(12),p.name.drop(12).take(10)) else listOf(p.name)
            lines.forEachIndexed { ix,line -> canvas.drawText(line,cx,cy+if(lines.size==1) dp(1) else dp(-3+ix*11),paint) }
            paint.textSize=dp(9); paint.color=Color.rgb(248,220,163)
            canvas.drawText("⚔${p.troops}",cx,cy+dp(20),paint)
            paint.color=if(p.morale>=70) Color.rgb(145,211,164) else if(p.morale>=45) Color.rgb(242,200,112) else Color.rgb(224,112,102)
            canvas.drawText("◆${p.morale}",cx,cy+dp(31),paint)
            if(p.fort>0) { paint.color=Color.rgb(255,230,152); canvas.drawCircle(cx+size*0.58f,cy-size*0.5f,dp(4),paint) }
        }
        paint.textAlign=Paint.Align.LEFT; paint.color=Color.rgb(190,202,206); paint.textSize=dp(9); paint.typeface=android.graphics.Typeface.DEFAULT
        canvas.drawText("Toca una provincia · Dorado = capital · • fortaleza",dp(8),height-dp(6),paint)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(event.action==MotionEvent.ACTION_UP) {
            val cols=4; val rows=4; val cw=width.toFloat()/cols; val ch=height.toFloat()/rows
            val size=min(cw*0.47f,ch*0.47f)
            val nearest=game.provinces.minByOrNull { p -> val cx=cw*(p.x+0.5f)+if(p.y%2==1)cw*0.06f else 0f; val cy=ch*(p.y+0.5f); (event.x-cx)*(event.x-cx)+(event.y-cy)*(event.y-cy) }
            if(nearest!=null) { val cx=cw*(nearest.x+0.5f)+if(nearest.y%2==1)cw*0.06f else 0f; val cy=ch*(nearest.y+0.5f); if((event.x-cx)*(event.x-cx)+(event.y-cy)*(event.y-cy)<size*size*1.8f) { onSelect?.invoke(nearest.id); performClick() } }
            return true
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
