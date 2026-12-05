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
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.tabs.TabLayout
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.toolchains.ActiveFileRunner
import com.omnicodespace.ide.security.SecretRedactor
import com.omnicodespace.ide.terminal.AnsiColorParser
import com.omnicodespace.ide.terminal.TerminalSessionManager
import com.omnicodespace.ide.ui.editor.OmniCodingKeyboardView
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID

/**
 * Custom Native Android Terminal Emulator View (XML + RecyclerView + Java TerminalSessionManager).
 * Layout stack (top to bottom):
 * 1) Terminal Header Bar (`Terminal /system/bin/sh` + session tabs)
 * 2) ANSI Output Stream RecyclerView with an inline `omni:local$ ` prompt row
 */
class NativeTerminalView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    data class CommandResult(val output: String, val exitCode: Int)

    private data class CommandCapture(
        val sessionId: String,
        val marker: String,
        val output: StringBuilder,
        val onComplete: (CommandResult) -> Unit
    )

    private data class PendingTerminalLine(
        val sessionId: String,
        val line: String,
        val styled: SpannableStringBuilder,
        val isError: Boolean,
        val exitCode: Int? = null
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tabLayout: TabLayout
    private val btnNewSession: TextView
    private val recyclerView: RecyclerView
    private val codingKeyboard: OmniCodingKeyboardView
    private var etInput: EditText? = null

    private val sessionBuffers = LinkedHashMap<String, MutableList<SpannableStringBuilder>>()
    private val sessionBufferCharacters = mutableMapOf<String, Int>()
    private val sessionOrder = mutableListOf<String>()
    private var activeSessionId: String? = null
    private var sessionManager: TerminalSessionManager? = null
    private var commandPermissionCard: LinearLayout? = null
    private var commandCapture: CommandCapture? = null
    private val maxCapturedOutput = 32_768
    private val pendingLines = ConcurrentLinkedQueue<PendingTerminalLine>()
    private val pendingLineCount = AtomicInteger()
    private val droppedLineCount = AtomicLong()
    private val flushScheduled = AtomicBoolean()
    private val flushOutputRunnable = Runnable { flushPendingOutput() }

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
        codingKeyboard = findViewById(R.id.terminalCodingKeyboard)
        recyclerView.layoutManager = LinearLayoutManager(context).apply {
            stackFromEnd = false
        }
        recyclerView.adapter = lineAdapter

        setupPinchToZoom()
        setupInputHandlers()
    }

    fun attachSessionManager(manager: TerminalSessionManager) {
        if (this.sessionManager != null) return
        this.sessionManager = manager
        spawnNewSession()
    }

    fun spawnNewSession() {
        val manager = sessionManager ?: return
        if (sessionOrder.size >= MAX_TERMINAL_SESSIONS) {
            Toast.makeText(context, "Close a terminal session before creating another.", Toast.LENGTH_SHORT).show()
            return
        }
        val index = sessionOrder.size + 1
        val title = "sh-$index"

        try {
            val session = manager.createSession(title, object : TerminalSessionManager.SessionListener {
                override fun onOutput(sessionId: String, line: String, isError: Boolean) {
                    val safeLine = line.take(MAX_TERMINAL_LINE_CHARS)
                    enqueueOutput(PendingTerminalLine(
                        sessionId,
                        safeLine,
                        AnsiColorParser.parse(safeLine, isError),
                        isError
                    ))
                }

                override fun onSessionExited(sessionId: String, exitCode: Int) {
                    val line = "[Session exited with code $exitCode]"
                    enqueueOutput(PendingTerminalLine(
                        sessionId,
                        line,
                        AnsiColorParser.parse(line, exitCode != 0),
                        exitCode != 0,
                        exitCode
                    ))
                }
            })

            val welcomeLine =
                AnsiColorParser.parse("\u001B[36mOmniCodespace Linux Shell [$title] ready · /files/workspaces/local\u001B[0m", false)
            sessionBuffers[session.id] = mutableListOf(welcomeLine)
            sessionBufferCharacters[session.id] = welcomeLine.length
            sessionOrder.add(session.id)

            val tab = tabLayout.newTab().setText(title).setTag(session.id)
            tabLayout.addTab(tab, true)
            switchToSession(session.id)
        } catch (e: Exception) {
            Toast.makeText(context, "Shell launch error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val MAX_SCROLLBACK_LINES = 5_000
        const val MAX_SCROLLBACK_CHARACTERS = 1_000_000
        const val MAX_PENDING_LINES = 1_000
        const val MAX_LINES_PER_FRAME = 400
        const val MAX_TERMINAL_LINE_CHARS = 4_096
        const val MAX_TERMINAL_SESSIONS = 4
        const val MAX_COMMAND_HISTORY = 500
        const val OUTPUT_FRAME_DELAY_MS = 16L
    }

    fun runCommandInActiveSession(command: String) {
        sendCommandInActiveSession(command, command)
    }

    fun runCommandAndCapture(
        command: String,
        onComplete: (CommandResult) -> Unit
    ): Boolean {
        val sid = activeSessionId ?: return false
        if (commandCapture != null || sessionManager == null) return false
        val marker = "__OMNI_AI_EXIT_${UUID.randomUUID()}__"
        commandCapture = CommandCapture(sid, marker, StringBuilder(), onComplete)
        val wrappedCommand =
            "{\n$command\n}; __omni_ai_status=\$?; printf '\\n$marker:%s\\n' \"\$__omni_ai_status\""
        sendCommandInActiveSession(wrappedCommand, command, allowClear = false)
        return activeSessionId == sid
    }

    fun cancelCommandCapture() {
        commandCapture = null
    }

    private fun sendCommandInActiveSession(
        command: String,
        displayedCommand: String,
        allowClear: Boolean = true
    ) {
        val sid = activeSessionId ?: return
        val trimmed = displayedCommand.trim()
        if (allowClear && trimmed == "clear") {
            clearSessionOutput(sid)
            lineAdapter.submitLines(emptyList())
            return
        }
        if (trimmed.isNotEmpty()) {
            commandHistory.add(trimmed)
            if (commandHistory.size > MAX_COMMAND_HISTORY) commandHistory.removeAt(0)
            historyIndex = -1
        }
        val safePreview = SecretRedactor.redact(displayedCommand)
        appendLine(sid, AnsiColorParser.parse("\u001B[1;37m$ $safePreview\u001B[0m", false))
        sessionManager?.sendCommand(sid, command)
    }

    private fun captureCommandOutput(sessionId: String, line: String) {
        val capture = commandCapture ?: return
        if (capture.sessionId != sessionId) return
        val markerIndex = line.indexOf(capture.marker)
        if (markerIndex < 0) {
            capture.output.append(line).append('\n')
            if (capture.output.length > maxCapturedOutput) {
                capture.output.delete(0, capture.output.length - maxCapturedOutput)
            }
            return
        }

        capture.output.append(line.substring(0, markerIndex))
        val exitCode = Regex("${Regex.escape(capture.marker)}:(-?\\d+)")
            .find(line.substring(markerIndex))
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        commandCapture = null
        if (exitCode == null) {
            capture.onComplete(CommandResult(capture.output.toString(), -1))
        } else {
            capture.onComplete(CommandResult(capture.output.toString().trimEnd(), exitCode))
        }
    }

    fun sendVirtualKey(label: String) = handleVirtualKey(label)

    fun showCommandPermission(
        command: String,
        onAllow: (Boolean) -> Unit,
        onDeny: () -> Unit
    ) {
        clearCommandPermission()
        val density = resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_command_permission)
            setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
        }
        val commandView = TextView(context).apply {
            text = "AI terminal command:\n${SecretRedactor.redact(command)}"
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextColor(context.getColor(R.color.omni_pure_white))
            setTextIsSelectable(true)
        }
        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
        }
        fun action(label: String, always: Boolean? = null, deny: Boolean = false): TextView =
            TextView(context).apply {
                text = label
                typeface = Typeface.MONOSPACE
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.omni_pure_white))
                setBackgroundResource(if (always == false) R.drawable.bg_white_button else R.drawable.bg_window_unfocused)
                if (always == false) setTextColor(context.getColor(R.color.omni_pitch_black))
                setPadding((7 * density).toInt(), (5 * density).toInt(), (7 * density).toInt(), (5 * density).toInt())
                setOnClickListener {
                    if (deny) onDeny() else onAllow(always == true)
                }
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (4 * density).toInt()
                }
            }
        actions.addView(action("Allow & Run", always = false))
        actions.addView(action("Allow Always for Session", always = true))
        actions.addView(action("Deny", deny = true))
        card.addView(commandView)
        card.addView(actions)
        addView(card, 1, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        commandPermissionCard = card
    }

    fun clearCommandPermission() {
        commandPermissionCard?.let { removeView(it) }
        commandPermissionCard = null
    }

    private fun switchToSession(sessionId: String) {
        activeSessionId = sessionId
        historyIndex = -1
        val lines = sessionBuffers[sessionId] ?: mutableListOf()
        lineAdapter.submitLines(lines)
        recyclerView.scrollToPosition(lineAdapter.itemCount - 1)
    }

    private fun enqueueOutput(line: PendingTerminalLine) {
        if (pendingLineCount.incrementAndGet() > MAX_PENDING_LINES) {
            pendingLineCount.decrementAndGet()
            droppedLineCount.incrementAndGet()
            return
        }
        pendingLines.add(line)
        scheduleOutputFlush()
    }

    private fun scheduleOutputFlush() {
        if (flushScheduled.compareAndSet(false, true)) {
            mainHandler.postDelayed(flushOutputRunnable, OUTPUT_FRAME_DELAY_MS)
        }
    }

    private fun flushPendingOutput() {
        var activeChanged = false
        var processed = 0
        while (processed < MAX_LINES_PER_FRAME) {
            val event = pendingLines.poll() ?: break
            pendingLineCount.decrementAndGet()
            appendLine(event.sessionId, event.styled, notifyUi = false)
            if (event.exitCode == null) {
                onLiveOutputLine?.invoke(event.line)
                captureCommandOutput(event.sessionId, event.line)
                if (event.isError) {
                    ActiveFileRunner.extractErrorLineNumber(event.line)?.let { errLine ->
                        onErrorLineDetected?.invoke(errLine)
                    }
                }
            }
            if (event.sessionId == activeSessionId) activeChanged = true
            processed++
        }
        val dropped = droppedLineCount.getAndSet(0)
        if (dropped > 0) {
            val sid = activeSessionId
            if (sid != null) {
                appendLine(
                    sid,
                    AnsiColorParser.parse("[Dropped $dropped terminal output line(s) under load]", true),
                    notifyUi = false
                )
                activeChanged = true
            }
        }
        if (activeChanged) {
            lineAdapter.submitLines(sessionBuffers[activeSessionId] ?: emptyList())
            recyclerView.scrollToPosition(lineAdapter.itemCount - 1)
        }
        flushScheduled.set(false)
        if (pendingLines.isNotEmpty() || droppedLineCount.get() > 0) scheduleOutputFlush()
    }

    private fun appendLine(sessionId: String, styled: SpannableStringBuilder, notifyUi: Boolean = true) {
        val buffer = sessionBuffers.getOrPut(sessionId) { mutableListOf() }
        buffer.add(styled)
        var retainedCharacters = (sessionBufferCharacters[sessionId] ?: 0) + styled.length
        var removeCount = 0
        while (buffer.size - removeCount > MAX_SCROLLBACK_LINES ||
            retainedCharacters > MAX_SCROLLBACK_CHARACTERS
        ) {
            retainedCharacters -= buffer[removeCount].length
            removeCount++
        }
        if (removeCount > 0) {
            buffer.subList(0, removeCount).clear()
        }
        sessionBufferCharacters[sessionId] = retainedCharacters
        if (notifyUi && sessionId == activeSessionId) {
            lineAdapter.submitLines(buffer)
            recyclerView.scrollToPosition(lineAdapter.itemCount - 1)
        }
    }

    private fun clearSessionOutput(sessionId: String) {
        sessionBuffers[sessionId]?.clear()
        sessionBufferCharacters[sessionId] = 0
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

    }

    private fun setupPromptInput(input: EditText) {
        etInput = input
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                submitPrompt(input)
                true
            } else {
                false
            }
        }
        input.showSoftInputOnFocus = false
        codingKeyboard.setTargetEditor(input)
        codingKeyboard.onEnter = { submitPrompt(input) }
        codingKeyboard.onHideKeyboard = { codingKeyboard.visibility = View.GONE }
        codingKeyboard.onSystemKeyboard = {
            codingKeyboard.visibility = View.GONE
            input.requestFocus()
            ViewCompat.getWindowInsetsController(input)?.show(WindowInsetsCompat.Type.ime())
        }
        input.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) showCodingKeyboard(input)
        }
        input.setOnClickListener { showCodingKeyboard(input) }
    }

    private fun submitPrompt(input: EditText) {
        val cmd = input.text?.toString().orEmpty()
        input.setText("")
        if (cmd.isNotBlank()) runCommandInActiveSession(cmd)
    }

    private fun showCodingKeyboard(input: EditText) {
        input.showSoftInputOnFocus = false
        ViewCompat.getWindowInsetsController(input)?.hide(WindowInsetsCompat.Type.ime())
        codingKeyboard.showSmoothly()
        input.requestFocus()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPinchToZoom() {
        var touchDownX = 0f
        var touchDownY = 0f
        val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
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
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.x
                    touchDownY = event.y
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val dx = event.x - touchDownX
                    val dy = event.y - touchDownY
                    if (!scaleDetector.isInProgress && dx * dx + dy * dy < touchSlop * touchSlop) {
                        etInput?.let(::showCodingKeyboard)
                    }
                }
            }
            false
        }
    }

    private fun handleVirtualKey(label: String) {
        val sid = activeSessionId ?: return
        val input = etInput ?: return
        when (label) {
            "Ctrl+C" -> {
                input.setText("")
                sessionManager?.sendRawKey(sid, "\u0003")
                appendLine(sid, AnsiColorParser.parse("^C", true))
            }
            "Ctrl+D" -> sessionManager?.sendRawKey(sid, "\u0004")
            "Ctrl+Z" -> sessionManager?.sendRawKey(sid, "\u001A")
            "Ctrl+L" -> {
                clearSessionOutput(sid)
                lineAdapter.submitLines(emptyList())
            }
            "Esc" -> {
                input.setText("")
                sessionManager?.sendRawKey(sid, "\u001B")
            }
            "Tab" -> sessionManager?.sendRawKey(sid, "\t")
            "Up" -> {
                if (commandHistory.isNotEmpty()) {
                    historyIndex = if (historyIndex == -1) commandHistory.lastIndex else (historyIndex - 1).coerceAtLeast(0)
                    input.setText(commandHistory[historyIndex])
                    input.setSelection(input.text?.length ?: 0)
                } else {
                    sessionManager?.sendRawKey(sid, "\u001B[A")
                }
            }
            "Down" -> {
                if (historyIndex != -1) {
                    if (historyIndex >= commandHistory.lastIndex) {
                        historyIndex = -1
                        input.setText("")
                    } else {
                        historyIndex++
                        input.setText(commandHistory[historyIndex])
                        input.setSelection(input.text?.length ?: 0)
                    }
                } else {
                    sessionManager?.sendRawKey(sid, "\u001B[B")
                }
            }
            "Left" -> {
                val pos = (input.selectionStart - 1).coerceAtLeast(0)
                input.setSelection(pos)
            }
            "Right" -> {
                val pos = (input.selectionStart + 1).coerceAtMost(input.text?.length ?: 0)
                input.setSelection(pos)
            }
            "Home" -> input.setSelection(0)
            "End" -> input.setSelection(input.text?.length ?: 0)
            "|", "/", "-", "~" -> insertIntoInput(label)
            "&&" -> insertIntoInput(" && ")
            "Run Gradle Check" -> runCommandInActiveSession("./gradlew assembleDebug")
        }
    }

    private fun insertIntoInput(token: String) {
        val input = etInput ?: return
        val pos = input.selectionStart.coerceAtLeast(0)
        input.text?.insert(pos, token)
        input.requestFocus()
    }

    private inner class TerminalLineAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val viewTypeOutput = 0
        private val viewTypePrompt = 1
        private var items: List<SpannableStringBuilder> = emptyList()
        private var currentSp = fontSizeSp

        @SuppressLint("NotifyDataSetChanged")
        fun submitLines(newLines: List<SpannableStringBuilder>) {
            items = newLines
            notifyDataSetChanged()
        }

        @SuppressLint("NotifyDataSetChanged")
        fun updateFontSize(sp: Float) {
            currentSp = sp
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int =
            if (position == items.size) viewTypePrompt else viewTypeOutput

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == viewTypePrompt) {
                val row = inflater.inflate(R.layout.item_terminal_prompt, parent, false)
                val input = row.findViewById<EditText>(R.id.etTerminalInput)
                setupPromptInput(input)
                PromptVH(row)
            } else {
                val tv = inflater.inflate(R.layout.item_terminal_line, parent, false) as TextView
                LineVH(tv)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is LineVH) {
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
        }

        override fun getItemCount(): Int = items.size + 1

        inner class LineVH(val textView: TextView) : RecyclerView.ViewHolder(textView)
        inner class PromptVH(itemView: View) : RecyclerView.ViewHolder(itemView)
    }
}
