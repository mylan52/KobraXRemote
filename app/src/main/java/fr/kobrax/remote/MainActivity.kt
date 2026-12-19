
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

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var root: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var hostInput: EditText
    private lateinit var tokenInput: EditText
    private lateinit var feedback: TextView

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
                "Choisir un fichier G-code et envoyer / démarrer",
                true
            ) {
                chooseFile()
            }
        )

        root.addView(
            label(
                "Envoi via l’API OctoPrint de l’intégration Anycubic. Fichier déjà tranché pour la Kobra X.",
                12f,
                Color.LTGRAY
            )
        )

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

    private fun chooseFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    ".gcode",
                    ".3mf",
                    "application/octet-stream"
                )
            )
        }

        startActivityForResult(intent, 41)
    }

    @Deprecated("Deprecated in Android SDK but supported for this simple document picker")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 41 &&
            resultCode == Activity.RESULT_OK
        ) {
            data?.data?.let { uri ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Envoyer et démarrer ?")
                    .setMessage(
                        "Vérifie que le plateau est libre et que le fichier est bien tranché pour la Kobra X."
                    )
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Envoyer / démarrer") { _, _ ->
                        upload(uri)
                    }
                    .show()
            }
        }
    }

    private fun upload(uri: android.net.Uri) {
        message("Préparation du fichier…")

        thread {
            var temp: File? = null

            try {
                val name = contentResolver.query(
                    uri,
                    null,
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val index = cursor.getColumnIndex(
                        android.provider.OpenableColumns.DISPLAY_NAME
                    )

                    if (cursor.moveToFirst() && index >= 0) {
                        cursor.getString(index)
                    } else {
                        null
                    }
                } ?: "print.gcode"

                temp = File(
                    cacheDir,
                    name.replace(
                        Regex("[^A-Za-z0-9._()+ -]"),
                        "_"
                    )
                ).also { file ->
                    contentResolver.openInputStream(uri)!!.use { input ->
                        file.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }

                if (temp.length() == 0L ||
                    temp.length() > 100L * 1024 * 1024
                ) {
                    throw IOException("Fichier vide ou supérieur à 100 Mo")
                }

                val fileBody = temp.asRequestBody(
                    "application/octet-stream".toMediaType()
                )

                val multipart = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("file", temp.name, fileBody)
                    .addFormDataPart("select", "true")
                    .addFormDataPart("print", "true")
                    .build()

                val response = http.newCall(
                    request("/api/files/local", "POST", multipart)
                ).execute()

                val raw = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    throw IOException(
                        "Upload refusé (${response.code}) : $raw"
                    )
                }

                runOnUiThread {
                    message(
                        "Fichier envoyé. Vérifie l’écran de l’imprimante et surveille la première couche."
                    )
                    refresh()
                }

            } catch (e: Exception) {
                runOnUiThread {
                    message("Échec envoi : ${e.message}")
                }
            } finally {
                temp?.delete()
            }
        }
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
