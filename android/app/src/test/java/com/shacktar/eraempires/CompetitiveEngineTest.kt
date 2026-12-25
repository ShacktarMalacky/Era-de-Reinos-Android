package com.shacktar.eraempires

import com.shacktar.eraempires.competitive.CommandResult
import com.shacktar.eraempires.competitive.CommandType
import com.shacktar.eraempires.competitive.CompetitiveCommand
import com.shacktar.eraempires.competitive.CompetitiveConfig
import com.shacktar.eraempires.competitive.CompetitiveEngine
import com.shacktar.eraempires.competitive.DeterministicRng
import com.shacktar.eraempires.competitive.computeCompetitiveConfigHash
import com.shacktar.eraempires.competitive.replayAndScore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CompetitiveEngineTest {
    private val baseConfig = CompetitiveConfig(
        seasonId = "TEST-S1",
        seed = 14440101,
        rulesVersion = 1,
        maxYears = 15,
        targetProvinces = 11,
        startingGold = 125,
        startingManpower = 85
    )

    private fun loadGoldenJson(): JSONObject {
        val candidates = listOf(
            File("../../shared/competitive-golden.json"),
            File("shared/competitive-golden.json"),
            File("../shared/competitive-golden.json")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("No se encontró shared/competitive-golden.json desde ${File(".").absolutePath}")
        return JSONObject(file.readText(Charsets.UTF_8))
    }

    @Test
    fun parityWithSharedGoldenVector() {
        val golden = loadGoldenJson()
        val rng = DeterministicRng(golden.getInt("rngSeed"))
        val bound = golden.getInt("rngBound")
        val expectedSamples = golden.getJSONArray("rngSamples")
        for (i in 0 until expectedSamples.length()) {
            assertEquals("RNG mismatch en índice $i", expectedSamples.getInt(i), rng.nextInt(bound))
        }

        val cfgJson = golden.getJSONObject("config")
        val cfg = CompetitiveConfig(
            seasonId = cfgJson.getString("seasonId"),
            seed = cfgJson.getInt("seed"),
            rulesVersion = cfgJson.getInt("rulesVersion"),
            maxYears = cfgJson.getInt("maxYears"),
            targetProvinces = cfgJson.getInt("targetProvinces"),
            startingGold = cfgJson.getInt("startingGold"),
            startingManpower = cfgJson.getInt("startingManpower")
        )
        assertEquals(golden.getString("configHash"), computeCompetitiveConfigHash(cfg))

        val cmdArr = golden.getJSONArray("commands")
        val commands = (0 until cmdArr.length()).map { i ->
            val obj = cmdArr.getJSONObject(i)
            CompetitiveCommand(
                type = CommandType.valueOf(obj.getString("type")),
                provinceId = obj.optInt("provinceId", -1)
            )
        }

        val replay = replayAndScore(cfg, commands)
        assertTrue("Replay inválido: ${replay.error}", replay.valid)
        val expectedBreakdown = golden.getJSONObject("expectedBreakdown")
        val actual = replay.breakdown!!
        assertEquals(expectedBreakdown.getInt("totalScore"), actual.totalScore)
        assertEquals(expectedBreakdown.getInt("provincePoints"), actual.provincePoints)
        assertEquals(expectedBreakdown.getInt("developmentPoints"), actual.developmentPoints)
        assertEquals(expectedBreakdown.getInt("fortPoints"), actual.fortPoints)
        assertEquals(expectedBreakdown.getInt("prestigePoints"), actual.prestigePoints)
        assertEquals(expectedBreakdown.getInt("stabilityPoints"), actual.stabilityPoints)
        assertEquals(expectedBreakdown.getInt("legacyPoints"), actual.legacyPoints)
        assertEquals(expectedBreakdown.getInt("missionPoints"), actual.missionPoints)
        assertEquals(expectedBreakdown.getInt("goldPoints"), actual.goldPoints)
        assertEquals(expectedBreakdown.getInt("victoryBonus"), actual.victoryBonus)
        assertEquals(expectedBreakdown.getInt("defeatPenalty"), actual.defeatPenalty)
        assertEquals(expectedBreakdown.getInt("provincesOwned"), actual.provincesOwned)
        assertEquals(expectedBreakdown.getInt("yearsPlayed"), actual.yearsPlayed)
        assertEquals(expectedBreakdown.getBoolean("won"), actual.won)

        val expectedSummary = golden.getJSONObject("expectedSummary")
        val summary = replay.stateSummary!!
        assertEquals(expectedSummary.getInt("year"), summary.year)
        assertEquals(expectedSummary.getInt("gold"), summary.gold)
        assertEquals(expectedSummary.getInt("manpower"), summary.manpower)
        assertEquals(expectedSummary.getInt("prestige"), summary.prestige)
        assertEquals(expectedSummary.getInt("stability"), summary.stability)
        assertEquals(expectedSummary.getInt("legacyScore"), summary.legacyScore)
    }

    @Test
    fun rejectsIllegalMovesAndActionOverflow() {
        val engine = CompetitiveEngine(baseConfig)
        assertTrue(engine.executeCommand(CompetitiveCommand(CommandType.IMPROVE, 0)) is CommandResult.Rejected)
        assertTrue(engine.executeCommand(CompetitiveCommand(CommandType.ATTACK, 1)) is CommandResult.Rejected)
        assertTrue(engine.executeCommand(CompetitiveCommand(CommandType.IMPROVE, 5)) is CommandResult.Ok)
        assertTrue(engine.executeCommand(CompetitiveCommand(CommandType.RECRUIT, 4)) is CommandResult.Ok)
        assertTrue(engine.executeCommand(CompetitiveCommand(CommandType.FORTIFY, 6)) is CommandResult.Ok)
        assertTrue(engine.executeCommand(CompetitiveCommand(CommandType.IMPROVE, 6)) is CommandResult.Rejected)
    }

    @Test
    fun scoringIsDeterministicAndFlooredAtZeroOnDefeat() {
        val engine = CompetitiveEngine(baseConfig)
        for (p in engine.provinces) p.owner = 1
        engine.realms[0].gold = 0
        engine.realms[0].prestige = 0
        engine.realms[0].stability = 0
        val breakdown = engine.calculateScore()
        assertEquals(-300, breakdown.defeatPenalty)
        assertEquals(0, breakdown.totalScore)
        assertFalse(breakdown.won)
    }

    @Test
    fun replayDetectsTamperedCommandAtExactIndex() {
        val replay = replayAndScore(
            baseConfig,
            listOf(
                CompetitiveCommand(CommandType.IMPROVE, 5),
                CompetitiveCommand(CommandType.ATTACK, 1)
            )
        )
        assertFalse(replay.valid)
        assertEquals(1, replay.failedAtIndex)
    }
}
