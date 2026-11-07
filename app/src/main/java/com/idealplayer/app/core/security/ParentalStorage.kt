package com.idealplayer.app.core.security

import android.content.Context
import android.content.SharedPreferences
import timber.log.Timber

/**
 * Encodes the stored PIN hash. Production wraps the PBKDF2 hash in the same Keystore AES-GCM
 * envelope used for provider credentials; `null` from [decode] means the hash exists but can no
 * longer be read (for example after a Keystore reset).
 */
internal interface PinHashCodec {
    fun encode(hash: String): String
    fun decode(stored: String): String?

    object Plain : PinHashCodec {
        override fun encode(hash: String): String = hash
        override fun decode(stored: String): String? = stored
    }
}

internal class EnvelopePinHashCodec(private val codec: SecretEnvelopeCodec) : PinHashCodec {
    override fun encode(hash: String): String = codec.encrypt(hash)

    override fun decode(stored: String): String? = when (val result = codec.decode(stored)) {
        is SecretDecodeResult.Available -> result.value
        SecretDecodeResult.KeyUnavailable, SecretDecodeResult.CorruptEnvelope -> null
    }
}

/** Source of the pre-v2 parental settings (androidx.security EncryptedSharedPreferences). */
internal interface LegacyParentalSource {
    /** True when the legacy preference file exists on disk. */
    fun exists(): Boolean

    /** Decrypted legacy values, or `null` when the file exists but cannot be decrypted. */
    fun read(): Map<String, Any?>?

    /** Number of stored entries that are not Tink keyset metadata (readable without decryption). */
    fun userEntryCount(): Int

    fun delete()
}

/**
 * Opens the v2 parental store, migrating the deprecated EncryptedSharedPreferences file once.
 *
 * Migration rules (all fail-safe for families that configured a lock):
 * - no legacy file, or a legacy file that only holds Tink keysets → fresh store, nothing locked;
 * - readable legacy file → values copied, PIN hash re-wrapped, legacy file removed;
 * - unreadable legacy file with stored entries → a lock may exist, so the store records a locked,
 *   unreadable PIN ([ParentalAccessState.recoveryRequired]) and retries the migration on the next
 *   process start in case the Keystore was only temporarily unavailable.
 */
internal object ParentalStorage {
    const val PREFERENCES_NAME = "idealplayer_parental_v2"
    const val LEGACY_PREFERENCES_NAME = "idealplayer_parental_control"
    const val KEY_MIGRATED = "storage_v2_migrated"

    fun open(
        store: SharedPreferences,
        legacy: LegacyParentalSource,
        hashCodec: PinHashCodec
    ): SharedPreferences {
        if (store.getBoolean(KEY_MIGRATED, false)) return store
        if (!legacy.exists()) {
            store.edit().putBoolean(KEY_MIGRATED, true).commit()
            return store
        }

        val values = runCatching { legacy.read() }.getOrNull()
        when {
            values != null -> {
                val editor = store.edit().clear()
                values.forEach { (key, value) ->
                    when {
                        key == ParentalKeys.PIN_HASH && value is String && value.isNotBlank() ->
                            editor.putString(key, hashCodec.encode(value))
                        value is Boolean -> editor.putBoolean(key, value)
                        value is Int -> editor.putInt(key, value)
                        value is Long -> editor.putLong(key, value)
                        value is String -> editor.putString(key, value)
                    }
                }
                if (editor.putBoolean(KEY_MIGRATED, true).commit()) legacy.delete()
            }
            runCatching { legacy.userEntryCount() }.getOrDefault(1) == 0 -> {
                store.edit().clear().putBoolean(KEY_MIGRATED, true).commit()
                legacy.delete()
            }
            else -> {
                Timber.w("Legacy parental storage is unreadable; keeping content locked until reset")
                store.edit().clear()
                    .putBoolean(ParentalKeys.PIN_SET, true)
                    .putString(ParentalKeys.PIN_HASH, "")
                    .putBoolean(ParentalKeys.CHILD_LOCK, true)
                    .commit()
            }
        }
        return store
    }
}

internal object ParentalKeys {
    const val PIN_HASH = "pin_hash"
    const val PIN_SET = "pin_set"
    const val CHILD_LOCK = "child_lock_enabled"
    const val WHITELIST_PREFIX = "whitelist_"
    const val FAILED_ATTEMPTS = "failed_attempts"
    const val LOCKED_UNTIL = "locked_until"
}

internal class AndroidLegacyParentalSource(private val context: Context) : LegacyParentalSource {
    private val file get() = context.filesDir.parentFile?.resolve("shared_prefs/${ParentalStorage.LEGACY_PREFERENCES_NAME}.xml")

    override fun exists(): Boolean = file?.exists() == true

    @Suppress("DEPRECATION")
    override fun read(): Map<String, Any?>? = runCatching {
        val key = androidx.security.crypto.MasterKey.Builder(context)
            .setKeyScheme(androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM)
            .build()
        androidx.security.crypto.EncryptedSharedPreferences.create(
            context,
            ParentalStorage.LEGACY_PREFERENCES_NAME,
            key,
            androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        ).all.toMap()
    }.onFailure { Timber.w("Legacy parental storage read failed: %s", it.javaClass.simpleName) }.getOrNull()

    override fun userEntryCount(): Int = context
        .getSharedPreferences(ParentalStorage.LEGACY_PREFERENCES_NAME, Context.MODE_PRIVATE)
        .all.keys.count { !it.startsWith(TINK_KEYSET_PREFIX) }

    override fun delete() {
        context.deleteSharedPreferences(ParentalStorage.LEGACY_PREFERENCES_NAME)
    }

    private companion object {
        const val TINK_KEYSET_PREFIX = "__androidx_security_crypto_encrypted_prefs_"
    }
}
