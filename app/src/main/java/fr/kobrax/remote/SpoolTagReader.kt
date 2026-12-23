package fr.kobrax.remote

import android.content.Context
import android.nfc.tech.Ndef
import android.nfc.NdefMessage
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import android.nfc.tech.NfcBarcode
import android.nfc.tech.NdefFormatable
import android.util.Base64
import com.upokecenter.cbor.CBORObject
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Lecture conservatrice des technologies exposées par Android.
 * Les données sont archivées même lorsqu'aucun décodeur de bobine n'est disponible.
 * Aucun secteur MIFARE Classic protégé n'est forcé et aucune commande d'écriture n'est envoyée.
 */
object SpoolTagReader {
    private const val MAX_CAPTURE_BYTES = 4096
    private const val MAX_V_BLOCKS = 128

    fun read(tag: Tag, context: Context): JSONObject {
        val uid = tag.id?.joinToString("") { "%02X".format(it) }.orEmpty()
        val technologies = JSONArray().apply { tag.techList.forEach { put(it.substringAfterLast('.')) } }
        val raw = JSONObject()
            .put("schema", 1)
            .put("captured_at", System.currentTimeMillis())
            .put("uid", uid)
            .put("technologies", technologies)
        val data = JSONObject()
            .put("format", "Étiquette NFC non décodée")
            .put("uid", uid)
            .put("technologies", technologies)

        captureNdef(tag, raw, data)
        captureNfcA(tag, raw, data, context)
        captureUltralight(tag, raw, data, context)
        captureNfcV(tag, raw, data, context)
        captureNfcF(tag, raw, data, context)
        captureIsoDep(tag, raw)
        captureIsoDepNdef(tag, raw, data, context)
        captureClassicMetadata(tag, raw, data)
        captureOtherMetadata(tag, raw)

        val decodedText = data.optString("ndef_text")
        if (decodedText.isNotBlank()) {
            val parsed = parseTextPayload(decodedText)
            if (parsed != null) {
                val keys = parsed.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    data.put(key, parsed.get(key))
                }
            }
        }
        data.remove("ndef_text")
        if (data.optString("material").isNotBlank() || data.optString("sku").isNotBlank()) {
            data.put("format", data.optString("format").ifBlank { "NDEF générique" })
        }
        raw.put("decoded_summary", JSONObject()
            .put("format", data.optString("format"))
            .put("brand", data.optString("brand"))
            .put("material", data.optString("material"))
            .put("color", data.optString("color"))
            .put("sku", data.optString("sku")))
        return JSONObject().put("data", data).put("raw", raw)
    }

    private fun captureNdef(tag: Tag, raw: JSONObject, data: JSONObject) {
        val ndef = Ndef.get(tag) ?: return
        try {
            ndef.connect()
            val message = ndef.ndefMessage
            val records = JSONArray()
            val texts = mutableListOf<String>()
            message?.records?.forEach { record ->
                val payload = record.payload ?: ByteArray(0)
                records.put(JSONObject()
                    .put("tnf", record.tnf)
                    .put("type_hex", hex(record.type))
                    .put("id_hex", hex(record.id))
                    .put("payload_base64", Base64.encodeToString(payload, Base64.NO_WRAP)))
                if (record.tnf == 2.toShort().toShort()) {
                    val mime = String(record.type, Charsets.UTF_8).lowercase(Locale.ROOT)
                    when (mime) {
                        "application/vnd.openprinttag", "application/openprinttag" -> decodeOpenPrintTag(payload, data)
                        "application/opentag3d" -> {
                            val textPayload = String(payload, Charsets.UTF_8).trimStart()
                            if (textPayload.startsWith("{")) {
                                parseTextPayload(textPayload)?.let { mergeDecodedData(data, it) }
                            } else decodeOpenTag3d(payload, data)
                        }
                        "application/vnd.opentag3d", "application/json", "application/vnd.openspool+json", "application/openspool+json", "application/vnd.openspool" ->
                            parseTextPayload(String(payload, Charsets.UTF_8))?.let { mergeDecodedData(data, it) }
                    }
                }
                val type = record.type ?: ByteArray(0)
                if (record.tnf == 1.toShort().toShort() && type.contentEquals(byteArrayOf(0x54))) {
                    val languageLength = if (payload.isNotEmpty()) payload[0].toInt() and 0x3F else 0
                    val offset = (1 + languageLength).coerceAtMost(payload.size)
                    texts.add(String(payload, offset, (payload.size - offset).coerceAtLeast(0), Charsets.UTF_8))
                } else if (record.tnf == 1.toShort() && type.contentEquals(byteArrayOf(0x55))) {
                    val uri = try { record.toUri()?.toString().orEmpty() } catch (_: Exception) { "" }
                    if (uri.isNotBlank()) {
                        data.put("tag_url", uri)
                        try {
                            val parsedUri = android.net.Uri.parse(uri)
                            val query = JSONObject()
                                .put("brand", parsedUri.getQueryParameter("brand") ?: "")
                                .put("material", parsedUri.getQueryParameter("type") ?: parsedUri.getQueryParameter("material") ?: "")
                                .put("color", parsedUri.getQueryParameter("color_hex")?.let { if (it.startsWith("#")) it else "#" + it } ?: "")
                                .put("nozzle_temp_min_c", parsedUri.getQueryParameter("min_temp") ?: JSONObject.NULL)
                                .put("nozzle_temp_max_c", parsedUri.getQueryParameter("max_temp") ?: JSONObject.NULL)
                            if (query.optString("material").isNotBlank()) mergeDecodedData(data, query)
                        } catch (_: Exception) { }
                    } else texts.add(String(payload, Charsets.UTF_8))
                }
            }
            raw.put("ndef", JSONObject()
                .put("type", ndef.type ?: "")
                .put("max_size", ndef.maxSize)
                .put("writable", ndef.isWritable)
                .put("records", records))
            if (texts.isNotEmpty()) data.put("ndef_text", texts.joinToString("\n"))
        } catch (e: Exception) {
            raw.put("ndef_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture impossible"))
        } finally {
            try { ndef.close() } catch (_: Exception) { }
        }
    }

    private fun captureNfcA(tag: Tag, raw: JSONObject, data: JSONObject, context: Context) {
        val tech = NfcA.get(tag) ?: return
        val sak = tech.sak.toInt() and 0xFF
        val meta = JSONObject()
            .put("atqa_hex", hex(tech.atqa))
            .put("sak", sak)
            .put("max_transceive_length", tech.maxTransceiveLength)
        raw.put("nfc_a", meta)
        // Fallback for Type 2-compatible NFC-A tags on controllers that do not
        // enumerate Android's optional MifareUltralight wrapper.
        if (sak != 0x00 || MifareUltralight.get(tag) != null || MifareClassic.get(tag) != null) return
        val memory = java.io.ByteArrayOutputStream()
        var pages = 0
        try {
            tech.connect()
            var page = 0
            while (memory.size() < MAX_CAPTURE_BYTES && page <= 252) {
                val response = tech.transceive(byteArrayOf(0x30, page.toByte()))
                if (response.size != 16) break
                memory.write(response)
                pages += 4
                page += 4
            }
            val bytes = memory.toByteArray()
            raw.put("nfc_a_type2_fallback", JSONObject()
                .put("pages_read", pages)
                .put("memory_base64", Base64.encodeToString(bytes, Base64.NO_WRAP)))
            decodeType2Ndef(bytes, raw, data, context)
            if (!decodeTigerTag(bytes, data, context)) decodeAnycubicAce(bytes, data)
        } catch (e: Exception) {
            raw.put("nfc_a_type2_fallback", JSONObject()
                .put("pages_read", pages)
                .put("partial_memory_base64", Base64.encodeToString(memory.toByteArray(), Base64.NO_WRAP))
                .put("read_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture impossible")))
            val partial = memory.toByteArray()
            decodeType2Ndef(partial, raw, data, context)
            if (!decodeTigerTag(partial, data, context)) decodeAnycubicAce(partial, data)
        } finally {
            try { tech.close() } catch (_: Exception) { }
        }
    }

    private fun captureUltralight(tag: Tag, raw: JSONObject, data: JSONObject, context: Context) {
        val tech = MifareUltralight.get(tag) ?: return
        val bytes = ArrayList<Byte>()
        var pagesRead = 0
        try {
            tech.connect()
            var page = 0
            while (bytes.size < MAX_CAPTURE_BYTES && page <= 252) {
                val response = tech.readPages(page)
                if (response.isEmpty()) break
                for (value in response) {
                    if (bytes.size >= MAX_CAPTURE_BYTES) break
                    bytes.add(value)
                }
                pagesRead += response.size / 4
                page += 4
            }
            val memory = bytes.toByteArray()
            raw.put("mifare_ultralight", JSONObject()
                .put("type", tech.type)
                .put("pages_read", pagesRead)
                .put("memory_base64", Base64.encodeToString(memory, Base64.NO_WRAP)))
            decodeType2Ndef(memory, raw, data, context)
            if (!decodeTigerTag(memory, data, context)) decodeAnycubicAce(memory, data)
        } catch (e: Exception) {
            raw.put("mifare_ultralight", JSONObject()
                .put("pages_read", pagesRead)
                .put("partial_memory_base64", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
                .put("read_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture impossible")))
            val partialMemory = bytes.toByteArray()
            decodeType2Ndef(partialMemory, raw, data, context)
            if (!decodeTigerTag(partialMemory, data, context)) decodeAnycubicAce(partialMemory, data)
        } finally {
            try { tech.close() } catch (_: Exception) { }
        }
    }


    fun decodeNdefMessageBytes(messageBytes: ByteArray, context: Context): JSONObject {
        val raw = JSONObject().put("schema", 1).put("captured_at", System.currentTimeMillis())
            .put("transport", "NDEF message decoder")
            .put("ndef_message_base64", Base64.encodeToString(messageBytes, Base64.NO_WRAP))
        val data = JSONObject().put("format", "NDEF générique").put("brand", "").put("material", "").put("color", "")
        try {
            val message = NdefMessage(messageBytes)
            val records = JSONArray()
            val texts = mutableListOf<String>()
            for (record in message.records) {
                val payload = record.payload ?: ByteArray(0)
                val type = record.type ?: ByteArray(0)
                records.put(JSONObject().put("tnf", record.tnf).put("type_hex", hex(type))
                    .put("id_hex", hex(record.id)).put("payload_base64", Base64.encodeToString(payload, Base64.NO_WRAP)))
                if (record.tnf == 2.toShort()) {
                    val mime = String(type, Charsets.UTF_8).lowercase(Locale.ROOT)
                    when (mime) {
                        "application/vnd.openprinttag", "application/openprinttag" -> decodeOpenPrintTag(payload, data)
                        "application/opentag3d", "application/vnd.opentag3d" -> {
                            val text = String(payload, Charsets.UTF_8).trimStart()
                            if (text.startsWith("{")) parseTextPayload(text)?.let { mergeDecodedData(data, it) }
                            else decodeOpenTag3d(payload, data)
                        }
                        "application/json", "application/vnd.openspool+json", "application/openspool+json", "application/vnd.openspool" ->
                            parseTextPayload(String(payload, Charsets.UTF_8))?.let { mergeDecodedData(data, it) }
                    }
                } else if (record.tnf == 1.toShort() && type.contentEquals(byteArrayOf(0x54))) {
                    val languageLength = if (payload.isNotEmpty()) payload[0].toInt() and 0x3F else 0
                    val offset = (1 + languageLength).coerceAtMost(payload.size)
                    texts.add(String(payload, offset, (payload.size - offset).coerceAtLeast(0), Charsets.UTF_8))
                } else if (record.tnf == 1.toShort() && type.contentEquals(byteArrayOf(0x55))) {
                    try {
                        val uri = record.toUri()?.toString().orEmpty()
                        if (uri.isNotBlank()) {
                            data.put("tag_url", uri)
                            val parsed = android.net.Uri.parse(uri)
                            val query = JSONObject()
                                .put("brand", parsed.getQueryParameter("brand") ?: "")
                                .put("material", parsed.getQueryParameter("type") ?: parsed.getQueryParameter("material") ?: "")
                                .put("color", parsed.getQueryParameter("color_hex")?.let { if (it.startsWith("#")) it else "#" + it } ?: "")
                            if (query.optString("material").isNotBlank()) mergeDecodedData(data, query)
                        }
                    } catch (_: Exception) { }
                }
            }
            raw.put("records", records)
            if (texts.isNotEmpty()) parseTextPayload(texts.joinToString("\n"))?.let { mergeDecodedData(data, it) }
            if (data.optString("material").isNotBlank() || data.optString("brand").isNotBlank()) {
                data.put("format", data.optString("format").ifBlank { "NDEF décodé" })
            }
        } catch (e: Exception) {
            raw.put("decode_error", e.javaClass.simpleName + ": " + (e.message ?: "NDEF invalide"))
        }
        raw.put("decoded_summary", JSONObject().put("format", data.optString("format"))
            .put("brand", data.optString("brand")).put("material", data.optString("material"))
            .put("color", data.optString("color")).put("sku", data.optString("sku")))
        return JSONObject().put("data", data).put("raw", raw)
    }

    fun decodeRawMemory(memory: ByteArray, context: Context): JSONObject? {
        val data = JSONObject()
        if (decodeTigerTag(memory, data, context)) return data
        if (decodeAnycubicAce(memory, data)) return data
        return null
    }

    private fun decodeTigerTag(memory: ByteArray, data: JSONObject, context: Context): Boolean {
        val start = 16
        if (memory.size < start + 144) return false
        val tag = memory.copyOfRange(start, start + 144)
        if (hex(tag.copyOfRange(0, 4)) != "BC0FCB97") return false
        fun u16(offset: Int) = ((tag[offset].toInt() and 255) shl 8) or (tag[offset + 1].toInt() and 255)
        fun u24(offset: Int) = ((tag[offset].toInt() and 255) shl 16) or ((tag[offset + 1].toInt() and 255) shl 8) or (tag[offset + 2].toInt() and 255)
        fun u32(offset: Int): Long = ((tag[offset].toLong() and 255) shl 24) or ((tag[offset + 1].toLong() and 255) shl 16) or ((tag[offset + 2].toLong() and 255) shl 8) or (tag[offset + 3].toLong() and 255)
        fun lookup(file: String, id: Int): JSONObject? = try {
            val rows = JSONArray(context.assets.open("tigertag/" + file).bufferedReader().use { it.readText() })
            (0 until rows.length()).firstNotNullOfOrNull { rows.optJSONObject(it)?.takeIf { row -> row.optInt("id", -1) == id } }
        } catch (_: Exception) { null }

        val productId = u32(4)
        val materialId = u16(8)
        val brandId = u16(14)
        val materialRow = lookup("id_material.json", materialId)
        val brandRow = lookup("id_brand.json", brandId)
        val materialBase = materialRow?.optString("label").orEmpty().ifBlank { materialRow?.optString("material_type").orEmpty() }
        val aspects = listOf(lookup("id_aspect.json", tag[10].toInt() and 255), lookup("id_aspect.json", tag[11].toInt() and 255))
            .mapNotNull { it?.optString("label")?.takeIf { value -> value.isNotBlank() && value != "-" && value != "None" } }
            .distinct()
        val material = (materialBase.ifBlank { "Matière #" + materialId }) + aspects.filterNot { materialBase.contains(it, true) }.joinToString("") { " " + it }
        val brand = brandRow?.optString("name").orEmpty().ifBlank { "Marque #" + brandId }
        val color = "#%02X%02X%02X".format(tag[16].toInt() and 255, tag[17].toInt() and 255, tag[18].toInt() and 255)
        val initial = u24(20)
        val remaining = u24(76)
        val unit = tag[23].toInt() and 255
        val diameter = lookup("id_diameter.json", tag[13].toInt() and 255)?.optString("label")?.toDoubleOrNull()
        data.put("format", "TigerTag · NTAG21x")
            .put("brand", brand).put("material", material).put("color", color)
            .put("sku", productId.toString()).put("product_id", productId)
            .put("material_id", materialId).put("brand_id", brandId)
            .put("tag_type_id", tag[12].toInt() and 255)
            .put("signature_present", tag.copyOfRange(80, 144).any { it.toInt() != 0 })
            .put("signature_verified", false)
        if (unit == 21 && remaining > 0) data.put("weight_g", remaining)
        if (unit == 21 && initial > 0) data.put("nominal_weight_g", initial)
        if (diameter != null) data.put("diameter_mm", diameter)
        val nozzleMin = u16(24)
        val nozzleMax = u16(26)
        val dryTemp = tag[28].toInt() and 255
        val dryHours = tag[29].toInt() and 255
        val bedMin = tag[30].toInt() and 255
        val bedMax = tag[31].toInt() and 255
        if (nozzleMin in 50..450) data.put("nozzle_temp_min_c", nozzleMin)
        if (nozzleMax in 50..450) data.put("nozzle_temp_max_c", nozzleMax)
        if (dryTemp in 20..200) data.put("drying_temp_c", dryTemp)
        if (dryHours in 1..100) data.put("drying_time_h", dryHours)
        if (bedMin in 0..200) data.put("bed_temp_min_c", bedMin)
        if (bedMax in 0..200) data.put("bed_temp_max_c", bedMax)
        val secondColor = tag.copyOfRange(36, 39)
        val thirdColor = tag.copyOfRange(40, 43)
        if (secondColor.any { it.toInt() != 0 }) data.put("color_2", "#" + hex(secondColor))
        if (thirdColor.any { it.toInt() != 0 }) data.put("color_3", "#" + hex(thirdColor))
        val td = u16(44)
        if (td > 0) data.put("hueforge_td", td / 10.0)
        return true
    }

    private fun decodeAnycubicAce(memory: ByteArray, data: JSONObject): Boolean {
        if (memory.size < 128 || memory[16].toInt() != 0x7B || memory[17].toInt() != 0x00 ||
            memory[18].toInt() != 0x65 || memory[19].toInt() != 0x00) return false
        fun ascii(offset: Int, length: Int): String {
            if (offset >= memory.size) return ""
            val count = length.coerceAtMost(memory.size - offset)
            return String(memory, offset, count, Charsets.US_ASCII)
                .trim('\u0000', ' ', '\u0001', '\u007F')
        }
        fun u16le(offset: Int): Int {
            if (offset < 0 || offset + 1 >= memory.size) return 0
            return (memory[offset].toInt() and 0xFF) or ((memory[offset + 1].toInt() and 0xFF) shl 8)
        }
        val sku = ascii(20, 12)
        val brand = ascii(40, 16)
        val material = ascii(60, 16)
        if (sku.isBlank() || material.isBlank()) return false
        val red = if (memory.size > 83) memory[83].toInt() and 0xFF else 0
        val green = if (memory.size > 82) memory[82].toInt() and 0xFF else 0
        val blue = if (memory.size > 81) memory[81].toInt() and 0xFF else 0
        val diameter = u16le(120)
        val length = u16le(122)
        data.put("format", "Anycubic ACE · MIFARE Ultralight")
            .put("brand", brand.ifBlank { "Anycubic" })
            .put("sku", sku)
            .put("material", material)
            .put("color", "#%02X%02X%02X".format(red, green, blue))
        if (diameter in 50..500) data.put("diameter_mm", diameter / 100.0)
        if (length in 1..20000) data.put("filament_length_m", length)
        val weight = u16le(124)
        if (weight in 1..20000) data.put("nominal_weight_g", weight)
        val nozzleMin = u16le(96)
        val nozzleMax = u16le(98)
        val bedMin = u16le(116)
        val bedMax = u16le(118)
        if (nozzleMin in 100..400 && nozzleMax in nozzleMin..450) {
            data.put("nozzle_temp_min_c", nozzleMin).put("nozzle_temp_max_c", nozzleMax)
        }
        if (bedMin in 0..200 && bedMax in bedMin..250) {
            data.put("bed_temp_min_c", bedMin).put("bed_temp_max_c", bedMax)
        }
        return true
    }

    private fun decodeOpenTag3d(payload: ByteArray, data: JSONObject) {
        fun byteAt(offset: Int): Int = if (offset in payload.indices) payload[offset].toInt() and 0xFF else 0
        fun u16be(offset: Int): Int = (byteAt(offset) shl 8) or byteAt(offset + 1)
        fun text(offset: Int, length: Int): String {
            if (offset >= payload.size) return ""
            val count = length.coerceAtMost(payload.size - offset)
            return String(payload, offset, count, Charsets.UTF_8).trim('\u0000', ' ', '\u007F')
        }
        val version = u16be(0)
        val material = text(2, 5)
        val modifier = text(7, 5)
        val brand = text(12, 16)
        val colorName = text(0x1C, 32)
        val red = byteAt(0x3C)
        val green = byteAt(0x3D)
        val blue = byteAt(0x3E)
        val alpha = byteAt(0x3F)
        val serial = text(0x4C, 32)
        val sku = text(0x6C, 16)
        if (material.isBlank() || version == 0) return
        data.put("format", "OpenTag3D v" + String.format(Locale.ROOT, "%.3f", version / 1000.0))
            .put("brand", brand)
            .put("material", (material + if (modifier.isBlank()) "" else "-" + modifier))
            .put("color", if (alpha == 0) colorName else "#%02X%02X%02X".format(red, green, blue))
            .put("color_name", colorName)
            .put("serial", serial)
            .put("sku", sku)
        val diameter = u16be(0x8C)
        val nozzle = byteAt(0x90) * 5
        val nozzleMin = byteAt(0x91) * 5
        val nozzleMax = byteAt(0x92) * 5
        val chamber = byteAt(0x93) * 5
        val bed = byteAt(0x94) * 5
        val bedMin = byteAt(0x95) * 5
        val bedMax = byteAt(0x96) * 5
        val targetWeight = u16be(0x9E)
        val emptySpoolWeight = u16be(0xA0)
        val measuredLength = u16be(0xA2)
        val measuredWeight = u16be(0xA4)
        val dryTemp = byteAt(0x9A) * 5
        val dryTime = byteAt(0x9B)
        val density = u16be(0x9C)
        val year = u16be(0x84)
        val month = byteAt(0x86)
        val day = byteAt(0x87)
        if (diameter in 500..5000) data.put("diameter_mm", diameter / 1000.0)
        if (nozzle in 50..400) data.put("nozzle_temp_c", nozzle)
        if (nozzleMin in 50..400) data.put("nozzle_temp_min_c", nozzleMin)
        if (nozzleMax in 50..400) data.put("nozzle_temp_max_c", nozzleMax)
        if (chamber in 5..200) data.put("chamber_temp_c", chamber)
        if (bed in 0..200) data.put("bed_temp_c", bed)
        if (bedMin in 0..200) data.put("bed_temp_min_c", bedMin)
        if (bedMax in 0..200) data.put("bed_temp_max_c", bedMax)
        if (targetWeight in 1..20000) data.put("nominal_weight_g", targetWeight)
        if (emptySpoolWeight in 1..5000) data.put("empty_spool_weight_g", emptySpoolWeight)
        if (measuredLength in 1..20000) data.put("filament_length_m", measuredLength)
        if (measuredWeight in 1..20000) data.put("measured_weight_g", measuredWeight)
        if (dryTemp in 20..200) data.put("drying_temp_c", dryTemp)
        if (dryTime in 1..100) data.put("drying_time_h", dryTime)
        if (density in 500..5000) data.put("density_g_cm3", density / 1000.0)
        if (year in 2000..2100 && month in 1..12 && day in 1..31) {
            data.put("manufacture_date", "%04d-%02d-%02d".format(year, month, day))
        }
    }

    private fun mergeDecodedData(target: JSONObject, source: JSONObject) {
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            target.put(key, source.get(key))
        }
    }

    private fun decodeOpenPrintTag(payload: ByteArray, data: JSONObject) {
        try {
            fun value(map: CBORObject?, key: Int): CBORObject? {
                if (map == null) return null
                val keyObject = CBORObject.FromObject(key)
                return try { if (map.ContainsKey(keyObject)) map[keyObject] else null } catch (_: Exception) { null }
            }
            fun integer(map: CBORObject?, key: Int): Int? =
                try { value(map, key)?.AsInt32() } catch (_: Exception) { null }
            val stream = java.io.ByteArrayInputStream(payload)
            val meta = CBORObject.Read(stream)
            val metaEnd = payload.size - stream.available()
            val mainOffset = (integer(meta, 0) ?: metaEnd).coerceIn(metaEnd, payload.size)
            val auxOffset = integer(meta, 2)
            val mainEnd = (integer(meta, 1)?.let { mainOffset + it } ?: (auxOffset ?: payload.size))
                .coerceIn(mainOffset, payload.size)
            val main = CBORObject.Read(java.io.ByteArrayInputStream(payload.copyOfRange(mainOffset, mainEnd)))
            val auxSize = integer(meta, 3)
            val aux: CBORObject? = if (auxOffset != null && auxOffset in mainEnd..payload.size) {
                val auxEnd = (auxSize?.let { auxOffset + it } ?: payload.size).coerceIn(auxOffset, payload.size)
                CBORObject.Read(java.io.ByteArrayInputStream(payload.copyOfRange(auxOffset, auxEnd)))
            } else null
            val regionCount = if (aux == null) 1 else 2
            fun string(map: CBORObject?, key: Int): String =
                try { value(map, key)?.AsString().orEmpty() } catch (_: Exception) { "" }
            fun number(map: CBORObject?, key: Int): Double? =
                try { value(map, key)?.AsDouble() } catch (_: Exception) { null }
            fun bytes(map: CBORObject?, key: Int): ByteArray? =
                try { value(map, key)?.GetByteString() } catch (_: Exception) { null }

            val brand = string(main, 11)
            val namedMaterial = string(main, 10)
            val materialAbbreviation = string(main, 52)
            val materialType = number(main, 9)?.toInt()
            val materialNames = mapOf(
                0 to "PLA", 1 to "PETG", 2 to "TPU", 3 to "ABS", 4 to "ASA",
                5 to "PC", 6 to "PCTG", 7 to "PP", 8 to "PA6", 9 to "PA11",
                10 to "PA12", 11 to "PA66", 12 to "CPE", 13 to "TPE", 14 to "HIPS",
                15 to "PHA", 16 to "PET", 17 to "PEI", 18 to "PBT", 19 to "PVB",
                20 to "PVA", 21 to "PEKK", 22 to "PEEK", 23 to "BVOH", 24 to "TPC",
                25 to "PPS", 26 to "PPSU", 27 to "PVC", 28 to "PEBA", 29 to "PVDF",
                30 to "PPA", 31 to "PCL", 32 to "PES", 33 to "PMMA", 34 to "POM",
                35 to "PPE", 36 to "PS", 37 to "PSU", 38 to "TPI", 39 to "SBS",
                40 to "OBC", 41 to "EVA", 42 to "PA612"
            )
            val material = namedMaterial.ifBlank { materialAbbreviation.ifBlank { materialNames[materialType] ?: "" } }
            if (material.isBlank()) return
            val colorBytes = bytes(main, 19)
            val color = if (colorBytes != null && colorBytes.size >= 3) {
                "#" + colorBytes.take(3).joinToString("") { "%02X".format(it) }
            } else ""
            val fullWeight = number(main, 17) ?: number(main, 16)
            val emptyContainerWeight = number(main, 18)
            val consumed = number(aux, 0) ?: 0.0
            val remaining = fullWeight?.let { (it - consumed).coerceAtLeast(0.0) }
            val fullLengthMm = number(main, 54) ?: number(main, 53)
            val diameter = number(main, 30)
            data.put("format", "OpenPrintTag · NFC-V / CBOR")
                .put("brand", brand)
                .put("material", material)
                .put("color", color)
            if (remaining != null) data.put("weight_g", remaining)
            if (fullWeight != null) data.put("nominal_weight_g", fullWeight)
            if (emptyContainerWeight != null) data.put("empty_spool_weight_g", emptyContainerWeight)
            if (consumed > 0) data.put("consumed_weight_g", consumed)
            if (fullLengthMm != null) data.put("filament_length_m", fullLengthMm / 1000.0)
            if (diameter != null) data.put("diameter_mm", diameter)
            number(main, 34)?.let { data.put("nozzle_temp_min_c", it) }
            number(main, 35)?.let { data.put("nozzle_temp_max_c", it) }
            number(main, 37)?.let { data.put("bed_temp_min_c", it) }
            number(main, 38)?.let { data.put("bed_temp_max_c", it) }
            number(main, 57)?.let { data.put("drying_temp_c", it) }
            number(main, 58)?.let { data.put("drying_time_min", it) }
            string(main, 5).takeIf { it.isNotBlank() }?.let { data.put("serial", it) }
            string(main, 6).ifBlank { string(main, 7) }.takeIf { it.isNotBlank() }?.let { data.put("sku", it) }
            rawOpenPrintTagSummary(data, regionCount)
        } catch (_: Exception) {
            // Le payload CBOR non reconnu reste conservé dans l'archive brute.
        }
    }

    private fun rawOpenPrintTagSummary(data: JSONObject, regionCount: Int) {
        data.put("openprinttag_regions", regionCount)
    }

    private fun captureNfcV(tag: Tag, raw: JSONObject, data: JSONObject, context: Context) {
        val tech = NfcV.get(tag) ?: return
        val blocks = JSONArray()
        val memory = java.io.ByteArrayOutputStream()
        try {
            tech.connect()
            try {
                val systemInfo = tech.transceive(byteArrayOf(0x02, 0x2B))
                raw.put("nfc_v_system_info_hex", hex(systemInfo))
            } catch (e: Exception) {
                raw.put("nfc_v_system_info_error", e.javaClass.simpleName + ": " + (e.message ?: "non disponible"))
            }
            var totalBytes = 0
            for (block in 0 until MAX_V_BLOCKS) {
                if (totalBytes >= MAX_CAPTURE_BYTES) break
                val response = tech.transceive(byteArrayOf(0x02, 0x20, block.toByte()))
                if (response.isEmpty()) break
                val entry = JSONObject().put("block", block).put("response_hex", hex(response))
                blocks.put(entry)
                if (response.size > 1) memory.write(response, 1, response.size - 1)
                totalBytes += response.size
                if ((response[0].toInt() and 0x01) != 0) break
            }
            raw.put("nfc_v", JSONObject()
                .put("dsf_id_hex", hex(byteArrayOf(tech.dsfId)))
                .put("max_transceive_length", tech.maxTransceiveLength)
                .put("blocks", blocks))
            decodeType5Ndef(memory.toByteArray(), raw, data, context)
        } catch (e: Exception) {
            raw.put("nfc_v", JSONObject()
                .put("dsf_id_hex", hex(byteArrayOf(tech.dsfId)))
                .put("partial_blocks", blocks)
                .put("partial_memory_base64", Base64.encodeToString(memory.toByteArray(), Base64.NO_WRAP))
                .put("read_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture impossible")))
            decodeType5Ndef(memory.toByteArray(), raw, data, context)
        } finally {
            try { tech.close() } catch (_: Exception) { }
        }
    }

    private fun captureNfcF(tag: Tag, raw: JSONObject, data: JSONObject, context: Context) {
        if (Ndef.get(tag) != null) return
        val tech = NfcF.get(tag) ?: return
        val idm = tag.id ?: return
        if (idm.size != 8 || !tech.systemCode.contentEquals(byteArrayOf(0x12, 0xFC.toByte()))) return
        try {
            tech.connect()
            fun readBlocks(blocks: List<Int>): List<ByteArray> {
                if (blocks.isEmpty() || blocks.size > 12 || blocks.any { it !in 0..65535 }) {
                    throw IllegalArgumentException("Liste de blocs FeliCa hors plage.")
                }
                val body = java.io.ByteArrayOutputStream()
                body.write(0x06)
                body.write(idm)
                body.write(0x01)
                body.write(0x0B)
                body.write(0x00)
                body.write(blocks.size)
                blocks.forEach { block ->
                    if (block <= 255) {
                        body.write(0x80)
                        body.write(block)
                    } else {
                        body.write(0x00)
                        body.write((block shr 8) and 0xFF)
                        body.write(block and 0xFF)
                    }
                }
                val commandBody = body.toByteArray()
                val command = byteArrayOf((commandBody.size + 1).toByte()) + commandBody
                if (command.size > tech.maxTransceiveLength) throw IllegalStateException("Commande FeliCa trop longue.")
                val response = tech.transceive(command)
                if (response.size < 13 || (response[0].toInt() and 0xFF) != response.size ||
                    (response[1].toInt() and 0xFF) != 0x07 ||
                    !response.copyOfRange(2, 10).contentEquals(idm) ||
                    response[10].toInt() != 0 || response[11].toInt() != 0 ||
                    (response[12].toInt() and 0xFF) != blocks.size ||
                    response.size < 13 + blocks.size * 16) {
                    throw IllegalStateException("Réponse FeliCa CHECK invalide ou service NDEF inaccessible.")
                }
                return blocks.indices.map { index -> response.copyOfRange(13 + index * 16, 29 + index * 16) }
            }
            val attribute = readBlocks(listOf(0)).first()
            val checksum = ((attribute[14].toInt() and 0xFF) shl 8) or (attribute[15].toInt() and 0xFF)
            val calculated = (0 until 14).sumOf { attribute[it].toInt() and 0xFF } and 0xFFFF
            val version = attribute[0].toInt() and 0xFF
            val maxReadBlocks = (attribute[1].toInt() and 0xFF).coerceAtLeast(1)
            val maxBlocks = ((attribute[3].toInt() and 0xFF) shl 8) or (attribute[4].toInt() and 0xFF)
            val writeFlag = attribute[9].toInt() and 0xFF
            val rwFlag = attribute[10].toInt() and 0xFF
            val ndefLength = ((attribute[11].toInt() and 0xFF) shl 16) or
                ((attribute[12].toInt() and 0xFF) shl 8) or (attribute[13].toInt() and 0xFF)
            raw.put("nfc_f_type3_attribute", JSONObject()
                .put("version", version).put("max_read_blocks", maxReadBlocks)
                .put("max_ndef_blocks", maxBlocks).put("write_flag", writeFlag)
                .put("rw_flag", rwFlag).put("ndef_length", ndefLength)
                .put("checksum", checksum).put("checksum_valid", checksum == calculated))
            if ((version ushr 4) != 1 || checksum != calculated || writeFlag != 0 ||
                ndefLength <= 0 || ndefLength > 16384 || maxBlocks <= 0 ||
                ndefLength > maxBlocks * 16) {
                throw IllegalStateException("Attributs NDEF Type 3 invalides, incomplets ou en cours d'écriture.")
            }
            val maxPerCommand = minOf(maxReadBlocks, ((tech.maxTransceiveLength - 13) / 16).coerceAtLeast(1), 12)
            val blockCount = (ndefLength + 15) / 16
            val output = java.io.ByteArrayOutputStream(ndefLength)
            var block = 1
            while (block <= blockCount) {
                val count = minOf(maxPerCommand, blockCount - block + 1)
                readBlocks((block until block + count).toList()).forEach { output.write(it) }
                block += count
            }
            val message = output.toByteArray().copyOf(ndefLength)
            raw.put("nfc_f_type3_ndef_base64", Base64.encodeToString(message, Base64.NO_WRAP))
            val decoded = decodeNdefMessageBytes(message, context)
            decoded.optJSONObject("data")?.let { mergeDecodedData(data, it) }
            raw.put("nfc_f_type3_ndef", decoded.optJSONObject("raw") ?: JSONObject())
        } catch (e: Exception) {
            raw.put("nfc_f_type3_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture Type 3 impossible"))
        } finally {
            try { tech.close() } catch (_: Exception) { }
        }
    }

    private fun decodeType2Ndef(memory: ByteArray, raw: JSONObject, data: JSONObject, context: Context) {
        decodeNdefTlv(memory, 16, raw, data, context, "NFC-A Type 2")
    }

    private fun decodeType5Ndef(memory: ByteArray, raw: JSONObject, data: JSONObject, context: Context) {
        if (memory.size < 8 || (memory[0].toInt() and 0xFF) != 0xE1) return
        val version = memory[1].toInt() and 0xFF
        val memorySize = (memory[2].toInt() and 0xFF) * 8
        raw.put("nfc_v_type5_cc", JSONObject().put("version", version)
            .put("memory_size_bytes", memorySize).put("read_access", (memory[3].toInt() ushr 4) and 0x0F)
            .put("write_access", memory[3].toInt() and 0x0F))
        decodeNdefTlv(memory, 4, raw, data, context, "NFC-V Type 5")
    }

    private fun decodeNdefTlv(memory: ByteArray, start: Int, raw: JSONObject, data: JSONObject, context: Context, source: String) {
        var index = start.coerceAtLeast(0)
        while (index < memory.size) {
            val type = memory[index++].toInt() and 0xFF
            if (type == 0x00) continue
            if (type == 0xFE) return
            if (index >= memory.size) return
            var length = memory[index++].toInt() and 0xFF
            if (length == 0xFF) {
                if (index + 1 >= memory.size) return
                length = ((memory[index].toInt() and 0xFF) shl 8) or (memory[index + 1].toInt() and 0xFF)
                index += 2
            }
            if (length < 0 || index + length > memory.size) return
            if (type == 0x03 && length > 0) {
                val message = memory.copyOfRange(index, index + length)
                val decoded = decodeNdefMessageBytes(message, context)
                val decodedData = decoded.optJSONObject("data")
                if (decodedData != null) mergeDecodedData(data, decodedData)
                val decodedRaw = decoded.optJSONObject("raw") ?: JSONObject()
                raw.put("ndef_tlv_source", source).put("ndef_tlv", decodedRaw)
                return
            }
            index += length
        }
    }

    private fun captureIsoDep(tag: Tag, raw: JSONObject) {
        val tech = IsoDep.get(tag) ?: return
        raw.put("iso_dep", JSONObject()
            .put("historical_bytes_hex", hex(tech.historicalBytes))
            .put("hi_layer_response_hex", hex(tech.hiLayerResponse))
            .put("max_transceive_length", tech.maxTransceiveLength)
            .put("extended_length_supported", tech.isExtendedLengthApduSupported))
    }

    private fun captureIsoDepNdef(tag: Tag, raw: JSONObject, data: JSONObject, context: Context) {
        if (Ndef.get(tag) != null) return
        val tech = IsoDep.get(tag) ?: return
        try {
            tech.connect()
            fun apdu(command: ByteArray): ByteArray {
                val response = tech.transceive(command)
                if (response.size < 2 || response[response.size - 2] != 0x90.toByte() || response.last() != 0x00.toByte()) {
                    throw IllegalStateException("APDU Type 4 refusée : " + hex(response.takeLast(2).toByteArray()))
                }
                return response.copyOfRange(0, response.size - 2)
            }
            apdu(byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, 0x07, 0xD2.toByte(), 0x76, 0x00, 0x00, 0x85.toByte(), 0x01, 0x01, 0x00))
            apdu(byteArrayOf(0x00, 0xA4.toByte(), 0x00, 0x0C, 0x02, 0xE1.toByte(), 0x03))
            val cc = apdu(byteArrayOf(0x00, 0xB0.toByte(), 0x00, 0x00, 0x0F))
            if (cc.size < 15) throw IllegalStateException("Capability Container Type 4 incomplet.")
            val maxRead = ((((cc[3].toInt() and 0xFF) shl 8) or (cc[4].toInt() and 0xFF)).coerceIn(1, 240))
                .coerceAtMost((tech.maxTransceiveLength - 5).coerceAtLeast(1))
            var cursor = 7
            var fileId = -1
            var maxNdef = 0
            while (cursor + 1 < cc.size) {
                val tagByte = cc[cursor].toInt() and 0xFF
                val length = cc[cursor + 1].toInt() and 0xFF
                if (cursor + 2 + length > cc.size) break
                if (tagByte == 0x04 && length >= 6) {
                    fileId = ((cc[cursor + 2].toInt() and 0xFF) shl 8) or (cc[cursor + 3].toInt() and 0xFF)
                    maxNdef = ((cc[cursor + 4].toInt() and 0xFF) shl 8) or (cc[cursor + 5].toInt() and 0xFF)
                    break
                }
                cursor += 2 + length
            }
            if (fileId < 0 || maxNdef <= 0) throw IllegalStateException("Fichier NDEF Type 4 absent.")
            apdu(byteArrayOf(0x00, 0xA4.toByte(), 0x00, 0x0C, 0x02, (fileId shr 8).toByte(), fileId.toByte()))
            val lengthBytes = apdu(byteArrayOf(0x00, 0xB0.toByte(), 0x00, 0x00, 0x02))
            if (lengthBytes.size != 2) throw IllegalStateException("NLEN illisible.")
            val nlen = ((lengthBytes[0].toInt() and 0xFF) shl 8) or (lengthBytes[1].toInt() and 0xFF)
            if (nlen <= 0 || nlen > maxNdef || nlen > 16384) throw IllegalStateException("Taille NDEF invalide : " + nlen)
            val output = java.io.ByteArrayOutputStream(nlen)
            while (output.size() < nlen) {
                val count = minOf(maxRead, nlen - output.size())
                val position = 2 + output.size()
                if (position > 0x7FFF) throw IllegalStateException("Offset NDEF hors plage.")
                val chunk = apdu(byteArrayOf(0x00, 0xB0.toByte(), (position shr 8).toByte(), position.toByte(), count.toByte()))
                if (chunk.isEmpty() || chunk.size > count) throw IllegalStateException("Lecture NDEF interrompue.")
                output.write(chunk)
            }
            val decoded = decodeNdefMessageBytes(output.toByteArray(), context)
            val decodedData = decoded.optJSONObject("data")
            if (decodedData != null) mergeDecodedData(data, decodedData)
            raw.put("iso_dep_ndef", decoded.optJSONObject("raw") ?: JSONObject())
                .put("iso_dep_ndef_file_id", "%04X".format(fileId))
        } catch (e: Exception) {
            raw.put("iso_dep_ndef_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture Type 4 impossible"))
        } finally {
            try { tech.close() } catch (_: Exception) { }
        }
    }

    private fun captureClassicMetadata(tag: Tag, raw: JSONObject, data: JSONObject) {
        val tech = MifareClassic.get(tag) ?: return
        raw.put("mifare_classic", JSONObject()
            .put("type", tech.type)
            .put("size_bytes", tech.size)
            .put("block_count", tech.blockCount)
            .put("sector_count", tech.sectorCount)
            .put("note", "Lecture limitée aux formats reconnus et aux clés documentées."))
        try {
            tech.connect()
            if (!decodeQidiClassic(tech, raw, data) && !decodeCrealityClassic(tech, raw, data)) decodeBambuClassic(tech, raw, data, tag.id ?: ByteArray(0))
            captureClassicPublicBlocks(tech, raw)
        } catch (e: Exception) {
            raw.put("mifare_classic_read_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture impossible"))
        } finally {
            try { tech.close() } catch (_: Exception) { }
        }
    }

    private fun captureClassicPublicBlocks(tech: MifareClassic, raw: JSONObject) {
        val blocks = JSONObject()
        val defaultKey = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        var capturedBytes = 0
        for (sector in 0 until tech.sectorCount) {
            if (capturedBytes >= MAX_CAPTURE_BYTES) break
            val authenticatedWith = try {
                when {
                    tech.authenticateSectorWithKeyA(sector, defaultKey) -> "A"
                    tech.authenticateSectorWithKeyB(sector, defaultKey) -> "B"
                    else -> ""
                }
            } catch (_: Exception) { "" }
            if (authenticatedWith.isBlank()) continue
            val firstBlock = tech.sectorToBlock(sector)
            val dataBlockCount = (tech.getBlockCountInSector(sector) - 1).coerceAtLeast(0)
            for (offset in 0 until dataBlockCount) {
                if (capturedBytes >= MAX_CAPTURE_BYTES) break
                val blockNumber = firstBlock + offset
                try {
                    val block = tech.readBlock(blockNumber)
                    blocks.put(blockNumber.toString(), hex(block))
                    capturedBytes += block.size
                } catch (_: Exception) { }
            }
        }
        raw.put("mifare_classic_default_key_blocks", blocks)
            .put("mifare_classic_default_key_capture_bytes", capturedBytes)
    }

    private fun decodeQidiClassic(tech: MifareClassic, raw: JSONObject, data: JSONObject): Boolean {
        val keys = listOf(
            byteArrayOf(0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte()),
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        )
        var block: ByteArray? = null
        var keyLabel = ""
        for ((index, key) in keys.withIndex()) {
            if (tech.authenticateSectorWithKeyA(1, key)) {
                block = tech.readBlock(tech.sectorToBlock(1))
                keyLabel = if (index == 0) "QIDI-community-key" else "MIFARE-default-key"
                break
            }
        }
        val bytes = block ?: return false
        val materialCode = bytes[0].toInt() and 0xFF
        val colorCode = bytes[1].toInt() and 0xFF
        val manufacturerCode = bytes[2].toInt() and 0xFF
        val materials = mapOf(
            1 to "PLA", 2 to "PLA Matte", 3 to "PLA Metal", 4 to "PLA Silk", 5 to "PLA-CF",
            6 to "PLA-Wood", 7 to "PLA Basic", 8 to "PLA Matte Basic", 10 to "Support For PLA",
            11 to "ABS", 12 to "ABS-GF", 13 to "ABS-Metal", 14 to "ABS-Odorless",
            18 to "ASA", 19 to "ASA-AERO", 20 to "ASA-CF", 23 to "PC", 24 to "UltraPA",
            25 to "PA-CF", 26 to "UltraPA-CF25", 27 to "PA12-CF", 30 to "PAHT-CF",
            31 to "PAHT-GF", 32 to "Support For PAHT", 33 to "Support For PET/PA",
            34 to "PC/ABS-FR", 35 to "TPEE", 36 to "PEBA", 37 to "PET-CF", 38 to "PET-GF",
            39 to "PETG Basic", 40 to "PETG Tough", 41 to "PETG Rapido", 44 to "PETG-CF",
            45 to "PETG Translucent", 46 to "PPS-GF", 47 to "PVA", 48 to "TPU-AERO 64D",
            49 to "TPU-Aero", 50 to "TPU 95A-HF"
        )
        val colors = mapOf(
            1 to "#FAFAFA", 2 to "#060606", 3 to "#D9E3ED", 4 to "#5CF30F",
            5 to "#63E492", 6 to "#2850FF", 7 to "#FE98FE", 8 to "#DFD628",
            9 to "#228332", 10 to "#99DEFF", 11 to "#1714B0", 12 to "#CEC0FE",
            13 to "#CADE4B", 14 to "#1353AB", 15 to "#5EA9FD", 16 to "#A878FF",
            17 to "#FE717A", 18 to "#FF362D", 19 to "#E2DFCD", 20 to "#898F9B",
            21 to "#6E3812", 22 to "#CAC59F", 23 to "#F28636", 24 to "#B87F2B"
        )
        if (materialCode !in 1..50 || colorCode !in 1..24 || manufacturerCode !in 0..1) return false
        data.put("format", "QIDI Box · MIFARE Classic 1K")
            .put("brand", if (manufacturerCode == 1) "QIDI" else "Générique")
            .put("material", materials[materialCode] ?: ("Code matière " + materialCode))
            .put("color", colors[colorCode] ?: "")
        raw.put("qidi", JSONObject()
            .put("block", tech.sectorToBlock(1))
            .put("block_hex", hex(bytes))
            .put("material_code", materialCode)
            .put("color_code", colorCode)
            .put("manufacturer_code", manufacturerCode)
            .put("authentication_method", keyLabel))
        return true
    }

    private fun decodeCrealityClassic(tech: MifareClassic, raw: JSONObject, data: JSONObject): Boolean {
        val keys = listOf(
            byteArrayOf(0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte(), 0xD3.toByte(), 0xF7.toByte()),
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        )
        for (key in keys) {
            try {
                if (!tech.authenticateSectorWithKeyA(1, key)) continue
                val blocks = (4..6).map { tech.readBlock(it) }
                val bytes = ByteArray(blocks.sumOf { it.size })
                var offset = 0
                blocks.forEach {
                    System.arraycopy(it, 0, bytes, offset, it.size)
                    offset += it.size
                }
                val text = String(bytes, Charsets.US_ASCII).trim('\u0000', ' ', '\u007F')
                val match = Regex("^([0-9A-Fa-f]{3})\\s*([0-9]{5})\\s*([0-9A-Fa-f]{4})\\s*([0-9A-Fa-f]{5})\\s*#?([0-9A-Fa-f]{6})\\s*([0-9A-Fa-f]{5})\\s*([0-9A-Fa-f]{18})$")
                    .matchEntire(text) ?: continue
                val parts = match.groupValues
                data.put("format", "Creality CFS · MIFARE Classic")
                    .put("brand", "Creality")
                    .put("sku", parts[4])
                    .put("color", "#" + parts[5].uppercase(Locale.ROOT))
                    .put("serial", parts[6])
                raw.put("creality", JSONObject()
                    .put("blocks_hex", JSONArray().put(hex(blocks[0])).put(hex(blocks[1])).put(hex(blocks[2])))
                    .put("batch", parts[1])
                    .put("production_date_code", parts[2])
                    .put("supplier_code", parts[3])
                    .put("material_id", parts[4])
                    .put("spool_id", parts[6]))
                return true
            } catch (_: Exception) { }
        }
        return false
    }

    private fun decodeBambuClassic(tech: MifareClassic, raw: JSONObject, data: JSONObject, uid: ByteArray) {
        if (uid.size != 4) return
        val master = byteArrayOf(
            0x9A.toByte(), 0x75.toByte(), 0x9C.toByte(), 0xF2.toByte(),
            0xC4.toByte(), 0xF7.toByte(), 0xCA.toByte(), 0xFF.toByte(),
            0x22.toByte(), 0x2C.toByte(), 0xB9.toByte(), 0x76.toByte(),
            0x9B.toByte(), 0x41.toByte(), 0xBC.toByte(), 0x96.toByte()
        )
        val keys = deriveBambuKeys(uid, master)
        val blocks = JSONObject()
        for (sector in 0..9) {
            try {
                if (!tech.authenticateSectorWithKeyA(sector, keys[sector])) continue
                val first = tech.sectorToBlock(sector)
                for (offset in 0..2) {
                    val blockNumber = first + offset
                    if (blockNumber == 0) continue
                    blocks.put(blockNumber.toString(), hex(tech.readBlock(blockNumber)))
                }
            } catch (_: Exception) { }
        }
        raw.put("bambu_classic_blocks", blocks)
        fun block(number: Int): ByteArray? {
            val value = blocks.optString(number.toString())
            if (value.length != 32) return null
            return ByteArray(16) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
        fun ascii(value: ByteArray?): String =
            value?.let { String(it, Charsets.US_ASCII).trim('\u0000', ' ', '\u007F') } ?: ""
        fun u16le(value: ByteArray?, offset: Int): Int {
            if (value == null || offset < 0 || offset + 1 >= value.size) return 0
            return (value[offset].toInt() and 0xFF) or ((value[offset + 1].toInt() and 0xFF) shl 8)
        }
        val tray = block(1)
        val baseType = ascii(block(2))
        val detailType = ascii(block(4))
        val spool = block(5)
        if (tray == null || (baseType.isBlank() && detailType.isBlank()) || spool == null) return
        val red = spool[0].toInt() and 0xFF
        val green = spool[1].toInt() and 0xFF
        val blue = spool[2].toInt() and 0xFF
        val weight = u16le(spool, 4)
        val diameter = try {
            java.nio.ByteBuffer.wrap(spool).order(java.nio.ByteOrder.LITTLE_ENDIAN).getFloat(8)
        } catch (_: Exception) { 0f }
        val materialId = ascii(tray.copyOfRange(8, 16))
        data.put("format", "Bambu Lab RFID · MIFARE Classic")
            .put("brand", "Bambu Lab")
            .put("material", detailType.ifBlank { baseType })
            .put("color", "#%02X%02X%02X".format(red, green, blue))
            .put("sku", materialId)
            .put("signature_verified", false)
        if (weight in 1..20000) data.put("nominal_weight_g", weight)
        if (diameter in 0.5f..5.0f) data.put("diameter_mm", diameter.toDouble())
        val thermal = block(6)
        if (thermal != null) {
            val dryingTemp = u16le(thermal, 0)
            val dryingHours = u16le(thermal, 2)
            if (dryingTemp in 20..200) data.put("drying_temp_c", dryingTemp)
            if (dryingHours in 1..100) data.put("drying_time_h", dryingHours)
            val bed = u16le(thermal, 6)
            val nozzleMax = u16le(thermal, 8)
            val nozzleMin = u16le(thermal, 10)
            if (bed in 0..200) data.put("bed_temp_c", bed)
            if (nozzleMin in 100..400 && nozzleMax in nozzleMin..450) {
                data.put("nozzle_temp_min_c", nozzleMin).put("nozzle_temp_max_c", nozzleMax)
            }
        }
        val length = u16le(block(14), 4)
        if (length in 1..20000) data.put("filament_length_m", length)
        val production = ascii(block(12))
        if (production.isNotBlank()) data.put("serial", production)
        raw.put("bambu", JSONObject()
            .put("decoded_blocks", blocks.length())
            .put("signature_verified", false)
            .put("note", "Décodage communautaire ; la signature RSA du tag n'est pas vérifiée."))
    }

    private fun deriveBambuKeys(uid: ByteArray, salt: ByteArray): List<ByteArray> {
        val extract = javax.crypto.Mac.getInstance("HmacSHA256")
        extract.init(javax.crypto.spec.SecretKeySpec(salt, "HmacSHA256"))
        val pseudoRandomKey = extract.doFinal(uid)
        val info = byteArrayOf(0x52, 0x46, 0x49, 0x44, 0x2D, 0x41, 0x00)
        val output = ByteArray(96)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < output.size) {
            val expand = javax.crypto.Mac.getInstance("HmacSHA256")
            expand.init(javax.crypto.spec.SecretKeySpec(pseudoRandomKey, "HmacSHA256"))
            expand.update(previous)
            expand.update(info)
            expand.update(counter.toByte())
            previous = expand.doFinal()
            val count = minOf(previous.size, output.size - offset)
            System.arraycopy(previous, 0, output, offset, count)
            offset += count
            counter++
        }
        return (0 until 16).map { output.copyOfRange(it * 6, it * 6 + 6) }
    }

    private fun captureOtherMetadata(tag: Tag, raw: JSONObject) {
        NfcB.get(tag)?.let { raw.put("nfc_b", JSONObject().put("application_data_hex", hex(it.applicationData)).put("protocol_info_hex", hex(it.protocolInfo))) }
        NfcF.get(tag)?.let { raw.put("nfc_f", JSONObject().put("system_code_hex", hex(it.systemCode)).put("manufacturer_hex", hex(it.manufacturer))) }
        NfcBarcode.get(tag)?.let {
            val barcode = it.barcode
            raw.put("nfc_barcode", JSONObject().put("type", it.type).put("barcode_hex", hex(barcode)))
        }
        raw.put("ndef_formatable_available", NdefFormatable.get(tag) != null)
    }

    private fun parseTextPayload(value: String): JSONObject? {
        val text = value.trim()
        if (text.isEmpty()) return null
        try {
            val source = JSONObject(text)
            val color = source.optString("color", source.optString("color_hex", source.optString("colorHex")))
            val protocol = source.optString("protocol")
            val materialBase = source.optString("material", source.optString("type", source.optString("material_name", source.optString("filament_type"))))
            val subtype = source.optString("subtype")
            val result = JSONObject()
                .put("format", source.optString("format", if (protocol.equals("openspool", true)) "OpenSpool NDEF JSON" else protocol.ifBlank { "NDEF générique" }))
                .put("brand", source.optString("brand", source.optString("manufacturer", source.optString("vendor"))))
                .put("sku", source.optString("sku", source.optString("SKU")))
                .put("material", materialBase + if (subtype.isBlank()) "" else "-" + subtype)
                .put("color", if (color.matches(Regex("(?i)[0-9a-f]{6}([0-9a-f]{2})?"))) "#" + color else color)
                .put("weight_g", source.opt("weight_g") ?: source.opt("weight") ?: source.opt("remaining_weight_g") ?: JSONObject.NULL)
            val minTemp = source.opt("min_temp") ?: source.opt("min_print_temperature")
            val maxTemp = source.opt("max_temp") ?: source.opt("max_print_temperature")
            val bedMin = source.opt("bed_min_temp") ?: source.opt("bed_temp_min")
            val bedMax = source.opt("bed_max_temp") ?: source.opt("bed_temp_max")
            if (minTemp != null && minTemp != JSONObject.NULL) result.put("nozzle_temp_min_c", minTemp.toString().toDoubleOrNull() ?: JSONObject.NULL)
            if (maxTemp != null && maxTemp != JSONObject.NULL) result.put("nozzle_temp_max_c", maxTemp.toString().toDoubleOrNull() ?: JSONObject.NULL)
            if (bedMin != null && bedMin != JSONObject.NULL) result.put("bed_temp_min_c", bedMin.toString().toDoubleOrNull() ?: JSONObject.NULL)
            if (bedMax != null && bedMax != JSONObject.NULL) result.put("bed_temp_max_c", bedMax.toString().toDoubleOrNull() ?: JSONObject.NULL)
            val diameter = source.opt("diameter_mm") ?: source.opt("diameter")
            if (diameter != null && diameter != JSONObject.NULL) result.put("diameter_mm", diameter.toString().toDoubleOrNull() ?: JSONObject.NULL)
            return result
        } catch (_: Exception) { }
        val fields = linkedMapOf<String, String>()
        text.split(Regex("[;,&\\n\\r]")).forEach { part ->
            val pair = part.split("=", ":", limit = 2)
            if (pair.size == 2) fields[pair[0].trim().lowercase(Locale.ROOT)] = pair[1].trim()
        }
        if (fields.isEmpty()) return null
        return JSONObject()
            .put("format", "NDEF texte générique")
            .put("brand", fields["brand"] ?: fields["manufacturer"] ?: "")
            .put("sku", fields["sku"] ?: "")
            .put("material", fields["material"] ?: fields["type"] ?: "")
            .put("color", fields["color"] ?: "")
            .put("weight_g", fields["weight_g"] ?: fields["weight"] ?: JSONObject.NULL)
    }

    private fun hex(bytes: ByteArray?): String =
        bytes?.joinToString("") { "%02X".format(it) } ?: ""
}
