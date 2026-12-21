package fr.kobrax.remote

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local preventive-maintenance ledger. It records user-confirmed service
 * operations and never sends commands to the printer.
 */
object MaintenanceTracker {
    data class Task(
        val id: String,
        val title: String,
        val intervalHours: Double,
        val lastAtHours: Double
    ) {
        val dueAtHours: Double get() = lastAtHours + intervalHours
        fun remaining(currentHours: Double): Double = dueAtHours - currentHours
    }

    private val defaults = listOf(
        Triple("nozzle", "Contrôler / remplacer la buse", 250.0),
        Triple("rods", "Nettoyer et lubrifier les axes", 100.0),
        Triple("belts", "Contrôler la tension des courroies", 200.0),
        Triple("bed", "Nettoyer et contrôler le plateau", 25.0),
        Triple("screws", "Vérifier vis et fixations", 150.0)
    )

    fun currentHours(prefs: SharedPreferences): Double =
        prefs.getFloat("maintenance_total_hours", 0f).toDouble().coerceIn(0.0, 100000.0)

    fun setCurrentHours(prefs: SharedPreferences, value: Double) {
        require(value.isFinite() && value in 0.0..100000.0)
        prefs.edit().putFloat("maintenance_total_hours", value.toFloat()).apply()
    }

    fun tasks(prefs: SharedPreferences): List<Task> {
        val raw = try { JSONArray(prefs.getString("maintenance_tasks", "[]") ?: "[]") }
        catch (_: Exception) { JSONArray() }
        val saved = HashMap<String, JSONObject>()
        for (i in 0 until raw.length()) raw.optJSONObject(i)?.let { saved[it.optString("id")] = it }
        return defaults.map { (id, title, interval) ->
            val item = saved[id]
            Task(
                id,
                title,
                (item?.optDouble("interval_hours", interval) ?: interval).coerceIn(1.0, 10000.0),
                (item?.optDouble("last_at_hours", 0.0) ?: 0.0).coerceIn(0.0, currentHours(prefs))
            )
        }
    }

    fun markServiced(prefs: SharedPreferences, id: String) {
        val current = currentHours(prefs)
        val items = JSONArray()
        tasks(prefs).forEach { task ->
            items.put(JSONObject()
                .put("id", task.id)
                .put("interval_hours", task.intervalHours)
                .put("last_at_hours", if (task.id == id) current else task.lastAtHours))
        }
        prefs.edit().putString("maintenance_tasks", items.toString()).apply()
    }

    fun updateInterval(prefs: SharedPreferences, id: String, interval: Double) {
        require(interval.isFinite() && interval in 1.0..10000.0)
        val items = JSONArray()
        tasks(prefs).forEach { task ->
            items.put(JSONObject()
                .put("id", task.id)
                .put("interval_hours", if (task.id == id) interval else task.intervalHours)
                .put("last_at_hours", task.lastAtHours))
        }
        prefs.edit().putString("maintenance_tasks", items.toString()).apply()
    }

    fun formatHours(value: Double): String =
        String.format(java.util.Locale.FRANCE, "%.1f h", value.coerceAtLeast(0.0))
}
