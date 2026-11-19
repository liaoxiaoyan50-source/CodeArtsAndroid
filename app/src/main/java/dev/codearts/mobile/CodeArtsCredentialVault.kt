package dev.codearts.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores AK/SK encrypted at rest with an Android Keystore AES-GCM key. */
object CodeArtsCredentialVault {
    private const val PREFS = "codearts_cli_credentials"
    private const val BLOB = "encrypted_blob"
    private const val KEY_ALIAS = "CodeArtsAndroid.CLI.Credentials.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun save(context: Context, credentials: CodeArtsCredentials) {
        val plaintext = credentials.accessKey + "\n" + credentials.secretKey
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val blob = cipher.iv + ciphertext
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(BLOB, Base64.getEncoder().encodeToString(blob))
            .apply()
    }

    fun load(context: Context): CodeArtsCredentials? = runCatching {
        val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(BLOB, null)
            ?: return null
        val blob = Base64.getDecoder().decode(encoded)
        require(blob.size > 12) { "credential blob is invalid" }
        val iv = blob.copyOfRange(0, 12)
        val ciphertext = blob.copyOfRange(12, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val decoded = String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        val separator = decoded.indexOf('\n')
        require(separator > 0 && separator < decoded.lastIndex) { "credential payload is invalid" }
        CodeArtsCredentials.create(decoded.substring(0, separator), decoded.substring(separator + 1))
    }.getOrNull()

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(BLOB).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }
}
