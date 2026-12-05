package com.omnicodespace.ide.ui.toolchains

import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class ToolchainsActivity : AppCompatActivity() {

    private val viewModel: ToolchainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        setContentView(R.layout.activity_toolchains)
        applyImeInsets(findViewById(android.R.id.content))

        val rv = findViewById<RecyclerView>(R.id.rvToolchains)
        val adapter = ToolchainAdapter(
            onInstallClick = { spec -> viewModel.installToolchain(spec) },
            onUninstallClick = { spec -> viewModel.uninstallToolchain(spec) }
        )
        ToolchainCatalogControls.attach(findViewById(android.R.id.content), viewModel, adapter)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        lifecycleScope.launch {
            viewModel.items.collect { list ->
                adapter.submitList(viewModel.filterItems(list))
            }
        }
    }

    private fun enableImmersiveFullscreen() {
        window.decorView.setBackgroundColor(Color.BLACK)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applyImeInsets(root: View) {
        val initialLeft = root.paddingLeft
        val initialTop = root.paddingTop
        val initialRight = root.paddingRight
        val initialBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            view.setPadding(
                initialLeft,
                initialTop,
                initialRight,
                initialBottom + insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
