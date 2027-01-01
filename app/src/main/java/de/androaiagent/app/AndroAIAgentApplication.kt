package de.androaiagent.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import de.androaiagent.app.android.AndroidSystemBridge
import de.androaiagent.app.android.CronWorker
import de.androaiagent.app.android.DeviceControlAdapter
import de.androaiagent.app.android.MediaControllerAdapter
import de.androaiagent.app.android.MediaGalleryIndexer
import de.androaiagent.app.android.NotificationChannels
import de.androaiagent.app.android.NotificationInboxStore
import de.androaiagent.app.android.VoicePipelineManager
import de.androaiagent.app.core.agent.AgentEngine
import de.androaiagent.app.core.agent.ApprovalDecision
import de.androaiagent.app.core.agent.ApprovalRequest
import de.androaiagent.app.core.agent.CalendarHelpers
import de.androaiagent.app.core.agent.McpStatsSnapshot
import de.androaiagent.app.core.agent.Reconciler
import de.androaiagent.app.core.agent.SimpleEvent
import de.androaiagent.app.core.agent.ToolRegistry
import de.androaiagent.app.core.agent.TraceEvent
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.config.SettingsStore
import de.androaiagent.app.core.inference.EmbeddedLlamaClient
import de.androaiagent.app.core.mcp.McpServerStore
import de.androaiagent.app.core.models.ModelDownloadManager
import de.androaiagent.app.core.network.LlmClient
import de.androaiagent.app.core.network.LocalDemoMockClient
import de.androaiagent.app.core.network.OpenAiCompatClient
import de.androaiagent.app.core.security.PolicyEngine
import de.androaiagent.app.data.AgentDatabase
import de.androaiagent.app.data.AgentRepositories
import de.androaiagent.app.data.JobQueueRepository
import de.androaiagent.app.data.MediaCatalogRepository
import de.androaiagent.app.tools.BuiltInTools
import de.androaiagent.app.tools.CoEditTools
import de.androaiagent.app.tools.ConnectivityTools
import de.androaiagent.app.tools.MediaGalleryTools
import de.androaiagent.app.tools.MeshtasticTools
import de.androaiagent.app.tools.NextcloudTools
import de.androaiagent.app.tools.ScreenTools
import de.androaiagent.app.tools.MediaTools
import de.androaiagent.app.tools.StageOneTools
import android.net.Uri
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class AppContainer(val app: Application) {
    val workspaceRoot: File = File(app.filesDir, "workspace").apply { mkdirs() }
    val settingsStore = SettingsStore(app)
    val db = AgentDatabase(app)
    val repos = AgentRepositories(db, workspaceRoot)
    val jobQueue = JobQueueRepository(db)
    val mediaCatalog = MediaCatalogRepository(db)
    val androidBridge = AndroidSystemBridge(app)
    val connectivity = de.androaiagent.app.android.AndroidConnectivityAdapter(app)
    val screenCapture = de.androaiagent.app.android.ScreenCaptureManager(app)
    val deviceControl = DeviceControlAdapter(app)
    val mediaController = MediaControllerAdapter(app)
    val mediaGalleryIndexer = MediaGalleryIndexer(app)
    val voicePipeline = VoicePipelineManager(app)
    val mcpServerStore = McpServerStore(app)
    val registry = ToolRegistry()
    val policy = PolicyEngine()

    val embeddedLlama = EmbeddedLlamaClient(
        nativeLibDir = app.applicationInfo.nativeLibraryDir,
        settingsProvider = { settingsStore.load() }
    )
    val modelDownloader = ModelDownloadManager(app, workspaceRoot)

    val spotifyClient = de.androaiagent.app.core.spotify.SpotifyApiClient(
        clientIdProvider = { settingsStore.load().spotifyClientId },
        tokensProvider = { settingsStore.loadSpotifyTokens() },
        tokensSaver = { tokens -> settingsStore.saveSpotifyTokens(tokens) },
        offlineOnlyProvider = { settingsStore.load().offlineOnly }
    )

    private val externalOpenAiClient = OpenAiCompatClient(
        baseUrlProvider = { settingsStore.load().baseUrl },
        apiKeyProvider = { settingsStore.loadApiKey() },
        networkModeProvider = { settingsStore.load().networkMode }
    )
    private val mockClient = LocalDemoMockClient()

    @Volatile var approvalBridge: suspend (ApprovalRequest) -> ApprovalDecision = { ApprovalDecision(false) }
    @Volatile var statusBridge: (TraceEvent) -> Unit = {}
    @Volatile var streamBridge: (String) -> Unit = {}
    @Volatile var mcpStatsBridge: (McpStatsSnapshot) -> Unit = {}
    @Volatile var contextUsageBridge: (de.androaiagent.app.core.agent.ContextUsageSnapshot) -> Unit = {}
    @Volatile var mediaTrashBridge: ((List<Uri>, (Boolean, String) -> Unit) -> Unit)? = null

    val agentEngine: AgentEngine

    init {
        NotificationInboxStore.maskSensitive = settingsStore.load().notifMaskSensitive
        policy.allowMediaDelete = settingsStore.load().allowMediaDelete

        BuiltInTools.registerAll(
            context = app,
            registry = registry,
            repos = repos,
            android = androidBridge,
            combinedEventsProvider = { days -> combinedUpcomingEvents(days) },
            dailyBriefingProvider = { lang -> buildDailyBriefing(lang) },
            syncAndroidCalendarProvider = { settingsStore.load().syncAndroidCalendar },
            defaultCalendarIdProvider = { settingsStore.load().defaultCalendarId },
            deviceControl = deviceControl
        )

        StageOneTools.registerAll(
            context = app,
            registry = registry,
            device = deviceControl,
            safUriProvider = { settingsStore.load().safFolderUri },
            deviceControlAllowedProvider = { settingsStore.load().deviceControlAllowed }
        )

        MediaTools.registerAll(
            registry = registry,
            media = mediaController,
            spotify = spotifyClient,
            deviceControlAllowedProvider = { settingsStore.load().deviceControlAllowed }
        )

        MediaGalleryTools.registerAll(
            registry = registry,
            repo = mediaCatalog,
            indexer = mediaGalleryIndexer,
            openAiClient = externalOpenAiClient,
            settingsProvider = { settingsStore.load() },
            trashBridgeProvider = { mediaTrashBridge }
        )

        // Agent-only connectivity (Bluetooth / Wi-Fi / nearby BLE) — no manual UI switches.
        ConnectivityTools.registerAll(
            registry = registry,
            connectivity = connectivity,
            deviceControlAllowedProvider = { settingsStore.load().deviceControlAllowed }
        )

        // Collaborative document editing (Markdown notes + version history).
        CoEditTools.registerAll(registry = registry, repos = repos)

        // Nextcloud WebDAV upload of analysed gallery images (sorted + verified).
        NextcloudTools.registerAll(
            context = app,
            registry = registry,
            catalog = mediaCatalog,
            settingsProvider = { settingsStore.load() },
            appPasswordProvider = { settingsStore.loadNextcloudAppPassword() }
        )

        // Meshtastic BLE read/write (GATT PhoneAPI handshake).
        MeshtasticTools.registerAll(
            registry = registry,
            meshtastic = de.androaiagent.app.android.MeshtasticBleAdapter(app),
            connectivity = connectivity,
            deviceControlAllowedProvider = { settingsStore.load().deviceControlAllowed }
        )

        // Agent screen control (opt-in AccessibilityService + MediaProjection).
        ScreenTools.registerAll(
            context = app,
            registry = registry,
            capture = screenCapture,
            settingsProvider = { settingsStore.load() },
            openAiClientProvider = { externalOpenAiClient },
            chatPoster = { text, imagePath -> repos.chat.append("assistant", text, imagePath = imagePath) }
        )

        agentEngine = AgentEngine(
            registry = registry,
            policy = policy,
            settingsProvider = { settingsStore.load() },
            llmClientProvider = { activeLlmClient() },
            telemetryProvider = { androidBridge.getTelemetry() },
            hooks = repos,
            memorySnippetProvider = { repos.memory.list(6).map { it.key to it.value } },
            approvalHandler = { req -> approvalBridge(req) },
            statusCallback = { ev -> statusBridge(ev) },
            streamCallback = { txt -> streamBridge(txt) },
            mcpStatsCallback = { st -> mcpStatsBridge(st) },
            mcpDeciderProvider = { goal, foldedIndex, availableIds, lang ->
                val s = settingsStore.load()
                if (s.engineMode == EngineMode.EMBEDDED_NATIVE && s.mcpSubagentEnabled) {
                    embeddedLlama.routeMcpCategories(goal, foldedIndex, availableIds, lang)
                } else null
            },
            contextUsageCallback = { snap -> contextUsageBridge(snap) }
        )
    }

    fun activeLlmClient(): LlmClient = when (settingsStore.load().engineMode) {
        EngineMode.EMBEDDED_NATIVE -> embeddedLlama
        EngineMode.EXTERNAL_OPENAI_API -> externalOpenAiClient
        EngineMode.DEMO_MOCK -> mockClient
    }

    fun combinedUpcomingEvents(daysAhead: Int = 14): List<SimpleEvent> {
        val local = repos.calendar.listUpcoming(daysAhead).map { it.toSimple() }
        val androidEvents = if (settingsStore.load().syncAndroidCalendar) {
            androidBridge.readAndroidCalendarEvents(daysAhead)
        } else emptyList()
        return CalendarHelpers.deduplicateEvents(local, androidEvents)
    }

    fun buildDailyBriefing(lang: String): String {
        val tel = androidBridge.getTelemetry()
        val events = combinedUpcomingEvents(2)
        val todos = repos.todos.list("open")
        val timers = repos.timers.list("active")
        val rec = Reconciler.reconcile(
            openTodos = todos.map { it.toSimple() },
            allTodos = repos.todos.list("all").map { it.toSimple() },
            events = combinedUpcomingEvents(14),
            docDeadlines = repos.docs.allDeadlines(),
            lang = lang
        )
        val tStr = if (!tel.temperatureC.isNaN()) "${String.format("%.1f", tel.temperatureC)}°C" else "n/a"
        val now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        return buildString {
            if (lang == "de") {
                appendLine("📋 Tages-Briefing ($now) · Akku: ${tel.batteryPercent}% ($tStr)")
                appendLine("Termine (48h): ${events.size}")
                events.take(5).forEach { appendLine("  - ${it.startIso.replace('T', ' ')} ${it.title} [${it.source}]") }
                appendLine("Offene Todos: ${todos.size}")
                todos.take(5).forEach { appendLine("  - [${it.priority}] ${it.title}${if (it.dueDate.isNotBlank()) " (bis ${it.dueDate})" else ""}") }
                if (timers.isNotEmpty()) appendLine("Aktive Timer: ${timers.size}")
                if (rec.overdue.isNotEmpty() || rec.docMismatches.isNotEmpty() || rec.newDocDeadlines.isNotEmpty()) {
                    appendLine("\n${rec.summary}")
                }
            } else {
                appendLine("📋 Daily Briefing ($now) · Battery: ${tel.batteryPercent}% ($tStr)")
                appendLine("Events (48h): ${events.size}")
                events.take(5).forEach { appendLine("  - ${it.startIso.replace('T', ' ')} ${it.title} [${it.source}]") }
                appendLine("Open Todos: ${todos.size}")
                todos.take(5).forEach { appendLine("  - [${it.priority}] ${it.title}${if (it.dueDate.isNotBlank()) " (due ${it.dueDate})" else ""}") }
                if (timers.isNotEmpty()) appendLine("Active Timers: ${timers.size}")
                if (rec.overdue.isNotEmpty() || rec.docMismatches.isNotEmpty() || rec.newDocDeadlines.isNotEmpty()) {
                    appendLine("\n${rec.summary}")
                }
            }
        }.trim()
    }
}

class AndroAIAgentApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        runCatching { PDFBoxResourceLoader.init(this) }
        NotificationChannels.ensureCreated(this)
        container = AppContainer(this)
        CronWorker.schedulePeriodic(this)
        if (container.jobQueue.listPending().any { it.requiresCharging }) {
            de.androaiagent.app.android.JobQueueWorker.schedule(this, requiresCharging = true)
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        container.voicePipeline.shutdown()
        container.androidBridge.shutdown()
    }
}
