package fr.kobrax.remote

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Color
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Planning and diagnostics tools. Missing manufacturer specifications are never guessed. */
object AdvancedPrinterTools {
    private const val SPECS_PREFIX = "printer_specs_v1_"
    private const val COST_KEY = "print_cost_estimates_v1"
    private const val COMPARISON_KEY = "print_time_comparisons_v1"

    fun show(activity: Activity, prefs: SharedPreferences, model: AnycubicPrinterModel?, profile: JSONObject?,
             discoverEntities: () -> Unit, showReports: () -> Unit, showUpdateHistory: () -> Unit,
             discoverLanDevices: () -> Unit) {
        val actions = arrayOf("Fiche technique personnalisée du modèle", "Vérifier la compatibilité du profil",
            "Détecter les entités Home Assistant", "Calculer le coût d'une impression",
            "Comparer temps estimé et temps réel", "Rapports et dernières impressions",
            "Historique des versions de l'application", "Historique des transformations 3D", "Historique des coûts",
            "Historique des comparaisons de durée", "Détecter les appareils Anycubic sur le réseau local", "Comparer les fiches techniques des imprimantes"
        AlertDialog.Builder(activity).setTitle("Outils avancés · " + (profile?.optString("name").orEmpty().ifBlank { "Imprimante" }))
            .setItems(actions) { _, index ->
                when (index) {
                    0 -> showTechnicalSheet(activity, prefs, model, profile)
                    1 -> showCompatibility(activity, prefs, model, profile)
                    2 -> discoverEntities()
                    3 -> showCostCalculator(activity, prefs)
                    4 -> showTimeComparison(activity, prefs)
                    5 -> showReports()
                    6 -> showUpdateHistory()
                    7 -> showTransformHistory(activity)
                    8 -> showCostHistory(activity, prefs)
                    9 -> showTimeComparisonHistory(activity, prefs)
                    10 -> discoverLanDevices()
                    11 -> compareTechnicalSheets(activity, prefs)
                }
            }.setNegativeButton("Fermer", null).show()
    }

    private fun profileKey(profile: JSONObject?, model: AnycubicPrinterModel?): String {
        val raw = profile?.optString("name").orEmpty().ifBlank { model?.id ?: "default" }
        return raw.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_-]"), "_").take(48)
    }

    private fun showTechnicalSheet(activity: Activity, prefs: SharedPreferences, model: AnycubicPrinterModel?, profile: JSONObject?) {
        val resolvedModel = model ?: AnycubicPrinterCatalog.infer(profile?.optString("name").orEmpty().ifBlank { profile?.optString("model_name").orEmpty() })
        val key = SPECS_PREFIX + profileKey(profile, resolvedModel)
        val saved = try { JSONObject(prefs.getString(key, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val defaults = AnycubicTechnicalSpecs.forModel(resolvedModel?.id)
        val isResin = resolvedModel?.technology == "resin"
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 8) }
        fun field(label: String, name: String, hint: String = "", defaultValue: String = ""): EditText {
            val value = saved.optString(name).ifBlank { defaultValue }
            val edit = EditText(activity).apply { this.hint = hint.ifBlank { label }; setSingleLine(true); setText(value); textSize = 14f }
            panel.addView(TextView(activity).apply { text = label; textSize = 12f; setTextColor(Color.GRAY) })
            panel.addView(edit)
            return edit
        }
        val x = field("Volume X (mm)", "volume_x", "Non renseigné", defaults?.x.orEmpty())
        val y = field("Volume Y (mm)", "volume_y", "Non renseigné", defaults?.y.orEmpty())
        val z = field("Volume Z (mm)", "volume_z", "Non renseigné", defaults?.z.orEmpty())
        val nozzle = field(if (isResin) "Technologie / écran LCD" else "Diamètre de buse (mm)", if (isResin) "nozzle" else "nozzle",
            if (isResin) "Non renseigné" else "Ex. 0,4", if (isResin) "MSLA / LCD monochrome" else defaults?.nozzle.orEmpty())
        val materials = field(if (isResin) "Résines compatibles" else "Matériaux compatibles confirmés", "materials",
            "À confirmer dans la documentation", defaults?.materials.orEmpty())
        val nozzleTemp = field(if (isResin) "Résolution XY" else "Température maximale buse (°C)", "nozzle_temp", "Non renseigné", defaults?.nozzleTemp.orEmpty().ifBlank { defaults?.resolution.orEmpty() })
        val bedTemp = field(if (isResin) "Hauteur de couche (mm)" else "Température maximale plateau (°C)", "bed_temp", "Non renseigné", defaults?.bedTemp.orEmpty().ifBlank { defaults?.layerHeight.orEmpty() })
        val speed = field(if (isResin) "Vitesse maximale (mm/h)" else "Vitesse maximale (mm/s)", "speed", "Non renseigné", defaults?.speed.orEmpty())
        val firmware = field("Version firmware", "firmware", "Facultatif")
        val accessories = field("Accessoires / options", "accessories", "ACE, caméra, etc.")
        val notes = field("Source constructeur et notes", "notes", "URL constructeur ou remarques", defaults?.source.orEmpty())
        val scroll = ScrollView(activity).apply { addView(panel) }
        val title = resolvedModel?.name ?: profile?.optString("model_name", "Modèle personnalisé") ?: "Modèle personnalisé"
        val dialog = AlertDialog.Builder(activity).setTitle("Fiche technique · " + title)
            .setMessage(if (defaults != null) "Préremplie avec les données publiées par Anycubic. Vérifie la variante exacte ; les champs restent modifiables. Les données non publiées restent vides."
                else "Aucune fiche constructeur fiable trouvée pour ce modèle. Les champs restent à compléter sans supposer de caractéristiques.")
            .setView(scroll).setNegativeButton("Annuler", null).setPositiveButton("Enregistrer", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val updated = JSONObject().put("model", title)
                    .put("technology", resolvedModel?.technology ?: profile?.optString("printer_type", "fdm"))
                    .put("volume_x", x.text.toString().trim().take(20)).put("volume_y", y.text.toString().trim().take(20))
                    .put("volume_z", z.text.toString().trim().take(20)).put("nozzle", nozzle.text.toString().trim().take(80))
                    .put("materials", materials.text.toString().trim().take(240))
                    .put("nozzle_temp", nozzleTemp.text.toString().trim().take(80))
                    .put("bed_temp", bedTemp.text.toString().trim().take(80))
                    .put("speed", speed.text.toString().trim().take(80))
                    .put("firmware", firmware.text.toString().trim().take(80))
                    .put("accessories", accessories.text.toString().trim().take(240)).put("notes", notes.text.toString().trim().take(500))
                    .put("updated_at", System.currentTimeMillis())
                prefs.edit().putString(key, updated.toString()).apply()
                dialog.dismiss()
                AlertDialog.Builder(activity).setTitle("Fiche enregistrée")
                    .setMessage("La fiche technique personnalisée de " + title + " est enregistrée localement pour ce profil.")
                    .setPositiveButton("OK", null).show()
            }
        }
        dialog.show()
    }

    private fun compareTechnicalSheets(activity: Activity, prefs: SharedPreferences) {
        val profiles = try { JSONArray(prefs.getString("printer_profiles", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val rows = (0 until profiles.length()).mapNotNull { profiles.optJSONObject(it) }
        if (rows.size < 2) {
            AlertDialog.Builder(activity).setTitle("Comparer les fiches techniques")
                .setMessage("Enregistre au moins deux profils d'imprimante pour les comparer.")
                .setPositiveButton("Fermer", null).show()
            return
        }
        fun keyFor(name: String, model: AnycubicPrinterModel?) =
            SPECS_PREFIX + profileKey(JSONObject().put("name", name), model)
        val report = rows.joinToString("\\n\\n") { profile ->
            val name = profile.optString("name").ifBlank { "Imprimante" }
            val model = AnycubicPrinterCatalog.find(profile.optString("model_id")) ?: AnycubicPrinterCatalog.infer(
                profile.optString("model_name").ifBlank { name }
            )
            val saved = try { JSONObject(prefs.getString(keyFor(name, model), "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
            val defaults = AnycubicTechnicalSpecs.forModel(model?.id)
            fun value(key: String, fallback: String = "") = saved.optString(key).ifBlank { fallback }.ifBlank { "Non renseigné" }
            buildString {
                append(name).append(" · ").append(model?.name ?: profile.optString("model_name", "Modèle personnalisé")).append("\\n")
                append("Technologie : ").append(if ((model?.technology ?: profile.optString("printer_type")) == "resin") "Résine" else "FDM").append("\\n")
                append("Volume : ").append(value("volume_x", defaults?.x.orEmpty())).append(" × ")
                    .append(value("volume_y", defaults?.y.orEmpty())).append(" × ")
                    .append(value("volume_z", defaults?.z.orEmpty())).append(" mm\\n")
                append(if (model?.technology == "resin") "Résolution XY / couche : " else "Buse : ")
                    .append(value("nozzle", defaults?.nozzle.orEmpty())).append("\\n")
                append("Matériaux : ").append(value("materials", defaults?.materials.orEmpty())).append("\\n")
                append("Vitesse : ").append(value("speed", defaults?.speed.orEmpty()))
            }
        }
        AlertDialog.Builder(activity).setTitle("Comparaison des imprimantes")
            .setMessage(report + "\\n\\nLes données personnalisées sont prioritaires ; les caractéristiques constructeur absentes restent indiquées comme non renseignées.")
            .setPositiveButton("Fermer", null).show()
    }

    private fun showCompatibility(activity: Activity, prefs: SharedPreferences, model: AnycubicPrinterModel?, profile: JSONObject?) {
        val name = profile?.optString("name").orEmpty().ifBlank { model?.name ?: "Imprimante personnalisée" }
        val technology = model?.technology ?: profile?.optString("printer_type", "fdm").orEmpty()
        val entities = profile?.optJSONObject("entities") ?: JSONObject()
        val missing = listOf("status", "progress").filter { entities.optString(it).isBlank() }
        val haHost = profile?.optString("ha_host").orEmpty().ifBlank { prefs.getString("host", "").orEmpty() }
        val slicerHost = profile?.optString("slicer_url").orEmpty().ifBlank { prefs.getString("slicer_url", "").orEmpty() }
        val specsKey = SPECS_PREFIX + profileKey(profile, model)
        val specs = try { JSONObject(prefs.getString(specsKey, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val result = buildString {
            append("Profil : ").append(name).append("\n")
            append("Technologie : ").append(if (technology == "resin") "Résine (MSLA)" else "Filament (FDM)").append("\n\n")
            append("Home Assistant : ").append(if (haHost.isNotBlank()) "adresse configurée" else "adresse absente").append("\n")
            append("Entité état : ").append(entities.optString("status").ifBlank { "À configurer" }).append("\n")
            append("Entité progression : ").append(entities.optString("progress").ifBlank { "À configurer" }).append("\n")
            append("Slicer : ").append(if (slicerHost.isNotBlank()) "adresse configurée" else "non configuré").append("\n")
            append("Fiche technique : ").append(if (specs.optString("volume_x").isNotBlank() && specs.optString("volume_y").isNotBlank() && specs.optString("volume_z").isNotBlank()) "volume renseigné" else "incomplète").append("\n\n")
            if (technology == "resin") append("Compatibilité slicer FDM : non présumée. Le flux OrcaSlicer de l'application est conçu pour les profils FDM.")
            else append("Vérifie que les profils OrcaSlicer correspondent exactement au modèle et à sa buse. Une URL de slicer ne prouve pas la compatibilité du firmware.")
            if (missing.isNotEmpty()) append("\n\nEntités à configurer : ").append(missing.joinToString(", "))
            append("\n\nCe diagnostic vérifie les paramètres connus ; il ne valide pas à distance le firmware ni les capacités non documentées.")
        }
        AlertDialog.Builder(activity).setTitle("Compatibilité · " + name).setMessage(result).setPositiveButton("Fermer", null).show()
    }

    private fun showCostCalculator(activity: Activity, prefs: SharedPreferences) {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 4) }
        fun input(hint: String, value: String): EditText = EditText(activity).apply {
            this.hint = hint; setSingleLine(true); setText(value)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            panel.addView(this)
        }
        val grams = input("Filament consommé (g)", prefs.getString("last_cost_grams", "").orEmpty())
        val price = input("Prix bobine (€/kg)", prefs.getString("last_cost_eur_kg", "").orEmpty())
        val kwh = input("Électricité consommée (kWh)", prefs.getString("last_cost_kwh", "").orEmpty())
        val energyPrice = input("Prix électricité (€/kWh)", prefs.getString("last_cost_eur_kwh", "").orEmpty())
        val hours = input("Durée réelle (heures, facultatif)", "")
        AlertDialog.Builder(activity).setTitle("Calcul du coût estimé")
            .setMessage("Estimation selon les valeurs saisies, hors pièces, amortissement et main-d'œuvre.")
            .setView(panel).setNegativeButton("Annuler", null).setPositiveButton("Calculer") { _, _ ->
                fun number(edit: EditText) = edit.text.toString().trim().replace(',', '.').toDoubleOrNull()
                val g = number(grams); val p = number(price); val e = number(kwh) ?: 0.0; val ep = number(energyPrice) ?: 0.0
                if (g == null || p == null || g < 0 || p < 0 || e < 0 || ep < 0) {
                    AlertDialog.Builder(activity).setMessage("Renseigne au minimum les grammes et le prix au kilo avec des valeurs positives.").setPositiveButton("OK", null).show()
                    return@setPositiveButton
                }
                val filamentCost = g / 1000.0 * p
                val energyCost = e * ep
                val total = filamentCost + energyCost
                val row = JSONObject().put("at", System.currentTimeMillis()).put("printer", prefs.getString("active_printer_profile", ""))
                    .put("grams", g).put("eur_kg", p).put("kwh", e).put("eur_kwh", ep)
                    .put("filament_cost", filamentCost).put("energy_cost", energyCost).put("total", total)
                    .put("hours", number(hours) ?: JSONObject.NULL)
                val history = try { JSONArray(prefs.getString(COST_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
                val updated = JSONArray().put(row)
                for (i in 0 until minOf(history.length(), 99)) history.optJSONObject(i)?.let { updated.put(it) }
                prefs.edit().putString(COST_KEY, updated.toString()).putString("last_cost_grams", g.toString())
                    .putString("last_cost_eur_kg", p.toString()).putString("last_cost_kwh", e.toString())
                    .putString("last_cost_eur_kwh", ep.toString()).apply()
                AlertDialog.Builder(activity).setTitle("Coût estimé")
                    .setMessage(String.format(Locale.FRANCE, "Filament : %.2f €\nÉlectricité : %.2f €\n\nTotal estimé : %.2f €", filamentCost, energyCost, total))
                    .setPositiveButton("OK", null).show()
            }.show()
    }

    private fun showTransformHistory(activity: Activity) {
        val store = activity.getSharedPreferences("anyremote_model_transform_history", Activity.MODE_PRIVATE)
        val rows = try { JSONArray(store.getString("items", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        if (rows.length() == 0) {
            AlertDialog.Builder(activity).setTitle("Historique des transformations")
                .setMessage("Aucune transformation exportée. Les transformations seront enregistrées lorsque tu prépareras un modèle pour le tranchage.")
                .setPositiveButton("Fermer", null).show()
            return
        }
        val dates = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.FRANCE)
        val labels = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.map { row ->
            val size = row.optJSONArray("dimensions_mm")
            val dimensions = if (size != null && size.length() >= 3) String.format(Locale.FRANCE, "%.1f × %.1f × %.1f mm", size.optDouble(0), size.optDouble(1), size.optDouble(2)) else "dimensions inconnues"
            dates.format(Date(row.optLong("at"))) + " · " + row.optString("file") + "\n" + dimensions
        }
        AlertDialog.Builder(activity).setTitle("Transformations 3D · " + rows.length())
            .setItems(labels.toTypedArray()) { _, index ->
                val row = rows.optJSONObject(index) ?: return@setItems
                fun vector(key: String): String {
                    val values = row.optJSONArray(key) ?: return "—"
                    return (0 until values.length()).joinToString(" / ") { String.format(Locale.FRANCE, "%.2f", values.optDouble(it)) }
                }
                val detail = "Fichier : " + row.optString("file") +
                    "\nÉchelle X/Y/Z : " + vector("scale") +
                    "\nRotation X/Y/Z : " + vector("rotation") +
                    "\nPosition X/Y/Z : " + vector("position") +
                    "\nMiroir X/Y/Z : " + vector("mirror") +
                    "\nExemplaires : " + row.optInt("copies", 1) +
                    "\nDécoupe : " + if (row.optBoolean("cut")) "oui" else "non" +
                    "\nOpération texte : " + row.optString("text_operation").ifBlank { "aucune" }
                AlertDialog.Builder(activity).setTitle("Transformation enregistrée").setMessage(detail).setPositiveButton("Fermer", null).show()
            }.setPositiveButton("Fermer", null).show()
    }

    private fun showCostHistory(activity: Activity, prefs: SharedPreferences) {
        val rows = try { JSONArray(prefs.getString(COST_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val active = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val filtered = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter { it.optString("printer") == active }
        if (filtered.isEmpty()) {
            AlertDialog.Builder(activity).setTitle("Historique des coûts")
                .setMessage("Aucun calcul de coût enregistré pour cette imprimante.")
                .setPositiveButton("Fermer", null).show()
            return
        }
        val labels = filtered.map { row ->
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.FRANCE).format(Date(row.optLong("at"))) +
                " · " + String.format(Locale.FRANCE, "%.2f €", row.optDouble("total"))
        }
        AlertDialog.Builder(activity).setTitle("Coûts estimés · " + active)
            .setItems(labels.toTypedArray()) { _, index ->
                val row = filtered[index]
                val detail = String.format(Locale.FRANCE,
                    "Filament : %.1f g · %.2f €\nÉlectricité : %.3f kWh · %.2f €\n\nTotal estimé : %.2f €",
                    row.optDouble("grams"), row.optDouble("filament_cost"), row.optDouble("kwh"),
                    row.optDouble("energy_cost"), row.optDouble("total"))
                AlertDialog.Builder(activity).setTitle(labels[index]).setMessage(detail).setPositiveButton("Fermer", null).show()
            }.setPositiveButton("Fermer", null).show()
    }

    private fun showTimeComparisonHistory(activity: Activity, prefs: SharedPreferences) {
        val rows = try { JSONArray(prefs.getString(COMPARISON_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val active = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val filtered = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter { it.optString("printer") == active }
        if (filtered.isEmpty()) {
            AlertDialog.Builder(activity).setTitle("Comparaisons des durées")
                .setMessage("Aucune comparaison enregistrée pour cette imprimante.")
                .setPositiveButton("Fermer", null).show()
            return
        }
        val labels = filtered.map { row ->
            val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.FRANCE).format(Date(row.optLong("at")))
            date + " · " + String.format(Locale.FRANCE, "%+.2f h", row.optDouble("delta_hours"))
        }
        AlertDialog.Builder(activity).setTitle("Estimé / réel · " + active)
            .setItems(labels.toTypedArray()) { _, index ->
                val row = filtered[index]
                val estimate = row.optDouble("estimated_hours")
                val actual = row.optDouble("actual_hours")
                val delta = row.optDouble("delta_hours")
                val percent = if (estimate > 0) delta / estimate * 100.0 else 0.0
                val detail = String.format(Locale.FRANCE,
                    "Estimé : %.2f h\nRéel : %.2f h\nÉcart : %+.2f h (%+.1f %%)",
                    estimate, actual, delta, percent)
                AlertDialog.Builder(activity).setTitle(labels[index]).setMessage(detail).setPositiveButton("Fermer", null).show()
            }.setPositiveButton("Fermer", null).show()
    }

    private fun showTimeComparison(activity: Activity, prefs: SharedPreferences) {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 4) }
        fun input(hint: String) = EditText(activity).apply {
            this.hint = hint; setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            panel.addView(this)
        }
        val estimated = input("Temps estimé (heures)")
        val actual = input("Temps réel (heures)")
        AlertDialog.Builder(activity).setTitle("Comparer estimation et réalité")
            .setMessage("Saisis les durées du slicer et réellement observées. Les comparaisons sont conservées localement.")
            .setView(panel).setNegativeButton("Annuler", null).setPositiveButton("Enregistrer") { _, _ ->
                fun number(edit: EditText) = edit.text.toString().trim().replace(',', '.').toDoubleOrNull()
                val e = number(estimated); val a = number(actual)
                if (e == null || a == null || e <= 0 || a <= 0) {
                    AlertDialog.Builder(activity).setMessage("Les deux durées doivent être supérieures à zéro.").setPositiveButton("OK", null).show()
                    return@setPositiveButton
                }
                val row = JSONObject().put("at", System.currentTimeMillis()).put("printer", prefs.getString("active_printer_profile", ""))
                    .put("estimated_hours", e).put("actual_hours", a).put("delta_hours", a - e)
                val old = try { JSONArray(prefs.getString(COMPARISON_KEY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
                val updated = JSONArray().put(row)
                for (i in 0 until minOf(old.length(), 99)) old.optJSONObject(i)?.let { updated.put(it) }
                prefs.edit().putString(COMPARISON_KEY, updated.toString()).apply()
                val delta = a - e
                val pct = delta / e * 100.0
                AlertDialog.Builder(activity).setTitle("Comparaison enregistrée")
                    .setMessage(String.format(Locale.FRANCE, "Écart : %+.2f h (%+.1f %%).\n\nUne valeur positive signifie que l'impression a duré plus longtemps que prévu.", delta, pct))
                    .setPositiveButton("OK", null).show()
            }.show()
    }
}
