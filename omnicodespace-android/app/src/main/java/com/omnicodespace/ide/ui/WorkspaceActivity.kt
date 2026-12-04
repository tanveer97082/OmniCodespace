package com.omnicodespace.ide.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Typeface
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.toolchains.ActiveFileRunner
import com.omnicodespace.ide.terminal.TerminalForegroundService
import com.omnicodespace.ide.ui.auth.AuthUiState
import com.omnicodespace.ide.ui.auth.AuthViewModel
import com.omnicodespace.ide.ui.editor.CodeEditorView
import com.omnicodespace.ide.ui.editor.EditorViewModel
import com.omnicodespace.ide.ui.explorer.ExplorerAdapter
import com.omnicodespace.ide.ui.explorer.WorkspaceViewModel
import com.omnicodespace.ide.ui.terminal.NativeTerminalView
import com.omnicodespace.ide.ui.toolchains.ToolchainAdapter
import com.omnicodespace.ide.ui.toolchains.ToolchainViewModel
import com.omnicodespace.ide.ui.window.FloatingWindowManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.io.File

/**
 * Phase 2 Pure Native Android XML + Kotlin + Java Multi-Window Workspace Activity.
 * Zero Jetpack Compose, zero WebView wrappers.
 */
@AndroidEntryPoint
class WorkspaceActivity : AppCompatActivity() {

    private val authViewModel: AuthViewModel by viewModels()
    private val workspaceViewModel: WorkspaceViewModel by viewModels()
    private val editorViewModel: EditorViewModel by viewModels()
    private val toolchainViewModel: ToolchainViewModel by viewModels()

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var windowManager: FloatingWindowManager
    private lateinit var btnSyncCloud: TextView

    private var codeEditorView: CodeEditorView? = null
    private var editorTabLayout: TabLayout? = null
    private var terminalView: NativeTerminalView? = null
    private var outputBodyView: TextView? = null

    private var terminalService: TerminalForegroundService? = null
    private var serviceBound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? TerminalForegroundService.LocalBinder ?: return
            terminalService = binder.getService()
            serviceBound = true
            terminalView?.attachSessionManager(binder.getService().sessionManager)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceBound = false
            terminalService = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        setContentView(R.layout.activity_workspace)

        drawerLayout = findViewById(R.id.workspaceDrawerLayout)
        val floatingRoot = findViewById<FrameLayout>(R.id.floatingWindowContainer)
        val taskDock = findViewById<LinearLayout>(R.id.taskDockContainer)
        btnSyncCloud = findViewById(R.id.btnSyncCloud)

        windowManager = FloatingWindowManager(this, floatingRoot, taskDock)

        startAndBindTerminalService()
        setupTopBarActions()
        setupExplorerDrawer()
        observeAuthAndSyncButton()

        // Launch default simultaneous Editor + Terminal split windows once container is measured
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
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        super.onDestroy()
    }

    private fun startAndBindTerminalService() {
        val intent = Intent(this, TerminalForegroundService::class.java)
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private fun setupTopBarActions() {
        findViewById<View>(R.id.btnToggleDrawer).setOnClickListener {
            if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.closeDrawer(GravityCompat.START)
            } else {
                drawerLayout.openDrawer(GravityCompat.START)
            }
        }
        findViewById<View>(R.id.btnOpenEditorWindow).setOnClickListener { openEditorFloatingWindow() }
        findViewById<View>(R.id.btnOpenTerminalWindow).setOnClickListener { openTerminalFloatingWindow() }
        findViewById<View>(R.id.btnOpenToolchainWindow).setOnClickListener { openToolchainsFloatingWindow() }
        findViewById<View>(R.id.btnOpenOutputWindow).setOnClickListener { openOutputFloatingWindow() }

        btnSyncCloud.setOnClickListener {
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
    }

    private fun observeAuthAndSyncButton() {
        lifecycleScope.launch {
            authViewModel.uiState.collect { state ->
                btnSyncCloud.text = when (state) {
                    is AuthUiState.LocalMode -> "Sync / Cloud"
                    is AuthUiState.Authenticated -> if (state.githubConnected) "Push GitHub" else "Link GitHub"
                    else -> "Sync"
                }
            }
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
        val view = LayoutInflater.from(this).inflate(R.layout.view_code_editor, null)
        val tabLayout = view.findViewById<TabLayout>(R.id.editorTabLayout)
        val editor = view.findViewById<CodeEditorView>(R.id.codeEditorView)
        val symbolContainer = view.findViewById<LinearLayout>(R.id.symbolShortcutContainer)
        val btnSave = view.findViewById<View>(R.id.btnEditorSave)
        val btnRun = view.findViewById<View>(R.id.btnRunActiveFile)

        codeEditorView = editor
        editorTabLayout = tabLayout

        populateCodingSymbolBar(symbolContainer, editor)

        editor.onTextModified = { updated ->
            editorViewModel.updateActiveContent(updated)
        }

        btnSave.setOnClickListener {
            editorViewModel.saveActiveFile()
            workspaceViewModel.refreshTree()
            Toast.makeText(this, "Saved active file", Toast.LENGTH_SHORT).show()
        }

        btnRun.setOnClickListener { runActiveFileInFloatingTerminal() }

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                editorViewModel.selectTab(tab.position)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        lifecycleScope.launch {
            editorViewModel.state.collect { state ->
                if (tabLayout.tabCount != state.tabs.size) {
                    tabLayout.removeAllTabs()
                    state.tabs.forEachIndexed { idx, tabData ->
                        val tab = tabLayout.newTab().setText(tabData.fileName)
                        tabLayout.addTab(tab, idx == state.activeTabIndex)
                    }
                }
                val active = state.activeTab
                if (active != null && editor.text?.toString() != active.content) {
                    editor.setCodeContent(active.content)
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
            initialHeightDp = 300
        )
    }

    private fun openToolchainsFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.activity_toolchains, null)
        val rv = view.findViewById<RecyclerView>(R.id.rvToolchains)
        val adapter = ToolchainAdapter(
            onInstallClick = { spec ->
                toolchainViewModel.installToolchain(spec) {
                    // Automatically export updated PATH into every running terminal session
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

    private fun openOutputFloatingWindow(): FloatingWindowManager.ManagedWindow {
        val view = LayoutInflater.from(this).inflate(R.layout.view_output_agent, null)
        val tvBody = view.findViewById<TextView>(R.id.tvLiveOutputBody)
        outputBodyView = tvBody
        view.findViewById<View>(R.id.btnClearOutput).setOnClickListener {
            tvBody.text = ""
        }

        return windowManager.openOrFocusWindow(
            id = "win_output",
            title = "Agent & Live Output",
            contentView = view,
            initialWidthDp = 330,
            initialHeightDp = 300
        )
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

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
