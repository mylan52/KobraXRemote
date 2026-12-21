package fr.kobrax.remote

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Password-protected export for printer profiles and connection settings. */
object ProfileBackup {
    private val MAGIC = byteArrayOf(75, 88, 82, 66, 49) // KXRB1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val ITERATIONS = 150_000
    private const val MAX_PLAINTEXT = 512 * 1024

    fun encrypt(plainText: ByteArray, password: CharArray): ByteArray {
        require(password.size >= 10) { "Le mot de passe doit contenir au moins 10 caractères." }
        require(plainText.isNotEmpty() && plainText.size <= MAX_PLAINTEXT) { "Sauvegarde vide ou trop volumineuse." }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        val encrypted = cipher.doFinal(plainText)
        return ByteArrayOutputStream().use { output ->
            output.write(MAGIC); output.write(salt); output.write(iv); output.write(encrypted); output.toByteArray()
        }
    }

    fun decrypt(fileBytes: ByteArray, password: CharArray): ByteArray {
        require(password.size >= 10) { "Mot de passe trop court." }
        require(fileBytes.size in (MAGIC.size + SALT_BYTES + IV_BYTES + 16)..(MAX_PLAINTEXT + 128)) { "Fichier de sauvegarde invalide ou trop volumineux." }
        require(MAGIC.indices.all { fileBytes[it] == MAGIC[it] }) { "Format de sauvegarde KX REMOTE non reconnu." }
        val offset = MAGIC.size
        val salt = fileBytes.copyOfRange(offset, offset + SALT_BYTES)
        val iv = fileBytes.copyOfRange(offset + SALT_BYTES, offset + SALT_BYTES + IV_BYTES)
        val encrypted = fileBytes.copyOfRange(offset + SALT_BYTES + IV_BYTES, fileBytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        return cipher.doFinal(encrypted)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally { spec.clearPassword() }
    }
}