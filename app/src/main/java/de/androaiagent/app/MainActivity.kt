package de.androaiagent.app

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import de.androaiagent.app.core.config.EngineMode
import de.androaiagent.app.core.security.BiometricGate
import de.androaiagent.app.ui.*
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()
    private var pendingBackupPassphrase: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        // Hook biometric HITL confirmation
        vm.biometricHitlHook = { req, callback ->
            BiometricGate.authenticate(
                this,
                title = "Freigabe: ${req.toolName}",
                subtitle = when {
                    req.requiresDoubleConfirmation -> "5-fach Medien-Löschschutz bestätigen"
                    req.tainted -> "UNTRUSTED_DATA im Kontext!"
                    else -> "Aktion bestätigen"
                },
                onResult = { ok, _ -> callback(ok) }
            )
        }

        handleShareIntent(intent)

        setContent {
            val state by vm.state.collectAsState()
            val snackbarHostState = remember { SnackbarHostState() }

            // Dynamic FLAG_SECURE screenshot protection
            LaunchedEffect(state.settings.privacyFlagSecure) {
                if (state.settings.privacyFlagSecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // Runtime permissions request on first start
            val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                vm.refreshAll()
            }
            LaunchedEffect(Unit) {
                val needed = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                    add(Manifest.permission.READ_CALENDAR)
                    add(Manifest.permission.WRITE_CALENDAR)
                    // Agent-only connectivity (Bluetooth / Wi-Fi / nearby BLE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        add(Manifest.permission.BLUETOOTH_CONNECT)
                        add(Manifest.permission.BLUETOOTH_SCAN)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                }
                // Re-ask on upgrades too: only request permissions that are not granted yet.
                val missing = needed.filter {
                    androidx.core.content.ContextCompat.checkSelfPermission(this@MainActivity, it) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                }
                if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
            }

            // SAF document picker (PDF/TXT/MD/CSV/JSON/ICS)
            val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri != null) {
                    val name = resolveDisplayName(uri) ?: "imported_document.txt"
                    vm.importDocumentUri(uri, name)
                }
            }

            // Image picker for sending images to the agent
            val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri != null) {
                    vm.attachImage(uri, resolveDisplayName(uri) ?: "Bild")
                }
            }
            val ggufPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri != null) {
                    val name = resolveDisplayName(uri) ?: "imported_model.gguf"
                    vm.importLocalGguf(uri, name)
                }
            }

            // SAF folder picker (Obsidian vault / Downloads / Docs without broad storage permission)
            val safTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
                if (uri != null) {
                    val label = uri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "SAF-Ordner" } ?: "SAF-Ordner"
                    vm.connectSafFolder(uri, label)
                }
            }

            // Optional READ_CONTACTS runtime request (draft intents only)
            val contactsPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                vm.refreshMcpAndPermissions()
            }

            // Gallery media permissions (API 33+ granular READ_MEDIA_* + ACCESS_MEDIA_LOCATION)
            val mediaPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                vm.refreshMcpAndPermissions()
                vm.refreshAll()
            }
            val requestMediaPermissions: () -> Unit = {
                val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    arrayOf(
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.ACCESS_MEDIA_LOCATION
                    )
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.ACCESS_MEDIA_LOCATION
                    )
                } else {
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
                mediaPermLauncher.launch(perms)
            }

            // Encrypted backup export/import
            val backupExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
                if (uri != null && pendingBackupPassphrase.length >= 6) {
                    vm.exportEncryptedBackup(uri, pendingBackupPassphrase)
                    pendingBackupPassphrase = ""
                }
            }
            val backupImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri != null && pendingBackupPassphrase.length >= 6) {
                    vm.importEncryptedBackup(uri, pendingBackupPassphrase)
                    pendingBackupPassphrase = ""
                }
            }

            // MediaProjection screen-capture consent (one-time system prompt)
            val screenCaptureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
                if (res.resultCode == RESULT_OK && res.data != null) {
                    when (val startResult = (application as AndroAIAgentApplication).container.screenCapture.start(res.resultCode, res.data!!)) {
                        is de.androaiagent.app.android.ScreenCaptureStartResult.Started -> vm.onScreenCaptureGranted()
                        is de.androaiagent.app.android.ScreenCaptureStartResult.Failed -> {
                            vm.refreshScreenCaptureState()
                            android.widget.Toast.makeText(this, "Bildschirmaufnahme fehlgeschlagen: ${startResult.reason}", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    vm.refreshScreenCaptureState()
                    android.widget.Toast.makeText(this, "Bildschirmaufnahme nicht erlaubt.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            val requestScreenCapture: () -> Unit = {
                val intent = (application as AndroAIAgentApplication).container.screenCapture.createConsentIntent()
                if (intent != null) screenCaptureLauncher.launch(intent)
            }

            // Voice input fallback (Android SpeechRecognizer Activity Intent)
            val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
                val matches = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                val spoken = matches?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) vm.sendMessage(spoken, fromVoice = true)
            }
            val launchVoiceFallback: () -> Unit = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (vm.activeLang() == "en") Locale.US else Locale.GERMANY)
                }
                runCatching { voiceLauncher.launch(intent) }
            }

            // Inline STT microphone permission
            val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                if (granted) vm.startVoiceListening(onFallbackIntentNeeded = launchVoiceFallback)
                else launchVoiceFallback()
            }

            // Layer 5: Android 11+ OS Trash confirmation dialog (30-day reversible Trash)
            var pendingTrashCallback by remember { mutableStateOf<((Boolean, String) -> Unit)?>(null) }
            val mediaTrashLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
                val cb = pendingTrashCallback
                pendingTrashCallback = null
                if (res.resultCode == RESULT_OK) {
                    cb?.invoke(true, "In den 30-Tage-Android-Papierkorb verschoben.")
                    vm.refreshAll()
                } else {
                    cb?.invoke(false, "Papierkorb-Anfrage vom Nutzer abgebrochen.")
                }
            }
            DisposableEffect(Unit) {
                val container = (application as AndroAIAgentApplication).container
                container.mediaTrashBridge = { uris, cb ->
                    runOnUiThread {
                        val pi = container.mediaGalleryIndexer.createSystemTrashPendingIntent(uris)
                        if (pi == null) {
                            cb(false, "System-Papierkorb-Dialog auf diesem Gerät nicht verfügbar (Android 11+ erforderlich).")
                        } else {
                            pendingTrashCallback = cb
                            runCatching {
                                mediaTrashLauncher.launch(
                                    androidx.activity.result.IntentSenderRequest.Builder(pi.intentSender).build()
                                )
                            }.onFailure { err ->
                                pendingTrashCallback = null
                                cb(false, "Papierkorb-Dialog fehlgeschlagen: ${err.message}")
                            }
                        }
                    }
                }
                onDispose {
                    container.mediaTrashBridge = null
                }
            }

            LaunchedEffect(state.snackbarMessage) {
                state.snackbarMessage?.let { msg ->
                    snackbarHostState.showSnackbar(msg)
                    vm.clearSnackbar()
                }
            }

            AndroAIAgentTheme {
                if (state.locked) {
                    LockScreen {
                        BiometricGate.authenticate(
                            this,
                            title = "AndroAIAgent",
                            subtitle = "Zum Entsperren authentifizieren",
                            onResult = { ok, _ -> if (ok) vm.unlockApp() }
                        )
                    }
                } else {
                    var selectedTab by remember { mutableIntStateOf(0) }
                    var systemSection by remember { mutableIntStateOf(0) }
                    var chatControlsExpanded by remember { mutableStateOf(false) }
                    val drawerState = rememberDrawerState(DrawerValue.Closed)
                    val scope = rememberCoroutineScope()
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val imeVisible = WindowInsets.ime.getBottom(density) > 0

                    state.pendingApproval?.let { req ->
                        ApprovalBottomSheet(req) { approved, edited ->
                            vm.resolveApproval(approved, edited)
                        }
                    }

                    ModalNavigationDrawer(
                        drawerState = drawerState,
                        gesturesEnabled = (selectedTab == 0),
                        drawerContent = {
                            ChatSessionsDrawer(
                                sessions = state.chatSessions,
                                activeSessionId = state.activeSessionId,
                                onSelectSession = { sid ->
                                    vm.selectChatSession(sid)
                                    selectedTab = 0
                                    scope.launch { drawerState.close() }
                                },
                                onNewChat = {
                                    vm.createNewChat()
                                    selectedTab = 0
                                    scope.launch { drawerState.close() }
                                },
                                onRenameSession = { sid, title -> vm.renameChatSession(sid, title) },
                                onTogglePinSession = { sid -> vm.togglePinChatSession(sid) },
                                onDeleteSession = { sid -> vm.deleteChatSession(sid) }
                            )
                        }
                    ) {
                    Scaffold(
                        containerColor = AmoledColors.Background,
                        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                        snackbarHost = {
                            SnackbarHost(snackbarHostState) { data ->
                                Snackbar(
                                    snackbarData = data,
                                    containerColor = androidx.compose.ui.graphics.Color(0xFF16243E),
                                    contentColor = AmoledColors.TextPrimary,
                                    actionColor = AmoledColors.Cyan,
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                                )
                            }
                        },
                        topBar = {
                            Column(modifier = Modifier.fillMaxWidth().background(AmoledColors.Background)) {
                                Surface(color = AmoledColors.Surface, tonalElevation = 2.dp) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .statusBarsPadding()
                                            .padding(horizontal = 8.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { scope.launch { drawerState.open() } },
                                            modifier = Modifier.size(38.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Menu,
                                                contentDescription = "Chats öffnen",
                                                tint = AmoledColors.TextPrimary
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                                            Text(
                                                "AndroAIAgent",
                                                fontSize = 16.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AmoledColors.TextPrimary
                                            )
                                            val socPart = state.detectedSoc.ifBlank { "ARM64 Flagship" }
                                            val sub = when (state.settings.engineMode) {
                                                EngineMode.EXTERNAL_OPENAI_API -> {
                                                    val hostTag = if (state.settings.baseUrl.contains("openrouter.ai", true)) "OpenRouter" else "Cloud API"
                                                    val modelTag = state.settings.modelOverride.substringAfter('/').ifBlank { state.settings.networkMode.name }
                                                    "$hostTag · $modelTag"
                                                }
                                                EngineMode.DEMO_MOCK -> "Demo-Modus · $socPart"
                                                EngineMode.EMBEDDED_NATIVE ->
                                                    if (state.loadedModel != null) "Apex v16 · ${state.loadedModel!!.displayName}"
                                                    else "Apex Infer v16 · $socPart"
                                            }
                                            Text(
                                                sub,
                                                fontSize = 11.5.sp,
                                                color = AmoledColors.Cyan,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (selectedTab == 0) {
                                                if (!state.auditChainOk) {
                                                    GlowingStatusPill(text = "TAMPER!", color = AmoledColors.Crimson)
                                                }
                                                IconButton(
                                                    onClick = { vm.createNewChat() },
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.AddComment,
                                                        contentDescription = "Neuer Chat",
                                                        tint = AmoledColors.Cyan,
                                                        modifier = Modifier.size(19.dp)
                                                    )
                                                }
                                                Surface(
                                                    onClick = { chatControlsExpanded = !chatControlsExpanded },
                                                    shape = androidx.compose.foundation.shape.CircleShape,
                                                    color = if (chatControlsExpanded) AmoledColors.Cyan.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent,
                                                    border = if (chatControlsExpanded) androidx.compose.foundation.BorderStroke(0.75.dp, AmoledColors.Cyan.copy(alpha = 0.55f)) else null
                                                ) {
                                                    Box(
                                                        modifier = Modifier.size(36.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Tune,
                                                            contentDescription = if (chatControlsExpanded) "Optionen einklappen" else "Optionen aufklappen",
                                                            tint = if (chatControlsExpanded) AmoledColors.Cyan else AmoledColors.TextSecondary,
                                                            modifier = Modifier.size(19.dp)
                                                        )
                                                    }
                                                }
                                            } else {
                                                if (state.settings.progressiveMcpEnabled && state.mcpStats.savingsPercent > 0) {
                                                    Box(modifier = Modifier.clickable {
                                                        selectedTab = 4
                                                        systemSection = 4
                                                    }) {
                                                        StatusBadge("MCP −${state.mcpStats.savingsPercent}%", AmoledColors.Indigo)
                                                    }
                                                }
                                                if (state.lastDecodeTps > 0.0) {
                                                    StatusBadge("${String.format("%.1f", state.lastDecodeTps)} t/s", AmoledColors.Cyan)
                                                }
                                                GlowingStatusPill(
                                                    text = if (state.auditChainOk) "SECURE" else "TAMPER!",
                                                    color = if (state.auditChainOk) AmoledColors.Emerald else AmoledColors.Crimson
                                                )
                                            }
                                        }
                                    }
                                }
                                GlobalDownloadBanner(
                                    dp = state.downloadProgress,
                                    onCancel = { vm.cancelDownload() }
                                )
                            }
                        },
                        bottomBar = {
                            if (!imeVisible) {
                                Surface(
                                    color = AmoledColors.Surface,
                                    tonalElevation = 4.dp,
                                    border = androidx.compose.foundation.BorderStroke(0.5.dp, AmoledColors.Border)
                                ) {
                                    NavigationBar(
                                        containerColor = AmoledColors.Surface,
                                        tonalElevation = 0.dp
                                    ) {
                                        val items = listOf(
                                            Triple("Chat", Icons.Default.AutoAwesome, 0),
                                            Triple("Plan", Icons.AutoMirrored.Filled.EventNote, 1),
                                            Triple("Docs", Icons.Default.Description, 2),
                                            Triple("Modelle", Icons.Default.Memory, 3),
                                            Triple("System", Icons.Default.Tune, 4)
                                        )
                                        items.forEach { (label, icon, idx) ->
                                            NavigationBarItem(
                                                selected = selectedTab == idx,
                                                onClick = { selectedTab = idx },
                                                icon = { Icon(icon, contentDescription = label) },
                                                label = { Text(label, fontSize = 11.sp, fontWeight = if (selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal) },
                                                colors = NavigationBarItemDefaults.colors(
                                                    selectedIconColor = AmoledColors.Cyan,
                                                    selectedTextColor = AmoledColors.Cyan,
                                                    indicatorColor = AmoledColors.Cyan.copy(alpha = 0.14f),
                                                    unselectedIconColor = AmoledColors.TextMuted,
                                                    unselectedTextColor = AmoledColors.TextMuted
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(AmoledColors.Background)
                                .padding(innerPadding)
                                .consumeWindowInsets(innerPadding)
                                .imePadding()
                        ) {
                            androidx.compose.animation.Crossfade(targetState = selectedTab, label = "tabFade") { tab ->
                            when (tab) {
                                0 -> ChatTab(
                                    state = state,
                                    vm = vm,
                                    onVoiceInput = {
                                        if (vm.hasMicPermission()) {
                                            vm.startVoiceListening(onFallbackIntentNeeded = launchVoiceFallback)
                                        } else {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    onAttachImage = { imagePicker.launch(arrayOf("image/*")) },
                                    onOpenModels = { selectedTab = 3 },
                                    onOpenDrawer = { scope.launch { drawerState.open() } },
                                    controlsExpanded = chatControlsExpanded,
                                    onToggleControls = { chatControlsExpanded = !chatControlsExpanded },
                                    onOpenMcpSettings = {
                                        selectedTab = 4
                                        systemSection = 4
                                    }
                                )
                                1 -> PlanTab(
                                    state = state,
                                    vm = vm,
                                    onShareIcs = {
                                        val file = vm.exportIcs()
                                        runCatching {
                                            val uri = FileProvider.getUriForFile(this@MainActivity, "${packageName}.fileprovider", file)
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/calendar"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            startActivity(Intent.createChooser(share, "Export .ics"))
                                        }
                                    }
                                )
                                2 -> DocsTab(
                                    state = state,
                                    vm = vm,
                                    onPickDocument = {
                                        docPicker.launch(arrayOf("application/pdf", "text/*", "application/json"))
                                    },
                                    onPickSafFolder = {
                                        safTreePicker.launch(null)
                                    },
                                    onRequestMediaPerm = requestMediaPermissions
                                )
                                3 -> ModelsTab(
                                    state = state,
                                    vm = vm,
                                    onPickLocalGguf = { ggufPicker.launch(arrayOf("*/*")) }
                                )
                                4 -> SystemTab(
                                    state = state,
                                    vm = vm,
                                    onExportBackup = { pass ->
                                        pendingBackupPassphrase = pass
                                        backupExport.launch("androaiagent-backup.enc.json")
                                    },
                                    onImportBackup = { pass ->
                                        pendingBackupPassphrase = pass
                                        backupImport.launch(arrayOf("application/json", "*/*"))
                                    },
                                    onRequestContactsPerm = {
                                        contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                                    },
                                    onPickSafFolder = {
                                        safTreePicker.launch(null)
                                    },
                                    onRequestMediaPerm = requestMediaPermissions,
                                    onStartSpotifyAuth = { clientId ->
                                        val authUrl = vm.startSpotifyAuth(clientId)
                                        if (authUrl != null) {
                                            runCatching {
                                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                                            }.onFailure {
                                                android.widget.Toast.makeText(
                                                    this@MainActivity,
                                                    "Kein Browser für Spotify-Login gefunden.",
                                                    android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                    },
                                    onRequestScreenCapture = requestScreenCapture,
                                    initialSection = systemSection
                                )
                            }
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshMcpAndPermissions()
        vm.refreshScreenCaptureState()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val data = intent.data
            if (data != null && data.scheme == "androaiagent" && data.host == "spotify-callback") {
                vm.handleSpotifyCallback(data)
                return
            }
        }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) {
                vm.receiveSharedText(text)
            }
        }
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri != null) {
                vm.attachImage(uri, resolveDisplayName(uri) ?: "Bild")
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        }
        return uri.lastPathSegment
    }
}
