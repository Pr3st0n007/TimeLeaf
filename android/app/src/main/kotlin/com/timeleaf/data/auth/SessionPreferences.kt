package com.timeleaf.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

private const val TAG = "SessionPreferences"
private const val OLD_PREFERENCES = "timeleaf_session"
private const val OLD_ENCRYPTED_PREFERENCES = "timeleaf_session_secure"
private const val PREFERENCES = "timeleaf_session_v2"
private const val DATA = "encrypted_data"
private const val KEY_ALIAS = "timeleaf_session_v2_key"
private const val IV_SIZE = 12

internal open class SessionStorageException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)
private class SessionStorageWriteException : SessionStorageException("Could not persist encrypted session preferences")

internal class SessionPreferences private constructor(
    private val preferences: SharedPreferences,
    private val key: SecretKey,
    private var values: JSONObject,
) {
    @Synchronized
    fun getString(name: String, default: String?): String? =
        if (values.has(name)) values.getString(name) else default

    @Synchronized
    fun getBoolean(name: String, default: Boolean): Boolean =
        if (values.has(name)) values.getBoolean(name) else default

    @Synchronized
    fun edit(@Suppress("unused") block: Editor.() -> Unit) {
        try {
            val updated = JSONObject(values.toString())
            Editor(updated).block()
            write(preferences, key, updated)
            values = updated
        } catch (e: Exception) {
            Log.e(TAG, "Unable to update encrypted session storage", e)
            throw SessionStorageException("Unable to update encrypted session storage", e)
        }
    }

    class Editor(private val values: JSONObject) {
        fun putString(name: String, value: String?) {
            if (value == null) values.remove(name) else values.put(name, value)
        }

        fun putBoolean(name: String, value: Boolean) {
            values.put(name, value)
        }

        fun remove(name: String) {
            values.remove(name)
        }
    }

    companion object {
        // A failed commit may still update the in-memory preferences; don't delete the old files on retry.
        @Volatile
        private var failedWrite = false

        fun open(context: Context): SessionPreferences {
            try {
                if (failedWrite) throw SessionStorageException("Session storage write failed; restart required")
                val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                val encrypted = prefs.getString(DATA, null)
                val key = androidKey(create = encrypted == null)
                return migrate(context, prefs, key, ::openOldEncryptedPreferences)
            } catch (e: Exception) {
                if (e is SessionStorageWriteException) failedWrite = true
                Log.e(TAG, "Unable to open encrypted session storage", e)
                throw SessionStorageException("Unable to open encrypted session storage", e)
            }
        }

        internal fun migrate(
            context: Context,
            preferences: SharedPreferences,
            key: SecretKey,
            readEncrypted: (Context) -> SharedPreferences,
        ): SessionPreferences {
            val opened = open(preferences, key) { readOldPreferences(context, readEncrypted) }
            deleteOldPreferences(context)
            return opened
        }

        internal fun open(
            preferences: SharedPreferences,
            key: SecretKey,
            oldValues: () -> JSONObject,
        ): SessionPreferences {
            val encrypted = preferences.getString(DATA, null)
            val values = if (encrypted != null) {
                decrypt(key, encrypted)
            } else {
                val migrated = oldValues()
                write(preferences, key, migrated)
                migrated
            }
            return SessionPreferences(preferences, key, values)
        }

        private fun androidKey(create: Boolean): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = store.getKey(KEY_ALIAS, null)
            if (existing != null) return existing as? SecretKey
                ?: throw SessionStorageException("Session key is not a secret key")
            if (!create) throw SessionStorageException("Session encryption key is missing")
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        }

        private fun readOldPreferences(
            context: Context,
            readEncrypted: (Context) -> SharedPreferences,
        ): JSONObject {
            val entries = mutableMapOf<String, Any?>()
            if (preferencesFileExists(context, OLD_PREFERENCES)) {
                entries.putAll(context.getSharedPreferences(OLD_PREFERENCES, Context.MODE_PRIVATE).all)
            }
            if (preferencesFileExists(context, OLD_ENCRYPTED_PREFERENCES)) {
                entries.putAll(readEncrypted(context).all)
            }
            return toJson(entries)
        }

        @Suppress("DEPRECATION")
        private fun openOldEncryptedPreferences(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                OLD_ENCRYPTED_PREFERENCES,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }

        private fun toJson(entries: Map<String, *>): JSONObject {
            val result = JSONObject()
            entries.forEach { (name, value) ->
                when (value) {
                    null -> Unit
                    is String, is Boolean, is Int, is Long, is Float -> result.put(name, value)
                    else -> throw SessionStorageException("Unsupported session preference type for $name")
                }
            }
            return result
        }

        private fun preferencesFileExists(context: Context, name: String): Boolean {
            val file = File(context.applicationInfo.dataDir, "shared_prefs/$name.xml")
            return file.exists() || File("${file.path}.bak").exists()
        }

        private fun deleteOldPreferences(context: Context) {
            for (name in listOf(OLD_PREFERENCES, OLD_ENCRYPTED_PREFERENCES)) {
                if (preferencesFileExists(context, name) && !context.deleteSharedPreferences(name)) {
                    throw IOException("Could not remove migrated session preferences: $name")
                }
            }
        }

        private fun write(preferences: SharedPreferences, key: SecretKey, values: JSONObject) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            check(cipher.iv.size == IV_SIZE) { "Unexpected session encryption IV size" }
            val encrypted = cipher.iv + cipher.doFinal(values.toString().toByteArray(Charsets.UTF_8))
            if (!preferences.edit().putString(DATA, Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) {
                throw SessionStorageWriteException()
            }
        }

        private fun decrypt(key: SecretKey, encoded: String): JSONObject {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            require(encrypted.size > IV_SIZE) { "Invalid encrypted session preferences" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, encrypted.copyOfRange(0, IV_SIZE)))
            return JSONObject(String(cipher.doFinal(encrypted.copyOfRange(IV_SIZE, encrypted.size)), Charsets.UTF_8))
        }
    }
}
