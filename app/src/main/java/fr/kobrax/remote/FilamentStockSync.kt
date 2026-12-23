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
        val activeId = prefs.getString(activeSpoolPreferenceKey(printerName), "") ?: ""
        if (!isPrinting) {
            prefs.edit().remove("filament_sync_last_key").remove("filament_sync_last_g")
                .putBoolean("filament_sync_was_printing", false).apply()
            return Result(message = "Aucune impression en cours.")
        }
        if (activeId.isBlank()) return Result(message = "Aucune bobine chargée dans l'application.")
        val printer = printerName.trim().ifBlank { "Kobra X" }
        val key = printer + "|" + activeId + "|" + jobKey.trim().take(180)
        val previousKey = prefs.getString("filament_sync_last_key", "") ?: ""
        val previousValue = prefs.getFloat("filament_sync_last_g", -1f).toDouble()
        val hasPrevious = previousKey == key && previousValue >= 0.0 && !newPrintDetected
        if (!hasPrevious || newPrintDetected) {
            // Establish a fresh baseline at the first sample of each job. This avoids
            // treating a lifetime-total sensor as if it were reset for every print.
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
        // Reject abrupt sensor jumps; the next valid sample becomes the new baseline.
        if (delta > 100.0) return Result(message = "Variation capteur anormale ignorée.")
        var targetIndex = -1
        var target: JSONObject? = null
        for (i in 0 until inventory.length()) {
            val item = inventory.optJSONObject(i) ?: continue
            if (item.optString("id") == activeId) {
                targetIndex = i
                target = item
                break
            }
        }
        if (target == null) {
            prefs.edit().remove(activeSpoolPreferenceKey(printerName))
                .remove("filament_sync_last_key").remove("filament_sync_last_g").apply()
            return Result(message = "La bobine chargée n'existe plus dans le stock.")
        }
        val remaining = target.optDouble("remaining_g", 0.0).coerceAtLeast(0.0)
        val actualDeduction = minOf(delta, remaining)
        val newRemaining = (remaining - actualDeduction).coerceAtLeast(0.0)
        target.put("remaining_g", newRemaining)
        inventory.put(targetIndex, target)
        prefs.edit().putString("filament_inventory", inventory.toString()).apply()
        return Result(actualDeduction, newRemaining, "Stock mis à jour.")
    }
}
