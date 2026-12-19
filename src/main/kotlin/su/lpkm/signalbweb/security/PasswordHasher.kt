package su.lpkm.signalbweb.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.HexFormat
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object PasswordHasher {
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private val random = SecureRandom()
    private val hex = HexFormat.of()

    fun hash(password: String): String {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val digest = pbkdf2(password, salt, ITERATIONS)
        return "pbkdf2:$ITERATIONS:${hex.formatHex(salt)}:${hex.formatHex(digest)}"
    }

    fun matches(password: String, stored: String?): Boolean {
        if (stored.isNullOrBlank()) return false
        val parts = stored.split(':')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations !in 1..2_000_000) return false
        val salt = try {
            hex.parseHex(parts[2])
        } catch (_: IllegalArgumentException) {
            return false
        }
        val expected = try {
            hex.parseHex(parts[3])
        } catch (_: IllegalArgumentException) {
            return false
        }
        val actual = pbkdf2(password, salt, iterations)
        return MessageDigest.isEqual(actual, expected)
    }

    private fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}
