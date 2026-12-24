package fr.kobrax.remote

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Per-printer preventive-maintenance ledger.
 * Print hours prefer the Anycubic integration's per-job elapsed-time sensor and accumulate its
 * deltas locally. A cumulative lifetime sensor remains an optional higher-priority source.
 * This class never sends commands to the printer.
 */
object MaintenanceTracker {
    private const val DAY_MS = 86_400_000L
    private const val MAX_HISTORY = 200
    private const val DEFAULT_JOB_TIME_ENTITY = "sensor.anycubic_kobra_x_elapsed_time"
    private const val LEGACY_JOB_TIME_ENTITY = "sensor.anycubic_kobra_x_print_time"

    data class Task(
        val id: String,
        val title: String,
        val description: String,
        val intervalDays: Double,
        val intervalHours: Double,
        val lastAtHours: Double,
        val lastAtMillis: Long,
        val afterEachPrint: Boolean = false,
        val afterPrintPending: Boolean = false,
        val custom: Boolean = false
    )

    data class Alert(val taskId: String, val title: String, val message: String, val state: String)

    private val defaults = listOf(
        Task("bed", "Nettoyer le plateau", "Après chaque impression ou dès qu'il y a des résidus. Attendre que le plateau soit à une température sûre et utiliser un chiffon non pelucheux ou une éponge douce.", 0.0, 0.0, 0.0, 0L, afterEachPrint = true),
        Task("rods", "Inspecter les rails X et Y", "Inspection mensuelle : retirer poussière et débris des rails et tiges linéaires, puis vérifier le déplacement fluide de la tête et du plateau, imprimante éteinte et débranchée.", 30.0, 100.0, 0.0, 0L),
        Task("y_grease", "Nettoyer et graisser les rails Y", "Tous les 2 à 3 mois : retirer les débris sous le plateau et appliquer une petite quantité de graisse avec l'accessoire adapté. Ne pas graisser les courroies ni le chemin du filament.", 75.0, 0.0, 0.0, 0L),
        Task("z_screw", "Nettoyer et graisser la vis Z", "Tous les 3 mois : nettoyer la vis mère puis appliquer une fine couche de graisse adaptée. Répartir doucement le lubrifiant et essuyer l'excédent.", 90.0, 0.0, 0.0, 0L),
        Task("y_deep", "Entretien approfondi des rails Y", "Tous les 6 à 12 mois : nettoyage et relubrification approfondis. Cette opération peut nécessiter le retrait du capot inférieur et la déconnexion de câbles ; la confier à une personne compétente si nécessaire.", 270.0, 0.0, 0.0, 0L),
        Task("nozzle", "Inspecter la buse et l'extrusion", "Vérifier l'absence de bouchon, dépôt de carbone, usure ou extrusion irrégulière. Inspecter aussi les roues d'entraînement de l'extrudeur ; appliquer uniquement le lubrifiant prescrit par le manuel et le tenir à l'écart du chemin du filament.", 30.0, 250.0, 0.0, 0L),
        Task("belts", "Inspecter courroies et poulies", "Vérifier l'usure, l'alignement, la tension et les bruits anormaux. Ne pas appliquer de lubrifiant sur les courroies.", 90.0, 200.0, 0.0, 0L),
        Task("screws", "Vérifier vis et fixations", "Contrôler vis, fixations et éléments mécaniques accessibles. Ne pas serrer excessivement.", 90.0, 150.0, 0.0, 0L),
        Task("purge", "Inspecter le système de purge et les consommables", "Contrôler le purgeur, la lame, la chaussette et lingette silicone, ainsi que les tubes PTFE. Retirer les résidus et remplacer les éléments déformés ou usés.", 30.0, 0.0, 0.0, 0L),
        Task("cooling", "Nettoyer ventilateurs, caméra et capteurs", "Retirer poussière et débris des ventilateurs, de l'objectif caméra et des capteurs de filament. Nettoyer délicatement la caméra avec un chiffon non pelucheux.", 30.0, 0.0, 0.0, 0L)
    )

    private fun profileName(prefs: SharedPreferences): String =
        (prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X").trim().ifBlank { "Kobra X" }

    private fun prefix(prefs: SharedPreferences): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(profileName(prefs).lowercase(Locale.ROOT).toByteArray(Charsets.UTF_8))
        val suffix = digest.take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "maintenance_printer_$suffix"
    }

    private fun key(prefs: SharedPreferences, suffix: String) = "${prefix(prefs)}_$suffix"

    private fun legacyValueAllowed(prefs: SharedPreferences): Boolean =
        profileName(prefs).contains("Kobra X", ignoreCase = true)

    fun currentHours(prefs: SharedPreferences): Double {
        val scoped = key(prefs, "total_hours")
        if (!prefs.contains(scoped) && legacyValueAllowed(prefs) && prefs.contains("maintenance_total_hours")) {
            prefs.edit().putFloat(scoped, prefs.getFloat("maintenance_total_hours", 0f)).apply()
        }
        return prefs.getFloat(scoped, 0f).toDouble().coerceIn(0.0, 100000.0)
    }

    fun setCurrentHours(prefs: SharedPreferences, value: Double) {
        require(value.isFinite() && value in 0.0..100000.0)
        prefs.edit()
            .putFloat(key(prefs, "total_hours"), value.toFloat())
            .remove(key(prefs, "last_observation_ms"))
            .remove(key(prefs, "last_observation_printing"))
            .remove(key(prefs, "hours_source_offset"))
            .remove(key(prefs, "last_job_elapsed_minutes"))
            .remove(key(prefs, "last_job_elapsed_active"))
            .remove(key(prefs, "last_job_elapsed_job"))
            .apply()
    }

    @Synchronized
    fun recordPrintObservation(
        prefs: SharedPreferences,
        isPrinting: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
        maxGapMillis: Long = 180_000L,
        accumulate: Boolean = true,
        completed: Boolean = false
    ) {
        val lastKey = key(prefs, "last_observation_ms")
        val printingKey = key(prefs, "last_observation_printing")
        val last = prefs.getLong(lastKey, 0L)
        val wasPrinting = prefs.getBoolean(printingKey, false)
        if (completed && last > 0L && wasPrinting && !isPrinting) markPrintCompleted(prefs)
        if (completed && last > 0L && wasPrinting && !isPrinting) PrinterHistory.recordEvent(prefs, "completed", "Impression terminée · transition observée dans Home Assistant.")
        if (accumulate && last > 0L && wasPrinting && nowMillis > last) {
            val elapsed = nowMillis - last
            if (elapsed <= maxGapMillis) {
                val addedHours = elapsed.toDouble() / 3_600_000.0
                val total = (currentHours(prefs) + addedHours).coerceAtMost(100000.0)
                prefs.edit().putFloat(key(prefs, "total_hours"), total.toFloat()).apply()
            }
        }
        prefs.edit().putLong(lastKey, nowMillis).putBoolean(printingKey, isPrinting).apply()
    }

    fun hoursEntity(prefs: SharedPreferences): String =
        prefs.getString(key(prefs, "hours_entity"), "")?.trim().orEmpty()

    fun setHoursEntity(prefs: SharedPreferences, entity: String) {
        require(entity.isBlank() || entity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$")))
        prefs.edit()
            .putString(key(prefs, "hours_entity"), entity)
            .remove(key(prefs, "hours_source_offset"))
            .remove(key(prefs, "last_job_elapsed_minutes"))
            .remove(key(prefs, "last_job_elapsed_active"))
            .remove(key(prefs, "last_job_elapsed_job"))
            .apply()
    }

    fun jobTimeEntity(prefs: SharedPreferences): String {
        val storageKey = key(prefs, "job_time_entity")
        val configured = prefs.getString(storageKey, DEFAULT_JOB_TIME_ENTITY)?.trim().orEmpty()
        // Migrate the incorrect default used by earlier builds; preserve any other custom entity.
        if (configured == LEGACY_JOB_TIME_ENTITY) {
            prefs.edit().putString(storageKey, DEFAULT_JOB_TIME_ENTITY).apply()
            return DEFAULT_JOB_TIME_ENTITY
        }
        return configured
    }

    fun setJobTimeEntity(prefs: SharedPreferences, entity: String) {
        require(entity.isBlank() || entity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$")))
        prefs.edit()
            .putString(key(prefs, "job_time_entity"), entity)
            .remove(key(prefs, "last_job_elapsed_minutes"))
            .remove(key(prefs, "last_job_elapsed_active"))
            .remove(key(prefs, "last_job_elapsed_job"))
            .apply()
    }

    private fun parseElapsedMinutes(raw: String, unit: String): Double? {
        val normalized = unit.trim().lowercase(Locale.ROOT)
        val numeric = raw.trim().replace(',', '.').toDoubleOrNull()
        val minutes = if (numeric != null) {
            when (normalized) {
                "min", "minute", "minutes" -> numeric
                "h", "hr", "hrs", "hour", "hours", "heure", "heures" -> numeric * 60.0
                "s", "sec", "second", "seconds", "seconde", "secondes" -> numeric / 60.0
                else -> return null
            }
        } else {
            val parts = raw.trim().split(":")
            if (parts.size !in 2..3) return null
            val values = parts.map { it.toDoubleOrNull() ?: return null }
            if (values.any { !it.isFinite() || it < 0.0 }) return null
            if (parts.size == 3) values[0] * 60.0 + values[1] + values[2] / 60.0
            else values[0] + values[1] / 60.0
        }
        return minutes.takeIf { it.isFinite() && it in 0.0..43200.0 }
    }

    /**
     * Adds only the increase of Anycubic's per-print elapsed-time sensor.
     * The sensor resets for a new job, so a lower reading starts a new segment.
     * The completed flag allows the final delta to be captured on the first idle report.
     */
    @Synchronized
    fun recordJobElapsedTimeSample(
        prefs: SharedPreferences,
        rawValue: String,
        unit: String,
        isJobActive: Boolean,
        completed: Boolean = false,
        jobKey: String = ""
    ): Boolean {
        val currentMinutes = parseElapsedMinutes(rawValue, unit) ?: return false
        val lastKey = key(prefs, "last_job_elapsed_minutes")
        val activeKey = key(prefs, "last_job_elapsed_active")
        val jobKeyStorage = key(prefs, "last_job_elapsed_job")
        val hasBaseline = prefs.contains(lastKey)
        val previousMinutes = prefs.getFloat(lastKey, 0f).toDouble()
        val wasActive = prefs.getBoolean(activeKey, false)
        val normalizedJobKey = jobKey.trim().take(180)
        val previousJobKey = prefs.getString(jobKeyStorage, "").orEmpty()
        val jobChanged = normalizedJobKey.isNotBlank() && previousJobKey.isNotBlank() &&
            normalizedJobKey != previousJobKey
        var deltaMinutes = 0.0

        if (isJobActive) {
            deltaMinutes = when {
                !hasBaseline -> if (currentHours(prefs) <= 0.001) currentMinutes else 0.0
                !wasActive || jobChanged -> currentMinutes
                currentMinutes + 0.01 >= previousMinutes -> (currentMinutes - previousMinutes).coerceAtLeast(0.0)
                else -> currentMinutes
            }
        } else if (completed && hasBaseline && wasActive && currentMinutes + 0.01 >= previousMinutes) {
            deltaMinutes = (currentMinutes - previousMinutes).coerceAtLeast(0.0)
        }

        if (deltaMinutes > 0.0) {
            val total = (currentHours(prefs) + deltaMinutes / 60.0).coerceAtMost(100000.0)
            prefs.edit().putFloat(key(prefs, "total_hours"), total.toFloat()).apply()
        }
        val editor = prefs.edit()
            .putFloat(lastKey, currentMinutes.toFloat())
            .putBoolean(activeKey, isJobActive)
        if (normalizedJobKey.isNotBlank()) editor.putString(jobKeyStorage, normalizedJobKey)
        editor.apply()
        return true
    }

    /** Synchronizes a cumulative HA sensor only when its unit is explicit and recognized. */
    fun syncHoursFromEntity(prefs: SharedPreferences, rawValue: String, unit: String): Boolean {
        val value = rawValue.trim().replace(',', '.').toDoubleOrNull() ?: return false
        if (!value.isFinite() || value < 0.0) return false
        val normalizedUnit = unit.trim().lowercase(Locale.ROOT)
        val sourceHours = when (normalizedUnit) {
            "h", "hr", "hrs", "hour", "hours", "heure", "heures" -> value
            "min", "minute", "minutes" -> value / 60.0
            "s", "sec", "second", "seconds", "seconde", "secondes" -> value / 3600.0
            else -> return false
        }
        if (sourceHours > 100000.0) return false
        val offsetKey = key(prefs, "hours_source_offset")
        val current = currentHours(prefs)
        var offset = prefs.getFloat(offsetKey, Float.NaN).toDouble()
        if (!offset.isFinite()) {
            offset = current - sourceHours
            prefs.edit().putFloat(offsetKey, offset.toFloat()).apply()
        }
        var synchronized = sourceHours + offset
        if (synchronized < current - 0.05) {
            offset = current - sourceHours
            prefs.edit().putFloat(offsetKey, offset.toFloat()).apply()
            synchronized = current
        }
        if (synchronized.isFinite() && synchronized in 0.0..100000.0) {
            prefs.edit().putFloat(key(prefs, "total_hours"), synchronized.toFloat()).apply()
            return true
        }
        return false
    }

    private fun readSaved(prefs: SharedPreferences): JSONArray {
        val scoped = key(prefs, "tasks")
        val raw = if (prefs.contains(scoped)) prefs.getString(scoped, "[]")
        else if (legacyValueAllowed(prefs)) prefs.getString("maintenance_tasks", "[]")
        else "[]"
        return try { JSONArray(raw ?: "[]") } catch (_: Exception) { JSONArray() }
    }

    fun tasks(prefs: SharedPreferences): List<Task> {
        val raw = readSaved(prefs)
        val saved = LinkedHashMap<String, JSONObject>()
        for (i in 0 until raw.length()) raw.optJSONObject(i)?.let { item ->
            val id = item.optString("id")
            if (id.isNotBlank()) saved[id] = item
        }
        fun merge(base: Task): Task {
            val item = saved[base.id] ?: return base
            return base.copy(
                intervalDays = item.optDouble("interval_days", base.intervalDays).coerceIn(0.0, 3650.0),
                intervalHours = item.optDouble("interval_hours", base.intervalHours).coerceIn(0.0, 10000.0),
                lastAtHours = item.optDouble("last_at_hours", base.lastAtHours).coerceIn(0.0, currentHours(prefs)),
                lastAtMillis = item.optLong("last_at_millis", base.lastAtMillis).coerceAtLeast(0L),
                afterPrintPending = item.optBoolean("after_print_pending", base.afterPrintPending)
            )
        }
        val result = defaults.map(::merge).toMutableList()
        val known = defaults.map { it.id }.toSet()
        for ((id, item) in saved) {
            if (id in known || !item.optBoolean("custom", false)) continue
            result.add(
                Task(
                    id = id,
                    title = item.optString("title", "Entretien personnalisé").take(100),
                    description = item.optString("description", "Opération personnalisée.").take(500),
                    intervalDays = item.optDouble("interval_days", 0.0).coerceIn(0.0, 3650.0),
                    intervalHours = item.optDouble("interval_hours", 0.0).coerceIn(0.0, 10000.0),
                    lastAtHours = item.optDouble("last_at_hours", 0.0).coerceIn(0.0, currentHours(prefs)),
                    lastAtMillis = item.optLong("last_at_millis", 0L).coerceAtLeast(0L),
                    custom = true
                )
            )
        }
        return result
    }

    private fun saveTasks(prefs: SharedPreferences, tasks: List<Task>) {
        val array = JSONArray()
        tasks.forEach { task ->
            array.put(JSONObject()
                .put("id", task.id)
                .put("title", task.title)
                .put("description", task.description)
                .put("interval_days", task.intervalDays)
                .put("interval_hours", task.intervalHours)
                .put("last_at_hours", task.lastAtHours)
                .put("last_at_millis", task.lastAtMillis)
                .put("after_each_print", task.afterEachPrint)
                .put("after_print_pending", task.afterPrintPending)
                .put("custom", task.custom))
        }
        prefs.edit().putString(key(prefs, "tasks"), array.toString()).apply()
    }

    fun markServiced(prefs: SharedPreferences, id: String, note: String = "") {
        val now = System.currentTimeMillis()
        val current = currentHours(prefs)
        val tasks = tasks(prefs).map { task ->
            if (task.id == id) task.copy(lastAtHours = current, lastAtMillis = now, afterPrintPending = false) else task
        }
        val target = tasks.firstOrNull { it.id == id } ?: return
        saveTasks(prefs, tasks)
        val history = historyArray(prefs)
        history.put(JSONObject()
            .put("id", target.id)
            .put("title", target.title)
            .put("timestamp", now)
            .put("hours", current)
            .put("note", note.trim().take(500)))
        while (history.length() > MAX_HISTORY) history.remove(0)
        prefs.edit().putString(key(prefs, "history"), history.toString()).apply()
    }

    fun updateInterval(prefs: SharedPreferences, id: String, days: Double, hours: Double) {
        require(days.isFinite() && days in 0.0..3650.0)
        require(hours.isFinite() && hours in 0.0..10000.0)
        require(days > 0.0 || hours > 0.0 || tasks(prefs).firstOrNull { it.id == id }?.afterEachPrint == true)
        saveTasks(prefs, tasks(prefs).map { task ->
            if (task.id == id) task.copy(intervalDays = days, intervalHours = hours) else task
        })
    }

    fun addCustomTask(prefs: SharedPreferences, title: String, description: String, days: Double, hours: Double) {
        require(title.isNotBlank() && title.length <= 100)
        require(days.isFinite() && days in 0.0..3650.0)
        require(hours.isFinite() && hours in 0.0..10000.0)
        require(days > 0.0 || hours > 0.0)
        val current = tasks(prefs).toMutableList()
        current.add(Task(UUID.randomUUID().toString(), title.trim(), description.trim().take(500), days, hours, currentHours(prefs), 0L, custom = true))
        saveTasks(prefs, current)
    }

    fun markPrintCompleted(prefs: SharedPreferences) {
        saveTasks(prefs, tasks(prefs).map { task ->
            if (task.afterEachPrint) task.copy(afterPrintPending = true) else task
        })
    }

    fun alertStorageKey(prefs: SharedPreferences, taskId: String): String =
        key(prefs, "alert_" + taskId.replace(Regex("[^a-zA-Z0-9_-]"), "_"))

    fun alertFor(task: Task, currentHours: Double, nowMillis: Long = System.currentTimeMillis()): Alert? {
        if (task.afterEachPrint) {
            return if (task.afterPrintPending) Alert(task.id, task.title, "À effectuer après la dernière impression.", "due") else null
        }
        val dueByHours = task.intervalHours > 0.0 && currentHours - task.lastAtHours >= task.intervalHours
        val dateKnown = task.lastAtMillis > 0L
        val remainingMillis = if (dateKnown && task.intervalDays > 0.0)
            task.lastAtMillis + (task.intervalDays * DAY_MS).toLong() - nowMillis else Long.MAX_VALUE
        val dueByDate = dateKnown && task.intervalDays > 0.0 && remainingMillis <= 0L
        if (dueByHours || dueByDate) {
            val reason = if (dueByHours && dueByDate) "échéance en heures et en date"
                else if (dueByHours) "intervalle d'heures d'impression atteint" else "échéance calendaire atteinte"
            return Alert(task.id, task.title, "Entretien à effectuer : $reason.", "due")
        }
        if (dateKnown && task.intervalDays > 0.0 && remainingMillis in 1..(7L * DAY_MS)) {
            val days = (remainingMillis.toDouble() / DAY_MS).toInt().coerceAtLeast(1)
            return Alert(task.id, task.title, "Entretien à prévoir dans environ $days jour(s).", "upcoming")
        }
        return null
    }

    fun status(task: Task, currentHours: Double, nowMillis: Long = System.currentTimeMillis()): String {
        if (task.afterEachPrint) return if (task.afterPrintPending) "À faire après la dernière impression" else "Après chaque impression"
        val alert = alertFor(task, currentHours, nowMillis)
        if (alert?.state == "due") return "À faire / échéance dépassée"
        val dateKnown = task.lastAtMillis > 0L
        if (task.intervalDays > 0.0 && !dateKnown) {
            val hoursRemaining = if (task.intervalHours > 0.0)
                task.intervalHours - (currentHours - task.lastAtHours) else Double.POSITIVE_INFINITY
            return if (hoursRemaining.isFinite())
                "Date à initialiser · dans ${formatHours(hoursRemaining)} d'impression"
            else "À initialiser · historique inconnu"
        }
        if (alert?.state == "upcoming") return alert.message
        val daysRemaining = if (dateKnown && task.intervalDays > 0.0)
            ((task.lastAtMillis + (task.intervalDays * DAY_MS).toLong() - nowMillis).toDouble() / DAY_MS).toInt()
        else Int.MAX_VALUE
        val hoursRemaining = if (task.intervalHours > 0.0)
            (task.intervalHours - (currentHours - task.lastAtHours)).coerceAtLeast(0.0)
        else Double.POSITIVE_INFINITY
        return when {
            daysRemaining != Int.MAX_VALUE && daysRemaining >= 0 -> "Dans $daysRemaining jour(s)"
            hoursRemaining.isFinite() -> "Dans ${formatHours(hoursRemaining)} d'impression"
            else -> "Intervalle non défini"
        }
    }

    fun history(prefs: SharedPreferences): List<JSONObject> {
        val array = historyArray(prefs)
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.asReversed()
    }

    fun formatHistory(prefs: SharedPreferences): String {
        val entries = history(prefs)
        if (entries.isEmpty()) return "Aucune intervention enregistrée pour cette imprimante."
        return entries.joinToString("\n\n") { item ->
            val date = java.text.SimpleDateFormat("dd/MM/yyyy à HH:mm", Locale.FRANCE)
                .format(java.util.Date(item.optLong("timestamp", 0L)))
            buildString {
                append(date).append(" · ").append(item.optString("title"))
                append("\nCompteur : ").append(formatHours(item.optDouble("hours", 0.0)))
                item.optString("note").takeIf { it.isNotBlank() }?.let { append("\nNote : ").append(it) }
            }
        }
    }

    private fun historyArray(prefs: SharedPreferences): JSONArray =
        try { JSONArray(prefs.getString(key(prefs, "history"), "[]") ?: "[]") } catch (_: Exception) { JSONArray() }

    fun formatHours(value: Double): String =
        String.format(Locale.FRANCE, "%.1f h", value.coerceAtLeast(0.0))

    fun formatDate(timestamp: Long): String =
        if (timestamp <= 0L) "Aucune date enregistrée"
        else java.text.SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(java.util.Date(timestamp))
}
