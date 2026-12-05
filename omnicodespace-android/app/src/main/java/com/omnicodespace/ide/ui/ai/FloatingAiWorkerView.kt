package com.omnicodespace.ide.ui.ai

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.omnicodespace.ide.R

enum class FloatingAiMode(val label: String, val systemInstruction: String) {
    CHAT(
        "Chat",
        "Answer concisely as a senior systems and Android engineer. Include fenced code blocks when helpful."
    ),
    WRITE_CODE(
        "Write Code",
        "Write clean, production-ready code matching the active file's language and style. Return code in a fenced block."
    ),
    FIX_ERROR(
        "Fix Error",
        "Diagnose bugs, syntax errors, and compiler issues. Return the corrected code in a fenced block."
    ),
    AUTO_RUN(
        "Auto-Run",
        "Output safe, exact shell commands in a ```bash block to execute, test, or build inside the native Android PTY terminal."
    )
}

enum class AiContextScope(val label: String) {
    CURRENT_FILE("@file"),
    WHOLE_REPO("@workspace"),
    TERMINAL("@terminal")
}

/**
 * Pure Native Android XML/Kotlin Conversational Floating AI Chat & Code Writer Window.
 * Renders syntax-highlighted code blocks with one-tap [Apply to Editor] and [Run in Terminal] buttons
 * on every generated AI code block, plus sticky @CurrentFile / @WholeRepo bottom input.
 */
class FloatingAiWorkerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    interface Listener {
        fun onMinimizeToBubble()
        fun onMaximizeWindow()
        fun onCloseWindow()
        fun onOpenFineTune()
        fun onSendMessage(mode: FloatingAiMode, scope: AiContextScope, prompt: String)
        fun onApplyCodeToEditor(code: String)
        fun onRunCodeInTerminal(code: String)
    }

    private val tvModelStatus: TextView
    private val tvScopeInfo: TextView
    private val etPrompt: EditText
    private val svChatStream: ScrollView
    private val llChatStream: LinearLayout
    private val modePills: Map<FloatingAiMode, TextView>
    private val scopePills: Map<AiContextScope, TextView>

    private var activeStreamingTextView: TextView? = null
    private var terminalPermissionCard: View? = null
    private val streamingBuffer = StringBuilder()

    var activeMode: FloatingAiMode = FloatingAiMode.WRITE_CODE
        private set

    var activeScope: AiContextScope = AiContextScope.CURRENT_FILE
        private set

    var listener: Listener? = null

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.layout_floating_ai_worker, this, true)

        tvModelStatus = findViewById(R.id.tvAiWorkerModelStatus)
        tvScopeInfo = findViewById(R.id.tvAiScopeInfo)
        etPrompt = findViewById(R.id.etAiWorkerPrompt)
        svChatStream = findViewById(R.id.svAiChatStream)
        llChatStream = findViewById(R.id.llAiChatStream)

        modePills = mapOf(
            FloatingAiMode.CHAT to findViewById(R.id.pillModeChat),
            FloatingAiMode.WRITE_CODE to findViewById(R.id.pillModeWriteCode),
            FloatingAiMode.FIX_ERROR to findViewById(R.id.pillModeFixError),
            FloatingAiMode.AUTO_RUN to findViewById(R.id.pillModeAutoRun)
        )
        modePills.forEach { (m, tv) -> tv.setOnClickListener { selectMode(m) } }
        selectMode(FloatingAiMode.WRITE_CODE)

        scopePills = mapOf(
            AiContextScope.CURRENT_FILE to findViewById(R.id.pillScopeCurrentFile),
            AiContextScope.WHOLE_REPO to findViewById(R.id.pillScopeWholeRepo),
            AiContextScope.TERMINAL to findViewById(R.id.pillScopeTerminal)
        )
        scopePills.forEach { (sc, tv) -> tv.setOnClickListener { selectScope(sc) } }
        selectScope(AiContextScope.CURRENT_FILE)

        findViewById<View>(R.id.btnAiWorkerMinimizeBubble).setOnClickListener {
            listener?.onMinimizeToBubble()
        }
        findViewById<View>(R.id.btnAiWorkerMaximize).setOnClickListener {
            listener?.onMaximizeWindow()
        }
        findViewById<View>(R.id.btnAiWorkerClose).setOnClickListener {
            listener?.onCloseWindow()
        }
        findViewById<View>(R.id.btnAiWorkerFineTune).setOnClickListener {
            listener?.onOpenFineTune()
        }
        findViewById<View>(R.id.btnAiWorkerSend).setOnClickListener {
            submitPrompt()
        }
        etPrompt.setOnEditorActionListener { _, _, _ ->
            submitPrompt()
            true
        }

        appendAssistantMessage(
            mode = FloatingAiMode.CHAT,
            scope = AiContextScope.CURRENT_FILE,
            markdown = "Connected to Qwen2.5-Coder-32B bridge. Tap a quick mode chip or ask to write, fix, or run code."
        )
    }

    private fun submitPrompt() {
        val originalPrompt = etPrompt.text?.toString().orEmpty().trim()
        if (originalPrompt.isBlank()) return
        val command = Regex("^/(explain|fix|tests|optimize|commit)\\b\\s*", RegexOption.IGNORE_CASE)
            .find(originalPrompt)
        val intent = command?.groupValues?.get(1)?.lowercase()
        val mentionedScope = Regex("@(workspace|file|terminal)\\b", RegexOption.IGNORE_CASE)
            .find(originalPrompt)?.groupValues?.get(1)?.lowercase()
        if (mentionedScope != null) {
            selectScope(
                when (mentionedScope) {
                    "workspace" -> AiContextScope.WHOLE_REPO
                    "terminal" -> AiContextScope.TERMINAL
                    else -> AiContextScope.CURRENT_FILE
                }
            )
        }
        val requestedMode = when (intent) {
            "fix" -> FloatingAiMode.FIX_ERROR
            "tests", "optimize" -> FloatingAiMode.WRITE_CODE
            "explain", "commit" -> FloatingAiMode.CHAT
            else -> activeMode
        }
        if (command != null) selectMode(requestedMode)
        val text = if (command != null) {
            "$intent: ${originalPrompt.removeRange(command.range).trim()}"
        } else {
            originalPrompt
        }
        etPrompt.setText("")
        appendUserMessage(activeMode, activeScope, originalPrompt)
        listener?.onSendMessage(activeMode, activeScope, text)
    }

    fun selectMode(mode: FloatingAiMode) {
        activeMode = mode
        modePills.forEach { (m, tv) ->
            if (m == mode) {
                tv.setBackgroundResource(R.drawable.bg_white_button)
                tv.setTextColor(context.getColor(R.color.omni_pitch_black))
            } else {
                tv.setBackgroundResource(R.drawable.bg_window_unfocused)
                tv.setTextColor(context.getColor(R.color.omni_pure_white))
            }
        }
    }

    fun selectScope(scope: AiContextScope) {
        activeScope = scope
        scopePills.forEach { (sc, tv) ->
            if (sc == scope) {
                tv.setBackgroundResource(R.drawable.bg_white_button)
                tv.setTextColor(context.getColor(R.color.omni_pitch_black))
            } else {
                tv.setBackgroundResource(R.drawable.bg_window_unfocused)
                tv.setTextColor(context.getColor(R.color.omni_pure_white))
            }
        }
    }

    fun setModelStatus(label: String) {
        tvModelStatus.text = "AI Worker ✦ (${label.substringBefore(" •").trim()})"
    }

    fun setScopeInfo(label: String) {
        tvScopeInfo.text = label
    }

    fun showTerminalCommandPermission(
        command: String,
        onResolve: (allow: Boolean, alwaysForSession: Boolean) -> Unit
    ) {
        clearTerminalCommandPermission()
        val density = resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_command_permission)
            setPadding((8 * density).toInt(), (7 * density).toInt(), (8 * density).toInt(), (7 * density).toInt())
        }
        val commandText = TextView(context).apply {
            text = "TERMINAL COMMAND PERMISSION\n$command"
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setTextColor(context.getColor(R.color.omni_pure_white))
            setTextIsSelectable(true)
        }
        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.END
        }
        fun action(label: String, allow: Boolean, always: Boolean = false): TextView =
            TextView(context).apply {
                text = label
                typeface = Typeface.MONOSPACE
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(if (allow && !always) context.getColor(R.color.omni_pitch_black) else context.getColor(R.color.omni_pure_white))
                setBackgroundResource(if (allow && !always) R.drawable.bg_white_button else R.drawable.bg_window_unfocused)
                setPadding((6 * density).toInt(), (5 * density).toInt(), (6 * density).toInt(), (5 * density).toInt())
                setOnClickListener { onResolve(allow, always) }
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (4 * density).toInt()
                }
            }
        actions.addView(action("Allow & Run", allow = true))
        actions.addView(action("Allow Always for Session", allow = true, always = true))
        actions.addView(action("Deny", allow = false))
        card.addView(commandText)
        card.addView(actions)
        llChatStream.addView(card)
        terminalPermissionCard = card
        scrollToBottom()
    }

    fun clearTerminalCommandPermission() {
        terminalPermissionCard?.let(llChatStream::removeView)
        terminalPermissionCard = null
    }

    fun appendUserMessage(mode: FloatingAiMode, scope: AiContextScope, text: String) {
        val density = resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_window_unfocused)
            setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
        }
        val header = TextView(context).apply {
            this.text = "YOU · ${mode.label.uppercase()} · ${scope.label}"
            typeface = Typeface.MONOSPACE
            textSize = 9f
            setTextColor(context.getColor(R.color.omni_muted_text))
        }
        val body = TextView(context).apply {
            this.text = text
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(context.getColor(R.color.omni_pure_white))
            setPadding(0, (3 * density).toInt(), 0, 0)
        }
        card.addView(header)
        card.addView(body)
        val lp = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = (18 * density).toInt()
            bottomMargin = (8 * density).toInt()
        }
        llChatStream.addView(card, lp)
        scrollToBottom()
    }

    fun beginAssistantStream(mode: FloatingAiMode, scope: AiContextScope) {
        streamingBuffer.clear()
        val density = resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_window_unfocused)
            setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
        }
        val header = TextView(context).apply {
            text = "AI WORKER · ${mode.label.uppercase()} · ${scope.label}"
            typeface = Typeface.MONOSPACE
            textSize = 9f
            setTextColor(context.getColor(R.color.syntax_type))
        }
        val streamTv = TextView(context).apply {
            text = "..."
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(context.getColor(R.color.omni_pure_white))
            setTextIsSelectable(true)
            setPadding(0, (3 * density).toInt(), 0, 0)
        }
        card.addView(header)
        card.addView(streamTv)
        val lp = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (8 * density).toInt()
        }
        llChatStream.addView(card, lp)
        activeStreamingTextView = streamTv
        scrollToBottom()
    }

    fun appendStreamToken(token: String) {
        streamingBuffer.append(token)
        activeStreamingTextView?.text = streamingBuffer.toString()
        scrollToBottom()
    }

    fun finishAssistantStream(mode: FloatingAiMode, scope: AiContextScope) {
        val raw = streamingBuffer.toString()
        val parentCard = activeStreamingTextView?.parent as? ViewGroup
        if (parentCard != null) {
            llChatStream.removeView(parentCard)
        }
        activeStreamingTextView = null
        if (raw.isNotBlank()) {
            appendAssistantMessage(mode, scope, raw)
        }
    }

    fun appendAssistantMessage(mode: FloatingAiMode, scope: AiContextScope, markdown: String) {
        val density = resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_window_unfocused)
            setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
        }
        val header = TextView(context).apply {
            text = "AI WORKER · ${mode.label.uppercase()} · ${scope.label}"
            typeface = Typeface.MONOSPACE
            textSize = 9f
            setTextColor(context.getColor(R.color.syntax_type))
        }
        card.addView(header)

        val codeRegex = Regex("```([a-zA-Z0-9_+-]*)\\n([\\s\\S]*?)```")
        var cursor = 0
        for (match in codeRegex.findAll(markdown)) {
            if (match.range.first > cursor) {
                val prose = markdown.substring(cursor, match.range.first).trim()
                if (prose.isNotEmpty()) {
                    card.addView(buildProseView(prose, density))
                }
            }
            val lang = match.groupValues[1].ifBlank { "code" }
            val code = match.groupValues[2].trim()
            card.addView(buildCodeBlockCard(lang, code, density))
            cursor = match.range.last + 1
        }
        if (cursor < markdown.length) {
            val tail = markdown.substring(cursor).trim()
            if (tail.isNotEmpty()) {
                card.addView(buildProseView(tail, density))
            }
        }

        val lp = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (8 * density).toInt()
        }
        llChatStream.addView(card, lp)
        scrollToBottom()
    }

    private fun buildProseView(text: String, density: Float): TextView {
        return TextView(context).apply {
            this.text = text
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(context.getColor(R.color.omni_pure_white))
            setTextIsSelectable(true)
            setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
        }
    }

    private fun buildCodeBlockCard(lang: String, code: String, density: Float): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setBackgroundResource(R.drawable.bg_window_focused)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (6 * density).toInt()
                bottomMargin = (4 * density).toInt()
            }
        }

        // Keep generated changes reviewable and require an explicit accept action.
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(context.getColor(R.color.omni_surface_dark))
            setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (4 * density).toInt())
        }
        val tvLang = TextView(context).apply {
            text = lang
            typeface = Typeface.MONOSPACE
            textSize = 9.5f
            setTextColor(context.getColor(R.color.omni_muted_text))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnApply = TextView(context).apply {
            text = "Accept"
            typeface = Typeface.MONOSPACE
            textSize = 9.5f
            setTextColor(context.getColor(R.color.omni_pitch_black))
            setBackgroundResource(R.drawable.bg_white_button)
            setPadding((6 * density).toInt(), (3 * density).toInt(), (6 * density).toInt(), (3 * density).toInt())
            setOnClickListener { listener?.onApplyCodeToEditor(code) }
        }
        val btnReject = TextView(context).apply {
            text = "Reject"
            typeface = Typeface.MONOSPACE
            textSize = 9.5f
            setTextColor(context.getColor(R.color.omni_pure_white))
            setBackgroundResource(R.drawable.bg_window_unfocused)
            setPadding((6 * density).toInt(), (3 * density).toInt(), (6 * density).toInt(), (3 * density).toInt())
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = (4 * density).toInt()
            }
            setOnClickListener { box.visibility = View.GONE }
        }
        topBar.addView(tvLang)
        topBar.addView(btnApply)
        topBar.addView(btnReject)

        val tvCode = TextView(context).apply {
            text = highlightVsCodeDarkPlus(code.lineSequence().joinToString("\n") { "+ $it" })
            typeface = Typeface.MONOSPACE
            textSize = 10.5f
            setBackgroundColor(Color.BLACK)
            setTextIsSelectable(true)
            setPadding((8 * density).toInt(), (6 * density).toInt(), (8 * density).toInt(), (6 * density).toInt())
        }

        box.addView(topBar)
        box.addView(tvCode)
        return box
    }

    private fun highlightVsCodeDarkPlus(code: String): SpannableStringBuilder {
        val sb = SpannableStringBuilder(code)
        fun applyColor(regex: Regex, colorHex: Int) {
            regex.findAll(code).forEach { m ->
                sb.setSpan(
                    ForegroundColorSpan(colorHex),
                    m.range.first,
                    m.range.last + 1,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        sb.setSpan(ForegroundColorSpan(Color.parseColor("#D4D4D4")), 0, code.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        applyColor(Regex("\\b(fun|val|var|class|object|interface|return|if|else|when|for|while|import|package|def|async|await|const|let|function|public|private|override)\\b"), Color.parseColor("#569CD6"))
        applyColor(Regex("\\b[A-Z][A-Za-z0-9_]*\\b"), Color.parseColor("#4EC9B0"))
        applyColor(Regex("\"[^\"\\n]*\"|'[^'\\n]*'"), Color.parseColor("#CE9178"))
        applyColor(Regex("//[^\\n]*|#[^\\n]*"), Color.parseColor("#6A9955"))
        return sb
    }

    private fun scrollToBottom() {
        svChatStream.post { svChatStream.fullScroll(View.FOCUS_DOWN) }
    }
}
