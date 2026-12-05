package com.omnicodespace.ide.ui.editor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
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
    var onTextModified: ((String) -> Unit)? = null
    var onCursorMoved: ((Int, Int) -> Unit)? = null

    private val highlightRunnable = Runnable { applySyntaxHighlighting() }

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
                errorLineNumber = -1
                removeCallbacks(highlightRunnable)
                postDelayed(highlightRunnable, 45L)
                onTextModified?.invoke(s?.toString().orEmpty())
                updateInlineSuggestion()
            }
        })
    }

    fun setCodeContent(content: String) {
        isApplyingSpans = true
        setText(content)
        isApplyingSpans = false
        errorLineNumber = -1
        applySyntaxHighlighting()
        updateInlineSuggestion()
    }

    fun setLspDiagnostics(markers: List<EditorDiagnosticMarker>) {
        diagnostics = markers
        invalidate()
    }

    fun insertSymbolAtCursor(symbol: String) {
        val editable = text ?: return
        val start = selectionStart.coerceAtLeast(0)
        val end = selectionEnd.coerceAtLeast(0)
        editable.replace(minOf(start, end), maxOf(start, end), symbol)
        setSelection(minOf(start, end) + symbol.length)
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
        return super.onKeyDown(keyCode, event)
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
            for (line in 0 until textLayout.lineCount) {
                val baseline = (textLayout.getLineBaseline(line) + totalPaddingTop).toFloat()
                val paint = if (line == activeLine) activeLineNumberPaint else lineNumberPaint
                canvas.drawText((line + 1).toString(), rightX, baseline, paint)
            }
        }
    }

    private fun getActiveLineIndex(): Int {
        val pos = selectionStart.coerceAtLeast(0)
        val layout = layout ?: return 0
        return layout.getLineForOffset(pos.coerceAtMost(text?.length ?: 0))
    }

    private fun updateInlineSuggestion(cursorOffset: Int = selectionStart) {
        val source = text?.toString().orEmpty()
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
            Regex("[A-Za-z_$][\\w$]*")
                .findAll(source)
                .map { it.value }
                .firstOrNull { it.length > prefix.length && it.startsWith(prefix) }
                ?.removePrefix(prefix)
        }
    }

    private fun applySyntaxHighlighting() {
        val editable = text ?: return
        isApplyingSpans = true
        try {
            editable.getSpans(0, editable.length, ForegroundColorSpan::class.java)
                .forEach { editable.removeSpan(it) }

            val source = editable.toString()
            TOKEN_REGEX.findAll(source).forEach { match ->
                val token = match.value
                val start = match.range.first
                val end = match.range.last + 1

                val color = when {
                    token.startsWith("//") || token.startsWith("/*") || token.startsWith("#") -> COLOR_COMMENT
                    token.startsWith("\"") || token.startsWith("'") -> COLOR_STRING
                    token.startsWith("@") -> COLOR_TYPE
                    token in KEYWORDS -> COLOR_KEYWORD
                    token.first().isUpperCase() -> COLOR_TYPE
                    end < source.length && source[end] == '(' -> COLOR_FUNCTION
                    else -> COLOR_VARIABLE
                }

                editable.setSpan(
                    ForegroundColorSpan(color),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            updateBracketHighlight(selectionStart)
        } finally {
            isApplyingSpans = false
        }
    }

    private fun updateBracketHighlight(cursor: Int) {
        val editable = text ?: return
        editable.getSpans(0, editable.length, BackgroundColorSpan::class.java)
            .forEach { editable.removeSpan(it) }

        val pair = findMatchingBracket(editable.toString(), cursor) ?: return
        editable.setSpan(
            BackgroundColorSpan(COLOR_BRACKET_BG),
            pair.first,
            pair.first + 1,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        editable.setSpan(
            BackgroundColorSpan(COLOR_BRACKET_BG),
            pair.second,
            pair.second + 1,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }

    private fun findMatchingBracket(src: String, cursor: Int): Pair<Int, Int>? {
        val pairs = mapOf('(' to ')', '{' to '}', '[' to ']', ')' to '(', '}' to '{', ']' to '[')
        val openers = setOf('(', '{', '[')
        for (pos in listOf(cursor, cursor - 1)) {
            if (pos !in src.indices) continue
            val ch = src[pos]
            val target = pairs[ch] ?: continue
            val dir = if (ch in openers) 1 else -1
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
        private val COLOR_KEYWORD = Color.parseColor("#569CD6")
        private val COLOR_STRING = Color.parseColor("#CE9178")
        private val COLOR_FUNCTION = Color.parseColor("#DCDCAA")
        private val COLOR_COMMENT = Color.parseColor("#6A9955")
        private val COLOR_TYPE = Color.parseColor("#4EC9B0")
        private val COLOR_VARIABLE = Color.parseColor("#9CDCFE")
        private val COLOR_BRACKET_BG = Color.parseColor("#000000")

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
