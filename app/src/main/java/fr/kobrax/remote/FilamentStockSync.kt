package fr.kobrax.remote

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Applies per-print filament-consumption deltas to the pooled stock of matching spools.
 * The selected spool identifies the filament family, not the physical spool in use.
 * The source sensor is cumulative for the current print; only positive deltas
 * are deducted, and the last sample is namespaced by printer and job.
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
        // Treat every spool with the same filament identity as one pooled stock.
        // The selected spool identifies the filament family; physical spool changes
        // do not affect consumption accounting or reset the cumulative print sensor.
        val poolReference = current.second
        val pool = (0 until inventory.length()).mapNotNull { i ->
            val candidate = inventory.optJSONObject(i) ?: return@mapNotNull null
            if (candidate.optDouble("remaining_g", 0.0) <= 0.0001 || !sameFilament(poolReference, candidate)) null
            else i to candidate
        }.sortedBy { (index, spool) -> if (spool.optString("id") == activeId) 0 else index + 1 }

        var remainingDelta = delta
        var totalDeducted = 0.0
        for ((index, spool) in pool) {
            if (remainingDelta <= 0.0001) break
            val available = spool.optDouble("remaining_g", 0.0).coerceAtLeast(0.0)
            val deduction = minOf(remainingDelta, available)
            spool.put("remaining_g", (available - deduction).coerceAtLeast(0.0))
            inventory.put(index, spool)
            totalDeducted += deduction
            remainingDelta -= deduction
        }

        prefs.edit().putString("filament_inventory", inventory.toString()).apply()
        val pooledRemaining = pool.sumOf { (index, _) ->
            inventory.optJSONObject(index)?.optDouble("remaining_g", 0.0)?.coerceAtLeast(0.0) ?: 0.0
        }
        val shortageMessage = if (remainingDelta > 0.0001)
            " Stock total de ce filament épuisé : ajoute une bobine pour continuer le suivi." else ""
        return Result(totalDeducted, pooledRemaining,
            String.format(Locale.FRANCE, "%.2f g débités · %.2f g restants au total.", totalDeducted, pooledRemaining) + shortageMessage)

    }
}
