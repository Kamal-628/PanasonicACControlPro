package com.panasonicac.controlpro.data.miraie

import android.content.Context
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** MirAIe login kept in Android-Keystore-backed encrypted storage. Never included in backups/exports. */
@Singleton
class CredentialStore @Inject constructor(@ApplicationContext ctx: Context) {
    private val prefs by lazy {
        EncryptedSharedPreferences.create(
            ctx, "miraie_credentials",
            MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
    fun save(id: String, pw: String) = prefs.edit { putString("id", id).putString("pw", pw) }
    fun get(): Pair<String, String>? {
        val id = prefs.getString("id", null) ?: return null
        val pw = prefs.getString("pw", null) ?: return null
        return id to pw
    }
    fun savedIdentifier(): String? = prefs.getString("id", null)
    fun clear() = prefs.edit { clear() }
}
