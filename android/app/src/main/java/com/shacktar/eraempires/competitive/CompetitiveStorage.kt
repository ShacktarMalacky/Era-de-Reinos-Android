package com.shacktar.eraempires.competitive

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class SharedPreferencesStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String, defaultValue: String?): String? =
        prefs.getString(key, defaultValue)

    override fun putString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

data class PendingSubmission(
    val seasonId: String,
    val rulesVersion: Int,
    val idempotencyKey: String,
    val commands: List<CompetitiveCommand>
)

data class StoredIdentity(
    val playerId: String,
    val alias: String,
    val token: String
) {
    override fun toString(): String = "StoredIdentity(playerId=$playerId, alias=$alias, token=***)"
}

/**
 * Almacenamiento aislado para el modo competitivo.
 * Nunca lee, modifica ni borra las partidas de la campaña offline ("campaign").
 */
class CompetitiveStorage(private val store: KeyValueStore) {
    fun getIdentity(scope: String): StoredIdentity? {
        val raw = store.getString("identity_$scope") ?: return null
        return try {
            val obj = JSONObject(raw)
            val id = obj.optString("playerId")
            val token = obj.optString("token")
            val alias = obj.optString("alias", "Soberano")
            if (id.isBlank() || token.isBlank()) null else StoredIdentity(id, alias, token)
        } catch (_: Exception) {
            null
        }
    }

    fun saveIdentity(scope: String, identity: StoredIdentity) {
        val obj = JSONObject()
            .put("playerId", identity.playerId)
            .put("alias", identity.alias)
            .put("token", identity.token)
        store.putString("identity_$scope", obj.toString())
    }

    fun getPreferredAlias(): String =
        store.getString("preferred_alias", "Valdoria") ?: "Valdoria"

    fun savePreferredAlias(alias: String) {
        val sanitized = alias.replace(Regex("[\\u0000-\\u001F\\u007F<>]"), "").trim().take(20)
        store.putString("preferred_alias", if (sanitized.length >= 2) sanitized else "Soberano")
    }

    fun getCustomServerUrl(): String =
        store.getString("custom_server_url", "")?.trim().orEmpty()

    fun saveCustomServerUrl(url: String) {
        store.putString("custom_server_url", url.trim().trimEnd('/'))
    }

    fun isLocalSandboxSelected(): Boolean = store.getBoolean("use_local_sandbox", false)

    fun setLocalSandboxSelected(enabled: Boolean) {
        store.putBoolean("use_local_sandbox", enabled)
    }

    fun saveDraft(seasonId: String, commands: List<CompetitiveCommand>) {
        val obj = JSONObject()
            .put("seasonId", seasonId)
            .put("commands", encodeCommands(commands))
        store.putString("draft_run", obj.toString())
    }

    fun loadDraft(seasonId: String): List<CompetitiveCommand> {
        val raw = store.getString("draft_run") ?: return emptyList()
        return try {
            val obj = JSONObject(raw)
            if (obj.optString("seasonId") != seasonId) return emptyList()
            decodeCommands(obj.optJSONArray("commands"))
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearDraft() {
        store.remove("draft_run")
    }

    fun savePendingSubmission(pending: PendingSubmission) {
        val obj = JSONObject()
            .put("seasonId", pending.seasonId)
            .put("rulesVersion", pending.rulesVersion)
            .put("idempotencyKey", pending.idempotencyKey)
            .put("commands", encodeCommands(pending.commands))
        store.putString("pending_submission", obj.toString())
    }

    fun loadPendingSubmission(): PendingSubmission? {
        val raw = store.getString("pending_submission") ?: return null
        return try {
            val obj = JSONObject(raw)
            val seasonId = obj.optString("seasonId")
            val idempotencyKey = obj.optString("idempotencyKey")
            val rulesVersion = obj.optInt("rulesVersion", COMPETITIVE_RULES_VERSION)
            val commands = decodeCommands(obj.optJSONArray("commands"))
            if (seasonId.isBlank() || idempotencyKey.isBlank() || commands.isEmpty()) null
            else PendingSubmission(seasonId, rulesVersion, idempotencyKey, commands)
        } catch (_: Exception) {
            null
        }
    }

    fun clearPendingSubmission() {
        store.remove("pending_submission")
    }

    fun encodeCommands(commands: List<CompetitiveCommand>): JSONArray {
        val arr = JSONArray()
        for (cmd in commands) {
            arr.put(JSONObject().put("type", cmd.type.name).put("provinceId", cmd.normalizedProvinceId()))
        }
        return arr
    }

    fun decodeCommands(arr: JSONArray?): List<CompetitiveCommand> {
        if (arr == null) return emptyList()
        val result = mutableListOf<CompetitiveCommand>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: return emptyList()
            val type = CommandType.fromWire(item.optString("type")) ?: return emptyList()
            val pid = item.optInt("provinceId", -1)
            result += CompetitiveCommand(type, if (type == CommandType.END_YEAR) -1 else pid)
        }
        return result
    }
}
