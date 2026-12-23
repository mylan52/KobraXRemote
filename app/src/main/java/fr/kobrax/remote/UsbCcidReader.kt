package fr.kobrax.remote

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Read-only CCID transport for contactless readers exposing ISO-DEP APDUs. */
object UsbCcidReader {
    data class Candidate(val device: UsbDevice, val usbInterface: UsbInterface, val bulkIn: UsbEndpoint, val bulkOut: UsbEndpoint)

    fun candidates(manager: UsbManager): List<Candidate> {
        val found = mutableListOf<Candidate>()
        for (device in manager.deviceList.values) for (index in 0 until device.interfaceCount) {
            val intf = device.getInterface(index)
            if (intf.interfaceClass != 0x0B) continue
            var input: UsbEndpoint? = null
            var output: UsbEndpoint? = null
            for (epIndex in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(epIndex)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK) continue
                if (ep.direction == UsbConstants.USB_DIR_IN) input = ep else output = ep
            }
            if (input != null && output != null) found.add(Candidate(device, intf, input, output))
        }
        return found
    }

    fun readNdef(manager: UsbManager, candidate: Candidate): JSONObject {
        val device = candidate.device
        val connection = manager.openDevice(device) ?: throw IllegalStateException("Android n'a pas pu ouvrir le lecteur USB.")
        try {
            if (!connection.claimInterface(candidate.usbInterface, true)) throw IllegalStateException("Impossible de réserver l'interface CCID.")
            val transcript = JSONArray()
            var sequence = 0
            fun command(message: Int, payload: ByteArray = ByteArray(0), p0: Int = 0, p1: Int = 0, p2: Int = 0): ByteArray {
                val header = ByteArray(10)
                header[0] = message.toByte()
                putLe32(header, 1, payload.size)
                header[5] = 0
                val commandSequence = sequence++ and 0xFF
                header[6] = commandSequence.toByte()
                header[7] = p0.toByte()
                header[8] = p1.toByte()
                header[9] = p2.toByte()
                val packet = header + payload
                val sent = connection.bulkTransfer(candidate.bulkOut, packet, packet.size, 5000)
                if (sent != packet.size) throw IllegalStateException("Écriture CCID incomplète : " + sent + "/" + packet.size)
                var frame: ByteArray? = null
                var attempts = 0
                while (attempts++ < 4) {
                    val response = ByteArray(16384)
                    val count = connection.bulkTransfer(candidate.bulkIn, response, response.size, 12000)
                    if (count < 10) throw IllegalStateException("Réponse CCID absente ou trop courte.")
                    val candidateFrame = response.copyOf(count)
                    if ((candidateFrame[6].toInt() and 0xFF) != commandSequence) continue
                    val status = candidateFrame[7].toInt() and 0xFF
                    transcript.put(JSONObject().put("command", "0x%02X".format(message))
                        .put("response", "0x%02X".format(candidateFrame[0].toInt() and 0xFF))
                        .put("status", status).put("error", candidateFrame[8].toInt() and 0xFF)
                        .put("payload_length", le32(candidateFrame, 1)))
                    if ((status and 0x03) == 0x02) continue
                    if ((status and 0x03) != 0) throw IllegalStateException("Erreur d'état CCID : 0x%02X".format(status))
                    if ((candidateFrame[0].toInt() and 0xFF) != 0x80) throw IllegalStateException("Réponse CCID inattendue : 0x%02X".format(candidateFrame[0].toInt() and 0xFF))
                    frame = candidateFrame
                    break
                }
                val completed = frame ?: throw IllegalStateException("Le lecteur CCID n'a pas terminé la commande.")
                val declared = le32(completed, 1)
                if (declared < 0 || declared > completed.size - 10) throw IllegalStateException("Longueur CCID incohérente.")
                return completed.copyOfRange(10, 10 + declared)
            }
            fun apdu(bytes: ByteArray): ByteArray {
                val response = command(0x6F, bytes)
                if (response.size < 2 || response[response.size - 2] != 0x90.toByte() || response.last() != 0x00.toByte()) {
                    throw IllegalStateException("APDU refusée : " + response.takeLast(2).joinToString("") { "%02X".format(it) })
                }
                return response.copyOfRange(0, response.size - 2)
            }
            val atr = command(0x62)
            apdu(byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, 0x07, 0xD2.toByte(), 0x76, 0x00, 0x00, 0x85.toByte(), 0x01, 0x01, 0x00))
            apdu(byteArrayOf(0x00, 0xA4.toByte(), 0x00, 0x0C, 0x02, 0xE1.toByte(), 0x03))
            val cc = apdu(byteArrayOf(0x00, 0xB0.toByte(), 0x00, 0x00, 0x0F))
            if (cc.size < 15) throw IllegalStateException("Capability Container Type 4 incomplet.")
            val ccLength = ((cc[0].toInt() and 0xFF) shl 8) or (cc[1].toInt() and 0xFF)
            val maxRead = ((((cc[3].toInt() and 0xFF) shl 8) or (cc[4].toInt() and 0xFF)).coerceIn(1, 240))
            var cursor = 7
            var ndefFile = -1
            var maxNdef = 0
            while (cursor + 1 < cc.size) {
                val tag = cc[cursor].toInt() and 0xFF
                val length = cc[cursor + 1].toInt() and 0xFF
                if (cursor + 2 + length > cc.size) break
                if (tag == 0x04 && length >= 6) {
                    ndefFile = ((cc[cursor + 2].toInt() and 0xFF) shl 8) or (cc[cursor + 3].toInt() and 0xFF)
                    maxNdef = ((cc[cursor + 4].toInt() and 0xFF) shl 8) or (cc[cursor + 5].toInt() and 0xFF)
                    break
                }
                cursor += 2 + length
            }
            if (ndefFile < 0 || maxNdef <= 0) throw IllegalStateException("Aucun fichier NDEF Type 4 annoncé.")
            apdu(byteArrayOf(0x00, 0xA4.toByte(), 0x00, 0x0C, 0x02, (ndefFile shr 8).toByte(), ndefFile.toByte()))
            val nlenBytes = apdu(byteArrayOf(0x00, 0xB0.toByte(), 0x00, 0x00, 0x02))
            if (nlenBytes.size != 2) throw IllegalStateException("NLEN NDEF illisible.")
            val nlen = ((nlenBytes[0].toInt() and 0xFF) shl 8) or (nlenBytes[1].toInt() and 0xFF)
            if (nlen <= 0 || nlen > maxNdef || nlen > 16384) throw IllegalStateException("Taille NDEF invalide : " + nlen)
            val output = ByteArrayOutputStream(nlen)
            while (output.size() < nlen) {
                val count = minOf(maxRead, nlen - output.size())
                val position = 2 + output.size()
                if (position > 0x7FFF) throw IllegalStateException("Fichier NDEF trop grand pour READ BINARY court.")
                val part = apdu(byteArrayOf(0x00, 0xB0.toByte(), (position shr 8).toByte(), position.toByte(), count.toByte()))
                if (part.isEmpty() || part.size > count) throw IllegalStateException("Lecture NDEF interrompue.")
                output.write(part)
            }
            return JSONObject().put("transport", "USB CCID / ISO-DEP / ISO 7816-4")
                .put("device_name", device.deviceName).put("vendor_id", device.vendorId).put("product_id", device.productId)
                .put("atr_hex", hex(atr)).put("cc_length", ccLength).put("ndef_file_id", "%04X".format(ndefFile))
                .put("ndef_length", nlen)
                .put("ndef_message_base64", android.util.Base64.encodeToString(output.toByteArray(), android.util.Base64.NO_WRAP))
                .put("ccid_exchange", transcript)
        } finally {
            try { connection.releaseInterface(candidate.usbInterface) } catch (_: Exception) { }
            connection.close()
        }
    }

    private fun putLe32(target: ByteArray, offset: Int, value: Int) {
        for (i in 0..3) target[offset + i] = (value ushr (8 * i)).toByte()
    }
    private fun le32(source: ByteArray, offset: Int): Int =
        (source[offset].toInt() and 0xFF) or ((source[offset + 1].toInt() and 0xFF) shl 8) or
            ((source[offset + 2].toInt() and 0xFF) shl 16) or ((source[offset + 3].toInt() and 0xFF) shl 24)
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it) }
}
