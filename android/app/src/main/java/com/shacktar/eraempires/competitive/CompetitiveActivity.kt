package com.shacktar.eraempires.competitive

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.shacktar.eraempires.BuildConfig
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class CompetitiveActivity : Activity() {
    private val bg = Color.rgb(14, 18, 27)
    private val panel = Color.rgb(25, 32, 44)
    private val ivory = Color.rgb(238, 229, 204)
    private val gold = Color.rgb(226, 184, 99)
    private val green = Color.rgb(104, 184, 126)
    private val amber = Color.rgb(228, 174, 78)
    private val red = Color.rgb(209, 102, 94)

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var storage: CompetitiveStorage
    private var service: CompetitiveService? = null
    private val localSandbox = LocalSandboxCompetitiveService()

    private var activeSeason: SeasonInfo? = null
    private var engine: CompetitiveEngine? = null
    private var selectedProvince = 5
    private var lastResult: SubmissionResult? = null
    private var leaderboard: LeaderboardPage? = null
    private var currentPage = 1
    private val pageSize = 10

    private var isLoading = false
    private var statusMessage = "Comprobando configuración del servidor competitivo..."
    private var errorBanner: String? = null
    private var lastRetryAction: (() -> Unit)? = null

    private lateinit var modeBanner: TextView
    private lateinit var seasonView: TextView
    private lateinit var serverInput: EditText
    private lateinit var aliasInput: EditText
    private lateinit var statusView: TextView
    private lateinit var retryButton: Button
    private lateinit var matchContainer: LinearLayout
    private lateinit var mapView: CompetitiveMapView
    private lateinit var provinceInfo: TextView
    private lateinit var matchStats: TextView
    private lateinit var actionsBox: LinearLayout
    private lateinit var resultView: TextView
    private lateinit var leaderboardView: TextView
    private lateinit var pageLabel: TextView
    private lateinit var prevPageBtn: Button
    private lateinit var nextPageBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storage = CompetitiveStorage(
            SharedPreferencesStore(getSharedPreferences("era_de_reinos_competitive", MODE_PRIVATE))
        )
        buildUi()
        resolveInitialService()
        render()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    private fun resolveInitialService() {
        val customUrl = storage.getCustomServerUrl()
        val buildUrl = BuildConfig.COMPETITIVE_API_BASE_URL.trim()
        val configuredUrl = customUrl.ifBlank { buildUrl }

        when {
            storage.isLocalSandboxSelected() -> {
                service = localSandbox
                statusMessage = "Modo local de prueba activo. No representa clasificación mundial real."
                refreshSeasonAndLeaderboard()
            }
            configuredUrl.isNotBlank() && ServerUrlValidator.isAllowedUrl(configuredUrl) -> {
                service = HttpCompetitiveService(configuredUrl)
                serverInput.setText(configuredUrl)
                statusMessage = "Conectando con servidor competitivo..."
                refreshSeasonAndLeaderboard()
            }
            configuredUrl.isNotBlank() -> {
                service = null
                errorBanner = "URL no permitida. Usa HTTPS (o HTTP solo para 10.0.2.2 / localhost / 127.0.0.1)."
                statusMessage = "Servidor real no conectado."
            }
            else -> {
                service = null
                statusMessage = "No hay servidor real configurado en este APK. Ingresa una URL HTTPS o activa el modo local de prueba."
            }
        }
    }

    private fun identityScope(): String {
        val svc = service ?: return "none"
        return if (svc.mode == BackendConnectionMode.LOCAL_SANDBOX) "sandbox" else "remote_${svc.endpointLabel.hashCode()}"
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(14), dp(12), dp(14), dp(16))
        }

        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        topRow.addView(
            text("COMPETENCIA MUNDIAL", 19, gold, true).apply { gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(0, dp(38), 1f)
        )
        topRow.addView(
            styledButton("← OFFLINE", true) { finish() },
            LinearLayout.LayoutParams(dp(106), dp(38))
        )
        root.addView(topRow)

        modeBanner = text("", 12, Color.WHITE, true).apply {
            setPadding(dp(10), dp(7), dp(10), dp(7))
            gravity = Gravity.CENTER
        }
        root.addView(modeBanner, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        val connPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(panel)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        connPanel.addView(text("CONEXIÓN AL SERVIDOR", 10, gold, true))
        serverInput = EditText(this).apply {
            hint = "https://tu-servidor-competitivo.ejemplo"
            setTextColor(ivory)
            setHintTextColor(Color.GRAY)
            textSize = 12f
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        connPanel.addView(serverInput, LinearLayout.LayoutParams(-1, dp(42)))

        aliasInput = EditText(this).apply {
            hint = "Alias público (opcional, sin datos personales)"
            setText(storage.getPreferredAlias())
            setTextColor(ivory)
            setHintTextColor(Color.GRAY)
            textSize = 12f
            setSingleLine(true)
        }
        connPanel.addView(aliasInput, LinearLayout.LayoutParams(-1, dp(42)))

        val connBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        connBtns.addView(
            styledButton("CONECTAR REAL", true) { connectRealServer() },
            LinearLayout.LayoutParams(0, dp(42), 1f)
        )
        connBtns.addView(
            styledButton("MODO PRUEBA LOCAL", true) { activateLocalSandbox() },
            LinearLayout.LayoutParams(0, dp(42), 1f)
        )
        connPanel.addView(connBtns)
        root.addView(connPanel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        seasonView = text("", 12, ivory, false).apply {
            setBackgroundColor(panel)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        root.addView(seasonView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        statusView = text("", 12, ivory, false).apply {
            setBackgroundColor(Color.rgb(30, 38, 52))
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        root.addView(statusView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        retryButton = styledButton("REINTENTAR", true) {
            val action = lastRetryAction ?: { refreshSeasonAndLeaderboard() }
            action()
        }
        root.addView(retryButton, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(4) })

        matchContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        matchContainer.addView(text("PARTIDA COMPETITIVA (MISMA SEMILLA PARA TODOS)", 10, gold, true))
        mapView = CompetitiveMapView(this).apply {
            onSelect = {
                selectedProvince = it
                render()
            }
        }
        matchContainer.addView(mapView, LinearLayout.LayoutParams(-1, dp(260)).apply { topMargin = dp(4) })
        provinceInfo = text("", 14, gold, true)
        matchContainer.addView(provinceInfo, LinearLayout.LayoutParams(-1, dp(26)))
        matchStats = text("", 12, ivory, false).apply {
            setBackgroundColor(panel)
            setPadding(dp(10), dp(7), dp(10), dp(7))
        }
        matchContainer.addView(matchStats, LinearLayout.LayoutParams(-1, -2))
        actionsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        matchContainer.addView(actionsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        root.addView(matchContainer)

        root.addView(text("ÚLTIMO RESULTADO VERIFICADO POR EL SERVIDOR", 10, gold, true).apply {
            setPadding(0, dp(10), 0, dp(2))
        })
        resultView = text("Aún no has enviado ninguna partida en esta sesión.", 12, ivory, false).apply {
            setBackgroundColor(panel)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        root.addView(resultView, LinearLayout.LayoutParams(-1, -2))

        val lbHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(2))
        }
        lbHeader.addView(
            text("CLASIFICACIÓN", 10, gold, true).apply { gravity = Gravity.CENTER_VERTICAL },
            LinearLayout.LayoutParams(0, dp(32), 1f)
        )
        lbHeader.addView(
            styledButton("ACTUALIZAR", true) {
                activeSeason?.let { loadLeaderboard(it.config.seasonId, currentPage) }
                    ?: refreshSeasonAndLeaderboard()
            },
            LinearLayout.LayoutParams(dp(116), dp(34))
        )
        root.addView(lbHeader)

        leaderboardView = text("Sin datos de clasificación todavía.", 12, ivory, false).apply {
            setBackgroundColor(panel)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        root.addView(leaderboardView, LinearLayout.LayoutParams(-1, -2))

        val pager = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        prevPageBtn = styledButton("◀ ANTERIOR", false) {
            val season = activeSeason ?: return@styledButton
            if (currentPage > 1) loadLeaderboard(season.config.seasonId, currentPage - 1)
        }
        pageLabel = text("Página 1/1", 12, ivory, true).apply { gravity = Gravity.CENTER }
        nextPageBtn = styledButton("SIGUIENTE ▶", false) {
            val season = activeSeason ?: return@styledButton
            val totalPages = leaderboard?.totalPages ?: 1
            if (currentPage < totalPages) loadLeaderboard(season.config.seasonId, currentPage + 1)
        }
        pager.addView(prevPageBtn, LinearLayout.LayoutParams(0, dp(42), 1f))
        pager.addView(pageLabel, LinearLayout.LayoutParams(0, dp(42), 1f))
        pager.addView(nextPageBtn, LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(pager, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(scroll)
    }

    private fun connectRealServer() {
        val url = serverInput.text.toString().trim().trimEnd('/')
        if (!ServerUrlValidator.isAllowedUrl(url)) {
            errorBanner = "URL inválida. Usa HTTPS (o HTTP solo para 10.0.2.2 / localhost / 127.0.0.1)."
            lastRetryAction = null
            render()
            return
        }
        storage.savePreferredAlias(aliasInput.text.toString())
        storage.saveCustomServerUrl(url)
        storage.setLocalSandboxSelected(false)
        service = HttpCompetitiveService(url)
        activeSeason = null
        engine = null
        lastResult = null
        leaderboard = null
        currentPage = 1
        refreshSeasonAndLeaderboard()
    }

    private fun activateLocalSandbox() {
        storage.savePreferredAlias(aliasInput.text.toString())
        storage.setLocalSandboxSelected(true)
        service = localSandbox
        activeSeason = null
        engine = null
        lastResult = null
        leaderboard = null
        currentPage = 1
        refreshSeasonAndLeaderboard()
    }

    private fun refreshSeasonAndLeaderboard() {
        val svc = service ?: return
        isLoading = true
        errorBanner = null
        statusMessage = "Cargando temporada activa..."
        lastRetryAction = { refreshSeasonAndLeaderboard() }
        render()

        executor.execute {
            val seasonRes = svc.fetchActiveSeason()
            mainHandler.post {
                isLoading = false
                when (seasonRes) {
                    is ServiceResult.Success -> {
                        activeSeason = seasonRes.value
                        val eng = CompetitiveEngine(seasonRes.value.config)
                        val draft = storage.loadDraft(seasonRes.value.config.seasonId)
                        for (cmd in draft) eng.executeCommand(cmd, record = true)
                        engine = eng
                        mapView.engine = eng
                        statusMessage = if (svc.mode == BackendConnectionMode.LOCAL_SANDBOX) {
                            "Temporada de prueba local lista."
                        } else {
                            "Conectado a temporada activa."
                        }
                        loadLeaderboard(seasonRes.value.config.seasonId, 1)
                    }
                    is ServiceResult.Failure -> {
                        errorBanner = formatError(seasonRes.error)
                        statusMessage = "No se pudo cargar la temporada."
                    }
                }
                render()
            }
        }
    }

    private fun loadLeaderboard(seasonId: String, page: Int) {
        val svc = service ?: return
        isLoading = true
        errorBanner = null
        statusMessage = "Cargando clasificación (página $page)..."
        lastRetryAction = { loadLeaderboard(seasonId, page) }
        render()

        executor.execute {
            val res = svc.fetchLeaderboard(seasonId, page, pageSize)
            mainHandler.post {
                isLoading = false
                when (res) {
                    is ServiceResult.Success -> {
                        leaderboard = res.value
                        currentPage = res.value.page
                        statusMessage = "Clasificación actualizada (${res.value.total} jugadores)."
                    }
                    is ServiceResult.Failure -> {
                        errorBanner = formatError(res.error)
                        statusMessage = "Error al cargar la clasificación."
                    }
                }
                render()
            }
        }
    }

    private fun submitCurrentOrPending(usePending: Boolean = false) {
        val svc = service ?: return
        val season = activeSeason ?: return
        val pending = if (usePending) {
            storage.loadPendingSubmission()
        } else {
            val eng = engine ?: return
            if (eng.commandLog.isEmpty()) {
                errorBanner = "Realiza al menos una acción antes de enviar tu partida."
                render()
                return
            }
            PendingSubmission(
                seasonId = season.config.seasonId,
                rulesVersion = season.config.rulesVersion,
                idempotencyKey = "run-${UUID.randomUUID()}",
                commands = eng.commandLog.toList()
            ).also { storage.savePendingSubmission(it) }
        } ?: return

        val desiredAlias = aliasInput.text.toString().trim()
        storage.savePreferredAlias(desiredAlias)

        isLoading = true
        errorBanner = null
        statusMessage = "Enviando partida al servidor para verificación determinista..."
        lastRetryAction = { submitCurrentOrPending(usePending = true) }
        render()

        executor.execute {
            val scope = identityScope()
            var identity = storage.getIdentity(scope)
            if (identity == null) {
                when (val reg = svc.registerPlayer(storage.getPreferredAlias())) {
                    is ServiceResult.Success -> {
                        identity = StoredIdentity(reg.value.playerId, reg.value.alias, reg.value.token)
                        storage.saveIdentity(scope, identity)
                    }
                    is ServiceResult.Failure -> {
                        mainHandler.post {
                            isLoading = false
                            errorBanner = formatError(reg.error)
                            statusMessage = "No se pudo registrar jugador anónimo."
                            render()
                        }
                        return@execute
                    }
                }
            }

            val subRes = svc.submitRun(
                token = identity.token,
                seasonId = pending.seasonId,
                rulesVersion = pending.rulesVersion,
                idempotencyKey = pending.idempotencyKey,
                commands = pending.commands
            )
            mainHandler.post {
                isLoading = false
                when (subRes) {
                    is ServiceResult.Success -> {
                        storage.clearPendingSubmission()
                        storage.clearDraft()
                        lastResult = subRes.value
                        statusMessage = if (subRes.value.duplicate) {
                            "Envío ya registrado (reintento seguro). Puntuación oficial recuperada."
                        } else {
                            "¡Partida verificada por el servidor! Puntuación oficial: ${subRes.value.score}."
                        }
                        loadLeaderboard(season.config.seasonId, 1)
                    }
                    is ServiceResult.Failure -> {
                        if (!subRes.error.retryable) {
                            storage.clearPendingSubmission()
                        }
                        errorBanner = formatError(subRes.error)
                        statusMessage = if (subRes.error.retryable) {
                            "Envío pendiente guardado con clave segura. Puedes reintentar sin duplicar."
                        } else {
                            "Envío rechazado por el servidor."
                        }
                    }
                }
                render()
            }
        }
    }

    private fun runLocalCommand(type: CommandType) {
        val eng = engine ?: return
        val season = activeSeason ?: return
        val res = eng.executeCommand(CompetitiveCommand(type, selectedProvince))
        if (res is CommandResult.Rejected) {
            errorBanner = res.message
        } else {
            errorBanner = null
            storage.saveDraft(season.config.seasonId, eng.commandLog)
        }
        render()
    }

    private fun restartMatch() {
        val season = activeSeason ?: return
        engine = CompetitiveEngine(season.config)
        mapView.engine = engine
        selectedProvince = 5
        storage.clearDraft()
        errorBanner = null
        statusMessage = "Partida competitiva reiniciada con la misma semilla de la temporada."
        render()
    }

    private fun formatError(error: CompetitiveError): String {
        val retryHint = error.retryAfterSec?.let { " (reintenta en ${it}s)" }.orEmpty()
        return "⚠ [${error.code}] ${error.message}$retryHint"
    }

    private fun render() {
        val svc = service
        val mode = svc?.mode ?: BackendConnectionMode.UNCONFIGURED
        when (mode) {
            BackendConnectionMode.REAL_REMOTE -> {
                modeBanner.text = "● CLASIFICACIÓN REAL CONECTADA · ${svc?.endpointLabel}"
                modeBanner.setBackgroundColor(Color.rgb(32, 92, 54))
            }
            BackendConnectionMode.LOCAL_SANDBOX -> {
                modeBanner.text = "▲ MODO LOCAL DE PRUEBA (NO ES CLASIFICACIÓN MUNDIAL REAL)"
                modeBanner.setBackgroundColor(Color.rgb(138, 92, 22))
            }
            BackendConnectionMode.UNCONFIGURED -> {
                modeBanner.text = "○ SIN SERVIDOR REAL CONFIGURADO"
                modeBanner.setBackgroundColor(Color.rgb(112, 42, 40))
            }
        }

        val season = activeSeason
        if (season == null) {
            seasonView.text = "Temporada: sin cargar.\nReglas: mismas condiciones iniciales (semilla oficial), validación por replay en servidor, sin reloj local ni ediciones del cliente."
            matchContainer.visibility = View.GONE
        } else {
            val hashPreview = season.configHash.take(12)
            seasonView.text = "${season.name} (${season.config.seasonId})\n" +
                "Reglas v${season.config.rulesVersion} · Máx ${season.config.maxYears} años · Objetivo ${season.config.targetProvinces} prov.\n" +
                "Semilla: ${season.config.seed} · Hash: $hashPreview…"
            matchContainer.visibility = View.VISIBLE
        }

        val statusPrefix = if (isLoading) "⏳ " else ""
        val errText = errorBanner?.let { "\n$it" }.orEmpty()
        statusView.text = "$statusPrefix$statusMessage$errText"
        val pending = storage.loadPendingSubmission()
        retryButton.visibility = if (errorBanner != null || pending != null) View.VISIBLE else View.GONE
        retryButton.text = if (pending != null) "REINTENTAR ENVÍO PENDIENTE (MISMA CLAVE)" else "REINTENTAR"

        val eng = engine
        if (eng != null) {
            val p = eng.provinces[selectedProvince]
            val me = eng.realms[COMPETITIVE_PLAYER_ID]
            val est = eng.calculateScore()
            val realm = eng.realms.getOrNull(p.owner)
            val relLabel = realm?.let { if (it.relation >= 50) " · ALIADO" else if (it.war) " · GUERRA" else "" }.orEmpty()
            val forecast = eng.battleForecast(p)
            provinceInfo.text = "${p.name} · ${p.terrain}"
            matchStats.text = "Año ${eng.year} (${eng.yearsPlayed}/${eng.config.maxYears}) · ◈ ${me.gold} (+${eng.projectedGoldChange()}) · ⚔ ${me.manpower} (+${eng.projectedManpowerGain()}) · ⚑ ${eng.actions}\n" +
                "${eng.realmName(p.owner)}$relLabel · Dev ${p.development} · Tropas ${p.troops} · Fuerte ${p.fort} · Moral ${p.morale}%\n" +
                (if (forecast.isNotEmpty()) "$forecast\n" else "") +
                "Estimación local: ${est.totalScore} pts (${eng.commandLog.size} comandos; el servidor recalcula al validar)\n" +
                eng.lastReport
            mapView.selectedId = selectedProvince
            mapView.invalidate()

            actionsBox.removeAllViews()
            val own = p.owner == COMPETITIVE_PLAYER_ID
            val hasAct = !eng.over && eng.actions > 0 && !isLoading
            val foreign = p.owner >= 0 && p.owner != COMPETITIVE_PLAYER_ID
            val allied = (realm?.relation ?: 0) >= 50
            val atWar = foreign && realm?.war == true

            val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r1.addView(styledButton("MEJORAR", hasAct && own && me.gold >= 30 && p.development < 5) { runLocalCommand(CommandType.IMPROVE) }, LinearLayout.LayoutParams(0, dp(42), 1f))
            r1.addView(styledButton("RECLUTAR", hasAct && own && me.gold >= 20 && me.manpower >= 15 && p.troops < 100) { runLocalCommand(CommandType.RECRUIT) }, LinearLayout.LayoutParams(0, dp(42), 1f))
            r1.addView(styledButton("FORTIFICAR", hasAct && own && me.gold >= 25 && p.fort < 3) { runLocalCommand(CommandType.FORTIFY) }, LinearLayout.LayoutParams(0, dp(42), 1f))
            actionsBox.addView(r1)

            val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r2.addView(
                styledButton(if (atWar) "PAZ" else if (allied) "ROMPER ALIANZA" else "ALIANZA", hasAct && (atWar || allied || (foreign && me.gold >= 20))) {
                    runLocalCommand(if (atWar) CommandType.MAKE_PEACE else CommandType.DIPLOMACY)
                },
                LinearLayout.LayoutParams(0, dp(42), 1f)
            )
            r2.addView(styledButton("GUERRA", hasAct && foreign && !allied && !atWar) { runLocalCommand(CommandType.DECLARE_WAR) }, LinearLayout.LayoutParams(0, dp(42), 1f))
            r2.addView(styledButton("ATACAR", hasAct && eng.canAttack(p)) { runLocalCommand(CommandType.ATTACK) }, LinearLayout.LayoutParams(0, dp(42), 1f))
            actionsBox.addView(r2)

            val r3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r3.addView(styledButton("PASAR AÑO →", !eng.over && !isLoading) { runLocalCommand(CommandType.END_YEAR) }, LinearLayout.LayoutParams(0, dp(42), 1f))
            r3.addView(styledButton("REINICIAR", !isLoading) { restartMatch() }, LinearLayout.LayoutParams(0, dp(42), 1f))
            actionsBox.addView(r3)

            actionsBox.addView(
                styledButton(
                    if (isLoading) "ENVIANDO..." else "ENVIAR RESULTADO PARA VERIFICACIÓN",
                    !isLoading && eng.commandLog.isNotEmpty()
                ) { submitCurrentOrPending(usePending = false) },
                LinearLayout.LayoutParams(-1, dp(44))
            )
        }

        val res = lastResult
        if (res != null) {
            val b = res.breakdown
            val tag = if (res.duplicate) "DUPLICADO / REINTENTO SEGURO" else res.status
            resultView.text = "[$tag] Puntuación oficial: ${res.score} pts · Puesto: #${res.rank ?: "-"}\n" +
                "Provincias ${b.provincePoints} · Desarrollo ${b.developmentPoints} · Fuertes ${b.fortPoints}\n" +
                "Prestigio ${b.prestigePoints} · Estabilidad ${b.stabilityPoints} · Legado ${b.legacyPoints}\n" +
                "Misiones ${b.missionPoints} · Oro ${b.goldPoints} · Victoria ${b.victoryBonus} · Derrota ${b.defeatPenalty}"
        }

        val lb = leaderboard
        val myId = storage.getIdentity(identityScope())?.playerId
        if (lb == null || lb.entries.isEmpty()) {
            leaderboardView.text = if (mode == BackendConnectionMode.LOCAL_SANDBOX) {
                "Sin partidas en la prueba local todavía. Envía una para probar la clasificación."
            } else {
                "Sin resultados registrados en esta temporada todavía."
            }
            pageLabel.text = "Página 1/1"
            prevPageBtn.isEnabled = false
            nextPageBtn.isEnabled = false
        } else {
            leaderboardView.text = lb.entries.joinToString("\n") { e ->
                val marker = if (e.playerId == myId) " ◀ TÚ" else ""
                val winMark = if (e.won) " ★" else ""
                "#${e.rank} ${e.alias}$marker — ${e.score} pts (${e.provincesOwned} prov., ${e.yearsPlayed} años)$winMark"
            }
            pageLabel.text = "Página ${lb.page}/${lb.totalPages}"
            prevPageBtn.isEnabled = !isLoading && lb.page > 1
            nextPageBtn.isEnabled = !isLoading && lb.page < lb.totalPages
        }
    }

    private fun text(s: String, size: Int, color: Int, bold: Boolean) = TextView(this).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun styledButton(label: String, enabled: Boolean, action: () -> Unit): Button = Button(this).apply {
        text = label
        isEnabled = enabled
        textSize = 11f
        setTextColor(if (enabled) ivory else Color.GRAY)
        backgroundTintList = ColorStateList.valueOf(if (enabled) Color.rgb(54, 67, 78) else Color.rgb(38, 42, 47))
        setOnClickListener { action() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}

private class CompetitiveMapView(context: android.content.Context) : View(context) {
    var engine: CompetitiveEngine? = null
    var selectedId: Int = 5
    var onSelect: ((Int) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val realmColors = listOf(
        Color.rgb(75, 157, 190),
        Color.rgb(176, 83, 73),
        Color.rgb(194, 158, 76),
        Color.rgb(112, 145, 93),
        Color.rgb(135, 100, 157),
        Color.rgb(80, 137, 157)
    )

    private fun dp(v: Int) = v * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(13, 21, 29))
        val eng = engine ?: return
        val cellW = width.toFloat() / 4
        val cellH = height.toFloat() / 4
        val size = min(cellW * 0.47f, cellH * 0.47f)
        for (p in eng.provinces) {
            val cx = cellW * (p.x + 0.5f) + if (p.y % 2 == 1) cellW * 0.06f else 0f
            val cy = cellH * (p.y + 0.5f)
            val color = realmColors.getOrElse(p.owner) { Color.rgb(74, 82, 80) }
            val hex = Path().apply {
                for (i in 0..5) {
                    val a = Math.toRadians(60.0 * i - 30)
                    val x = cx + size * cos(a).toFloat()
                    val y = cy + size * sin(a).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            paint.color = Color.rgb(4, 8, 12)
            paint.style = Paint.Style.FILL
            canvas.drawPath(hex, paint)
            paint.color = color
            val inner = Path().apply {
                for (i in 0..5) {
                    val a = Math.toRadians(60.0 * i - 30)
                    val x = cx + (size - dp(2)) * cos(a).toFloat()
                    val y = cy + (size - dp(2)) * sin(a).toFloat()
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            canvas.drawPath(inner, paint)
            if (p.id == selectedId) {
                paint.color = Color.WHITE
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(3)
                canvas.drawPath(hex, paint)
                paint.style = Paint.Style.FILL
            }
            paint.textAlign = Paint.Align.CENTER
            paint.color = Color.WHITE
            paint.textSize = dp(9)
            paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            canvas.drawText(p.name.take(10), cx, cy + dp(1), paint)
            paint.color = Color.rgb(248, 220, 163)
            canvas.drawText("⚔${p.troops}", cx, cy + dp(16), paint)
            if (p.fort > 0) {
                paint.color = Color.rgb(255, 230, 152)
                canvas.drawCircle(cx + size * 0.56f, cy - size * 0.48f, dp(3), paint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val eng = engine ?: return true
        if (event.action == MotionEvent.ACTION_UP) {
            val cw = width.toFloat() / 4
            val ch = height.toFloat() / 4
            val size = min(cw * 0.47f, ch * 0.47f)
            val nearest = eng.provinces.minByOrNull { p ->
                val cx = cw * (p.x + 0.5f) + if (p.y % 2 == 1) cw * 0.06f else 0f
                val cy = ch * (p.y + 0.5f)
                (event.x - cx) * (event.x - cx) + (event.y - cy) * (event.y - cy)
            }
            if (nearest != null) {
                val cx = cw * (nearest.x + 0.5f) + if (nearest.y % 2 == 1) cw * 0.06f else 0f
                val cy = ch * (nearest.y + 0.5f)
                if ((event.x - cx) * (event.x - cx) + (event.y - cy) * (event.y - cy) < size * size * 1.8f) {
                    onSelect?.invoke(nearest.id)
                    performClick()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
