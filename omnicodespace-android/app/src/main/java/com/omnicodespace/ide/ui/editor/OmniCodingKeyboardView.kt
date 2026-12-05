package com.omnicodespace.ide.ui.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.omnicodespace.ide.R

class OmniCodingKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onHideKeyboard: (() -> Unit)? = null
    var onUndo: (() -> Unit)? = null
    var onRedo: (() -> Unit)? = null
    var onSystemKeyboard: (() -> Unit)? = null
    var onEnter: (() -> Unit)? = null
    private var targetEditor: EditText? = null
    private var controlPressed = false
    private var altPressed = false
    private var shiftPressed = false
    private var capsLocked = false
    private var symbolsVisible = false
    private var selecting = false
    private var selectionAnchor = 0
    private var clipboardListenerRegistered = false
    private val clipboardHistory = mutableListOf<String>()
    private val pinnedClipboardItems = linkedSetOf<String>()
    private val clipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = clipboardManager.primaryClip
        val snippet = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(context)?.toString()
            ?.takeIf { it.isNotBlank() }
        if (snippet != null) {
            clipboardHistory.remove(snippet)
            clipboardHistory.add(0, snippet)
            if (clipboardHistory.size > MAX_CLIPBOARD_ITEMS) {
                clipboardHistory.subList(MAX_CLIPBOARD_ITEMS, clipboardHistory.size).clear()
            }
            renderClipboardHistory()
        }
    }

    init {
        LayoutInflater.from(context).inflate(R.layout.view_coding_keyboard, this, true)
        val navigation = findViewById<LinearLayout>(R.id.codingKeyboardNavigationRow)
        val symbolScroller = findViewById<View>(R.id.codingKeyboardSymbolScroller)
        val symbols = findViewById<LinearLayout>(R.id.codingKeyboardSymbolRow)
        val letters = findViewById<LinearLayout>(R.id.codingKeyboardLetters)
        val snippets = findViewById<LinearLayout>(R.id.codingKeyboardSnippets)
        val typingBody = findViewById<View>(R.id.codingKeyboardTypingBody)
        val clipboardPanel = findViewById<View>(R.id.keyboardClipboardPanel)
        val textEditPanel = findViewById<View>(R.id.keyboardTextEditPanel)

        styleKey(findViewById<TextView>(R.id.keyboardClipboard), COLOR_BLUE)
        styleKey(findViewById<TextView>(R.id.keyboardTextEdit), COLOR_BLUE)
        styleKey(findViewById<TextView>(R.id.keyboardSystem), COLOR_BLUE)
        styleKey(findViewById<TextView>(R.id.keyboardHide), Color.WHITE)
        styleKey(findViewById<TextView>(R.id.keyboardClipboardClear), COLOR_RED)
        listOf(
            R.id.textEditUp, R.id.textEditDown, R.id.textEditLeft, R.id.textEditRight,
            R.id.textEditLineStart, R.id.textEditLineEnd
        ).forEach { styleKey(textEditPanel.findViewById<TextView>(it), COLOR_TEAL) }
        listOf(
            R.id.textEditSelectAll, R.id.textEditCopy, R.id.textEditPaste,
            R.id.textEditCut, R.id.textEditBack
        ).forEach { styleKey(textEditPanel.findViewById<TextView>(it), COLOR_BLUE) }
        styleKey(textEditPanel.findViewById<TextView>(R.id.textEditBackspace), COLOR_RED)
        styleKey(textEditPanel.findViewById<TextView>(R.id.textEditSelect), COLOR_BLUE)

        listOf("ESC", "TAB", "CTRL", "ALT", "←", "↓", "↑", "→", "HOME", "END", "UNDO", "REDO")
            .forEach { label ->
                navigation.addView(makeFixedKey(label, 44, 36) {
                    when (label) {
                        "CTRL" -> controlPressed = !controlPressed
                        "ALT" -> altPressed = !altPressed
                        "UNDO" -> onUndo?.invoke()
                        "REDO" -> onRedo?.invoke()
                        else -> sendSpecialKey(label)
                    }
                })
            }

        listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "{", "}", "(", ")", "[", "]", ";", ":", "=", "<", ">", "/", "\\", "|", "&", "$", "#", "\"", "'", "~", "_", "->", "=>", "==", "!=", "&&", "||")
            .forEach { token ->
                symbols.addView(makeFixedKey(token, 38, 36) { insert(token) })
            }

        listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { index, row ->
            val keyRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            when (index) {
                0 -> row.forEach { character ->
                    val value = character.toString()
                    keyRow.addView(makeWeightedKey(value, 1f) { sendCharacter(value) })
                }
                1 -> row.forEach { character ->
                    val value = character.toString()
                    keyRow.addView(makeWeightedKey(value, 1f) { sendCharacter(value) })
                }
                else -> {
                    keyRow.addView(makeWeightedKey("⇧", 1.4f, COLOR_BLUE) {
                        shiftPressed = !shiftPressed
                        capsLocked = false
                        updateShiftLabels()
                    }.apply {
                        setOnLongClickListener {
                            capsLocked = !capsLocked
                            shiftPressed = capsLocked
                            updateShiftLabels()
                            true
                        }
                    })
                    row.forEach { character ->
                        val value = character.toString()
                        keyRow.addView(makeWeightedKey(value, 1f) { sendCharacter(value) })
                    }
                    keyRow.addView(makeBackspaceKey())
                }
            }
            letters.addView(
                keyRow,
                LayoutParams(LayoutParams.MATCH_PARENT, dp(40))
            )
        }

        val bottomRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
        }
        val symbolToggle = makeWeightedKey("?123", 1.4f, COLOR_BLUE) {
            symbolsVisible = !symbolsVisible
            (it as TextView).text = if (symbolsVisible) "SYM" else "?123"
            symbolScroller.visibility = if (symbolsVisible) View.VISIBLE else View.GONE
            letters.visibility = if (symbolsVisible) View.GONE else View.VISIBLE
        }
        bottomRow.addView(symbolToggle)
        listOf("->", "=>").forEach { token ->
            bottomRow.addView(makeWeightedKey(token, 1f, COLOR_TEAL) { insert(token) })
        }
        bottomRow.addView(makeWeightedKey("SPACE", 4f) { insert(" ") })
        bottomRow.addView(makeWeightedKey("ENTER", 1.5f, COLOR_GREEN) {
            onEnter?.invoke() ?: insert("\n")
        })
        snippets.addView(bottomRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        findViewById<View>(R.id.keyboardClipboard).setOnClickListener {
            typingBody.visibility = View.GONE
            textEditPanel.visibility = View.GONE
            clipboardPanel.visibility = View.VISIBLE
            renderClipboardHistory()
        }
        findViewById<View>(R.id.keyboardTextEdit).setOnClickListener {
            typingBody.visibility = View.GONE
            clipboardPanel.visibility = View.GONE
            textEditPanel.visibility = View.VISIBLE
            selecting = false
            updateSelectButton()
            setupTextEditingActions(textEditPanel)
        }
        findViewById<View>(R.id.keyboardSystem).setOnClickListener { onSystemKeyboard?.invoke() }
        findViewById<View>(R.id.keyboardHide).setOnClickListener { onHideKeyboard?.invoke() }
        findViewById<View>(R.id.keyboardClipboardClear).setOnClickListener {
            clipboardHistory.clear()
            pinnedClipboardItems.clear()
            renderClipboardHistory()
        }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                registerClipboardListener()
            }
            override fun onViewDetachedFromWindow(view: View) {
                unregisterClipboardListener()
            }
        })
        registerClipboardListener()
        rememberPrimaryClipboard()
        renderClipboardHistory()
    }

    fun setTargetEditor(editor: EditText) {
        targetEditor = editor
    }

    fun showSmoothly() {
        animate().cancel()
        if (visibility != View.VISIBLE) {
            alpha = 0f
            translationY = dp(8).toFloat()
            visibility = View.VISIBLE
        }
        animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(KEYBOARD_ANIMATION_MS)
            .start()
    }

    private fun setupTextEditingActions(panel: View) {
        panel.findViewById<View>(R.id.textEditLeft).setOnClickListener { moveCursor(-1) }
        panel.findViewById<View>(R.id.textEditRight).setOnClickListener { moveCursor(1) }
        panel.findViewById<View>(R.id.textEditUp).setOnClickListener {
            targetEditor?.let { moveCursorToAdjacentLine(it, -1) }
        }
        panel.findViewById<View>(R.id.textEditDown).setOnClickListener {
            targetEditor?.let { moveCursorToAdjacentLine(it, 1) }
        }
        panel.findViewById<View>(R.id.textEditSelect).setOnClickListener {
            val cursor = cursorStart()
            selecting = !selecting
            selectionAnchor = cursor
            if (!selecting) targetEditor?.setSelection(cursor)
            updateSelectButton()
        }
        panel.findViewById<View>(R.id.textEditSelectAll).setOnClickListener {
            val editor = targetEditor ?: return@setOnClickListener
            editor.selectAll()
        }
        panel.findViewById<View>(R.id.textEditCopy).setOnClickListener { copySelection() }
        panel.findViewById<View>(R.id.textEditPaste).setOnClickListener { pasteClipboard() }
        panel.findViewById<View>(R.id.textEditCut).setOnClickListener {
            copySelection()
            deleteSelection()
        }
        panel.findViewById<View>(R.id.textEditLineStart).setOnClickListener {
            val source = targetEditor?.text?.toString().orEmpty()
            val cursor = cursorStart()
            moveCursorTo(source.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).plus(1))
        }
        panel.findViewById<View>(R.id.textEditLineEnd).setOnClickListener {
            val editor = targetEditor ?: return@setOnClickListener
            val cursor = cursorStart()
            val end = editor.text?.indexOf('\n', cursor)?.takeIf { it >= 0 } ?: editor.length()
            moveCursorTo(end)
        }
        panel.findViewById<View>(R.id.textEditBackspace).setOnClickListener { deleteBeforeCursor() }
        panel.findViewById<View>(R.id.textEditBack).setOnClickListener {
            panel.visibility = View.GONE
            findViewById<View>(R.id.codingKeyboardTypingBody).visibility = View.VISIBLE
            selecting = false
        }
    }

    private fun updateSelectButton() {
        findViewById<TextView>(R.id.textEditSelect).apply {
            text = if (selecting) "[Selecting]" else "[Select]"
            setTextColor(if (selecting) COLOR_GREEN else COLOR_BLUE)
        }
    }

    private fun registerClipboardListener() {
        if (!clipboardListenerRegistered) {
            clipboardManager.addPrimaryClipChangedListener(clipboardListener)
            clipboardListenerRegistered = true
        }
    }

    private fun unregisterClipboardListener() {
        if (clipboardListenerRegistered) {
            clipboardManager.removePrimaryClipChangedListener(clipboardListener)
            clipboardListenerRegistered = false
        }
    }

    private fun rememberPrimaryClipboard() {
        val clip = clipboardManager.primaryClip
        val snippet = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?.coerceToText(context)?.toString()
            ?.takeIf { it.isNotBlank() }
        if (snippet != null && snippet !in clipboardHistory) clipboardHistory.add(0, snippet)
    }

    private fun renderClipboardHistory() {
        val container = findViewById<LinearLayout>(R.id.keyboardClipboardItems)
        container.removeAllViews()
        val snippets = (pinnedClipboardItems.toList() + clipboardHistory.filterNot(pinnedClipboardItems::contains))
            .take(MAX_CLIPBOARD_ITEMS)
        if (snippets.isEmpty()) {
            container.addView(TextView(context).apply {
                text = "No copied snippets yet"
                setTextColor(Color.LTGRAY)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
            })
            return
        }
        snippets.forEach { snippet ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val paste = TextView(context).apply {
                text = snippet.replace('\n', ' ').take(54)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener { insert(snippet) }
            }
            row.addView(paste, LayoutParams(0, dp(38), 1f))
            row.addView(makeFixedKey(if (snippet in pinnedClipboardItems) "★" else "☆", 42, 34, COLOR_AMBER) {
                if (!pinnedClipboardItems.add(snippet)) pinnedClipboardItems.remove(snippet)
                renderClipboardHistory()
            })
            container.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))
        }
    }

    private fun makeFixedKey(
        label: String,
        widthDp: Int,
        heightDp: Int,
        color: Int = keyColor(label),
        action: () -> Unit
    ): View = createKey(label, color) { action() }.apply {
        layoutParams = LayoutParams(dp(widthDp), dp(heightDp)).apply {
            marginEnd = dp(2)
            bottomMargin = dp(2)
        }
    }

    private fun makeWeightedKey(
        label: String,
        weight: Float,
        color: Int = keyColor(label),
        action: (View) -> Unit
    ): View = createKey(label, color, action).apply {
        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
            bottomMargin = dp(2)
        }
    }

    private fun createKey(label: String, color: Int, action: (View) -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = if (label.length > 5) 9f else 12f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setTextColor(color)
            styleKey(this, color)
            isHapticFeedbackEnabled = true
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                action(this)
            }
            setOnLongClickListener {
                showAlternates(this, label)
                true
            }
            contentDescription = label
        }

    private fun styleKey(view: TextView, color: Int) {
        view.apply {
            typeface = Typeface.MONOSPACE
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(color)
            setPadding(dp(3), dp(2), dp(3), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.rgb(20, 20, 20))
                setStroke(dp(1), Color.argb(150, Color.red(color), Color.green(color), Color.blue(color)))
                cornerRadius = dp(5).toFloat()
            }
        }
    }

    private fun makeBackspaceKey(): View = createKey("⌫", COLOR_RED) { deleteBeforeCursor() }.apply {
        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.4f).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
            bottomMargin = dp(2)
        }
        val repeat = object : Runnable {
            override fun run() {
                deleteBeforeCursor()
                postDelayed(this, BACKSPACE_REPEAT_MS)
            }
        }
        setOnLongClickListener {
            postDelayed(repeat, BACKSPACE_INITIAL_DELAY_MS)
            true
        }
        setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP ||
                event.action == android.view.MotionEvent.ACTION_CANCEL
            ) {
                removeCallbacks(repeat)
            }
            false
        }
    }

    private fun updateShiftLabels() {
        val letters = findViewById<LinearLayout>(R.id.codingKeyboardLetters)
        for (rowIndex in 0 until letters.childCount) {
            val row = letters.getChildAt(rowIndex) as? LinearLayout ?: continue
            for (keyIndex in 0 until row.childCount) {
                val key = row.getChildAt(keyIndex) as? TextView ?: continue
                val value = key.text.toString()
                if (value.length == 1 && value[0].isLetter()) {
                    key.text = if (shiftPressed) value.uppercase() else value.lowercase()
                    key.setOnClickListener {
                        performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                        sendCharacter(key.text.toString())
                    }
                }
            }
        }
    }

    private fun showAlternates(anchor: View, label: String) {
        val options = when (label.lowercase()) {
            "(" -> listOf("(", ")", "()", "( )")
            "{" -> listOf("{", "}", "{}", "{ }")
            "[" -> listOf("[", "]", "[]", "[ ]")
            "'" -> listOf("'", "\"", "'''", "\"\"\"")
            else -> listOf(label, "$label$label")
        }
        PopupMenu(context, anchor).apply {
            options.forEach { menu.add(it) }
            setOnMenuItemClickListener { item ->
                insert(item.title.toString())
                true
            }
            show()
        }
    }

    private fun sendCharacter(value: String) {
        if (controlPressed && value.length == 1) {
            val control = value.single().uppercaseChar().code - 64
            insert(control.toChar().toString())
        } else {
            insert(if (shiftPressed) value.uppercase() else value)
        }
        controlPressed = false
        altPressed = false
        if (shiftPressed && !capsLocked) {
            shiftPressed = false
            updateShiftLabels()
        }
    }

    private fun sendSpecialKey(label: String) {
        val editor = targetEditor ?: return
        when (label) {
            "TAB" -> insert("    ")
            "ESC" -> editor.clearFocus()
            "←" -> if (altPressed) moveCursorToWord(-1) else moveCursor(-1)
            "→" -> if (altPressed) moveCursorToWord(1) else moveCursor(1)
            "↑" -> moveCursorToAdjacentLine(editor, -1)
            "↓" -> moveCursorToAdjacentLine(editor, 1)
            "HOME" -> moveCursorTo(editor.text?.toString().orEmpty().lastIndexOf('\n', (cursorStart() - 1).coerceAtLeast(0)).plus(1))
            "END" -> {
                val cursor = cursorStart()
                val lineEnd = editor.text?.indexOf('\n', cursor)?.takeIf { it >= 0 } ?: editor.length()
                moveCursorTo(lineEnd)
            }
        }
        altPressed = false
    }

    private fun moveCursorToWord(direction: Int) {
        val text = targetEditor?.text?.toString().orEmpty()
        var cursor = cursorStart().coerceIn(0, text.length)
        if (direction < 0) {
            while (cursor > 0 && text[cursor - 1].isWhitespace()) cursor--
            while (cursor > 0 && !text[cursor - 1].isWhitespace()) cursor--
        } else {
            while (cursor < text.length && !text[cursor].isWhitespace()) cursor++
            while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        }
        moveCursorTo(cursor)
    }

    private fun moveCursor(delta: Int) = moveCursorTo((cursorStart() + delta).coerceIn(0, targetEditor?.length() ?: 0))

    private fun moveCursorTo(position: Int) {
        val editor = targetEditor ?: return
        val target = position.coerceIn(0, editor.length())
        if (selecting) editor.setSelection(selectionAnchor.coerceIn(0, editor.length()), target)
        else editor.setSelection(target)
    }

    private fun moveCursorToAdjacentLine(editor: EditText, lineDelta: Int) {
        val text = editor.text?.toString().orEmpty()
        val cursor = cursorStart()
        val lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0)).plus(1)
        val column = cursor - lineStart
        val currentLineEnd = text.indexOf('\n', cursor).let { if (it < 0) text.length else it }
        val targetLineStart = if (lineDelta < 0) {
            if (lineStart == 0) return
            text.lastIndexOf('\n', (lineStart - 2).coerceAtLeast(0)).plus(1)
        } else {
            if (currentLineEnd == text.length) return
            currentLineEnd + 1
        }
        val targetLineEnd = text.indexOf('\n', targetLineStart).let { if (it < 0) text.length else it }
        moveCursorTo((targetLineStart + column).coerceAtMost(targetLineEnd))
    }

    private fun insert(value: String) {
        val editor = targetEditor ?: return
        if (editor is CodeEditorView &&
            value.singleOrNull()?.let { it in setOf('(', '{', '[', ')', '}', ']', '"', '\'') } == true
        ) {
            editor.insertSymbolAtCursor(value)
            selecting = false
            return
        }
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        editor.text?.replace(minOf(start, end), maxOf(start, end), value)
        editor.setSelection(minOf(start, end) + value.length)
        selecting = false
    }

    private fun deleteBeforeCursor() {
        val editor = targetEditor ?: return
        if (editor is CodeEditorView) {
            editor.deleteBackward()
            selecting = false
            return
        }
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        val from = if (start == end) (start - 1).coerceAtLeast(0) else minOf(start, end)
        if (start != end || from < start) {
            editor.text?.delete(from, maxOf(start, end))
            editor.setSelection(from)
            selecting = false
        }
    }

    private fun deleteSelection() {
        val editor = targetEditor ?: return
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        if (start != end) {
            editor.text?.delete(minOf(start, end), maxOf(start, end))
            editor.setSelection(minOf(start, end))
        }
    }

    private fun copySelection() {
        val editor = targetEditor ?: return
        val start = minOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        val end = maxOf(editor.selectionStart, editor.selectionEnd).coerceAtLeast(0)
        if (start < end) {
            clipboardManager.setPrimaryClip(ClipData.newPlainText("OmniCodespace selection", editor.text?.subSequence(start, end)))
        }
    }

    private fun pasteClipboard() {
        val clip = clipboardManager.primaryClip ?: return
        if (clip.itemCount > 0) insert(clip.getItemAt(0).coerceToText(context).toString())
    }

    private fun cursorStart(): Int = targetEditor?.let {
        (if (selecting) it.selectionEnd else it.selectionStart).coerceAtLeast(0)
    } ?: 0

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun keyColor(label: String): Int = when {
        label in setOf("{", "}", "(", ")", "[", "]", "<", ">", "->", "=>", "==", "!=", "&&", "||", ";", ":", "=", "/", "\\", "|", "&") -> COLOR_TEAL
        label in setOf("ESC", "TAB", "CTRL", "ALT", "HOME", "END", "?123", "SYM", "UNDO", "REDO") -> COLOR_BLUE
        label.length == 1 && label[0].isDigit() -> COLOR_AMBER
        label == "ENTER" || label == "RUN" -> COLOR_GREEN
        label == "⌫" || label == "DEL" -> COLOR_RED
        else -> Color.WHITE
    }

    companion object {
        private const val MAX_CLIPBOARD_ITEMS = 20
        private const val KEYBOARD_ANIMATION_MS = 180L
        private const val BACKSPACE_INITIAL_DELAY_MS = 400L
        private const val BACKSPACE_REPEAT_MS = 55L
        private val COLOR_TEAL = Color.parseColor("#4EC9B0")
        private val COLOR_BLUE = Color.parseColor("#569CD6")
        private val COLOR_AMBER = Color.parseColor("#CE9178")
        private val COLOR_GREEN = Color.parseColor("#4CAF50")
        private val COLOR_RED = Color.parseColor("#F44336")
    }
}
