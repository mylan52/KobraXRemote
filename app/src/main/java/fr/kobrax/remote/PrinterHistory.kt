package fr.kobrax.remote

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Bounded local telemetry and event history; authentication tokens are never stored here. */
data class TemperatureSample(val timestamp: Long, val nozzle: Float?, val bed: Float?)

object PrinterHistory {
    private const val EVENTS_KEY = "printer_event_history"
    private const val SAMPLES_KEY = "printer_telemetry_history"
    private const val MAX_EVENTS = 200
    private const val MAX_SAMPLES = 1440

    @Synchronized
    fun recordEvent(prefs: SharedPreferences, type: String, detail: String) {
        try {
            val current = JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]")
            val safeType = type.take(32)
            val safeDetail = detail.replace(Regex("\\s+"), " ").trim().take(220)
            val now = System.currentTimeMillis()
            val printer = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
            val last = current.optJSONObject(0)
            if (last != null && last.optString("type") == safeType && last.optString("detail") == safeDetail &&
                last.optString("printer", "Kobra X") == printer && now - last.optLong("at") < 60_000L) return
            val updated = JSONArray().put(JSONObject().put("type", safeType).put("detail", safeDetail).put("printer", printer).put("at", now))
            for (i in 0 until minOf(current.length(), MAX_EVENTS - 1)) current.optJSONObject(i)?.let { updated.put(it) }
            prefs.edit().putString(EVENTS_KEY, updated.toString()).apply()
        } catch (_: Exception) { /* Best-effort only; never block printing. */ }
    }

    @Synchronized
    fun recordSample(prefs: SharedPreferences, progress: Int?, nozzle: Float?, bed: Float?) {
        try {
            val current = JSONArray(prefs.getString(SAMPLES_KEY, "[]") ?: "[]")
            val now = System.currentTimeMillis()
            val printer = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
            val last = current.optJSONObject(0)
            if (last != null && last.optString("printer", "Kobra X") == printer && now - last.optLong("at") < 45_000L) return
            val sample = JSONObject().put("at", now).put("printer", printer)
            if (progress != null) sample.put("progress", progress.coerceIn(0, 100))
            if (nozzle != null && nozzle.isFinite() && nozzle in 0f..350f) sample.put("nozzle", nozzle.toDouble())
            if (bed != null && bed.isFinite() && bed in 0f..150f) sample.put("bed", bed.toDouble())
            val updated = JSONArray().put(sample)
            for (i in 0 until minOf(current.length(), MAX_SAMPLES - 1)) current.optJSONObject(i)?.let { updated.put(it) }
            prefs.edit().putString(SAMPLES_KEY, updated.toString()).apply()
        } catch (_: Exception) { /* Best-effort only. */ }
    }

    @Synchronized
    fun temperatureSamples(prefs: SharedPreferences): List<TemperatureSample> {
        val samples = try { JSONArray(prefs.getString(SAMPLES_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val activePrinter = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        return (0 until samples.length()).mapNotNull { index ->
            val item = samples.optJSONObject(index) ?: return@mapNotNull null
            // Multi-printer histories share one bounded store; never mix different machines on one chart.
            if (item.optString("printer", "Kobra X") != activePrinter) return@mapNotNull null
            val nozzle = if (item.has("nozzle")) item.optDouble("nozzle").toFloat() else null
            val bed = if (item.has("bed")) item.optDouble("bed").toFloat() else null
            if (nozzle == null && bed == null) null else TemperatureSample(item.optLong("at"), nozzle, bed)
        }.reversed()
    }
    @Synchronized
    fun formatEvents(prefs: SharedPreferences): String {
        val events = try { JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        if (events.length() == 0) return "Aucun événement enregistré."
        val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, Locale.FRANCE)
        return (0 until events.length()).mapNotNull { index ->
            events.optJSONObject(index)?.let { item ->
                dateFormat.format(Date(item.optLong("at"))) + " · " + item.optString("printer", "Kobra X") + "\n[" + item.optString("type") + "] " + item.optString("detail")
            }
        }.joinToString("\n\n")
    }

    @Synchronized
    fun completedPrintCount(prefs: SharedPreferences): Int {
        val events = try { JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val printer = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        return (0 until events.length()).count { index ->
            val item = events.optJSONObject(index)
            item != null && item.optString("printer", "Kobra X") == printer && item.optString("type") == "completed"
        }
    }

    @Synchronized
    fun formatRecentEvents(prefs: SharedPreferences, limit: Int = 6): String {
        val events = try { JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val printer = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.FRANCE)
        val rows = (0 until events.length()).mapNotNull { events.optJSONObject(it) }
            .filter { it.optString("printer", "Kobra X") == printer }
            .take(limit.coerceIn(1, 20))
        if (rows.isEmpty()) return "Aucune notification récente enregistrée pour $printer."
        return rows.joinToString("\n\n") { item ->
            dateFormat.format(Date(item.optLong("at"))) + " · " +
                item.optString("type").replace('_', ' ').uppercase(Locale.FRANCE) + "\n" +
                item.optString("detail", "Événement sans détail")
        } + "\n\nHistorique local : les événements manqués lorsque la surveillance était désactivée ne peuvent pas être reconstitués."
    }

    @Synchronized
    fun formatStatistics(prefs: SharedPreferences): String {
        val events = try { JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val samples = try { JSONArray(prefs.getString(SAMPLES_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val activePrinter = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        var completed = 0; var anomalies = 0; var filamentAlerts = 0
        var firstLayerAlerts = 0; var stalledAlerts = 0; var connectionEvents = 0
        var cameraChanges = 0; var visualAnomalies = 0
        var activePrinterEvents = 0
        var filamentConsumedGrams = 0.0
        for (i in 0 until events.length()) {
            val item = events.optJSONObject(i) ?: continue
            if (item.optString("printer", "Kobra X") != activePrinter) continue
            activePrinterEvents++
            when (item.optString("type")) {
                "completed" -> completed++
                "anomaly" -> anomalies++
                "filament" -> filamentAlerts++
                "first_layer" -> firstLayerAlerts++
                "stalled" -> stalledAlerts++
                "connection" -> connectionEvents++
                "camera_change" -> cameraChanges++
                "visual_anomaly" -> visualAnomalies++
                "filament_consumption" -> {
                    val match = Regex("""([0-9]+(?:[.,][0-9]+)?)\\s*g\\s+consommés""", RegexOption.IGNORE_CASE)
                        .find(item.optString("detail"))
                    match?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()?.let { filamentConsumedGrams += it }
                }
            }
        }
        var nozzleTotal = 0.0; var nozzleCount = 0; var bedTotal = 0.0; var bedCount = 0
        var activePrinterSamples = 0
        for (i in 0 until samples.length()) {
            val sample = samples.optJSONObject(i) ?: continue
            if (sample.optString("printer", "Kobra X") != activePrinter) continue
            activePrinterSamples++
            if (sample.has("nozzle")) { nozzleTotal += sample.optDouble("nozzle"); nozzleCount++ }
            if (sample.has("bed")) { bedTotal += sample.optDouble("bed"); bedCount++ }
        }
        val nozzle = if (nozzleCount > 0) String.format(Locale.FRANCE, "%.1f °C", nozzleTotal / nozzleCount) else "indisponible"
        val bed = if (bedCount > 0) String.format(Locale.FRANCE, "%.1f °C", bedTotal / bedCount) else "indisponible"
        val perPrinter = linkedMapOf<String, Int>()
        for (i in 0 until events.length()) {
            val item = events.optJSONObject(i) ?: continue
            val printer = item.optString("printer", "Kobra X")
            perPrinter[printer] = (perPrinter[printer] ?: 0) + 1
        }
        val printerSummary = if (perPrinter.isEmpty()) "Aucune donnée par imprimante" else perPrinter.entries.joinToString("\n") { it.key + " : " + it.value + " événement(s)" }
        return "Statistiques pour : " + activePrinter + "\nÉvénements conservés pour cette imprimante : " + activePrinterEvents + "\nImpressions terminées détectées : " + completed + "\nFilament consommé suivi : " + String.format(Locale.FRANCE, "%.2f g", filamentConsumedGrams) + "\nAnomalies détectées : " + anomalies + "\nAlertes filament : " + filamentAlerts + "\nRappels première couche : " + firstLayerAlerts + "\nAlertes de progression bloquée : " + stalledAlerts + "\nÉvénements de connexion : " + connectionEvents + "\nChangements visuels caméra : " + cameraChanges + "\nAnomalies visuelles IA : " + visualAnomalies + "\nÉchantillons de télémétrie : " + activePrinterSamples + "\nTempérature moyenne buse : " + nozzle + "\nTempérature moyenne plateau : " + bed + "\n\nÉvénements par imprimante :\n" + printerSummary + "\n\nLes compteurs reposent sur les changements d’état observés pendant que la surveillance est active. Ils ne constituent pas un historique certifié de toutes les impressions."
    }

    @Synchronized
    fun formatLastPrintReport(prefs: SharedPreferences): String {
        val events = try { JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val printer = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val completed = (0 until events.length()).mapNotNull { events.optJSONObject(it) }
            .firstOrNull { it.optString("printer", "Kobra X") == printer && it.optString("type") == "completed" }
            ?: return "Aucune fin d'impression n'a encore été enregistrée pour $printer. Le rapport sera alimenté à la prochaine transition impression → arrêt observée."
        val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.FRANCE).format(Date(completed.optLong("at")))
        val samples = try { JSONArray(prefs.getString(SAMPLES_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val relevant = (0 until samples.length()).mapNotNull { samples.optJSONObject(it) }
            .filter { it.optString("printer", "Kobra X") == printer && it.optLong("at") <= completed.optLong("at") }.take(20)
        val nozzle = relevant.mapNotNull { if (it.has("nozzle")) it.optDouble("nozzle").takeIf { v -> v.isFinite() } else null }
        val bed = relevant.mapNotNull { if (it.has("bed")) it.optDouble("bed").takeIf { v -> v.isFinite() } else null }
        return buildString {
            append("Rapport d'impression · ").append(printer).append("\n")
            append("Dernière fin détectée : ").append(date).append("\n")
            append("Événement : ").append(completed.optString("detail", "Impression terminée")).append("\n")
            append("Échantillons de température récents : ").append(relevant.size).append("\n")
            append("Buse moyenne : ").append(if (nozzle.isEmpty()) "indisponible" else String.format(Locale.FRANCE, "%.1f °C", nozzle.average())).append("\n")
            append("Plateau moyen : ").append(if (bed.isEmpty()) "indisponible" else String.format(Locale.FRANCE, "%.1f °C", bed.average())).append("\n\n")
            append("Rapport basé sur les événements et mesures locaux. Il ne reconstitue pas les données manquantes ni la consommation exacte du G-code.")
        }
    }

    @Synchronized
    fun formatMonthlyStatistics(prefs: SharedPreferences, months: Int = 12): String {
        val events = try { JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val activePrinter = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val monthFormat = java.text.SimpleDateFormat("yyyy-MM", Locale.ROOT)
        val labelFormat = java.text.SimpleDateFormat("MMMM yyyy", Locale.FRANCE)
        val counts = linkedMapOf<String, IntArray>()
        val now = java.util.Calendar.getInstance()
        val cutoff = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MONTH, -months + 1); set(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        for (i in 0 until events.length()) {
            val item = events.optJSONObject(i) ?: continue
            if (item.optString("printer", "Kobra X") != activePrinter) continue
            val at = item.optLong("at", 0L)
            if (at < cutoff) continue
            val key = monthFormat.format(Date(at))
            val bucket = counts.getOrPut(key) { IntArray(4) }
            when (item.optString("type")) {
                "completed" -> bucket[0]++
                "anomaly", "visual_anomaly" -> bucket[1]++
                "connection" -> bucket[2]++
                "filament" -> bucket[3]++
            }
        }
        if (counts.isEmpty()) return "Aucun événement mensuel disponible pour $activePrinter.\nLes statistiques commencent à être alimentées lorsque l'application observe les événements."
        return counts.entries.sortedByDescending { it.key }.joinToString("\n\n") { (key, values) ->
            val date = try { labelFormat.format(monthFormat.parse(key) ?: Date()) } catch (_: Exception) { key }
            "$date\nImpressions terminées : ${values[0]}\nAnomalies : ${values[1]}\nPerte de connexion : ${values[2]}\nAlertes filament : ${values[3]}"
        } + "\n\nDonnées locales observées par Any Remote ; les événements survenus lorsque la surveillance était désactivée peuvent manquer."
    }

    @Synchronized
    fun exportJson(prefs: SharedPreferences): String {
        val events = try { JSONArray(prefs.getString(EVENTS_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val samples = try { JSONArray(prefs.getString(SAMPLES_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        return JSONObject()
            .put("format", "kxremote-history-v1")
            .put("created_at", System.currentTimeMillis())
            .put("active_printer", prefs.getString("active_printer_profile", "Kobra X"))
            .put("events", events)
            .put("telemetry", samples)
            .toString(2)
    }

    @Synchronized
    fun clear(prefs: SharedPreferences) { prefs.edit().remove(EVENTS_KEY).remove(SAMPLES_KEY).apply() }
}