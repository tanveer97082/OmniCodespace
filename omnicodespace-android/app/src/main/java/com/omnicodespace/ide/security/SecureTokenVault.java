package com.omnicodespace.ide.security;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.IOException;
import java.security.GeneralSecurityException;

/**
 * Hardware-backed AES256-GCM EncryptedSharedPreferences wrapper in Java.
 * Stores GitHub OAuth provider_token, Supabase refresh metadata, and active workspace mode securely.
 */
public final class SecureTokenVault {

    private static final String PREF_FILE = "omni_encrypted_tokens";
    private static final String KEY_GITHUB_TOKEN = "github_provider_token";
    private static final String KEY_GITHUB_USERNAME = "github_username";
    private static final String KEY_WORKSPACE_MODE = "workspace_mode";

    private final SharedPreferences encryptedPrefs;

    public SecureTokenVault(@NonNull Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();

            this.encryptedPrefs = EncryptedSharedPreferences.create(
                    context,
                    PREF_FILE,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (GeneralSecurityException | IOException e) {
            throw new IllegalStateException("Unable to initialize EncryptedSharedPreferences", e);
        }
    }

    public void saveGitHubProviderToken(@NonNull String token, @Nullable String username) {
        SharedPreferences.Editor editor = encryptedPrefs.edit();
        editor.putString(KEY_GITHUB_TOKEN, token);
        if (username != null) {
            editor.putString(KEY_GITHUB_USERNAME, username);
        }
        editor.apply();
    }

    @Nullable
    public String getGitHubProviderToken() {
        return encryptedPrefs.getString(KEY_GITHUB_TOKEN, null);
    }

    @Nullable
    public String getGitHubUsername() {
        return encryptedPrefs.getString(KEY_GITHUB_USERNAME, null);
    }

    public void setWorkspaceMode(@NonNull String mode) {
        encryptedPrefs.edit().putString(KEY_WORKSPACE_MODE, mode).apply();
    }

    @NonNull
    public String getWorkspaceMode() {
        String mode = encryptedPrefs.getString(KEY_WORKSPACE_MODE, "LOCAL");
        return mode != null ? mode : "LOCAL";
    }

    public void clearAllTokens() {
        encryptedPrefs.edit().clear().apply();
    }
}
