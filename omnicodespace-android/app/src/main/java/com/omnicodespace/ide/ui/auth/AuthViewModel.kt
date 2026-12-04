package com.omnicodespace.ide.ui.auth

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.omnicodespace.ide.BuildConfig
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
import kotlinx.coroutines.launch
import java.security.MessageDigest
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
        val githubUsername: String? = null
    ) : AuthUiState
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val supabase: SupabaseClient,
    private val syncRepository: WorkspaceSyncRepository,
    private val localWorkspaceManager: LocalWorkspaceManager,
    private val tokenVault: SecureTokenVault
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
                email = currentUser.email.orEmpty(),
                githubConnected = !tokenVault.getGitHubProviderToken().isNullOrBlank(),
                githubUsername = tokenVault.getGitHubUsername()
            )
        } else if (tokenVault.getWorkspaceMode() == "LOCAL") {
            enterLocalFirstMode()
        }
    }

    /**
     * In-App Native Google Login using Android CredentialManager + GetGoogleIdOption.
     * Opens the native Android bottom sheet listing device Gmail accounts with ZERO browser redirect.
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
                val hashedNonce = sha256Hex(rawNonce)

                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
                    .setAutoSelectEnabled(false)
                    .setNonce(hashedNonce)
                    .build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val credentialManager = CredentialManager.create(activity)
                val result = credentialManager.getCredential(activity, request)
                val credential = result.credential

                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                    val idToken = googleIdTokenCredential.idToken

                    syncRepository.signInWithGoogleIdToken(idToken, rawNonce)
                        .onSuccess { userId ->
                            _uiState.value = AuthUiState.Authenticated(
                                userId = userId,
                                email = googleIdTokenCredential.id,
                                githubConnected = !tokenVault.getGitHubProviderToken().isNullOrBlank(),
                                githubUsername = tokenVault.getGitHubUsername()
                            )
                        }
                        .onFailure { err ->
                            reportAuthError(previousState, err.message ?: "Supabase IDToken exchange failed")
                        }
                } else {
                    reportAuthError(previousState, "Unsupported credential returned by Android system")
                }
            } catch (e: GetCredentialException) {
                reportAuthError(previousState, e.localizedMessage ?: "Google account picker canceled")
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
            _uiState.value = AuthUiState.Unauthenticated()
        }
    }

    private fun reportAuthError(previous: AuthUiState, message: String) {
        _uiState.value = when (previous) {
            is AuthUiState.LocalMode -> previous.copy(isUpgrading = false, errorMessage = message)
            else -> AuthUiState.Unauthenticated(isLoading = false, errorMessage = message)
        }
    }

    private fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
