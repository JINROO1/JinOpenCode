package dev.jin.coder.data

import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-JVM / minSdk-24-safe PBKDF2-HMAC-SHA256 + AES-256-GCM envelope for optional
 * password-protected JinCoder settings backups that include provider API keys.
 */
object SettingsCryptoBackup {
    private const val KDF_ALGO = "PBKDF2WithHmacSHA256"
    private const val CIPHER_ALGO = "AES/GCM/NoPadding"
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val ENVELOPE_KEY = "jincoder_encrypted_backup"

    private val secureRandom = SecureRandom()

    fun isEncryptedEnvelope(raw: String): Boolean {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            val obj = JSONObject(trimmed)
            obj.optInt(ENVELOPE_KEY, 0) == 1 &&
                obj.has("salt") && obj.has("iv") && obj.has("ct")
        }.getOrDefault(false)
    }

    fun encrypt(plainJson: String, password: String): String {
        require(password.length >= 4) { "La contraseña debe tener al menos 4 caracteres" }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveKey(password, salt, ITERATIONS)
        val cipher = Cipher.getInstance(CIPHER_ALGO).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val ct = cipher.doFinal(plainJson.toByteArray(StandardCharsets.UTF_8))
        return JSONObject().apply {
            put(ENVELOPE_KEY, 1)
            put("kdf", KDF_ALGO)
            put("iter", ITERATIONS)
            put("salt", toHex(salt))
            put("iv", toHex(iv))
            put("ct", toHex(ct))
        }.toString(2)
    }

    fun decrypt(envelopeJson: String, password: String): Result<String> = runCatching {
        require(password.isNotEmpty()) { "Introduce la contraseña del respaldo" }
        val obj = JSONObject(envelopeJson.trim())
        require(obj.optInt(ENVELOPE_KEY, 0) == 1) { "El JSON no es un respaldo cifrado de JinCoder" }
        val iter = obj.optInt("iter", ITERATIONS).coerceIn(10_000, 500_000)
        val salt = fromHex(obj.getString("salt"))
        val iv = fromHex(obj.getString("iv"))
        val ct = fromHex(obj.getString("ct"))
        val key = deriveKey(password, salt, iter)
        val cipher = Cipher.getInstance(CIPHER_ALGO).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        String(cipher.doFinal(ct), StandardCharsets.UTF_8)
    }

    fun summarizeConfigJson(rawJson: String): String {
        val trimmed = rawJson.trim()
        if (isEncryptedEnvelope(trimmed)) {
            return "Respaldo cifrado (AES-256-GCM). Introduce la contraseña para previsualizar e importar."
        }
        return runCatching {
            val obj = JSONObject(trimmed)
            val customCount = obj.optJSONArray("customProviders")?.length() ?: 0
            val mcpCount = obj.optJSONArray("mcpServers")?.length() ?: 0
            val promptsCount = obj.optJSONArray("savedPrompts")?.length() ?: 0
            val keysCount = obj.optJSONObject("apiKeys")?.length() ?: 0
            val theme = obj.optString("themePresetId").ifBlank { "sin cambio" }
            val parts = mutableListOf<String>()
            parts.add("tema=$theme")
            parts.add("proveedores custom=$customCount")
            parts.add("MCP=$mcpCount")
            parts.add("prompts=$promptsCount")
            if (keysCount > 0) parts.add("API keys cifradas=$keysCount")
            parts.joinToString(" · ")
        }.getOrElse { "JSON inválido: ${it.message}" }
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance(KDF_ALGO)
        val bytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    internal fun toHex(bytes: ByteArray): String {
        val hex = "0123456789abcdef"
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }

    internal fun fromHex(s: String): ByteArray {
        require(s.length % 2 == 0) { "Hex inválido" }
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(s[i * 2], 16)
            val lo = Character.digit(s[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "Carácter hex inválido" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}
