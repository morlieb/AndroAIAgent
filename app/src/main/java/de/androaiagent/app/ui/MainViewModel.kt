package de.androaiagent.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.androaiagent.app.AndroAIAgentApplication
import de.androaiagent.app.android.AgentForegroundService
import de.androaiagent.app.android.CronWorker
import de.androaiagent.app.android.TimerAlarmScheduler
import de.androaiagent.app.core.agent.ApprovalDecision
import de.androaiagent.app.core.agent.ApprovalRequest
import de.androaiagent.app.core.agent.Reconciler
import de.androaiagent.app.core.agent.SavedTaskState
import de.androaiagent.app.core.agent.SimpleEvent
import de.androaiagent.app.core.config.AgentSettings
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.device.DeviceTelemetry
import de.androaiagent.app.core.device.ModelRecommendation
import de.androaiagent.app.core.i18n.I18n
import de.androaiagent.app.core.inference.BenchmarkResult
import de.androaiagent.app.core.inference.LoadedModelInfo
import de.androaiagent.app.core.inference.NativeLlamaBridge
import de.androaiagent.app.core.models.DownloadProgress
import de.androaiagent.app.core.models.HfGgufFile
import de.androaiagent.app.core.models.HfRepoSummary
import de.androaiagent.app.core.models.HuggingFaceHub
import de.androaiagent.app.core.security.AuditHashChain
import de.androaiagent.app.core.security.CryptoVault
import de.androaiagent.app.core.security.HitlMode
import de.androaiagent.app.core.security.NetworkMode
import de.androaiagent.app.data.ChatMessageItem
import de.androaiagent.app.data.CronJobItem
import de.androaiagent.app.data.DocumentItem
import de.androaiagent.app.data.HabitItem
import de.androaiagent.app.data.LocalModelItem
import de.androaiagent.app.data.MemoryItem
import de.androaiagent.app.data.NoteItem
import de.androaiagent.app.data.TimerItem
import de.androaiagent.app.data.TodoItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

data class PendingImageAttachment(
    val name: String,
    val base64Jpeg: String,
    val width: Int,
    val height: Int,
    val byteSize: Int
)

data class UiState(
    val settings: AgentSettings = AgentSettings(),
    val messages: List<ChatMessageItem> = emptyList(),
    val isBusy: Boolean = false,
    val liveStatus: String = "",
    val streamingText: String = "",
    val pendingApproval: ApprovalRequest? = null,
    val pendingSharedContext: String? = null,
    val pendingImage: PendingImageAttachment? = null,
    val timers: List<TimerItem> = emptyList(),
    val notes: List<NoteItem> = emptyList(),
    val todos: List<TodoItem> = emptyList(),
    val events: List<SimpleEvent> = emptyList(),
    val cronJobs: List<CronJobItem> = emptyList(),
    val documents: List<DocumentItem> = emptyList(),
    val habits: List<HabitItem> = emptyList(),
    val memories: List<MemoryItem> = emptyList(),
    val tasks: List<SavedTaskState> = emptyList(),
    val auditEntries: List<AuditHashChain.AuditEntry> = emptyList(),
    val auditChainOk: Boolean = true,
    val auditCount: Int = 0,
    val reconcileSummary: String = "",
    val autoPlanSummary: String = "",
    val telemetry: DeviceTelemetry = DeviceTelemetry(),
    val connectionStatus: String = "Nicht geprüft",
    val loadedModels: List<String> = emptyList(),
    val snackbarMessage: String? = null,
    val nowMs: Long = System.currentTimeMillis(),
    val canUndo: Boolean = false,
    val ftsMode: String = "none",
    val locked: Boolean = false,
    // v2.0 Embedded Native Engine + Hugging Face Model Hub state
    val nativeAvailable: Boolean = NativeLlamaBridge.isNativeAvailable,
    val hardwareInfo: String = "",
    val localModels: List<LocalModelItem> = emptyList(),
    val loadedModel: LoadedModelInfo? = null,
    val isLoadingModel: Boolean = false,
    val isBenchmarking: Boolean = false,
    val benchmarkResult: BenchmarkResult? = null,
    val lastPrefillTps: Double = 0.0,
    val lastDecodeTps: Double = 0.0,
    val lastEffBwGbS: Double = 0.0,
    val lastPrefixReused: Int = 0,
    val detectedSoc: String = "",
    val activeIsaTier: String = "",
    val downloadProgress: DownloadProgress = DownloadProgress(),
    val hfSearchResults: List<HfRepoSummary> = emptyList(),
    val hfExpandedRepo: String? = null,
    val hfRepoFiles: List<HfGgufFile> = emptyList(),
    val isSearchingHf: Boolean = false,
    val isLoadingRepoFiles: Boolean = false,
    val storageFreeGb: Double = 0.0,
    // v2.1 Progressive MCP & Stage-1 Android Adapters
    val mcpStats: de.androaiagent.app.core.agent.McpStatsSnapshot = de.androaiagent.app.core.agent.McpStatsSnapshot(),
    val mcpCategories: List<de.androaiagent.app.core.agent.ToolCategoryDescriptor> = emptyList(),
    val mcpServers: List<de.androaiagent.app.core.mcp.McpServerConfig> = emptyList(),
    val hasNotifListener: Boolean = false,
    val hasDndAccess: Boolean = false,
    val hasContactsPerm: Boolean = false,
    // v2.3 Charging-Only Job Queue
    val queuedJobs: List<de.androaiagent.app.data.QueuedJobItem> = emptyList(),
    val isRunningJobQueue: Boolean = false,
    // v3.0.2 Live Context Window & Dynamic Turn State
    val contextUsage: de.androaiagent.app.core.agent.ContextUsageSnapshot = de.androaiagent.app.core.agent.ContextUsageSnapshot(),
    // v3.1.0 Hermes-style Multi-Chat Sessions
    val chatSessions: List<de.androaiagent.app.data.ChatSessionItem> = emptyList(),
    val activeSessionId: String = "default",
    // v3.4.0 Voice, Google Calendar & Media Catalog
    val voiceState: de.androaiagent.app.android.VoiceState = de.androaiagent.app.android.VoiceState(),
    val availableCalendars: List<de.androaiagent.app.core.agent.CalendarAccountInfo> = emptyList(),
    val mediaCatalogStats: de.androaiagent.app.data.MediaCatalogStats = de.androaiagent.app.data.MediaCatalogStats(),
    val recentMediaItems: List<de.androaiagent.app.data.MediaCatalogItem> = emptyList(),
    val isScanningMedia: Boolean = false,
    val hasMediaGalleryPerm: Boolean = false,
    // v3.5.0 Spotify Connect / OAuth PKCE status
    val spotifyStatus: String = "Nicht verbunden",
    // Co-Edit document version history
    val coEditVersions: List<de.androaiagent.app.data.DocumentVersion> = emptyList(),
    val coEditVersionsForSlug: String = "",
    // Nextcloud WebDAV upload
    val nextcloudStatus: String = "Nicht geprüft",
    // Screen capture session (MediaProjection)
    val screenCaptureActive: Boolean = false,
    val screenCaptureWasGranted: Boolean = false,
    val screenCaptureError: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as AndroAIAgentApplication).container
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    @Volatile private var activeApprovalDeferred: CompletableDeferred<ApprovalDecision>? = null
    @Volatile var biometricHitlHook: ((ApprovalRequest, (Boolean) -> Unit) -> Unit)? = null

    init {
        val loaded = container.settingsStore.load()
        _state.update {
            it.copy(
                settings = loaded,
                locked = loaded.biometricAppLock,
                ftsMode = container.db.ftsTableType,
                nativeAvailable = NativeLlamaBridge.isNativeAvailable,
                contextUsage = de.androaiagent.app.core.agent.ContextUsageSnapshot(
                    maxTokens = container.agentEngine.effectiveContextBudget(loaded),
                    maxSteps = loaded.maxSteps
                )
            )
        }

        container.approvalBridge = { req ->
            val deferred = CompletableDeferred<ApprovalDecision>()
            activeApprovalDeferred = deferred
            _state.update { it.copy(pendingApproval = req) }
            try {
                deferred.await()
            } finally {
                activeApprovalDeferred = null
                _state.update { it.copy(pendingApproval = null) }
            }
        }
        container.statusBridge = { ev ->
            _state.update { it.copy(liveStatus = ev.message) }
        }
        container.streamBridge = { partial ->
            _state.update { it.copy(streamingText = partial) }
        }
        container.mcpStatsBridge = { stats ->
            _state.update { it.copy(mcpStats = stats) }
        }
        container.contextUsageBridge = { snap ->
            _state.update { it.copy(contextUsage = snap) }
        }
        refreshMcpAndPermissions()

        // Mirror download manager progress flow into UiState
        viewModelScope.launch {
            container.modelDownloader.progress.collect { dp ->
                _state.update { it.copy(downloadProgress = dp) }
            }
        }

        // Mirror voice pipeline state into UiState
        viewModelScope.launch {
            container.voicePipeline.state.collect { vs ->
                _state.update { it.copy(voiceState = vs) }
            }
        }

        // Initialize native Apex Infer v16 hardware detection & auto-load last active GGUF
        viewModelScope.launch(Dispatchers.Default) {
            if (NativeLlamaBridge.isNativeAvailable) {
                runCatching {
                    container.embeddedLlama.ensureInitialized()
                    val sysInfo = container.embeddedLlama.systemInfo()
                    _state.update {
                        it.copy(
                            hardwareInfo = sysInfo,
                            detectedSoc = container.embeddedLlama.detectedSoc,
                            activeIsaTier = container.embeddedLlama.activeIsaTier
                        )
                    }
                }
            }
            container.repos.models.pruneMissingFiles()
            val cfg = container.settingsStore.load()
            if (cfg.engineMode == EngineMode.EMBEDDED_NATIVE && cfg.activeModelPath.isNotBlank()) {
                val item = container.repos.models.getByPath(cfg.activeModelPath)
                if (item != null && File(item.filePath).exists()) {
                    loadLocalModelInternal(item, silent = true)
                }
            }
            refreshAll()
        }

        startTicker()
    }

    private fun startTicker() {
        viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                delay(1000L)
                val expired = container.repos.timers.checkExpiredNow()
                if (expired.isNotEmpty()) refreshAll()
                else _state.update { it.copy(nowMs = System.currentTimeMillis()) }
            }
        }
    }

    fun unlockApp() {
        _state.update { it.copy(locked = false) }
    }

    fun clearSnackbar() {
        _state.update { it.copy(snackbarMessage = null) }
    }

    private fun toast(msg: String) {
        _state.update { it.copy(snackbarMessage = msg) }
    }

    fun activeLang(): String {
        val l = _state.value.settings.lang
        return if (l == "en") "en" else "de"
    }

    @Volatile private var historyHydrated = false

    private fun currentModelHint(cfg: AgentSettings): String = when (cfg.engineMode) {
        EngineMode.EXTERNAL_OPENAI_API -> cfg.modelOverride.ifBlank { "cloud" }
        EngineMode.DEMO_MOCK -> "demo"
        EngineMode.EMBEDDED_NATIVE -> container.embeddedLlama.loadedModel?.displayName ?: "local"
    }

    fun refreshAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val (ok, count) = container.repos.audit.verifyChain()
            val freeGb = container.modelDownloader.availableStorageBytes() / 1_073_741_824.0
            val cfg = container.settingsStore.load()
            container.repos.chat.ensureDefaultSession()
            val sessions = container.repos.chat.listSessions()
            val activeId = if (sessions.any { it.id == cfg.activeSessionId }) cfg.activeSessionId
            else sessions.firstOrNull()?.id ?: "default"
            if (activeId != cfg.activeSessionId) {
                container.settingsStore.save(cfg.copy(activeSessionId = activeId))
            }
            val sessionMsgs = container.repos.chat.list(120, sessionId = activeId)
            if (!historyHydrated) {
                historyHydrated = true
                container.agentEngine.loadConversationHistory(sessionMsgs.takeLast(12).map { it.role to it.text })
            }
            _state.update {
                it.copy(
                    settings = cfg.copy(activeSessionId = activeId),
                    chatSessions = sessions,
                    activeSessionId = activeId,
                    messages = sessionMsgs,
                    timers = container.repos.timers.list("active"),
                    notes = container.repos.notes.list(40),
                    todos = container.repos.todos.list("all"),
                    events = container.combinedUpcomingEvents(30),
                    cronJobs = container.repos.cron.list(),
                    documents = container.repos.docs.list(40),
                    habits = container.repos.habits.list(),
                    memories = container.repos.memory.list(40),
                    tasks = container.repos.listTasks(25),
                    auditEntries = container.repos.audit.recent(30),
                    auditChainOk = ok,
                    auditCount = count,
                    telemetry = container.androidBridge.getTelemetry(),
                    canUndo = container.repos.undo.canUndo(),
                    ftsMode = container.db.ftsTableType,
                    localModels = container.repos.models.list(),
                    loadedModel = container.embeddedLlama.loadedModel,
                    lastPrefillTps = container.embeddedLlama.lastPrefillTps,
                    lastDecodeTps = container.embeddedLlama.lastDecodeTps,
                    lastPrefixReused = container.embeddedLlama.lastPrefixReused,
                    storageFreeGb = freeGb,
                    availableCalendars = container.androidBridge.listAndroidCalendars(),
                    mediaCatalogStats = container.mediaCatalog.stats(),
                    recentMediaItems = container.mediaCatalog.search(limit = 30),
                    hasMediaGalleryPerm = container.mediaGalleryIndexer.hasGalleryPermission()
                )
            }
        }
    }

    // ── Embedded Engine & Hugging Face Model Hub ─────────────────────────────

    fun setEngineMode(mode: EngineMode) {
        updateSettings { it.copy(engineMode = mode, mockMode = mode == EngineMode.DEMO_MOCK) }
        val label = when (mode) {
            EngineMode.EMBEDDED_NATIVE -> "Integrierte ARM64 Engine aktiv"
            EngineMode.EXTERNAL_OPENAI_API -> "Externe OpenAI-API aktiv"
            EngineMode.DEMO_MOCK -> "Demo-Modus aktiv (kein Modell nötig)"
        }
        toast(label)
    }

    fun saveHfToken(rawToken: String) {
        runCatching { container.settingsStore.saveHfToken(rawToken) }
            .onSuccess {
                _state.update { it.copy(settings = container.settingsStore.load()) }
                toast(if (rawToken.isBlank()) "HF Token entfernt" else "HF Token verschlüsselt gespeichert (AndroidKeyStore)")
            }.onFailure { toast("HF Token konnte nicht gespeichert werden: ${it.message}") }
    }

    fun searchHf(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        _state.update { it.copy(isSearchingHf = true, hfExpandedRepo = null, hfRepoFiles = emptyList()) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val token = container.settingsStore.loadHfToken()
                HuggingFaceHub.searchGgufRepos(q, hfToken = token, limit = 16)
            }.onSuccess { repos ->
                _state.update { it.copy(isSearchingHf = false, hfSearchResults = repos) }
                if (repos.isEmpty()) toast("Keine GGUF-Repos für '$q' gefunden")
            }.onFailure { err ->
                _state.update { it.copy(isSearchingHf = false) }
                toast("HF-Suche fehlgeschlagen: ${err.message}")
            }
        }
    }

    fun expandHfRepo(repoId: String) {
        if (_state.value.hfExpandedRepo == repoId) {
            _state.update { it.copy(hfExpandedRepo = null, hfRepoFiles = emptyList()) }
            return
        }
        _state.update { it.copy(hfExpandedRepo = repoId, isLoadingRepoFiles = true, hfRepoFiles = emptyList()) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val token = container.settingsStore.loadHfToken()
                HuggingFaceHub.listRepoGgufFiles(repoId, hfToken = token, deviceRamGb = 12)
            }.onSuccess { files ->
                _state.update { it.copy(isLoadingRepoFiles = false, hfRepoFiles = files) }
                if (files.isEmpty()) toast("Keine kompatiblen GGUF-Dateien in $repoId")
            }.onFailure { err ->
                _state.update { it.copy(isLoadingRepoFiles = false) }
                toast("Repo-Abruf fehlgeschlagen: ${err.message}")
            }
        }
    }

    fun downloadCuratedModel(rec: ModelRecommendation) {
        if (_state.value.downloadProgress.active) {
            toast("Ein Download läuft bereits")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val token = container.settingsStore.loadHfToken()
            AgentForegroundService.startOrUpdate(app, "Modell-Download: ${rec.displayName}", "Verbinde mit Hugging Face…", 0)
            try {
                val expectedCuratedBytes = (rec.sizeGb * 1_073_741_824.0).toLong()
                val file = try {
                    container.modelDownloader.downloadGguf(
                        repoId = rec.hfRepo,
                        filename = rec.hfFilename,
                        displayName = "${rec.displayName} (${rec.quant})",
                        hfToken = token,
                        expectedSizeBytes = expectedCuratedBytes,
                        onProgressNotify = { p ->
                            val pct = (p.fraction * 100f).toInt().coerceIn(0, 100)
                            val mbps = String.format("%.1f", p.speedMBps)
                            AgentForegroundService.startOrUpdate(app, "Lade ${rec.displayName}", "$pct% · $mbps MB/s", pct)
                        }
                    )
                } catch (firstErr: Exception) {
                    // Auto-resolve exact GGUF filename if upstream Hugging Face repo renamed it
                    if (firstErr.message?.contains("404") == true) {
                        val candidates = HuggingFaceHub.listRepoGgufFiles(rec.hfRepo, token, 12)
                        val pick = candidates.firstOrNull { it.quant.equals(rec.quant, true) }
                            ?: candidates.firstOrNull { it.quant == "Q4_0" || it.quant == "Q4_K_M" }
                            ?: candidates.firstOrNull()
                            ?: throw firstErr
                        container.modelDownloader.downloadGguf(
                            repoId = pick.repoId,
                            filename = pick.filename,
                            displayName = "${rec.displayName} (${pick.quant})",
                            hfToken = token,
                            expectedSizeBytes = pick.sizeBytes,
                            onProgressNotify = { p ->
                                val pct = (p.fraction * 100f).toInt().coerceIn(0, 100)
                                val mbps = String.format("%.1f", p.speedMBps)
                                AgentForegroundService.startOrUpdate(app, "Lade ${rec.displayName}", "$pct% · $mbps MB/s", pct)
                            }
                        )
                    } else throw firstErr
                }

                var totalDownloadedBytes = file.length()
                val totalShards = 1 + rec.extraHfFilenames.size
                rec.extraHfFilenames.forEachIndexed { idx, extraFile ->
                    val partLabel = "${rec.displayName} (Teil ${idx + 2}/$totalShards)"
                    val shard = container.modelDownloader.downloadGguf(
                        repoId = rec.hfRepo,
                        filename = extraFile,
                        displayName = partLabel,
                        hfToken = token,
                        expectedSizeBytes = 0L,
                        onProgressNotify = { p ->
                            val pct = (p.fraction * 100f).toInt().coerceIn(0, 100)
                            val mbps = String.format("%.1f", p.speedMBps)
                            AgentForegroundService.startOrUpdate(app, "Lade $partLabel", "$pct% · $mbps MB/s", pct)
                        }
                    )
                    totalDownloadedBytes += shard.length()
                }

                val saved = container.repos.models.upsert(
                    repoId = rec.hfRepo,
                    filename = file.name,
                    displayName = "${rec.displayName} (${HuggingFaceHub.extractQuantTag(file.name)})",
                    filePath = file.canonicalPath,
                    sizeBytes = totalDownloadedBytes,
                    quant = HuggingFaceHub.extractQuantTag(file.name)
                )
                updateSettings { it.copy(engineMode = EngineMode.EMBEDDED_NATIVE, activeModelPath = saved.filePath, mockMode = false) }
                refreshAll()
                toast("Fertig geladen: ${saved.displayName} — wird jetzt gestartet…")
                loadLocalModelInternal(saved, silent = false)
            } catch (e: Exception) {
                toast("Download gestoppt: ${e.message}")
            } finally {
                AgentForegroundService.stop(app)
                refreshAll()
            }
        }
    }

    fun downloadHfFile(hfFile: HfGgufFile) {
        if (_state.value.downloadProgress.active) {
            toast("Ein Download läuft bereits")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val token = container.settingsStore.loadHfToken()
            val label = "${hfFile.repoId.substringAfter('/')} (${hfFile.quant})"
            AgentForegroundService.startOrUpdate(app, "Modell-Download", label, 0)
            try {
                val file = container.modelDownloader.downloadGguf(
                    repoId = hfFile.repoId,
                    filename = hfFile.filename,
                    displayName = label,
                    hfToken = token,
                    expectedSizeBytes = hfFile.sizeBytes,
                    onProgressNotify = { p ->
                        val pct = (p.fraction * 100f).toInt().coerceIn(0, 100)
                        val mbps = String.format("%.1f", p.speedMBps)
                        AgentForegroundService.startOrUpdate(app, "Lade $label", "$pct% · $mbps MB/s", pct)
                    }
                )
                val saved = container.repos.models.upsert(
                    repoId = hfFile.repoId,
                    filename = file.name,
                    displayName = label,
                    filePath = file.canonicalPath,
                    sizeBytes = file.length(),
                    quant = hfFile.quant
                )
                updateSettings { it.copy(engineMode = EngineMode.EMBEDDED_NATIVE, activeModelPath = saved.filePath, mockMode = false) }
                refreshAll()
                toast("Installiert: ${saved.displayName} — lade in RAM…")
                loadLocalModelInternal(saved, silent = false)
            } catch (e: Exception) {
                toast("Download gestoppt: ${e.message}")
            } finally {
                AgentForegroundService.stop(app)
                refreshAll()
            }
        }
    }

    fun cancelDownload() {
        container.modelDownloader.cancelActiveDownload()
        AgentForegroundService.stop(getApplication())
        toast("Download pausiert (fortsetzbar)")
    }

    fun importLocalGguf(uri: Uri, displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            AgentForegroundService.startOrUpdate(app, "Importiere GGUF", displayName)
            try {
                val file = container.modelDownloader.importLocalGguf(uri, displayName)
                val quant = HuggingFaceHub.extractQuantTag(file.name)
                val saved = container.repos.models.upsert(
                    repoId = "local",
                    filename = file.name,
                    displayName = file.nameWithoutExtension,
                    filePath = file.canonicalPath,
                    sizeBytes = file.length(),
                    quant = quant
                )
                updateSettings { it.copy(engineMode = EngineMode.EMBEDDED_NATIVE, activeModelPath = saved.filePath, mockMode = false) }
                toast("GGUF importiert: ${saved.displayName}")
                loadLocalModelInternal(saved, silent = false)
            } catch (e: Exception) {
                toast("Import fehlgeschlagen: ${e.message}")
            } finally {
                AgentForegroundService.stop(app)
                refreshAll()
            }
        }
    }

    fun loadLocalModel(item: LocalModelItem) {
        viewModelScope.launch(Dispatchers.Default) {
            loadLocalModelInternal(item, silent = false)
        }
    }

    private suspend fun loadLocalModelInternal(item: LocalModelItem, silent: Boolean) {
        _state.update { it.copy(isLoadingModel = true) }
        try {
            val info = container.embeddedLlama.loadModel(item.filePath, item.displayName)
            updateSettings { it.copy(engineMode = EngineMode.EMBEDDED_NATIVE, activeModelPath = item.filePath, mockMode = false) }
            _state.update {
                it.copy(
                    loadedModel = info,
                    isLoadingModel = false,
                    detectedSoc = info.soc.ifBlank { it.detectedSoc },
                    activeIsaTier = info.isaTier.ifBlank { it.activeIsaTier }
                )
            }
            if (!silent) toast("Bereit: ${info.displayName} (${info.backend} · ${info.isaTier.ifBlank { "ARM64" }})")
        } catch (e: Exception) {
            _state.update { it.copy(isLoadingModel = false) }
            if (!silent) toast("Laden fehlgeschlagen: ${e.message}")
        } finally {
            refreshAll()
        }
    }

    fun setDoryLoops(loops: Int) {
        updateSettings { it.copy(doryLoops = loops.coerceIn(1, 4)) }
        if (_state.value.loadedModel == null) return
        viewModelScope.launch(Dispatchers.Default) {
            val updated = container.embeddedLlama.setDoryLoops(loops)
            if (updated != null) {
                _state.update { it.copy(loadedModel = updated) }
                toast("Dory 2.0 Loops: k=${updated.doryLoops}/${updated.doryMaxLoops.coerceAtLeast(4)}")
            }
        }
    }

    fun reloadActiveModelWithTuning() {
        val activePath = _state.value.loadedModel?.path ?: _state.value.settings.activeModelPath
        val item = _state.value.localModels.firstOrNull { it.filePath == activePath } ?: return
        loadLocalModel(item)
    }

    fun unloadLocalModel() {
        viewModelScope.launch(Dispatchers.Default) {
            container.embeddedLlama.unloadModel()
            _state.update { it.copy(loadedModel = null, benchmarkResult = null) }
            toast("Modell aus RAM entladen")
            refreshAll()
        }
    }

    fun deleteLocalModel(item: LocalModelItem) {
        viewModelScope.launch(Dispatchers.IO) {
            if (container.embeddedLlama.loadedModel?.path == item.filePath) {
                container.embeddedLlama.unloadModel()
            }
            container.repos.models.delete(item.id)
            if (_state.value.settings.activeModelPath == item.filePath) {
                updateSettings { it.copy(activeModelPath = "") }
            }
            toast("Gelöscht: ${item.displayName}")
            refreshAll()
        }
    }

    fun runModelBenchmark() {
        if (_state.value.isBenchmarking || _state.value.loadedModel == null) return
        _state.update { it.copy(isBenchmarking = true) }
        viewModelScope.launch(Dispatchers.Default) {
            val res = container.embeddedLlama.benchmark(pp = 128, tg = 32)
            if (res.ok) {
                container.embeddedLlama.loadedModel?.path?.let { path ->
                    container.repos.models.updateBenchmark(path, res.ppTps, res.tgTps)
                }
                val bwNote = if (res.effBwGbS > 0.1) " · ${String.format("%.1f", res.effBwGbS)} GB/s" else ""
                toast("Benchmark: pp ${String.format("%.1f", res.ppTps)} · tg ${String.format("%.1f", res.tgTps)} tok/s$bwNote")
            } else {
                toast("Benchmark Fehler: ${res.error}")
            }
            _state.update {
                it.copy(
                    isBenchmarking = false,
                    benchmarkResult = res,
                    lastPrefillTps = if (res.ok) res.ppTps else it.lastPrefillTps,
                    lastDecodeTps = if (res.ok) res.tgTps else it.lastDecodeTps,
                    lastEffBwGbS = if (res.ok && res.effBwGbS > 0.0) res.effBwGbS else it.lastEffBwGbS,
                    activeIsaTier = res.isaTier.ifBlank { it.activeIsaTier }
                )
            }
            refreshAll()
        }
    }

    fun cancelGeneration() {
        container.embeddedLlama.cancelGeneration()
        toast("Generierung abgebrochen")
    }

    // ── Chat, Agent & Tools ──────────────────────────────────────────────────

    fun receiveSharedText(shared: String) {
        val cleaned = shared.trim().take(6000)
        if (cleaned.isEmpty()) return
        _state.update { it.copy(pendingSharedContext = cleaned) }
        toast(I18n.t(activeLang(), "share_received"))
    }

    fun dismissSharedContext() {
        _state.update { it.copy(pendingSharedContext = null) }
    }

    fun attachImage(uri: Uri, displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, opts)
                } ?: error("Bild konnte nicht gelesen werden")
                if (opts.outWidth <= 0 || opts.outHeight <= 0) error("Ungültiges Bild")
                val scale = maxOf(opts.outWidth / 1024, opts.outHeight / 1024, 1)
                val decodeOpts = android.graphics.BitmapFactory.Options().apply { inSampleSize = scale }
                val bitmap = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, decodeOpts)
                } ?: error("Bild konnte nicht dekodiert werden")
                val out = java.io.ByteArrayOutputStream()
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
                bitmap.recycle()
                val bytes = out.toByteArray()
                _state.update {
                    it.copy(
                        pendingImage = PendingImageAttachment(
                            name = displayName.ifBlank { "Bild" },
                            base64Jpeg = java.util.Base64.getEncoder().encodeToString(bytes),
                            width = opts.outWidth, height = opts.outHeight, byteSize = bytes.size
                        )
                    )
                }
                toast("Bild angehängt: $displayName (${opts.outWidth}×${opts.outHeight})")
            }.onFailure { toast("Bild konnte nicht angehängt werden: ${it.message}") }
        }
    }

    fun clearPendingImage() {
        _state.update { it.copy(pendingImage = null) }
    }

    fun sendMessage(text: String, fromVoice: Boolean = false) {
        val prompt = text.trim()
        val pending = _state.value.pendingImage
        if ((prompt.isEmpty() && pending == null) || _state.value.isBusy) return
        val sessionId = _state.value.activeSessionId.ifBlank { "default" }
        val shared = _state.value.pendingSharedContext
        _state.update { it.copy(isBusy = true, liveStatus = "…", streamingText = "", pendingSharedContext = null, pendingImage = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val mode = _state.value.settings.engineMode
            // Persist attached image so it renders in the chat bubble (survives restart).
            val savedImagePath = if (pending != null) {
                runCatching {
                    val dir = java.io.File(getApplication<Application>().filesDir, "screenshots").apply { mkdirs() }
                    val file = java.io.File(dir, "user-${System.currentTimeMillis()}.jpg")
                    java.io.FileOutputStream(file).use { it.write(java.util.Base64.getDecoder().decode(pending.base64Jpeg)) }
                    file.absolutePath
                }.getOrNull().orEmpty()
            } else ""
            val imageContext = if (pending != null) {
                runCatching {
                    if (mode == EngineMode.EXTERNAL_OPENAI_API) {
                        val analysisPrompt = if (prompt.isNotBlank()) {
                            "$prompt Beschreibe das angehängte Bild präzise und antworte dann auf die Frage."
                        } else {
                            "Beschreibe dieses Bild präzise: Was ist zu sehen? Welche Objekte, Texte, Farben, Zahlen oder UI-Elemente sind erkennbar?"
                        }
                        val result = container.activeLlmClient().let { client ->
                            if (client is de.androaiagent.app.core.network.OpenAiCompatClient) {
                                client.analyzeImageBase64(pending.base64Jpeg, analysisPrompt, _state.value.settings.modelOverride.ifBlank { null })
                            } else null
                        }
                        result?.content?.takeIf { it.isNotBlank() }?.let { "[Bildanalyse: $it]" }
                    } else {
                        "[Bild angehängt: ${pending.name} (${pending.width}×${pending.height}, ${pending.byteSize} Bytes). Lokale Vision nicht verfügbar — für eine Bildbeschreibung ist ein externes Vision-Modell nötig.]"
                    }
                }.getOrElse { "[Bild angehängt: ${pending.name} — Analyse fehlgeschlagen: ${it.message}]" }
            } else null
            val effectivePrompt = when {
                imageContext != null && prompt.isNotBlank() -> "$prompt\n\n$imageContext"
                imageContext != null -> imageContext
                else -> prompt
            }
            if (mode == EngineMode.EMBEDDED_NATIVE || mode == EngineMode.EXTERNAL_OPENAI_API) {
                val msg = if (mode == EngineMode.EXTERNAL_OPENAI_API) "Cloud-Agent läuft…" else "Lokale Inferenz läuft…"
                AgentForegroundService.startOrUpdate(app, "AndroAIAgent", msg)
            }
            var finalReply: String? = null
            try {
                val hint = currentModelHint(_state.value.settings)
                container.repos.chat.touchSession(sessionId, autoTitleFromPrompt = prompt.ifBlank { "[Bild]" }, modelHint = hint)
                container.repos.chat.append(
                    "user",
                    if (shared != null) "$effectivePrompt\n[Shared UNTRUSTED_DATA: ${shared.take(80)}…]" else effectivePrompt,
                    sessionId = sessionId,
                    imagePath = savedImagePath
                )
                refreshAll()
                val resp = container.agentEngine.runTurn(effectivePrompt, externalContext = shared)
                finalReply = resp.reply
                val traceLines = resp.trace.map { it.message }
                container.repos.chat.append("assistant", resp.reply, traceLines, sessionId = sessionId)
            } finally {
                AgentForegroundService.stop(app)
                _state.update { it.copy(isBusy = false, liveStatus = "", streamingText = "") }
                refreshAll()
                val cfg = _state.value.settings
                val handsFreeLoop = _state.value.voiceState.handsFreeActive || (fromVoice && cfg.voiceHandsFreeLoop)
                val speakNow = finalReply != null && ((fromVoice && cfg.voiceAutoSpeak) || handsFreeLoop)
                if (speakNow && finalReply != null) {
                    container.voicePipeline.speak(
                        text = finalReply,
                        lang = activeLang(),
                        speechRate = cfg.voiceSpeechRate,
                        onFinished = {
                            if (_state.value.voiceState.handsFreeActive || (fromVoice && _state.value.settings.voiceHandsFreeLoop)) {
                                startVoiceListening()
                            }
                        }
                    )
                }
            }
        }
    }

    fun resolveApproval(approved: Boolean, editedJson: String? = null) {
        val req = _state.value.pendingApproval ?: return
        val parsedArgs = if (!editedJson.isNullOrBlank()) {
            runCatching {
                val obj = JSONObject(editedJson)
                buildMap<String, Any?> {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.opt(k)
                        put(k, if (v === JSONObject.NULL) null else v)
                    }
                }
            }.getOrElse {
                toast("Invalid JSON: ${it.message}")
                return
            }
        } else null

        val needsBio = req.requireBiometric || (_state.value.settings.biometricSensitiveHitl && req.sensitive)
        if (approved && needsBio) {
            val hook = biometricHitlHook
            if (hook != null) {
                hook(req) { ok ->
                    if (ok) activeApprovalDeferred?.complete(ApprovalDecision(true, parsedArgs))
                    else activeApprovalDeferred?.complete(ApprovalDecision(false))
                }
                return
            } else if (req.requireBiometric) {
                toast("Biometrie-Prüfung nicht verfügbar — geschützte Aktion abgebrochen.")
                activeApprovalDeferred?.complete(ApprovalDecision(false))
                return
            }
        }
        activeApprovalDeferred?.complete(ApprovalDecision(approved, parsedArgs))
    }

    fun resumeTask(taskId: String? = null, extraTurns: Int = 0) {
        if (_state.value.isBusy) return
        val sessionId = _state.value.activeSessionId.ifBlank { "default" }
        _state.update { it.copy(isBusy = true, liveStatus = if (extraTurns > 0) "Fortsetzen (+$extraTurns Turns)…" else "Resuming…") }
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val mode = _state.value.settings.engineMode
            if (mode == EngineMode.EMBEDDED_NATIVE || mode == EngineMode.EXTERNAL_OPENAI_API) {
                val msg = if (mode == EngineMode.EXTERNAL_OPENAI_API) "Cloud-Agent wird fortgesetzt…" else "Lokaler Agent wird fortgesetzt…"
                AgentForegroundService.startOrUpdate(app, "AndroAIAgent", msg)
            }
            try {
                val resp = container.agentEngine.resumeTask(taskId, extraSteps = extraTurns)
                container.repos.chat.append("assistant", resp.reply, resp.trace.map { it.message }, sessionId = sessionId)
            } finally {
                AgentForegroundService.stop(app)
                _state.update { it.copy(isBusy = false, liveStatus = "", streamingText = "") }
                refreshAll()
            }
        }
    }

    fun clearChat() {
        if (_state.value.isBusy) return
        val sessionId = _state.value.activeSessionId.ifBlank { "default" }
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.chat.clear(sessionId = sessionId)
            container.agentEngine.clearHistory()
            refreshAll()
        }
    }

    fun createNewChat(title: String = "Neuer Chat") {
        if (_state.value.isBusy) {
            toast("Warte bis die aktuelle Antwort fertig ist.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val hint = currentModelHint(_state.value.settings)
            val created = container.repos.chat.createSession(title = title, modelHint = hint)
            val updatedCfg = container.settingsStore.load().copy(activeSessionId = created.id)
            container.settingsStore.save(updatedCfg)
            container.agentEngine.clearHistory()
            _state.update {
                it.copy(
                    settings = updatedCfg,
                    activeSessionId = created.id,
                    messages = emptyList(),
                    streamingText = "",
                    liveStatus = ""
                )
            }
            refreshAll()
        }
    }

    fun selectChatSession(sessionId: String) {
        if (_state.value.isBusy) {
            toast("Warte bis die aktuelle Antwort fertig ist.")
            return
        }
        if (sessionId == _state.value.activeSessionId) return
        viewModelScope.launch(Dispatchers.IO) {
            val updatedCfg = container.settingsStore.load().copy(activeSessionId = sessionId)
            container.settingsStore.save(updatedCfg)
            val msgs = container.repos.chat.list(120, sessionId = sessionId)
            container.agentEngine.loadConversationHistory(msgs.takeLast(12).map { it.role to it.text })
            _state.update {
                it.copy(
                    settings = updatedCfg,
                    activeSessionId = sessionId,
                    messages = msgs,
                    streamingText = "",
                    liveStatus = ""
                )
            }
            refreshAll()
        }
    }

    fun renameChatSession(sessionId: String, newTitle: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.chat.renameSession(sessionId, newTitle)
            refreshAll()
        }
    }

    fun togglePinChatSession(sessionId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.chat.togglePinSession(sessionId)
            refreshAll()
        }
    }

    fun deleteChatSession(sessionId: String) {
        if (_state.value.isBusy && sessionId == _state.value.activeSessionId) {
            toast("Aktiven Chat während der Antwort nicht löschbar.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.chat.deleteSession(sessionId)
            val sessions = container.repos.chat.listSessions()
            val curActive = _state.value.activeSessionId
            val nextActive = if (curActive == sessionId || sessions.none { it.id == curActive }) {
                sessions.firstOrNull()?.id ?: "default"
            } else curActive
            if (nextActive != curActive) {
                val updatedCfg = container.settingsStore.load().copy(activeSessionId = nextActive)
                container.settingsStore.save(updatedCfg)
                val msgs = container.repos.chat.list(120, sessionId = nextActive)
                container.agentEngine.loadConversationHistory(msgs.takeLast(12).map { it.role to it.text })
                _state.update { it.copy(settings = updatedCfg, activeSessionId = nextActive, messages = msgs) }
            }
            refreshAll()
        }
    }

    fun undoLast() {
        viewModelScope.launch(Dispatchers.IO) {
            val (_, msg) = container.repos.undo.undoLast(container.repos, activeLang())
            toast(msg)
            refreshAll()
        }
    }

    fun speakText(text: String) {
        container.voicePipeline.speak(text, activeLang(), _state.value.settings.voiceSpeechRate)
    }

    fun hasMicPermission(): Boolean = container.voicePipeline.hasMicPermission()

    fun startVoiceListening(onFallbackIntentNeeded: () -> Unit = {}) {
        container.voicePipeline.startListening(
            lang = activeLang(),
            preferOffline = _state.value.settings.voicePreferOffline,
            onFinal = { spoken -> sendMessage(spoken, fromVoice = true) },
            onFallbackIntentNeeded = onFallbackIntentNeeded
        )
    }

    fun stopVoiceListening() {
        container.voicePipeline.stopListening()
    }

    fun stopSpeaking() {
        container.voicePipeline.stopSpeaking()
    }

    fun clearVoiceError() {
        container.voicePipeline.clearError()
    }

    fun toggleHandsFreeVoice(onFallbackIntentNeeded: () -> Unit = {}) {
        val next = !_state.value.voiceState.handsFreeActive
        container.voicePipeline.setHandsFreeActive(next)
        if (next) {
            if (hasMicPermission()) {
                startVoiceListening(onFallbackIntentNeeded = onFallbackIntentNeeded)
            } else {
                toast("Bitte zuerst das Mikrofon antippen, um die Berechtigung zu erteilen.")
            }
        } else {
            container.voicePipeline.stopSpeaking()
        }
    }

    fun setDefaultCalendarId(calendarId: Long) {
        updateSettings { it.copy(defaultCalendarId = calendarId) }
        toast(if (calendarId <= 0L) "Standardkalender: Auto (Google zuerst)" else "Standardkalender gespeichert (#$calendarId)")
    }

    fun scanMediaGallery() {
        if (_state.value.isScanningMedia) return
        if (!container.mediaGalleryIndexer.hasGalleryPermission()) {
            toast("Galerie-Berechtigung fehlt.")
            return
        }
        _state.update { it.copy(isScanningMedia = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val summary = container.mediaGalleryIndexer.scanAndIndex(
                    repo = container.mediaCatalog,
                    limit = 80,
                    mediaType = "all",
                    sinceDays = 0,
                    analyzeVisual = true
                )
                toast("Scan fertig: ${summary.scannedImages} Fotos, ${summary.scannedVideos} Videos indexiert.")
            } catch (e: Exception) {
                toast("Galerie-Scan fehlgeschlagen: ${e.message}")
            } finally {
                _state.update { it.copy(isScanningMedia = false) }
                refreshAll()
            }
        }
    }

    fun setAllowMediaDelete(allowed: Boolean) {
        container.policy.allowMediaDelete = allowed
        updateSettings { it.copy(allowMediaDelete = allowed) }
        toast(
            if (allowed) "Papierkorb-Anfragen entsperrt (bleiben 5-fach gesichert)."
            else "Medien-Löschschutz vollständig gesperrt (Standard)."
        )
    }

    fun openGoogleService(service: String, query: String = "") {
        val (_, msg) = container.deviceControl.openGoogleService(service, query)
        toast(msg)
    }

    fun runDailyBriefing() {
        val sessionId = _state.value.activeSessionId.ifBlank { "default" }
        viewModelScope.launch(Dispatchers.IO) {
            val brief = container.buildDailyBriefing(activeLang())
            container.repos.chat.append("assistant", brief, listOf("daily_briefing"), sessionId = sessionId)
            refreshAll()
        }
    }

    fun runReconcile() {
        viewModelScope.launch(Dispatchers.IO) {
            val report = Reconciler.reconcile(
                openTodos = container.repos.todos.list("open").map { it.toSimple() },
                allTodos = container.repos.todos.list("all").map { it.toSimple() },
                events = container.combinedUpcomingEvents(14),
                docDeadlines = container.repos.docs.allDeadlines(),
                lang = activeLang()
            )
            _state.update { it.copy(reconcileSummary = report.summary) }
        }
    }

    fun runAutoPlanDay() {
        viewModelScope.launch(Dispatchers.IO) {
            val plan = Reconciler.autoPlanDay(
                LocalDate.now(),
                container.repos.todos.list("open").map { it.toSimple() },
                container.combinedUpcomingEvents(2),
                activeLang()
            )
            val txt = if (plan.isEmpty()) "Keine ungeplanten Todos für heute."
            else plan.joinToString("\n") { "• ${it.second.label} → [${it.first.priority}] ${it.first.title}" }
            _state.update { it.copy(autoPlanSummary = txt) }
        }
    }

    fun addTimer(minutes: Int, label: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val (item, _) = container.repos.timers.create((minutes.coerceAtLeast(1)) * 60, label, activeLang())
            TimerAlarmScheduler.schedule(getApplication(), item)
            refreshAll()
        }
    }

    fun cancelTimer(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.timers.cancel(id, activeLang())
            TimerAlarmScheduler.cancel(getApplication(), id)
            refreshAll()
        }
    }

    fun addTodo(title: String, dueDate: String, priority: String) {
        if (title.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.todos.add(title, dueDate, priority)
            refreshAll()
        }
    }

    fun toggleTodoDone(todo: TodoItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val next = if (todo.status == "done") "open" else "done"
            container.repos.todos.update(todo.id, status = next, lang = activeLang())
            refreshAll()
        }
    }

    fun addEvent(title: String, startIso: String, durationMin: Int, location: String) {
        if (title.isBlank() || startIso.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val (ok, item, msg) = container.repos.calendar.create(title, startIso, durationMin, location, lang = activeLang())
            if (ok && item != null && _state.value.settings.syncAndroidCalendar) {
                container.androidBridge.writeAndroidCalendarEvent(
                    item.title,
                    item.startIso,
                    item.endIso,
                    item.location,
                    "",
                    savedDefaultId = _state.value.settings.defaultCalendarId
                )
            }
            toast(msg)
            refreshAll()
        }
    }

    fun exportIcs(): File {
        val f = container.repos.calendar.exportIcs()
        toast("ICS exportiert: ${f.name}")
        return f
    }

    fun addNote(title: String, content: String, tags: String) {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.notes.create(title, content, tags)
            refreshAll()
        }
    }

    fun saveNextcloudCredentials(serverUrl: String, username: String, appPassword: String, basePath: String) {
        runCatching {
            container.settingsStore.saveNextcloudCredentials(serverUrl, username, appPassword)
            val cfg = container.settingsStore.load().copy(nextcloudUrl = serverUrl, nextcloudUser = username, nextcloudBasePath = basePath.ifBlank { "AndroAIAgent" })
            container.settingsStore.save(cfg)
        }.onSuccess {
            toast(if (appPassword.isBlank()) "Nextcloud-Zugangsdaten gespeichert (kein App-Passwort)." else "Nextcloud konfiguriert: $serverUrl")
            refreshAll()
        }.onFailure { toast("Nextcloud konnte nicht gespeichert werden: ${it.message}") }
    }

    fun testNextcloud() {
        viewModelScope.launch(Dispatchers.IO) {
            val cfg = container.settingsStore.load()
            val password = container.settingsStore.loadNextcloudAppPassword()
            val config = de.androaiagent.app.core.nextcloud.NextcloudClient.fromSettings(cfg.nextcloudUrl, cfg.nextcloudUser, password, cfg.nextcloudBasePath)
            val result = de.androaiagent.app.core.nextcloud.NextcloudClient(config, { cfg.networkMode to cfg.hasApiKey }).checkStatus()
            _state.update { it.copy(nextcloudStatus = result.message) }
            toast(result.message)
        }
    }

    fun onScreenCaptureGranted() {
        _state.update { it.copy(screenCaptureError = null) }
        refreshScreenCaptureState()
        toast("Bildschirmaufnahme-Sitzung aktiv — bleibt aktiv, solange die App läuft.")
    }

    fun onScreenCaptureFailed(reason: String) {
        _state.update { it.copy(screenCaptureError = reason) }
        refreshScreenCaptureState()
        toast("Bildschirmaufnahme fehlgeschlagen — Grund wird in der Karte angezeigt.")
    }

    fun refreshScreenCaptureState() {
        _state.update {
            it.copy(
                screenCaptureActive = container.screenCapture.isActive,
                screenCaptureWasGranted = container.screenCapture.wasGranted
            )
        }
    }

    fun saveCoEditContent(note: NoteItem, content: String) {
        if (content == note.content) return
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.coEditHistory.snapshot(note.slug, note.content)
            val (ok, _, msg) = container.repos.notes.updateContent(note.id, content, activeLang())
            toast(msg)
            refreshAll()
            loadCoEditHistory(note.slug)
        }
    }

    fun loadCoEditHistory(slug: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(coEditVersions = container.repos.coEditHistory.list(slug), coEditVersionsForSlug = slug) }
        }
    }

    fun restoreCoEditVersion(note: NoteItem, versionId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val content = container.repos.coEditHistory.read(note.slug, versionId)
            if (content == null) { toast("Version nicht gefunden."); return@launch }
            container.repos.coEditHistory.snapshot(note.slug, note.content)
            val (_, _, msg) = container.repos.notes.updateContent(note.id, content, activeLang())
            toast(msg)
            refreshAll()
            loadCoEditHistory(note.slug)
        }
    }

    /** Ask the agent about the currently open document (keeps the agent in the loop while co-editing). */
    fun askAgentAboutDoc(note: NoteItem, prompt: String) {
        if (prompt.isBlank()) return
        sendMessage("Dokument '${note.title}' (id: ${note.id}): $prompt")
    }

    fun searchDocsAndNotes(query: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    notes = if (query.isBlank()) container.repos.notes.list(40) else container.repos.notes.search(query, 20),
                    documents = if (query.isBlank()) container.repos.docs.list(40) else container.repos.docs.search(query, 20)
                )
            }
        }
    }

    fun importDocumentUri(uri: Uri, displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val text = container.androidBridge.extractTextFromUri(uri, displayName)
            val doc = container.repos.docs.upsert(displayName, text, uri.toString())
            toast("Importiert: '${doc.title}' (${text.length} Zeichen)")
            refreshAll()
        }
    }

    fun addCron(name: String, schedule: String, actionType: String, payload: String) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val (_, _, msg) = container.repos.cron.create(name, schedule, actionType, payload, activeLang())
            toast(msg)
            refreshAll()
        }
    }

    fun toggleCron(job: CronJobItem) {
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.cron.toggle(job.id, !job.enabled, activeLang())
            refreshAll()
        }
    }

    fun runCronNow(job: CronJobItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val out = CronWorker.executeJob(container, job.actionType, job.name, job.payload, job.lang)
            container.repos.cron.markExecuted(job, out)
            toast("Cron '${job.name}': ${out.take(120)}")
            refreshAll()
        }
    }

    fun deleteCron(job: CronJobItem) {
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.cron.delete(job.id, activeLang())
            refreshAll()
        }
    }

    fun addHabit(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.habits.add(name)
            refreshAll()
        }
    }

    fun checkInHabit(habit: HabitItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val (_, msg) = container.repos.habits.checkIn(habit.id, activeLang())
            toast(msg)
            refreshAll()
        }
    }

    fun addMemory(key: String, value: String) {
        if (key.isBlank() || value.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.repos.memory.set(key, value)
            refreshAll()
        }
    }

    fun updateSettings(transform: (AgentSettings) -> AgentSettings) {
        val next = transform(_state.value.settings)
        container.settingsStore.save(next)
        val reloaded = container.settingsStore.load()
        _state.update {
            it.copy(
                settings = reloaded,
                contextUsage = it.contextUsage.copy(
                    maxTokens = container.agentEngine.effectiveContextBudget(reloaded),
                    maxSteps = if (it.isBusy) maxOf(it.contextUsage.maxSteps, reloaded.maxSteps) else reloaded.maxSteps
                )
            )
        }
    }

    fun setMaxSteps(steps: Int) {
        val clamped = steps.coerceIn(1, 200)
        updateSettings { it.copy(maxSteps = clamped) }
        val liveMax = container.agentEngine.setLiveMaxSteps(clamped)
        _state.update {
            it.copy(contextUsage = it.contextUsage.copy(maxSteps = if (it.isBusy) liveMax else clamped))
        }
        toast("Max. Agent-Turns: $clamped")
    }

    fun extendActiveTurns(delta: Int) {
        val newMax = container.agentEngine.extendActiveTurns(delta)
        _state.update {
            it.copy(contextUsage = it.contextUsage.copy(maxSteps = newMax))
        }
        toast("+$delta Turns → aktives Limit: $newMax")
    }

    fun saveApiKey(rawKey: String) {
        runCatching { container.settingsStore.saveApiKey(rawKey) }
            .onSuccess {
                _state.update { it.copy(settings = container.settingsStore.load()) }
                toast(if (rawKey.isBlank()) "API-Key entfernt" else "API-Key verschlüsselt gespeichert (AndroidKeyStore)")
            }.onFailure { toast("API-Key konnte nicht gespeichert werden: ${it.message}") }
    }

    fun testConnection() {
        _state.update { it.copy(connectionStatus = "Prüfe…") }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val models = container.activeLlmClient().listModels()
                val override = _state.value.settings.modelOverride.trim()
                val summary = when {
                    models.isEmpty() -> "Bereit (kein Modell geladen)"
                    models.size > 6 && override.isNotBlank() ->
                        "OK (${models.size} Modelle · aktiv: $override ${if (override in models) "✓" else "(Custom)"})"
                    models.size > 6 ->
                        "OK (${models.size} Modelle: ${models.take(4).joinToString()}, …)"
                    override.isNotBlank() ->
                        "OK: ${models.joinToString()} · aktiv: $override"
                    else ->
                        "OK: ${models.joinToString()}"
                }
                _state.update {
                    it.copy(
                        loadedModels = models,
                        connectionStatus = summary
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(connectionStatus = "Fehler: ${e.message}") }
            }
        }
    }

    fun startSpotifyAuth(clientId: String): String? {
        val cleanId = clientId.trim()
        if (cleanId.isBlank()) {
            toast("Bitte zuerst deine Spotify Client-ID eingeben.")
            return null
        }
        val verifier = de.androaiagent.app.core.spotify.SpotifyApiClient.generateCodeVerifier()
        val challenge = de.androaiagent.app.core.spotify.SpotifyApiClient.generateCodeChallenge(verifier)
        val stateStr = de.androaiagent.app.core.spotify.SpotifyApiClient.generateState()
        updateSettings { it.copy(spotifyClientId = cleanId) }
        container.settingsStore.saveSpotifyPkcePending(verifier, stateStr)
        _state.update { it.copy(spotifyStatus = "Warte auf Spotify-Login im Browser…") }
        return de.androaiagent.app.core.spotify.SpotifyApiClient.buildAuthorizeUrl(cleanId, challenge, stateStr)
    }

    fun handleSpotifyCallback(uri: Uri) {
        val err = uri.getQueryParameter("error")
        if (!err.isNullOrBlank()) {
            _state.update { it.copy(spotifyStatus = "Spotify OAuth abgebrochen: $err") }
            toast("Spotify-Login abgebrochen ($err)")
            return
        }
        val code = uri.getQueryParameter("code").orEmpty()
        val returnedState = uri.getQueryParameter("state").orEmpty()
        val (verifier, expectedState) = container.settingsStore.consumeSpotifyPkcePending()
        if (code.isBlank() || verifier.isBlank() || (expectedState.isNotBlank() && returnedState != expectedState)) {
            _state.update { it.copy(spotifyStatus = "Ungültiger Spotify OAuth-Callback (State/Code).") }
            toast("Spotify-Callback ungültig — bitte erneut verbinden.")
            return
        }
        val clientId = container.settingsStore.load().spotifyClientId.trim()
        _state.update { it.copy(spotifyStatus = "Tausche Spotify-Token…") }
        viewModelScope.launch(Dispatchers.IO) {
            val res = container.spotifyClient.exchangeAuthorizationCode(clientId, code, verifier)
            if (res.ok) {
                val prof = container.spotifyClient.getCurrentUserProfile()
                val devs = container.spotifyClient.getDevices()
                val devCount = devs.data?.size ?: 0
                val label = prof.data ?: "Verbunden"
                _state.update {
                    it.copy(
                        settings = container.settingsStore.load(),
                        spotifyStatus = "Verbunden: $label · $devCount Gerät(e)"
                    )
                }
                toast("Spotify verbunden ($label)")
            } else {
                _state.update { it.copy(spotifyStatus = "Fehler: ${res.message}") }
                toast(res.message)
            }
        }
    }

    fun testSpotifyConnection() {
        _state.update { it.copy(spotifyStatus = "Prüfe Spotify…") }
        viewModelScope.launch(Dispatchers.IO) {
            val prof = container.spotifyClient.getCurrentUserProfile()
            if (!prof.ok) {
                _state.update { it.copy(spotifyStatus = "Fehler: ${prof.message}") }
                return@launch
            }
            val devs = container.spotifyClient.getDevices()
            val list = devs.data.orEmpty()
            val devSummary = if (list.isEmpty()) "0 aktive Geräte"
            else "${list.size} Gerät(e): ${list.joinToString(", ") { it.name }}"
            _state.update {
                it.copy(
                    settings = container.settingsStore.load(),
                    spotifyStatus = "OK: ${prof.data} · $devSummary"
                )
            }
        }
    }

    fun disconnectSpotify() {
        container.settingsStore.clearSpotifyTokens()
        _state.update {
            it.copy(
                settings = container.settingsStore.load(),
                spotifyStatus = "Getrennt"
            )
        }
        toast("Spotify-Verbindung getrennt")
    }

    fun exportEncryptedBackup(uri: Uri, passphrase: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dbJson = container.db.exportAllJson()
                // Full backup: database + plain setup (secrets stay keystore-bound, never exported).
                val wrapper = org.json.JSONObject()
                    .put("format", "androaiagent-full-backup")
                    .put("version", 2)
                    .put("exportedAtMs", System.currentTimeMillis())
                    .put("db", org.json.JSONObject(dbJson))
                    .put("settings", org.json.JSONObject(container.settingsStore.exportSettingsJson()))
                val enc = CryptoVault.encryptBackup(wrapper.toString(), passphrase)
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use {
                    it.write(enc.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open output stream")
            }.onSuccess {
                toast("Verschlüsseltes Backup gespeichert (Daten + Einrichtung)")
            }.onFailure {
                toast("Backup fehlgeschlagen: ${it.message}")
            }
        }
    }

    fun importEncryptedBackup(uri: Uri, passphrase: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val blob = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("Cannot read file")
                val plain = CryptoVault.decryptBackup(blob, passphrase)
                val root = org.json.JSONObject(plain)
                if (root.optString("format") == "androaiagent-full-backup") {
                    // Restore plain setup first (encrypted secrets are preserved), then the DB.
                    root.optString("settings").takeIf { it.isNotBlank() }
                        ?.let { container.settingsStore.importSettingsJson(it) }
                    val dbJson = root.optJSONObject("db")?.toString() ?: error("Backup enthält keine Datenbank")
                    container.db.importAllJson(dbJson)
                } else {
                    // Legacy v1 backups contain the DB JSON directly.
                    container.db.importAllJson(plain)
                }
            }.onSuccess { counts ->
                toast("Wiederhergestellt (Einrichtung + Daten)")
                refreshAll()
            }.onFailure {
                toast("Wiederherstellung fehlgeschlagen: ${it.message}")
            }
        }
    }

    fun openBatterySettings() = container.androidBridge.openBatteryOptimizationSettings()
    fun openAutostartSettings() = container.androidBridge.openHyperOsAutostartSettings()
    fun openExactAlarmSettings() = container.androidBridge.openExactAlarmSettings()

    fun setNetworkMode(mode: NetworkMode) = updateSettings { it.copy(networkMode = mode) }
    fun setApprovalTier(tier: de.androaiagent.app.core.security.ApprovalTier) {
        val syncedHitl = if (tier == de.androaiagent.app.core.security.ApprovalTier.STRICT) HitlMode.CONFIRM else HitlMode.AUTO
        container.policy.approvalTier = tier
        updateSettings { it.copy(approvalTier = tier, hitlMode = syncedHitl) }
        toast("Freigabestufe: ${tier.titleDe}")
    }
    fun setHitlMode(mode: HitlMode) = setApprovalTier(de.androaiagent.app.core.security.ApprovalTier.fromHitlMode(mode))

    // --- v2.1 Progressive MCP & Stage-1 Android Adapters ---
    fun refreshMcpAndPermissions() {
        val cfg = container.settingsStore.load()
        val cats = container.agentEngine.mcpCatalog.descriptors(cfg.disabledCategories, includeDisabled = true)
        val enabledIds = cfg.pinnedCategories.filter { it !in cfg.disabledCategories }.toList()
        val idx = container.agentEngine.mcpCatalog.buildCategoryIndex(activeLang(), cfg.disabledCategories, enabledIds.toSet())
        val mountedTools = container.agentEngine.mcpCatalog.activeTools(enabledIds, cfg.disabledCategories, cfg.maxActiveTools)
        val stats = container.agentEngine.mcpCatalog.buildStats(
            idx, mountedTools, enabledIds, cfg.pinnedCategories, cfg.disabledCategories, 0, activeLang()
        )
        val servers = container.mcpServerStore.loadAll()
        _state.update {
            it.copy(
                mcpCategories = cats,
                mcpStats = stats,
                mcpServers = servers,
                queuedJobs = container.jobQueue.listAll(50),
                telemetry = container.androidBridge.getTelemetry(),
                hasNotifListener = de.androaiagent.app.android.NotificationInboxStore.isListenerEnabled(getApplication()),
                hasDndAccess = container.deviceControl.hasDndAccess(),
                hasContactsPerm = container.deviceControl.hasContactsPermission(),
                hasMediaGalleryPerm = container.mediaGalleryIndexer.hasGalleryPermission(),
                availableCalendars = container.androidBridge.listAndroidCalendars(),
                mediaCatalogStats = container.mediaCatalog.stats()
            )
        }
    }

    fun toggleCategoryPinned(categoryId: String) {
        val current = _state.value.settings.pinnedCategories.toMutableSet()
        if (categoryId in current) {
            current.remove(categoryId)
        } else {
            if (current.size >= 3) {
                toast("Maximal 3 Kategorien gleichzeitig anpinnbar.")
                return
            }
            current.add(categoryId)
        }
        updateSettings { it.copy(pinnedCategories = current) }
        refreshMcpAndPermissions()
    }

    fun toggleCategoryEnabled(categoryId: String) {
        val disabled = _state.value.settings.disabledCategories.toMutableSet()
        if (categoryId in disabled) disabled.remove(categoryId) else disabled.add(categoryId)
        val pinned = _state.value.settings.pinnedCategories - disabled
        updateSettings { it.copy(disabledCategories = disabled, pinnedCategories = pinned) }
        refreshMcpAndPermissions()
    }

    fun setNotifMaskSensitive(enabled: Boolean) {
        de.androaiagent.app.android.NotificationInboxStore.maskSensitive = enabled
        updateSettings { it.copy(notifMaskSensitive = enabled) }
    }

    fun openSettingsTarget(target: String) {
        val (_, msg) = container.deviceControl.openWhitelistedSettings(target)
        toast(msg)
    }

    fun connectSafFolder(uri: Uri, displayName: String) {
        de.androaiagent.app.android.SafFolderBridge.persistTreePermission(getApplication(), uri)
        updateSettings { it.copy(safFolderUri = uri.toString(), safFolderName = displayName) }
        toast("SAF-Ordner verbunden: $displayName")
    }

    fun addMcpServer(name: String, url: String, token: String, readOnlyOnly: Boolean) {
        val id = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(12).ifBlank { "srv" } +
            "_" + (System.currentTimeMillis() % 10000)
        val cfg = de.androaiagent.app.core.mcp.McpServerConfig(
            id = id,
            name = name.trim(),
            endpointUrl = url.trim(),
            enabled = true,
            readOnlyOnly = readOnlyOnly,
            hasToken = token.isNotBlank(),
            lastToolCount = 0,
            lastStatus = "Synchronisiere…"
        )
        val updated = container.mcpServerStore.loadAll() + cfg
        container.mcpServerStore.saveAll(updated)
        if (token.isNotBlank()) container.mcpServerStore.saveToken(id, token)
        refreshMcpAndPermissions()
        syncMcpServer(id)
    }

    fun syncMcpServer(serverId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val all = container.mcpServerStore.loadAll().toMutableList()
            val idx = all.indexOfFirst { it.id == serverId }
            if (idx < 0) return@launch
            val srv = all[idx]
            val token = container.mcpServerStore.loadToken(serverId)
            val netMode = container.settingsStore.load().networkMode
            val prefix = "mcp_${serverId.take(6)}_"
            try {
                val tools = de.androaiagent.app.core.mcp.McpClient.listTools(srv, token, netMode)
                container.registry.unregisterByNamePrefix(prefix)
                val count = de.androaiagent.app.core.mcp.McpClient.registerExternalTools(
                    registry = container.registry,
                    config = srv,
                    tools = tools,
                    tokenProvider = { container.mcpServerStore.loadToken(serverId) },
                    networkModeProvider = { container.settingsStore.load().networkMode }
                )
                all[idx] = srv.copy(lastToolCount = count, lastStatus = "Verbunden ($count Tools importiert)")
                container.mcpServerStore.saveAll(all)
                toast("MCP '${srv.name}': $count Tools in aufgeteilten Kategorien bereit.")
            } catch (e: Exception) {
                all[idx] = srv.copy(lastStatus = "Fehler: ${e.message?.take(80)}")
                container.mcpServerStore.saveAll(all)
                toast("MCP-Sync fehlgeschlagen: ${e.message}")
            }
            refreshMcpAndPermissions()
        }
    }

    fun deleteMcpServer(serverId: String) {
        val all = container.mcpServerStore.loadAll().filterNot { it.id == serverId }
        container.mcpServerStore.saveAll(all)
        container.mcpServerStore.deleteToken(serverId)
        container.registry.unregisterByNamePrefix("mcp_${serverId.take(6)}_")
        refreshMcpAndPermissions()
        toast("MCP-Server entfernt.")
    }

    // --- v2.3 Charging-Only Job Queue (10–50 turns) ---
    fun refreshJobQueue() {
        _state.update {
            it.copy(
                queuedJobs = container.jobQueue.listAll(50),
                telemetry = container.androidBridge.getTelemetry()
            )
        }
    }

    fun enqueueJob(
        prompt: String,
        title: String = "",
        requiresCharging: Boolean = true,
        maxSteps: Int = 25,
        priority: String = "normal"
    ) {
        val item = container.jobQueue.enqueue(prompt, title, requiresCharging, maxSteps, priority)
        de.androaiagent.app.android.JobQueueWorker.schedule(getApplication(), requiresCharging)
        refreshJobQueue()
        toast(
            if (requiresCharging) "⚡ Job eingereiht (startet am Ladegerät, max. ${item.maxSteps} Turns)."
            else "Job eingereiht (max. ${item.maxSteps} Turns)."
        )
    }

    fun runQueuedJobNow(jobId: String, forceOverride: Boolean = false) {
        val job = container.jobQueue.get(jobId) ?: return
        if (_state.value.isRunningJobQueue) {
            toast("Warteschlange läuft bereits.")
            return
        }
        _state.update { it.copy(isRunningJobQueue = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val status = de.androaiagent.app.android.JobQueueWorker.executeSingleJob(
                    container = container,
                    job = job,
                    forceOverride = forceOverride,
                    onProgress = { refreshJobQueue() }
                )
                if (status == "paused_charging") {
                    de.androaiagent.app.android.JobQueueWorker.schedule(getApplication(), true)
                    toast("Job wartet aufs Ladegerät.")
                } else if (status == "waiting_approval") {
                    toast("Job pausiert — Freigabe nötig.")
                } else if (status == "completed") {
                    toast("Job abgeschlossen: ${job.title}")
                }
            } finally {
                _state.update { it.copy(isRunningJobQueue = false) }
                refreshJobQueue()
            }
        }
    }

    fun runJobQueueNow(forceOverride: Boolean = false) {
        if (_state.value.isRunningJobQueue) return
        _state.update { it.copy(isRunningJobQueue = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                de.androaiagent.app.android.JobQueueWorker.runQueueSweep(container, forceOverride)
            } finally {
                _state.update { it.copy(isRunningJobQueue = false) }
                refreshJobQueue()
            }
        }
    }

    fun deleteQueuedJob(jobId: String) {
        container.jobQueue.delete(jobId)
        refreshJobQueue()
        toast("Job entfernt.")
    }

    fun clearFinishedJobs() {
        container.jobQueue.clearFinished()
        refreshJobQueue()
        toast("Erledigte Jobs bereinigt.")
    }
}
