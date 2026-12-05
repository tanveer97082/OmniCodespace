package com.omnicodespace.ide

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import com.omnicodespace.ide.ui.WorkspaceActivity
import com.omnicodespace.ide.ui.auth.AuthUiState
import com.omnicodespace.ide.ui.auth.AuthViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

/**
 * Pure Native Android XML AppCompatActivity Launcher (NO Jetpack Compose).
 * Handles In-App Native Google CredentialManager Auth, Skip Login (Local-First Mode),
 * and Supabase GitHub OAuth Deep-Link callbacks before routing to WorkspaceActivity.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val authViewModel: AuthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        setContentView(R.layout.activity_login)
        applyImeInsets(findViewById(android.R.id.content))
        handleOAuthDeepLink(intent)

        val btnGoogle = findViewById<Button>(R.id.btnContinueGoogle)
        val btnSkipLocal = findViewById<Button>(R.id.btnSkipLoginLocal)
        val progress = findViewById<ProgressBar>(R.id.authProgressBar)
        val tvError = findViewById<TextView>(R.id.tvAuthError)

        btnGoogle.setOnClickListener {
            authViewModel.signInWithNativeGoogle(this)
        }
        btnSkipLocal.setOnClickListener {
            authViewModel.enterLocalFirstMode()
        }

        lifecycleScope.launch {
            authViewModel.uiState.collect { state ->
                when (state) {
                    is AuthUiState.Unauthenticated -> {
                        progress.visibility = if (state.isLoading) View.VISIBLE else View.GONE
                        btnGoogle.isEnabled = !state.isLoading
                        btnSkipLocal.isEnabled = !state.isLoading
                        if (!state.errorMessage.isNullOrBlank()) {
                            tvError.visibility = View.VISIBLE
                            tvError.text = state.errorMessage
                        } else {
                            tvError.visibility = View.GONE
                        }
                    }

                    is AuthUiState.LocalMode,
                    is AuthUiState.Authenticated -> {
                        startActivity(Intent(this@MainActivity, WorkspaceActivity::class.java))
                        finish()
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthDeepLink(intent)
    }

    private fun handleOAuthDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "omnicodespace" && data.host == "auth-callback") {
            authViewModel.handleGitHubOAuthCallback(data)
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
