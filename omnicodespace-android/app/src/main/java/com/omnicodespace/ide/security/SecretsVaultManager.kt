package com.omnicodespace.ide.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

data class SecretSlot(
    val key: String,
    val value: String,
    val isBuiltIn: Boolean
)

@Serializable
private data class EncryptedVaultSyncRow(
    @SerialName("user_id") val userId: String,
    @SerialName("workspace_name") val workspaceName: String,
    @SerialName("encrypted_secrets_blob") val encryptedSecretsBlob: String
)

/**
 * Hardware-backed Encrypted API Key & Secrets Vault (AndroidX Security Crypto AES256-GCM).
 * Manages pre-configured Kaggle, GitHub, Supabase, Cloudflare/Ngrok keys plus unlimited custom
 * environment variables, auto-injects them into Native PTY Terminal sessions, and optionally
 * syncs an encrypted AES-256-GCM blob to Supabase `user_workspaces`.
 */
@Singleton
class SecretsVaultManager @Inject constructor(
    @ApplicationContext context: Context,
    private val supabase: SupabaseClient
) {
    private val prefs: SharedPreferences

    init {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        prefs = EncryptedSharedPreferences.create(
            context,
            PREF_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getSecret(key: String): String? = prefs.getString(key, null)?.takeIf { it.isNotBlank() }

    fun saveSecret(key: String, value: String) {
        val sanitizedKey = sanitizeEnvName(key)
        if (sanitizedKey.isBlank()) return
        val editor = prefs.edit()
        if (value.isBlank()) {
            editor.remove(sanitizedKey)
        } else {
            editor.putString(sanitizedKey, value.trim())
            if (sanitizedKey !in BUILT_IN_KEYS) {
                val customKeys = getCustomKeySet().toMutableSet()
                customKeys.add(sanitizedKey)
                editor.putStringSet(KEY_CUSTOM_INDEX, customKeys)
            }
        }
        editor.apply()
    }

    fun deleteSecret(key: String) {
        val editor = prefs.edit().remove(key)
        if (key !in BUILT_IN_KEYS) {
            val customKeys = getCustomKeySet().toMutableSet()
            customKeys.remove(key)
            editor.putStringSet(KEY_CUSTOM_INDEX, customKeys)
        }
        editor.apply()
    }

    fun listAllSlots(): List<SecretSlot> {
        val builtIns = BUILT_IN_KEYS.map { key ->
            SecretSlot(key = key, value = prefs.getString(key, "").orEmpty(), isBuiltIn = true)
        }
        val customs = getCustomKeySet().sorted().map { key ->
            SecretSlot(key = key, value = prefs.getString(key, "").orEmpty(), isBuiltIn = false)
        }
        return builtIns + customs
    }

    /**
     * Returns only keys that have a non-blank value configured (for the compact masked Vault list).
     */
    fun listConfiguredSlots(): List<SecretSlot> =
        listAllSlots().filter { it.value.isNotBlank() }

    fun asEnvironmentMap(): Map<String, String> = buildMap {
        listAllSlots().forEach { slot ->
            if (slot.value.isNotBlank()) {
                put(slot.key, slot.value)
            }
        }
    }

    fun buildShellExportCommand(): String {
        val pairs = asEnvironmentMap()
        if (pairs.isEmpty()) return "echo \"[SecretsVault] No secrets configured to export\""
        return pairs.entries.joinToString(" && ") { (k, v) ->
            val escaped = v.replace("'", "'\"'\"'")
            "export $k='$escaped'"
        }
    }

    /**
     * Encrypts the vault JSON payload with AES-256-GCM derived from the user's Supabase UID + salt
     * and upserts the ciphertext blob to Supabase `user_workspaces.encrypted_secrets_blob`.
     */
    suspend fun syncEncryptedBlobToSupabase(workspaceName: String = "local"): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = supabase.auth.currentUserOrNull()
                    ?: error("Sign in with Google/Supabase before cloud vault sync.")

                val plainJson = JSONObject().apply {
                    asEnvironmentMap().forEach { (k, v) -> put(k, v) }
                }.toString()

                val encryptedBlob = encryptAesGcm(plainJson, user.id)
                supabase.postgrest["user_workspaces"].upsert(
                    EncryptedVaultSyncRow(
                        userId = user.id,
                        workspaceName = workspaceName,
                        encryptedSecretsBlob = encryptedBlob
                    )
                )
                "Synced ${asEnvironmentMap().size} encrypted secret(s) to Supabase."
            }
        }

    private fun getCustomKeySet(): Set<String> =
        prefs.getStringSet(KEY_CUSTOM_INDEX, emptySet()).orEmpty()

    private fun sanitizeEnvName(raw: String): String =
        raw.trim().uppercase().replace(Regex("[^A-Z0-9_]"), "_")

    private fun encryptAesGcm(plaintext: String, passphrase: String): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)

        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keySpec = PBEKeySpec(passphrase.toCharArray(), salt, 65536, 256)
        val secretKey = SecretKeySpec(factory.generateSecret(keySpec).encoded, "AES")

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val combined = salt + iv + cipherBytes
        return "v1:" + Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    companion object {
        private const val PREF_FILE_NAME = "omni_secrets_vault_aes256"
        private const val KEY_CUSTOM_INDEX = "__omni_custom_secret_keys__"

        const val KEY_KAGGLE_USERNAME = "KAGGLE_USERNAME"
        const val KEY_KAGGLE_KEY = "KAGGLE_KEY"
        const val KEY_GITHUB_TOKEN = "GITHUB_TOKEN"
        const val KEY_CLOUDFLARE_TOKEN = "CLOUDFLARE_TOKEN"
        const val KEY_OPENAI_COMPATIBLE_URL = "OPENAI_COMPATIBLE_URL"
        const val KEY_NGROK_TOKEN = "NGROK_AUTHTOKEN"
        const val KEY_TELEGRAM_BOT_TOKEN = "TELEGRAM_BOT_TOKEN"
        const val KEY_TELEGRAM_CHAT_ID = "TELEGRAM_CHAT_ID"
        const val KEY_CUSTOM_OPTION = "CUSTOM_ENV_KEY"

        // Retained for BuildConfig/env fallback lookup only (excluded from Vault UI)
        const val KEY_SUPABASE_URL = "SUPABASE_URL"
        const val KEY_SUPABASE_ANON_KEY = "SUPABASE_ANON_KEY"

        val DROPDOWN_KEYS = listOf(
            KEY_KAGGLE_USERNAME,
            KEY_KAGGLE_KEY,
            KEY_GITHUB_TOKEN,
            KEY_CLOUDFLARE_TOKEN,
            KEY_OPENAI_COMPATIBLE_URL,
            KEY_TELEGRAM_BOT_TOKEN,
            KEY_TELEGRAM_CHAT_ID,
            KEY_CUSTOM_OPTION
        )

        val BUILT_IN_KEYS = listOf(
            KEY_KAGGLE_USERNAME,
            KEY_KAGGLE_KEY,
            KEY_GITHUB_TOKEN,
            KEY_CLOUDFLARE_TOKEN,
            KEY_OPENAI_COMPATIBLE_URL,
            KEY_NGROK_TOKEN,
            KEY_TELEGRAM_BOT_TOKEN,
            KEY_TELEGRAM_CHAT_ID
        )
    }
}
