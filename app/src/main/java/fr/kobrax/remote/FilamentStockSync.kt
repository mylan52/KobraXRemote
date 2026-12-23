package fr.kobrax.remote

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Applies per-print filament-consumption deltas to the explicitly loaded spool.
 * The source sensor is cumulative for the current print; only positive deltas
 * are deducted, and the last sample is namespaced by printer, spool and job.
 */
object FilamentStockSync {
    data class Result(val deductedGrams: Double = 0.0, val remainingGrams: Double? = null, val message: String = "")

    private val numberPattern = Regex("[-+]?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+)(?:[eE][-+]?\\d+)?")

    fun activeSpoolPreferenceKey(printerName: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(printerName.trim().ifBlank { "Kobra X" }.toByteArray(Charsets.UTF_8))
        val suffix = digest.take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "filament_inventory_active_spool_id_$suffix"
    }

    fun parseGrams(rawState: String, unit: String = "g"): Double? {
        val match = numberPattern.find(rawState) ?: return null
        val value = match.value.replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite() || value < 0.0) return null
        val normalizedUnit = unit.trim().lowercase(Locale.ROOT)
        val grams = when (normalizedUnit) {
            "mg" -> value / 1000.0
            "kg" -> value * 1000.0
            "g", "gram", "grams", "" -> value
            else -> return null
        }
        return grams.takeIf { it.isFinite() && it in 0.0..100000.0 }
    }

    @Synchronized
    fun applySample(
        prefs: SharedPreferences,
        consumedGrams: Double,
        isPrinting: Boolean,
        printerName: String,
        jobKey: String,
        newPrintDetected: Boolean
    ): Result {
        if (!consumedGrams.isFinite() || consumedGrams !in 0.0..100000.0) return Result(message = "Valeur capteur invalide.")
        val inventory = try {
            JSONArray(prefs.getString("filament_inventory", "[]") ?: "[]")
        } catch (_: Exception) { JSONArray() }
        var activeId = prefs.getString(activeSpoolPreferenceKey(printerName), "") ?: ""
        if (!isPrinting) {
            prefs.edit().remove("filament_sync_last_key").remove("filament_sync_last_g")
                .putBoolean("filament_sync_was_printing", false).apply()
            return Result(message = "Aucune impression en cours.")
        }
        if (activeId.isBlank()) return Result(message = "Aucune bobine chargée dans l'application.")
        val printer = printerName.trim().ifBlank { "Kobra X" }
        // Keep the consumption baseline tied to the print, not the physical spool.
        // This allows an automatic spool rollover without losing the next sensor delta.
        val key = printer + "|" + jobKey.trim().take(180)
        val previousKey = prefs.getString("filament_sync_last_key", "") ?: ""
        val previousValue = prefs.getFloat("filament_sync_last_g", -1f).toDouble()
        val hasPrevious = previousKey == key && previousValue >= 0.0 && !newPrintDetected
        if (!hasPrevious || newPrintDetected) {
            prefs.edit().putString("filament_sync_last_key", key)
                .putFloat("filament_sync_last_g", consumedGrams.toFloat())
                .putBoolean("filament_sync_was_printing", true).apply()
            return Result(message = "Référence de consommation initialisée.")
        }
        val delta = consumedGrams - previousValue.coerceAtLeast(0.0)
        prefs.edit().putString("filament_sync_last_key", key)
            .putFloat("filament_sync_last_g", consumedGrams.toFloat())
            .putBoolean("filament_sync_was_printing", true).apply()
        if (delta <= 0.0001) return Result(message = "Aucune nouvelle consommation.")
        if (delta > 100.0) return Result(message = "Variation capteur anormale ignorée.")

        fun findSpool(id: String): Pair<Int, JSONObject>? {
            for (i in 0 until inventory.length()) {
                val item = inventory.optJSONObject(i) ?: continue
                if (item.optString("id") == id) return i to item
            }
            return null
        }
        fun sameFilament(a: JSONObject, b: JSONObject): Boolean {
            fun normalized(value: String) = value.trim().lowercase(Locale.ROOT)
                .replace(Regex("\\s+"), " ")
            val diameterA = a.optDouble("diameter_mm", 1.75)
            val diameterB = b.optDouble("diameter_mm", 1.75)
            return normalized(a.optString("name")) == normalized(b.optString("name")) &&
                normalized(a.optString("material")) == normalized(b.optString("material")) &&
                normalized(a.optString("color")) == normalized(b.optString("color")) &&
                normalized(a.optString("slicer_profile")) == normalized(b.optString("slicer_profile")) &&
                kotlin.math.abs(diameterA - diameterB) < 0.001
        }

        var current = findSpool(activeId)
        if (current == null) {
            prefs.edit().remove(activeSpoolPreferenceKey(printerName))
                .remove("filament_sync_last_key").remove("filament_sync_last_g").apply()
            return Result(message = "La bobine chargée n'existe plus dans le stock.")
        }
        val originalSpool = current.second
        var remainingDelta = delta
        var totalDeducted = 0.0
        var lastRemaining = 0.0
        var switchedNames = mutableListOf<String>()
        var safety = 0
        while (remainingDelta > 0.0001 && safety++ < inventory.length() + 1) {
            val (index, spool) = current
            val available = spool.optDouble("remaining_g", 0.0).coerceAtLeast(0.0)
            val deduction = minOf(remainingDelta, available)
            val after = (available - deduction).coerceAtLeast(0.0)
            spool.put("remaining_g", after)
            inventory.put(index, spool)
            totalDeducted += deduction
            remainingDelta -= deduction
            lastRemaining = after
            if (after > 0.0001) break

            val next = (0 until inventory.length()).mapNotNull { i ->
                val candidate = inventory.optJSONObject(i) ?: return@mapNotNull null
                if (candidate.optString("id") == spool.optString("id")) null else
                    if (candidate.optDouble("remaining_g", 0.0) > 0.0001 && sameFilament(originalSpool, candidate))
                        i to candidate else null
            }.firstOrNull()
            if (next == null) break
            current = next
            activeId = next.second.optString("id")
            prefs.edit().putString(activeSpoolPreferenceKey(printerName), activeId).apply()
            switchedNames.add(
                next.second.optString("spool_code").takeIf { it.isNotBlank() }
                    ?: next.second.optString("name") + " · …" + activeId.takeLast(4)
            )
        }
        prefs.edit().putString("filament_inventory", inventory.toString()).apply()
        val currentSpool = findSpool(activeId)?.second
        val currentRemaining = currentSpool?.optDouble("remaining_g", 0.0) ?: lastRemaining
        val switchMessage = if (switchedNames.isEmpty()) "" else
            " Bobine suivante sélectionnée automatiquement : " + switchedNames.joinToString(", ") + "."
        val shortageMessage = if (remainingDelta > 0.0001) " Stock des bobines identiques épuisé : ajoute une bobine pour continuer le suivi." else ""
        return Result(totalDeducted, currentRemaining,
            String.format(Locale.FRANCE, "%.2f g débités.", totalDeducted) + switchMessage + shortageMessage)

    }
}
