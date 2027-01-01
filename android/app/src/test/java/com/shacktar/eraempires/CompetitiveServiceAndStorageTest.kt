package com.shacktar.eraempires

import com.shacktar.eraempires.competitive.BackendConnectionMode
import com.shacktar.eraempires.competitive.CommandType
import com.shacktar.eraempires.competitive.CompetitiveCommand
import com.shacktar.eraempires.competitive.CompetitiveErrorCode
import com.shacktar.eraempires.competitive.CompetitiveStorage
import com.shacktar.eraempires.competitive.HttpCompetitiveService
import com.shacktar.eraempires.competitive.HttpResponse
import com.shacktar.eraempires.competitive.HttpTransport
import com.shacktar.eraempires.competitive.KeyValueStore
import com.shacktar.eraempires.competitive.LocalSandboxCompetitiveService
import com.shacktar.eraempires.competitive.PendingSubmission
import com.shacktar.eraempires.competitive.ServerUrlValidator
import com.shacktar.eraempires.competitive.ServiceResult
import com.shacktar.eraempires.competitive.StoredIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

private class InMemoryStore : KeyValueStore {
    val strings = mutableMapOf<String, String>()
    val bools = mutableMapOf<String, Boolean>()

    override fun getString(key: String, defaultValue: String?): String? = strings[key] ?: defaultValue
    override fun putString(key: String, value: String?) {
        if (value == null) strings.remove(key) else strings[key] = value
    }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = bools[key] ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) {
        bools[key] = value
    }
    override fun remove(key: String) {
        strings.remove(key)
        bools.remove(key)
    }
}

private class FakeTransport(private val handler: () -> HttpResponse) : HttpTransport {
    override fun request(method: String, url: String, headers: Map<String, String>, body: String?): HttpResponse =
        handler()
}

class CompetitiveServiceAndStorageTest {
    @Test
    fun urlValidatorRequiresHttpsExceptLoopback() {
        assertTrue(ServerUrlValidator.isAllowedUrl("https://api.example.com"))
        assertTrue(ServerUrlValidator.isAllowedUrl("http://10.0.2.2:8080"))
        assertTrue(ServerUrlValidator.isAllowedUrl("http://localhost:8080"))
        assertTrue(ServerUrlValidator.isAllowedUrl("http://127.0.0.1:8080"))
        assertFalse(ServerUrlValidator.isAllowedUrl("http://api.example.com"))
        assertFalse(ServerUrlValidator.isAllowedUrl(""))
        assertFalse(ServerUrlValidator.isAllowedUrl("ftp://api.example.com"))
    }

    @Test
    fun httpServiceMapsNetworkTimeoutInvalidVersionRateLimitAndInvalidJson() {
        val netErr = HttpCompetitiveService(
            "https://api.example.com",
            FakeTransport { throw IOException("offline") }
        ).fetchActiveSeason()
        assertEquals(CompetitiveErrorCode.NETWORK_ERROR, (netErr as ServiceResult.Failure).error.code)
        assertTrue(netErr.error.retryable)

        val timeoutErr = HttpCompetitiveService(
            "https://api.example.com",
            FakeTransport { throw SocketTimeoutException("timeout") }
        ).fetchActiveSeason()
        assertEquals(CompetitiveErrorCode.TIMEOUT, (timeoutErr as ServiceResult.Failure).error.code)
        assertTrue(timeoutErr.error.retryable)

        val versionErr = HttpCompetitiveService(
            "https://api.example.com",
            FakeTransport { HttpResponse(200, """{"protocolVersion":99,"season":{}}""") }
        ).fetchActiveSeason()
        assertEquals(CompetitiveErrorCode.INCOMPATIBLE_VERSION, (versionErr as ServiceResult.Failure).error.code)
        assertFalse(versionErr.error.retryable)

        val rateErr = HttpCompetitiveService(
            "https://api.example.com",
            FakeTransport {
                HttpResponse(429, """{"code":"RATE_LIMITED","message":"Espera"}""", mapOf("retry-after" to "12"))
            }
        ).fetchLeaderboard("2026-S1", 1, 10)
        assertEquals(CompetitiveErrorCode.RATE_LIMITED, (rateErr as ServiceResult.Failure).error.code)
        assertEquals(12, rateErr.error.retryAfterSec)
        assertTrue(rateErr.error.retryable)

        val invalidJson = HttpCompetitiveService(
            "https://api.example.com",
            FakeTransport { HttpResponse(200, "{roto") }
        ).fetchLeaderboard("2026-S1", 1, 10)
        assertEquals(CompetitiveErrorCode.INVALID_RESPONSE, (invalidJson as ServiceResult.Failure).error.code)
    }

    @Test
    fun localSandboxIsClearlyMarkedAndSupportsIdempotentReplay() {
        val sandbox = LocalSandboxCompetitiveService()
        assertEquals(BackendConnectionMode.LOCAL_SANDBOX, sandbox.mode)

        val season = (sandbox.fetchActiveSeason() as ServiceResult.Success).value
        val reg = (sandbox.registerPlayer("Probador") as ServiceResult.Success).value
        val commands = listOf(
            CompetitiveCommand(CommandType.IMPROVE, 5),
            CompetitiveCommand(CommandType.END_YEAR, -1)
        )

        val first = (sandbox.submitRun(reg.token, season.config.seasonId, 1, "idemp-key-0001", commands) as ServiceResult.Success).value
        assertFalse(first.duplicate)
        assertEquals(1, first.rank)

        val retry = (sandbox.submitRun(reg.token, season.config.seasonId, 1, "idemp-key-0001", commands) as ServiceResult.Success).value
        assertTrue(retry.duplicate)
        assertEquals(first.score, retry.score)

        val dup = sandbox.submitRun(reg.token, season.config.seasonId, 1, "idemp-key-0002", commands)
        assertEquals(CompetitiveErrorCode.DUPLICATE_SUBMISSION, (dup as ServiceResult.Failure).error.code)

        val lb = (sandbox.fetchLeaderboard(season.config.seasonId, 1, 10) as ServiceResult.Success).value
        assertEquals(1, lb.total)
        assertTrue(lb.seasonName.contains("SIN SERVIDOR REAL"))
    }

    @Test
    fun storageIsolatesCompetitiveStateAndRedactsTokens() {
        val store = InMemoryStore()
        // Simula una partida guardada de la campaña offline intacta.
        store.putString("campaign", """{"year":1450,"selected":5}""")

        val storage = CompetitiveStorage(store)
        val identity = StoredIdentity("p-1", "Valdoria", "secret-token-value")
        assertFalse(identity.toString().contains("secret-token-value"))
        storage.saveIdentity("sandbox", identity)
        assertEquals(identity, storage.getIdentity("sandbox"))

        val pending = PendingSubmission(
            seasonId = "2026-S1",
            rulesVersion = 1,
            idempotencyKey = "pending-key-0001",
            commands = listOf(CompetitiveCommand(CommandType.IMPROVE, 5))
        )
        storage.savePendingSubmission(pending)
        assertEquals(pending, storage.loadPendingSubmission())

        storage.clearPendingSubmission()
        assertNull(storage.loadPendingSubmission())

        // La clave offline jamás se toca ni modifica.
        assertEquals("""{"year":1450,"selected":5}""", store.getString("campaign"))
    }
}
