package com.mujassir.daura.core.data.family

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps the key that lets this device into the family: a parent's `p_…` or a child's device's `d_…`. */
interface KeyVault {
    /** null: there is none, or it can no longer be read, as after a backup is put on another phone. */
    fun read(): String?
    fun write(key: String)
    fun delete()
}

/** The family's own. */
@Singleton
class DeviceKeyVault @Inject constructor(@ApplicationContext context: Context) : KeyVault by EncryptedVault(context, "family-key", "daura-family")

/**
 * A text, encrypted with a key that never leaves the phone's secure hardware. No unlock is asked for: the sync also runs
 * in the background. Each [name] is a file that has to be left out of backups (`data_extraction_rules.xml`, `backup_rules.xml`).
 */
class EncryptedVault(private val context: Context, private val name: String, private val alias: String) : KeyVault {
    private val file by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }

    override fun read(): String? {
        val kept = file.getString(ENTRY, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(kept, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, secret(make = false)!!, GCMParameterSpec(128, bytes, 0, NONCE))
            cipher.doFinal(bytes, NONCE, bytes.size - NONCE).decodeToString()
        }.onFailure { Log.w("Daura", "$name could not be read", it) }.getOrNull()
    }

    override fun write(key: String) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, secret(make = true)!!)
        file.edit(commit = true) { putString(ENTRY, Base64.encodeToString(cipher.iv + cipher.doFinal(key.encodeToByteArray()), Base64.NO_WRAP)) }
    }

    override fun delete() {
        file.edit(commit = true) { remove(ENTRY) }
        runCatching { store().deleteEntry(alias) }
    }

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun secret(make: Boolean): SecretKey? {
        (store().getKey(alias, null) as? SecretKey)?.let { return it }
        if (!make) return null
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    private companion object {
        const val ENTRY = "key"
        const val CIPHER = "AES/GCM/NoPadding"
        const val NONCE = 12
    }
}
