package com.omnicodespace.ide.ui.auth

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
import com.omnicodespace.ide.data.supabase.WorkspaceSyncRepository
import com.omnicodespace.ide.security.SecureTokenVault
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Github
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

sealed interface AuthUiState {
    data class Unauthenticated(
        val isLoading: Boolean = false,
        val errorMessage: String? = null
    ) : AuthUiState

    data class LocalMode(
        val workspacePath: String,
        val isUpgrading: Boolean = false,
        val errorMessage: String? = null
    ) : AuthUiState

    data class Authenticated(
        val userId: String,
        val email: String,
        val githubConnected: Boolean,
        val githubUsername: String? = null,
        val displayName: String? = null,
        val photoUrl: String? = null
    ) : AuthUiState
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val supabase: SupabaseClient,
    private val syncRepository: WorkspaceSyncRepository,
    private val localWorkspaceManager: LocalWorkspaceManager,
    private val tokenVault: SecureTokenVault,
    private val googleAuthController: GoogleAuthController
) : ViewModel() {

    private val _uiState = MutableStateFlow<AuthUiState>(AuthUiState.Unauthenticated())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        restoreSessionOrLocalMode()
    }

    private fun restoreSessionOrLocalMode() {
        val currentUser = supabase.auth.currentUserOrNull()
        if (currentUser != null) {
            _uiState.value = AuthUiState.Authenticated(
                userId = currentUser.id,
                email = currentUser.email?.takeIf { it.isNotBlank() }
                    ?: tokenVault.getGoogleEmail().orEmpty(),
                githubConnected = !tokenVault.getGitHubProviderToken().isNullOrBlank(),
                githubUsername = tokenVault.getGitHubUsername(),
                displayName = tokenVault.getGoogleDisplayName(),
                photoUrl = tokenVault.getGooglePhotoUrl()
            )
        } else if (tokenVault.getWorkspaceMode() == "LOCAL") {
            enterLocalFirstMode()
        }
    }

    /**
     * Opens the native Credential Manager account chooser without leaving the app.
     */
    fun signInWithNativeGoogle(activity: Activity) {
        viewModelScope.launch {
            val previousState = _uiState.value
            _uiState.value = when (previousState) {
                is AuthUiState.LocalMode -> previousState.copy(isUpgrading = true, errorMessage = null)
                else -> AuthUiState.Unauthenticated(isLoading = true)
            }

            try {
                val rawNonce = UUID.randomUUID().toString()
                val account = googleAuthController.requestAccount(activity, rawNonce)
                syncRepository.signInWithGoogleIdToken(account.idToken, rawNonce)
                    .onSuccess { userId ->
                        tokenVault.saveGoogleAccount(
                            account.idToken,
                            account.email,
                            account.displayName,
                            account.photoUrl
                        )
                        _uiState.value = AuthUiState.Authenticated(
                            userId = userId,
                            email = account.email,
                            githubConnected = !tokenVault.getGitHubProviderToken().isNullOrBlank(),
                            githubUsername = tokenVault.getGitHubUsername(),
                            displayName = account.displayName,
                            photoUrl = account.photoUrl
                        )
                    }
                    .onFailure { error ->
                        reportAuthError(previousState, readableAuthError(error))
                    }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                reportAuthError(previousState, readableAuthError(error))
            }
        }
    }

    /**
     * Skip Login (Local-First Mode): provisions /files/workspaces/local/ without requiring any account.
     */
    fun enterLocalFirstMode() {
        viewModelScope.launch {
            tokenVault.setWorkspaceMode("LOCAL")
            val project = localWorkspaceManager.indexDefaultLocalProject()
            _uiState.value = AuthUiState.LocalMode(workspacePath = project.rootPath)
        }
    }

    /**
     * Links GitHub OAuth via Supabase with repo & workflow scopes.
     */
    fun connectGitHubOAuth(activity: Activity) {
        viewModelScope.launch {
            val oauthUrl = supabase.auth.getOAuthUrl(
                provider = Github,
                redirectUrl = "omnicodespace://auth-callback"
            ) {
                scopes.addAll(listOf("repo", "workflow", "read:user"))
            }
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(oauthUrl)))
        }
    }

    fun handleGitHubOAuthCallback(callbackUri: Uri) {
        viewModelScope.launch {
            val fragment = callbackUri.fragment.orEmpty()
            val params = fragment.split("&")
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx > 0) part.substring(0, idx) to Uri.decode(part.substring(idx + 1)) else null
                }.toMap()

            val providerToken = params["provider_token"]
            if (!providerToken.isNullOrBlank()) {
                tokenVault.saveGitHubProviderToken(providerToken, null)
                syncRepository.upsertWorkspaceMetadata(
                    workspaceName = "local",
                    githubRepoUrl = null,
                    providerToken = providerToken
                )
                val current = _uiState.value
                if (current is AuthUiState.Authenticated) {
                    _uiState.value = current.copy(githubConnected = true)
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            runCatching { supabase.auth.signOut() }
            tokenVault.clearAllTokens()
            tokenVault.setWorkspaceMode("LOCAL")
            val project = localWorkspaceManager.indexDefaultLocalProject()
            _uiState.value = AuthUiState.LocalMode(workspacePath = project.rootPath)
        }
    }

    private fun reportAuthError(previous: AuthUiState, message: String) {
        _uiState.value = when (previous) {
            is AuthUiState.LocalMode -> previous.copy(isUpgrading = false, errorMessage = message)
            else -> AuthUiState.Unauthenticated(isLoading = false, errorMessage = message)
        }
    }

    private fun readableAuthError(error: Throwable): String {
        if (error is GoogleSignInCancelledException) {
            return "Google sign-in was canceled. You can try again or continue working locally."
        }
        val causeChain = generateSequence(error) { it.cause }
        if (causeChain.any {
                it is IOException ||
                    it.javaClass.simpleName.contains("timeout", ignoreCase = true) ||
                    it.javaClass.simpleName.contains("network", ignoreCase = true)
            }
        ) {
            return "Network error during Google sign-in. Check your connection and try again."
        }
        return error.localizedMessage?.takeIf { it.isNotBlank() }
            ?: "Google sign-in failed. Please try again or continue working locally."
    }
}
