package com.omnicodespace.ide.data.supabase

import com.omnicodespace.ide.security.SecureTokenVault
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class UserWorkspaceRecord(
    @SerialName("user_id") val userId: String,
    @SerialName("workspace_name") val workspaceName: String,
    @SerialName("github_repo_url") val githubRepoUrl: String? = null,
    @SerialName("github_branch") val githubBranch: String = "main",
    @SerialName("github_provider_token_hint") val githubTokenHint: String? = null,
    @SerialName("sync_mode") val syncMode: String = "HYBRID_CLOUD"
)

@Serializable
data class GitHubRepoSummary(
    val id: Long,
    val name: String,
    @SerialName("full_name") val fullName: String,
    @SerialName("clone_url") val cloneUrl: String,
    @SerialName("default_branch") val defaultBranch: String = "main",
    val private: Boolean = false
)

data class GitHubWorkflowRun(
    val name: String,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String
)

@Singleton
class WorkspaceSyncRepository @Inject constructor(
    private val supabase: SupabaseClient,
    private val tokenVault: SecureTokenVault,
    private val httpClient: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Native Google IDToken sign-in directly into Supabase Auth (zero browser redirect).
     */
    suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String? = null
    ): Result<String> = try {
        supabase.auth.signInWith(IDToken) {
            this.idToken = idToken
            this.provider = Google
            if (rawNonce != null) {
                this.nonce = rawNonce
            }
        }
        val userId = supabase.auth.currentUserOrNull()?.id
            ?: error("Supabase session established without user ID")
        tokenVault.setWorkspaceMode("CLOUD")
        Result.success(userId)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Result.failure(error)
    }

    /**
     * Persists linked GitHub repository metadata into Supabase `user_workspaces` table
     * while storing the raw GitHub provider_token inside AES256-GCM EncryptedSharedPreferences.
     */
    suspend fun upsertWorkspaceMetadata(
        workspaceName: String,
        githubRepoUrl: String?,
        branch: String = "main",
        providerToken: String? = null
    ): Result<Unit> = runCatching {
        val user = supabase.auth.currentUserOrNull() ?: error("User is not authenticated")

        if (!providerToken.isNullOrBlank()) {
            tokenVault.saveGitHubProviderToken(providerToken, null)
        }

        val tokenTail = (providerToken ?: tokenVault.getGitHubProviderToken())?.takeLast(6)
        val record = UserWorkspaceRecord(
            userId = user.id,
            workspaceName = workspaceName,
            githubRepoUrl = githubRepoUrl,
            githubBranch = branch,
            githubTokenHint = tokenTail?.let { "gho_****$it" }
        )

        supabase.postgrest["user_workspaces"].upsert(record)
    }

    /**
     * Lists authenticated user's GitHub repositories using the stored OAuth provider_token.
     */
    suspend fun fetchGitHubRepositories(): Result<List<GitHubRepoSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = tokenVault.getGitHubProviderToken()
                    ?: error("GitHub OAuth token missing. Connect GitHub first.")

                val request = Request.Builder()
                    .url("https://api.github.com/user/repos?sort=updated&per_page=50")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/vnd.github+json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("GitHub API error: HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    json.decodeFromString<List<GitHubRepoSummary>>(body)
                }
            }
        }

    /**
     * Creates a new GitHub repository on-demand when promoting a Local-First workspace to Cloud.
     */
    suspend fun createGitHubRepository(name: String, isPrivate: Boolean = true): Result<GitHubRepoSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = tokenVault.getGitHubProviderToken()
                    ?: error("GitHub OAuth token missing.")
                val payload = """{"name":"$name","private":$isPrivate,"auto_init":false}"""
                    .toRequestBody("application/json; charset=utf-8".toMediaType())

                val request = Request.Builder()
                    .url("https://api.github.com/user/repos")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/vnd.github+json")
                    .post(payload)
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Failed to create repo: HTTP ${response.code}")
                    }
                    json.decodeFromString(response.body?.string().orEmpty())
                }
            }
        }

    suspend fun dispatchWorkflow(
        repository: String,
        workflowFile: String,
        branch: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) {
                "Repository must use owner/repository format."
            }
            require(workflowFile.matches(Regex("[A-Za-z0-9_.-]+\\.ya?ml"))) {
                "Workflow must be a .yml or .yaml filename."
            }
            require(branch.isNotBlank()) { "Branch name is required." }
            val token = tokenVault.getGitHubProviderToken()
                ?: error("GitHub OAuth token missing. Connect GitHub first.")
            val payload = JSONObject().put("ref", branch).toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url("https://api.github.com/repos/$repository/actions/workflows/$workflowFile/dispatches")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .post(payload)
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (response.code != 204) {
                    error("Workflow dispatch failed: HTTP ${response.code}: ${response.body?.string().orEmpty()}")
                }
            }
        }
    }

    suspend fun fetchLatestWorkflowRun(
        repository: String,
        workflowFile: String,
        branch: String
    ): Result<GitHubWorkflowRun?> = withContext(Dispatchers.IO) {
        runCatching {
            require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) {
                "Repository must use owner/repository format."
            }
            require(workflowFile.matches(Regex("[A-Za-z0-9_.-]+\\.ya?ml"))) {
                "Workflow must be a .yml or .yaml filename."
            }
            val token = tokenVault.getGitHubProviderToken()
                ?: error("GitHub OAuth token missing. Connect GitHub first.")
            val request = Request.Builder()
                .url("https://api.github.com/repos/$repository/actions/workflows/$workflowFile/runs?branch=$branch&per_page=1")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) error("Workflow status failed: HTTP ${response.code}: $body")
                val runs = JSONObject(body).optJSONArray("workflow_runs")
                if (runs == null || runs.length() == 0) return@use null
                val run = runs.getJSONObject(0)
                GitHubWorkflowRun(
                    name = run.optString("name", workflowFile),
                    status = run.optString("status", "unknown"),
                    conclusion = run.optString("conclusion").takeIf { it.isNotBlank() && it != "null" },
                    htmlUrl = run.optString("html_url")
                )
            }
        }
    }
}
