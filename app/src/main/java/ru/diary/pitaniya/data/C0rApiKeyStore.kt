package ru.diary.pitaniya.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val C0R_KEY_PREFIX = "fdb_"

internal fun normalizeC0rApiKey(apiKey: String): String {
    val normalized = apiKey.trim()
    require(normalized.startsWith(C0R_KEY_PREFIX) && normalized.none(Char::isWhitespace)) {
        "Ключ C0R должен начинаться с fdb_ и не содержать пробелов."
    }
    return normalized
}

class C0rApiKeyStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun save(apiKey: String) {
        val normalized = normalizeC0rApiKey(apiKey)

        val plaintext = normalized.toByteArray(Charsets.UTF_8)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            if (iv.size != GCM_IV_LENGTH) {
                throw GeneralSecurityException("Не удалось создать защищённый контейнер ключа.")
            }
            val encrypted = cipher.doFinal(plaintext)
            val payload = byteArrayOf(FORMAT_VERSION) + iv + encrypted
            val storedValue = Base64.encodeToString(payload, Base64.NO_WRAP)
            if (!preferences.edit().putString(PREFERENCE_KEY, storedValue).commit()) {
                throw IOException("Не удалось сохранить зашифрованный ключ на устройстве.")
            }
        } finally {
            plaintext.fill(0)
        }
    }

    fun getApiKey(): String? {
        val plaintext = decryptApiKey() ?: return null
        return try {
            String(plaintext, Charsets.UTF_8)
        } finally {
            plaintext.fill(0)
        }
    }

    fun hasStoredKey(): Boolean = preferences.contains(PREFERENCE_KEY)

    fun hasUsableKey(): Boolean {
        val plaintext = decryptApiKey() ?: return false
        return try {
            normalizeC0rApiKey(String(plaintext, Charsets.UTF_8))
            true
        } catch (error: IllegalArgumentException) {
            false
        } finally {
            plaintext.fill(0)
        }
    }

    fun clear() {
        if (!preferences.edit().remove(PREFERENCE_KEY).commit()) {
            throw IOException("Не удалось удалить сохранённый ключ с устройства.")
        }
        val keyStore = loadKeyStore()
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun decryptApiKey(): ByteArray? {
        val storedValue = preferences.getString(PREFERENCE_KEY, null) ?: return null
        val payload = try {
            Base64.decode(storedValue, Base64.NO_WRAP)
        } catch (error: IllegalArgumentException) {
            throw IOException("Зашифрованный ключ повреждён; удалите его и введите снова.", error)
        }
        if (
            payload.size < 1 + GCM_IV_LENGTH + GCM_TAG_LENGTH_BYTES ||
            payload[0] != FORMAT_VERSION
        ) {
            throw IOException("Формат сохранённого ключа повреждён; удалите его и введите снова.")
        }

        val iv = payload.copyOfRange(1, 1 + GCM_IV_LENGTH)
        val encrypted = payload.copyOfRange(1 + GCM_IV_LENGTH, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(encrypted)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = loadKeyStore()
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private fun getSecretKey(): SecretKey =
        loadKeyStore().getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("Ключ шифрования недоступен.")

    private fun loadKeyStore(): KeyStore =
        KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }

    private companion object {
        const val PREFERENCES_NAME = "c0r_credentials"
        const val PREFERENCE_KEY = "encrypted_api_key"
        const val KEY_ALIAS = "food_diary_c0r_api_key_encryption"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val FORMAT_VERSION: Byte = 1
        const val GCM_IV_LENGTH = 12
        const val GCM_TAG_LENGTH_BITS = 128
        const val GCM_TAG_LENGTH_BYTES = GCM_TAG_LENGTH_BITS / 8
    }
}
