package com.shacktar.eraempires.competitive

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.UUID

interface CompetitiveService {
    val mode: BackendConnectionMode
    val endpointLabel: String
    fun fetchActiveSeason(): ServiceResult<SeasonInfo>
    fun registerPlayer(alias: String): ServiceResult<PlayerRegistration>
    fun submitRun(
        token: String,
        seasonId: String,
        rulesVersion: Int,
        idempotencyKey: String,
        commands: List<CompetitiveCommand>
    ): ServiceResult<SubmissionResult>
    fun fetchLeaderboard(seasonId: String, page: Int, pageSize: Int): ServiceResult<LeaderboardPage>
}

data class HttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap()
)

interface HttpTransport {
    @Throws(IOException::class)
    fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): HttpResponse
}

class UrlConnectionHttpTransport(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 8_000
) : HttpTransport {
    override fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?
    ): HttpResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            useCaches = false
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val responseHeaders = mutableMapOf<String, String>()
            conn.headerFields?.forEach { (k, v) ->
                if (k != null && !v.isNullOrEmpty()) responseHeaders[k.lowercase()] = v.first()
            }
            return HttpResponse(code, text, responseHeaders)
        } finally {
            conn.disconnect()
        }
    }
}

object ServerUrlValidator {
    fun isAllowedUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val u = URL(trimmed)
            val protocol = u.protocol.lowercase()
            val host = u.host.lowercase()
            when {
                host.isBlank() -> false
                protocol == "https" -> true
                protocol == "http" && (host == "10.0.2.2" || host == "localhost" || host == "127.0.0.1") -> true
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }
}

object CompetitiveJsonParser {
    private fun checkProtocol(obj: JSONObject): CompetitiveError? {
        if (!obj.has("protocolVersion")) return null
        val version = obj.optInt("protocolVersion", -1)
        if (version != COMPETITIVE_PROTOCOL_VERSION) {
            return CompetitiveError(
                CompetitiveErrorCode.INCOMPATIBLE_VERSION,
                "Versión de servidor incompatible ($version). Actualiza la app.",
                retryable = false
            )
        }
        return null
    }

    fun parseScoreBreakdown(obj: JSONObject): ScoreBreakdown = ScoreBreakdown(
        rulesVersion = obj.optInt("rulesVersion", COMPETITIVE_RULES_VERSION),
        totalScore = obj.getInt("totalScore"),
        provincePoints = obj.optInt("provincePoints", 0),
        developmentPoints = obj.optInt("developmentPoints", 0),
        fortPoints = obj.optInt("fortPoints", 0),
        prestigePoints = obj.optInt("prestigePoints", 0),
        stabilityPoints = obj.optInt("stabilityPoints", 0),
        legacyPoints = obj.optInt("legacyPoints", 0),
        missionPoints = obj.optInt("missionPoints", 0),
        goldPoints = obj.optInt("goldPoints", 0),
        victoryBonus = obj.optInt("victoryBonus", 0),
        defeatPenalty = obj.optInt("defeatPenalty", 0),
        provincesOwned = obj.optInt("provincesOwned", 0),
        yearsPlayed = obj.optInt("yearsPlayed", 0),
        won = obj.optBoolean("won", false),
        over = obj.optBoolean("over", false)
    )

    fun parseActiveSeason(json: String): ServiceResult<SeasonInfo> {
        return try {
        val root = JSONObject(json)
        checkProtocol(root)?.let { return ServiceResult.Failure(it) }
        val s = root.getJSONObject("season")
        val config = CompetitiveConfig(
            seasonId = s.getString("seasonId"),
            seed = s.getInt("seed"),
            rulesVersion = s.optInt("rulesVersion", COMPETITIVE_RULES_VERSION),
            maxYears = s.optInt("maxYears", 15).coerceIn(1, 100),
            targetProvinces = s.optInt("targetProvinces", 11).coerceIn(1, 16),
            startingGold = s.optInt("startingGold", 125).coerceAtLeast(0),
            startingManpower = s.optInt("startingManpower", 85).coerceAtLeast(0)
        )
        if (config.rulesVersion != COMPETITIVE_RULES_VERSION) {
            return ServiceResult.Failure(
                CompetitiveError(
                    CompetitiveErrorCode.INCOMPATIBLE_VERSION,
                    "Reglas de temporada incompatibles (${config.rulesVersion}).",
                    retryable = false
                )
            )
        }
        ServiceResult.Success(
            SeasonInfo(
                config = config,
                name = s.getString("name"),
                configHash = s.optString("configHash"),
                startsAt = s.optLong("startsAt", 0L),
                endsAt = s.optLong("endsAt", 0L),
                active = s.optBoolean("active", false),
                serverTime = root.optLong("serverTime", 0L)
            )
        )
    } catch (_: Exception) {
        ServiceResult.Failure(
            CompetitiveError(CompetitiveErrorCode.INVALID_RESPONSE, "Respuesta de temporada inválida.", retryable = true)
        )
        }
    }

    fun parseRegistration(json: String): ServiceResult<PlayerRegistration> = try {
        val root = JSONObject(json)
        checkProtocol(root)?.let { return ServiceResult.Failure(it) }
        val playerId = root.getString("playerId")
        val token = root.getString("token")
        if (playerId.isBlank() || token.isBlank()) throw IllegalArgumentException("Campos vacíos")
        ServiceResult.Success(
            PlayerRegistration(
                playerId = playerId,
                alias = root.optString("alias", "Soberano"),
                token = token,
                serverTime = root.optLong("serverTime", 0L)
            )
        )
    } catch (_: Exception) {
        ServiceResult.Failure(
            CompetitiveError(CompetitiveErrorCode.INVALID_RESPONSE, "Respuesta de registro inválida.", retryable = true)
        )
    }

    fun parseSubmission(json: String): ServiceResult<SubmissionResult> = try {
        val root = JSONObject(json)
        checkProtocol(root)?.let { return ServiceResult.Failure(it) }
        val breakdown = parseScoreBreakdown(root.getJSONObject("breakdown"))
        val rank = if (root.isNull("rank")) null else root.optInt("rank", -1).takeIf { it > 0 }
        ServiceResult.Success(
            SubmissionResult(
                submissionId = root.getString("submissionId"),
                seasonId = root.getString("seasonId"),
                playerId = root.getString("playerId"),
                alias = root.optString("alias", "Soberano"),
                score = root.getInt("score"),
                rank = rank,
                duplicate = root.optBoolean("duplicate", false),
                status = root.optString("status", "VERIFIED"),
                breakdown = breakdown,
                serverTime = root.optLong("serverTime", 0L)
            )
        )
    } catch (_: Exception) {
        ServiceResult.Failure(
            CompetitiveError(CompetitiveErrorCode.INVALID_RESPONSE, "Respuesta de envío inválida.", retryable = true)
        )
    }

    fun parseLeaderboard(json: String): ServiceResult<LeaderboardPage> = try {
        val root = JSONObject(json)
        checkProtocol(root)?.let { return ServiceResult.Failure(it) }
        val arr = root.getJSONArray("entries")
        val entries = mutableListOf<LeaderboardEntry>()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            entries += LeaderboardEntry(
                rank = e.getInt("rank"),
                playerId = e.getString("playerId"),
                alias = e.optString("alias", "Soberano"),
                score = e.getInt("score"),
                yearsPlayed = e.optInt("yearsPlayed", 0),
                provincesOwned = e.optInt("provincesOwned", 0),
                won = e.optBoolean("won", false),
                receivedAt = e.optLong("receivedAt", 0L)
            )
        }
        ServiceResult.Success(
            LeaderboardPage(
                seasonId = root.getString("seasonId"),
                seasonName = root.optString("seasonName", ""),
                rulesVersion = root.optInt("rulesVersion", COMPETITIVE_RULES_VERSION),
                entries = entries,
                page = root.optInt("page", 1).coerceAtLeast(1),
                pageSize = root.optInt("pageSize", 20).coerceIn(1, 50),
                total = root.optInt("total", entries.size).coerceAtLeast(0),
                totalPages = root.optInt("totalPages", 1).coerceAtLeast(1),
                serverTime = root.optLong("serverTime", 0L)
            )
        )
    } catch (_: Exception) {
        ServiceResult.Failure(
            CompetitiveError(CompetitiveErrorCode.INVALID_RESPONSE, "Respuesta de clasificación inválida.", retryable = true)
        )
    }

    fun mapHttpError(response: HttpResponse): CompetitiveError {
        val json = try {
            JSONObject(response.body)
        } catch (_: Exception) {
            null
        }
        val serverMsg = json?.optString("message")?.takeIf { it.isNotBlank() }
        val serverCode = json?.optString("code").orEmpty()
        val retryAfter = response.headers["retry-after"]?.toIntOrNull()
        return when (response.statusCode) {
            401, 403 -> CompetitiveError(CompetitiveErrorCode.UNAUTHORIZED, serverMsg ?: "No autorizado.", retryable = false)
            404 -> CompetitiveError(CompetitiveErrorCode.NOT_FOUND, serverMsg ?: "Recurso no encontrado.", retryable = false)
            409 -> if (serverCode == "SEASON_CLOSED") {
                CompetitiveError(CompetitiveErrorCode.SEASON_CLOSED, serverMsg ?: "Temporada cerrada.", retryable = false)
            } else {
                CompetitiveError(CompetitiveErrorCode.DUPLICATE_SUBMISSION, serverMsg ?: "Envío duplicado.", retryable = false)
            }
            422, 400, 413 -> CompetitiveError(CompetitiveErrorCode.INVALID_SUBMISSION, serverMsg ?: "Envío inválido.", retryable = false)
            426 -> CompetitiveError(CompetitiveErrorCode.INCOMPATIBLE_VERSION, serverMsg ?: "Versión incompatible.", retryable = false)
            429 -> CompetitiveError(CompetitiveErrorCode.RATE_LIMITED, serverMsg ?: "Demasiadas solicitudes.", retryable = true, retryAfterSec = retryAfter)
            in 500..599 -> CompetitiveError(CompetitiveErrorCode.SERVER_ERROR, serverMsg ?: "Error del servidor (${response.statusCode}).", retryable = true)
            else -> CompetitiveError(CompetitiveErrorCode.INVALID_RESPONSE, serverMsg ?: "Respuesta inesperada (${response.statusCode}).", retryable = true)
        }
    }
}

class HttpCompetitiveService(
    rawBaseUrl: String,
    private val transport: HttpTransport = UrlConnectionHttpTransport()
) : CompetitiveService {
    private val baseUrl = rawBaseUrl.trim().trimEnd('/')
    override val mode: BackendConnectionMode = BackendConnectionMode.REAL_REMOTE
    override val endpointLabel: String = baseUrl

    private fun execute(
        method: String,
        path: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): ServiceResult<HttpResponse> {
        if (!ServerUrlValidator.isAllowedUrl(baseUrl)) {
            return ServiceResult.Failure(
                CompetitiveError(
                    CompetitiveErrorCode.NO_CONFIGURATION,
                    "URL inválida. Usa HTTPS (o HTTP solo para 10.0.2.2 / localhost / 127.0.0.1).",
                    retryable = false
                )
            )
        }
        return try {
            val allHeaders = headers + ("X-Protocol-Version" to COMPETITIVE_PROTOCOL_VERSION.toString())
            val res = transport.request(method, "$baseUrl$path", allHeaders, body)
            if (res.statusCode in 200..299) {
                ServiceResult.Success(res)
            } else {
                ServiceResult.Failure(CompetitiveJsonParser.mapHttpError(res))
            }
        } catch (_: SocketTimeoutException) {
            ServiceResult.Failure(
                CompetitiveError(CompetitiveErrorCode.TIMEOUT, "Tiempo de espera agotado al conectar con el servidor.", retryable = true)
            )
        } catch (_: IOException) {
            ServiceResult.Failure(
                CompetitiveError(CompetitiveErrorCode.NETWORK_ERROR, "Sin conexión con el servidor competitivo.", retryable = true)
            )
        }
    }

    override fun fetchActiveSeason(): ServiceResult<SeasonInfo> =
        when (val res = execute("GET", "/v1/seasons/active")) {
            is ServiceResult.Success -> CompetitiveJsonParser.parseActiveSeason(res.value.body)
            is ServiceResult.Failure -> res
        }

    override fun registerPlayer(alias: String): ServiceResult<PlayerRegistration> {
        val body = JSONObject()
            .put("alias", alias)
            .put("protocolVersion", COMPETITIVE_PROTOCOL_VERSION)
            .toString()
        return when (val res = execute("POST", "/v1/players/register", body = body)) {
            is ServiceResult.Success -> CompetitiveJsonParser.parseRegistration(res.value.body)
            is ServiceResult.Failure -> res
        }
    }

    override fun submitRun(
        token: String,
        seasonId: String,
        rulesVersion: Int,
        idempotencyKey: String,
        commands: List<CompetitiveCommand>
    ): ServiceResult<SubmissionResult> {
        val arr = JSONArray()
        for (cmd in commands) {
            arr.put(JSONObject().put("type", cmd.type.name).put("provinceId", cmd.normalizedProvinceId()))
        }
        val body = JSONObject()
            .put("protocolVersion", COMPETITIVE_PROTOCOL_VERSION)
            .put("rulesVersion", rulesVersion)
            .put("idempotencyKey", idempotencyKey)
            .put("commands", arr)
            .toString()
        val encodedSeason = URLEncoder.encode(seasonId, "UTF-8")
        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "Idempotency-Key" to idempotencyKey
        )
        return when (val res = execute("POST", "/v1/seasons/$encodedSeason/submissions", headers, body)) {
            is ServiceResult.Success -> CompetitiveJsonParser.parseSubmission(res.value.body)
            is ServiceResult.Failure -> res
        }
    }

    override fun fetchLeaderboard(seasonId: String, page: Int, pageSize: Int): ServiceResult<LeaderboardPage> {
        val encodedSeason = URLEncoder.encode(seasonId, "UTF-8")
        val path = "/v1/seasons/$encodedSeason/leaderboard?page=${page.coerceAtLeast(1)}&pageSize=${pageSize.coerceIn(1, 50)}"
        return when (val res = execute("GET", path)) {
            is ServiceResult.Success -> CompetitiveJsonParser.parseLeaderboard(res.value.body)
            is ServiceResult.Failure -> res
        }
    }
}

/**
 * Doble local explícitamente etiquetado para pruebas sin servidor desplegado.
 * NO representa clasificación mundial real.
 */
class LocalSandboxCompetitiveService(
    private val nowFn: () -> Long = { System.currentTimeMillis() }
) : CompetitiveService {
    override val mode: BackendConnectionMode = BackendConnectionMode.LOCAL_SANDBOX
    override val endpointLabel: String = "Entorno local de prueba (sin servidor real)"

    private val seasonConfig = CompetitiveConfig(
        seasonId = "SANDBOX-LOCAL",
        seed = 14440101,
        rulesVersion = COMPETITIVE_RULES_VERSION,
        maxYears = 15,
        targetProvinces = 11,
        startingGold = 125,
        startingManpower = 85
    )

    private data class SandboxSubmission(
        val id: String,
        val playerId: String,
        val alias: String,
        val idempotencyKey: String,
        val commandHash: String,
        val breakdown: ScoreBreakdown,
        val receivedAt: Long
    )

    private val playersByToken = mutableMapOf<String, Pair<String, String>>()
    private val submissions = mutableListOf<SandboxSubmission>()
    private val random = SecureRandom()

    override fun fetchActiveSeason(): ServiceResult<SeasonInfo> {
        val now = nowFn()
        return ServiceResult.Success(
            SeasonInfo(
                config = seasonConfig,
                name = "Prueba local · Alba de las Coronas",
                configHash = computeCompetitiveConfigHash(seasonConfig),
                startsAt = now - 60_000L,
                endsAt = now + 30L * 24 * 60 * 60 * 1000,
                active = true,
                serverTime = now
            )
        )
    }

    override fun registerPlayer(alias: String): ServiceResult<PlayerRegistration> {
        val safeAlias = alias.replace(Regex("[\\u0000-\\u001F\\u007F<>]"), "").trim().take(20)
            .ifBlank { "Soberano" }
        val playerId = UUID.randomUUID().toString()
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        playersByToken[token] = playerId to safeAlias
        return ServiceResult.Success(PlayerRegistration(playerId, safeAlias, token, nowFn()))
    }

    override fun submitRun(
        token: String,
        seasonId: String,
        rulesVersion: Int,
        idempotencyKey: String,
        commands: List<CompetitiveCommand>
    ): ServiceResult<SubmissionResult> {
        val player = playersByToken[token]
            ?: return ServiceResult.Failure(CompetitiveError(CompetitiveErrorCode.UNAUTHORIZED, "Token local inválido."))
        if (seasonId != seasonConfig.seasonId) {
            return ServiceResult.Failure(CompetitiveError(CompetitiveErrorCode.NOT_FOUND, "Temporada de prueba no encontrada."))
        }
        if (rulesVersion != COMPETITIVE_RULES_VERSION) {
            return ServiceResult.Failure(CompetitiveError(CompetitiveErrorCode.INCOMPATIBLE_VERSION, "Reglas incompatibles."))
        }
        val existing = submissions.firstOrNull { it.idempotencyKey == idempotencyKey }
        if (existing != null) {
            val rank = computeRank(existing.playerId)
            return ServiceResult.Success(
                SubmissionResult(
                    existing.id, seasonId, existing.playerId, existing.alias,
                    existing.breakdown.totalScore, rank, true, "VERIFIED_LOCAL_SANDBOX",
                    existing.breakdown, nowFn()
                )
            )
        }
        if (commands.isEmpty()) {
            return ServiceResult.Failure(CompetitiveError(CompetitiveErrorCode.INVALID_SUBMISSION, "Envía al menos un comando."))
        }
        val hash = computeCompetitiveCommandHash(commands)
        if (submissions.any { it.playerId == player.first && it.commandHash == hash }) {
            return ServiceResult.Failure(CompetitiveError(CompetitiveErrorCode.DUPLICATE_SUBMISSION, "Ya enviaste esa partida en la prueba local."))
        }
        val replay = replayAndScore(seasonConfig, commands)
        if (!replay.valid || replay.breakdown == null) {
            return ServiceResult.Failure(
                CompetitiveError(
                    CompetitiveErrorCode.INVALID_SUBMISSION,
                    "Partida inválida en comando #${replay.failedAtIndex}: ${replay.error}"
                )
            )
        }
        val sub = SandboxSubmission(
            id = UUID.randomUUID().toString(),
            playerId = player.first,
            alias = player.second,
            idempotencyKey = idempotencyKey,
            commandHash = hash,
            breakdown = replay.breakdown,
            receivedAt = nowFn()
        )
        submissions += sub
        return ServiceResult.Success(
            SubmissionResult(
                sub.id, seasonId, sub.playerId, sub.alias,
                sub.breakdown.totalScore, computeRank(sub.playerId), false, "VERIFIED_LOCAL_SANDBOX",
                sub.breakdown, nowFn()
            )
        )
    }

    private fun bestEntries(): List<SandboxSubmission> =
        submissions
            .groupBy { it.playerId }
            .values
            .map { group ->
                group.sortedWith(
                    compareByDescending<SandboxSubmission> { it.breakdown.totalScore }
                        .thenBy { it.breakdown.yearsPlayed }
                        .thenBy { it.receivedAt }
                ).first()
            }
            .sortedWith(
                compareByDescending<SandboxSubmission> { it.breakdown.totalScore }
                    .thenBy { it.breakdown.yearsPlayed }
                    .thenBy { it.receivedAt }
            )

    private fun computeRank(playerId: String): Int? {
        val idx = bestEntries().indexOfFirst { it.playerId == playerId }
        return if (idx >= 0) idx + 1 else null
    }

    override fun fetchLeaderboard(seasonId: String, page: Int, pageSize: Int): ServiceResult<LeaderboardPage> {
        val ranked = bestEntries()
        val total = ranked.size
        val safeSize = pageSize.coerceIn(1, 50)
        val totalPages = ((total + safeSize - 1) / safeSize).coerceAtLeast(1)
        val safePage = page.coerceIn(1, totalPages)
        val from = (safePage - 1) * safeSize
        val to = (from + safeSize).coerceAtMost(total)
        val entries = if (from >= to) emptyList() else ranked.subList(from, to).mapIndexed { i, sub ->
            LeaderboardEntry(
                rank = from + i + 1,
                playerId = sub.playerId,
                alias = sub.alias,
                score = sub.breakdown.totalScore,
                yearsPlayed = sub.breakdown.yearsPlayed,
                provincesOwned = sub.breakdown.provincesOwned,
                won = sub.breakdown.won,
                receivedAt = sub.receivedAt
            )
        }
        return ServiceResult.Success(
            LeaderboardPage(
                seasonId = seasonConfig.seasonId,
                seasonName = "Prueba local · SIN SERVIDOR REAL",
                rulesVersion = COMPETITIVE_RULES_VERSION,
                entries = entries,
                page = safePage,
                pageSize = safeSize,
                total = total,
                totalPages = totalPages,
                serverTime = nowFn()
            )
        )
    }
}
