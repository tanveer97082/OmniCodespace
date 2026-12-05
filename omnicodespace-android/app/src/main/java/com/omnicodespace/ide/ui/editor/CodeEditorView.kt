package com.omnicodespace.ide.ui.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LineHeightSpan
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatEditText

data class EditorDiagnosticMarker(
    val oneBasedLine: Int,
    val isError: Boolean,
    val message: String
)

/**
 * Custom Native Android CodeEditorView (AppCompatEditText subclass — ZERO Compose / ZERO WebView).
 * Draws line number gutter, 1dp divider, active line highlight, live runtime error line highlight,
 * Phase 4 LSP red/white wavy error underlines, bracket matching, and VS Code Dark+ syntax highlighting.
 */
class CodeEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.editTextStyle
) : AppCompatEditText(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val gutterWidthPx = (48f * density).toInt()

    private val gutterBgPaint = Paint().apply {
        color = Color.parseColor("#000000")
        style = Paint.Style.FILL
    }
    private val gutterDividerPaint = Paint().apply {
        color = Color.parseColor("#2A2A2A")
        strokeWidth = 1f * density
    }
    private val lineNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val activeLineNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val activeLineBgPaint = Paint().apply {
        color = Color.parseColor("#000000")
        style = Paint.Style.FILL
    }
    private val errorLineBgPaint = Paint().apply {
        color = Color.parseColor("#000000")
        style = Paint.Style.FILL
    }
    private val errorUnderlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
    }
    private val warningUnderlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val ghostTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        typeface = Typeface.MONOSPACE
    }
    private val squigglePath = Path()

    private var isApplyingSpans = false
    private var errorLineNumber: Int = -1
    private var inlineSuggestionSuffix: String? = null
    private var diagnostics: List<EditorDiagnosticMarker> = emptyList()
    private var gitChangedLines: Map<Int, String> = emptyMap()
    private val collapsedFolds = mutableSetOf<Int>()
    private var cachedFoldableLines: Map<Int, Int>? = null
    private var knownIdentifiers: Set<String>? = null
    private val bracketBackgroundSpans = mutableListOf<BackgroundColorSpan>()
    private val syntaxSpans = mutableListOf<ForegroundColorSpan>()
    private var commentPrefix = "//"
    private var largeFileMode = false
    private var viewportTop = 0
    private var viewportHeight = 0
    private var modifiedCallbackPending = false
    var onTextModified: ((String) -> Unit)? = null
    var onCursorMoved: ((Int, Int) -> Unit)? = null

    private val highlightRunnable = Runnable { applySyntaxHighlighting() }
    private val modifiedRunnable = Runnable {
        modifiedCallbackPending = false
        onTextModified?.invoke(text?.toString().orEmpty())
    }

    init {
        typeface = Typeface.MONOSPACE
        showSoftInputOnFocus = false
        setBackgroundColor(Color.parseColor("#000000"))
        setTextColor(Color.parseColor("#FFFFFF"))
        setPadding(gutterWidthPx + (12 * density).toInt(), paddingTop, paddingRight, paddingBottom)
        lineNumberPaint.textSize = textSize * 0.88f
        activeLineNumberPaint.textSize = textSize * 0.88f
        ghostTextPaint.textSize = textSize

        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (isApplyingSpans) return
                if (s != null) {
                    s.getSpans(0, s.length, CollapsedFoldSpan::class.java).forEach(s::removeSpan)
                    s.getSpans(0, s.length, CollapsedFoldForegroundSpan::class.java).forEach(s::removeSpan)
                }
                collapsedFolds.clear()
                cachedFoldableLines = null
                knownIdentifiers = null
                errorLineNumber = -1
                removeCallbacks(highlightRunnable)
                postDelayed(highlightRunnable, 45L)
                if ((s?.length ?: 0) >= LARGE_FILE_CHARACTER_THRESHOLD) {
                    modifiedCallbackPending = true
                    removeCallbacks(modifiedRunnable)
                    postDelayed(modifiedRunnable, LARGE_FILE_CHANGE_DELAY_MS)
                } else {
                    removeCallbacks(modifiedRunnable)
                    modifiedCallbackPending = false
                    onTextModified?.invoke(s?.toString().orEmpty())
                }
                updateInlineSuggestion()
            }
        })
    }

    fun setCodeContent(content: String) {
        collapsedFolds.clear()
        cachedFoldableLines = null
        knownIdentifiers = null
        syntaxSpans.clear()
        isApplyingSpans = true
        setText(content)
        isApplyingSpans = false
        errorLineNumber = -1
        removeCallbacks(highlightRunnable)
        postDelayed(highlightRunnable, HIGHLIGHT_DELAY_MS)
        updateInlineSuggestion()
    }

    fun flushPendingTextChanges() {
        if (!modifiedCallbackPending) return
        removeCallbacks(modifiedRunnable)
        modifiedCallbackPending = false
        onTextModified?.invoke(text?.toString().orEmpty())
    }

    override fun onScrollChanged(left: Int, top: Int, oldLeft: Int, oldTop: Int) {
        super.onScrollChanged(left, top, oldLeft, oldTop)
        if (top != oldTop) scheduleViewportHighlight()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        if (height != oldHeight) scheduleViewportHighlight()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(highlightRunnable)
        flushPendingTextChanges()
        super.onDetachedFromWindow()
    }

    private fun scheduleViewportHighlight() {
        if (text.isNullOrEmpty()) return
        removeCallbacks(highlightRunnable)
        postDelayed(highlightRunnable, VIEWPORT_HIGHLIGHT_DELAY_MS)
    }

    fun setExternalViewport(top: Int, visibleHeight: Int) {
        viewportTop = top.coerceAtLeast(0)
        viewportHeight = visibleHeight.coerceAtLeast(0)
        scheduleViewportHighlight()
    }

    fun setLspDiagnostics(markers: List<EditorDiagnosticMarker>) {
        diagnostics = markers
        invalidate()
    }

    fun setLargeFileMode(enabled: Boolean) {
        largeFileMode = enabled
        if (enabled) {
            cachedFoldableLines = null
            knownIdentifiers = null
            inlineSuggestionSuffix = null
        }
        invalidate()
    }

    fun setGitChangedLines(lines: Map<Int, String>) {
        gitChangedLines = lines
        invalidate()
    }

    fun setFileLanguage(fileName: String) {
        commentPrefix = when (fileName.substringAfterLast('.', "").lowercase()) {
            "py", "sh", "rb", "yml", "yaml", "toml", "ini", "r", "jl" -> "#"
            "sql", "lua" -> "--"
            "html", "xml", "svg" -> "<!--"
            else -> "//"
        }
    }

    fun insertSymbolAtCursor(symbol: String) {
        val editable = text ?: return
        val start = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)
        val insertAt = minOf(start, end)
        val selectedEnd = maxOf(start, end)
        val typedChar = symbol.singleOrNull()
        val closing = typedChar?.let { OPEN_TO_CLOSE[it] }
        val current = editable.getOrNull(selectedEnd)
        if (typedChar != null && typedChar in CLOSE_CHARS &&
            insertAt == selectedEnd && current == typedChar
        ) {
            setSelection(insertAt + 1)
        } else if (closing != null) {
            editable.replace(insertAt, selectedEnd, "$symbol$closing")
            setSelection(insertAt + symbol.length)
        } else {
            editable.replace(insertAt, selectedEnd, symbol)
            setSelection(insertAt + symbol.length)
        }
    }

    fun deleteBackward() {
        val editable = text ?: return
        val start = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)
        if (start != end) {
            editable.delete(minOf(start, end), maxOf(start, end))
            setSelection(minOf(start, end))
            return
        }
        if (start == 0) return
        val paired = OPEN_TO_CLOSE[editable[start - 1]] == editable.getOrNull(start)
        val from = start - 1
        val to = if (paired) start + 1 else start
        editable.delete(from, to)
        setSelection(from)
    }

    fun jumpToLine(oneBasedLine: Int) {
        val source = text ?: return
        val target = (oneBasedLine - 1).coerceIn(0, (layout?.lineCount ?: 1) - 1)
        val offset = layout?.getLineStart(target)?.coerceIn(0, source.length) ?: 0
        setSelection(offset)
        post { bringPointIntoView(offset) }
    }

    fun currentLine(): Int = getActiveLineIndex() + 1

    fun symbolLines(): List<Pair<String, Int>> {
        val editable = text ?: return emptyList()
        val source = editable.toString()
        val symbols = mutableListOf<Pair<String, Int>>()
        val regex = Regex("""^\s*(?:(?:public|private|protected|internal|static|async|export|fun|def|fn|class|interface|object|struct|enum|function)\s+)+([A-Za-z_$][\w$]*)""")
        source.lineSequence().forEachIndexed { index, line ->
            regex.find(line)?.groupValues?.getOrNull(1)?.let { symbols += it to index + 1 }
        }
        return symbols
    }

    fun duplicateCurrentLine() = transformCurrentLine { line -> listOf(line, line) }

    fun toggleCommentCurrentLine() {
        transformCurrentLine { line ->
            if (line.trimStart().startsWith(commentPrefix)) {
                val indent = line.takeWhile { it.isWhitespace() }
                listOf(indent + line.trimStart().removePrefix(commentPrefix).removePrefix(" "))
            } else {
                val indent = line.takeWhile { it.isWhitespace() }
                listOf(indent + commentPrefix + " " + line.trimStart())
            }
        }
    }

    fun moveCurrentLine(direction: Int) {
        if (direction != -1 && direction != 1) return
        val source = text?.toString() ?: return
        val lines = source.split('\n').toMutableList()
        val active = getActiveLineIndex().coerceIn(lines.indices)
        val target = active + direction
        if (target !in lines.indices) return
        val column = (selectionStart - (layout?.getLineStart(active) ?: 0)).coerceAtLeast(0)
        val current = lines[active]
        lines[active] = lines[target]
        lines[target] = current
        setCodeContent(lines.joinToString("\n"))
        setSelection(offsetForLine(lines, target) + column.coerceAtMost(lines[target].length))
        onTextModified?.invoke(text?.toString().orEmpty())
    }

    fun formatCode() {
        val source = text?.toString() ?: return
        val formatted = source.lines().joinToString("\n") { it.trimEnd() }
        if (formatted != source) {
            setCodeContent(formatted)
            onTextModified?.invoke(formatted)
        }
    }

    fun selectNextOccurrence() {
        val source = text ?: return
        val start = minOf(selectionStart, selectionEnd).coerceAtLeast(0)
        val end = maxOf(selectionStart, selectionEnd).coerceAtMost(source.length)
        val selected = source.subSequence(start, end).toString().takeIf { it.isNotBlank() }
            ?: return
        val next = source.indexOf(selected, end).takeIf { it >= 0 } ?: source.indexOf(selected)
        if (next >= 0 && (next < start || next >= end)) setSelection(next, next + selected.length)
    }

    fun highlightErrorLine(oneBasedLine: Int) {
        errorLineNumber = oneBasedLine
        invalidate()
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (!isApplyingSpans && text != null) {
            updateBracketHighlight(selStart)
            onCursorMoved?.invoke(selStart, selEnd)
        }
        updateInlineSuggestion(selStart)
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_TAB) {
            val suffix = inlineSuggestionSuffix
            val editable = text
            if (editable != null && !suffix.isNullOrEmpty()) {
                val cursor = selectionStart.coerceAtLeast(0)
                editable.insert(cursor, suffix)
                setSelection(cursor + suffix.length)
                return true
            }
            if (editable != null) {
                val cursor = selectionStart.coerceAtLeast(0)
                editable.insert(cursor, "    ")
                setSelection(cursor + 4)
                return true
            }
        }
        val typed = event?.unicodeChar?.takeIf { it != 0 }?.toChar()
        if (typed != null && typed in OPEN_TO_CLOSE.keys) {
            insertSymbolAtCursor(typed.toString())
            return true
        }
        if (typed != null && typed in CLOSE_CHARS) {
            val editable = text
            val cursor = selectionStart.coerceAtLeast(0)
            if (editable != null && cursor < editable.length && editable[cursor] == typed) {
                setSelection(cursor + 1)
                return true
            }
        }
        if (keyCode == android.view.KeyEvent.KEYCODE_DEL && selectionStart == selectionEnd && selectionStart > 0) {
            val editable = text ?: return super.onKeyDown(keyCode, event)
            val cursor = selectionStart
            if (cursor < editable.length && OPEN_TO_CLOSE[editable[cursor - 1]] == editable[cursor]) {
                editable.delete(cursor - 1, cursor + 1)
                setSelection(cursor - 1)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && event.x < gutterWidthPx && layout != null) {
            val line = layout?.getLineForVertical((event.y - totalPaddingTop).toInt()) ?: -1
            if (line in foldableLines()) {
                toggleFold(line)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        val textLayout = layout
        if (textLayout != null) {
            val activeLine = getActiveLineIndex()

            // Active line remains black to preserve the two-color theme.
            if (activeLine in 0 until textLayout.lineCount) {
                val top = (textLayout.getLineTop(activeLine) + totalPaddingTop).toFloat()
                val bottom = (textLayout.getLineBottom(activeLine) + totalPaddingTop).toFloat()
                canvas.drawRect(gutterWidthPx.toFloat(), top, width.toFloat(), bottom, activeLineBgPaint)
            }

            // Compiler errors are indicated with white markers rather than a colored fill.
            val errIdx = errorLineNumber - 1
            if (errIdx in 0 until textLayout.lineCount) {
                val top = (textLayout.getLineTop(errIdx) + totalPaddingTop).toFloat()
                val bottom = (textLayout.getLineBottom(errIdx) + totalPaddingTop).toFloat()
                canvas.drawRect(gutterWidthPx.toFloat(), top, width.toFloat(), bottom, errorLineBgPaint)
            }
        }

        super.onDraw(canvas)

        if (hasFocus()) inlineSuggestionSuffix?.let { suffix ->
            val cursor = selectionStart.coerceIn(0, text?.length ?: 0)
            val line = textLayout?.getLineForOffset(cursor) ?: 0
            val x = compoundPaddingLeft + (textLayout?.getPrimaryHorizontal(cursor) ?: 0f) - scrollX
            val y = (textLayout?.getLineBaseline(line) ?: 0) + totalPaddingTop
            canvas.drawText(suffix, x, y.toFloat(), ghostTextPaint)
        }

        // Draw Phase 4 LSP Red/White Squiggle Underlines
        if (textLayout != null && diagnostics.isNotEmpty()) {
            val startX = gutterWidthPx + (12f * density)
            val waveStep = 4f * density
            val waveAmp = 1.6f * density
            diagnostics.forEach { marker ->
                val idx = marker.oneBasedLine - 1
                if (idx in 0 until textLayout.lineCount) {
                    val y = (textLayout.getLineBottom(idx) + totalPaddingTop - (2f * density))
                    val lineEnd = (startX + textLayout.getLineWidth(idx)).coerceAtLeast(startX + 48f * density)
                    squigglePath.reset()
                    squigglePath.moveTo(startX, y)
                    var x = startX
                    var up = true
                    while (x < lineEnd) {
                        val nextX = (x + waveStep).coerceAtMost(lineEnd)
                        squigglePath.lineTo(nextX, if (up) y - waveAmp else y + waveAmp)
                        up = !up
                        x = nextX
                    }
                    canvas.drawPath(
                        squigglePath,
                        if (marker.isError) errorUnderlinePaint else warningUnderlinePaint
                    )
                }
            }
        }

        // Draw Pitch-Black Gutter + 1dp Divider + Line Numbers
        canvas.drawRect(0f, 0f, gutterWidthPx.toFloat(), height.toFloat(), gutterBgPaint)
        canvas.drawLine(
            gutterWidthPx.toFloat(),
            0f,
            gutterWidthPx.toFloat(),
            height.toFloat(),
            gutterDividerPaint
        )

        if (textLayout != null) {
            val activeLine = getActiveLineIndex()
            val rightX = gutterWidthPx - (8f * density)
            val foldable = foldableLines()
            val collapsed = collapsedFoldEndLines()
            val firstVisibleLine = textLayout.getLineForVertical(
                (viewportTop - totalPaddingTop).coerceAtLeast(0)
            )
            val lastVisibleLine = textLayout.getLineForVertical(
                (viewportTop + viewportHeight - totalPaddingTop).coerceAtLeast(0)
            )
            val firstLine = (firstVisibleLine - VIEWPORT_LINE_BUFFER).coerceAtLeast(0)
            val lastLine = (lastVisibleLine + VIEWPORT_LINE_BUFFER)
                .coerceAtMost(textLayout.lineCount - 1)
            for (line in firstLine..lastLine) {
                if (line in collapsed) continue
                val baseline = (textLayout.getLineBaseline(line) + totalPaddingTop).toFloat()
                val paint = if (line == activeLine) activeLineNumberPaint else lineNumberPaint
                canvas.drawText((line + 1).toString(), rightX, baseline, paint)
                if (line in foldable) {
                    canvas.drawText(if (line in collapsedFolds) ">" else "v", 5f * density, baseline, activeLineNumberPaint)
                }
                gitChangedLines[line + 1]?.let { marker ->
                    val markerPaint = Paint().apply {
                        color = if (marker == "+") COLOR_GIT_ADDED else COLOR_GIT_MODIFIED
                        strokeWidth = 3f * density
                    }
                    canvas.drawLine(1.5f * density, textLayout.getLineTop(line) + totalPaddingTop.toFloat(),
                        1.5f * density, textLayout.getLineBottom(line) + totalPaddingTop.toFloat(), markerPaint)
                }
            }
        }
    }

    private fun transformCurrentLine(transform: (String) -> List<String>) {
        val editable = text ?: return
        val line = getActiveLineIndex()
        val start = layout?.getLineStart(line) ?: 0
        val end = layout?.getLineEnd(line)?.let { if (it > start && editable[it - 1] == '\n') it - 1 else it }
            ?: editable.length
        val lines = transform(editable.subSequence(start, end).toString())
        val replacement = lines.joinToString("\n")
        editable.replace(start, end, replacement)
        setSelection((start + replacement.length).coerceAtMost(editable.length))
    }

    private fun toggleFold(line: Int) {
        val range = foldableLines()[line] ?: return
        val source = text ?: return
        val layout = layout ?: return
        if (line + 1 >= layout.lineCount) return
        val closeLine = layout.getLineForOffset(range)
        val start = layout.getLineStart(line + 1)
        val end = layout.getLineStart(closeLine)
        if (end <= start) return
        if (collapsedFolds.remove(line)) {
            source.getSpans(start, end, CollapsedFoldSpan::class.java).forEach(source::removeSpan)
            source.getSpans(start, end, CollapsedFoldForegroundSpan::class.java).forEach(source::removeSpan)
        } else {
            collapsedFolds += line
            source.setSpan(CollapsedFoldSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            source.setSpan(CollapsedFoldForegroundSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        invalidate()
    }

    private fun foldableLines(): Map<Int, Int> {
        cachedFoldableLines?.let { return it }
        val source = text ?: return emptyMap()
        if (largeFileMode || source.length >= LARGE_FILE_CHARACTER_THRESHOLD) return emptyMap()
        val result = mutableMapOf<Int, Int>()
        var line = 0
        val stack = mutableListOf<Pair<Int, Int>>()
        source.forEachIndexed { index, character ->
            when (character) {
                '{' -> stack.add(index to line)
                '}' -> if (stack.isNotEmpty()) {
                    val (_, openLine) = stack.removeAt(stack.lastIndex)
                    result[openLine] = index
                }
            }
            if (character == '\n') line++
        }
        return result.toMap().also { cachedFoldableLines = it }
    }

    private fun collapsedFoldEndLines(): Set<Int> {
        val layout = layout ?: return emptySet()
        val foldable = foldableLines()
        return collapsedFolds.mapNotNull { openLine ->
            foldable[openLine]?.let(layout::getLineForOffset)
        }.flatMap { endLine ->
            val startLine = collapsedFolds.firstOrNull { key ->
                foldable[key]?.let(layout::getLineForOffset) == endLine
            } ?: return@flatMap emptyList()
            (startLine + 1 until endLine).toList()
        }.toSet()
    }

    private fun offsetForLine(lines: List<String>, line: Int): Int =
        lines.take(line).sumOf { it.length + 1 }

    private class CollapsedFoldSpan : LineHeightSpan {
        override fun chooseHeight(
            text: CharSequence?,
            start: Int,
            end: Int,
            spanstartv: Int,
            v: Int,
            fm: Paint.FontMetricsInt
        ) {
            fm.top = 0
            fm.ascent = 0
            fm.descent = 0
            fm.bottom = 0
            fm.leading = 0
        }
    }

    private class CollapsedFoldForegroundSpan : ForegroundColorSpan(Color.BLACK)

    private fun getActiveLineIndex(): Int {
        val pos = selectionStart.coerceAtLeast(0)
        val layout = layout ?: return 0
        return layout.getLineForOffset(pos.coerceAtMost(text?.length ?: 0))
    }

    private fun updateInlineSuggestion(cursorOffset: Int = selectionStart) {
        if (largeFileMode || (text?.length ?: 0) >= LARGE_FILE_CHARACTER_THRESHOLD) {
            inlineSuggestionSuffix = null
            return
        }
        val source = text ?: return
        val cursor = cursorOffset.coerceIn(0, source.length)
        val lineStart = source.lastIndexOf('\n', cursor - 1) + 1
        val nextLine = source.indexOf('\n', cursor)
        val lineEnd = if (nextLine < 0) source.length else nextLine
        if (cursor != lineEnd) {
            inlineSuggestionSuffix = null
            return
        }
        val prefix = Regex("[A-Za-z_$][\\w$]*$")
            .find(source.substring(lineStart, cursor))
            ?.value
            ?.takeIf { it.length >= 2 }
        inlineSuggestionSuffix = if (prefix == null) {
            null
        } else {
            val identifiers = knownIdentifiers ?: Regex("[A-Za-z_$][\\w$]*")
                .findAll(source)
                .map { it.value }
                .toSet()
                .also { knownIdentifiers = it }
            identifiers.firstOrNull { it.length > prefix.length && it.startsWith(prefix) }
                ?.removePrefix(prefix)
        }
    }

    private fun applySyntaxHighlighting() {
        val editable = text ?: return
        isApplyingSpans = true
        try {
            syntaxSpans.forEach(editable::removeSpan)
            syntaxSpans.clear()
            val textLayout = layout
            val firstVisibleLine = if (textLayout == null) 0 else {
                textLayout.getLineForVertical((viewportTop - totalPaddingTop).coerceAtLeast(0))
            }
            val lastVisibleLine = if (textLayout == null) {
                minOf(149, maxOf(0, lineCount - 1))
            } else {
                textLayout.getLineForVertical(
                    (viewportTop + viewportHeight - totalPaddingTop).coerceAtLeast(0)
                )
            }
            val firstLine = (firstVisibleLine - VIEWPORT_LINE_BUFFER).coerceAtLeast(0)
            val lastLine = (lastVisibleLine + VIEWPORT_LINE_BUFFER)
                .coerceAtMost((textLayout?.lineCount ?: lineCount) - 1)
            val start = textLayout?.getLineStart(firstLine) ?: 0
            val requestedEnd = textLayout?.getLineEnd(lastLine) ?: minOf(editable.length, 100_000)
            val end = minOf(requestedEnd, start + MAX_HIGHLIGHT_CHARS).coerceAtLeast(start)
            val visibleText = editable.subSequence(start, end)
            TOKEN_REGEX.findAll(visibleText).forEach { match ->
                val token = match.value
                val tokenStart = start + match.range.first
                val tokenEnd = start + match.range.last + 1

                val color = when {
                    token.startsWith("//") || token.startsWith("/*") || token.startsWith("#") -> COLOR_COMMENT
                    token.startsWith("\"") || token.startsWith("'") -> COLOR_STRING
                    token.startsWith("@") -> COLOR_TYPE
                    token in KEYWORDS -> COLOR_KEYWORD
                    token.first().isUpperCase() -> COLOR_TYPE
                    tokenEnd < editable.length && editable[tokenEnd] == '(' -> COLOR_FUNCTION
                    else -> COLOR_VARIABLE
                }

                val span = ForegroundColorSpan(color)
                editable.setSpan(span, tokenStart, tokenEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                syntaxSpans += span
            }
            updateBracketHighlight(selectionStart)
        } finally {
            isApplyingSpans = false
        }
    }

    private fun updateBracketHighlight(cursor: Int) {
        val editable = text ?: return
        bracketBackgroundSpans.forEach(editable::removeSpan)
        bracketBackgroundSpans.clear()

        if (largeFileMode || editable.length >= LARGE_FILE_CHARACTER_THRESHOLD) return
        val pair = findMatchingBracket(editable, cursor) ?: return
        listOf(pair.first, pair.second).forEach { position ->
            val span = BackgroundColorSpan(COLOR_BRACKET_BG)
            editable.setSpan(span, position, position + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            bracketBackgroundSpans += span
        }
    }

    private fun findMatchingBracket(src: CharSequence, cursor: Int): Pair<Int, Int>? {
        for (pos in intArrayOf(cursor, cursor - 1)) {
            if (pos !in src.indices) continue
            val ch = src[pos]
            val target = BRACKET_PAIRS[ch] ?: continue
            val dir = if (ch in BRACKET_OPENERS) 1 else -1
            var depth = 0
            var i = pos
            while (i in src.indices) {
                if (src[i] == ch) depth++ else if (src[i] == target) depth--
                if (depth == 0) return pos to i
                i += dir
            }
        }
        return null
    }

    companion object {
        private const val LARGE_FILE_CHARACTER_THRESHOLD = 2 * 1024 * 1024
        private const val LARGE_FILE_CHANGE_DELAY_MS = 250L
        private const val VIEWPORT_LINE_BUFFER = 50
        private const val MAX_HIGHLIGHT_CHARS = 100_000
        private const val HIGHLIGHT_DELAY_MS = 30L
        private const val VIEWPORT_HIGHLIGHT_DELAY_MS = 100L
        private val COLOR_KEYWORD = Color.parseColor("#569CD6")
        private val COLOR_STRING = Color.parseColor("#CE9178")
        private val COLOR_FUNCTION = Color.parseColor("#DCDCAA")
        private val COLOR_COMMENT = Color.parseColor("#6A9955")
        private val COLOR_TYPE = Color.parseColor("#4EC9B0")
        private val COLOR_VARIABLE = Color.parseColor("#9CDCFE")
        private val COLOR_BRACKET_BG = Color.parseColor("#000000")
        private val COLOR_GIT_ADDED = Color.parseColor("#4CAF50")
        private val COLOR_GIT_MODIFIED = Color.parseColor("#569CD6")
        private val OPEN_TO_CLOSE = mapOf('(' to ')', '{' to '}', '[' to ']', '"' to '"', '\'' to '\'')
        private val CLOSE_CHARS = setOf(')', '}', ']', '"', '\'')
        private val BRACKET_PAIRS = mapOf(
            '(' to ')', '{' to '}', '[' to ']',
            ')' to '(', '}' to '{', ']' to '['
        )
        private val BRACKET_OPENERS = setOf('(', '{', '[')

        private val KEYWORDS = setOf(
            "package", "import", "class", "interface", "object", "data", "sealed", "enum",
            "fun", "val", "var", "if", "else", "when", "for", "while", "do", "return",
            "try", "catch", "finally", "throw", "private", "public", "protected", "internal",
            "override", "suspend", "inline", "companion", "lateinit", "by", "in", "is", "as",
            "true", "false", "null", "void", "static", "final", "new", "extends", "implements",
            "def", "async", "await", "const", "let", "function", "export", "from", "func",
            "struct", "impl", "fn", "mut", "pub", "use", "match", "int", "char", "float",
            "double", "include", "namespace", "std", "auto", "bool", "typename"
        )

        private val TOKEN_REGEX = Regex(
            """(//[^\n]*|/\*[\s\S]*?\*/|#[^\n]*|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|@[A-Za-z_][A-Za-z0-9_]*|\b[A-Z][A-Za-z0-9_]*\b|\b[a-z_][A-Za-z0-9_]*(?=\s*\()|\b[a-z_][A-Za-z0-9_]*\b)"""
        )
    }
}
