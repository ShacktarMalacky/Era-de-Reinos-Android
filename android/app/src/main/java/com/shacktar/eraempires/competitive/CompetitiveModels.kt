package com.shacktar.eraempires.competitive

const val COMPETITIVE_PROTOCOL_VERSION = 1
const val COMPETITIVE_RULES_VERSION = 1
const val COMPETITIVE_PLAYER_ID = 0
const val COMPETITIVE_START_YEAR = 1444
const val COMPETITIVE_ACTIONS_PER_YEAR = 3

/**
 * PRNG determinista de 32 bits (xorshift32), idéntico bit a bit
 * a DeterministicRng en server/src/engine.js.
 */
class DeterministicRng(seed: Int) {
    private var state: Int = if (seed == 0) 0x6D2B79F5 else seed

    private fun nextRaw(): Long {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        state = x
        return x.toLong() and 0xFFFFFFFFL
    }

    fun nextInt(bound: Int): Int {
        require(bound > 0) { "bound debe ser > 0, recibido $bound" }
        return (nextRaw() % bound.toLong()).toInt()
    }

    fun nextInt(from: Int, until: Int): Int {
        require(until > from) { "rango inválido [$from, $until)" }
        return from + nextInt(until - from)
    }
}

enum class CommandType {
    IMPROVE,
    RECRUIT,
    FORTIFY,
    DIPLOMACY,
    DECLARE_WAR,
    MAKE_PEACE,
    ATTACK,
    END_YEAR;

    companion object {
        fun fromWire(value: String): CommandType? = entries.firstOrNull { it.name == value }
    }
}

data class CompetitiveCommand(
    val type: CommandType,
    val provinceId: Int = -1
) {
    fun normalizedProvinceId(): Int = if (type == CommandType.END_YEAR) -1 else provinceId
}

data class CompetitiveConfig(
    val seasonId: String,
    val seed: Int,
    val rulesVersion: Int = COMPETITIVE_RULES_VERSION,
    val maxYears: Int = 15,
    val targetProvinces: Int = 11,
    val startingGold: Int = 125,
    val startingManpower: Int = 85
)

data class SeasonInfo(
    val config: CompetitiveConfig,
    val name: String,
    val configHash: String,
    val startsAt: Long,
    val endsAt: Long,
    val active: Boolean,
    val serverTime: Long
)

data class ScoreBreakdown(
    val rulesVersion: Int,
    val totalScore: Int,
    val provincePoints: Int,
    val developmentPoints: Int,
    val fortPoints: Int,
    val prestigePoints: Int,
    val stabilityPoints: Int,
    val legacyPoints: Int,
    val missionPoints: Int,
    val goldPoints: Int,
    val victoryBonus: Int,
    val defeatPenalty: Int,
    val provincesOwned: Int,
    val yearsPlayed: Int,
    val won: Boolean,
    val over: Boolean
)

data class StateSummary(
    val year: Int,
    val yearsPlayed: Int,
    val over: Boolean,
    val won: Boolean,
    val ownedProvinces: Int,
    val gold: Int,
    val manpower: Int,
    val prestige: Int,
    val stability: Int,
    val legacyScore: Int,
    val completedMissions: Int
)

sealed class CommandResult {
    data object Ok : CommandResult()
    data class Rejected(val message: String) : CommandResult()
}

data class ReplayResult(
    val valid: Boolean,
    val failedAtIndex: Int? = null,
    val error: String? = null,
    val breakdown: ScoreBreakdown? = null,
    val stateSummary: StateSummary? = null
)

data class PlayerRegistration(
    val playerId: String,
    val alias: String,
    val token: String,
    val serverTime: Long
) {
    // Nunca exponer el token en logs o depuración accidental.
    override fun toString(): String = "PlayerRegistration(playerId=$playerId, alias=$alias, token=***)"
}

data class SubmissionResult(
    val submissionId: String,
    val seasonId: String,
    val playerId: String,
    val alias: String,
    val score: Int,
    val rank: Int?,
    val duplicate: Boolean,
    val status: String,
    val breakdown: ScoreBreakdown,
    val serverTime: Long
)

data class LeaderboardEntry(
    val rank: Int,
    val playerId: String,
    val alias: String,
    val score: Int,
    val yearsPlayed: Int,
    val provincesOwned: Int,
    val won: Boolean,
    val receivedAt: Long
)

data class LeaderboardPage(
    val seasonId: String,
    val seasonName: String,
    val rulesVersion: Int,
    val entries: List<LeaderboardEntry>,
    val page: Int,
    val pageSize: Int,
    val total: Int,
    val totalPages: Int,
    val serverTime: Long
)

enum class BackendConnectionMode {
    UNCONFIGURED,
    REAL_REMOTE,
    LOCAL_SANDBOX
}

enum class CompetitiveErrorCode {
    NO_CONFIGURATION,
    NETWORK_ERROR,
    TIMEOUT,
    INCOMPATIBLE_VERSION,
    UNAUTHORIZED,
    RATE_LIMITED,
    DUPLICATE_SUBMISSION,
    SEASON_CLOSED,
    INVALID_SUBMISSION,
    INVALID_RESPONSE,
    NOT_FOUND,
    SERVER_ERROR
}

data class CompetitiveError(
    val code: CompetitiveErrorCode,
    val message: String,
    val retryable: Boolean = false,
    val retryAfterSec: Int? = null
)

sealed class ServiceResult<out T> {
    data class Success<T>(val value: T) : ServiceResult<T>()
    data class Failure(val error: CompetitiveError) : ServiceResult<Nothing>()
}

interface KeyValueStore {
    fun getString(key: String, defaultValue: String? = null): String?
    fun putString(key: String, value: String?)
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun remove(key: String)
}
