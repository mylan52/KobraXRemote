package fr.kobrax.remote

import android.graphics.Bitmap
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * Minimal GIF89a writer using a fixed 3-3-2 RGB palette.
 * Frames are already resized by the caller to a common size.
 */
internal object TimelapseGif {
    fun encode(frames: List<Bitmap>, destination: File, delayCentiseconds: Int = 40) {
        if (frames.isEmpty()) throw IOException("Aucune image pour le timelapse.")
        val width = frames.first().width
        val height = frames.first().height
        if (width !in 1..65535 || height !in 1..65535) throw IOException("Dimensions GIF invalides.")
        if (frames.any { it.width != width || it.height != height || it.isRecycled }) {
            throw IOException("Les images du timelapse doivent avoir la même taille.")
        }
        DataOutputStream(BufferedOutputStream(destination.outputStream())).use { out ->
            out.writeBytes("GIF89a")
            writeShort(out, width)
            writeShort(out, height)
            out.writeByte(0xF7) // Global 256-color table, 8-bit color resolution.
            out.writeByte(0)
            out.writeByte(0)
            for (index in 0 until 256) {
                val red = ((index shr 5) and 7) * 255 / 7
                val green = ((index shr 2) and 7) * 255 / 7
                val blue = (index and 3) * 255 / 3
                out.writeByte(red); out.writeByte(green); out.writeByte(blue)
            }
            // Loop forever.
            out.writeByte(0x21); out.writeByte(0xFF); out.writeByte(11)
            out.writeBytes("NETSCAPE2.0")
            out.writeByte(3); out.writeByte(1); writeShort(out, 0); out.writeByte(0)

            val pixels = IntArray(width * height)
            val indices = ByteArray(width * height)
            frames.forEach { frame ->
                frame.getPixels(pixels, 0, width, 0, 0, width, height)
                for (i in pixels.indices) {
                    val color = pixels[i]
                    val r = (color shr 16) and 255
                    val g = (color shr 8) and 255
                    val b = color and 255
                    indices[i] = (((r shr 5) shl 5) or ((g shr 5) shl 2) or (b shr 6)).toByte()
                }
                // Restore the previous frame before drawing the next one.
                out.writeByte(0x21); out.writeByte(0xF9); out.writeByte(4)
                out.writeByte(0x04)
                writeShort(out, delayCentiseconds.coerceIn(2, 1000))
                out.writeByte(0); out.writeByte(0)
                out.writeByte(0x2C)
                writeShort(out, 0); writeShort(out, 0)
                writeShort(out, width); writeShort(out, height)
                out.writeByte(0) // Use global color table.
                out.writeByte(8) // LZW minimum code size.
                writeLzwBlocks(out, indices)
            }
            out.writeByte(0x3B)
        }
    }

    private fun writeShort(out: DataOutputStream, value: Int) {
        out.writeByte(value and 255)
        out.writeByte((value ushr 8) and 255)
    }

    private fun writeLzwBlocks(out: DataOutputStream, pixels: ByteArray) {
        val clearCode = 256
        val endCode = 257
        var codeSize = 9
        var nextCode = 258
        var dictionary = HashMap<Int, Int>(4096)
        val block = ByteArrayOutputStream(255)
        var bitBuffer = 0
        var bitCount = 0

        fun writeDataByte(value: Int) {
            block.write(value and 255)
            if (block.size() == 255) {
                out.writeByte(block.size())
                block.writeTo(out)
                block.reset()
            }
        }
        fun emit(code: Int) {
            bitBuffer = bitBuffer or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                writeDataByte(bitBuffer)
                bitBuffer = bitBuffer ushr 8
                bitCount -= 8
            }
        }
        fun resetDictionary() {
            dictionary = HashMap(4096)
            codeSize = 9
            nextCode = 258
        }

        emit(clearCode)
        if (pixels.isNotEmpty()) {
            var prefix = pixels[0].toInt() and 255
            for (index in 1 until pixels.size) {
                val pixel = pixels[index].toInt() and 255
                val key = (prefix shl 8) or pixel
                val found = dictionary[key]
                if (found != null) {
                    prefix = found
                } else {
                    emit(prefix)
                    if (nextCode < 4096) {
                        dictionary[key] = nextCode++
                        if (nextCode == (1 shl codeSize) && codeSize < 12) codeSize++
                    } else {
                        emit(clearCode)
                        resetDictionary()
                    }
                    prefix = pixel
                }
            }
            emit(prefix)
        }
        emit(endCode)
        if (bitCount > 0) writeDataByte(bitBuffer)
        if (block.size() > 0) {
            out.writeByte(block.size())
            block.writeTo(out)
        }
        out.writeByte(0)
    }
}
