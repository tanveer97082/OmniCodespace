package com.omnicodespace.ide.ui

import android.content.ComponentName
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
import android.provider.Settings
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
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
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.GravityCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.omnicodespace.ide.BuildConfig
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.agents.AgentSwarmOrchestrator
import com.omnicodespace.ide.data.ai.AiChatStreamClient
import com.omnicodespace.ide.data.ai.AiStreamEvent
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
import com.omnicodespace.ide.data.supabase.WorkspaceSyncRepository
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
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
import com.omnicodespace.ide.server.WebIdeHostService
import com.omnicodespace.ide.terminal.TerminalForegroundService
import com.omnicodespace.ide.ui.agents.AgentStepAdapter
import com.omnicodespace.ide.ui.ai.AiContextScope
import com.omnicodespace.ide.ui.ai.FloatingAiMode
import com.omnicodespace.ide.ui.ai.FloatingAiWorkerView
import com.omnicodespace.ide.ui.auth.AuthUiState
import com.omnicodespace.ide.ui.auth.AuthViewModel
import com.omnicodespace.ide.ui.editor.CodeEditorView
import com.omnicodespace.ide.ui.editor.EditorViewModel
import com.omnicodespace.ide.ui.explorer.ExplorerAdapter
import com.omnicodespace.ide.ui.explorer.WorkspaceViewModel
import com.omnicodespace.ide.ui.secrets.SecretsAdapter
import com.omnicodespace.ide.ui.templates.TemplatePickerDialogFragment
import com.omnicodespace.ide.ui.templates.TemplatePickerHost
import com.omnicodespace.ide.ui.terminal.NativeTerminalView
import com.omnicodespace.ide.ui.toolchains.ToolchainAdapter
import com.omnicodespace.ide.ui.toolchains.ToolchainViewModel
import com.omnicodespace.ide.ui.window.FloatingWindowManager
import com.omnicodespace.ide.util.QrCodeGenerator
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.math.abs

/**
 * Phase 4 Pure Native Android XML + Kotlin + Java Multi-Window Workspace Activity.
 * Ultra-minimal top bar with ONLY left Drawer toggle (≡) and right Overflow menu (⋮).
 * Zero Jetpack Compose, zero WebView wrappers.
 */
@AndroidEntryPoint
class WorkspaceActivity : AppCompatActivity(), TemplatePickerHost {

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

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var windowManager: FloatingWindowManager
    private lateinit var btnOverflowMenu: View

    private var codeEditorView: CodeEditorView? = null
    private var editorSymbolBarView: View? = null
    private var editorFindReplaceBarView: View? = null
    private var editorReplaceRowView: View? = null
    private var editorFindInputView: EditText? = null
    private var isTerminalVisible: Boolean = true
    private var isEditorFocused: Boolean = false
    private var terminalView: NativeTerminalView? = null
    private var floatingAiWorkerView: FloatingAiWorkerView? = null
    private var pendingAiTerminalCommand: String? = null
    private var allowAiTerminalCommandsForSession = false
    private var pendingAiTerminalResolver: ((Boolean) -> Unit)? = null
    private var outputBodyView: TextView? = null
    private var latestShadowReport: ShadowStageReport? = null
    private var latestBuildArtifact: File? = null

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
        val floatingRoot = findViewById<FrameLayout>(R.id.floatingWindowContainer)
        val taskDock = findViewById<LinearLayout>(R.id.taskDockContainer)
        btnOverflowMenu = findViewById(R.id.btnOverflowMenu)

        windowManager = FloatingWindowManager(this, floatingRoot, taskDock)

        startAndBindServices()
        setupTopBarActions()
        setupExplorerDrawer()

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

    override fun onDestroy() {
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

    private fun startAndBindServices() {
        val termIntent = Intent(this, TerminalForegroundService::class.java)
        ContextCompat.startForegroundService(this, termIntent)
        bindService(termIntent, terminalServiceConnection, Context.BIND_AUTO_CREATE)

        val hostIntent = Intent(this, WebIdeHostService::class.java)
        bindService(hostIntent, hostServiceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun updateEditorSymbolBarVisibility() {
        val showBar = isTerminalVisible || isEditorFocused
        editorSymbolBarView?.visibility = if (showBar) View.VISIBLE else View.GONE
    }

    private fun openInlineEditorFind(withReplace: Boolean) {
        val editorWin = openEditorFloatingWindow()
        windowManager.focusWindow(editorWin)
        editorFindReplaceBarView?.visibility = View.VISIBLE
        editorReplaceRowView?.visibility = if (withReplace) View.VISIBLE else View.GONE
        editorFindInputView?.requestFocus()
    }

    private fun saveActiveEditorFileWithLsp() {
        editorViewModel.saveActiveFile()
        workspaceViewModel.refreshTree()
        val activePath = editorViewModel.state.value.activeTab?.filePath
        if (activePath != null) {
            lifecycleScope.launch {
                lspDiagnosticManager.analyzeSingleFile(
                    localWorkspaceManager.localWorkspaceRoot,
                    File(activePath)
                )
                refreshActiveEditorDiagnostics()
            }
        }
        Toast.makeText(this, "Saved active file", Toast.LENGTH_SHORT).show()
    }

    private fun setupTopBarActions() {
        val btnTopSave = findViewById<TextView>(R.id.btnTopSaveFile)
        val btnTopTerminal = findViewById<TextView>(R.id.btnTopToggleTerminal)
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

        // 3) Top Bar Save File Button
        btnTopSave.setOnClickListener {
            if (editorViewModel.state.value.activeTab != null) {
                saveActiveEditorFileWithLsp()
            }
        }

        // 4) Dedicated One-Tap Terminal Show/Hide Button [>_] + Auto-Hide Bottom Symbol Bar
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
            updateEditorSymbolBarVisibility()
        }

        // 5) Undo (↶) & Redo (↷) between Terminal and ⋮
        btnTopUndo.setOnClickListener { editorViewModel.undo() }
        btnTopRedo.setOnClickListener { editorViewModel.redo() }

        // 6) Far Right: Single Unified Control Menu (⋮)
        btnOverflowMenu.setOnClickListener { anchor ->
            showConsolidatedOverflowMenu(anchor)
        }

        // Observe open files and render compact shortened chips with (×) + update Save/Undo/Redo states
        val topOpenFilesContainer = findViewById<LinearLayout>(R.id.llTopOpenFileChips)
        val density = resources.displayMetrics.density
        lifecycleScope.launch {
            editorViewModel.state.collect { state ->
                val active = state.activeTab
                // Highlight Save button crisp white when active file has unsaved changes
                if (active?.isDirty == true) {
                    btnTopSave.setBackgroundResource(R.drawable.bg_white_button)
                    btnTopSave.setTextColor(getColor(R.color.omni_pitch_black))
                } else {
                    btnTopSave.setBackgroundResource(R.drawable.bg_window_unfocused)
                    btnTopSave.setTextColor(getColor(R.color.omni_pure_white))
                }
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
        setupDraggableAiBubble()
    }

    private fun setupDraggableAiBubble() {
        val bubble = findViewById<View>(R.id.btnFloatingAiBubble) ?: return
        val density = resources.displayMetrics.density
        var dX = 0f
        var dY = 0f
        var downRawX = 0f
        var downRawY = 0f
        var moved = false

        bubble.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dX = v.x - event.rawX
                    dY = v.y - event.rawY
                    downRawX = event.rawX
                    downRawY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(event.rawX - downRawX) > 10f || abs(event.rawY - downRawY) > 10f) {
                        moved = true
                        val parent = v.parent as? View
                        val maxX = ((parent?.width ?: 0) - v.width).coerceAtLeast(0).toFloat()
                        val maxY = ((parent?.height ?: 0) - v.height).coerceAtLeast(0).toFloat()
                        v.x = (event.rawX + dX).coerceIn(0f, maxX)
                        v.y = (event.rawY + dY).coerceIn(0f, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        v.performClick()
                        openFloatingAiWorkerWindow()
                    } else {
                        // Smooth snap-to-edge behavior so pill never blocks typing
                        val parent = v.parent as? View
                        val parentW = parent?.width ?: 0
                        val marginPx = 10f * density
                        val snapLeft = (v.x + v.width / 2f) < (parentW / 2f)
                        val targetX = if (snapLeft) {
                            marginPx
                        } else {
                            (parentW - v.width - marginPx).coerceAtLeast(marginPx)
                        }
                        v.animate().x(targetX).setDuration(180L).start()
                    }
                    true
                }
                else -> false
            }
        }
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

        // 1. EDITOR TOOLS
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
                    openTerminalFloatingWindow()
                    terminalView?.runCommandInActiveSession("git status && git push origin main")
                }
            }
            else -> authViewModel.signInWithNativeGoogle(this)
        }
    }

    private fun setupExplorerDrawer() {
        val rv = findViewById<RecyclerView>(R.id.rvExplorerFiles)
        val adapter = ExplorerAdapter { file ->
            openEditorFloatingWindow()
            editorViewModel.openFile(file)
            drawerLayout.closeDrawer(GravityCompat.START)
        }
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        findViewById<View>(R.id.btnExplorerNewFile).setOnClickListener {
            workspaceViewModel.createFile("script_${System.currentTimeMillis() % 1000}.py")
        }
        findViewById<View>(R.id.btnExplorerRefresh).setOnClickListener {
            workspaceViewModel.refreshTree()
        }

        lifecycleScope.launch {
            workspaceViewModel.nodes.collect { nodes ->
                adapter.submitList(nodes)
            }
        }
    }

    private fun openEditorFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val existing = windowManager.findWindow("win_editor")
        if (existing != null) {
            windowManager.focusWindow(existing)
            return existing
        }

        val view = LayoutInflater.from(this).inflate(R.layout.view_code_editor, null)
        val editor = view.findViewById<CodeEditorView>(R.id.codeEditorView)
        val symbolContainer = view.findViewById<LinearLayout>(R.id.symbolShortcutContainer)
        val symbolBar = view.findViewById<View>(R.id.llEditorSymbolBar)
        val findBar = view.findViewById<View>(R.id.llEditorFindReplaceBar)
        val replaceRow = view.findViewById<View>(R.id.llEditorReplaceRow)
        val etFind = view.findViewById<EditText>(R.id.etFindQuery)
        val etReplace = view.findViewById<EditText>(R.id.etReplaceQuery)
        val tvMatchCount = view.findViewById<TextView>(R.id.tvFindMatchCount)
        val btnFindPrev = view.findViewById<View>(R.id.btnFindPrev)
        val btnFindNext = view.findViewById<View>(R.id.btnFindNext)
        val btnCloseFind = view.findViewById<View>(R.id.btnCloseFindBar)
        val btnReplaceSingle = view.findViewById<View>(R.id.btnReplaceSingle)
        val btnReplaceAll = view.findViewById<View>(R.id.btnReplaceAll)

        codeEditorView = editor
        editorSymbolBarView = symbolBar
        editorFindReplaceBarView = findBar
        editorReplaceRowView = replaceRow
        editorFindInputView = etFind

        populateCodingSymbolBar(symbolContainer, editor)
        populateTerminalShortcutBar(symbolContainer)
        updateEditorSymbolBarVisibility()

        editor.setOnFocusChangeListener { _, hasFocus ->
            isEditorFocused = hasFocus
            updateEditorSymbolBarVisibility()
        }

        editor.onTextModified = { updated ->
            editorViewModel.updateActiveContent(updated)
        }

        var matchOffsets = emptyList<Int>()
        var currentMatchIdx = 0

        fun refreshMatches() {
            val query = etFind.text?.toString().orEmpty()
            val text = editor.text?.toString().orEmpty()
            if (query.isEmpty()) {
                matchOffsets = emptyList()
                tvMatchCount.text = "0"
                return
            }
            val found = mutableListOf<Int>()
            var pos = text.indexOf(query, 0)
            while (pos >= 0) {
                found.add(pos)
                pos = text.indexOf(query, pos + query.length.coerceAtLeast(1))
            }
            matchOffsets = found
            currentMatchIdx = if (found.isEmpty()) 0 else currentMatchIdx.coerceIn(0, found.lastIndex)
            tvMatchCount.text = if (found.isEmpty()) "0" else "${currentMatchIdx + 1}/${found.size}"
        }

        fun jumpMatch(delta: Int) {
            if (matchOffsets.isEmpty()) return
            currentMatchIdx = ((currentMatchIdx + delta) % matchOffsets.size + matchOffsets.size) % matchOffsets.size
            val start = matchOffsets[currentMatchIdx]
            val queryLen = etFind.text?.length ?: 0
            editor.requestFocus()
            editor.setSelection(start, (start + queryLen).coerceAtMost(editor.length()))
            tvMatchCount.text = "${currentMatchIdx + 1}/${matchOffsets.size}"
        }

        etFind.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = refreshMatches()
        })

        btnFindPrev.setOnClickListener { jumpMatch(-1) }
        btnFindNext.setOnClickListener { jumpMatch(1) }
        btnCloseFind.setOnClickListener { findBar.visibility = View.GONE }

        btnReplaceSingle.setOnClickListener {
            val query = etFind.text?.toString().orEmpty()
            val replacement = etReplace.text?.toString().orEmpty()
            if (query.isEmpty() || matchOffsets.isEmpty()) return@setOnClickListener
            val text = editor.text?.toString().orEmpty()
            val start = matchOffsets[currentMatchIdx.coerceIn(0, matchOffsets.lastIndex)]
            val updated = text.substring(0, start) + replacement + text.substring(start + query.length)
            editorViewModel.updateActiveContent(updated)
            editor.setCodeContent(updated)
            refreshMatches()
        }

        btnReplaceAll.setOnClickListener {
            val query = etFind.text?.toString().orEmpty()
            val replacement = etReplace.text?.toString().orEmpty()
            if (query.isEmpty()) return@setOnClickListener
            editorViewModel.replaceAll(query, replacement)
            refreshMatches()
        }

        lifecycleScope.launch {
            editorViewModel.state.collect { state ->
                val active = state.activeTab
                if (active != null && editor.text?.toString() != active.content) {
                    editor.setCodeContent(active.content)
                    refreshActiveEditorDiagnostics()
                }
            }
        }

        return windowManager.openOrFocusWindow(
            id = "win_editor",
            title = "Code Editor",
            contentView = view,
            initialWidthDp = 360,
            initialHeightDp = 420
        )
    }

    private fun refreshActiveEditorDiagnostics() {
        val active = editorViewModel.state.value.activeTab ?: return
        val rootPath = localWorkspaceManager.localWorkspaceRoot.canonicalPath
        val rel = File(active.filePath).canonicalPath
            .removePrefix(rootPath)
            .trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
        codeEditorView?.setLspDiagnostics(lspDiagnosticManager.markersForFile(rel))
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
            initialHeightDp = 310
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
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        lifecycleScope.launch {
            toolchainViewModel.items.collect { list ->
                adapter.submitList(list)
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

            override fun onCloseWindow() {
                managedWindowRef?.let { windowManager.closeWindow(it) }
                if (floatingAiWorkerView === workerView) floatingAiWorkerView = null
            }

            override fun onOpenFineTune() {
                openFineTuneManager()
            }

            override fun onSendMessage(mode: FloatingAiMode, scope: AiContextScope, prompt: String) {
                val activeTab = editorViewModel.state.value.activeTab
                workerView.setScopeInfo(
                    if (scope == AiContextScope.WHOLE_REPO) "Whole Repo"
                    else (activeTab?.fileName ?: "No file")
                )
                val contextText = when (scope) {
                    AiContextScope.WHOLE_REPO ->
                    "Workspace root: ${localWorkspaceManager.localWorkspaceRoot.name}"
                    AiContextScope.TERMINAL ->
                        "Terminal context: current interactive shell and recent visible output."
                    AiContextScope.CURRENT_FILE ->
                        activeTab?.let {
                        "Active file: ${it.fileName}\n```\n${it.content.take(4000)}\n```"
                    }.orEmpty()
                }
                val fullPrompt = "${mode.systemInstruction}\n\n$contextText\n\nUSER REQUEST:\n$prompt"

                if (activeEndpoint.isBlank()) {
                    workerView.appendAssistantMessage(
                        mode = mode,
                        scope = scope,
                        markdown = "Configure OPENAI_COMPATIBLE_URL in Encrypted Secrets Vault or start Kaggle GPU/TPU Bridge for live streaming.\n\n```kotlin\n// [$modelId · ${mode.label} · ${scope.label}] Ready for: $prompt\nfun generatedHandler() = println(\"Ready\")\n```"
                    )
                    return
                }

                workerView.setModelStatus("$modelId • Streaming...")
                workerView.beginAssistantStream(mode, scope)
                lifecycleScope.launch {
                    aiChatStreamClient.streamChatCompletion(
                        baseEndpointUrl = activeEndpoint,
                        modelId = fineTuneManager.selectedAdapterModelId()
                            ?: "huihui-ai/Qwen2.5-Coder-32B-Instruct-abliterated",
                        userPrompt = fullPrompt,
                        apiKey = secretsVaultManager.getSecret("OPENAI_API_KEY")
                    ).collect { event ->
                        when (event) {
                            is AiStreamEvent.Token -> workerView.appendStreamToken(event.delta)
                            is AiStreamEvent.Completed -> {
                                workerView.setModelStatus("$modelId • Ready")
                                workerView.finishAssistantStream(mode, scope)
                                if (mode == FloatingAiMode.AUTO_RUN) {
                                    val cmd = event.codeBlocks.firstOrNull()?.code?.trim().orEmpty()
                                    if (cmd.isNotBlank()) onRunCodeInTerminal(cmd)
                                }
                            }
                            is AiStreamEvent.Error -> {
                                workerView.setModelStatus("$modelId • Error")
                                workerView.finishAssistantStream(mode, scope)
                                workerView.appendAssistantMessage(mode, scope, "[Error] ${event.message}")
                            }
                        }
                    }
                }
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
        }

        managedWindowRef = windowManager.openOrFocusWindow(
            id = "win_floating_ai_worker",
            title = "AI Chat & Code Writer ✦",
            contentView = workerView,
            initialWidthDp = 345,
            initialHeightDp = 430
        )
        return managedWindowRef!!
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
        updateEditorSymbolBarVisibility()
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

    private suspend fun awaitAiTerminalCommand(command: String): Boolean {
        val decision = CompletableDeferred<Boolean>()
        requestAiTerminalCommand(command, null) { approved ->
            if (!decision.isCompleted) decision.complete(approved)
        }
        return decision.await()
    }

    private fun runApprovedAiTerminalCommand(command: String) {
        val terminalWindow = openTerminalFloatingWindow()
        isTerminalVisible = true
        updateEditorSymbolBarVisibility()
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

    private fun populateCodingSymbolBar(container: LinearLayout, editor: CodeEditorView) {
        val symbols = listOf("{", "}", "(", ")", "[", "]", ";", ":", "=", "<", ">", "/", "\\", "|", "&", "$", "#")
        val density = resources.displayMetrics.density
        symbols.forEach { sym ->
            val btn = TextView(this).apply {
                text = sym
                textSize = 13f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.omni_pure_white))
                setBackgroundResource(R.drawable.bg_window_unfocused)
                setOnClickListener { editor.insertSymbolAtCursor(sym) }
            }
            val lp = LinearLayout.LayoutParams((34 * density).toInt(), (28 * density).toInt()).apply {
                marginEnd = (4 * density).toInt()
            }
            container.addView(btn, lp)
        }
    }

    private fun populateTerminalShortcutBar(container: LinearLayout) {
        val keys = listOf(
            "Ctrl+C", "Ctrl+D", "Ctrl+Z", "Ctrl+L", "Esc", "Tab",
            "Up", "Down", "Left", "Right", "Home", "End",
            "|", "/", "-", "~", "&&", "Run Gradle Check"
        )
        val density = resources.displayMetrics.density
        val divider = View(this).apply {
            setBackgroundColor(getColor(R.color.omni_divider_gray))
        }
        container.addView(
            divider,
            LinearLayout.LayoutParams((1 * density).toInt(), (22 * density).toInt()).apply {
                marginEnd = (5 * density).toInt()
            }
        )
        keys.forEach { key ->
            val button = TextView(this).apply {
                text = key
                textSize = 10f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.omni_pure_white))
                setBackgroundResource(
                    if (key == "Run Gradle Check") R.drawable.bg_window_focused
                    else R.drawable.bg_surface_bordered
                )
                setPadding((8 * density).toInt(), 0, (8 * density).toInt(), 0)
                setOnClickListener {
                    if (key == "Run Gradle Check") {
                        openTerminalFloatingWindow()
                        terminalView?.runCommandInActiveSession("./gradlew assembleDebug")
                    } else {
                        terminalView?.sendVirtualKey(key)
                    }
                }
            }
            container.addView(
                button,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    (26 * density).toInt()
                ).apply { marginEnd = (4 * density).toInt() }
            )
        }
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
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
