package com.rabbit.downloader.security

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureSettingsStore(context: Context) {
    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "rabbit_secure_settings",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getRpcToken(): String? = prefs.getString(KEY_RPC_TOKEN, null)

    fun setRpcToken(token: String) {
        prefs.edit { putString(KEY_RPC_TOKEN, token) }
    }

    companion object {
        private const val KEY_RPC_TOKEN = "rpc_token"
    }
}
