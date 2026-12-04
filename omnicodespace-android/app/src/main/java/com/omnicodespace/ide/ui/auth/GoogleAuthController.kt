package com.omnicodespace.ide.ui.auth

import android.app.Activity
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.omnicodespace.ide.BuildConfig
import dagger.hilt.android.scopes.ViewModelScoped
import java.security.MessageDigest
import javax.inject.Inject

data class GoogleAccountCredential(
    val idToken: String,
    val email: String,
    val displayName: String?,
    val photoUrl: String?
)

class GoogleSignInCancelledException : Exception("Google sign-in was canceled.")

@ViewModelScoped
class GoogleAuthController @Inject constructor() {

    suspend fun requestAccount(activity: Activity, rawNonce: String): GoogleAccountCredential {
        require(BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()) {
            "Google sign-in is not configured. Set GOOGLE_WEB_CLIENT_ID and try again."
        }
        val credentialManager = CredentialManager.create(activity)
        val hashedNonce = sha256Hex(rawNonce)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setAutoSelectEnabled(false)
            .setNonce(hashedNonce)
            .build()
        val credential = try {
            credentialManager.getCredential(
                activity,
                GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()
            ).credential
        } catch (_: NoCredentialException) {
            requestWithGoogleSignInOption(credentialManager, activity, hashedNonce)
        } catch (error: GetCredentialCancellationException) {
            throw GoogleSignInCancelledException()
        } catch (error: GetCredentialException) {
            throw IllegalStateException(readableCredentialError(error), error)
        }

        return parseGoogleCredential(credential)
    }

    private suspend fun requestWithGoogleSignInOption(
        credentialManager: CredentialManager,
        activity: Activity,
        hashedNonce: String
    ): Credential {
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setNonce(hashedNonce)
            .build()
        return try {
            credentialManager.getCredential(
                activity,
                GetCredentialRequest.Builder()
                    .addCredentialOption(option)
                    .build()
            ).credential
        } catch (error: GetCredentialCancellationException) {
            throw GoogleSignInCancelledException()
        } catch (error: GetCredentialException) {
            throw IllegalStateException(readableCredentialError(error), error)
        }
    }

    private fun parseGoogleCredential(credential: Credential): GoogleAccountCredential {
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            error("Google did not return a supported account credential. Try again or use local mode.")
        }
        val googleCredential = try {
            GoogleIdTokenCredential.createFrom(credential.data)
        } catch (error: Exception) {
            throw IllegalStateException("Google returned an invalid sign-in credential.", error)
        }
        val email = googleCredential.id.trim()
        require(email.isNotBlank()) { "Google did not provide an email address." }
        return GoogleAccountCredential(
            idToken = googleCredential.idToken,
            email = email,
            displayName = googleCredential.displayName,
            photoUrl = googleCredential.profilePictureUri?.toString()
        )
    }

    private fun readableCredentialError(error: GetCredentialException): String =
        when (error) {
            is NoCredentialException ->
                "No Google account is available. Add a Google account to this device and try again."
            else -> {
                val detail = error.localizedMessage.orEmpty()
                if (error.javaClass.simpleName.contains("ProviderConfiguration", ignoreCase = true) ||
                    detail.contains("provider", ignoreCase = true) ||
                    detail.contains("play services", ignoreCase = true)
                ) {
                    "Google sign-in is unavailable. Update Google Play services and try again."
                } else {
                    "Could not open Google account chooser${detail.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()}"
                }
            }
        }

    private fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
