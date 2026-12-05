package com.omnicodespace.ide.ui.window

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.omnicodespace.ide.R

/**
 * Phase 2 Native XML Floating Multi-Window Workspace Engine.
 * Supports drag-to-move, bottom-right drag-to-resize, minimize to bottom task-dock pill,
 * maximize, snap-to-split-screen (Top / Bottom / Left / Right), z-index focus bringToFront(), and close.
 */
class FloatingWindowManager(
    private val context: Context,
    private val rootContainer: FrameLayout,
    private val taskDockContainer: LinearLayout
) {

    enum class SnapMode { FREE, TOP_HALF, BOTTOM_HALF, LEFT_HALF, RIGHT_HALF, MAXIMIZED }

    data class ManagedWindow(
        val id: String,
        val title: String,
        val frameView: View,
        val contentHost: FrameLayout,
        var snapMode: SnapMode = SnapMode.FREE,
        var savedLeft: Int = 24,
        var savedTop: Int = 24,
        var savedWidth: Int = 780,
        var savedHeight: Int = 860,
        var dockPillView: TextView? = null
    )

    private val windows = LinkedHashMap<String, ManagedWindow>()
    private val density = context.resources.displayMetrics.density
    private val minWidthPx = (240 * density).toInt()
    private val minHeightPx = (200 * density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun openOrFocusWindow(
        id: String,
        title: String,
        contentView: View,
        initialWidthDp: Int = 340,
        initialHeightDp: Int = 400,
        onClosed: (() -> Unit)? = null,
        showWindowTitleBar: Boolean = true
    ): ManagedWindow {
        windows[id]?.let { existing ->
            restoreWindow(existing)
            focusWindow(existing)
            return existing
        }

        val frameView = LayoutInflater.from(context)
            .inflate(R.layout.layout_floating_window, rootContainer, false)

        val titleBar = frameView.findViewById<View>(R.id.windowTitleBar)
        val titleDivider = frameView.findViewById<View>(R.id.windowTitleDivider)
        val tvTitle = frameView.findViewById<TextView>(R.id.tvWindowTitle)
        val btnSnap = frameView.findViewById<TextView>(R.id.btnWindowSnap)
        val btnMinimize = frameView.findViewById<TextView>(R.id.btnWindowMinimize)
        val btnMaximize = frameView.findViewById<TextView>(R.id.btnWindowMaximize)
        val btnClose = frameView.findViewById<TextView>(R.id.btnWindowClose)
        val contentHost = frameView.findViewById<FrameLayout>(R.id.windowContentContainer)
        val resizeHandle = frameView.findViewById<View>(R.id.windowResizeHandle)

        tvTitle.text = title
        if (!showWindowTitleBar) {
            titleBar.visibility = View.GONE
            titleDivider.visibility = View.GONE
        }
        contentHost.addView(
            contentView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val cascadeOffset = (windows.size * 22 * density).toInt()
        val widthPx = (initialWidthDp * density).toInt().coerceAtLeast(minWidthPx)
        val heightPx = (initialHeightDp * density).toInt().coerceAtLeast(minHeightPx)
        val lp = FrameLayout.LayoutParams(widthPx, heightPx).apply {
            leftMargin = (12 * density).toInt() + cascadeOffset
            topMargin = (12 * density).toInt() + cascadeOffset
        }
        frameView.layoutParams = lp
        rootContainer.addView(frameView)

        val managed = ManagedWindow(
            id = id,
            title = title,
            frameView = frameView,
            contentHost = contentHost,
            savedLeft = lp.leftMargin,
            savedTop = lp.topMargin,
            savedWidth = widthPx,
            savedHeight = heightPx
        )
        windows[id] = managed

        // Focus elevation on tap anywhere inside window
        frameView.setOnTouchListener { _, _ ->
            focusWindow(managed)
            false
        }

        // Drag-to-move on top title bar
        var dragStartX = 0f
        var dragStartY = 0f
        var startLeft = 0
        var startTop = 0
        titleBar.setOnTouchListener { _, event ->
            focusWindow(managed)
            val params = frameView.layoutParams as FrameLayout.LayoutParams
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = event.rawX
                    dragStartY = event.rawY
                    startLeft = params.leftMargin
                    startTop = params.topMargin
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    managed.snapMode = SnapMode.FREE
                    val maxLeft = (rootContainer.width - params.width).coerceAtLeast(0)
                    val maxTop = (rootContainer.height - (40 * density).toInt()).coerceAtLeast(0)
                    params.leftMargin = (startLeft + (event.rawX - dragStartX).toInt()).coerceIn(0, maxLeft)
                    params.topMargin = (startTop + (event.rawY - dragStartY).toInt()).coerceIn(0, maxTop)
                    managed.savedLeft = params.leftMargin
                    managed.savedTop = params.topMargin
                    frameView.layoutParams = params
                    true
                }
                else -> false
            }
        }

        // Bottom-right corner drag-to-resize handle
        var resizeStartX = 0f
        var resizeStartY = 0f
        var startW = 0
        var startH = 0
        resizeHandle.setOnTouchListener { _, event ->
            focusWindow(managed)
            val params = frameView.layoutParams as FrameLayout.LayoutParams
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resizeStartX = event.rawX
                    resizeStartY = event.rawY
                    startW = frameView.width.coerceAtLeast(minWidthPx)
                    startH = frameView.height.coerceAtLeast(minHeightPx)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    managed.snapMode = SnapMode.FREE
                    val maxW = (rootContainer.width - params.leftMargin).coerceAtLeast(minWidthPx)
                    val maxH = (rootContainer.height - params.topMargin).coerceAtLeast(minHeightPx)
                    params.width = (startW + (event.rawX - resizeStartX).toInt()).coerceIn(minWidthPx, maxW)
                    params.height = (startH + (event.rawY - resizeStartY).toInt()).coerceIn(minHeightPx, maxH)
                    managed.savedWidth = params.width
                    managed.savedHeight = params.height
                    frameView.layoutParams = params
                    true
                }
                else -> false
            }
        }

        // Cycle Split-Screen Snap (Top -> Bottom -> Left -> Right -> Free)
        btnSnap.setOnClickListener {
            focusWindow(managed)
            val nextSnap = when (managed.snapMode) {
                SnapMode.FREE, SnapMode.MAXIMIZED -> SnapMode.TOP_HALF
                SnapMode.TOP_HALF -> SnapMode.BOTTOM_HALF
                SnapMode.BOTTOM_HALF -> SnapMode.LEFT_HALF
                SnapMode.LEFT_HALF -> SnapMode.RIGHT_HALF
                SnapMode.RIGHT_HALF -> SnapMode.FREE
            }
            applySnapMode(managed, nextSnap)
        }

        // Minimize to bottom task-dock pill
        btnMinimize.setOnClickListener { minimizeWindow(managed) }

        // Maximize / Restore toggle
        btnMaximize.setOnClickListener {
            focusWindow(managed)
            val next = if (managed.snapMode == SnapMode.MAXIMIZED) SnapMode.FREE else SnapMode.MAXIMIZED
            applySnapMode(managed, next)
        }

        // Close window
        btnClose.setOnClickListener {
            removeDockPill(managed)
            rootContainer.removeView(frameView)
            windows.remove(id)
            onClosed?.invoke()
        }

        focusWindow(managed)
        return managed
    }

    fun applySnapMode(window: ManagedWindow, mode: SnapMode) {
        val parentW = rootContainer.width
        val parentH = rootContainer.height
        if (parentW <= 0 || parentH <= 0) return

        val params = window.frameView.layoutParams as FrameLayout.LayoutParams
        window.snapMode = mode
        when (mode) {
            SnapMode.TOP_HALF -> {
                params.leftMargin = 0
                params.topMargin = 0
                params.width = parentW
                params.height = parentH / 2
            }
            SnapMode.BOTTOM_HALF -> {
                params.leftMargin = 0
                params.topMargin = parentH / 2
                params.width = parentW
                params.height = parentH / 2
            }
            SnapMode.LEFT_HALF -> {
                params.leftMargin = 0
                params.topMargin = 0
                params.width = parentW / 2
                params.height = parentH
            }
            SnapMode.RIGHT_HALF -> {
                params.leftMargin = parentW / 2
                params.topMargin = 0
                params.width = parentW / 2
                params.height = parentH
            }
            SnapMode.MAXIMIZED -> {
                params.leftMargin = 0
                params.topMargin = 0
                params.width = parentW
                params.height = parentH
            }
            SnapMode.FREE -> {
                params.leftMargin = window.savedLeft
                params.topMargin = window.savedTop
                params.width = window.savedWidth
                params.height = window.savedHeight
            }
        }
        window.frameView.layoutParams = params
    }

    fun minimizeWindow(window: ManagedWindow) {
        window.frameView.visibility = View.GONE
        if (window.dockPillView == null) {
            val pill = TextView(context).apply {
                text = window.title
                textSize = 11f
                setTextColor(context.getColor(R.color.omni_pure_white))
                typeface = android.graphics.Typeface.MONOSPACE
                setBackgroundResource(R.drawable.bg_dock_pill)
                setPadding((12 * density).toInt(), (4 * density).toInt(), (12 * density).toInt(), (4 * density).toInt())
                setOnClickListener {
                    restoreWindow(window)
                    focusWindow(window)
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (28 * density).toInt()
            ).apply {
                marginEnd = (8 * density).toInt()
            }
            pill.gravity = android.view.Gravity.CENTER
            taskDockContainer.addView(pill, lp)
            window.dockPillView = pill
        }
    }

    fun findWindow(id: String): ManagedWindow? = windows[id]

    fun restoreWindow(window: ManagedWindow) {
        window.frameView.visibility = View.VISIBLE
        removeDockPill(window)
    }

    fun closeWindow(window: ManagedWindow) {
        removeDockPill(window)
        rootContainer.removeView(window.frameView)
        windows.remove(window.id)
    }

    fun focusWindow(target: ManagedWindow) {
        target.frameView.bringToFront()
        windows.values.forEach { win ->
            win.frameView.setBackgroundResource(
                if (win.id == target.id) R.drawable.bg_window_focused else R.drawable.bg_window_unfocused
            )
            win.frameView.elevation = if (win.id == target.id) 12f * density else 2f * density
        }
    }

    private fun removeDockPill(window: ManagedWindow) {
        window.dockPillView?.let { pill ->
            taskDockContainer.removeView(pill)
            window.dockPillView = null
        }
    }
}
