package fr.kobrax.remote

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal object SliceFileStore {
    const val MAX_MODEL_BYTES = 200L * 1024 * 1024
    const val MAX_GCODE_BYTES = 100L * 1024 * 1024

    fun copyBounded(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) throw IOException("Fichier supérieur à ${limit / (1024 * 1024)} Mo.")
            output.write(buffer, 0, count)
        }
        if (total == 0L) throw IOException("Fichier vide.")
        return total
    }

    fun file(cache: File, base: String, jobId: String, plate: Int): File {
        if (!jobId.matches(Regex("[a-f0-9]{16}")) || plate !in 1..99)
            throw IOException("Identifiant ou numéro du plateau invalide.")
        val scope = MessageDigest.getInstance("SHA-256").digest(base.toByteArray(Charsets.UTF_8))
            .take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(cache, "AnyControl_${scope}_${jobId}_plate$plate.gcode")
    }

    fun install(input: InputStream, destination: File, expectedSize: Long?): File {
        if (expectedSize != null && expectedSize !in 1..MAX_GCODE_BYTES)
            throw IOException("Taille du G-code invalide ou supérieure à 100 Mo.")
        val parent = destination.parentFile ?: throw IOException("Cache inaccessible.")
        val temp = File.createTempFile("gcode_download_", ".part", parent)
        try {
            val size = temp.outputStream().use { copyBounded(input, it, MAX_GCODE_BYTES) }
            if (expectedSize != null && size != expectedSize)
                throw IOException("Téléchargement G-code incomplet (taille attendue : $expectedSize octets, reçue : $size).")
            if (!temp.renameTo(destination)) throw IOException("Impossible de finaliser le G-code.")
            return destination
        } finally {
            temp.delete()
        }
    }

    fun valid(file: File, expectedSize: Long?): Boolean =
        file.isFile && file.length() in 1..MAX_GCODE_BYTES &&
            (expectedSize == null || file.length() == expectedSize)
}
