
package fr.kobrax.remote

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.widget.*
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    // Le tranchage peut durer plusieurs minutes sur le Raspberry Pi.
    private val slicerHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.MINUTES)
        .readTimeout(35, TimeUnit.MINUTES)
        .callTimeout(40, TimeUnit.MINUTES)
        .build()

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var root: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var hostInput: EditText
    private lateinit var tokenInput: EditText
    private lateinit var feedback: TextView
    private lateinit var printerLanText: TextView
    private var pendingGcodeFile: File? = null

    private var host = "http://100.119.86.121:80"

    private val ids = linkedMapOf(
        "État" to "sensor.anycubic_kobra_x_status",
        "Progression" to "sensor.anycubic_kobra_x_progress",
        "Buse" to "sensor.anycubic_kobra_x_nozzle_temperature",
        "Plateau" to "sensor.anycubic_kobra_x_bed_temperature",
        "Temps restant" to "sensor.anycubic_kobra_x_time_remaining",
        "Fichier" to "sensor.anycubic_kobra_x_file_name"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val master = MasterKey.Builder(this)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        prefs = EncryptedSharedPreferences.create(
            this,
            "kobra_secure",
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

        host = prefs.getString("host", host) ?: host

        buildUi()
        refresh()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(15, 18, 24))
            setPadding(18, 18, 18, 24)
        }

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        root.addView(label("KOBRA X REMOTE", 25f, Color.WHITE, true))
        root.addView(
            label(
                "Contrôle local via Home Assistant + Tailscale",
                13f,
                Color.LTGRAY
            )
        )
        root.addView(gap(14))

        hostInput = edit(host, "Adresse Home Assistant")
        root.addView(hostInput)

        tokenInput = edit("", "Jeton HA (saisi ici, jamais partagé)").apply {
            inputType = textPasswordType()
        }

        tokenInput.setText(prefs.getString("token", ""))
        root.addView(tokenInput)

        row {
            addView(action("Enregistrer", false) {
                saveConfig()
            }, weight())

            addView(action("Tester / actualiser", true) {
                saveConfig()
                refresh()
            }, weight())
        }

        feedback = label("Prêt", 13f, Color.LTGRAY)
        root.addView(feedback)
        root.addView(gap(12))

        root.addView(label("SURVEILLANCE", 15f, Color.CYAN, true))

        statusText = label("Connexion en attente…", 15f, Color.WHITE)
        root.addView(statusText)

        progress = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            progress = 0
        }

        root.addView(progress)
        root.addView(gap(12))

        root.addView(label("SURVEILLANCE LAN DIRECTE — LECTURE SEULE", 15f, Color.CYAN, true))
        printerLanText = label(
            "Non interrogée. Le statut direct sera disponible lors du test final, imprimante allumée.",
            14f,
            Color.WHITE
        )
        root.addView(printerLanText)
        root.addView(action("Actualiser le statut LAN (lecture seule)", false) {
            refreshPrinterStatus()
        })
        root.addView(label(
            "Cette lecture utilise le certificat Anycubic installé sur le Raspberry Pi. Elle ne lance aucune impression, chauffe ni aucun déplacement. Ne pas lancer avant le test final.",
            12f,
            Color.LTGRAY
        ))
        root.addView(gap(14))

        root.addView(label("COMMANDES", 15f, Color.CYAN, true))

        row {
            addView(action("⏸ Pause", false) {
                press("button.anycubic_kobra_x_pause")
            }, weight())

            addView(action("▶ Reprendre", false) {
                press("button.anycubic_kobra_x_resume")
            }, weight())

            addView(action("■ Arrêter", false) {
                confirmStop()
            }, weight())
        }

        row {
            addView(action("Caméra", false) {
                cameraSnapshot()
            }, weight())

            addView(action("Lumière caméra", false) {
                toggleLight(
                    "light.salle_a_manger_anycubic_kobra_x_camera_light"
                )
            }, weight())

            addView(action("Lumière enceinte", false) {
                toggleLight(
                    "light.salle_a_manger_anycubic_kobra_x_chamber_light"
                )
            }, weight())
        }

        root.addView(gap(12))
        root.addView(label("IMPRESSION", 15f, Color.CYAN, true))

        root.addView(
            action(
                "Envoi direct d’un G-code — indisponible",
                false
            ) {
                message("L’envoi direct à la Kobra X n’est pas encore activé. Aucun transfert ni démarrage n’a été effectué.")
            }
        )

        root.addView(
            label(
                "L’envoi direct à l’imprimante n’est pas disponible. Le G-code est généré sur le Raspberry Pi et enregistré sur le téléphone.",
                12f,
                Color.LTGRAY
            )
        )

        root.addView(gap(8))
        root.addView(action("✂ Trancher un STL / 3MF sur le Raspberry Pi", true) {
            showSlicerSettings()
        })
        root.addView(label("Le modèle est tranché sur le Pi 5 avec OrcaSlicer. Le G-code peut ensuite être enregistré sur le téléphone.", 12f, Color.LTGRAY))
        root.addView(action("Historique des tranchages", false) {
            showSliceHistory()
        })

        root.addView(gap(12))
        root.addView(
            label(
                "RÉGLAGES PENDANT L’IMPRESSION",
                15f,
                Color.CYAN,
                true
            )
        )

        row {
            addView(action("Vitesse silencieuse", false) {
                selectSpeed("silent")
            }, weight())

            addView(action("Standard", false) {
                selectSpeed("standard")
            }, weight())

            addView(action("Sport", false) {
                selectSpeed("sport")
            }, weight())
        }

        addNumberControl(
            "Température buse",
            "number.anycubic_kobra_x_nozzle_target_temperature",
            0,
            300
        )

        addNumberControl(
            "Température plateau",
            "number.anycubic_kobra_x_bed_target_temperature",
            0,
            120
        )

        addNumberControl(
            "Ventilateur pièce (%)",
            "number.anycubic_kobra_x_part_cooling_fan",
            0,
            100
        )

        addNumberControl(
            "Ventilateur auxiliaire (%)",
            "number.anycubic_kobra_x_auxiliary_fan",
            0,
            100
        )

        root.addView(action("Actualiser les données", false) {
            refresh()
        })
    }

    private fun addNumberControl(
        title: String,
        entity: String,
        min: Int,
        max: Int
    ) {
        root.addView(label(title, 13f, Color.WHITE, true))

        val input = EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "$min à $max"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }

        root.addView(input)

        root.addView(action("Appliquer", false) {
            val value = input.text.toString().toFloatOrNull()

            if (value == null || value < min || value > max) {
                message("Valeur invalide ($min–$max)")
            } else {
                callService(
                    "number",
                    "set_value",
                    JSONObject()
                        .put("entity_id", entity)
                        .put("value", value)
                )
            }
        })
    }

    private fun saveConfig() {
        host = hostInput.text.toString().trim().trimEnd('/')

        val token = tokenInput.text.toString().trim()

        if (!host.startsWith("http://") &&
            !host.startsWith("https://")
        ) {
            message("Adresse invalide : indique http:// ou https://")
            return
        }

        if (token.isBlank()) {
            message("Saisis ton jeton Home Assistant.")
            return
        }

        prefs.edit()
            .putString("host", host)
            .putString("token", token)
            .apply()

        tokenInput.setText(token)

        message("Configuration enregistrée de manière chiffrée sur le téléphone.")
    }

    private fun request(
        path: String,
        method: String = "GET",
        body: RequestBody? = null,
        contentType: String? = null
    ): Request {
        val token = prefs.getString("token", "") ?: ""

        val builder = Request.Builder()
            .url(host + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")

        if (contentType != null) {
            builder.header("Content-Type", contentType)
        }

        builder.method(method, body)

        return builder.build()
    }

    private fun refresh() {
        if (!::statusText.isInitialized) return

        statusText.text = "Récupération des données…"

        thread {
            try {
                val result = linkedMapOf<String, String>()

                for ((name, entity) in ids) {
                    val response = http.newCall(
                        request("/api/states/$entity")
                    ).execute()

                    val raw = response.body?.string().orEmpty()

                    if (!response.isSuccessful) {
                        throw IOException("HA ${response.code} : $raw")
                    }

                    result[name] = JSONObject(raw).optString("state", "—")
                }

                runOnUiThread {
                    val percentage =
                        result["Progression"]?.toFloatOrNull()?.toInt() ?: 0

                    progress.progress = percentage.coerceIn(0, 100)

                    statusText.text = result.entries.joinToString("\n") {
                        "${it.key} : ${it.value}"
                    }

                    message("Données mises à jour.")
                }

            } catch (e: Exception) {
                runOnUiThread {
                    message("Connexion impossible : ${e.message}")
                }
            }
        }
    }

    /**
     * Interroge uniquement l'API de télémétrie LAN du slicer.
     * Aucun endpoint de commande ou d'impression n'est appelé ici.
     */
    private fun refreshPrinterStatus() {
        if (!::printerLanText.isInitialized) return

        val base = (prefs.getString("slicer_url", "http://100.119.86.121:8098") ?: "").trimEnd('/')
        val apiToken = prefs.getString("slicer_token", "") ?: ""
        if (base.isBlank() || apiToken.isBlank()) {
            printerLanText.text = "Configure d'abord l'adresse et le jeton API dans « Trancher un STL / 3MF »."
            return
        }
        if (!isAllowedSlicerUrl(base)) {
            printerLanText.text = "URL refusée : réseau privé ou Tailscale requis sur le port 8098."
            return
        }

        printerLanText.text = "Interrogation du statut LAN… (lecture seule)"
        thread {
            try {
                val monitorRequest = Request.Builder()
                    .url("$base/api/printer/status")
                    .header("Authorization", "Bearer $apiToken")
                    .header("Accept", "application/json")
                    .get()
                    .build()

                val response = slicerHttp.newCall(monitorRequest).execute()
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = try {
                        JSONObject(raw).optString("detail", "Réponse API invalide.")
                    } catch (_: Exception) {
                        "Réponse API invalide."
                    }
                    throw IOException("API ${response.code} : $detail")
                }

                val data = JSONObject(raw)
                val connected = data.optBoolean("connected", false)
                val progressValue = data.opt("progress")?.toString()?.takeIf {
                    it != "null" && it.isNotBlank()
                } ?: "—"
                val nozzle = data.opt("nozzle_temp")?.toString()?.takeIf { it != "null" } ?: "—"
                val nozzleTarget = data.opt("nozzle_target")?.toString()?.takeIf { it != "null" } ?: "—"
                val bed = data.opt("bed_temp")?.toString()?.takeIf { it != "null" } ?: "—"
                val bedTarget = data.opt("bed_target")?.toString()?.takeIf { it != "null" } ?: "—"
                val firmware = data.optString("firmware", "—").ifBlank { "—" }
                val state = data.optString("state", "inconnu")
                val filename = data.optString("filename", "—").ifBlank { "—" }

                val summary = buildString {
                    append(if (connected) "LAN : connecté" else "LAN : non connecté")
                    append("\nModèle : ")
                    append(data.optString("model", "Anycubic Kobra X"))
                    append("\nFirmware : ")
                    append(firmware)
                    append("\nÉtat : ")
                    append(state)
                    append("\nProgression : ")
                    append(progressValue)
                    append("\nBuse : ")
                    append(nozzle)
                    append(" / ")
                    append(nozzleTarget)
                    append(" °C")
                    append("\nPlateau : ")
                    append(bed)
                    append(" / ")
                    append(bedTarget)
                    append(" °C")
                    append("\nFichier : ")
                    append(filename)
                    data.optString("error").takeIf { it.isNotBlank() && it != "null" }?.let {
                        append("\nInformation : ")
                        append(it)
                    }
                }

                runOnUiThread {
                    printerLanText.text = summary
                    message(if (connected) "Statut LAN Kobra X actualisé." else "Statut reçu, connexion LAN non confirmée.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    printerLanText.text = "Statut LAN indisponible : ${e.message}\nSi l'imprimante est éteinte, ce résultat est normal. Aucun ordre n'a été envoyé."
                    message("Lecture LAN impossible.")
                }
            }
        }
    }

    private fun press(entity: String) {
        callService(
            "button",
            "press",
            JSONObject().put("entity_id", entity)
        )
    }

    private fun callService(
        domain: String,
        service: String,
        data: JSONObject
    ) {
        thread {
            try {
                val body = data.toString().toRequestBody(
                    "application/json; charset=utf-8".toMediaType()
                )

                val response = http.newCall(
                    request(
                        "/api/services/$domain/$service",
                        "POST",
                        body
                    )
                ).execute()

                val raw = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    throw IOException("HA ${response.code} : $raw")
                }

                runOnUiThread {
                    message("Commande envoyée.")
                    refresh()
                }

            } catch (e: Exception) {
                runOnUiThread {
                    message("Échec : ${e.message}")
                }
            }
        }
    }

    private fun toggleLight(entity: String) {
        thread {
            try {
                val response = http.newCall(
                    request("/api/states/$entity")
                ).execute()

                val raw = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    throw IOException("Lecture lumière HA ${response.code}")
                }

                val state = JSONObject(raw).optString("state")

                val service = if (state == "on") {
                    "turn_off"
                } else {
                    "turn_on"
                }

                runOnUiThread {
                    callService(
                        "light",
                        service,
                        JSONObject().put("entity_id", entity)
                    )
                }

            } catch (e: Exception) {
                runOnUiThread {
                    message("Échec lecture lumière : ${e.message}")
                }
            }
        }
    }

    private fun selectSpeed(option: String) {
        callService(
            "select",
            "select_option",
            JSONObject()
                .put(
                    "entity_id",
                    "select.anycubic_kobra_x_print_speed"
                )
                .put("option", option)
        )
    }

    private fun confirmStop() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Arrêter l’impression ?")
            .setMessage("Cette action arrête le travail en cours.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Arrêter") { _, _ ->
                press("button.anycubic_kobra_x_stop")
            }
            .show()
    }

    @Deprecated("Deprecated in Android SDK but supported for this simple document picker")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 42 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                ModelPreviewDialog(this, uri) { scaledFile -> sliceModel(uri, scaledFile) }.show()
            }
            return
        }

        if (requestCode == 43 && resultCode == Activity.RESULT_OK) {
            val destination = data?.data
            val source = pendingGcodeFile
            pendingGcodeFile = null
            if (destination != null && source != null) {
                try {
                    contentResolver.openOutputStream(destination)?.use { output ->
                        source.inputStream().use { input -> input.copyTo(output) }
                    } ?: throw IOException("Impossible d'ouvrir le fichier de destination.")
                    message("G-code enregistré dans l'emplacement choisi.")
                } catch (e: Exception) {
                    message("Enregistrement impossible : ${e.message}")
                }
            }
        }
    }

    private fun showSlicerSettings() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 12, 32, 8) }
        val url = EditText(this).apply {
            hint = "URL du slicer sur le Pi"; setSingleLine(true)
            setText(prefs.getString("slicer_url", "http://100.119.86.121:8098"))
        }
        val token = EditText(this).apply {
            hint = "Jeton API du slicer"; inputType = textPasswordType()
            setText(prefs.getString("slicer_token", ""))
        }
        panel.addView(label("Adresse du service Raspberry Pi", 13f, Color.DKGRAY, true))
        panel.addView(url)
        panel.addView(label("Jeton API (configuré dans l’add-on)", 13f, Color.DKGRAY, true))
        panel.addView(token)
        panel.addView(label("Profil de qualité", 13f, Color.DKGRAY, true))
        val process = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "0.08mm Standard",
                    "0.12mm High Quality",
                    "0.12mm Standard",
                    "0.16mm High Quality",
                    "0.16mm Standard",
                    "0.20mm High Quality",
                    "0.20mm Standard",
                    "0.24mm Standard",
                    "0.28mm Standard"
                ))
        }
        panel.addView(process)
        panel.addView(label("Filament", 13f, Color.DKGRAY, true))
        val filament = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "Anycubic PLA",
                    "Anycubic PLA+",
                    "Anycubic PLA Matte",
                    "Anycubic PLA Silk",
                    "Anycubic PLA High Speed",
                    "Anycubic PETG",
                    "Anycubic TPU 95A",
                    "Anycubic ABS",
                    "Anycubic ASA"
                ))
        }
        panel.addView(filament)
        panel.addView(label("Remplissage : 15 % par défaut", 12f, Color.DKGRAY))
        val infill = SeekBar(this).apply { max = 100; progress = 15 }
        panel.addView(infill)
        android.app.AlertDialog.Builder(this).setTitle("Slicer Kobra X – Raspberry Pi")
            .setView(panel).setNegativeButton("Annuler", null)
            .setPositiveButton("Choisir le modèle") { _, _ ->
                val base = url.text.toString().trim().trimEnd('/')
                val apiToken = token.text.toString().trim()
                if (!isAllowedSlicerUrl(base) || apiToken.isBlank()) {
                    message("URL refusée : utilise une IPv4 privée ou Tailscale, sur le port 8098, sans chemin supplémentaire.");
                    return@setPositiveButton
                }
                prefs.edit().putString("slicer_url", base).putString("slicer_token", apiToken)
                    .putString("slicer_process", process.selectedItem.toString())
                    .putString("slicer_filament", filament.selectedItem.toString())
                    .putInt("slicer_infill", infill.progress).apply()
                // Certains fournisseurs Android n'indexent pas les fichiers 3MF
                // sous les MIME types habituels. Le filtre MIME les masquait donc.
                // On laisse le sélecteur afficher tous les fichiers, puis sliceModel()
                // valide strictement l'extension .stl ou .3mf avant tout transfert.
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    type = "*/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                }
                startActivityForResult(intent, 42)
            }.show()
    }

    // N'envoie jamais le jeton API vers un nom DNS ou une adresse publique.
    // Les seules destinations autorisées sont des IPv4 RFC1918 ou Tailscale (100.64/10).
    private fun isAllowedSlicerUrl(value: String): Boolean {
        return try {
            val uri = java.net.URI(value)
            if (uri.scheme !in listOf("http", "https") ||
                uri.userInfo != null || uri.query != null || uri.fragment != null ||
                (uri.path != null && uri.path.isNotEmpty()) || uri.port != 8098) {
                return false
            }
            val host = uri.host ?: return false
            val parts = host.split(".")
            if (parts.size != 4 || parts.any { part ->
                    val number = part.toIntOrNull()
                    part.isEmpty() || (part.length > 1 && part.startsWith("0")) ||
                        number == null || number !in 0..255
                }) return false
            val octets = parts.map { it.toInt() }
            val a = octets[0]
            val b = octets[1]
            (a == 10) ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127)
        } catch (_: Exception) {
            false
        }
    }

    private fun slicerRequest(path: String, method: String = "GET", body: RequestBody? = null): Request {
        val base = (prefs.getString("slicer_url", "http://100.119.86.121:8098") ?: "").trimEnd('/')
        if (!isAllowedSlicerUrl(base)) {
            throw IOException("URL du slicer non autorisée : réseau privé/Tailscale requis sur le port 8098.")
        }
        val token = prefs.getString("slicer_token", "") ?: ""
        return Request.Builder().url(base + path).header("Authorization", "Bearer $token")
            .header("Accept", "application/json").method(method, body).build()
    }

    private fun sliceModel(uri: android.net.Uri, scaledFile: File? = null) {
        message("Envoi du modèle au Raspberry Pi…")
        thread {
            var temp: File? = null
            try {
                val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else null
                } ?: "model.stl"
                val originalExt = name.substringAfterLast('.', "").lowercase()
                if (originalExt !in listOf("stl", "3mf")) throw IOException("Choisis un fichier STL ou 3MF.")
                val uploadName = if (scaledFile != null) name.substringBeforeLast('.', name) + "_prepare.stl" else name
                temp = File(cacheDir, "slicer_upload_$uploadName")
                if (scaledFile != null) {
                    scaledFile.inputStream().use { input -> temp!!.outputStream().use { output -> input.copyTo(output) } }
                    scaledFile.delete()
                } else {
                    contentResolver.openInputStream(uri)?.use { input -> temp!!.outputStream().use { output -> input.copyTo(output) } }
                        ?: throw IOException("Impossible de lire le fichier.")
                }
                if (temp!!.length() == 0L || temp!!.length() > 200L * 1024 * 1024) throw IOException("Fichier vide ou supérieur à 200 Mo.")
                val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file", uploadName, temp!!.asRequestBody("application/octet-stream".toMediaType())).build()
                val uploadResponse = slicerHttp.newCall(slicerRequest("/api/models", "POST", multipart)).execute()
                val uploadText = uploadResponse.body?.string().orEmpty()
                if (!uploadResponse.isSuccessful) throw IOException("Import refusé (${uploadResponse.code}) : $uploadText")
                val jobId = JSONObject(uploadText).getString("job_id")
                runOnUiThread { message("Modèle reçu. Tranchage en cours sur le Pi 5…") }

                val processName = prefs.getString("slicer_process", "0.20mm Standard") ?: "0.20mm Standard"
                val filamentName = prefs.getString("slicer_filament", "Anycubic PLA") ?: "Anycubic PLA"
                val infillValue = prefs.getInt("slicer_infill", 15)
                val options = JSONObject().put("process", processName).put("filament", filamentName)
                    .put("infill", infillValue).put("plate", 0)
                val sliceBody = options.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val sliceResponse = slicerHttp.newCall(slicerRequest("/api/jobs/$jobId/slice", "POST", sliceBody)).execute()
                val sliceText = sliceResponse.body?.string().orEmpty()
                if (!sliceResponse.isSuccessful) throw IOException("Tranchage refusé (${sliceResponse.code}) : $sliceText")
                val result = JSONObject(sliceText)
                saveSliceHistory(name, processName, filamentName, infillValue, jobId)
                val gcodeResponse = slicerHttp.newCall(slicerRequest("/api/jobs/$jobId/gcode")).execute()
                if (!gcodeResponse.isSuccessful) throw IOException("Téléchargement G-code impossible (${gcodeResponse.code}).")
                val gcodeFile = File(cacheDir, "KobraX_$jobId.gcode")
                gcodeResponse.body?.byteStream()?.use { input -> gcodeFile.outputStream().use { output -> input.copyTo(output) } }
                    ?: throw IOException("Réponse G-code vide.")
                if (gcodeFile.length() == 0L) throw IOException("G-code vide.")
                runOnUiThread {
                    val stats = result.optJSONObject("statistics")
                    val info = "Tranchage terminé.\nProfil : $processName\nFilament : $filamentName\nRemplissage : $infillValue %\n" +
                        (if (stats != null) "Statistiques : $stats\n" else "") +
                        "G-code : ${gcodeFile.length() / 1024} Ko\n\nL'envoi direct à la Kobra X n'est pas disponible dans cette version. Enregistre le G-code sur ton téléphone."
                    android.app.AlertDialog.Builder(this).setTitle("G-code prêt").setMessage(info)
                        .setNegativeButton("Fermer", null)
                        .setPositiveButton("Enregistrer le G-code") { _, _ -> saveGcodeToDevice(gcodeFile) }
                        .show()
                    message("Tranchage terminé. G-code prêt à être enregistré.")
                }
            } catch (e: Exception) {
                runOnUiThread { message("Erreur slicer : ${e.message}") }
            } finally { temp?.delete() }
        }
    }

    private fun saveSliceHistory(
        modelName: String,
        process: String,
        filament: String,
        infill: Int,
        jobId: String
    ) {
        try {
            val history = try {
                org.json.JSONArray(prefs.getString("slice_history", "[]") ?: "[]")
            } catch (_: Exception) {
                org.json.JSONArray()
            }
            val updated = org.json.JSONArray()
            updated.put(JSONObject()
                .put("model", modelName.take(160))
                .put("process", process.take(80))
                .put("filament", filament.take(80))
                .put("infill", infill)
                .put("job_id", jobId.take(100))
                .put("date", System.currentTimeMillis()))
            for (i in 0 until minOf(history.length(), 19)) {
                val item = history.optJSONObject(i) ?: continue
                updated.put(item)
            }
            prefs.edit().putString("slice_history", updated.toString()).apply()
        } catch (_: Exception) {
            // L'historique est facultatif : une erreur de stockage ne bloque pas le G-code.
        }
    }

    private fun showSliceHistory() {
        val history = try {
            org.json.JSONArray(prefs.getString("slice_history", "[]") ?: "[]")
        } catch (_: Exception) {
            org.json.JSONArray()
        }
        if (history.length() == 0) {
            message("Aucun tranchage enregistré pour le moment.")
            return
        }
        val lines = (0 until history.length()).mapNotNull { itemIndex ->
            val item = history.optJSONObject(itemIndex) ?: return@mapNotNull null
            val date = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, java.util.Locale.FRANCE
            ).format(java.util.Date(item.optLong("date")))
            (itemIndex + 1).toString() + ". " + item.optString("model") +
                "\n" + date + "\n" + item.optString("process") + " · " +
                item.optString("filament") + " · " + item.optInt("infill") + " %"
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Historique des tranchages (" + lines.size + ")")
            .setItems(lines.toTypedArray(), null)
            .setNeutralButton("Effacer") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Effacer l'historique ?")
                    .setMessage("Les 20 dernières opérations enregistrées seront supprimées.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Effacer") { _, _ ->
                        prefs.edit().remove("slice_history").apply()
                        message("Historique effacé.")
                    }.show()
            }
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun saveGcodeToDevice(file: File) {
        pendingGcodeFile = file
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, file.name)
        }
        startActivityForResult(intent, 43)
    }

    // Caméra en plein écran immersif.
    private fun cameraSnapshot() {
        message("Connexion au flux vidéo de la Kobra X…")

        thread {
            try {
                val entity = "camera.anycubic_kobra_x_camera"

                val response = http.newCall(
                    request("/api/states/$entity")
                ).execute()

                val raw = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    throw IOException("Home Assistant ${response.code} : $raw")
                }

                val attributes = JSONObject(raw).getJSONObject("attributes")
                val cameraToken = attributes.optString("access_token")

                if (cameraToken.isBlank()) {
                    throw IOException("Jeton temporaire de caméra introuvable.")
                }

                val streamUrl =
                    "$host/api/camera_proxy_stream/$entity?token=$cameraToken"

                runOnUiThread {
                    message("Ouverture du flux vidéo…")

                    CookieManager.getInstance().setAcceptCookie(true)

                    val webView = WebView(this).apply {
                        setBackgroundColor(Color.BLACK)

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.mediaPlaybackRequiresUserGesture = false

                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(
                                view: WebView?,
                                url: String?
                            ) {
                                message("Caméra connectée.")
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    message("Erreur vidéo : ${error?.description}")
                                }
                            }
                        }
                    }

                    val html = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                            <meta name="viewport"
                                  content="width=device-width, initial-scale=1">
                            <style>
                                html, body {
                                    margin: 0;
                                    padding: 0;
                                    width: 100%;
                                    height: 100%;
                                    background: #000;
                                    display: flex;
                                    align-items: center;
                                    justify-content: center;
                                    overflow: hidden;
                                }

                                img {
                                    width: 100%;
                                    height: 100%;
                                    object-fit: contain;
                                }
                            </style>
                        </head>
                        <body>
                            <img src="$streamUrl">
                        </body>
                        </html>
                    """.trimIndent()

                    webView.loadDataWithBaseURL(
                        "$host/",
                        html,
                        "text/html",
                        "UTF-8",
                        null
                    )

                    val cameraContainer = FrameLayout(this).apply {
                        setBackgroundColor(Color.BLACK)
                        addView(webView, FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        ))
                    }

                    val closeButton = TextView(this).apply {
                        text = "×"
                        textSize = 30f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        setBackgroundColor(Color.argb(170, 35, 35, 35))
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Fermer la caméra"
                    }
                    val density = resources.displayMetrics.density
                    val closeParams = FrameLayout.LayoutParams(
                        (48 * density).toInt(), (48 * density).toInt()
                    ).apply {
                        gravity = Gravity.TOP or Gravity.END
                        setMargins(0, (12 * density).toInt(), (12 * density).toInt(), 0)
                    }
                    cameraContainer.addView(closeButton, closeParams)

                    val dialog = Dialog(this)
                    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
                    dialog.setContentView(cameraContainer)
                    dialog.setCancelable(true)
                    closeButton.setOnClickListener { dialog.dismiss() }

                    dialog.setOnDismissListener {
                        webView.stopLoading()
                        webView.destroy()
                    }

                    dialog.show()

                    dialog.window?.apply {
                        setLayout(
                            WindowManager.LayoutParams.MATCH_PARENT,
                            WindowManager.LayoutParams.MATCH_PARENT
                        )

                        setBackgroundDrawableResource(android.R.color.black)

                        addFlags(
                            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        )

                        decorView.systemUiVisibility = (
                            View.SYSTEM_UI_FLAG_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        )
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    message("Erreur caméra : ${e.message}")
                }
            }
        }
    }

    private fun message(text: String) {
        if (::feedback.isInitialized) {
            feedback.text = text
        }
    }

    private fun label(
        text: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)

        if (bold) {
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        setPadding(0, 5, 0, 5)
    }

    private fun edit(
        value: String,
        hintText: String
    ) = EditText(this).apply {
        setText(value)
        hint = hintText
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
        setSingleLine(true)
        setPadding(12, 8, 12, 8)
    }

    private fun textPasswordType() =
        android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun gap(height: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, height)
    }

    private fun weight() =
        LinearLayout.LayoutParams(
            0,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            1f
        )

    private fun row(block: LinearLayout.() -> Unit) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            block()
        }

        root.addView(layout)
    }

    private fun action(
        text: String,
        primary: Boolean,
        click: () -> Unit
    ) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 12f

        setTextColor(Color.WHITE)

        setBackgroundColor(
            if (primary) {
                Color.rgb(0, 115, 145)
            } else {
                Color.rgb(43, 51, 63)
            }
        )

        setOnClickListener {
            click()
        }

        val params = layoutParams ?: LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        if (params is LinearLayout.LayoutParams) {
            params.setMargins(3, 4, 3, 4)
            layoutParams = params
        }
    }
}
