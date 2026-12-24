package fr.kobrax.remote

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Color
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Local project and accessory registers. Data stays in the app's encrypted preferences.
 * These records are descriptive only: they never issue printer or Home Assistant commands.
 */
object ProjectLibrary {
    private const val PROJECTS_KEY = "anyremote_projects_v1"
    private const val ACCESSORIES_KEY = "anyremote_accessories_v1"

    fun showProjects(activity: Activity, prefs: SharedPreferences) {
        val projects = readArray(prefs, PROJECTS_KEY)
        val rows = (0 until projects.length()).mapNotNull { projects.optJSONObject(it) }
        val labels = rows.map { project ->
            val name = project.optString("name", "Projet sans nom")
            val file = project.optString("file")
            if (file.isBlank()) name else "$name · $file"
        }.toTypedArray()
        val choices = labels.toMutableList().apply { add("＋ Créer un projet") }
        AlertDialog.Builder(activity)
            .setTitle("Projets d'impression 3D · ${rows.size}")
            .setItems(choices.toTypedArray()) { _, which ->
                if (which == rows.size) editProject(activity, prefs, null)
                else showProjectDetails(activity, prefs, rows[which])
            }
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun showProjectDetails(activity: Activity, prefs: SharedPreferences, project: JSONObject) {
        val date = project.optLong("updated_at", project.optLong("created_at"))
        val dateText = if (date > 0L) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.FRANCE).format(Date(date)) else "Non renseignée"
        val details = buildString {
            append(project.optString("name")).append("\n\n")
            val fileName = project.optString("file")
            val extension = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            append("Fichier : ").append(fileName.ifBlank { "Non associé" }).append("\n")
            append("Format : ").append(when (extension) { "3mf" -> "Projet 3MF (conteneur de projet)"; "stl" -> "Maillage STL"; "gcode", "gco" -> "G-code"; else -> "Non identifié" }).append("\n")
            if (extension == "3mf") append("Plateaux / variantes : ").append(project.optString("plate_notes").ifBlank { "À vérifier dans le slicer" }).append("\n")
            append("Imprimante : ").append(project.optString("printer").ifBlank { "Non précisée" }).append("\n")
            append("Filament : ").append(project.optString("filament").ifBlank { "Non précisé" }).append("\n")
            append("Profil slicer : ").append(project.optString("profile").ifBlank { "Non précisé" }).append("\n")
            append("Coût estimé : ").append(project.optString("cost").ifBlank { "Non calculé" }).append("\n")
            append("Dernière modification : ").append(dateText).append("\n\n")
            append(project.optString("notes").ifBlank { "Aucune note." })
        }
        AlertDialog.Builder(activity).setTitle("Fiche projet").setMessage(details)
            .setNeutralButton("Modifier") { _, _ -> editProject(activity, prefs, project) }
            .setNegativeButton("Supprimer") { _, _ ->
                val updated = JSONArray()
                for (i in 0 until readArray(prefs, PROJECTS_KEY).length()) {
                    val item = readArray(prefs, PROJECTS_KEY).optJSONObject(i) ?: continue
                    if (item.optString("id") != project.optString("id")) updated.put(item)
                }
                prefs.edit().putString(PROJECTS_KEY, updated.toString()).apply()
                showProjects(activity, prefs)
            }
            .setPositiveButton("Fermer", null).show()
    }

    private fun editProject(activity: Activity, prefs: SharedPreferences, existing: JSONObject?) {
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 8, 22, 4)
        }
        fun field(hint: String, key: String, multiline: Boolean = false): EditText {
            val edit = EditText(activity).apply {
                this.hint = hint
                setText(existing?.optString(key).orEmpty())
                if (multiline) {
                    minLines = 2
                    maxLines = 4
                    setSingleLine(false)
                } else setSingleLine(true)
            }
            panel.addView(edit)
            return edit
        }
        val name = field("Nom du projet *", "name")
        val file = field("Nom du fichier STL / 3MF / G-code", "file")
        val printer = field("Imprimante prévue", "printer")
        val filament = field("Filament / couleur", "filament")
        val profile = field("Profil OrcaSlicer", "profile")
        val cost = field("Coût estimé (ex. 2,35 €)", "cost")
        val plateNotes = field("Plateaux / variantes du projet 3MF (facultatif)", "plate_notes")
        val notes = field("Notes, réglages ou consignes", "notes", true)
        val scroll = ScrollView(activity).apply { addView(panel) }
        AlertDialog.Builder(activity).setTitle(if (existing == null) "Nouveau projet" else "Modifier le projet")
            .setView(scroll).setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val title = name.text.toString().trim().take(100)
                        if (title.isBlank()) {
                            name.error = "Le nom du projet est obligatoire"
                            return@setOnClickListener
                        }
                        val all = readArray(prefs, PROJECTS_KEY)
                        val updated = JSONArray()
                        for (i in 0 until all.length()) {
                            val item = all.optJSONObject(i) ?: continue
                            if (item.optString("id") != existing?.optString("id")) updated.put(item)
                        }
                        val now = System.currentTimeMillis()
                        val item = JSONObject()
                            .put("id", existing?.optString("id")?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString())
                            .put("name", title)
                            .put("file", file.text.toString().trim().take(180))
                            .put("printer", printer.text.toString().trim().take(100))
                            .put("filament", filament.text.toString().trim().take(100))
                            .put("profile", profile.text.toString().trim().take(100))
                            .put("cost", cost.text.toString().trim().take(40))
                            .put("plate_notes", plateNotes.text.toString().trim().take(240))
                            .put("notes", notes.text.toString().trim().take(2000))
                            .put("created_at", existing?.optLong("created_at")?.takeIf { it > 0L } ?: now)
                            .put("updated_at", now)
                        updated.put(item)
                        if (updated.length() > 200) {
                            name.error = "Limite de 200 projets atteinte"
                            return@setOnClickListener
                        }
                        prefs.edit().putString(PROJECTS_KEY, updated.toString()).apply()
                        dialog.dismiss()
                        showProjects(activity, prefs)
                    }
                }
                dialog.show()
            }
    }

    fun showAccessories(activity: Activity, prefs: SharedPreferences) {
        val activePrinter = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val all = readArray(prefs, ACCESSORIES_KEY)
        val rows = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
            .filter { it.optString("printer") == activePrinter }
        val labels = rows.map { row ->
            val type = row.optString("type").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            row.optString("name") + type
        }.toMutableList()
        labels.add("＋ Ajouter un accessoire")
        AlertDialog.Builder(activity).setTitle("Accessoires · $activePrinter")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == rows.size) editAccessory(activity, prefs, activePrinter, null)
                else showAccessoryDetails(activity, prefs, activePrinter, rows[which])
            }
            .setPositiveButton("Fermer", null).show()
    }

    private fun showAccessoryDetails(activity: Activity, prefs: SharedPreferences, printer: String, item: JSONObject) {
        val text = buildString {
            append("Type : ").append(item.optString("type").ifBlank { "Non précisé" }).append("\n")
            append("Référence / numéro : ").append(item.optString("reference").ifBlank { "Non renseigné" }).append("\n")
            append("Installé le : ").append(item.optString("installed").ifBlank { "Non renseigné" }).append("\n")
            append("Suivi d'usure : ").append(item.optString("wear").ifBlank { "Non renseigné" }).append("\n\n")
            append(item.optString("notes").ifBlank { "Aucune note." })
        }
        AlertDialog.Builder(activity).setTitle(item.optString("name")).setMessage(text)
            .setNeutralButton("Modifier") { _, _ -> editAccessory(activity, prefs, printer, item) }
            .setNegativeButton("Supprimer") { _, _ ->
                val all = readArray(prefs, ACCESSORIES_KEY)
                val updated = JSONArray()
                for (i in 0 until all.length()) {
                    val row = all.optJSONObject(i) ?: continue
                    if (row.optString("id") != item.optString("id")) updated.put(row)
                }
                prefs.edit().putString(ACCESSORIES_KEY, updated.toString()).apply()
                showAccessories(activity, prefs)
            }
            .setPositiveButton("Fermer", null).show()
    }

    private fun editAccessory(activity: Activity, prefs: SharedPreferences, printer: String, existing: JSONObject?) {
        val panel = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 4) }
        fun field(hint: String, key: String, multiline: Boolean = false): EditText {
            val edit = EditText(activity).apply {
                this.hint = hint
                setText(existing?.optString(key).orEmpty())
                if (multiline) { minLines = 2; maxLines = 4; setSingleLine(false) } else setSingleLine(true)
            }
            panel.addView(edit)
            return edit
        }
        val name = field("Nom de l'accessoire *", "name")
        val type = field("Type (ACE, caméra, buse, plateau…)", "type")
        val reference = field("Référence / numéro de série", "reference")
        val installed = field("Date d'installation", "installed")
        val wear = field("État / compteur d'usure / prochaine vérification", "wear")
        val notes = field("Notes", "notes", true)
        val scroll = ScrollView(activity).apply { addView(panel) }
        val dialog = AlertDialog.Builder(activity).setTitle(if (existing == null) "Ajouter un accessoire" else "Modifier l'accessoire")
            .setView(scroll).setNegativeButton("Annuler", null).setPositiveButton("Enregistrer", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = name.text.toString().trim().take(100)
                if (title.isBlank()) { name.error = "Nom obligatoire"; return@setOnClickListener }
                val all = readArray(prefs, ACCESSORIES_KEY)
                val updated = JSONArray()
                for (i in 0 until all.length()) {
                    val row = all.optJSONObject(i) ?: continue
                    if (row.optString("id") != existing?.optString("id")) updated.put(row)
                }
                updated.put(JSONObject()
                    .put("id", existing?.optString("id")?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString())
                    .put("printer", printer)
                    .put("name", title)
                    .put("type", type.text.toString().trim().take(80))
                    .put("reference", reference.text.toString().trim().take(120))
                    .put("installed", installed.text.toString().trim().take(40))
                    .put("wear", wear.text.toString().trim().take(200))
                    .put("notes", notes.text.toString().trim().take(1500)))
                prefs.edit().putString(ACCESSORIES_KEY, updated.toString()).apply()
                dialog.dismiss()
                showAccessories(activity, prefs)
            }
        }
        dialog.show()
    }

    fun showTroubleshooter(activity: Activity, prefs: SharedPreferences) {
        val printer = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val issues = arrayOf(
            "Home Assistant inaccessible / Tailscale",
            "Imprimante indisponible dans Home Assistant",
            "ACE ou bobine non détectée",
            "Caméra inaccessible",
            "Tranchage ou téléchargement G-code en échec",
            "Problème de mise à jour Android"
        )
        AlertDialog.Builder(activity).setTitle("Assistant de dépannage · $printer")
            .setItems(issues) { _, which ->
                val guidance = when (which) {
                    0 -> "1. Active Tailscale sur le téléphone.\n2. Vérifie que le statut Tailscale indique une connexion.\n3. Vérifie l'adresse Home Assistant enregistrée et le port configuré.\n4. Ouvre Home Assistant dans le navigateur du téléphone.\n5. Si le navigateur échoue aussi, vérifie le Raspberry Pi et le réseau.\n\nNe partage jamais ton jeton Home Assistant."
                    1 -> "1. Vérifie que l'imprimante est allumée.\n2. Vérifie son Wi-Fi / Ethernet et son adresse réseau.\n3. Actualise l'intégration Anycubic dans Home Assistant.\n4. Vérifie que les entités ne sont pas simplement restaurées après extinction.\n5. Ne lance aucune commande si le modèle ou le profil actif est incorrect."
                    2 -> "1. Vérifie que l'ACE est alimenté et relié à l'imprimante.\n2. Vérifie la bobine et le filament dans l'emplacement.\n3. Actualise les entités sensor.multi_color_unit_slot_1 à _4.\n4. Une entité unavailable ne doit pas provoquer une déduction ou une modification de stock.\n5. Vérifie les poids input_number associés dans Home Assistant."
                    3 -> "1. Vérifie l'entité caméra configurée.\n2. Ouvre l'image dans Home Assistant.\n3. Vérifie les droits et l'accès réseau depuis le téléphone.\n4. Une erreur caméra ne doit pas interrompre la surveillance de l'imprimante."
                    4 -> "1. Vérifie que le module Kobra Slicer est démarré dans Home Assistant.\n2. Vérifie l'URL privée du service et le port 8098.\n3. Vérifie le jeton API sans le partager.\n4. Consulte l'état des profils OrcaSlicer.\n5. Réessaie avec un fichier STL simple."
                    else -> "1. Vérifie que la version Android publiée est supérieure à celle installée.\n2. Télécharge uniquement l'APK depuis les Releases GitHub officielles.\n3. Laisse la vérification SHA-256 se terminer.\n4. Autorise temporairement l'installation depuis la source utilisée si Android le demande.\n5. Une mise à jour doit être signée avec le même certificat que l'application déjà installée."
                }
                AlertDialog.Builder(activity).setTitle(issues[which]).setMessage(guidance)
                    .setPositiveButton("Fermer", null).show()
            }.setNegativeButton("Fermer", null).show()
    }

    private fun readArray(prefs: SharedPreferences, key: String): JSONArray =
        try { JSONArray(prefs.getString(key, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
}
