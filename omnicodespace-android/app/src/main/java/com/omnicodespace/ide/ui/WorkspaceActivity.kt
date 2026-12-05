package com.omnicodespace.ide.ui

import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.GravityCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.ViewCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.omnicodespace.ide.BuildConfig
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.agents.AgentSwarmOrchestrator
import com.omnicodespace.ide.data.diagnostics.AppDiagnosticsLogger
import com.omnicodespace.ide.data.ai.AiChatStreamClient
import com.omnicodespace.ide.data.ai.AiStreamEvent
import com.omnicodespace.ide.data.ai.AiUsageStats
import com.omnicodespace.ide.data.ai.ExtractedCodeBlock
import com.omnicodespace.ide.data.ai.KaggleApiManager
import com.omnicodespace.ide.data.ai.FineTuneManager
import com.omnicodespace.ide.data.updates.AppReleaseUpdate
import com.omnicodespace.ide.data.updates.AppUpdateManager
import com.omnicodespace.ide.data.autonomous.AutomationWorker
import com.omnicodespace.ide.data.autonomous.AutonomousGoalEngine
import com.omnicodespace.ide.data.autonomous.AutonomousRunConfig
import com.omnicodespace.ide.data.brain.CodebaseIndexer
import com.omnicodespace.ide.data.build.BuildTargetType
import com.omnicodespace.ide.data.build.UniversalBuilderManager
import com.omnicodespace.ide.data.build.WorkflowValidationManager
import com.omnicodespace.ide.data.git.GitSyncEngine
import com.omnicodespace.ide.data.git.GitMergeConflictException
import com.omnicodespace.ide.data.git.GitRemoteRejectedException
import com.omnicodespace.ide.data.supabase.WorkspaceSyncRepository
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
import com.omnicodespace.ide.data.local.AiMessageEntity
import com.omnicodespace.ide.data.local.AiSessionDao
import com.omnicodespace.ide.data.local.AiSessionEntity
import com.omnicodespace.ide.data.local.ToolchainDao
import com.omnicodespace.ide.data.lsp.LspDiagnosticManager
import com.omnicodespace.ide.data.mcp.CustomAgentSkill
import com.omnicodespace.ide.data.mcp.McpHostManager
import com.omnicodespace.ide.data.shadow.ShadowStageReport
import com.omnicodespace.ide.data.shadow.ShadowWorkspaceManager
import com.omnicodespace.ide.data.templates.TemplateRepository
import com.omnicodespace.ide.data.templates.ProjectTemplate
import com.omnicodespace.ide.data.toolchains.ActiveFileRunner
import com.omnicodespace.ide.security.SecretsVaultManager
import com.omnicodespace.ide.security.SecretRedactor
import com.omnicodespace.ide.server.WebIdeHostService
import com.omnicodespace.ide.terminal.TerminalForegroundService
import com.omnicodespace.ide.ui.agents.AgentStepAdapter
import com.omnicodespace.ide.ui.ai.AiContextScope
import com.omnicodespace.ide.ui.ai.AiConversationEntry
import com.omnicodespace.ide.ui.ai.AiPermissionMode
import com.omnicodespace.ide.ui.ai.AiReasoningMode
import com.omnicodespace.ide.ui.ai.FloatingAiMode
import com.omnicodespace.ide.ui.ai.FloatingAiWorkerView
import com.omnicodespace.ide.ui.auth.AuthUiState
import com.omnicodespace.ide.ui.auth.AuthViewModel
import com.omnicodespace.ide.ui.editor.CodeEditorView
import com.omnicodespace.ide.ui.editor.EditorRecoveryManager
import com.omnicodespace.ide.ui.editor.EditorTab
import com.omnicodespace.ide.ui.editor.EditorViewModel
import com.omnicodespace.ide.ui.editor.OmniCodingKeyboardView
import com.omnicodespace.ide.ui.explorer.ExplorerAdapter
import com.omnicodespace.ide.ui.explorer.WorkspaceViewModel
import com.omnicodespace.ide.ui.secrets.SecretsAdapter
import com.omnicodespace.ide.ui.templates.TemplatePickerDialogFragment
import com.omnicodespace.ide.ui.templates.TemplatePickerHost
import com.omnicodespace.ide.ui.terminal.NativeTerminalView
import com.omnicodespace.ide.ui.toolchains.ToolchainAdapter
import com.omnicodespace.ide.ui.toolchains.ToolchainCatalogControls
import com.omnicodespace.ide.ui.toolchains.ToolchainViewModel
import com.omnicodespace.ide.ui.window.FloatingWindowManager
import com.omnicodespace.ide.util.QrCodeGenerator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Calendar
import java.util.UUID
import javax.inject.Inject

/**
 * Phase 4 Pure Native Android XML + Kotlin + Java Multi-Window Workspace Activity.
 * Ultra-minimal top bar with ONLY left Drawer toggle (≡) and right Overflow menu (⋮).
 * Zero Jetpack Compose, zero WebView wrappers.
 */
@AndroidEntryPoint
class WorkspaceActivity : AppCompatActivity(), TemplatePickerHost {

    private data class AiTerminalExecution(
        val approved: Boolean,
        val output: String = "",
        val exitCode: Int? = null,
        val status: String? = null
    )

    private val authViewModel: AuthViewModel by viewModels()
    private val workspaceViewModel: WorkspaceViewModel by viewModels()
    private val editorViewModel: EditorViewModel by viewModels()
    private val toolchainViewModel: ToolchainViewModel by viewModels()

    @Inject lateinit var kaggleApiManager: KaggleApiManager
    @Inject lateinit var fineTuneManager: FineTuneManager
    @Inject lateinit var aiChatStreamClient: AiChatStreamClient
    @Inject lateinit var secretsVaultManager: SecretsVaultManager
    @Inject lateinit var templateRepository: TemplateRepository
    @Inject lateinit var localWorkspaceManager: LocalWorkspaceManager
    @Inject lateinit var gitSyncEngine: GitSyncEngine
    @Inject lateinit var toolchainDao: ToolchainDao
    @Inject lateinit var codebaseIndexer: CodebaseIndexer
    @Inject lateinit var lspDiagnosticManager: LspDiagnosticManager
    @Inject lateinit var shadowWorkspaceManager: ShadowWorkspaceManager
    @Inject lateinit var agentSwarmOrchestrator: AgentSwarmOrchestrator
    @Inject lateinit var mcpHostManager: McpHostManager
    @Inject lateinit var autonomousGoalEngine: AutonomousGoalEngine
    @Inject lateinit var universalBuilderManager: UniversalBuilderManager
    @Inject lateinit var workflowValidationManager: WorkflowValidationManager
    @Inject lateinit var workspaceSyncRepository: WorkspaceSyncRepository
    @Inject lateinit var appUpdateManager: AppUpdateManager
    @Inject lateinit var aiSessionDao: AiSessionDao
    @Inject lateinit var diagnosticsLogger: AppDiagnosticsLogger
    @Inject lateinit var editorRecoveryManager: EditorRecoveryManager

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var windowManager: FloatingWindowManager
    private lateinit var btnOverflowMenu: View

    private var codeEditorView: CodeEditorView? = null
    private var activeCodeEditorView: CodeEditorView? = null
    private var editorFindReplaceBarView: View? = null
    private var editorReplaceRowView: View? = null
    private var editorFindInputView: EditText? = null
    private var isTerminalVisible: Boolean = true
    private var terminalView: NativeTerminalView? = null
    private var codingKeyboardView: OmniCodingKeyboardView? = null
    private var isCodingKeyboardVisible = false
    private var floatingAiWorkerView: FloatingAiWorkerView? = null
    private var pendingAiTerminalCommand: String? = null
    private var allowAiTerminalCommandsForSession = false
    private var pendingAiTerminalResolver: ((Boolean) -> Unit)? = null
    private var outputBodyView: TextView? = null
    private var latestShadowReport: ShadowStageReport? = null
    private var pendingAiShadowReport: ShadowStageReport? = null
    private val pendingAiProposedFiles = linkedMapOf<String, String>()
    private val pendingAiOriginalFiles = linkedMapOf<String, String>()
    private var pendingAiChangesAccepted = false
    private var activeAiSessionId: String? = null
    private var activeAiSessionTitle = "New Session"
    private var activeAiTelemetryJob: Job? = null
    private var activeAiRequestJob: Job? = null
    private val aiSessionMutex = Mutex()
    private var latestBuildArtifact: File? = null
    private var savePickerDirectory: File? = null
    private var pendingExternalSaveName: String? = null
    private var pendingDiagnosticsExport = ""

    private val importFilesLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            importDocuments(uris)
        }
    private val importFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(::importDocumentTree)
        }
    private val saveToExternalFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    val fileName = pendingExternalSaveName.orEmpty()
                    if (fileName.isNotBlank()) {
                        editorViewModel.saveActiveAs(uri, fileName)
                        Toast.makeText(this, "Saving $fileName to selected folder", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: SecurityException) {
                    Toast.makeText(
                        this,
                        "Could not keep access to the selected folder: ${error.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    private val exportZipLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) exportWorkspaceZip(uri)
        }
    private val diagnosticsExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) {
                try {
                    contentResolver.openOutputStream(uri, "wt")
                        ?.bufferedWriter()
                        ?.use { it.write(pendingDiagnosticsExport) }
                        ?: throw IOException("Could not open the selected log destination.")
                    Toast.makeText(this, "Log exported", Toast.LENGTH_SHORT).show()
                } catch (error: IOException) {
                    Toast.makeText(this, "Log export failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                } catch (error: SecurityException) {
                    Toast.makeText(this, "Log export permission denied.", Toast.LENGTH_LONG).show()
                }
            }
        }

    private var terminalService: TerminalForegroundService? = null
    private var terminalServiceBound = false

    private var webHostService: WebIdeHostService? = null
    private var hostServiceBound = false

    private val terminalServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? TerminalForegroundService.LocalBinder ?: return
            val svc = binder.getService()
            terminalService = svc
            terminalServiceBound = true
            svc.sessionManager.setInjectedEnvironment(secretsVaultManager.asEnvironmentMap())
            terminalView?.attachSessionManager(svc.sessionManager)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            terminalServiceBound = false
            terminalService = null
        }
    }

    private val hostServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? WebIdeHostService.LocalBinder ?: return
            webHostService = binder.getService()
            hostServiceBound = true
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            hostServiceBound = false
            webHostService = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        setContentView(R.layout.activity_workspace)

        drawerLayout = findViewById(R.id.workspaceDrawerLayout)
        applyImeInsets(drawerLayout)
        val floatingRoot = findViewById<FrameLayout>(R.id.floatingWindowContainer)
        val taskDock = findViewById<LinearLayout>(R.id.taskDockContainer)
        btnOverflowMenu = findViewById(R.id.btnOverflowMenu)

        windowManager = FloatingWindowManager(this, floatingRoot, taskDock)

        startAndBindServices()
        setupTopBarActions()
        setupExplorerDrawer()

        lifecycleScope.launch {
            editorViewModel.saveErrors.collect { message ->
                Toast.makeText(this@WorkspaceActivity, "Save failed: $message", Toast.LENGTH_LONG).show()
            }
        }
        lifecycleScope.launch {
            editorViewModel.saveCompleted.collect { fileName ->
                workspaceViewModel.refreshTree()
                Toast.makeText(this@WorkspaceActivity, "Saved $fileName", Toast.LENGTH_SHORT).show()
            }
        }
        restoreEditorRecoveryJournal()
        lifecycleScope.launch {
            while (isActive) {
                delay(3_000)
                val tabs = editorViewModel.state.value.tabs
                withContext(Dispatchers.IO) {
                    try {
                        editorRecoveryManager.save(tabs)
                    } catch (error: IOException) {
                        diagnosticsLogger.record("EDITOR", "Could not write editor recovery journal.", error)
                    }
                }
            }
        }

        // Background initial whole-repo symbol indexing + LSP scan
        lifecycleScope.launch {
            localWorkspaceManager.ensureWorkspaceStructure()
            codebaseIndexer.indexWorkspace(localWorkspaceManager.localWorkspaceRoot)
            lspDiagnosticManager.analyzeWorkspace(localWorkspaceManager.localWorkspaceRoot)
        }

        // Launch clean zero-clutter Editor + Terminal split immediately below the top bar
        floatingRoot.post {
            val editorWin = openEditorFloatingWindow()
            val termWin = openTerminalFloatingWindow()
            windowManager.applySnapMode(editorWin, FloatingWindowManager.SnapMode.TOP_HALF)
            windowManager.applySnapMode(termWin, FloatingWindowManager.SnapMode.BOTTOM_HALF)
            windowManager.focusWindow(editorWin)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            event.keyCode == KeyEvent.KEYCODE_P &&
            event.isCtrlPressed &&
            event.isShiftPressed
        ) {
            openCommandPalette()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        activeCodeEditorView?.flushPendingTextChanges()
        codeEditorView?.flushPendingTextChanges()
        mcpHostManager.shutdownAll()
        if (terminalServiceBound) {
            unbindService(terminalServiceConnection)
            terminalServiceBound = false
        }
        if (hostServiceBound) {
            unbindService(hostServiceConnection)
            hostServiceBound = false
        }
        super.onDestroy()
    }

    private fun restoreEditorRecoveryJournal() {
        lifecycleScope.launch {
            val recovered = withContext(Dispatchers.IO) {
                try {
                    val workspaceRoot = localWorkspaceManager.localWorkspaceRoot.canonicalPath
                    editorRecoveryManager.load().filter { tab ->
                        if (tab.isUntitled) true
                        else {
                            val file = File(tab.filePath)
                            val canonical = file.canonicalPath
                            canonical.startsWith("$workspaceRoot${File.separator}") &&
                                (!file.isFile || file.readText() != tab.content)
                        }
                    }
                } catch (error: Exception) {
                    diagnosticsLogger.record("EDITOR", "Could not load editor recovery journal.", error)
                    emptyList()
                }
            }
            if (recovered.isEmpty()) {
                withContext(Dispatchers.IO) {
                    try {
                        editorRecoveryManager.clear()
                    } catch (error: IOException) {
                        diagnosticsLogger.record("EDITOR", "Could not clear obsolete recovery journal.", error)
                    }
                }
                return@launch
            }
            AlertDialog.Builder(this@WorkspaceActivity)
                .setTitle("Recover editor buffers?")
                .setMessage("${recovered.size} editor buffer(s) differ from saved files. Restore them?")
                .setNegativeButton("Discard") { _, _ ->
                    lifecycleScope.launch(Dispatchers.IO) {
                        try {
                            editorRecoveryManager.clear()
                        } catch (error: IOException) {
                            diagnosticsLogger.record("EDITOR", "Could not discard recovery journal.", error)
                        }
                    }
                }
                .setPositiveButton("Restore") { _, _ ->
                    editorViewModel.restoreRecoveredTabs(recovered)
                    openEditorFloatingWindow()
                }
                .show()
        }
    }

    private fun startAndBindServices() {
        val termIntent = Intent(this, TerminalForegroundService::class.java)
        ContextCompat.startForegroundService(this, termIntent)
        bindService(termIntent, terminalServiceConnection, Context.BIND_AUTO_CREATE)

        val hostIntent = Intent(this, WebIdeHostService::class.java)
        bindService(hostIntent, hostServiceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun setCodingKeyboardVisible(visible: Boolean) {
        isCodingKeyboardVisible = visible
        if (visible) codingKeyboardView?.showSmoothly()
        else codingKeyboardView?.visibility = View.GONE
        findViewById<TextView>(R.id.btnTopToggleCodingKeyboard)?.apply {
            setBackgroundResource(if (visible) R.drawable.bg_white_button else R.drawable.bg_window_unfocused)
            setTextColor(getColor(if (visible) R.color.omni_pitch_black else R.color.omni_pure_white))
        }
    }

    private fun openInlineEditorFind(withReplace: Boolean) {
        val editorWin = openEditorFloatingWindow()
        windowManager.focusWindow(editorWin)
        editorFindReplaceBarView?.visibility = View.VISIBLE
        editorReplaceRowView?.visibility = if (withReplace) View.VISIBLE else View.GONE
        editorFindInputView?.requestFocus()
    }

    private fun saveActiveEditorFileWithLsp() {
        val active = editorViewModel.state.value.activeTab ?: return
        editorViewModel.saveActiveFile()
        if (active.externalUri == null) {
            workspaceViewModel.refreshTree()
            lifecycleScope.launch {
                lspDiagnosticManager.analyzeSingleFile(
                    localWorkspaceManager.localWorkspaceRoot,
                    File(active.filePath)
                )
                refreshActiveEditorDiagnostics()
            }
        }
        Toast.makeText(this, "Saving ${active.fileName}", Toast.LENGTH_SHORT).show()
    }

    private fun setupTopBarActions() {
        val btnTopTerminal = findViewById<TextView>(R.id.btnTopToggleTerminal)
        val btnTopCodingKeyboard = findViewById<TextView>(R.id.btnTopToggleCodingKeyboard)
        val btnTopUndo = findViewById<TextView>(R.id.btnTopUndo)
        val btnTopRedo = findViewById<TextView>(R.id.btnTopRedo)
        btnTopTerminal.setBackgroundResource(R.drawable.bg_terminal_toggle_active)
        btnTopTerminal.setTextColor(getColor(R.color.omni_pure_white))

        findViewById<View>(R.id.btnToggleDrawer).setOnClickListener {
            if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.closeDrawer(GravityCompat.START)
            } else {
                drawerLayout.openDrawer(GravityCompat.START)
            }
        }

        // Dedicated One-Tap Terminal Show/Hide Button [>_].
        btnTopTerminal.setOnClickListener {
            val existingTerm = windowManager.findWindow("win_terminal")
            val termVisibleNow = existingTerm != null && existingTerm.frameView.visibility == View.VISIBLE
            if (termVisibleNow && existingTerm != null) {
                windowManager.minimizeWindow(existingTerm)
                isTerminalVisible = false
                btnTopTerminal.setBackgroundResource(R.drawable.bg_terminal_toggle_inactive)
                btnTopTerminal.setTextColor(getColor(R.color.omni_pure_white))
                windowManager.findWindow("win_editor")?.let {
                    windowManager.applySnapMode(it, FloatingWindowManager.SnapMode.MAXIMIZED)
                }
            } else {
                val termWin = openTerminalFloatingWindow()
                isTerminalVisible = true
                btnTopTerminal.setBackgroundResource(R.drawable.bg_terminal_toggle_active)
                btnTopTerminal.setTextColor(getColor(R.color.omni_pure_white))
                windowManager.findWindow("win_editor")?.let {
                    windowManager.applySnapMode(it, FloatingWindowManager.SnapMode.TOP_HALF)
                }
                windowManager.applySnapMode(termWin, FloatingWindowManager.SnapMode.BOTTOM_HALF)
                windowManager.focusWindow(termWin)
            }
        }

        btnTopCodingKeyboard.setOnClickListener {
            openEditorFloatingWindow()
            val keyboard = codingKeyboardView
            if (keyboard == null) {
                Toast.makeText(this, "Open the editor before using the coding keyboard.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setCodingKeyboardVisible(!isCodingKeyboardVisible)
            if (isCodingKeyboardVisible) {
                codeEditorView?.requestFocus()
                WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
            }
        }
        findViewById<View>(R.id.btnTopCommandPalette).setOnClickListener { openCommandPalette() }

        // 5) Undo (↶) & Redo (↷) between Terminal and ⋮
        btnTopUndo.setOnClickListener { editorViewModel.undo() }
        btnTopRedo.setOnClickListener { editorViewModel.redo() }

        // 6) Far Right: Single Unified Control Menu (⋮)
        btnOverflowMenu.setOnClickListener { anchor ->
            showConsolidatedOverflowMenu(anchor)
        }

        // Observe open files and render compact shortened chips with (×) + update Undo/Redo states.
        val topOpenFilesContainer = findViewById<LinearLayout>(R.id.llTopOpenFileChips)
        val density = resources.displayMetrics.density
        lifecycleScope.launch {
            editorViewModel.state.collect { state ->
                val active = state.activeTab
                btnTopUndo.alpha = if (active != null && active.undoStack.isNotEmpty()) 1f else 0.35f
                btnTopRedo.alpha = if (active != null && active.redoStack.isNotEmpty()) 1f else 0.35f

                topOpenFilesContainer.removeAllViews()
                if (state.tabs.isEmpty()) {
                    val emptyChip = TextView(this@WorkspaceActivity).apply {
                        text = "No files"
                        typeface = Typeface.MONOSPACE
                        textSize = 10f
                        setTextColor(getColor(R.color.omni_muted_text))
                        setPadding((6 * density).toInt(), 0, (6 * density).toInt(), 0)
                    }
                    topOpenFilesContainer.addView(emptyChip)
                } else {
                    state.tabs.forEachIndexed { idx, tab ->
                        val isActive = idx == state.activeTabIndex
                        val chip = LinearLayout(this@WorkspaceActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setBackgroundResource(
                                if (isActive) R.drawable.bg_file_pill_active
                                else R.drawable.bg_file_pill_inactive
                            )
                            setPadding((6 * density).toInt(), (2 * density).toInt(), (3 * density).toInt(), (2 * density).toInt())
                        }
                        val tvLabel = TextView(this@WorkspaceActivity).apply {
                            text = if (tab.isDirty) "${tab.fileName}*" else tab.fileName
                            typeface = Typeface.MONOSPACE
                            textSize = 10f
                            maxLines = 1
                            maxWidth = (220 * density).toInt()
                            ellipsize = TextUtils.TruncateAt.END
                            setTextColor(
                                if (isActive) getColor(R.color.omni_pure_white)
                                else getColor(R.color.omni_muted_text)
                            )
                            setOnClickListener {
                                editorViewModel.selectTab(idx)
                                openEditorFloatingWindow()
                            }
                        }
                        val btnClose = TextView(this@WorkspaceActivity).apply {
                            text = "×"
                            typeface = Typeface.MONOSPACE
                            textSize = 12f
                            setTextColor(getColor(R.color.omni_muted_text))
                            setPadding((5 * density).toInt(), 0, (3 * density).toInt(), 0)
                            setOnClickListener { editorViewModel.closeTab(idx) }
                        }
                        chip.addView(tvLabel)
                        chip.addView(btnClose)
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            (26 * density).toInt()
                        ).apply { marginEnd = (4 * density).toInt() }
                        topOpenFilesContainer.addView(chip, lp)
                    }
                }
            }
        }

        // Draggable Edge-Snapping Floating AI Pill [AI Worker ✦]
        setupAiWorkerButton()
    }

    private fun setupAiWorkerButton() {
        val bubble = findViewById<View>(R.id.btnFloatingAiBubble) ?: return
        bubble.setOnClickListener { openFloatingAiWorkerWindow() }
    }

    /**
     * Single Unified Control Menu triggered by top-right (⋮) — zero duplicate menus.
     * Categories: Editor Tools, Templates & Scaffolding, Compute & AI, Hosting & Security, Environment/Git/Mode.
     */
    private fun showConsolidatedOverflowMenu(anchor: View) {
        val menuView = LayoutInflater.from(this).inflate(R.layout.layout_overflow_menu, null)
        val density = resources.displayMetrics.density
        val popup = PopupWindow(
            menuView,
            (304 * density).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = 18f * density
            isOutsideTouchable = true
        }

        val authState = authViewModel.uiState.value
        val tvMode = menuView.findViewById<TextView>(R.id.menuWorkspaceMode)
        tvMode.text = when (authState) {
            is AuthUiState.Authenticated -> "Workspace Mode (Cloud)"
            else -> "Workspace Mode (Local)"
        }
        menuView.findViewById<TextView>(R.id.menuDiagnostics).apply {
            if (diagnosticsLogger.hasUnseenCrashReport()) {
                text = SpannableStringBuilder("App Logs & Crash Reports  !").apply {
                    setSpan(
                        ForegroundColorSpan(Color.parseColor("#F44336")),
                        length - 1,
                        length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
            setOnClickListener {
                popup.dismiss()
                openDiagnosticsLogsDialog()
            }
        }
        menuView.findViewById<View>(R.id.menuCommandPalette).setOnClickListener {
            popup.dismiss()
            openCommandPalette()
        }

        // 1. EDITOR TOOLS
        menuView.findViewById<View>(R.id.menuSaveFile).setOnClickListener {
            popup.dismiss()
            val active = editorViewModel.state.value.activeTab
            if (active == null || active.isUntitled) {
                if (active == null) editorViewModel.newUntitledFile()
                openSaveAsDialog()
            } else {
                saveActiveEditorFileWithLsp()
            }
        }
        menuView.findViewById<View>(R.id.menuSaveAs).setOnClickListener {
            popup.dismiss()
            if (editorViewModel.state.value.activeTab == null) editorViewModel.newUntitledFile()
            openSaveAsDialog()
        }
        menuView.findViewById<View>(R.id.menuFindInFile).setOnClickListener {
            popup.dismiss()
            openInlineEditorFind(withReplace = false)
        }
        menuView.findViewById<View>(R.id.menuFindReplace).setOnClickListener {
            popup.dismiss()
            openInlineEditorFind(withReplace = true)
        }

        // 2. TEMPLATES & SCAFFOLDING
        menuView.findViewById<View>(R.id.menuTemplates).setOnClickListener {
            popup.dismiss()
            TemplatePickerDialogFragment().show(supportFragmentManager, "template-gallery")
        }

        // 3. COMPUTE & AI
        menuView.findViewById<View>(R.id.menuFloatingAiWriter).setOnClickListener {
            popup.dismiss()
            openFloatingAiWorkerWindow()
        }
        menuView.findViewById<View>(R.id.menuAiSwarm).setOnClickListener {
            popup.dismiss()
            openAgentSwarmFloatingWindow()
        }
        menuView.findViewById<View>(R.id.menuKaggleAutoRunner).setOnClickListener {
            popup.dismiss()
            openAutonomousRunnerFloatingWindow()
        }
        menuView.findViewById<View>(R.id.menuMcpSkillsHub).setOnClickListener {
            popup.dismiss()
            openMcpHubFloatingWindow()
        }

        // 4. HOSTING & SECURITY
        menuView.findViewById<View>(R.id.menuHostServer).setOnClickListener {
            popup.dismiss()
            openHostServerFloatingWindow()
        }
        menuView.findViewById<View>(R.id.menuSecretsVault).setOnClickListener {
            popup.dismiss()
            openSecretsVaultFloatingWindow()
        }

        // 5. ENVIRONMENT, GIT & MODE
        menuView.findViewById<View>(R.id.menuToolchains).setOnClickListener {
            popup.dismiss()
            openToolchainsFloatingWindow()
        }
        menuView.findViewById<View>(R.id.menuBuildStudio).setOnClickListener {
            popup.dismiss()
            openBuildStudioFloatingWindow()
        }
        menuView.findViewById<View>(R.id.menuGitBranch).setOnClickListener {
            popup.dismiss()
            handleCloudSyncAction()
        }
        menuView.findViewById<View>(R.id.menuSourceControl).setOnClickListener {
            popup.dismiss()
            openGitSourceControlDialog()
        }
        menuView.findViewById<View>(R.id.menuSettings).setOnClickListener {
            popup.dismiss()
            openSettingsDialog()
        }
        tvMode.setOnClickListener {
            popup.dismiss()
            if (authState is AuthUiState.Authenticated) {
                openSettingsDialog()
            } else {
                authViewModel.signInWithNativeGoogle(this)
            }
        }
        popup.showAsDropDown(anchor, 0, (4 * density).toInt(), Gravity.END)
    }

        private fun openDiagnosticsLogsDialog() {
            val content = LayoutInflater.from(this).inflate(R.layout.layout_diagnostics_logs, null)
            val logView = content.findViewById<TextView>(R.id.tvDiagnosticsLogContent)
            val tabs = listOf(
                content.findViewById<TextView>(R.id.diagnosticsTabCrash),
                content.findViewById<TextView>(R.id.diagnosticsTabRuntime),
                content.findViewById<TextView>(R.id.diagnosticsTabBuild)
            )
            var selectedTab = 0
            val dialog = AlertDialog.Builder(this)
                .setView(content)
                .setPositiveButton("Close", null)
                .create()

            fun currentLog(): String = when (selectedTab) {
                0 -> diagnosticsLogger.crashReports().joinToString("\n\n") { report ->
                    "${report.name}\n${diagnosticsLogger.readCrashReport(report)}"
                }.ifBlank { "No crash reports have been recorded." }
                1 -> diagnosticsLogger.runtimeLogs().ifBlank { "No runtime or network errors have been recorded." }
                else -> diagnosticsLogger.buildAndLspLogs().ifBlank { "No build or LSP errors have been recorded." }
            }

            fun refresh() {
                tabs.forEachIndexed { index, tab ->
                    val active = index == selectedTab
                    tab.setBackgroundResource(if (active) R.drawable.bg_white_button else R.drawable.bg_window_unfocused)
                    tab.setTextColor(getColor(if (active) R.color.omni_pitch_black else R.color.omni_pure_white))
                }
                logView.text = try {
                    currentLog()
                } catch (error: IOException) {
                    "Could not read the selected log: ${error.localizedMessage}"
                } catch (error: SecurityException) {
                    "Permission denied while reading the selected log."
                }
            }

            tabs.forEachIndexed { index, tab ->
                tab.setOnClickListener {
                    selectedTab = index
                    refresh()
                }
            }
            content.findViewById<View>(R.id.btnDiagnosticsCopy).setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("OmniCodespace log", currentLog()))
                Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
            }
            content.findViewById<View>(R.id.btnDiagnosticsExport).setOnClickListener {
                pendingDiagnosticsExport = currentLog()
                diagnosticsExportLauncher.launch("omnicodespace-${listOf("crash", "runtime", "build-lsp")[selectedTab]}.log")
            }
            content.findViewById<View>(R.id.btnDiagnosticsClear).setOnClickListener {
                AlertDialog.Builder(this)
                    .setMessage("Clear the selected log records?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        if (selectedTab == 0) diagnosticsLogger.clearCrashReports()
                        else diagnosticsLogger.clearRuntimeLogs()
                        diagnosticsLogger.markCrashReportsViewed()
                        refresh()
                    }
                    .show()
            }
            content.findViewById<View>(R.id.btnDiagnosticsSendAi).setOnClickListener {
                val logText = currentLog().takeLast(20_000)
                if (logText.isBlank()) {
                    Toast.makeText(this, "There are no logs to send.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                dialog.dismiss()
                openFloatingAiWorkerWindow()
                val worker = floatingAiWorkerView ?: return@setOnClickListener
                worker.selectMode(FloatingAiMode.FIX_ERROR)
                worker.selectScope(AiContextScope.WHOLE_REPO)
                worker.setPromptAndSubmit(
                    "Analyze these OmniCodespace app diagnostics. Identify likely root cause and a safe fix. " +
                        "Do not repeat credentials or sensitive values if present.\n\n```text\n$logText\n```"
                )
            }
            refresh()
            diagnosticsLogger.markCrashReportsViewed()
            dialog.show()
        }

        private data class CommandPaletteAction(
            val label: String,
            val detail: String,
            val run: () -> Unit
        )

        private fun openCommandPalette() {
            val view = LayoutInflater.from(this).inflate(R.layout.layout_command_palette, null)
            val search = view.findViewById<EditText>(R.id.etCommandPaletteSearch)
            val results = view.findViewById<RecyclerView>(R.id.rvCommandPaletteResults)
            val actions = mutableListOf<CommandPaletteAction>()
            actions += listOf(
                CommandPaletteAction("Save Active File", "Editor · Save", ::saveActiveEditorFileWithLsp),
                CommandPaletteAction("Save As", "Editor · Choose a destination", ::openSaveAsDialog),
                CommandPaletteAction("Find in File", "Editor · Search current file") { openInlineEditorFind(false) },
                CommandPaletteAction("Find and Replace", "Editor · Replace matches") { openInlineEditorFind(true) },
                CommandPaletteAction("Undo", "Editor · Undo last edit") { editorViewModel.undo() },
                CommandPaletteAction("Redo", "Editor · Redo last edit") { editorViewModel.redo() },
                CommandPaletteAction("Toggle Terminal", "Workspace · Show or hide terminal") {
                    findViewById<View>(R.id.btnTopToggleTerminal).performClick()
                },
                CommandPaletteAction("Toggle Coding Keyboard", "Workspace · OmniCodingKeyboard") {
                    findViewById<View>(R.id.btnTopToggleCodingKeyboard).performClick()
                },
                CommandPaletteAction("App Logs and Crash Reports", "Diagnostics · Runtime, crashes, build/LSP") {
                    openDiagnosticsLogsDialog()
                },
                CommandPaletteAction("Toolchains and Runtimes", "Environment · Search runtime catalog") {
                    openToolchainsFloatingWindow()
                },
                CommandPaletteAction("Git Source Control", "Git · Status, stage, commit, branch diff") {
                    openGitSourceControlDialog()
                },
                CommandPaletteAction("Settings", "Workspace · Account and app settings", ::openSettingsDialog),
                CommandPaletteAction("Git Status", "Git · git status --short") {
                    openTerminalFloatingWindow()
                    terminalView?.runCommandInActiveSession("git status --short")
                },
                CommandPaletteAction("Git Diff Summary", "Git · git diff --stat") {
                    openTerminalFloatingWindow()
                    terminalView?.runCommandInActiveSession("git diff --stat")
                }
            )
            editorViewModel.state.value.tabs.forEachIndexed { index, tab ->
                actions += CommandPaletteAction("File: ${tab.fileName}", tab.filePath) {
                    editorViewModel.selectTab(index)
                    openEditorFloatingWindow(File(tab.filePath).takeIf { it.isFile })
                }
            }
            workspaceViewModel.nodes.value.filterNot { it.isDirectory }.forEach { node ->
                actions += CommandPaletteAction("File: ${node.file.name}", node.relativePath) {
                    editorViewModel.openFile(node.file)
                    openEditorFloatingWindow(node.file)
                }
            }

            actions += CommandPaletteAction("Go to Line / Symbol", "Editor · Navigate current file") {
                activeCodeEditorView?.let(::openGoToLineSymbol)
            }
            actions += CommandPaletteAction("Duplicate Line", "Editor · Duplicate current line") {
                activeCodeEditorView?.duplicateCurrentLine()
            }
            actions += CommandPaletteAction("Toggle Line Comment", "Editor · Comment or uncomment") {
                activeCodeEditorView?.toggleCommentCurrentLine()
            }
            actions += CommandPaletteAction("Move Line Up", "Editor · Move current line up") {
                activeCodeEditorView?.moveCurrentLine(-1)
            }
            actions += CommandPaletteAction("Move Line Down", "Editor · Move current line down") {
                activeCodeEditorView?.moveCurrentLine(1)
            }
            actions += CommandPaletteAction("Format Code", "Editor · Trim trailing whitespace") {
                activeCodeEditorView?.formatCode()
            }
            actions += CommandPaletteAction("Select Next Occurrence", "Editor · Extend selection to next match") {
                activeCodeEditorView?.selectNextOccurrence()
            }

            val activeContent = editorViewModel.state.value.activeTab?.content.orEmpty()
            val symbolPattern = Regex(
                """(?m)^\s*(?:fun|class|interface|object|def|function|fn|struct|enum|trait)\s+([A-Za-z_$][\w$]*)"""
            )
            symbolPattern.findAll(activeContent).forEach { match ->
                val symbolName = match.groupValues[1]
                val line = activeContent.take(match.range.first).count { it == '\n' } + 1
                actions += CommandPaletteAction("Symbol: $symbolName", "Active file · line $line") {
                    goToEditorOffset(match.range.first)
                }
            }

            lateinit var dialog: AlertDialog
            var filteredActions: List<CommandPaletteAction> = actions
            val adapter = object : RecyclerView.Adapter<PaletteViewHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PaletteViewHolder =
                    PaletteViewHolder(TextView(parent.context).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(12, 4, 12, 4)
                        typeface = Typeface.MONOSPACE
                        textSize = 12f
                        setTextColor(getColor(R.color.omni_pure_white))
                        setBackgroundResource(R.drawable.bg_window_unfocused)
                    })

                override fun onBindViewHolder(holder: PaletteViewHolder, position: Int) {
                    val action = filteredActions[position]
                    holder.text.text = "${action.label}\n${action.detail}"
                    holder.text.setOnClickListener {
                        dialog.dismiss()
                        action.run()
                    }
                }

                override fun getItemCount(): Int = filteredActions.size
            }
            results.layoutManager = LinearLayoutManager(this)
            results.adapter = adapter
            fun filter(query: String) {
                filteredActions = actions.mapNotNull { item ->
                    fuzzyScore(query, "${item.label} ${item.detail}")?.let { it to item }
                }.sortedWith(compareByDescending<Pair<Int, CommandPaletteAction>> { it.first }
                    .thenBy { it.second.label })
                    .take(100)
                    .map { it.second }
                adapter.notifyDataSetChanged()
            }
            search.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = filter(s?.toString().orEmpty())
                override fun afterTextChanged(s: Editable?) = Unit
            })
            search.setOnEditorActionListener { _, _, _ ->
                filteredActions.firstOrNull()?.let { action ->
                    dialog.dismiss()
                    action.run()
                }
                true
            }
            dialog = AlertDialog.Builder(this).setView(view).setNegativeButton("Close", null).create()
            filter("")
            dialog.show()
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            search.requestFocus()
        }

        private class PaletteViewHolder(val text: TextView) : RecyclerView.ViewHolder(text)

        private fun fuzzyScore(query: String, candidate: String): Int? {
            val needle = query.trim().lowercase()
            val haystack = candidate.lowercase()
            if (needle.isBlank()) return 0
            if (haystack == needle) return 300
            if (haystack.startsWith(needle)) return 200
            if (haystack.contains(needle)) return 100
            var matchIndex = 0
            var score = 0
            haystack.forEachIndexed { index, char ->
                if (matchIndex < needle.length && char == needle[matchIndex]) {
                    score += if (index == 0 || !haystack[index - 1].isLetterOrDigit()) 4 else 1
                    matchIndex++
                }
            }
            return if (matchIndex == needle.length) score else null
        }

        private fun goToEditorOffset(offset: Int) {
            val editor = activeCodeEditorView ?: codeEditorView ?: return
            editor.requestFocus()
            editor.setSelection(offset.coerceIn(0, editor.length()))
            WindowInsetsControllerCompat(window, editor).hide(WindowInsetsCompat.Type.ime())
        }

        private fun openGoToLineSymbol(editor: CodeEditorView) {
            val input = EditText(this).apply {
                hint = "Line number or symbol name"
                setTextColor(getColor(R.color.omni_pure_white))
                setHintTextColor(getColor(R.color.omni_muted_text))
                setSingleLine(true)
            }
            val symbols = editor.symbolLines()
            val dialog = AlertDialog.Builder(this)
                .setTitle("Go to Line / Symbol")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Symbols (${symbols.size})") { _, _ ->
                    if (symbols.isNotEmpty()) {
                        AlertDialog.Builder(this)
                            .setTitle("Go to Symbol")
                            .setItems(symbols.map { "${it.first} · line ${it.second}" }.toTypedArray()) { _, index ->
                                editor.requestFocus()
                                editor.jumpToLine(symbols[index].second)
                            }
                            .show()
                    }
                }
                .setPositiveButton("Go", null)
                .create()
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val target = input.text?.toString()?.trim().orEmpty()
                    val line = target.toIntOrNull()
                        ?: symbols.firstOrNull { it.first.equals(target, ignoreCase = true) }?.second
                    if (line == null || line < 1) {
                        input.error = "Enter a valid line number or symbol."
                        return@setOnClickListener
                    }
                    dialog.dismiss()
                    editor.requestFocus()
                    editor.jumpToLine(line)
                }
            }
            dialog.show()
        }

    private fun openSettingsDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_settings_updater, null)
        val profileAvatar = view.findViewById<TextView>(R.id.tvGoogleProfileAvatar)
        val profileName = view.findViewById<TextView>(R.id.tvGoogleProfileName)
        val profileEmail = view.findViewById<TextView>(R.id.tvGoogleProfileEmail)
        val accountStatus = view.findViewById<TextView>(R.id.tvGoogleAccountStatus)
        val linkGoogle = view.findViewById<View>(R.id.btnLinkGoogleAccount)
        val signOut = view.findViewById<View>(R.id.btnSignOutGoogle)
        val installedVersion = view.findViewById<TextView>(R.id.tvInstalledAppVersion)
        val autoCheck = view.findViewById<SwitchMaterial>(R.id.switchAutoCheckUpdates)
        val checkUpdates = view.findViewById<View>(R.id.btnCheckAppUpdates)
        val updateStatus = view.findViewById<TextView>(R.id.tvAppUpdateStatus)
        val updateNotes = view.findViewById<TextView>(R.id.tvAppUpdateNotes)
        val downloadProgress = view.findViewById<ProgressBar>(R.id.progressAppUpdateDownload)
        val downloadInstall = view.findViewById<View>(R.id.btnDownloadInstallUpdate)
        var availableUpdate: AppReleaseUpdate? = null
        var verifiedApk: File? = null
        var updateJob: Job? = null

        installedVersion.text =
            "Installed ${BuildConfig.VERSION_NAME} · versionCode ${BuildConfig.VERSION_CODE}"
        autoCheck.isChecked = appUpdateManager.isAutoCheckEnabled()

        val dialog = AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(view)
            .setNegativeButton("Close", null)
            .create()

        fun renderAccount(state: AuthUiState) {
            when (state) {
                is AuthUiState.Authenticated -> {
                    profileName.text = state.displayName?.takeIf { it.isNotBlank() } ?: "Google account"
                    profileEmail.text = state.email
                    profileAvatar.text = state.displayName?.firstOrNull()?.uppercase()
                        ?: state.email.firstOrNull()?.uppercase()
                        ?: "G"
                    linkGoogle.visibility = View.GONE
                    linkGoogle.isEnabled = false
                    signOut.visibility = View.VISIBLE
                    accountStatus.visibility = View.GONE
                }
                is AuthUiState.LocalMode -> {
                    profileName.text = "Work locally"
                    profileEmail.text = "No Google account linked"
                    profileAvatar.text = "G"
                    linkGoogle.visibility = View.VISIBLE
                    linkGoogle.isEnabled = !state.isUpgrading
                    signOut.visibility = View.GONE
                    accountStatus.text = if (state.isUpgrading) {
                        "Opening the Google account chooser..."
                    } else {
                        state.errorMessage.orEmpty()
                    }
                    accountStatus.visibility =
                        if (state.isUpgrading || !state.errorMessage.isNullOrBlank()) View.VISIBLE else View.GONE
                }
                is AuthUiState.Unauthenticated -> {
                    profileName.text = "Sign in to sync"
                    profileEmail.text = "No Google account linked"
                    profileAvatar.text = "G"
                    linkGoogle.visibility = View.VISIBLE
                    linkGoogle.isEnabled = !state.isLoading
                    signOut.visibility = View.GONE
                    accountStatus.text = when {
                        state.isLoading -> "Opening the Google account chooser..."
                        else -> state.errorMessage.orEmpty()
                    }
                    accountStatus.visibility =
                        if (state.isLoading || !state.errorMessage.isNullOrBlank()) View.VISIBLE else View.GONE
                }
            }
        }

        val authStateJob = lifecycleScope.launch {
            authViewModel.uiState.collect { state -> renderAccount(state) }
        }
        dialog.setOnDismissListener {
            authStateJob.cancel()
            updateJob?.cancel()
        }
        dialog.setOnShowListener {
            autoCheck.setOnCheckedChangeListener { _, enabled ->
                appUpdateManager.setAutoCheckEnabled(enabled)
            }
            linkGoogle.setOnClickListener {
                authViewModel.signInWithNativeGoogle(this)
            }
            signOut.setOnClickListener {
                authViewModel.signOut()
            }

            fun checkLatestRelease() {
                updateJob?.cancel()
                availableUpdate = null
                downloadInstall.isEnabled = false
                downloadInstall.visibility = View.GONE
                updateNotes.visibility = View.GONE
                downloadProgress.visibility = View.GONE
                updateStatus.text = "Checking GitHub Releases..."
                updateJob = lifecycleScope.launch {
                    appUpdateManager.checkForUpdate(BuildConfig.VERSION_NAME)
                        .onSuccess { update ->
                            if (!dialog.isShowing) return@onSuccess
                            if (update == null) {
                                updateStatus.text = "You're running the latest available release."
                                return@onSuccess
                            }
                            availableUpdate = update
                            updateNotes.text = update.notes.ifBlank { "No release notes were provided." }
                            updateNotes.visibility = View.VISIBLE
                            downloadInstall.visibility = View.VISIBLE
                            downloadInstall.isEnabled = update.sha256 != null
                            updateStatus.text = if (update.sha256 != null) {
                                "Update ${update.tagName} is available · ${update.assetName}"
                            } else {
                                "Update ${update.tagName} found, but GitHub did not publish an APK SHA-256 digest. Installation is disabled until the release is verifiable."
                            }
                        }
                        .onFailure { error ->
                            if (dialog.isShowing) {
                                updateStatus.text = "Update check failed: ${error.localizedMessage ?: "Unknown error"}"
                            }
                        }
                }
            }

            checkUpdates.setOnClickListener { checkLatestRelease() }
            downloadInstall.setOnClickListener {
                val update = availableUpdate ?: return@setOnClickListener
                verifiedApk?.takeIf { it.isFile }?.let { apk ->
                    installDownloadedUpdate(apk, updateStatus)
                    return@setOnClickListener
                }
                downloadInstall.isEnabled = false
                downloadProgress.progress = 0
                downloadProgress.visibility = View.VISIBLE
                updateStatus.text = "Downloading and verifying ${update.assetName}..."
                updateJob?.cancel()
                updateJob = lifecycleScope.launch {
                    appUpdateManager.downloadUpdate(update) { downloaded, total ->
                        runOnUiThread {
                            if (dialog.isShowing && total > 0) {
                                downloadProgress.progress =
                                    ((downloaded.toDouble() / total) * 100).toInt().coerceIn(0, 100)
                                updateStatus.text =
                                    "Downloading ${downloaded / 1024} / ${total / 1024} KB · verifying SHA-256"
                            }
                        }
                    }.onSuccess { apk ->
                        if (!dialog.isShowing) return@onSuccess
                        verifiedApk = apk
                        downloadProgress.progress = 100
                        updateStatus.text = "APK integrity verified. Opening Android installer..."
                        downloadInstall.isEnabled = true
                        installDownloadedUpdate(apk, updateStatus)
                    }.onFailure { error ->
                        if (dialog.isShowing) {
                            downloadInstall.isEnabled = true
                            updateStatus.text = "Update download failed: ${error.localizedMessage ?: "Unknown error"}"
                        }
                    }
                }
            }
            if (autoCheck.isChecked) checkLatestRelease()
        }
        dialog.show()
    }

    private fun installDownloadedUpdate(apk: File, statusView: TextView) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()
        ) {
            statusView.text = "Allow installs from OmniCodespace in Android settings, then tap Download & Install again."
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (error: Exception) {
                statusView.text = "Could not open Android install-permission settings: ${error.localizedMessage}"
            }
            return
        }

        try {
            val apkUri = FileProvider.getUriForFile(
                this,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                apk
            )
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = apkUri
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }
            startActivity(installIntent)
        } catch (error: Exception) {
            statusView.text = "Could not open Android's package installer: ${error.localizedMessage}"
        }
    }

    private fun handleCloudSyncAction() {
        when (val state = authViewModel.uiState.value) {
            is AuthUiState.LocalMode -> authViewModel.signInWithNativeGoogle(this)
            is AuthUiState.Authenticated -> {
                if (!state.githubConnected) {
                    authViewModel.connectGitHubOAuth(this)
                } else {
                    openGitSourceControlDialog()
                }
            }
            else -> authViewModel.signInWithNativeGoogle(this)
        }
    }

    private fun openGitSourceControlDialog() {
        val content = LayoutInflater.from(this).inflate(R.layout.layout_source_control, null)
        val branchView = content.findViewById<TextView>(R.id.tvSourceControlBranch)
        val changesView = content.findViewById<TextView>(R.id.tvSourceControlChanges)
        val root = localWorkspaceManager.localWorkspaceRoot
        val dialog = AlertDialog.Builder(this)
            .setTitle("Git Source Control")
            .setView(content)
            .setNegativeButton("Close", null)
            .create()

        fun refresh() {
            lifecycleScope.launch {
                try {
                    val head = File(root, ".git/HEAD").takeIf { it.isFile }?.readText()?.trim().orEmpty()
                    branchView.text = if (head.startsWith("ref: refs/heads/")) {
                        "HEAD ↔ Working Tree · ${head.substringAfterLast('/')}"
                    } else {
                        "HEAD ↔ Working Tree · branch unknown"
                    }
                    val status = gitSyncEngine.getFileStatus(root)
                    changesView.text = if (status.isEmpty()) {
                        "Working tree clean."
                    } else {
                        status.toSortedMap().entries.joinToString("\n") { (path, code) ->
                            "$code  $path"
                        }
                    }
                } catch (error: Exception) {
                    diagnosticsLogger.record("GIT", "Could not read repository status.", error)
                    changesView.text = "Git status failed: ${error.localizedMessage}"
                }
            }
        }

        content.findViewById<View>(R.id.btnSourceControlRefresh).setOnClickListener { refresh() }
        content.findViewById<View>(R.id.btnSourceControlStage).setOnClickListener {
            lifecycleScope.launch {
                gitSyncEngine.stageAll(root)
                    .onSuccess { refresh() }
                    .onFailure { error ->
                        diagnosticsLogger.record("GIT", "Could not stage workspace files.", error)
                        Toast.makeText(this@WorkspaceActivity, "Stage failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
            }
        }
        content.findViewById<View>(R.id.btnSourceControlDiff).setOnClickListener {
            val active = editorViewModel.state.value.activeTab
            val relativePath = active?.filePath?.takeIf { it.startsWith(root.canonicalPath) }
                ?.let { File(it).canonicalPath.removePrefix(root.canonicalPath).trimStart(File.separatorChar) }
            if (relativePath.isNullOrBlank()) {
                AlertDialog.Builder(this)
                    .setTitle("HEAD ↔ Working Tree")
                    .setMessage(changesView.text.ifBlank { "Open a workspace file to view its line diff." })
                    .setPositiveButton("Close", null)
                    .show()
                return@setOnClickListener
            }
            lifecycleScope.launch {
                try {
                    val text = gitSyncEngine.getFileDiffPatch(root, relativePath)
                        .ifBlank { "No line changes in $relativePath." }
                    AlertDialog.Builder(this@WorkspaceActivity)
                        .setTitle("HEAD ↔ Working Tree · $relativePath")
                        .setMessage(text)
                        .setPositiveButton("Close", null)
                        .show()
                } catch (error: Exception) {
                    diagnosticsLogger.record("GIT", "Could not calculate the active file diff.", error)
                    Toast.makeText(this@WorkspaceActivity, "Diff failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
        content.findViewById<View>(R.id.btnSourceControlBranch).setOnClickListener {
            lifecycleScope.launch {
                try {
                    val branches = gitSyncEngine.listBranches(root)
                    if (branches.isEmpty()) {
                        Toast.makeText(this@WorkspaceActivity, "No local branches yet.", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    AlertDialog.Builder(this@WorkspaceActivity)
                        .setTitle("Switch Branch")
                        .setItems(branches.toTypedArray()) { _, index ->
                            lifecycleScope.launch {
                                gitSyncEngine.switchOrCreateBranch(root, branches[index])
                                    .onSuccess {
                                        refresh()
                                        workspaceViewModel.refreshTree()
                                    }
                                    .onFailure { error ->
                                        diagnosticsLogger.record("GIT", "Branch switch failed.", error)
                                        Toast.makeText(this@WorkspaceActivity, "Branch switch failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                                    }
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } catch (error: Exception) {
                    diagnosticsLogger.record("GIT", "Could not list repository branches.", error)
                    Toast.makeText(this@WorkspaceActivity, "Branch list failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
        content.findViewById<View>(R.id.btnSourceControlPull).setOnClickListener {
            lifecycleScope.launch {
                gitSyncEngine.pull(root)
                    .onSuccess {
                        Toast.makeText(this@WorkspaceActivity, it, Toast.LENGTH_SHORT).show()
                        refresh()
                        workspaceViewModel.refreshTree()
                    }
                    .onFailure { error ->
                        if (error is GitMergeConflictException) {
                            showGitConflictResolver(root, error.paths, ::refresh)
                        } else {
                            diagnosticsLogger.record("GIT", "Pull failed.", error)
                            Toast.makeText(this@WorkspaceActivity, "Pull failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                        }
                    }
            }
        }
        content.findViewById<View>(R.id.btnSourceControlPush).setOnClickListener {
            lifecycleScope.launch {
                try {
                    val origin = gitSyncEngine.getOriginUrl(root)
                    if (origin == null) {
                        Toast.makeText(this@WorkspaceActivity, "Configure an origin remote before pushing.", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val branch = gitSyncEngine.getCurrentBranch(root)
                    gitSyncEngine.pushToGitHub(root, origin, branch)
                        .onSuccess {
                            Toast.makeText(this@WorkspaceActivity, "Push completed.", Toast.LENGTH_SHORT).show()
                            refresh()
                        }
                        .onFailure { error ->
                            if (error is GitRemoteRejectedException) {
                                lifecycleScope.launch {
                                    gitSyncEngine.pull(root)
                                        .onSuccess {
                                            Toast.makeText(
                                                this@WorkspaceActivity,
                                                "Remote changes merged. Review and push again.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                            refresh()
                                            workspaceViewModel.refreshTree()
                                        }
                                        .onFailure { pullError ->
                                            if (pullError is GitMergeConflictException) {
                                                showGitConflictResolver(root, pullError.paths, ::refresh)
                                            } else {
                                                diagnosticsLogger.record("GIT", "Pull after non-fast-forward push failed.", pullError)
                                                Toast.makeText(
                                                    this@WorkspaceActivity,
                                                    "Remote rejected push; pull failed: ${pullError.localizedMessage}",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                }
                            } else {
                                diagnosticsLogger.record("GIT", "Push failed.", error)
                                Toast.makeText(this@WorkspaceActivity, "Push failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                            }
                        }
                } catch (error: Exception) {
                    diagnosticsLogger.record("GIT", "Could not start push.", error)
                    Toast.makeText(this@WorkspaceActivity, "Push failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
        content.findViewById<View>(R.id.btnSourceControlCommit).setOnClickListener {
            val message = EditText(this).apply {
                hint = "Commit message"
                setTextColor(getColor(R.color.omni_pure_white))
                setHintTextColor(getColor(R.color.omni_muted_text))
            }
            AlertDialog.Builder(this)
                .setTitle("Commit staged changes")
                .setView(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Commit", null)
                .create()
                .also { commitDialog ->
                    commitDialog.setOnShowListener {
                        commitDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            val commitMessage = message.text?.toString()?.trim().orEmpty()
                            if (commitMessage.isBlank()) {
                                message.error = "Enter a commit message."
                                return@setOnClickListener
                            }
                            commitDialog.dismiss()
                            lifecycleScope.launch {
                                gitSyncEngine.commit(root, commitMessage)
                                    .onSuccess { hash ->
                                        Toast.makeText(this@WorkspaceActivity, "Created commit $hash", Toast.LENGTH_SHORT).show()
                                        refresh()
                                    }
                                    .onFailure { error ->
                                        diagnosticsLogger.record("GIT", "Commit failed.", error)
                                        Toast.makeText(this@WorkspaceActivity, "Commit failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                                    }
                            }
                        }
                    }
                    commitDialog.show()
                }
        }
        dialog.setOnShowListener { refresh() }
        dialog.show()
    }

    private fun showGitConflictResolver(
        root: File,
        paths: List<String>,
        refresh: () -> Unit
    ) {
        AlertDialog.Builder(this)
            .setTitle("Resolve Git Merge Conflicts")
            .setMessage(paths.joinToString("\n").ifBlank { "The remote update was rejected." })
            .setPositiveButton("Keep Local") { _, _ ->
                resolveGitConflicts(root, paths, keepLocal = true, refresh = refresh)
            }
            .setNegativeButton("Accept Remote") { _, _ ->
                resolveGitConflicts(root, paths, keepLocal = false, refresh = refresh)
            }
            .setNeutralButton("Open Conflict Markers") { _, _ ->
                if (paths.isEmpty()) return@setNeutralButton
                AlertDialog.Builder(this)
                    .setTitle("Open conflict file")
                    .setItems(paths.toTypedArray()) { _, index ->
                        lifecycleScope.launch {
                            try {
                                val rootPath = root.canonicalPath
                                val file = File(root, paths[index]).canonicalFile
                                if (!file.toPath().startsWith(File(rootPath).toPath())) {
                                    throw SecurityException("Conflict file is outside the workspace.")
                                }
                                val content = withContext(Dispatchers.IO) { file.readText() }
                                val existingIndex = editorViewModel.state.value.tabs
                                    .indexOfFirst { it.filePath == file.absolutePath }
                                if (existingIndex >= 0) {
                                    editorViewModel.updateFileContent(file.absolutePath, content)
                                    editorViewModel.selectTab(existingIndex)
                                } else {
                                    editorViewModel.openFile(file)
                                }
                                openEditorFloatingWindow(file)
                            } catch (error: Exception) {
                                diagnosticsLogger.record("GIT", "Could not open merge conflict markers.", error)
                                Toast.makeText(this@WorkspaceActivity, "Could not open conflict file: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .show()
    }

    private fun resolveGitConflicts(root: File, paths: List<String>, keepLocal: Boolean, refresh: () -> Unit) {
        lifecycleScope.launch {
            gitSyncEngine.resolveConflicts(root, paths, keepLocal)
                .onSuccess {
                    Toast.makeText(
                        this@WorkspaceActivity,
                        if (keepLocal) "Kept local versions." else "Accepted remote versions.",
                        Toast.LENGTH_SHORT
                    ).show()
                    refresh()
                    workspaceViewModel.refreshTree()
                }
                .onFailure { error ->
                    diagnosticsLogger.record("GIT", "Conflict resolution failed.", error)
                    Toast.makeText(this@WorkspaceActivity, "Conflict resolution failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                }
        }
    }

    private fun openSaveAsDialog() {
        val active = editorViewModel.state.value.activeTab ?: run {
            editorViewModel.newUntitledFile()
            editorViewModel.state.value.activeTab
        } ?: return
        val root = localWorkspaceManager.localWorkspaceRoot
        val content = LayoutInflater.from(this).inflate(R.layout.layout_save_file_dialog, null)
        val pathLabel = content.findViewById<TextView>(R.id.tvSavePickerPath)
        val folderList = content.findViewById<LinearLayout>(R.id.llSavePickerFolders)
        val fileName = content.findViewById<EditText>(R.id.etSaveFileName)
        val saveDialog = AlertDialog.Builder(this)
            .setTitle("Save As")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()

        fun showFolders(directory: File) {
            savePickerDirectory = directory
            pathLabel.text = directory.absolutePath
            folderList.removeAllViews()
            val folders = buildList {
                if (directory != root) directory.parentFile?.let(::add)
                addAll(
                    directory.listFiles()
                        ?.filter { it.isDirectory && it.canonicalPath.startsWith("${root.canonicalPath}${File.separator}") }
                        ?.sortedBy { it.name.lowercase() }
                        .orEmpty()
                )
            }
            folders.forEach { folder ->
                val isParent = folder == directory.parentFile
                val row = TextView(this).apply {
                    text = if (isParent) "↑ .." else "▸ ${folder.name}/"
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(getColor(R.color.omni_pure_white))
                    setPadding(12, 12, 12, 12)
                    setOnClickListener { showFolders(folder) }
                }
                folderList.addView(row)
            }
        }

        fileName.setText(active.fileName.takeUnless { it == "Untitled" }.orEmpty())
        content.findViewById<View>(R.id.btnSaveExternalFolder).setOnClickListener {
            val name = fileName.text?.toString()?.trim().orEmpty()
            if (name.isBlank() || name.contains('/') || name.contains('\\')) {
                fileName.error = "Enter a valid file name first."
                return@setOnClickListener
            }
            pendingExternalSaveName = name
            saveToExternalFolderLauncher.launch(null)
        }
        saveDialog.setOnShowListener {
            saveDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = fileName.text?.toString()?.trim().orEmpty()
                if (name.isBlank() || name == "." || name == ".." ||
                    name.contains('/') || name.contains('\\')
                ) {
                    fileName.error = "Enter a valid file name."
                    return@setOnClickListener
                }
                val directory = savePickerDirectory ?: root
                val destination = File(directory, name)
                if (!destination.canonicalPath.startsWith("${root.canonicalPath}${File.separator}")) {
                    fileName.error = "Choose a location inside the workspace."
                    return@setOnClickListener
                }
                editorViewModel.saveActiveAs(destination)
                saveDialog.dismiss()
                Toast.makeText(this, "Saving $name", Toast.LENGTH_SHORT).show()
            }
        }
        saveDialog.show()
        showFolders(root)
    }

    private fun importDocuments(uris: List<Uri>) {
        if (uris.isEmpty()) return
        lifecycleScope.launch {
            try {
                val importedFiles = withContext(Dispatchers.IO) {
                    var count = 0
                    uris.forEach { uri ->
                        val name = queryDisplayName(uri)
                        contentResolver.openInputStream(uri)?.use { input ->
                            if (name.endsWith(".zip", ignoreCase = true)) {
                                count += com.omnicodespace.ide.util.ZipArchiveHelper.importZipToDirectory(
                                    input,
                                    localWorkspaceManager.localWorkspaceRoot
                                )
                            } else {
                                val safeName = name.substringAfterLast('/').substringAfterLast('\\')
                                require(safeName.isNotBlank() && safeName != "." && safeName != "..") {
                                    "The selected file has an invalid name."
                                }
                                val destination = uniqueImportFile(safeName)
                                FileOutputStream(destination).use { output -> input.copyTo(output) }
                                count++
                            }
                        } ?: throw IOException("Unable to read the selected document.")
                    }
                    count
                }
                workspaceViewModel.refreshTree()
                Toast.makeText(this@WorkspaceActivity, "Imported $importedFiles file(s)", Toast.LENGTH_SHORT).show()
            } catch (error: IOException) {
                Toast.makeText(this@WorkspaceActivity, "Import failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: SecurityException) {
                Toast.makeText(this@WorkspaceActivity, "Import permission failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: IllegalArgumentException) {
                Toast.makeText(this@WorkspaceActivity, "Import failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: IllegalStateException) {
                Toast.makeText(this@WorkspaceActivity, "Import failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun importDocumentTree(treeUri: Uri) {
        lifecycleScope.launch {
            try {
                contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val copied = withContext(Dispatchers.IO) {
                    copyDocumentTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri), "")
                }
                workspaceViewModel.refreshTree()
                Toast.makeText(this@WorkspaceActivity, "Imported $copied file(s)", Toast.LENGTH_SHORT).show()
            } catch (error: IOException) {
                Toast.makeText(this@WorkspaceActivity, "Folder import failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: SecurityException) {
                Toast.makeText(this@WorkspaceActivity, "Folder access failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: IllegalArgumentException) {
                Toast.makeText(this@WorkspaceActivity, "Folder import failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: IllegalStateException) {
                Toast.makeText(this@WorkspaceActivity, "Folder import failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun copyDocumentTree(treeUri: Uri, parentId: String, relativeParent: String): Int {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        var copied = 0
        contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null,
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val documentId = cursor.getString(0)
                val name = cursor.getString(1).orEmpty().replace('/', '_').replace('\\', '_')
                val mime = cursor.getString(2)
                if (name.isBlank() || name == "." || name == "..") continue
                val relativePath = if (relativeParent.isBlank()) name else "$relativeParent/$name"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    workspaceImportDestination(relativePath).mkdirs()
                    copied += copyDocumentTree(treeUri, documentId, relativePath)
                } else {
                    val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                    contentResolver.openInputStream(documentUri)?.use { input ->
                        val destination = workspaceImportDestination(relativePath)
                        destination.parentFile?.mkdirs()
                        FileOutputStream(destination).use { output -> input.copyTo(output) }
                        copied++
                    } ?: throw IOException("Unable to read $name from the selected folder.")
                }
            }
        } ?: error("Unable to read the selected folder.")
        return copied
    }

    private fun workspaceImportDestination(relativePath: String): File {
        val root = localWorkspaceManager.localWorkspaceRoot.canonicalFile
        val destination = File(root, relativePath).canonicalFile
        require(destination.path.startsWith("${root.path}${File.separator}")) {
            "The selected folder contains an unsafe path."
        }
        return destination
    }

    private fun queryDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0).orEmpty()
        }
        return uri.lastPathSegment?.substringAfterLast(':') ?: "imported-file"
    }

    private fun uniqueImportFile(name: String): File {
        val root = localWorkspaceManager.localWorkspaceRoot
        val original = File(root, name)
        if (!original.exists()) return original
        val extension = original.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
        val base = original.name.removeSuffix(extension)
        var index = 1
        while (File(root, "$base-$index$extension").exists()) index++
        return File(root, "$base-$index$extension")
    }

    private fun exportWorkspaceZip(destination: Uri?) {
        lifecycleScope.launch {
            try {
                val archive = withContext(Dispatchers.IO) {
                    val zip = localWorkspaceManager.exportWorkspaceZip()
                    if (destination != null) {
                        contentResolver.openOutputStream(destination)?.use { output ->
                            zip.inputStream().use { input -> input.copyTo(output) }
                        } ?: throw IOException("Unable to write the ZIP to the selected location.")
                    }
                    zip
                }
                if (destination == null) {
                    val uri = FileProvider.getUriForFile(
                        this@WorkspaceActivity,
                        "${BuildConfig.APPLICATION_ID}.fileprovider",
                        archive
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(intent, "Share workspace ZIP"))
                } else {
                    Toast.makeText(this@WorkspaceActivity, "Workspace ZIP exported", Toast.LENGTH_SHORT).show()
                }
            } catch (error: IOException) {
                Toast.makeText(this@WorkspaceActivity, "Export failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: SecurityException) {
                Toast.makeText(this@WorkspaceActivity, "Export permission failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            } catch (error: ActivityNotFoundException) {
                Toast.makeText(this@WorkspaceActivity, "No app can share the ZIP archive.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openLivePreview() {
        val active = editorViewModel.state.value.activeTab
        val relativePath = active?.takeIf {
            it.externalUri == null &&
                it.fileName.substringAfterLast('.', "").lowercase() in setOf("html", "htm", "css", "js")
        }?.let {
            File(it.filePath).canonicalPath
                .removePrefix(localWorkspaceManager.localWorkspaceRoot.canonicalPath)
                .trimStart(File.separatorChar)
                .replace(File.separatorChar, '/')
        }
        if (relativePath == null) {
            Toast.makeText(this, "Select an HTML, CSS, or JavaScript workspace file first.", Toast.LENGTH_SHORT).show()
            return
        }
        val service = webHostService
        val sessionManager = terminalService?.sessionManager
        if (service == null || sessionManager == null) {
            Toast.makeText(this, "The localhost web host is not ready yet.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!service.isChromeHostRunning && !service.startChromeHost(sessionManager)) {
            Toast.makeText(this, "Unable to start the localhost web preview.", Toast.LENGTH_SHORT).show()
            return
        }
        val url = "http://127.0.0.1:${service.chromePort}/preview/$relativePath"
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (error: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "No browser is available to open the preview: ${error.localizedMessage}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openCloneRepositoryDialog() {
        val state = authViewModel.uiState.value
        if (state is AuthUiState.Authenticated && state.githubConnected) {
            lifecycleScope.launch {
                workspaceSyncRepository.fetchGitHubRepositories()
                    .onSuccess { repositories ->
                        val names = repositories.map { it.fullName }.toTypedArray()
                        if (names.isEmpty()) {
                            showCloneUrlDialog()
                        } else {
                            AlertDialog.Builder(this@WorkspaceActivity)
                                .setTitle("Clone a GitHub repository")
                                .setItems(names) { _, index ->
                                    cloneRepository(repositories[index].cloneUrl, repositories[index].name)
                                }
                                .setNegativeButton("Clone public URL…") { _, _ -> showCloneUrlDialog() }
                                .show()
                        }
                    }
                    .onFailure { error ->
                        Toast.makeText(
                            this@WorkspaceActivity,
                            "Could not load GitHub repositories: ${error.localizedMessage}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        } else {
            showCloneUrlDialog()
        }
    }

    private fun openGitHubPublishDialog() {
        when (val state = authViewModel.uiState.value) {
            is AuthUiState.Authenticated -> {
                if (!state.githubConnected) {
                    authViewModel.connectGitHubOAuth(this)
                    return
                }
                AlertDialog.Builder(this)
                    .setTitle("Publish workspace to GitHub")
                    .setItems(arrayOf("Link existing repository…", "Create new repository…")) { _, choice ->
                        if (choice == 0) selectGitHubRepositoryForPublish()
                        else showCreateGitHubRepositoryDialog()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            else -> authViewModel.signInWithNativeGoogle(this)
        }
    }

    private fun selectGitHubRepositoryForPublish() {
        lifecycleScope.launch {
            workspaceSyncRepository.fetchGitHubRepositories()
                .onSuccess { repositories ->
                    if (repositories.isEmpty()) {
                        Toast.makeText(this@WorkspaceActivity, "No GitHub repositories found.", Toast.LENGTH_SHORT).show()
                        return@onSuccess
                    }
                    val names = repositories.map { it.fullName }.toTypedArray()
                    AlertDialog.Builder(this@WorkspaceActivity)
                        .setTitle("Choose a repository")
                        .setItems(names) { _, index ->
                            publishWorkspaceToGitHub(repositories[index])
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
                .onFailure { error ->
                    Toast.makeText(
                        this@WorkspaceActivity,
                        "Could not load GitHub repositories: ${error.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }

    private fun showCreateGitHubRepositoryDialog() {
        val input = EditText(this).apply {
            hint = "repository-name"
            setTextColor(getColor(R.color.omni_pure_white))
            setHintTextColor(getColor(R.color.omni_muted_text))
            setSingleLine(true)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Create private GitHub repository")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create & Push", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text?.toString()?.trim().orEmpty()
                if (!name.matches(Regex("[A-Za-z0-9._-]{1,100}"))) {
                    input.error = "Use 1–100 letters, numbers, dots, underscores or hyphens."
                    return@setOnClickListener
                }
                dialog.dismiss()
                lifecycleScope.launch {
                    workspaceSyncRepository.createGitHubRepository(name)
                        .onSuccess { repository -> publishWorkspaceToGitHub(repository) }
                        .onFailure { error ->
                            Toast.makeText(
                                this@WorkspaceActivity,
                                "Could not create repository: ${error.localizedMessage}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                }
            }
        }
        dialog.show()
    }

    private fun publishWorkspaceToGitHub(repository: com.omnicodespace.ide.data.supabase.GitHubRepoSummary) {
        lifecycleScope.launch {
            val workspaceRoot = localWorkspaceManager.localWorkspaceRoot
            Toast.makeText(this@WorkspaceActivity, "Publishing ${repository.fullName}…", Toast.LENGTH_SHORT).show()
            gitSyncEngine.publishWorkspace(workspaceRoot, repository.cloneUrl)
                .onSuccess {
                    workspaceSyncRepository.upsertWorkspaceMetadata(
                        workspaceRoot.name,
                        repository.cloneUrl,
                        repository.defaultBranch
                    ).onSuccess {
                        Toast.makeText(
                            this@WorkspaceActivity,
                            "Published to ${repository.fullName}",
                            Toast.LENGTH_LONG
                        ).show()
                    }.onFailure { error ->
                        Toast.makeText(
                            this@WorkspaceActivity,
                            "Pushed successfully, but workspace link could not be saved: ${error.localizedMessage}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                .onFailure { error ->
                    Toast.makeText(
                        this@WorkspaceActivity,
                        "Publish failed: ${error.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
        }
    }

    private fun showCloneUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://github.com/owner/repository.git"
            setTextColor(getColor(R.color.omni_pure_white))
            setHintTextColor(getColor(R.color.omni_muted_text))
            setSingleLine(true)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Clone GitHub repository")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clone", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val remoteUrl = input.text?.toString()?.trim().orEmpty()
                val uri = Uri.parse(remoteUrl)
                if (uri.scheme !in setOf("https", "http") || uri.host != "github.com") {
                    input.error = "Enter a valid github.com repository URL."
                    return@setOnClickListener
                }
                val name = uri.path.orEmpty().trimEnd('/').substringAfterLast('/').removeSuffix(".git")
                cloneRepository(remoteUrl, name)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun cloneRepository(remoteUrl: String, repositoryName: String) {
        val safeName = repositoryName.replace(Regex("[^A-Za-z0-9._-]"), "-")
        if (safeName.isBlank() || safeName == "." || safeName == "..") {
            Toast.makeText(this, "Invalid repository name.", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val target = File(localWorkspaceManager.localWorkspaceRoot, safeName)
            if (target.exists()) {
                Toast.makeText(this@WorkspaceActivity, "$safeName already exists in the workspace.", Toast.LENGTH_LONG).show()
                return@launch
            }
            gitSyncEngine.cloneRepository(remoteUrl, target)
                .onSuccess {
                    workspaceViewModel.refreshTree()
                    Toast.makeText(this@WorkspaceActivity, "Cloned $safeName", Toast.LENGTH_SHORT).show()
                }
                .onFailure { error ->
                    Toast.makeText(this@WorkspaceActivity, "Clone failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                }
        }
    }

    private fun setupExplorerDrawer() {
        val rv = findViewById<RecyclerView>(R.id.rvExplorerFiles)
        val breadcrumb = findViewById<TextView>(R.id.tvWorkspaceRootPath)
        val workspaceRoot = localWorkspaceManager.localWorkspaceRoot
        lateinit var adapter: ExplorerAdapter

        fun renderBreadcrumb(relativePath: String) {
            val segments = relativePath.split('/').filter { it.isNotBlank() }
            val text = SpannableStringBuilder()
            fun addSegment(label: String, path: String) {
                if (text.isNotEmpty()) text.append(" / ")
                val start = text.length
                text.append(label)
                text.setSpan(object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        val position = if (path.isBlank()) 0 else adapter.revealPath(path)
                        rv.scrollToPosition(position.coerceAtLeast(0))
                    }

                    override fun updateDrawState(ds: TextPaint) {
                        ds.color = getColor(R.color.omni_pure_white)
                        ds.isUnderlineText = false
                    }
                }, start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            addSegment(workspaceRoot.name, "")
            var path = ""
            segments.forEach { segment ->
                path = if (path.isBlank()) segment else "$path/$segment"
                addSegment(segment, path)
            }
            breadcrumb.text = text
            breadcrumb.movementMethod = LinkMovementMethod.getInstance()
        }

        adapter = ExplorerAdapter(
            onFileClicked = { file ->
                val relativeParent = file.parentFile?.canonicalPath
                    ?.removePrefix(workspaceRoot.canonicalPath)
                    ?.trimStart(File.separatorChar)
                    ?.replace(File.separatorChar, '/')
                    .orEmpty()
                renderBreadcrumb(relativeParent)
                editorViewModel.openFile(file)
                openEditorFloatingWindow(file)
                drawerLayout.closeDrawer(GravityCompat.START)
            },
            onDirectoryClicked = ::renderBreadcrumb
        )
        renderBreadcrumb("")
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        findViewById<View>(R.id.btnExplorerNewFile).setOnClickListener {
            promptWorkspacePath("New file", "File path, e.g. src/main.kt") { path ->
                workspaceViewModel.createFile(path)
            }
        }
        findViewById<View>(R.id.btnExplorerNewFolder).setOnClickListener {
            promptWorkspacePath("New folder", "Folder path, e.g. src/utils") { path ->
                workspaceViewModel.createFolder(path)
            }
        }
        findViewById<View>(R.id.btnExplorerRefresh).setOnClickListener {
            workspaceViewModel.refreshTree()
        }
        findViewById<View>(R.id.btnExplorerImport).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Import into workspace")
                .setItems(arrayOf("Files or ZIP archive…", "Folder…")) { _, which ->
                    if (which == 0) importFilesLauncher.launch(arrayOf("*/*"))
                    else importFolderLauncher.launch(null)
                }
                .show()
        }
        findViewById<View>(R.id.btnExplorerExport).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Export workspace")
                .setItems(arrayOf("Save ZIP to device…", "Share ZIP…")) { _, which ->
                    if (which == 0) exportZipLauncher.launch("omnicodespace-workspace.zip")
                    else exportWorkspaceZip(null)
                }
                .show()
        }
        findViewById<View>(R.id.btnExplorerLivePreview).setOnClickListener { openLivePreview() }
        findViewById<View>(R.id.btnExplorerCloneRepo).setOnClickListener { openCloneRepositoryDialog() }
        findViewById<View>(R.id.btnExplorerGitHubSync).setOnClickListener { openGitHubPublishDialog() }

        lifecycleScope.launch {
            workspaceViewModel.nodes.collect { nodes ->
                adapter.submitList(nodes)
            }
        }
        lifecycleScope.launch {
            authViewModel.uiState.collect { state ->
                val connected = state is AuthUiState.Authenticated && state.githubConnected
                findViewById<TextView>(R.id.btnExplorerCloneRepo).text =
                    if (connected) "Clone GitHub ✓" else "Clone Public Repo"
                findViewById<TextView>(R.id.btnExplorerGitHubSync).apply {
                    text = if (connected) "GitHub Sync ✓" else "Connect GitHub"
                    isEnabled = true
                }
            }
        }
    }

    private fun promptWorkspacePath(title: String, hint: String, onCreate: (String) -> Unit) {
        val input = EditText(this).apply {
            this.hint = hint
            setTextColor(getColor(R.color.omni_pure_white))
            setHintTextColor(getColor(R.color.omni_muted_text))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val path = input.text?.toString()?.trim().orEmpty()
                if (path.isBlank() || path.split('/', '\\').any { it == ".." || it.isBlank() }) {
                    input.error = "Enter a valid relative workspace path."
                    return@setOnClickListener
                }
                onCreate(path)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun openEditorFloatingWindow(file: File? = null): FloatingWindowManager.ManagedWindow {
        val filePath = file?.absolutePath
        val windowId = filePath?.let { "win_editor_file:$it" } ?: "win_editor"
        val existing = windowManager.findWindow(windowId)
        if (existing != null) {
            filePath?.let { path ->
                editorViewModel.state.value.tabs.indexOfFirst { it.filePath == path }
                    .takeIf { it >= 0 }
                    ?.let(editorViewModel::selectTab)
            }
            windowManager.focusWindow(existing)
            return existing
        }

        val view = LayoutInflater.from(this).inflate(R.layout.view_code_editor, null)
        val editor = view.findViewById<CodeEditorView>(R.id.codeEditorView)
        val editorScroll = view.findViewById<ScrollView>(R.id.editorVerticalScroll)
        val largeFileWarning = view.findViewById<TextView>(R.id.tvLargeFileWarning)
        val breadcrumbPath = view.findViewById<TextView>(R.id.tvEditorBreadcrumbPath)
        val breadcrumbSymbol = view.findViewById<TextView>(R.id.tvEditorBreadcrumbSymbol)
        val codingKeyboard = view.findViewById<OmniCodingKeyboardView>(R.id.omniCodingKeyboard)
        val findBar = view.findViewById<View>(R.id.llEditorFindReplaceBar)
        val replaceRow = view.findViewById<View>(R.id.llEditorReplaceRow)
        val etFind = view.findViewById<EditText>(R.id.etFindQuery)
        val etReplace = view.findViewById<EditText>(R.id.etReplaceQuery)
        val tvMatchCount = view.findViewById<TextView>(R.id.tvFindMatchCount)
        val btnFindPrev = view.findViewById<View>(R.id.btnFindPrev)
        val btnFindNext = view.findViewById<View>(R.id.btnFindNext)
        val btnFindCase = view.findViewById<TextView>(R.id.btnFindCase)
        val btnFindRegex = view.findViewById<TextView>(R.id.btnFindRegex)
        val btnCloseFind = view.findViewById<View>(R.id.btnCloseFindBar)
        val btnReplaceSingle = view.findViewById<View>(R.id.btnReplaceSingle)
        val btnReplaceAll = view.findViewById<View>(R.id.btnReplaceAll)

        if (filePath == null) {
            codeEditorView = editor
            codingKeyboardView = codingKeyboard
            editorFindReplaceBarView = findBar
            editorReplaceRowView = replaceRow
            editorFindInputView = etFind
        }
        activeCodeEditorView = editor
        editorScroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            editor.setExternalViewport(scrollY, editorScroll.height)
        }
        editorScroll.post { editor.setExternalViewport(editorScroll.scrollY, editorScroll.height) }
        var breadcrumbTab: EditorTab? = null
        var breadcrumbSymbols = emptyList<Pair<String, Int>>()
        fun updateBreadcrumb() {
            val tab = breadcrumbTab
            val path = tab?.filePath?.takeUnless { it.startsWith("untitled://") }
            breadcrumbPath.text = path?.let {
                runCatching {
                    File(it).canonicalPath
                        .removePrefix(localWorkspaceManager.localWorkspaceRoot.canonicalPath)
                        .trimStart(File.separatorChar)
                        .replace(File.separatorChar, '/')
                }.getOrDefault(tab?.fileName.orEmpty())
            } ?: tab?.fileName.orEmpty()
            val currentLine = editor.currentLine()
            val symbol = breadcrumbSymbols.lastOrNull { it.second <= currentLine }
            breadcrumbSymbol.text = symbol?.let { "${it.first} · ${it.second}" } ?: ""
        }
        val updateBreadcrumbSymbols = Runnable {
            breadcrumbSymbols = if (editor.length() < LARGE_EDITOR_FILE_BYTES) editor.symbolLines() else emptyList()
            updateBreadcrumb()
        }
        view.findViewById<View>(R.id.editorBreadcrumbBar).setOnClickListener {
            openGoToLineSymbol(editor)
        }

        editor.showSoftInputOnFocus = false
        codingKeyboard.setTargetEditor(editor)
        codingKeyboard.onUndo = { editorViewModel.undo(filePath) }
        codingKeyboard.onRedo = { editorViewModel.redo(filePath) }
        codingKeyboard.onHideKeyboard = {
            if (filePath == null) setCodingKeyboardVisible(false)
            else codingKeyboard.visibility = View.GONE
        }
        codingKeyboard.onSystemKeyboard = {
            if (filePath == null) setCodingKeyboardVisible(false)
            else codingKeyboard.visibility = View.GONE
            editor.requestFocus()
            WindowInsetsControllerCompat(window, editor).show(WindowInsetsCompat.Type.ime())
        }
        editor.setOnClickListener {
            activeCodeEditorView = editor
            editor.showSoftInputOnFocus = false
            WindowInsetsControllerCompat(window, editor).hide(WindowInsetsCompat.Type.ime())
            if (filePath == null) setCodingKeyboardVisible(true)
            else codingKeyboard.showSmoothly()
        }

        fun updateContent(content: String) {
            if (filePath == null) editorViewModel.updateActiveContent(content)
            else editorViewModel.updateFileContent(filePath, content)
        }

        editor.onTextModified = { updated ->
            updateContent(updated)
            editor.removeCallbacks(updateBreadcrumbSymbols)
            editor.postDelayed(updateBreadcrumbSymbols, 250L)
        }
        editor.onCursorMoved = { start, end ->
            activeCodeEditorView = editor
            updateBreadcrumb()
            if (filePath == null) editorViewModel.updateActiveCursor(start, end)
            else editorViewModel.updateFileCursor(filePath, start, end)
        }
        if (filePath != null) {
            editor.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    activeCodeEditorView = editor
                    editorViewModel.state.value.tabs.indexOfFirst { it.filePath == filePath }
                        .takeIf { it >= 0 }
                        ?.let(editorViewModel::selectTab)
                }
            }
        }

        var caseSensitive = false
        var regexEnabled = false
        var matchRanges = emptyList<IntRange>()
        var currentMatchIdx = 0

        fun buildFindPattern(query: String): Regex? {
            if (query.isEmpty()) return null
            return try {
                Regex(
                    if (regexEnabled) query else Regex.escape(query),
                    if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                )
            } catch (error: java.util.regex.PatternSyntaxException) {
                tvMatchCount.text = "Invalid regex"
                matchRanges = emptyList()
                null
            }
        }

        fun refreshMatches() {
            val query = etFind.text?.toString().orEmpty()
            val text = editor.text?.toString().orEmpty()
            val pattern = buildFindPattern(query)
            if (pattern == null) {
                if (query.isEmpty()) tvMatchCount.text = "0/0"
                return
            }
            val found = pattern.findAll(text).map { it.range }.toList()
            matchRanges = found
            currentMatchIdx = if (found.isEmpty()) 0 else currentMatchIdx.coerceIn(0, found.lastIndex)
            tvMatchCount.text = if (found.isEmpty()) "0/0" else "${currentMatchIdx + 1}/${found.size}"
        }

        fun jumpMatch(delta: Int) {
            if (matchRanges.isEmpty()) return
            currentMatchIdx = ((currentMatchIdx + delta) % matchRanges.size + matchRanges.size) % matchRanges.size
            val range = matchRanges[currentMatchIdx]
            val end = if (range.isEmpty()) range.first else range.last + 1
            editor.requestFocus()
            editor.setSelection(range.first.coerceIn(0, editor.length()), end.coerceIn(0, editor.length()))
            tvMatchCount.text = "${currentMatchIdx + 1}/${matchRanges.size}"
        }

        etFind.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refreshMatches()
        })

        btnFindPrev.setOnClickListener { jumpMatch(-1) }
        btnFindNext.setOnClickListener { jumpMatch(1) }
        btnFindCase.setOnClickListener {
            caseSensitive = !caseSensitive
            btnFindCase.setBackgroundResource(
                if (caseSensitive) R.drawable.bg_white_button else R.drawable.bg_window_unfocused
            )
            btnFindCase.setTextColor(
                getColor(if (caseSensitive) R.color.omni_pitch_black else R.color.omni_pure_white)
            )
            refreshMatches()
        }
        btnFindRegex.setOnClickListener {
            regexEnabled = !regexEnabled
            btnFindRegex.setBackgroundResource(
                if (regexEnabled) R.drawable.bg_white_button else R.drawable.bg_window_unfocused
            )
            btnFindRegex.setTextColor(
                getColor(if (regexEnabled) R.color.omni_pitch_black else R.color.omni_pure_white)
            )
            refreshMatches()
        }
        btnCloseFind.setOnClickListener { findBar.visibility = View.GONE }

        btnReplaceSingle.setOnClickListener {
            val query = etFind.text?.toString().orEmpty()
            val replacement = etReplace.text?.toString().orEmpty()
            if (query.isEmpty() || matchRanges.isEmpty()) return@setOnClickListener
            val text = editor.text?.toString().orEmpty()
            val range = matchRanges[currentMatchIdx.coerceIn(0, matchRanges.lastIndex)]
            val end = if (range.isEmpty()) range.first else range.last + 1
            val updated = text.substring(0, range.first) + replacement + text.substring(end)
            updateContent(updated)
            editor.setCodeContent(updated)
            refreshMatches()
        }

        btnReplaceAll.setOnClickListener {
            val query = etFind.text?.toString().orEmpty()
            val replacement = etReplace.text?.toString().orEmpty()
            val pattern = buildFindPattern(query) ?: return@setOnClickListener
            val text = editor.text?.toString().orEmpty()
            val updated = try {
                pattern.replace(text, replacement)
            } catch (error: IllegalArgumentException) {
                etReplace.error = error.localizedMessage ?: "Invalid replacement pattern."
                return@setOnClickListener
            }
            updateContent(updated)
            editor.setCodeContent(updated)
            refreshMatches()
        }

        var renderedFilePath: String? = null
        var editorStateJob: Job? = null
        var gitDiffJob: Job? = null
        return windowManager.openOrFocusWindow(
            id = windowId,
            title = file?.name?.let { "Editor · $it" } ?: "Code Editor",
            contentView = view,
            initialWidthDp = 360,
            initialHeightDp = 420,
            onClosed = {
                editorStateJob?.cancel()
                gitDiffJob?.cancel()
                editor.removeCallbacks(updateBreadcrumbSymbols)
                if (activeCodeEditorView === editor) activeCodeEditorView = codeEditorView?.takeUnless { it === editor }
                if (codeEditorView === editor) codeEditorView = null
            }
        ).also {
            editorStateJob = lifecycleScope.launch {
                editorViewModel.state.collect { state ->
                    val active = filePath?.let { path -> state.tabs.firstOrNull { it.filePath == path } }
                        ?: if (filePath == null) state.activeTab else null
                    val activeContentChanged = active != null &&
                        (active.filePath != renderedFilePath || !TextUtils.equals(editor.text, active.content))
                    if (active == null) {
                        if (editor.text?.isNotEmpty() == true) editor.setCodeContent("")
                        editor.setLspDiagnostics(emptyList())
                        editor.setGitChangedLines(emptyMap())
                        largeFileWarning.visibility = View.GONE
                        breadcrumbTab = null
                        breadcrumbSymbols = emptyList()
                        updateBreadcrumb()
                        renderedFilePath = null
                    } else if (activeContentChanged) {
                        val isLargeFile = isLargeEditorFile(active.content)
                        editor.setLargeFileMode(isLargeFile)
                        editor.setCodeContent(active.content)
                        editor.setFileLanguage(active.fileName)
                        largeFileWarning.visibility = if (isLargeFile) View.VISIBLE else View.GONE
                        editor.setSelection(
                            active.cursorStart.coerceIn(0, editor.length()),
                            active.cursorEnd.coerceIn(0, editor.length())
                        )
                        renderedFilePath = active.filePath
                        breadcrumbTab = active
                        editor.removeCallbacks(updateBreadcrumbSymbols)
                        editor.postDelayed(updateBreadcrumbSymbols, 250L)
                        updateBreadcrumb()
                        if (active.externalUri == null) refreshActiveEditorDiagnostics(active.filePath, editor)
                        else editor.setLspDiagnostics(emptyList())
                    }
                    if (active != null) {
                        breadcrumbTab = active
                        updateBreadcrumb()
                        if (state.activeTab?.filePath == active.filePath) activeCodeEditorView = editor
                        if (activeContentChanged) {
                            gitDiffJob?.cancel()
                            editor.setGitChangedLines(emptyMap())
                            if (!isLargeEditorFile(active.content)) {
                                gitDiffJob = lifecycleScope.launch {
                                    delay(300)
                                    try {
                                        val rootPath = localWorkspaceManager.localWorkspaceRoot.canonicalPath
                                        val absolute = File(active.filePath).canonicalPath
                                        if (active.externalUri != null || !absolute.startsWith("$rootPath${File.separator}")) {
                                            editor.setGitChangedLines(emptyMap())
                                        } else {
                                            val relative = absolute.removePrefix("$rootPath${File.separator}")
                                                .replace(File.separatorChar, '/')
                                            editor.setGitChangedLines(gitSyncEngine.getFileLineDiff(
                                                localWorkspaceManager.localWorkspaceRoot,
                                                relative
                                            ))
                                        }
                                    } catch (error: Exception) {
                                        diagnosticsLogger.record("GIT", "Could not update editor diff gutter.", error)
                                        editor.setGitChangedLines(emptyMap())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isLargeEditorFile(content: String): Boolean {
        var byteCount = 0
        var index = 0
        while (index < content.length && byteCount <= LARGE_EDITOR_FILE_BYTES) {
            val character = content[index]
            byteCount += when {
                character.code <= 0x7f -> 1
                character.code <= 0x7ff -> 2
                Character.isHighSurrogate(character) &&
                    index + 1 < content.length && Character.isLowSurrogate(content[index + 1]) -> {
                    index++
                    4
                }
                else -> 3
            }
            index++
        }
        return byteCount > LARGE_EDITOR_FILE_BYTES
    }

    private companion object {
        const val LARGE_EDITOR_FILE_BYTES = 2 * 1024 * 1024
    }

    private fun refreshActiveEditorDiagnostics(
        filePath: String? = null,
        targetEditor: CodeEditorView? = codeEditorView
    ) {
        val active = if (filePath == null) editorViewModel.state.value.activeTab
        else editorViewModel.state.value.tabs.firstOrNull { it.filePath == filePath }
        if (active == null) return
        val rootPath = localWorkspaceManager.localWorkspaceRoot.canonicalPath
        val rel = File(active.filePath).canonicalPath
            .removePrefix(rootPath)
            .trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
        targetEditor?.setLspDiagnostics(lspDiagnosticManager.markersForFile(rel))
    }

    private fun openTerminalFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val term = terminalView ?: NativeTerminalView(this).also { created ->
            terminalView = created
            created.onErrorLineDetected = { errLine ->
                codeEditorView?.highlightErrorLine(errLine)
            }
            created.onLiveOutputLine = { outputLine ->
                outputBodyView?.append("\n$outputLine")
            }
            terminalService?.let { created.attachSessionManager(it.sessionManager) }
        }

        return windowManager.openOrFocusWindow(
            id = "win_terminal",
            title = "Native Linux Terminal",
            contentView = term,
            initialWidthDp = 360,
            initialHeightDp = 310,
            onClosed = {
                isTerminalVisible = false
                findViewById<TextView>(R.id.btnTopToggleTerminal)?.apply {
                    setBackgroundResource(R.drawable.bg_terminal_toggle_inactive)
                    setTextColor(getColor(R.color.omni_pure_white))
                }
            }
        )
    }

    private fun openToolchainsFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.activity_toolchains, null)
        val rv = view.findViewById<RecyclerView>(R.id.rvToolchains)
        val adapter = ToolchainAdapter(
            onInstallClick = { spec ->
                toolchainViewModel.installToolchain(spec) {
                    terminalService?.sessionManager?.exportUpdatedPathToAllSessions()
                }
            },
            onUninstallClick = { spec -> toolchainViewModel.uninstallToolchain(spec) }
        )
        ToolchainCatalogControls.attach(view, toolchainViewModel, adapter) { spec ->
            terminalService?.sessionManager?.exportUpdatedPathToAllSessions()
            Toast.makeText(this, "Installed and verified ${spec.name}", Toast.LENGTH_SHORT).show()
        }
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        lifecycleScope.launch {
            toolchainViewModel.items.collect { list ->
                adapter.submitList(toolchainViewModel.filterItems(list))
            }
        }

        return windowManager.openOrFocusWindow(
            id = "win_toolchains",
            title = "Official ARM64 Toolchains",
            contentView = view,
            initialWidthDp = 350,
            initialHeightDp = 440
        )
    }

    /**
     * Phase 4: Whole-Repo Codebase Brain, Real-Time LSP & Parallel Multi-Agent Swarm Floating Window.
     */
    private fun openAgentSwarmFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_agent_swarm, null)
        val tvStats = view.findViewById<TextView>(R.id.tvSwarmIndexStats)
        val btnReindex = view.findViewById<View>(R.id.btnReindexRepo)
        val btnLspScan = view.findViewById<View>(R.id.btnRunLspScan)
        val btnOpenDiff = view.findViewById<View>(R.id.btnOpenShadowDiff)
        val etEndpoint = view.findViewById<EditText>(R.id.etSwarmEndpoint)
        val rvSteps = view.findViewById<RecyclerView>(R.id.rvAgentSteps)
        val etGoal = view.findViewById<EditText>(R.id.etSwarmGoal)
        val btnRun = view.findViewById<View>(R.id.btnRunSwarm)

        val stepAdapter = AgentStepAdapter()
        rvSteps.layoutManager = LinearLayoutManager(this)
        rvSteps.adapter = stepAdapter

        // Pre-fill active Cloudflare tunnel endpoint from Supabase if available
        lifecycleScope.launch {
            kaggleApiManager.fetchActiveTunnelUrlFromSupabase().onSuccess { row ->
                if (!row?.kaggleTunnelUrl.isNullOrBlank() && etEndpoint.text.isNullOrBlank()) {
                    etEndpoint.setText("${row?.kaggleTunnelUrl?.trimEnd('/')}/v1")
                }
            }
        }

        btnReindex.setOnClickListener {
            tvStats.text = "Indexing workspace AST & dependency graph..."
            lifecycleScope.launch {
                val summary = codebaseIndexer.indexWorkspace(localWorkspaceManager.localWorkspaceRoot)
                val diagCount = lspDiagnosticManager.diagnostics.value.size
                tvStats.text = "Indexed ${summary.filesScanned} files · ${summary.symbolsIndexed} symbols · ${summary.crossFileEdges} edges · LSP: $diagCount"
            }
        }

        btnLspScan.setOnClickListener {
            tvStats.text = "Running LSP JSON-RPC & compiler dry-run checks..."
            lifecycleScope.launch {
                val diags = lspDiagnosticManager.analyzeWorkspace(localWorkspaceManager.localWorkspaceRoot)
                refreshActiveEditorDiagnostics()
                tvStats.text = "LSP Hunt complete · ${diags.size} diagnostic(s) active across workspace"
            }
        }

        btnOpenDiff.setOnClickListener {
            val report = latestShadowReport
            if (report == null) {
                Toast.makeText(this, "Run the Multi-Agent Swarm first to generate a Shadow Diff", Toast.LENGTH_SHORT).show()
            } else {
                openShadowDiffFloatingWindow(report)
            }
        }

        btnRun.setOnClickListener {
            val goal = etGoal.text?.toString()?.trim().orEmpty()
            val endpoint = etEndpoint.text?.toString()?.trim().orEmpty()
            if (goal.isBlank()) {
                Toast.makeText(this, "Describe the engineering task for the swarm", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (endpoint.isBlank()) {
                Toast.makeText(this, "Provide a Kaggle Cloudflare OpenAI endpoint URL", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            stepAdapter.clear()
            etGoal.setText("")

            val activeFile = editorViewModel.state.value.activeTab?.filePath?.let { abs ->
                File(abs).canonicalPath
                    .removePrefix(localWorkspaceManager.localWorkspaceRoot.canonicalPath)
                    .trimStart(File.separatorChar)
                    .replace(File.separatorChar, '/')
            }

            lifecycleScope.launch {
                agentSwarmOrchestrator.runSwarm(
                    workspaceRoot = localWorkspaceManager.localWorkspaceRoot,
                    endpointUrl = endpoint,
                    modelId = "huihui-ai/Qwen2.5-Coder-32B-Instruct-abliterated",
                    userGoal = goal,
                    activeFileRelPath = activeFile,
                    terminalSessionManager = terminalService?.sessionManager,
                    requestCommandApproval = { command -> awaitAiTerminalCommand(command) }
                ).collect { step ->
                    stepAdapter.upsertStep(step)
                    step.shadowReport?.let { report ->
                        latestShadowReport = report
                        tvStats.text = "Shadow staged: ${report.patches.size} file(s) · ${report.diagnostics.size} LSP error(s)"
                        openShadowDiffFloatingWindow(report)
                    }
                }
            }
        }

        return windowManager.openOrFocusWindow(
            id = "win_agent_swarm",
            title = "AI Agents & Codebase Indexer",
            contentView = view,
            initialWidthDp = 365,
            initialHeightDp = 470
        )
    }

    /**
     * Phase 4: Shadow Workspace Atomic Multi-File Diff Review Floating Modal.
     */
    private fun openShadowDiffFloatingWindow(report: ShadowStageReport): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_diff_viewer, null)
        val tvSummary = view.findViewById<TextView>(R.id.tvDiffSummary)
        val llChips = view.findViewById<LinearLayout>(R.id.llDiffFileChips)
        val tvBody = view.findViewById<TextView>(R.id.tvUnifiedDiffBody)
        val btnAcceptAll = view.findViewById<View>(R.id.btnDiffAcceptAll)
        val btnAcceptFile = view.findViewById<View>(R.id.btnDiffAcceptFile)
        val btnRollback = view.findViewById<View>(R.id.btnDiffRollback)

        tvSummary.text = "Shadow .omni_shadow/stage · ${report.patches.size} file(s) · ${report.diagnostics.size} LSP diag(s) · ${report.securityWarnings.size} sec warn(s)"

        var selectedIndex = 0
        val density = resources.displayMetrics.density

        fun renderSelectedDiff() {
            val patch = report.patches.getOrNull(selectedIndex) ?: return
            val ssb = SpannableStringBuilder()
            patch.unifiedDiff.lineSequence().forEach { line ->
                val start = ssb.length
                ssb.append(line).append('\n')
                val color = when {
                    line.startsWith("+") && !line.startsWith("+++") -> getColor(R.color.syntax_type)
                    line.startsWith("-") && !line.startsWith("---") -> getColor(R.color.syntax_string)
                    line.startsWith("---") || line.startsWith("+++") -> getColor(R.color.omni_pure_white)
                    else -> getColor(R.color.omni_muted_text)
                }
                ssb.setSpan(ForegroundColorSpan(color), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            tvBody.text = ssb
        }

        report.patches.forEachIndexed { idx, patch ->
            val chip = TextView(this).apply {
                text = File(patch.relativePath).name
                typeface = Typeface.MONOSPACE
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.omni_pure_white))
                setBackgroundResource(
                    if (idx == 0) R.drawable.bg_window_focused else R.drawable.bg_window_unfocused
                )
                setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
                setOnClickListener {
                    selectedIndex = idx
                    renderSelectedDiff()
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (26 * density).toInt()
            ).apply { marginEnd = (6 * density).toInt() }
            llChips.addView(chip, lp)
        }
        renderSelectedDiff()

        btnAcceptFile.setOnClickListener {
            val patch = report.patches.getOrNull(selectedIndex) ?: return@setOnClickListener
            lifecycleScope.launch {
                shadowWorkspaceManager.acceptFile(localWorkspaceManager.localWorkspaceRoot, patch)
                workspaceViewModel.refreshTree()
                editorViewModel.openFile(File(localWorkspaceManager.localWorkspaceRoot, patch.relativePath))
                Toast.makeText(this@WorkspaceActivity, "Applied ${patch.relativePath}", Toast.LENGTH_SHORT).show()
            }
        }

        btnAcceptAll.setOnClickListener {
            lifecycleScope.launch {
                val count = shadowWorkspaceManager.acceptAll(
                    localWorkspaceManager.localWorkspaceRoot,
                    report.patches
                )
                workspaceViewModel.refreshTree()
                codebaseIndexer.indexWorkspace(localWorkspaceManager.localWorkspaceRoot)
                lspDiagnosticManager.analyzeWorkspace(localWorkspaceManager.localWorkspaceRoot)
                refreshActiveEditorDiagnostics()
                Toast.makeText(this@WorkspaceActivity, "Accepted all $count shadow patch(es)", Toast.LENGTH_SHORT).show()
            }
        }

        btnRollback.setOnClickListener {
            lifecycleScope.launch {
                val restored = shadowWorkspaceManager.rollbackLastCheckpoint(localWorkspaceManager.localWorkspaceRoot)
                workspaceViewModel.refreshTree()
                Toast.makeText(
                    this@WorkspaceActivity,
                    "Rolled back checkpoint ($restored file(s) restored)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        return windowManager.openOrFocusWindow(
            id = "win_shadow_diff",
            title = "Shadow Diff Review",
            contentView = view,
            initialWidthDp = 365,
            initialHeightDp = 460
        )
    }

    private fun openKaggleAiFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_kaggle_panel, null)
        val tvStatus = view.findViewById<TextView>(R.id.tvKaggleStatus)
        val btnAccel = view.findViewById<TextView>(R.id.btnKaggleAccelToggle)
        val btnPush = view.findViewById<View>(R.id.btnKagglePushStart)
        val btnCheck = view.findViewById<View>(R.id.btnKaggleCheckStatus)
        val etEndpoint = view.findViewById<EditText>(R.id.etAiEndpointUrl)
        val etModel = view.findViewById<EditText>(R.id.etAiModelId)
        val svChat = view.findViewById<ScrollView>(R.id.svAiChatStream)
        val tvStream = view.findViewById<TextView>(R.id.tvAiStreamOutput)
        val codeActionBar = view.findViewById<View>(R.id.aiCodeActionBar)
        val btnApplyFile = view.findViewById<View>(R.id.btnAiApplyToFile)
        val btnRunTerm = view.findViewById<View>(R.id.btnAiRunInTerminal)
        val etPrompt = view.findViewById<EditText>(R.id.etAiPrompt)
        val btnSend = view.findViewById<View>(R.id.btnAiSendPrompt)

        var selectedAccelerator = KaggleApiManager.Accelerator.GPU_T4_X2
        var latestCodeBlocks: List<ExtractedCodeBlock> = emptyList()

        lifecycleScope.launch {
            kaggleApiManager.fetchActiveTunnelUrlFromSupabase().onSuccess { row ->
                if (!row?.kaggleTunnelUrl.isNullOrBlank() && etEndpoint.text.isNullOrBlank()) {
                    etEndpoint.setText("${row?.kaggleTunnelUrl?.trimEnd('/')}/v1")
                    if (!row?.kaggleModelId.isNullOrBlank()) {
                        etModel.setText(row?.kaggleModelId)
                    }
                    tvStatus.text = "Kaggle Worker: Tunnel Linked"
                }
            }
        }

        btnAccel.setOnClickListener {
            selectedAccelerator = if (selectedAccelerator == KaggleApiManager.Accelerator.GPU_T4_X2) {
                KaggleApiManager.Accelerator.TPU_V5E_8
            } else {
                KaggleApiManager.Accelerator.GPU_T4_X2
            }
            btnAccel.text = selectedAccelerator.label
        }

        btnPush.setOnClickListener {
            val modelId = etModel.text?.toString().orEmpty()
                .ifBlank { "huihui-ai/Qwen2.5-Coder-32B-Instruct-abliterated" }
            tvStatus.text = "Pushing ${selectedAccelerator.label}..."
            lifecycleScope.launch {
                kaggleApiManager.pushAndStartWorker(selectedAccelerator, modelId)
                    .onSuccess { msg ->
                        tvStatus.text = "Kaggle Worker: Running"
                        tvStream.append("\n\n[Kaggle] $msg")
                    }
                    .onFailure { err ->
                        tvStatus.text = "Kaggle Push Error"
                        tvStream.append("\n\n[Error] ${err.localizedMessage}")
                    }
            }
        }

        btnCheck.setOnClickListener {
            tvStatus.text = "Checking Kaggle..."
            lifecycleScope.launch {
                kaggleApiManager.fetchWorkerStatus()
                    .onSuccess { status -> tvStatus.text = "Kaggle: ${status.status}" }
                    .onFailure { err ->
                        tvStatus.text = "Status Error"
                        tvStream.append("\n\n[Status Error] ${err.localizedMessage}")
                    }
                kaggleApiManager.fetchActiveTunnelUrlFromSupabase().onSuccess { row ->
                    if (!row?.kaggleTunnelUrl.isNullOrBlank()) {
                        etEndpoint.setText("${row?.kaggleTunnelUrl?.trimEnd('/')}/v1")
                    }
                }
            }
        }

        btnSend.setOnClickListener {
            val prompt = etPrompt.text?.toString()?.trim().orEmpty()
            val endpoint = etEndpoint.text?.toString()?.trim().orEmpty()
            val modelId = etModel.text?.toString()?.trim().orEmpty()
            if (prompt.isBlank()) return@setOnClickListener
            if (endpoint.isBlank()) {
                Toast.makeText(this, "Enter Cloudflare tunnel URL or Push Kaggle Worker first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            etPrompt.setText("")
            codeActionBar.visibility = View.GONE
            latestCodeBlocks = emptyList()
            tvStream.append("\n\n> $prompt\n")

            val activeTab = editorViewModel.state.value.activeTab
            val apiKey = secretsVaultManager.getSecret("OPENAI_API_KEY")

            lifecycleScope.launch {
                aiChatStreamClient.streamChatCompletion(
                    baseEndpointUrl = endpoint,
                    modelId = modelId,
                    userPrompt = prompt,
                    activeFilePath = activeTab?.filePath,
                    activeFileContent = activeTab?.content,
                    apiKey = apiKey
                ).collect { event ->
                    when (event) {
                        is AiStreamEvent.Token -> {
                            tvStream.append(event.delta)
                            svChat.post { svChat.fullScroll(View.FOCUS_DOWN) }
                        }
                        is AiStreamEvent.ThoughtStarted -> {
                            tvStream.append("\n[Agent is thinking...]\n")
                        }
                        is AiStreamEvent.ThoughtCompleted -> {
                            tvStream.append(
                                "\n[Thought completed in ${event.elapsedMs / 1000}s]\n"
                            )
                        }
                        is AiStreamEvent.ToolCall -> {
                            tvStream.append("\n[Agent tool: ${event.name}]\n")
                        }
                        is AiStreamEvent.Telemetry -> {
                            tvStatus.text = "Kaggle: ${event.usage.elapsedMs / 1000}s · " +
                                "${"%.1f".format(event.usage.tokensPerSecond)} tk/s"
                        }
                        is AiStreamEvent.Completed -> {
                            latestCodeBlocks = event.codeBlocks
                            if (latestCodeBlocks.isNotEmpty()) {
                                codeActionBar.visibility = View.VISIBLE
                            }
                        }
                        is AiStreamEvent.Error -> {
                            tvStream.append("\n[Stream Error] ${event.message}")
                        }
                    }
                }
            }
        }

        btnApplyFile.setOnClickListener {
            val block = latestCodeBlocks.firstOrNull() ?: return@setOnClickListener
            val editorWin = openEditorFloatingWindow()
            windowManager.focusWindow(editorWin)
            codeEditorView?.setCodeContent(block.code)
            editorViewModel.updateActiveContent(block.code)
            editorViewModel.saveActiveFile()
            Toast.makeText(this, "Applied ${block.language} block to active file", Toast.LENGTH_SHORT).show()
        }

        btnRunTerm.setOnClickListener {
            val block = latestCodeBlocks.lastOrNull() ?: return@setOnClickListener
            val termWin = openTerminalFloatingWindow()
            windowManager.focusWindow(termWin)
            val firstCmd = block.code.lineSequence().filter { it.isNotBlank() && !it.trim().startsWith("#") }.joinToString(" && ")
            if (firstCmd.isNotBlank()) {
                requestAiTerminalCommand(firstCmd, null)
            }
        }

        return windowManager.openOrFocusWindow(
            id = "win_kaggle_ai",
            title = "Kaggle GPU/TPU AI Bridge",
            contentView = view,
            initialWidthDp = 360,
            initialHeightDp = 460
        )
    }

    private fun openSecretsVaultFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_secrets_vault, null)
        val spinnerKey = view.findViewById<Spinner>(R.id.spinnerSecretKey)
        val etCustomName = view.findViewById<EditText>(R.id.etCustomSecretName)
        val etSecretValue = view.findViewById<EditText>(R.id.etCustomSecretValue)
        val btnSaveKey = view.findViewById<View>(R.id.btnAddCustomSecret)
        val tvHeader = view.findViewById<TextView>(R.id.tvConfiguredKeysHeader)
        val rv = view.findViewById<RecyclerView>(R.id.rvSecretsList)
        val btnInjectEnv = view.findViewById<View>(R.id.btnInjectTerminalEnv)
        val btnSyncCloudBlob = view.findViewById<View>(R.id.btnSyncEncryptedCloud)

        val dropdownKeys = SecretsVaultManager.DROPDOWN_KEYS
        val spinnerAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, dropdownKeys).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinnerKey.adapter = spinnerAdapter

        spinnerKey.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, itemView: View?, position: Int, id: Long) {
                (itemView as? TextView)?.apply {
                    setTextColor(getColor(R.color.omni_pure_white))
                    typeface = Typeface.MONOSPACE
                    textSize = 11.5f
                }
                val selected = dropdownKeys[position]
                etCustomName.visibility =
                    if (selected == SecretsVaultManager.KEY_CUSTOM_OPTION) View.VISIBLE else View.GONE
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        lateinit var adapter: SecretsAdapter
        fun refreshSlots() {
            val configured = secretsVaultManager.listConfiguredSlots()
            tvHeader.text = "CONFIGURED KEYS (${configured.size})"
            adapter.submitList(configured)
            terminalService?.sessionManager?.setInjectedEnvironment(secretsVaultManager.asEnvironmentMap())
        }

        adapter = SecretsAdapter(
            onDeleteSecret = { key ->
                secretsVaultManager.deleteSecret(key)
                refreshSlots()
                Toast.makeText(this, "Deleted $key from Vault", Toast.LENGTH_SHORT).show()
            }
        )
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
        refreshSlots()

        btnSaveKey.setOnClickListener {
            val selected = dropdownKeys.getOrNull(spinnerKey.selectedItemPosition)
                ?: SecretsVaultManager.KEY_CUSTOM_OPTION
            val resolvedKey = if (selected == SecretsVaultManager.KEY_CUSTOM_OPTION) {
                etCustomName.text?.toString().orEmpty().trim()
            } else {
                selected
            }
            val value = etSecretValue.text?.toString().orEmpty().trim()
            if (resolvedKey.isBlank() || value.isBlank()) {
                Toast.makeText(this, "Select/enter a key name and secret value", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            secretsVaultManager.saveSecret(resolvedKey, value)
            etCustomName.setText("")
            etSecretValue.setText("")
            refreshSlots()
            Toast.makeText(this, "Encrypted $resolvedKey in Android Keystore", Toast.LENGTH_SHORT).show()
        }

        btnInjectEnv.setOnClickListener {
            val envMap = secretsVaultManager.asEnvironmentMap()
            terminalService?.sessionManager?.setInjectedEnvironment(envMap)
            Toast.makeText(this, "Injected ${envMap.size} env var(s) into active PTY shells", Toast.LENGTH_SHORT).show()
        }

        btnSyncCloudBlob.setOnClickListener {
            lifecycleScope.launch {
                secretsVaultManager.syncEncryptedBlobToSupabase()
                    .onSuccess { msg -> Toast.makeText(this@WorkspaceActivity, msg, Toast.LENGTH_SHORT).show() }
                    .onFailure { err -> Toast.makeText(this@WorkspaceActivity, err.localizedMessage, Toast.LENGTH_LONG).show() }
            }
        }

        return windowManager.openOrFocusWindow(
            id = "win_secrets_vault",
            title = "Encrypted Secrets Vault",
            contentView = view,
            initialWidthDp = 360,
            initialHeightDp = 460
        )
    }

    private fun openHostServerFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_host_server, null)
        val tvChromeStatus = view.findViewById<TextView>(R.id.tvChromeHostStatus)
        val btnToggleChrome = view.findViewById<TextView>(R.id.btnToggleChromeHost)
        val llChromeDetails = view.findViewById<View>(R.id.llChromeActiveDetails)
        val tvChromeAddr = view.findViewById<TextView>(R.id.tvChromeAddress)
        val btnOpenChrome = view.findViewById<View>(R.id.btnOpenInChrome)

        val tvLanStatus = view.findViewById<TextView>(R.id.tvLanHostStatus)
        val btnToggleLan = view.findViewById<TextView>(R.id.btnToggleLanHost)
        val llLanDetails = view.findViewById<View>(R.id.llLanActiveDetails)
        val tvLanAddr = view.findViewById<TextView>(R.id.tvLanAddress)
        val tvPin = view.findViewById<TextView>(R.id.tvPairingPin)
        val btnRefreshLan = view.findViewById<View>(R.id.btnRotatePin)
        val ivQr = view.findViewById<ImageView>(R.id.ivHostQrCode)

        fun renderHostUi() {
            val svc = webHostService
            if (svc == null) {
                tvChromeStatus.text = "Binding host service..."
                tvLanStatus.text = "Binding host service..."
                return
            }

            // Row 1: On-Device Chrome Host
            val chromeRunning = svc.isChromeHostRunning
            btnToggleChrome.text = if (chromeRunning) "Stop" else "Start"
            tvChromeStatus.text = if (chromeRunning) {
                "Running on 127.0.0.1:${svc.chromePort}"
            } else {
                "Stopped (127.0.0.1)"
            }
            llChromeDetails.visibility = if (chromeRunning) View.VISIBLE else View.GONE
            if (chromeRunning) {
                tvChromeAddr.text = svc.getLocalhostUrl()
            }

            // Row 2: PC / Laptop LAN Host (URL & 6-digit PIN strictly hidden while stopped)
            val lanRunning = svc.isLanHostRunning
            btnToggleLan.text = if (lanRunning) "Stop" else "Start"
            tvLanStatus.text = if (lanRunning) {
                "Active on 0.0.0.0:${svc.lanPort} (Fresh PIN)"
            } else {
                "Stopped (LAN URL & PIN hidden)"
            }
            llLanDetails.visibility = if (lanRunning) View.VISIBLE else View.GONE
            if (lanRunning) {
                tvLanAddr.text = svc.getLanUrl()
                tvPin.text = svc.currentPin
                ivQr.setImageBitmap(QrCodeGenerator.generateBitmap(svc.getQrPairingUrl(), 440))
            }
        }

        renderHostUi()

        btnToggleChrome.setOnClickListener {
            val svc = webHostService
            val termSvc = terminalService
            if (svc == null || termSvc == null) {
                Toast.makeText(this, "Wait a moment for host service to bind", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (svc.isChromeHostRunning) {
                svc.stopChromeHost()
            } else {
                val ok = svc.startChromeHost(termSvc.sessionManager)
                if (!ok) Toast.makeText(this, "Could not bind 127.0.0.1 port", Toast.LENGTH_SHORT).show()
            }
            renderHostUi()
        }

        btnOpenChrome.setOnClickListener {
            val svc = webHostService ?: return@setOnClickListener
            if (!svc.isChromeHostRunning) return@setOnClickListener
            val uri = Uri.parse(svc.getLocalhostUrl())
            val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.android.chrome")
            }
            runCatching {
                startActivity(chromeIntent)
            }.onFailure {
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                }.onFailure {
                    Toast.makeText(this, "No browser app found for $uri", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnToggleLan.setOnClickListener {
            val svc = webHostService
            val termSvc = terminalService
            if (svc == null || termSvc == null) {
                Toast.makeText(this, "Wait a moment for host service to bind", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (svc.isLanHostRunning) {
                svc.stopLanHost()
            } else {
                val ok = svc.startLanHost(termSvc.sessionManager)
                if (!ok) Toast.makeText(this, "Could not bind LAN port", Toast.LENGTH_SHORT).show()
            }
            renderHostUi()
        }

        btnRefreshLan.setOnClickListener {
            val svc = webHostService ?: return@setOnClickListener
            if (!svc.isLanHostRunning) return@setOnClickListener
            svc.refreshLanSession()
            renderHostUi()
            Toast.makeText(this, "Refreshed LAN session URL & new 6-digit PIN", Toast.LENGTH_SHORT).show()
        }

        return windowManager.openOrFocusWindow(
            id = "win_host_server",
            title = "Localhost & LAN Web IDE Host",
            contentView = view,
            initialWidthDp = 360,
            initialHeightDp = 490
        )
    }

    private fun openFloatingAiWorkerWindow(): FloatingWindowManager.ManagedWindow {
        windowManager.findWindow("win_floating_ai_worker")?.let { existing ->
            windowManager.focusWindow(existing)
            return existing
        }
        val workerView = FloatingAiWorkerView(this)
        floatingAiWorkerView = workerView
        var managedWindowRef: FloatingWindowManager.ManagedWindow? = null

        val customEndpoint = secretsVaultManager.getSecret(SecretsVaultManager.KEY_OPENAI_COMPATIBLE_URL).orEmpty()
        var activeEndpoint = customEndpoint
        val modelId = fineTuneManager.selectedAdapterModelId() ?: "Qwen2.5-Coder-32B"
        workerView.setModelStatus("$modelId • Ready")
        workerView.setScopeInfo(editorViewModel.state.value.activeTab?.fileName ?: "Workspace")

        lifecycleScope.launch {
            if (activeEndpoint.isBlank()) {
                kaggleApiManager.fetchActiveTunnelUrlFromSupabase().onSuccess { row ->
                    if (!row?.kaggleTunnelUrl.isNullOrBlank()) {
                        activeEndpoint = row?.kaggleTunnelUrl.orEmpty()
                        val m = row?.kaggleModelId?.substringAfterLast('/')?.ifBlank { modelId } ?: modelId
                        workerView.setModelStatus("$m • Ready")
                    }
                }
            }
        }

        workerView.listener = object : FloatingAiWorkerView.Listener {
            override fun onMinimizeToBubble() {
                managedWindowRef?.let { windowManager.minimizeWindow(it) }
            }

            override fun onMaximizeWindow() {
                managedWindowRef?.let { window ->
                    val next = if (window.snapMode == FloatingWindowManager.SnapMode.MAXIMIZED) {
                        FloatingWindowManager.SnapMode.FREE
                    } else {
                        FloatingWindowManager.SnapMode.MAXIMIZED
                    }
                    windowManager.applySnapMode(window, next)
                }
            }

            override fun onCloseWindow() {
                managedWindowRef?.let { windowManager.closeWindow(it) }
                if (floatingAiWorkerView === workerView) floatingAiWorkerView = null
            }

            override fun onOpenFineTune() {
                openFineTuneManager()
            }

            override fun onSendMessage(
                mode: FloatingAiMode,
                scope: AiContextScope,
                prompt: String,
                reasoningMode: AiReasoningMode
            ) {
                startAiRequest(workerView, activeEndpoint, modelId, mode, scope, prompt, reasoningMode)
            }

            override fun onApplyCodeToEditor(code: String) {
                if (code.isBlank()) return
                val activeTab = editorViewModel.state.value.activeTab
                val existing = activeTab?.content.orEmpty()
                fineTuneManager.recordAcceptedEdit(
                    instruction = "Accepted AI code suggestion",
                    filePath = activeTab?.filePath ?: "active-file",
                    input = existing,
                    output = code
                ).onFailure { error ->
                    Toast.makeText(this@WorkspaceActivity, "Dataset capture failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                }
                editorViewModel.updateActiveContent(
                    if (existing.isBlank()) code else "$existing\n\n$code\n"
                )
                editorViewModel.saveActiveFile()
                Toast.makeText(this@WorkspaceActivity, "Applied code to active editor", Toast.LENGTH_SHORT).show()
            }

            override fun onRunCodeInTerminal(code: String) {
                val cmd = code.lineSequence()
                    .filter { it.isNotBlank() && !it.trim().startsWith("#") && !it.trim().startsWith("//") }
                    .joinToString(" && ")
                if (cmd.isBlank()) return
                requestAiTerminalCommand(cmd, workerView)
            }

            override fun onOpenSessions() {
                openAiSessionsDialog(workerView)
            }

            override fun onPermissionModeChanged(autoApprove: Boolean) {
                allowAiTerminalCommandsForSession = autoApprove
            }

            override fun onKeepAgentChanges() {
                keepPendingAiChanges(workerView)
            }

            override fun onUndoAgentChanges() {
                undoPendingAiChanges(workerView)
            }

            override fun onInspectAgentChanges() {
                pendingAiShadowReport?.let(::openShadowDiffFloatingWindow)
            }
        }

        managedWindowRef = windowManager.openOrFocusWindow(
            id = "win_floating_ai_worker",
            title = "AI Chat & Code Writer ✦",
            contentView = workerView,
            initialWidthDp = 345,
            initialHeightDp = 430,
            showWindowTitleBar = false
        )
        return managedWindowRef!!
    }

    private fun startAiRequest(
        workerView: FloatingAiWorkerView,
        endpoint: String,
        modelId: String,
        mode: FloatingAiMode,
        scope: AiContextScope,
        prompt: String,
        reasoningMode: AiReasoningMode
    ) {
        workerView.cancelAssistantStream()
        activeAiRequestJob?.cancel()
        activeAiTelemetryJob?.cancel()
        activeAiRequestJob = lifecycleScope.launch {
            val sessionId = ensureAiSession(workerView, prompt, reasoningMode)
            aiSessionDao.getSession(sessionId)?.let { session ->
                val title = if (session.title == "New Session") {
                    prompt.trim().replace(Regex("\\s+"), " ").take(48).ifBlank { session.title }
                } else session.title
                aiSessionDao.upsertSession(
                    session.copy(title = title, reasoningMode = reasoningMode.wireValue)
                )
                if (title != session.title) {
                    activeAiSessionTitle = title
                    workerView.setSession(sessionId, title)
                }
            }
            aiSessionDao.insertMessage(
                AiMessageEntity(sessionId = sessionId, role = "user", content = prompt)
            )
            aiSessionDao.touchSession(sessionId, System.currentTimeMillis())
            if (endpoint.isBlank()) {
                val error = "Configure an OpenAI-compatible endpoint or connect the Kaggle bridge before sending requests."
                workerView.appendAssistantMessage(mode, scope, "[Error] $error")
                aiSessionDao.insertMessage(
                    AiMessageEntity(sessionId = sessionId, role = "assistant", content = "[Error] $error")
                )
                return@launch
            }

            val activeTab = editorViewModel.state.value.activeTab
            workerView.setScopeInfo(
                if (scope == AiContextScope.WHOLE_REPO) "Whole Repo"
                else activeTab?.fileName ?: "No file"
            )
            val contextText = when (scope) {
                AiContextScope.WHOLE_REPO -> {
                    val root = localWorkspaceManager.localWorkspaceRoot
                    "Workspace root: ${root.name}\nFiles:\n" +
                        withContext(Dispatchers.IO) {
                            root.walkTopDown()
                                .maxDepth(5)
                                .onEnter { directory ->
                                    directory == root ||
                                        (directory.name !in setOf("build", "node_modules", ".gradle") &&
                                            !isSensitiveAiPath(directory.relativeTo(root).invariantSeparatorsPath))
                                }
                                .filter {
                                    it.isFile &&
                                        !isSensitiveAiPath(it.relativeTo(root).invariantSeparatorsPath)
                                }
                                .take(100)
                                .joinToString("\n") { it.relativeTo(root).invariantSeparatorsPath }
                        }
                }
                AiContextScope.TERMINAL ->
                    "Terminal context: current interactive shell and recent visible output."
                AiContextScope.CURRENT_FILE -> activeTab?.let {
                    if (isSensitiveAiPath(it.filePath)) {
                        "Active file content omitted because its path may contain credentials."
                    } else {
                        "Active file: ${it.fileName}\n```\n${it.content.take(6000)}\n```"
                    }
                }.orEmpty()
            }
            val basePrompt = SecretRedactor.redact(
                "${mode.systemInstruction}\n\n$contextText\n\nUSER REQUEST:\n$prompt"
            )
            val includeActiveFile = scope == AiContextScope.CURRENT_FILE &&
                activeTab?.filePath?.let { !isSensitiveAiPath(it) } == true
            workerView.setModelStatus("$modelId • Streaming...")
            workerView.beginAssistantStream(mode, scope)

            val requestStartedAt = SystemClock.elapsedRealtime()
            val telemetryJob = launch {
                while (isActive) {
                    delay(1_000)
                    workerView.updateElapsedTelemetry(SystemClock.elapsedRealtime() - requestStartedAt)
                }
            }
            activeAiTelemetryJob = telemetryJob

            val toolResults = mutableListOf<String>()
            var finalUsage = AiUsageStats()
            var totalPromptTokens = 0
            var totalCompletionTokens = 0
            var finalText = ""
            var streamError: String? = null
            var finished = false
            try {
                for (round in 0..3) {
                    var roundToolCount = 0
                    val roundText = StringBuilder()
                    var roundUsage = AiUsageStats()
                    aiChatStreamClient.streamChatCompletion(
                        baseEndpointUrl = endpoint,
                        modelId = fineTuneManager.selectedAdapterModelId() ?: modelId,
                        userPrompt = if (toolResults.isEmpty()) basePrompt else {
                            "$basePrompt\n\nTool results:\n${toolResults.joinToString("\n\n")}\n\nContinue the task using these results. If another tool is needed, request it using the tool format."
                        },
                        activeFilePath = activeTab?.filePath.takeIf { includeActiveFile },
                        activeFileContent = activeTab?.content
                            ?.takeIf { includeActiveFile }
                            ?.let(SecretRedactor::redact),
                        apiKey = secretsVaultManager.getSecret("OPENAI_API_KEY"),
                        reasoningMode = reasoningMode.wireValue
                    ).collect { event ->
                        when (event) {
                            is AiStreamEvent.Token -> {
                                roundText.append(event.delta)
                                workerView.appendStreamToken(event.delta)
                            }
                            is AiStreamEvent.ThoughtStarted ->
                                workerView.onThoughtStarted(event.eventId + round * 1_000_000L)
                            is AiStreamEvent.ThoughtCompleted ->
                                workerView.onThoughtCompleted(
                                    event.eventId + round * 1_000_000L,
                                    event.elapsedMs
                                )
                            is AiStreamEvent.Telemetry -> {
                                roundUsage = event.usage
                                finalUsage = event.usage
                                workerView.updateTelemetry(event.usage)
                            }
                            is AiStreamEvent.ToolCall -> {
                                roundToolCount++
                                val timelineId = event.eventId + round * 1_000_000L
                                workerView.addToolCall(timelineId, event.name, event.argumentsJson)
                                val result = try {
                                    executeAgentTool(workerView, timelineId, event.name, event.argumentsJson)
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    val detail = error.localizedMessage ?: "Tool execution failed"
                                    workerView.updateToolStep(
                                        timelineId,
                                        "Tool failed: ${event.name}",
                                        detail
                                    )
                                    "Tool failed: $detail"
                                }
                                toolResults += result
                            }
                            is AiStreamEvent.Completed -> {
                                roundUsage = event.usage
                                finalUsage = event.usage
                            }
                            is AiStreamEvent.Error -> streamError = event.message
                        }
                    }
                    totalPromptTokens += roundUsage.promptTokens
                    totalCompletionTokens += roundUsage.completionTokens
                    finalUsage = roundUsage.copy(
                        promptTokens = totalPromptTokens,
                        completionTokens = totalCompletionTokens
                    )
                    if (streamError != null || roundToolCount == 0) {
                        finalText = roundText.toString()
                        finished = true
                        break
                    }
                    if (round == 3) {
                        workerView.addTimelineInfo("Tool limit reached", "Stopped after four tool rounds.")
                        finished = true
                    }
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                streamError = error.localizedMessage ?: "AI request failed"
            } finally {
                telemetryJob.cancel()
                if (activeAiTelemetryJob === telemetryJob) activeAiTelemetryJob = null
            }

            val totalElapsedMs = maxOf(
                finalUsage.elapsedMs,
                SystemClock.elapsedRealtime() - requestStartedAt
            )
            finalUsage = finalUsage.copy(
                elapsedMs = totalElapsedMs,
                tokensPerSecond = if (totalElapsedMs > 0) {
                    totalCompletionTokens * 1000.0 / totalElapsedMs
                } else finalUsage.tokensPerSecond
            )
            workerView.updateTelemetry(finalUsage)
            workerView.finishAssistantStream(mode, scope)
            workerView.setModelStatus(if (streamError == null) "$modelId • Ready" else "$modelId • Error")
            if (streamError != null) {
                workerView.appendAssistantMessage(mode, scope, "[Error] $streamError")
                finalText = "[Error] $streamError"
            } else if (!finished) {
                workerView.addTimelineInfo("Agent stopped", "The response stream ended before completion.")
            }
            if (finalText.isNotBlank()) {
                aiSessionDao.insertMessage(
                    AiMessageEntity(
                        sessionId = sessionId,
                        role = "assistant",
                        content = finalText,
                        elapsedMs = finalUsage.elapsedMs,
                        promptTokens = finalUsage.promptTokens,
                        completionTokens = finalUsage.completionTokens,
                        tokensPerSecond = finalUsage.tokensPerSecond
                    )
                )
            }
            aiSessionDao.touchSession(sessionId, System.currentTimeMillis())
        }
    }

    private suspend fun ensureAiSession(
        workerView: FloatingAiWorkerView,
        prompt: String,
        reasoningMode: AiReasoningMode
    ): String = aiSessionMutex.withLock {
        activeAiSessionId?.let { return@withLock it }
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val title = prompt.trim().replace(Regex("\\s+"), " ").take(48).ifBlank { "New Session" }
        aiSessionDao.upsertSession(
            AiSessionEntity(
                id = id,
                title = title,
                createdAt = now,
                updatedAt = now,
                reasoningMode = reasoningMode.wireValue
            )
        )
        activeAiSessionId = id
        activeAiSessionTitle = title
        workerView.setSession(id, title)
        id
    }

    private fun openAiSessionsDialog(workerView: FloatingAiWorkerView) {
        AlertDialog.Builder(this)
            .setTitle("AI Sessions")
            .setItems(arrayOf("New Session", "Today", "Archived")) { _, selection ->
                when (selection) {
                    0 -> lifecycleScope.launch {
                        activeAiRequestJob?.cancel()
                        activeAiTelemetryJob?.cancel()
                        activeAiSessionId = null
                        activeAiSessionTitle = "New Session"
                        workerView.showHistory(emptyList())
                        ensureAiSession(workerView, "", workerView.reasoningMode)
                        showPendingAiChangeSummary(workerView)
                    }
                    1 -> showAiSessionList(workerView, archived = false)
                    2 -> showAiSessionList(workerView, archived = true)
                }
            }
            .show()
    }

    private fun showAiSessionList(workerView: FloatingAiWorkerView, archived: Boolean) {
        lifecycleScope.launch {
            val sessions = aiSessionDao.getSessions(archived).let { list ->
                if (archived) list else {
                    val startOfToday = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    list.filter { it.createdAt >= startOfToday }
                }
            }
            val label = if (archived) "Archived Sessions" else "Today"
            if (sessions.isEmpty()) {
                Toast.makeText(this@WorkspaceActivity, "No ${label.lowercase()} sessions", Toast.LENGTH_SHORT).show()
                return@launch
            }
            AlertDialog.Builder(this@WorkspaceActivity)
                .setTitle(label)
                .setItems(sessions.map { it.title }.toTypedArray()) { _, index ->
                    val session = sessions[index]
                    lifecycleScope.launch {
                        activeAiRequestJob?.cancel()
                        activeAiTelemetryJob?.cancel()
                        if (session.isArchived) aiSessionDao.setArchived(session.id, false)
                        val messages = aiSessionDao.getMessages(session.id)
                        activeAiSessionId = session.id
                        activeAiSessionTitle = session.title
                        workerView.setSession(session.id, session.title)
                        workerView.setReasoningMode(
                            if (session.reasoningMode.equals("DEEP", true)) AiReasoningMode.DEEP
                            else AiReasoningMode.FAST
                        )
                        workerView.setPermissionMode(
                            if (allowAiTerminalCommandsForSession) AiPermissionMode.AUTO_APPROVE
                            else AiPermissionMode.MANUAL
                        )
                        workerView.showHistory(messages.map {
                            AiConversationEntry(
                                role = it.role,
                                content = it.content,
                                createdAt = it.createdAt,
                                elapsedMs = it.elapsedMs,
                                promptTokens = it.promptTokens,
                                completionTokens = it.completionTokens,
                                tokensPerSecond = it.tokensPerSecond
                            )
                        })
                        showPendingAiChangeSummary(workerView)
                    }
                }
                .setNeutralButton(if (archived) "Today" else "Archive Active") { _, _ ->
                    lifecycleScope.launch {
                        val activeId = activeAiSessionId
                        if (!archived && activeId != null) {
                            aiSessionDao.setArchived(activeId, true)
                            activeAiSessionId = null
                            activeAiSessionTitle = "New Session"
                        }
                    }
                }
                .show()
        }
    }

    private suspend fun executeAgentTool(
        workerView: FloatingAiWorkerView,
        eventId: Long,
        name: String,
        argumentsJson: String
    ): String {
        val args = org.json.JSONObject(argumentsJson)
        val result = when (name) {
            "read_file" -> withContext(Dispatchers.IO) {
                val path = args.getString("path")
                require(!isSensitiveAiPath(path)) { "Reading credential or private configuration files is blocked." }
                val file = resolveAiWorkspaceFile(path)
                require(file.isFile) { "Requested path is not a file." }
                "read_file $path:\n${SecretRedactor.redact(file.readText()).take(64_000)}"
            }
            "search_code" -> searchWorkspace(args.getString("query"))
            "edit_file" -> {
                val relPath = args.getString("path").replace("\\", "/").trimStart('/')
                require(!isSensitiveAiPath(relPath)) { "Editing credential or private configuration files is blocked." }
                val proposed = args.getString("content")
                require(SecretRedactor.redact(proposed) == proposed) {
                    "Proposed content contains credential-like data and was not staged."
                }
                val original = withContext(Dispatchers.IO) {
                    val file = resolveAiWorkspaceFile(relPath)
                    if (file.exists() && !file.isFile) error("Edit target is not a file.")
                    if (relPath in pendingAiOriginalFiles) pendingAiOriginalFiles.getValue(relPath)
                    else if (file.isFile) file.readText() else ""
                }
                pendingAiOriginalFiles.putIfAbsent(relPath, original)
                pendingAiProposedFiles[relPath] = proposed
                val report = shadowWorkspaceManager.stagePatchesInShadow(
                    localWorkspaceManager.localWorkspaceRoot,
                    pendingAiProposedFiles.toMap(),
                    pendingAiOriginalFiles.toMap()
                )
                pendingAiShadowReport = report
                val additions = report.patches.sumOf { patch ->
                    patch.unifiedDiff.lineSequence().count { it.startsWith("+ ") }
                }
                val deletions = report.patches.sumOf { patch ->
                    patch.unifiedDiff.lineSequence().count { it.startsWith("- ") }
                }
                workerView.updateToolStep(
                    eventId,
                    "✏️ Edited $relPath  +$additions -$deletions",
                    "Staged for review. Not applied to the workspace yet.",
                    additions,
                    deletions
                )
                showPendingAiChangeSummary(workerView)
                "Staged edit for $relPath. The user must Keep the reviewed changes before they are applied."
            }
            "run_terminal" -> {
                val command = args.getString("command").trim()
                require(command.isNotBlank()) { "Terminal command cannot be empty." }
                val execution = awaitAiTerminalExecution(command, workerView)
                if (execution.approved && execution.exitCode != null && execution.exitCode >= 0) {
                    workerView.updateToolStep(
                        eventId,
                        ">_ Ran ${SecretRedactor.redact(command)} · exit ${execution.exitCode}",
                        SecretRedactor.redact(execution.output).ifBlank { "(no terminal output)" }
                    )
                    "Terminal command exited with code ${execution.exitCode}.\nOutput:\n" +
                        SecretRedactor.redact(execution.output).ifBlank { "(no output)" }
                } else if (execution.approved) {
                    workerView.updateToolStep(
                        eventId,
                        ">_ Ran ${SecretRedactor.redact(command)} · ${execution.status}",
                        SecretRedactor.redact(execution.output).ifBlank { execution.status.orEmpty() }
                    )
                    "Terminal command status: ${execution.status}.\nOutput:\n${SecretRedactor.redact(execution.output)}"
                } else {
                    workerView.updateToolStep(
                        eventId,
                        ">_ Denied ${SecretRedactor.redact(command)}",
                        "The user denied this command."
                    )
                    "Terminal command denied by the user."
                }
            }
            else -> error("Unsupported agent tool: $name")
        }
        if (name != "edit_file" && name != "run_terminal") {
            workerView.updateToolStep(eventId, toolTimelineTitle(name, args), result)
        }
        return SecretRedactor.redact(result)
    }

    private fun showPendingAiChangeSummary(workerView: FloatingAiWorkerView) {
        val report = pendingAiShadowReport ?: run {
            workerView.hideChangeSummary()
            return
        }
        val additions = report.patches.sumOf { patch ->
            patch.unifiedDiff.lineSequence().count { it.startsWith("+ ") }
        }
        val deletions = report.patches.sumOf { patch ->
            patch.unifiedDiff.lineSequence().count { it.startsWith("- ") }
        }
        workerView.showChangeSummary(
            fileCount = report.patches.size,
            additions = additions,
            deletions = deletions,
            onKeep = { keepPendingAiChanges(workerView) },
            onUndo = { undoPendingAiChanges(workerView) },
            onInspect = { openShadowDiffFloatingWindow(report) }
        )
    }

    private fun toolTimelineTitle(name: String, args: org.json.JSONObject): String = when (name) {
        "read_file" -> "📄 Read ${File(args.optString("path")).name}"
        "search_code" -> "🔍 Searched for \"${args.optString("query").take(70)}\""
        else -> name
    }

    private fun resolveAiWorkspaceFile(relativePath: String): File {
        val root = localWorkspaceManager.localWorkspaceRoot.canonicalFile
        require(relativePath.isNotBlank() && !File(relativePath).isAbsolute) { "Invalid workspace path." }
        val candidate = File(root, relativePath).canonicalFile
        require(candidate.path.startsWith(root.path + File.separator)) { "Path escapes the workspace." }
        return candidate
    }

    private fun isSensitiveAiPath(path: String): Boolean {
        val normalized = path.replace("\\", "/").lowercase()
        val segments = normalized.split('/')
        val fileName = segments.lastOrNull().orEmpty()
        return segments.any {
            it == ".git" || it == ".omni_shadow" || it == ".env" || it.startsWith(".env.")
        } || fileName in setOf("local.properties", "secrets.properties", "credentials.json") ||
            fileName.endsWith(".jks") || fileName.endsWith(".keystore") ||
            fileName.endsWith(".p12") || fileName.endsWith(".pem") || fileName.endsWith(".key")
    }

    private suspend fun searchWorkspace(query: String): String = withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Search query cannot be empty." }
        val root = localWorkspaceManager.localWorkspaceRoot.canonicalFile
        val matches = mutableListOf<String>()
        val readErrors = mutableListOf<String>()
        var scanned = 0
        root.walkTopDown()
            .onEnter { dir ->
                dir == root || dir.name !in setOf(".git", ".omni_shadow", "build", "node_modules", ".gradle")
            }
            .filter { it.isFile }
            .take(500)
            .forEach { file ->
                scanned++
                if (isSensitiveAiPath(file.relativeTo(root).invariantSeparatorsPath)) return@forEach
                if (file.length() > 512_000L) return@forEach
                if (!file.canonicalPath.startsWith(root.path + File.separator)) return@forEach
                val content = try {
                    file.readText()
                } catch (error: IOException) {
                    readErrors += "Could not read ${file.relativeTo(root).invariantSeparatorsPath}: ${error.localizedMessage ?: "I/O error"}"
                    return@forEach
                }
                if ('\u0000' in content) return@forEach
                SecretRedactor.redact(content).lineSequence().forEachIndexed { index, line ->
                    if (line.contains(query, ignoreCase = true) && matches.size < 40) {
                        matches += "${file.relativeTo(root).invariantSeparatorsPath}:${index + 1}: ${line.take(240)}"
                    }
                }
            }
        "Searched $scanned files for \"$query\"; ${matches.size} matches:\n" +
            matches.joinToString("\n").ifBlank { "(no matches)" } +
            if (readErrors.isEmpty()) "" else "\n\nRead errors:\n${readErrors.take(20).joinToString("\n")}"
    }

    private fun keepPendingAiChanges(workerView: FloatingAiWorkerView) {
        val report = pendingAiShadowReport ?: return
        lifecycleScope.launch {
            val count = try {
                shadowWorkspaceManager.acceptAll(localWorkspaceManager.localWorkspaceRoot, report.patches)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Toast.makeText(
                    this@WorkspaceActivity,
                    "Could not keep changes: ${error.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            pendingAiShadowReport = null
            pendingAiProposedFiles.clear()
            pendingAiOriginalFiles.clear()
            workerView.hideChangeSummary()
            workspaceViewModel.refreshTree()
            try {
                val root = localWorkspaceManager.localWorkspaceRoot
                val activeFile = editorViewModel.state.value.activeTab?.filePath?.let(::File)
                if (activeFile != null && report.patches.any {
                        File(root, it.relativePath).absoluteFile == activeFile.absoluteFile
                    }
                ) {
                    editorViewModel.openFile(activeFile)
                }
                codebaseIndexer.indexWorkspace(root)
                lspDiagnosticManager.analyzeWorkspace(root)
                refreshActiveEditorDiagnostics()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Toast.makeText(
                    this@WorkspaceActivity,
                    "Changes were kept, but the workspace index could not refresh: ${error.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            Toast.makeText(this@WorkspaceActivity, "Kept $count reviewed file change(s)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun undoPendingAiChanges(workerView: FloatingAiWorkerView) {
        val stageDir = pendingAiShadowReport?.shadowDir
        pendingAiShadowReport = null
        pendingAiProposedFiles.clear()
        pendingAiOriginalFiles.clear()
        workerView.hideChangeSummary()
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (stageDir?.exists() == true && !stageDir.deleteRecursively()) {
                    error("Could not remove staged AI files from ${stageDir.path}")
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@WorkspaceActivity, "Discarded staged AI changes", Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@WorkspaceActivity,
                        "Could not clean staged AI changes: ${error.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun requestAiTerminalCommand(
        command: String,
        requestingWorker: FloatingAiWorkerView?,
        onDecision: ((Boolean) -> Unit)? = null
    ) {
        val exactCommand = command.trim()
        if (exactCommand.isBlank()) return
        if (allowAiTerminalCommandsForSession) {
            if (onDecision != null) onDecision(true) else runApprovedAiTerminalCommand(exactCommand)
            return
        }

        pendingAiTerminalCommand = exactCommand
        pendingAiTerminalResolver = onDecision
        val terminalWindow = openTerminalFloatingWindow()
        isTerminalVisible = true
        windowManager.focusWindow(terminalWindow)

        val resolve: (Boolean, Boolean) -> Unit = { allow, always ->
            resolveAiTerminalCommand(allow, always)
        }
        terminalView?.showCommandPermission(
            exactCommand,
            onAllow = { always -> resolve(true, always) },
            onDeny = { resolve(false, false) }
        )
        (requestingWorker ?: floatingAiWorkerView)?.showTerminalCommandPermission(
            exactCommand,
            onResolve = resolve
        )
    }

    private fun resolveAiTerminalCommand(allow: Boolean, alwaysForSession: Boolean) {
        val command = pendingAiTerminalCommand ?: return
        pendingAiTerminalCommand = null
        val resolver = pendingAiTerminalResolver
        pendingAiTerminalResolver = null
        if (alwaysForSession) allowAiTerminalCommandsForSession = true
        terminalView?.clearCommandPermission()
        floatingAiWorkerView?.clearTerminalCommandPermission()
        if (resolver != null) {
            resolver(allow)
        } else if (allow) {
            runApprovedAiTerminalCommand(command)
        }
    }

    private suspend fun awaitAiTerminalCommand(
        command: String,
        requestingWorker: FloatingAiWorkerView? = null
    ): Boolean {
        val decision = CompletableDeferred<Boolean>()
        requestAiTerminalCommand(command, requestingWorker) { approved ->
            if (!decision.isCompleted) decision.complete(approved)
        }
        return decision.await()
    }

    private suspend fun awaitAiTerminalExecution(
        command: String,
        requestingWorker: FloatingAiWorkerView
    ): AiTerminalExecution {
        if (!awaitAiTerminalCommand(command, requestingWorker)) return AiTerminalExecution(approved = false)
        val terminalWindow = openTerminalFloatingWindow()
        isTerminalVisible = true
        windowManager.focusWindow(terminalWindow)

        val result = CompletableDeferred<NativeTerminalView.CommandResult>()
        val started = terminalView?.runCommandAndCapture(command) {
            if (!result.isCompleted) result.complete(it)
        } == true
        if (!started) {
            return AiTerminalExecution(
                approved = true,
                status = "could not start capture; another command may still be running"
            )
        }
        val completed = withTimeoutOrNull(120_000L) { result.await() }
        if (completed == null) {
            terminalView?.cancelCommandCapture()
            return AiTerminalExecution(approved = true, status = "timed out after 120 seconds")
        }
        return AiTerminalExecution(
            approved = true,
            output = completed.output,
            exitCode = completed.exitCode,
            status = if (completed.exitCode == -1) "exit status unavailable" else null
        )
    }

    private fun runApprovedAiTerminalCommand(command: String) {
        val terminalWindow = openTerminalFloatingWindow()
        isTerminalVisible = true
        windowManager.focusWindow(terminalWindow)
        terminalView?.runCommandInActiveSession(command)
    }

    private fun openFineTuneManager() {
        val density = resources.displayMetrics.density
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.omni_pitch_black))
            setPadding((16 * density).toInt(), (8 * density).toInt(), (16 * density).toInt(), (8 * density).toInt())
        }
        val description = TextView(this).apply {
            text = "Export accepted edits as JSONL, launch QLoRA on Kaggle GPU T4 x2 or LoRA on TPU v5e-8, and select an adapter model ID served by your connected endpoint."
            textSize = 11f
            setTextColor(getColor(R.color.omni_pure_white))
        }
        val adapterId = EditText(this).apply {
            setText(fineTuneManager.selectedAdapterModelId().orEmpty())
            hint = "Adapter model ID (served by worker)"
            setSingleLine(true)
            setTextColor(getColor(R.color.omni_pure_white))
            setHintTextColor(getColor(R.color.omni_muted_text))
            setBackgroundResource(R.drawable.bg_window_unfocused)
            setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
        }
        val acceleratorSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@WorkspaceActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("GPU T4 x2 · QLoRA", "TPU v5e-8 · LoRA")
            )
        }
        val status = TextView(this).apply {
            text = "The fine-tuning kernel saves adapter weights to Kaggle output. Load the resulting adapter into your inference worker and select its served model ID here."
            textSize = 10f
            setTextColor(getColor(R.color.omni_muted_text))
        }
        fun action(label: String, onClick: () -> Unit): TextView =
            TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(getColor(R.color.omni_pure_white))
                setBackgroundResource(R.drawable.bg_window_focused)
                setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
                setOnClickListener { onClick() }
            }

        container.addView(description)
        container.addView(adapterId, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (42 * density).toInt()
        ).apply { topMargin = (10 * density).toInt() })
        container.addView(acceleratorSpinner, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (42 * density).toInt()
        ).apply { topMargin = (4 * density).toInt() })
        container.addView(action("Select Adapter Model ID") {
            try {
                fineTuneManager.selectAdapterModelId(adapterId.text?.toString().orEmpty())
                floatingAiWorkerView?.setModelStatus(adapterId.text?.toString().orEmpty())
                status.text = "Selected adapter model ID for the connected worker."
            } catch (error: IllegalArgumentException) {
                status.text = error.message ?: "Invalid adapter model ID."
            }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (38 * density).toInt()
        ).apply { topMargin = (8 * density).toInt() })
        container.addView(action("Export Accepted Edits as JSONL") {
            status.text = "Preparing JSONL dataset..."
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { fineTuneManager.exportAcceptedEdits() }
                result.onSuccess { file ->
                    val uri = FileProvider.getUriForFile(
                        this@WorkspaceActivity,
                        "${BuildConfig.APPLICATION_ID}.fileprovider",
                        file
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/jsonl"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    status.text = "Export ready: ${file.name} (${file.length()} bytes)"
                    startActivity(Intent.createChooser(shareIntent, "Export fine-tuning dataset"))
                }.onFailure { error ->
                    status.text = "Dataset export failed: ${error.localizedMessage}"
                }
            }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (38 * density).toInt()
        ).apply { topMargin = (6 * density).toInt() })
        container.addView(action("Launch Kaggle LoRA / QLoRA Fine-Tuning") {
            val accelerator = if (acceleratorSpinner.selectedItemPosition == 0) {
                KaggleApiManager.Accelerator.GPU_T4_X2
            } else {
                KaggleApiManager.Accelerator.TPU_V5E_8
            }
            status.text = "Pushing private fine-tuning kernel to Kaggle (${accelerator.label})..."
            lifecycleScope.launch {
                fineTuneManager.launchLoRaTraining(accelerator)
                    .onSuccess { status.text = it }
                    .onFailure { error ->
                        status.text = "Fine-tuning launch failed: ${error.localizedMessage}"
                    }
            }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (38 * density).toInt()
        ).apply { topMargin = (6 * density).toInt() })
        container.addView(action("Check Kaggle Fine-Tuning Status") {
            status.text = "Checking Kaggle fine-tuning kernel..."
            lifecycleScope.launch {
                fineTuneManager.fineTuneStatus()
                    .onSuccess { state ->
                        status.text = "Kaggle status: ${state.status}\n${state.failureMessage.orEmpty()}"
                    }
                    .onFailure { error ->
                        status.text = "Status check failed: ${error.localizedMessage}"
                    }
            }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (38 * density).toInt()
        ).apply { topMargin = (6 * density).toInt() })
        container.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = (10 * density).toInt() })

        AlertDialog.Builder(this)
            .setTitle("Fine-Tune / LoRA Config")
            .setView(container)
            .setNegativeButton("Close", null)
            .show()
    }

    override fun cloneGitHubRepo() {
        openCloneRepositoryDialog()
    }

    override fun createProjectFromTemplate(template: ProjectTemplate, projectName: String) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                localWorkspaceManager.ensureWorkspaceStructure()
                templateRepository.scaffold(
                    localWorkspaceManager.localWorkspaceRoot,
                    projectName,
                    template
                )
            }
            workspaceViewModel.refreshTree()
            codebaseIndexer.indexWorkspace(localWorkspaceManager.localWorkspaceRoot)
            val editorWin = openEditorFloatingWindow()
            editorViewModel.openFile(result.entryFile)
            windowManager.focusWindow(editorWin)
            Toast.makeText(
                this@WorkspaceActivity,
                "Created ${result.projectDir.name} (${result.createdFileCount} files)",
                Toast.LENGTH_SHORT
            ).show()

            val requiredToolchainId = result.requiredToolchainId
            if (requiredToolchainId != null) {
                val installed = toolchainDao.observeInstalled()
                    .first()
                    .any { it.toolchainId == requiredToolchainId }
                if (!installed) {
                    Toast.makeText(
                        this@WorkspaceActivity,
                        "Runtime '$requiredToolchainId' is not installed. Opening the installer.",
                        Toast.LENGTH_LONG
                    ).show()
                    openToolchainsFloatingWindow()
                }
            }
        }
    }

    private fun runActiveFileInFloatingTerminal() {
        val activeTab = editorViewModel.state.value.activeTab ?: run {
            Toast.makeText(this, "Open a file first", Toast.LENGTH_SHORT).show()
            return
        }
        editorViewModel.saveActiveFile()
        val file = File(activeTab.filePath)
        val plan = ActiveFileRunner.buildRunPlan(file)

        val termWin = openTerminalFloatingWindow()
        windowManager.focusWindow(termWin)
        terminalView?.runCommandInActiveSession(plan.shellCommand)
        outputBodyView?.append("\n[Run ${plan.language}] ${plan.shellCommand}")
    }

    // =========================================================================
    // PHASE 5 FLOATING WINDOWS: MCP HUB, AUTONOMOUS RUNNER & BUILD STUDIO
    // =========================================================================

    private fun openMcpHubFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_mcp_skills_hub, null)
        val tvSummary = view.findViewById<TextView>(R.id.tvMcpHubSummary)
        val btnDiscover = view.findViewById<View>(R.id.btnDiscoverMcp)
        val llServers = view.findViewById<LinearLayout>(R.id.llMcpServerList)
        val etCustomJson = view.findViewById<EditText>(R.id.etCustomMcpJson)
        val btnAddServer = view.findViewById<View>(R.id.btnAddCustomMcpServer)
        val tvOutput = view.findViewById<TextView>(R.id.tvMcpDiscoveredOutput)
        val llSkills = view.findViewById<LinearLayout>(R.id.llCustomSkillsList)
        val btnSyncSkills = view.findViewById<View>(R.id.btnSyncSkillsSupabase)
        val etSkillName = view.findViewById<EditText>(R.id.etSkillName)
        val etSkillTrigger = view.findViewById<EditText>(R.id.etSkillTrigger)
        val etSkillPrompt = view.findViewById<EditText>(R.id.etSkillPrompt)
        val etSkillScript = view.findViewById<EditText>(R.id.etSkillScript)
        val btnSaveSkill = view.findViewById<View>(R.id.btnSaveCustomSkill)

        val density = resources.displayMetrics.density

        fun renderLists() {
            llServers.removeAllViews()
            val servers = mcpHostManager.listServers()
            tvSummary.text = "MCP HUB · ${servers.count { it.enabled }}/${servers.size} ACTIVE"
            servers.forEach { srv ->
                val cb = CheckBox(this).apply {
                    text = "${srv.name} [${srv.transport.name}] — ${srv.description}"
                    isChecked = srv.enabled
                    typeface = Typeface.MONOSPACE
                    textSize = 10.5f
                    setTextColor(getColor(R.color.omni_pure_white))
                    buttonTintList = ContextCompat.getColorStateList(this@WorkspaceActivity, R.color.omni_pure_white)
                    setOnCheckedChangeListener { _, isChecked ->
                        mcpHostManager.setServerEnabled(srv.id, isChecked)
                        tvSummary.text = "MCP HUB · ${mcpHostManager.listServers().count { it.enabled }}/${servers.size} ACTIVE"
                    }
                }
                llServers.addView(cb)
            }

            llSkills.removeAllViews()
            mcpHostManager.listCustomSkills().forEach { skill ->
                val tv = TextView(this).apply {
                    text = "${skill.triggerPhrase} · ${skill.name}\n${skill.promptMarkdown}"
                    typeface = Typeface.MONOSPACE
                    textSize = 10f
                    setTextColor(getColor(R.color.omni_pure_white))
                    setBackgroundColor(getColor(R.color.omni_surface_dark))
                    setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
                }
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * density).toInt() }
                llSkills.addView(tv, lp)
            }
        }

        renderLists()

        btnDiscover.setOnClickListener {
            tvOutput.text = "Running JSON-RPC 2.0 discovery (tools/list, resources/list, prompts/list)..."
            lifecycleScope.launch {
                val snap = mcpHostManager.discoverAll(localWorkspaceManager.localWorkspaceRoot)
                tvOutput.text = buildString {
                    appendLine("Tools (${snap.tools.size}): ${snap.tools.joinToString(", ") { it.name }}")
                    appendLine("Resources (${snap.resources.size}): ${snap.resources.joinToString(", ") { it.uri }}")
                    append("Prompts (${snap.prompts.size}): ${snap.prompts.joinToString(", ") { it.name }}")
                }
            }
        }

        btnAddServer.setOnClickListener {
            val raw = etCustomJson.text?.toString().orEmpty()
            mcpHostManager.addCustomServerFromJson(raw)
                .onSuccess { cfg ->
                    etCustomJson.setText("")
                    renderLists()
                    Toast.makeText(this, "Added MCP server '${cfg.name}' (${cfg.transport})", Toast.LENGTH_SHORT).show()
                }
                .onFailure { err ->
                    Toast.makeText(this, err.localizedMessage, Toast.LENGTH_LONG).show()
                }
        }

        btnSaveSkill.setOnClickListener {
            val name = etSkillName.text?.toString().orEmpty().trim()
            val trigger = etSkillTrigger.text?.toString().orEmpty().trim().ifBlank { "/custom" }
            val prompt = etSkillPrompt.text?.toString().orEmpty().trim()
            val script = etSkillScript.text?.toString().orEmpty().trim()
            if (name.isBlank() || prompt.isBlank()) {
                Toast.makeText(this, "Enter skill name and prompt instructions", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            mcpHostManager.saveCustomSkill(
                CustomAgentSkill(
                    id = "skill-${System.currentTimeMillis()}",
                    name = name,
                    triggerPhrase = trigger,
                    promptMarkdown = prompt,
                    scriptCommand = script
                )
            )
            etSkillName.setText("")
            etSkillTrigger.setText("")
            etSkillPrompt.setText("")
            etSkillScript.setText("")
            renderLists()
            Toast.makeText(this, "Saved skill '$name'", Toast.LENGTH_SHORT).show()
        }

        btnSyncSkills.setOnClickListener {
            lifecycleScope.launch {
                mcpHostManager.syncSkillsToSupabase()
                    .onSuccess { msg -> Toast.makeText(this@WorkspaceActivity, msg, Toast.LENGTH_SHORT).show() }
                    .onFailure { err -> Toast.makeText(this@WorkspaceActivity, err.localizedMessage, Toast.LENGTH_LONG).show() }
            }
        }

        return windowManager.openOrFocusWindow(
            id = "win_mcp_hub",
            title = "MCP Hub & Custom Skills",
            contentView = view,
            initialWidthDp = 365,
            initialHeightDp = 490
        )
    }

    private fun openAutonomousRunnerFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_autonomous_runner, null)
        val etObjective = view.findViewById<EditText>(R.id.etAutonomousObjective)
        val etEndpoint = view.findViewById<EditText>(R.id.etAutonomousEndpoint)
        val etMaxRetries = view.findViewById<EditText>(R.id.etMaxHealRetries)
        val cbAutoCommit = view.findViewById<CheckBox>(R.id.cbAutoGitCommit)
        val etPushUrl = view.findViewById<EditText>(R.id.etAutoPushRepoUrl)
        val btnLaunch = view.findViewById<View>(R.id.btnRunAutonomousGoal)
        val btnDiff = view.findViewById<View>(R.id.btnAutonomousReviewDiff)
        val tvLog = view.findViewById<TextView>(R.id.tvAutonomousStatusLog)
        val cbKeepAlive = view.findViewById<CheckBox>(R.id.cbWorkerKaggleKeepAlive)
        val cbSecAudit = view.findViewById<CheckBox>(R.id.cbWorkerSecurityAudit)
        val cbTelegram = view.findViewById<CheckBox>(R.id.cbWorkerTelegramBridge)
        val tvWorkerLogs = view.findViewById<TextView>(R.id.tvWorkerLastLogs)

        fun refreshWorkerLogs() {
            tvWorkerLogs.text = buildString {
                appendLine("Kaggle Keep-Alive: ${AutomationWorker.readLastLog(this@WorkspaceActivity, AutomationWorker.TASK_KAGGLE_KEEPALIVE)}")
                appendLine("Security Audit: ${AutomationWorker.readLastLog(this@WorkspaceActivity, AutomationWorker.TASK_SECURITY_AUDIT)}")
                append("Telegram Bridge: ${AutomationWorker.readLastLog(this@WorkspaceActivity, AutomationWorker.TASK_TELEGRAM_BRIDGE)}")
            }
        }
        refreshWorkerLogs()

        lifecycleScope.launch {
            kaggleApiManager.fetchActiveTunnelUrlFromSupabase().onSuccess { row ->
                if (!row?.kaggleTunnelUrl.isNullOrBlank() && etEndpoint.text.isNullOrBlank()) {
                    etEndpoint.setText(row?.kaggleTunnelUrl)
                }
            }
        }

        btnLaunch.setOnClickListener {
            val goal = etObjective.text?.toString().orEmpty().trim()
            if (goal.isBlank()) {
                Toast.makeText(this, "Enter an autonomous engineering goal first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val retries = etMaxRetries.text?.toString()?.toIntOrNull()?.coerceIn(1, 6) ?: 3
            val config = AutonomousRunConfig(
                workspaceRoot = localWorkspaceManager.localWorkspaceRoot,
                objective = goal,
                endpointUrl = etEndpoint.text?.toString().orEmpty().trim(),
                maxHealRetries = retries,
                autoGitCommit = cbAutoCommit.isChecked,
                autoPushRemoteUrl = etPushUrl.text?.toString().orEmpty().trim()
            )
            tvLog.text = "Launching Zero-Touch Autonomous Loop...\n"
            lifecycleScope.launch {
                autonomousGoalEngine.executeGoal(config, terminalService?.sessionManager).collect { ev ->
                    tvLog.append("\n[${ev.phase.label}] (${ev.status})\n${ev.message}\n")
                    if (ev.shadowReport != null) {
                        latestShadowReport = ev.shadowReport
                    }
                    if (ev.status == "DONE") {
                        workspaceViewModel.refreshTree()
                        refreshActiveEditorDiagnostics()
                    }
                }
            }
        }

        btnDiff.setOnClickListener {
            val report = latestShadowReport
            if (report == null) {
                Toast.makeText(this, "Run an Autonomous Goal or Agent Swarm first", Toast.LENGTH_SHORT).show()
            } else {
                openShadowDiffFloatingWindow(report)
            }
        }

        cbKeepAlive.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                AutomationWorker.schedulePeriodicTask(this, AutomationWorker.TASK_KAGGLE_KEEPALIVE, 15L)
                Toast.makeText(this, "Scheduled Kaggle Keep-Alive every 15 min", Toast.LENGTH_SHORT).show()
            } else {
                AutomationWorker.cancelTask(this, AutomationWorker.TASK_KAGGLE_KEEPALIVE)
            }
            refreshWorkerLogs()
        }

        cbSecAudit.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                AutomationWorker.schedulePeriodicTask(this, AutomationWorker.TASK_SECURITY_AUDIT, 60L)
                AutomationWorker.runImmediateTask(this, AutomationWorker.TASK_SECURITY_AUDIT)
                Toast.makeText(this, "Scheduled & triggered Dependency/Secret Audit", Toast.LENGTH_SHORT).show()
            } else {
                AutomationWorker.cancelTask(this, AutomationWorker.TASK_SECURITY_AUDIT)
            }
            refreshWorkerLogs()
        }

        cbTelegram.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                AutomationWorker.schedulePeriodicTask(this, AutomationWorker.TASK_TELEGRAM_BRIDGE, 15L)
                Toast.makeText(this, "Telegram Bridge active (set TELEGRAM_BOT_TOKEN & TELEGRAM_CHAT_ID in Vault)", Toast.LENGTH_LONG).show()
            } else {
                AutomationWorker.cancelTask(this, AutomationWorker.TASK_TELEGRAM_BRIDGE)
            }
            refreshWorkerLogs()
        }

        return windowManager.openOrFocusWindow(
            id = "win_autonomous_runner",
            title = "Autonomous Goal Runner",
            contentView = view,
            initialWidthDp = 365,
            initialHeightDp = 500
        )
    }

    private fun openBuildStudioFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.layout_build_studio, null)
        val tvProfile = view.findViewById<TextView>(R.id.tvDetectedProjectProfile)
        val btnApkDebug = view.findViewById<View>(R.id.btnBuildApkDebug)
        val btnApkRelease = view.findViewById<View>(R.id.btnBuildApkRelease)
        val etKeystorePath = view.findViewById<EditText>(R.id.etKeystorePath)
        val etKeystoreAlias = view.findViewById<EditText>(R.id.etKeystoreAlias)
        val etKeystorePass = view.findViewById<EditText>(R.id.etKeystorePassword)
        val cbBuildAab = view.findViewById<CheckBox>(R.id.cbBuildAabBundle)
        val btnWeb = view.findViewById<View>(R.id.btnBuildWebBundle)
        val btnArm64 = view.findViewById<View>(R.id.btnBuildArm64Binary)
        val btnPython = view.findViewById<View>(R.id.btnBuildPythonWheel)
        val btnAutoDocs = view.findViewById<View>(R.id.btnGenerateAutoDocs)
        val btnShare = view.findViewById<View>(R.id.btnShareBuildArtifact)
        val tvLog = view.findViewById<TextView>(R.id.tvBuildStudioLog)
        val etWorkflowRepository = view.findViewById<EditText>(R.id.etWorkflowRepository)
        val etWorkflowFile = view.findViewById<EditText>(R.id.etWorkflowFile)
        val etWorkflowBranch = view.findViewById<EditText>(R.id.etWorkflowBranch)
        val btnValidateWorkflows = view.findViewById<View>(R.id.btnValidateWorkflows)
        val btnDispatchWorkflow = view.findViewById<View>(R.id.btnDispatchWorkflow)
        val btnCheckWorkflowRun = view.findViewById<View>(R.id.btnCheckWorkflowRun)
        etWorkflowFile.setText("build-release-apk.yml")
        etWorkflowBranch.setText("main")

        val root = localWorkspaceManager.localWorkspaceRoot
        val profile = universalBuilderManager.detectProject(root)
        tvProfile.text = "Detected Stack: ${profile.detectedStackLabel} · Primary: ${profile.primaryTarget.badge}"

        fun executePipeline(target: BuildTargetType) {
            tvLog.text = "Running ${target.title}...\n"
            lifecycleScope.launch {
                val res = universalBuilderManager.runBuild(
                    workspaceRoot = root,
                    target = target,
                    keystorePath = etKeystorePath.text?.toString().orEmpty().trim(),
                    keystorePassword = etKeystorePass.text?.toString().orEmpty(),
                    keyAlias = etKeystoreAlias.text?.toString().orEmpty().trim(),
                    buildAab = cbBuildAab.isChecked,
                    terminalSessionManager = terminalService?.sessionManager
                )
                latestBuildArtifact = res.artifactFile
                tvLog.text = buildString {
                    appendLine("TARGET: ${res.target.title}")
                    appendLine("CMD: ${res.command}")
                    appendLine("STATUS: ${if (res.success) "BUILD SUCCEEDED" else "BUILD FAILED"}")
                    res.exportedDownloadsPath?.let { appendLine("EXPORTED: $it") }
                    appendLine()
                    append(res.outputLog.take(2800))
                }
                if (res.success && target == BuildTargetType.WEB_STATIC_BUNDLE) {
                    val termSvc = terminalService
                    if (webHostService != null && !webHostService!!.isHostRunning && termSvc != null) {
                        webHostService?.startHost(termSvc.sessionManager, WebIdeHostService.DEFAULT_PORT)
                    }
                    Toast.makeText(this@WorkspaceActivity, "Web bundle ready on http://127.0.0.1:8080", Toast.LENGTH_SHORT).show()
                }
            }
        }

        btnApkDebug.setOnClickListener { executePipeline(BuildTargetType.ANDROID_APK_DEBUG) }
        btnApkRelease.setOnClickListener { executePipeline(BuildTargetType.ANDROID_APK_RELEASE) }
        btnWeb.setOnClickListener { executePipeline(BuildTargetType.WEB_STATIC_BUNDLE) }
        btnArm64.setOnClickListener { executePipeline(BuildTargetType.LINUX_ARM64_BINARY) }
        btnPython.setOnClickListener { executePipeline(BuildTargetType.PYTHON_WHEEL_PACKAGE) }

        btnValidateWorkflows.setOnClickListener {
            tvLog.text = "Validating .github/workflows/*.yml and *.yaml..."
            lifecycleScope.launch {
                val results = withContext(Dispatchers.IO) {
                    workflowValidationManager.validateWorkflows(root)
                }
                tvLog.text = if (results.isEmpty()) {
                    "No workflow YAML files found under ${File(root, ".github/workflows").absolutePath}"
                } else {
                    results.joinToString("\n") { result ->
                        val relative = result.file.relativeTo(root).path
                        "${if (result.valid) "VALID" else "INVALID"} · $relative · ${result.message}"
                    }
                }
            }
        }

        btnDispatchWorkflow.setOnClickListener {
            val repository = etWorkflowRepository.text?.toString()?.trim().orEmpty()
            val workflow = etWorkflowFile.text?.toString()?.trim().orEmpty()
            val branch = etWorkflowBranch.text?.toString()?.trim().orEmpty()
            if (repository.isBlank() || workflow.isBlank() || branch.isBlank()) {
                Toast.makeText(this, "Enter repository, workflow filename, and branch", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            tvLog.text = "Dispatching $workflow on $repository ($branch)..."
            lifecycleScope.launch {
                workspaceSyncRepository.dispatchWorkflow(repository, workflow, branch)
                    .onSuccess { tvLog.text = "Workflow dispatched successfully. Check Actions for the run." }
                    .onFailure { error -> tvLog.text = "Workflow dispatch failed: ${error.localizedMessage}" }
            }
        }

        btnCheckWorkflowRun.setOnClickListener {
            val repository = etWorkflowRepository.text?.toString()?.trim().orEmpty()
            val workflow = etWorkflowFile.text?.toString()?.trim().orEmpty()
            val branch = etWorkflowBranch.text?.toString()?.trim().orEmpty()
            if (repository.isBlank() || workflow.isBlank() || branch.isBlank()) {
                Toast.makeText(this, "Enter repository, workflow filename, and branch", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            tvLog.text = "Checking latest Actions run..."
            lifecycleScope.launch {
                workspaceSyncRepository.fetchLatestWorkflowRun(repository, workflow, branch)
                    .onSuccess { run ->
                        tvLog.text = run?.let {
                            "Latest run: ${it.name}\nStatus: ${it.status}\nConclusion: ${it.conclusion ?: "pending"}\n${it.htmlUrl}"
                        } ?: "No workflow runs found for $workflow on $branch."
                    }
                    .onFailure { error -> tvLog.text = "Workflow status failed: ${error.localizedMessage}" }
            }
        }

        btnAutoDocs.setOnClickListener {
            tvLog.text = "Analyzing full CodebaseIndexer symbol graph & generating README.md + Mermaid diagram..."
            lifecycleScope.launch {
                val tunnel = kaggleApiManager.fetchActiveTunnelUrlFromSupabase().getOrNull()?.kaggleTunnelUrl.orEmpty()
                universalBuilderManager.generateAutoDocumentation(root, tunnel)
                    .onSuccess { readme ->
                        workspaceViewModel.refreshTree()
                        editorViewModel.openFile(readme)
                        tvLog.text = "Generated ${readme.name} (${readme.length()} bytes) with Mermaid architecture diagram and opened in editor."
                    }
                    .onFailure { err ->
                        tvLog.text = "Auto-Docs failed: ${err.localizedMessage}"
                    }
            }
        }

        btnShare.setOnClickListener {
            val artifact = latestBuildArtifact
            if (artifact == null || !artifact.exists() || artifact.isDirectory) {
                Toast.makeText(this, "Build an APK, AAB, ARM64 binary, or Python package first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = universalBuilderManager.createShareArtifactIntent(artifact)
            startActivity(Intent.createChooser(intent, "Share ${artifact.name}"))
        }

        return windowManager.openOrFocusWindow(
            id = "win_build_studio",
            title = "Build & Export Studio",
            contentView = view,
            initialWidthDp = 365,
            initialHeightDp = 500
        )
    }

    private fun enableImmersiveFullscreen() {
        window.decorView.setBackgroundColor(Color.BLACK)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applyImeInsets(root: View) {
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            view.setPadding(initialLeft, initialTop, initialRight, initialBottom + imeBottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
