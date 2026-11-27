package space.pocketforge.security

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected portable backup. The file contains provider settings and
 * the API key, encrypted independently of Android Keystore so it survives app removal.
 */
class SettingsBackupManager(context: Context) {
    private val appPreferences = context.getSharedPreferences("app_preferences", Context.MODE_PRIVATE)
    private val secretPreferences = context.getSharedPreferences("secure_secrets", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    fun exportTo(uri: Uri, password: CharArray) {
        require(password.size >= MIN_PASSWORD_LENGTH) { "Пароль должен содержать не менее 8 символов." }
        val payload = JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("baseUrl", appPreferences.getString("base_url", "https://api.freepay.space/v1"))
            .put("modelId", appPreferences.getString("model_id", ""))
            .put("protocol", appPreferences.getString("protocol", "openai"))
            .put("apiKey", readApiKey())
            .toString()
            .toByteArray(Charsets.UTF_8)

        val salt = ByteArray(SALT_SIZE).also(SecureRandom()::nextBytes)
        val iv = ByteArray(IV_SIZE).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(payload)

        val backup = JSONObject()
            .put("format", FORMAT)
            .put("kdf", "PBKDF2WithHmacSHA256")
            .put("iterations", ITERATIONS)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .toString()
        resolver.openOutputStream(uri, "wt")?.use { it.write(backup.toByteArray(Charsets.UTF_8)) }
            ?: error("Не удалось создать файл резервной копии.")
    }

    fun importFrom(uri: Uri, password: CharArray) {
        require(password.size >= MIN_PASSWORD_LENGTH) { "Пароль должен содержать не менее 8 символов." }
        val raw = resolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytes()
            require(bytes.size <= MAX_BACKUP_BYTES) { "Файл резервной копии слишком большой." }
            String(bytes, Charsets.UTF_8)
        } ?: error("Не удалось открыть файл резервной копии.")

        val envelope = JSONObject(raw)
        require(envelope.optString("format") == FORMAT) { "Это не файл резервной копии PocketForge." }
        val salt = Base64.decode(envelope.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        val encrypted = Base64.decode(envelope.getString("data"), Base64.NO_WRAP)
        require(salt.size == SALT_SIZE && iv.size == IV_SIZE) { "Файл резервной копии повреждён." }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        val payload = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        require(payload.optString("format") == FORMAT) { "Неверный формат резервной копии." }

        val baseUrl = payload.optString("baseUrl", "https://api.freepay.space/v1")
        val modelId = payload.optString("modelId", "")
        val protocol = payload.optString("protocol", "openai")
        val apiKey = payload.optString("apiKey", "")

        appPreferences.edit()
            .putString("base_url", baseUrl)
            .putString("model_id", modelId)
            .putString("protocol", protocol)
            .commit()
        saveApiKey(apiKey)
    }

    private fun readApiKey(): String {
        val ciphertext = secretPreferences.getString("api_key_ciphertext", null) ?: return ""
        val iv = secretPreferences.getString("api_key_iv", null) ?: return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = keyStore.getKey("pocketforge_api_key", null) as? javax.crypto.SecretKey ?: return ""
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }

    private fun saveApiKey(value: String) {
        if (value.isBlank()) {
            secretPreferences.edit().remove("api_key_ciphertext").remove("api_key_iv").commit()
            return
        }
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        var key = keyStore.getKey("pocketforge_api_key", null) as? javax.crypto.SecretKey
        if (key == null) {
            val generator = javax.crypto.KeyGenerator.getInstance("AES", "AndroidKeyStore")
            generator.init(android.security.keystore.KeyGenParameterSpec.Builder(
                "pocketforge_api_key",
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            key = generator.generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        secretPreferences.edit()
            .putString("api_key_ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString("api_key_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally { spec.clearPassword() }
    }

    private companion object {
        const val FORMAT = "PocketForgeSettingsBackup"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val ITERATIONS = 210_000
        const val SALT_SIZE = 16
        const val IV_SIZE = 12
        const val MIN_PASSWORD_LENGTH = 8
        const val MAX_BACKUP_BYTES = 256 * 1024
    }
}
