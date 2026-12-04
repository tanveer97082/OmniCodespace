package com.omnicodespace.ide.ui.terminal

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.toolchains.ActiveFileRunner
import com.omnicodespace.ide.terminal.AnsiColorParser
import com.omnicodespace.ide.terminal.TerminalSessionManager

/**
 * Custom Native Android Terminal Emulator View (XML + RecyclerView + Java TerminalSessionManager).
 * Layout stack (top to bottom):
 * 1) Terminal Header Bar (`Terminal /system/bin/sh` + session tabs)
 * 2) Expanded Horizontally Scrollable Shortcut Bar (Ctrl+C, Ctrl+D, Ctrl+Z, Ctrl+L, Esc, Tab,
 *    Up, Down, Left, Right, Home, End, |, /, -, ~, &&, Run Gradle Check)
 * 3) Top-Positioned Command Input Prompt Row (`omni:local$ `)
 * 4) ANSI Output Stream RecyclerView
 */
class NativeTerminalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tabLayout: TabLayout
    private val btnNewSession: TextView
    private val recyclerView: RecyclerView
    private val etInput: EditText
    private val virtualKeysContainer: LinearLayout

    private val sessionBuffers = LinkedHashMap<String, MutableList<SpannableStringBuilder>>()
    private val sessionOrder = mutableListOf<String>()
    private var activeSessionId: String? = null
    private var sessionManager: TerminalSessionManager? = null

    private val commandHistory = mutableListOf<String>()
    private var historyIndex = -1
    private var fontSizeSp = 12f

    var onErrorLineDetected: ((Int) -> Unit)? = null
    var onLiveOutputLine: ((String) -> Unit)? = null

    private val lineAdapter = TerminalLineAdapter()

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_terminal, this, true)

        tabLayout = findViewById(R.id.terminalTabLayout)
        btnNewSession = findViewById(R.id.btnNewTerminalSession)
        recyclerView = findViewById(R.id.rvTerminalOutput)
        etInput = findViewById(R.id.etTerminalInput)
        virtualKeysContainer = findViewById(R.id.terminalVirtualKeysContainer)

        recyclerView.layoutManager = LinearLayoutManager(context).apply {
            stackFromEnd = false
        }
        recyclerView.adapter = lineAdapter

        setupPinchToZoom()
        setupVirtualKeyBar()
        setupInputHandlers()
    }

    fun attachSessionManager(manager: TerminalSessionManager) {
        if (this.sessionManager != null) return
        this.sessionManager = manager
        spawnNewSession()
    }

    fun spawnNewSession() {
        val manager = sessionManager ?: return
        val index = sessionOrder.size + 1
        val title = "sh-$index"

        try {
            val session = manager.createSession(title, object : TerminalSessionManager.SessionListener {
                override fun onOutput(sessionId: String, line: String, isError: Boolean) {
                    val parsed = AnsiColorParser.parse(line, isError)
                    mainHandler.post {
                        appendLine(sessionId, parsed)
                        onLiveOutputLine?.invoke(line)
                        if (isError) {
                            ActiveFileRunner.extractErrorLineNumber(line)?.let { errLine ->
                                onErrorLineDetected?.invoke(errLine)
                            }
                        }
                    }
                }

                override fun onSessionExited(sessionId: String, exitCode: Int) {
                    mainHandler.post {
                        appendLine(
                            sessionId,
                            AnsiColorParser.parse("[Session exited with code $exitCode]", exitCode != 0)
                        )
                    }
                }
            })

            sessionBuffers[session.id] = mutableListOf(
                AnsiColorParser.parse("\u001B[36mOmniCodespace Linux Shell [$title] ready · /files/workspaces/local\u001B[0m", false)
            )
            sessionOrder.add(session.id)

            val tab = tabLayout.newTab().setText(title).setTag(session.id)
            tabLayout.addTab(tab, true)
            switchToSession(session.id)
        } catch (e: Exception) {
            Toast.makeText(context, "Shell launch error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun runCommandInActiveSession(command: String) {
        val sid = activeSessionId ?: return
        val trimmed = command.trim()
        if (trimmed == "clear") {
            sessionBuffers[sid]?.clear()
            lineAdapter.submitLines(emptyList())
            return
        }
        if (trimmed.isNotEmpty()) {
            commandHistory.add(trimmed)
            historyIndex = -1
        }
        appendLine(sid, AnsiColorParser.parse("\u001B[1;37m$ $command\u001B[0m", false))
        sessionManager?.sendCommand(sid, command)
    }

    private fun switchToSession(sessionId: String) {
        activeSessionId = sessionId
        historyIndex = -1
        val lines = sessionBuffers[sessionId] ?: mutableListOf()
        lineAdapter.submitLines(lines)
        if (lines.isNotEmpty()) {
            recyclerView.scrollToPosition(lines.lastIndex)
        }
    }

    private fun appendLine(sessionId: String, styled: SpannableStringBuilder) {
        val buffer = sessionBuffers.getOrPut(sessionId) { mutableListOf() }
        buffer.add(styled)
        if (buffer.size > 1000) buffer.removeAt(0)
        if (sessionId == activeSessionId) {
            lineAdapter.submitLines(buffer)
            recyclerView.scrollToPosition(buffer.lastIndex)
        }
    }

    private fun setupInputHandlers() {
        btnNewSession.setOnClickListener { spawnNewSession() }

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val sid = tab.tag as? String ?: return
                switchToSession(sid)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        etInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                val cmd = etInput.text?.toString().orEmpty()
                etInput.setText("")
                if (cmd.isNotBlank()) runCommandInActiveSession(cmd)
                true
            } else {
                false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPinchToZoom() {
        val scaleDetector = ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    fontSizeSp = (fontSizeSp * detector.scaleFactor).coerceIn(8f, 24f)
                    lineAdapter.updateFontSize(fontSizeSp)
                    return true
                }
            }
        )
        recyclerView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            false
        }
    }

    private fun setupVirtualKeyBar() {
        val keys = listOf(
            "Ctrl+C", "Ctrl+D", "Ctrl+Z", "Ctrl+L",
            "Esc", "Tab",
            "Up", "Down", "Left", "Right",
            "Home", "End",
            "|", "/", "-", "~", "&&",
            "Run Gradle Check"
        )
        val density = resources.displayMetrics.density

        keys.forEach { keyLabel ->
            val keyView = TextView(context).apply {
                text = keyLabel
                textSize = 11f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.omni_pure_white))
                setBackgroundResource(
                    if (keyLabel == "Run Gradle Check") R.drawable.bg_window_focused
                    else R.drawable.bg_surface_bordered
                )
                setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
                setOnClickListener { handleVirtualKey(keyLabel) }
            }
            val lp = LayoutParams(LayoutParams.WRAP_CONTENT, (26 * density).toInt()).apply {
                marginEnd = (6 * density).toInt()
            }
            virtualKeysContainer.addView(keyView, lp)
        }
    }

    private fun handleVirtualKey(label: String) {
        val sid = activeSessionId ?: return
        when (label) {
            "Ctrl+C" -> {
                etInput.setText("")
                sessionManager?.sendRawKey(sid, "\u0003")
                appendLine(sid, AnsiColorParser.parse("^C", true))
            }
            "Ctrl+D" -> sessionManager?.sendRawKey(sid, "\u0004")
            "Ctrl+Z" -> sessionManager?.sendRawKey(sid, "\u001A")
            "Ctrl+L" -> {
                sessionBuffers[sid]?.clear()
                lineAdapter.submitLines(emptyList())
            }
            "Esc" -> {
                etInput.setText("")
                sessionManager?.sendRawKey(sid, "\u001B")
            }
            "Tab" -> sessionManager?.sendRawKey(sid, "\t")
            "Up" -> {
                if (commandHistory.isNotEmpty()) {
                    historyIndex = if (historyIndex == -1) commandHistory.lastIndex else (historyIndex - 1).coerceAtLeast(0)
                    etInput.setText(commandHistory[historyIndex])
                    etInput.setSelection(etInput.text?.length ?: 0)
                } else {
                    sessionManager?.sendRawKey(sid, "\u001B[A")
                }
            }
            "Down" -> {
                if (historyIndex != -1) {
                    if (historyIndex >= commandHistory.lastIndex) {
                        historyIndex = -1
                        etInput.setText("")
                    } else {
                        historyIndex++
                        etInput.setText(commandHistory[historyIndex])
                        etInput.setSelection(etInput.text?.length ?: 0)
                    }
                } else {
                    sessionManager?.sendRawKey(sid, "\u001B[B")
                }
            }
            "Left" -> {
                val pos = (etInput.selectionStart - 1).coerceAtLeast(0)
                etInput.setSelection(pos)
            }
            "Right" -> {
                val pos = (etInput.selectionStart + 1).coerceAtMost(etInput.text?.length ?: 0)
                etInput.setSelection(pos)
            }
            "Home" -> etInput.setSelection(0)
            "End" -> etInput.setSelection(etInput.text?.length ?: 0)
            "|", "/", "-", "~" -> insertIntoInput(label)
            "&&" -> insertIntoInput(" && ")
            "Run Gradle Check" -> runCommandInActiveSession("./gradlew assembleDebug")
        }
    }

    private fun insertIntoInput(token: String) {
        val pos = etInput.selectionStart.coerceAtLeast(0)
        etInput.text?.insert(pos, token)
        etInput.requestFocus()
    }

    private inner class TerminalLineAdapter : RecyclerView.Adapter<TerminalLineAdapter.LineVH>() {
        private var items: List<SpannableStringBuilder> = emptyList()
        private var currentSp = fontSizeSp

        @SuppressLint("NotifyDataSetChanged")
        fun submitLines(newLines: List<SpannableStringBuilder>) {
            items = newLines.toList()
            notifyDataSetChanged()
        }

        @SuppressLint("NotifyDataSetChanged")
        fun updateFontSize(sp: Float) {
            currentSp = sp
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LineVH {
            val tv = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_terminal_line, parent, false) as TextView
            return LineVH(tv)
        }

        override fun onBindViewHolder(holder: LineVH, position: Int) {
            val line = items[position]
            holder.textView.text = line
            holder.textView.textSize = currentSp
            holder.textView.setOnLongClickListener {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("terminal_line", line.toString()))
                Toast.makeText(context, "Copied terminal line", Toast.LENGTH_SHORT).show()
                true
            }
        }

        override fun getItemCount(): Int = items.size

        inner class LineVH(val textView: TextView) : RecyclerView.ViewHolder(textView)
    }
}
