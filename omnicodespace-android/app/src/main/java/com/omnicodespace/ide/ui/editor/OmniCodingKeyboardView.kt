package com.omnicodespace.ide.ui.editor

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import com.omnicodespace.ide.R

class OmniCodingKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onHideKeyboard: (() -> Unit)? = null
    var onUndo: (() -> Unit)? = null
    var onRedo: (() -> Unit)? = null
    var onSystemKeyboard: (() -> Unit)? = null
    private var targetEditor: AppCompatEditText? = null
    private var controlPressed = false
    private var altPressed = false

    init {
        LayoutInflater.from(context).inflate(R.layout.view_coding_keyboard, this, true)
        val navigation = findViewById<LinearLayout>(R.id.codingKeyboardNavigationRow)
        val symbols = findViewById<LinearLayout>(R.id.codingKeyboardSymbolRow)
        val letters = findViewById<LinearLayout>(R.id.codingKeyboardLetters)
        val snippets = findViewById<LinearLayout>(R.id.codingKeyboardSnippets)

        listOf("ESC", "TAB", "CTRL", "ALT", "←", "↓", "↑", "→", "HOME", "END", "UNDO", "REDO", "SYS", "Hide KB ⌄")
            .forEach { label ->
                navigation.addView(makeKey(label, 48, 36) {
                    when (label) {
                        "CTRL" -> controlPressed = !controlPressed
                        "ALT" -> altPressed = !altPressed
                        "UNDO" -> onUndo?.invoke()
                        "REDO" -> onRedo?.invoke()
                        "SYS" -> onSystemKeyboard?.invoke()
                        "Hide KB ⌄" -> onHideKeyboard?.invoke()
                        else -> sendSpecialKey(label)
                    }
                })
            }

        "1234567890{}()[];:=<>/\\|&\$#\"'~_".forEach { character ->
            val label = character.toString()
            symbols.addView(makeKey(label, 34, 36) { insert(label) })
        }

        listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEach { row ->
            val keyRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            row.forEach { character ->
                val label = character.toString()
                keyRow.addView(makeKey(label, 36, 38) { sendCharacter(label) })
            }
            letters.addView(keyRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        listOf("SPACE", "->", "=>", "!=", "==", "&&", "||", "ENTER", "BKSP").forEach { label ->
            snippets.addView(makeKey(label, if (label == "SPACE") 70 else 46, 36) {
                when (label) {
                    "SPACE" -> insert(" ")
                    "ENTER" -> insert("\n")
                    "BKSP" -> deleteBeforeCursor()
                    else -> insert(label)
                }
            })
        }
    }

    fun setTargetEditor(editor: AppCompatEditText) {
        targetEditor = editor
    }

    private fun makeKey(label: String, widthDp: Int, heightDp: Int, action: () -> Unit): View {
        val density = resources.displayMetrics.density
        val key = TextView(context).apply {
            text = label
            textSize = if (label.length > 3) 9f else 12f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                setStroke((density).toInt().coerceAtLeast(1), Color.rgb(42, 42, 42))
                cornerRadius = 4f * density
            }
            isHapticFeedbackEnabled = true
            setOnClickListener {
                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                action()
            }
            setOnLongClickListener {
                showAlternates(this, label)
                true
            }
            contentDescription = label
        }
        return key.apply {
            layoutParams = LayoutParams((widthDp * density).toInt(), (heightDp * density).toInt()).apply {
                marginEnd = (2 * density).toInt()
                bottomMargin = (2 * density).toInt()
            }
        }
    }

    private fun showAlternates(anchor: View, label: String) {
        val options = when (label) {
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
        if (controlPressed) {
            val control = value.single().uppercaseChar().code - 64
            targetEditor?.text?.insert(cursorStart(), control.toChar().toString())
        } else {
            insert(value)
        }
        controlPressed = false
        altPressed = false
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
            "HOME" -> {
                val cursor = cursorStart()
                val lineStart = editor.text?.toString()?.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0))
                    ?.plus(1) ?: 0
                editor.setSelection(lineStart.coerceIn(0, editor.length()))
            }
            "END" -> {
                val cursor = cursorStart()
                val lineEnd = editor.text?.indexOf('\n', cursor)?.takeIf { it >= 0 } ?: editor.length()
                editor.setSelection(lineEnd)
            }
        }
        altPressed = false
    }

    private fun moveCursorToWord(direction: Int) {
        val editor = targetEditor ?: return
        val text = editor.text?.toString().orEmpty()
        var cursor = cursorStart().coerceIn(0, text.length)
        if (direction < 0) {
            while (cursor > 0 && text[cursor - 1].isWhitespace()) cursor--
            while (cursor > 0 && !text[cursor - 1].isWhitespace()) cursor--
        } else {
            while (cursor < text.length && !text[cursor].isWhitespace()) cursor++
            while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        }
        editor.setSelection(cursor)
    }

    private fun moveCursor(delta: Int) {
        val editor = targetEditor ?: return
        editor.setSelection((cursorStart() + delta).coerceIn(0, editor.length()))
    }

    private fun moveCursorToAdjacentLine(editor: AppCompatEditText, lineDelta: Int) {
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
        editor.setSelection((targetLineStart + column).coerceAtMost(targetLineEnd))
    }

    private fun insert(value: String) {
        val editor = targetEditor ?: return
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        editor.text?.replace(minOf(start, end), maxOf(start, end), value)
        editor.setSelection(minOf(start, end) + value.length)
    }

    private fun deleteBeforeCursor() {
        val editor = targetEditor ?: return
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        val from = if (start == end) (start - 1).coerceAtLeast(0) else minOf(start, end)
        editor.text?.delete(from, maxOf(start, end))
        editor.setSelection(from)
    }

    private fun cursorStart(): Int = targetEditor?.selectionStart?.coerceAtLeast(0) ?: 0
}
