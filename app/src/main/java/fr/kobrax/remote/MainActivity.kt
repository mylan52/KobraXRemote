
package fr.kobrax.remote

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.app.Dialog
import android.os.Bundle
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NfcA
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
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
import androidx.core.content.FileProvider
import android.provider.Settings
import android.net.Uri
import java.security.MessageDigest
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private val appLanguage: String
        get() = resources.configuration.locales[0].language.lowercase()

    private fun tr(text: String): String {
        if (appLanguage != "en") return text
        val translations = mapOf(
            "Accueil" to "Home", "Impression" to "Printing", "Caméra" to "Camera", "Réglages" to "Settings",
            "Imprimer" to "Print", "Réglages" to "Settings", "Contrôle local · Home Assistant + Tailscale" to "Local control · Home Assistant + Tailscale",
            "TABLEAU DE BORD" to "DASHBOARD", "MES IMPRIMANTES" to "MY PRINTERS",
            "Vérifier les mises à jour" to "Check for updates", "Mise à jour vérifiée" to "Update verified", "Vérification en cours…" to "Checking for updates…", "ⓘ Informations sur l’application" to "ⓘ App information",
            "MISES À JOUR" to "UPDATES", "Prêt" to "Ready", "Connecté" to "Connected",
            "Home Assistant" to "Home Assistant", "Modifier la connexion" to "Edit connection",
            "✎ Modifier la connexion" to "✎ Edit connection", "Tester / actualiser" to "Test / refresh",
            "Enregistrer la connexion" to "Save connection", "Adresse Home Assistant" to "Home Assistant address",
            "Jeton HA (saisi ici, jamais partagé)" to "HA token (entered here, never shared)",
            "Gérer plusieurs imprimantes / profils" to "Manage multiple printers / profiles",
            "Diagnostic réseau et services" to "Network and service diagnostics",
            "Assistant de dépannage guidé" to "Guided troubleshooting",
            "Assistant de configuration guidée" to "Guided setup assistant",
            "Versions et état des composants" to "Component versions and status",
            "Activer le mode hors ligne" to "Enable offline mode", "Désactiver le mode hors ligne" to "Disable offline mode",
            "Verrouillage des commandes sensibles" to "Sensitive controls lock",
            "Recherche les versions stables publiées sur GitHub. Le téléchargement est vérifié par SHA-256 avant de proposer l’installation Android." to "Checks for stable versions published on GitHub. Downloads are verified with SHA-256 before Android installation is offered.",
            "Version actuellement installée :" to "Currently installed version:",
            "Code de version :" to "Version code:",
            "Cette version correspond à celle installée sur ce téléphone." to "This is the version currently installed on this phone.",
            "Fermer" to "Close", "Oui, c'est activé" to "Yes, it's enabled", "Pas encore" to "Not yet",
            "Vérification Tailscale" to "Tailscale check",
            "As-tu bien activé Tailscale sur ton téléphone ?\n\nIl doit être connecté pour accéder à Home Assistant et au slicer à distance." to "Have you enabled Tailscale on your phone?\n\nIt must be connected to access Home Assistant and the slicer remotely.",
            "Pense à activer Tailscale avant de te connecter à Home Assistant ou au slicer à distance." to "Remember to enable Tailscale before connecting to Home Assistant or the remote slicer.",
            "IMPRIMANTE INDISPONIBLE" to "PRINTER UNAVAILABLE",
            "Vérifie son alimentation et sa connexion réseau." to "Check its power and network connection.",
            "SURVEILLANCE & ALERTES" to "MONITORING & ALERTS",
            "SURVEILLANCE LAN DIRECTE — LECTURE SEULE" to "DIRECT LAN MONITORING — READ ONLY",
            "Plage silencieuse des notifications" to "Notification quiet hours",
            "Personnaliser les notifications" to "Customize notifications",
            "Accessoires et pièces par imprimante" to "Accessories and parts by printer",
            "Bibliothèque de projets 3D" to "3D project library",
            "Outils avancés : compatibilité, coûts et rapports" to "Advanced tools: compatibility, costs and reports",
            "Santé imprimante & diagnostic" to "Printer health & diagnostics",
            "Maintenance préventive" to "Preventive maintenance",
            "Scénarios Home Assistant" to "Home Assistant scenarios",
            "Historique & statistiques impression" to "Print history & statistics",
            "Vue globale multi-imprimantes" to "Multi-printer overview",
            "Enregistrer le capteur filament" to "Save filament sensor",
            "Entité HA du capteur de fin de filament (facultatif)" to "HA filament runout sensor entity (optional)"
        )
        return translations[text] ?: text
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    // Le tranchage peut durer plusieurs minutes sur le Raspberry Pi.
    private val slicerHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.MINUTES)
        .readTimeout(35, TimeUnit.MINUTES)
        .callTimeout(40, TimeUnit.MINUTES)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val updateHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.MINUTES)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val printerImageHttp = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val localAiHttp = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(150, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private lateinit var prefs: android.content.SharedPreferences
    private var updateProgressDialog: android.app.AlertDialog? = null
    private var updateProgressText: TextView? = null
    private var updateCheckButton: Button? = null
    private val updateCheckCacheMs = 30L * 60L * 1000L
    private val updateCheckGate = UpdateCheckGate()
    private lateinit var root: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var printerUnavailableView: LinearLayout
    private lateinit var instanceConnectionText: TextView
    private lateinit var homeAssistantSettingsStatusText: TextView
    private lateinit var printerConnectionText: TextView
    private lateinit var filamentSensorEntityInput: EditText
    private lateinit var progress: ProgressBar
    private lateinit var completedPrintCountText: TextView
    private lateinit var hostInput: EditText
    private lateinit var tokenInput: EditText
    private lateinit var feedback: TextView
    private lateinit var printerLanText: TextView
    private var pendingGcodeFile: File? = null
    private var pendingTimelapseFile: File? = null
    private var pendingProfileBackupPassword: CharArray? = null
    @Volatile private var timelapseRunning = false
    private var darkTheme = true
    @Volatile private var printerIsConnected = false
    private val printerDependentViews = mutableListOf<View>()
    private var monitorActive = false
    private var nfcAdapter: NfcAdapter? = null
    @Volatile private var nfcReaderActive = false
    private val latestRefresh = LatestRefresh<RefreshConnection>()
    private var verifiedRefreshConnection: RefreshConnection? = null
    @Volatile private var sensitiveUnlockUntil = 0L
    private var pendingDiagnosticsReport: String? = null
    private var pendingHistoryExport: String? = null
    private val tabletMode: Boolean get() = resources.configuration.smallestScreenWidthDp >= 600

    @Volatile private var host = "http://100.119.86.121:80"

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
        if (host == "http://100.119.86.121:8123") {
            host = "http://100.119.86.121:80"
            prefs.edit().putString("host", host).apply()
        }
        darkTheme = prefs.getBoolean("dark_theme", true)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        monitorActive = prefs.getBoolean("monitor_enabled", false) &&
            !prefs.getBoolean("offline_mode", false) && isKobraXPrinterSelected()
        if (!monitorActive && prefs.getBoolean("monitor_enabled", false) &&
            (prefs.getBoolean("offline_mode", false) || !isKobraXPrinterSelected())) {
            prefs.edit().putBoolean("monitor_enabled", false).apply()
            stopService(Intent(this, PrinterMonitorService::class.java))
        }

        buildUi()
        if (monitorActive) startMonitorService()
        refresh()
        maybeCheckForUpdates()

        // Tailscale must be active on the phone for remote access to the
        // Home Assistant and slicer endpoints configured through the tailnet.
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Vérification Tailscale")
                    .setMessage("As-tu bien activé Tailscale sur ton téléphone ?\n\nIl doit être connecté pour accéder à Home Assistant et au slicer à distance.")
                    .setPositiveButton("Oui, c'est activé", null)
                    .setNegativeButton("Pas encore") { _, _ ->
                        message("Pense à activer Tailscale avant de te connecter à Home Assistant ou au slicer à distance.")
                    }
                    .show()
            }
        }
    }

    private fun buildUi() {
        if (verifiedRefreshConnection != currentRefreshConnection()) printerIsConnected = false
        printerDependentViews.clear()
        val kobraXControlsEnabled = isKobraXPrinterSelected()
        val pageNames = listOf("Accueil", "Impression", "Caméra", "Slicer", "Réglages")
        val visiblePageNames = if (kobraXControlsEnabled) pageNames else listOf("Accueil", "Réglages")
        val pages = linkedMapOf<String, LinearLayout>()
        pageNames.forEach { name ->
            pages[name] = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(if (tabletMode) 24 else 4, 12, if (tabletMode) 24 else 4, 24)
                visibility = if (name == "Accueil") View.VISIBLE else View.GONE
            }
        }

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (darkTheme) Color.rgb(10, 15, 26) else Color.rgb(242, 245, 250))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val printerIconSize = (38 * resources.displayMetrics.density).toInt()
        val printerIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            contentDescription = "Imprimante 3D"
            layoutParams = LinearLayout.LayoutParams(printerIconSize, printerIconSize).apply {
                marginEnd = (9 * resources.displayMetrics.density).toInt()
            }
        }
        header.addView(printerIcon)
        header.addView(
            label("Any Control", if (tabletMode) 26f else 22f, paletteText(), true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val dashboardHelpButton = TextView(this).apply {
            text = "ⓘ"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(paletteAccent())
            contentDescription = "Aide sur le déplacement des tuiles"
            background = roundedBackground(paletteSurface(), 24f, paletteAccent())
            layoutParams = LinearLayout.LayoutParams(
                (42 * resources.displayMetrics.density).toInt(),
                (42 * resources.displayMetrics.density).toInt()
            ).apply {
                marginStart = (8 * resources.displayMetrics.density).toInt()
            }
            setOnClickListener {
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Aide — tableau de bord")
                    .setMessage("Pour déplacer une tuile, maintiens son en-tête quelques instants, puis fais-la glisser à l’emplacement souhaité. Tu peux aussi afficher ou masquer les sections depuis « Personnaliser le tableau de bord ».")
                    .setPositiveButton("Compris", null)
                    .show()
            }
        }
        header.addView(dashboardHelpButton)
        header.setPadding(if (tabletMode) 32 else 20, 12, if (tabletMode) 32 else 20, 4)
        shell.addView(header)
        val subtitle = label("Contrôle local · Home Assistant + Tailscale", 12f, Color.LTGRAY)
        subtitle.setPadding(if (tabletMode) 80 else 67, 0, 20, 10)
        shell.addView(subtitle)

        val contentFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        pageNames.forEach { contentFrame.addView(pages.getValue(it), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(contentFrame)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        var dashboardSwipeStartY = 0f
        scroll.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> dashboardSwipeStartY = event.y
                android.view.MotionEvent.ACTION_UP -> {
                    val distance = event.y - dashboardSwipeStartY
                    val threshold = (88 * resources.displayMetrics.density)
                    if (scroll.scrollY == 0 && distance > threshold) refresh()
                }
            }
            false
        }
        shell.addView(scroll)

        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(6, 8, 6, 8)
            background = roundedBackground(paletteSurface(), 18f, if (darkTheme) Color.rgb(39, 54, 75) else Color.rgb(222, 230, 240))
        }
        val navButtons = linkedMapOf<String, Button>()
        fun showPage(name: String) {
            val pageChanged = pages[name]?.visibility != View.VISIBLE
            pages.forEach { (page, view) -> view.visibility = if (page == name) View.VISIBLE else View.GONE }
            navButtons.forEach { (page, button) ->
                button.setTextColor(if (page == name) paletteAccent() else paletteMuted())
                button.alpha = if (page == name) 1f else 0.78f
            }
            scroll.scrollTo(0, 0)
            if (pageChanged) pages[name]?.let { animateEntrance(it, 0L, 12f, 190L) }
        }
        visiblePageNames.forEach { name ->
            val button = Button(this).apply {
                text = when (name) { "Accueil" -> "⌂\n"+tr("Accueil"); "Impression" -> "▣\n"+tr("Imprimer"); "Caméra" -> "◉\n"+tr("Caméra"); "Slicer" -> "⌘\nSlicer"; else -> "⚙\n"+tr("Réglages") }
                isAllCaps = false
                textSize = if (tabletMode) 12f else 10f
                minWidth = 0
                minHeight = (54 * resources.displayMetrics.density).toInt()
                setPadding(2, 2, 2, 2)
                background = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                setOnClickListener { animateButtonPress(this); showPage(name) }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            navButtons[name] = button
            navigation.addView(button)
        }
        shell.addView(navigation, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(12, 4, 12, 10)
        })
        setContentView(shell)

        root = pages.getValue("Réglages")


        root.addView(action(if (darkTheme) "☀ Thème clair" else "🌙 Thème sombre", false) {
            darkTheme = !darkTheme
            prefs.edit().putBoolean("dark_theme", darkTheme).apply()
            buildUi()
        })

        val hasSavedHomeAssistantConnection =
            isAllowedHomeAssistantUrl(host) && !(prefs.getString("token", "") ?: "").isBlank()

        hostInput = edit(host, "Adresse Home Assistant")
        tokenInput = edit("", "Jeton HA (saisi ici, jamais partagé)").apply {
            inputType = textPasswordType()
            setText(prefs.getString("token", ""))
        }

        root.addView(label("Home Assistant", 13f, Color.DKGRAY, true))
        homeAssistantSettingsStatusText = label(
            if (hasSavedHomeAssistantConnection) "Vérification…" else "Non configuré",
            18f,
            paletteMuted(),
            true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
            letterSpacing = 0.03f
            background = roundedBackground(paletteRaised(), 12f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 4, 0, 8)
            }
        }
        root.addView(homeAssistantSettingsStatusText)

        if (hasSavedHomeAssistantConnection) {
            root.addView(action("✎ Modifier la connexion", false) {
                showHomeAssistantConfigDialog()
            }.apply {
                minHeight = (40 * resources.displayMetrics.density).toInt()
                minWidth = 0
                textSize = 12f
                setPadding(18, 4, 18, 4)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (40 * resources.displayMetrics.density).toInt()
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setMargins(0, 0, 0, 24)
                }
            })
        } else {
            root.addView(hostInput)
            root.addView(tokenInput)
            root.addView(action("Enregistrer la connexion", true) {
                saveConfig()
            })
        }

        root.addView(action("Tester / actualiser", true) {
            if (!hasSavedHomeAssistantConnection) saveConfig()
            refresh()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(
                    (3 * resources.displayMetrics.density).toInt(),
                    (24 * resources.displayMetrics.density).toInt(),
                    (3 * resources.displayMetrics.density).toInt(),
                    (5 * resources.displayMetrics.density).toInt()
                )
            }
        })
        root.addView(action("Gérer plusieurs imprimantes / profils", false) { showPrinterProfiles() })

        feedback = label("Prêt", 13f, Color.LTGRAY).apply {
            setPadding(12, 8, 12, 8)
            background = roundedBackground(paletteSurface(), 10f)
        }
        root.addView(feedback)
        root.addView(action("Diagnostic réseau et services", false) { runNetworkDiagnostics() })
        root.addView(action("Assistant de dépannage guidé", false) { ProjectLibrary.showTroubleshooter(this, prefs) })
        root.addView(action("Assistant de configuration guidée", true) { showConfigurationAssistant() })
        root.addView(action("Versions et état des composants", false) { showComponentStatus() })
        root.addView(action(if (prefs.getBoolean("offline_mode", false)) "Désactiver le mode hors ligne" else "Activer le mode hors ligne", false) { toggleOfflineMode() })
        root.addView(action("Verrouillage des commandes sensibles", false) { showSensitiveCommandLockSettings() })
        root.addView(gap(10))
        root.addView(label("MISES À JOUR", 15f, Color.CYAN, true))
        root.addView(label("Recherche les versions stables publiées sur GitHub. Le téléchargement est vérifié par SHA-256 avant de proposer l’installation Android.", 12f, Color.LTGRAY))
        val updateButton = action(updateCheckButtonLabel(), true) { checkForUpdates(showUpToDate = true) }
        updateCheckButton = updateButton
        root.addView(updateButton)
        scheduleUpdateCheckButtonReset()
        root.addView(action("ⓘ Informations sur l’application", false) {
            val installedVersion = BuildConfig.VERSION_NAME
            val installedVersionCode = BuildConfig.VERSION_CODE
            android.app.AlertDialog.Builder(this)
                .setTitle("Any Control")
                .setMessage("Version actuellement installée : $installedVersion\nCode de version : $installedVersionCode\n\nCette version correspond à celle installée sur ce téléphone.")
                .setPositiveButton("Fermer", null)
                .show()
        })
        root.addView(gap(12))

        root = pages.getValue("Accueil")
        root.addView(label("TABLEAU DE BORD", 15f, Color.CYAN, true))
        root.addView(label("Tire vers le bas depuis le haut du tableau de bord pour actualiser les données.", 11f, Color.LTGRAY))

        val dashboardPage = pages.getValue("Accueil")
        val dashboardSections = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 8)
        }
        val dashboardSectionViews = linkedMapOf<String, LinearLayout>()

        fun addDashboardSection(key: String, title: String, content: () -> Unit) {
            val card = dashboardCard().apply { tag = key }
            card.addView(label("☰  $title", 13f, paletteAccent(), true))
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(2, 0, 2, 2)
            }
            card.addView(body)
            root = body
            content()
            root = dashboardPage
            dashboardSectionViews[key] = card
        }

        root.addView(action("Personnaliser le tableau de bord", true) {
            showDashboardCustomization(dashboardSections)
        })

        addDashboardSection("printers", "MES IMPRIMANTES") {
            val printerTiles = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, 4)
            }
            renderPrinterTiles(printerTiles)
            root.addView(printerTiles)
            root.addView(action("Accessoires et pièces par imprimante", false) { ProjectLibrary.showAccessories(this, prefs) })
            root.addView(action("Bibliothèque de projets 3D", false) { ProjectLibrary.showProjects(this, prefs) })
            root.addView(action("Outils avancés : compatibilité, coûts et rapports", false) { showAdvancedPrinterTools() })
        }

        val overviewCard = dashboardCard()
        instanceConnectionText = label("Home Assistant : vérification…", 14f, Color.WHITE, true).apply {
            setPadding(12, 8, 12, 4)
        }
        printerConnectionText = label("Imprimante : vérification…", 14f, Color.WHITE, true).apply {
            setPadding(12, 4, 12, 8)
        }
        overviewCard.addView(instanceConnectionText)
        overviewCard.addView(printerConnectionText)
        statusText = label("Récupération des données…", 15f, Color.WHITE)
        statusText.setPadding(12, 8, 12, 8)
        overviewCard.addView(statusText)
        printerUnavailableView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(8, 10, 8, 14)
        }
        val unavailableIllustration = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (166 * resources.displayMetrics.density).toInt()
            )
        }
        val printerImageSize = (150 * resources.displayMetrics.density).toInt()
        val unavailablePrinterImage = ImageView(this).apply {
            val model = selectedPrinterModel()
            setImageResource(model?.drawableRes ?: AnycubicPrinterCatalog.fallbackDrawableRes(model?.technology))
            alpha = 0.30f
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Illustration de l’imprimante indisponible"
            layoutParams = FrameLayout.LayoutParams(printerImageSize, printerImageSize, Gravity.CENTER)
        }
        unavailableIllustration.addView(unavailablePrinterImage)
        val unavailableCross = ImageView(this).apply {
            setImageResource(R.drawable.ic_printer_unavailable_cross)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Croix signalant l’indisponibilité"
            layoutParams = FrameLayout.LayoutParams(
                (128 * resources.displayMetrics.density).toInt(),
                (128 * resources.displayMetrics.density).toInt(),
                Gravity.CENTER
            )
        }
        unavailableIllustration.addView(unavailableCross)
        printerUnavailableView.addView(unavailableIllustration)
        printerUnavailableView.addView(label("IMPRIMANTE INDISPONIBLE", 13f, Color.rgb(235, 105, 105), true))
        printerUnavailableView.addView(label("Vérifie son alimentation et sa connexion réseau.", 12f, Color.LTGRAY))
        overviewCard.addView(printerUnavailableView)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(paletteAccent())
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(if (darkTheme) Color.rgb(51, 65, 85) else Color.rgb(218, 226, 237))
            setPadding(16, 0, 16, 14)
        }
        overviewCard.addView(progress)
        addDashboardSection("status", "ÉTAT ET PROGRESSION") {
            root.addView(overviewCard)
            completedPrintCountText = label(
                "Impressions terminées observées : ${PrinterHistory.completedPrintCount(prefs)}",
                12f, paletteMuted(), true
            ).apply { setPadding(12, 4, 12, 8) }
            root.addView(completedPrintCountText)
        }

        if (kobraXControlsEnabled) {
            addDashboardSection("tools", "OUTILS DE L’IMPRIMANTE") {
                root.addView(action("Santé imprimante & diagnostic", false) { showPrinterHealth() })
                root.addView(action("Maintenance préventive", false) { showMaintenanceTracker() })
                root.addView(printerAction("Scénarios Home Assistant", false) { showHomeAssistantScenarios() })
                root.addView(action("Historique & statistiques impression", false) { showPrinterHistory() })
                root.addView(action("Notifications récentes", false) {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Notifications récentes")
                        .setMessage(PrinterHistory.formatRecentEvents(prefs, 6))
                        .setPositiveButton("Fermer", null).show()
                })
                root.addView(action("Vue globale multi-imprimantes", false) { showMultiPrinterOverview() })
            }
            addDashboardSection("alerts", "SURVEILLANCE & ALERTES") {
                root.addView(label("Entité HA du capteur de fin de filament (facultatif)", 12f, Color.LTGRAY, true))
                filamentSensorEntityInput = EditText(this).apply {
                    hint = "binary_sensor.capteur_filament"
                    textSize = 14f
                    setTextColor(paletteText())
                    setHintTextColor(paletteMuted())
                    background = roundedBackground(paletteSurface(), 12f, if (darkTheme) Color.rgb(51, 68, 91) else Color.rgb(211, 221, 234))
                    setPadding(16, 10, 16, 10)
                    minHeight = (48 * resources.displayMetrics.density).toInt()
                    setSingleLine(true)
                    setText(prefs.getString("filament_sensor_entity", ""))
                }
                root.addView(filamentSensorEntityInput)
                root.addView(action("Enregistrer le capteur filament", false) {
                    val entity = filamentSensorEntityInput.text.toString().trim()
                    if (entity.isNotEmpty() && !entity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) {
                        message("Identifiant invalide. Exemple : binary_sensor.capteur_filament")
                    } else {
                        prefs.edit().putString("filament_sensor_entity", entity).remove("monitor_filament_state").apply()
                        message(if (entity.isBlank()) "Détection de fin de filament désactivée." else "Capteur enregistré : état ON = filament épuisé.")
                        refresh()
                    }
                })
                root.addView(action("Personnaliser les notifications", false) { showAlertPreferences() })
        root.addView(action("Nouvelles options et automatisations", true) { showEnhancementSettings() })
        root.addView(action("Rechercher une fonction", false) { showFeatureSearch() })
        root.addView(action("Préchauffage intelligent", false) { showSmartPreheat() })
                root.addView(action("Plage silencieuse des notifications", false) { showQuietHoursPreferences() })
                root.addView(action(
                    if (monitorActive) "Désactiver les alertes automatiques" else "Activer les alertes automatiques",
                    false
                ) { toggleMonitoring() })
                root.addView(label("La surveillance utilise un service Android au premier plan et continue en arrière-plan. Android 15 limite ce type de service à 6 h par période de 24 h ; si le système l’arrête, rouvre l'application pour réactiver la surveillance.", 11f, Color.LTGRAY))
            }
            addDashboardSection("lan", "SURVEILLANCE LAN DIRECTE") {
                root.addView(label("SURVEILLANCE LAN DIRECTE — LECTURE SEULE", 15f, Color.CYAN, true))
                printerLanText = label(
                    "Statut LAN direct désactivé par sécurité : le bootstrap Anycubic transmet actuellement un jeton en HTTP non chiffré. Aucun contact avec l'imprimante.",
                    14f,
                    Color.WHITE
                )
                root.addView(printerLanText)
                root.addView(action("Pourquoi le statut LAN direct est désactivé ?", false) {
                    message("Le bootstrap Anycubic /info → /ctrl utilise HTTP non chiffré. Le certificat MQTT ne protège pas cet échange. Aucun appel n'est envoyé à l'imprimante.")
                })
                root.addView(label(
                    "Le certificat client seul ne sécurise pas le bootstrap HTTP. Le statut restera bloqué tant qu'un échange initial chiffré et authentifié n'aura pas été vérifié.",
                    12f,
                    Color.LTGRAY
                ))
            }
        } else {
            addDashboardSection("profile", "PROFIL DE L’IMPRIMANTE") {
                val selectedModel = selectedPrinterModel()
                root.addView(label(
                    if (selectedModel?.technology == "resin")
                        "Profil Photon résine sélectionné. Les commandes FDM sont masquées. Configure les entités de cette machine dans Home Assistant pour afficher sa télémétrie."
                    else
                        "Profil Anycubic sélectionné. Les commandes Kobra X sont désactivées pour éviter d'envoyer des ordres au mauvais modèle. Configure les entités Home Assistant de cette imprimante pour afficher ses données.",
                    12f, Color.LTGRAY
                ))
                root.addView(action("Configurer les entités Home Assistant", true) { showPrinterEntityConfig() })
                root.addView(action("Actualiser les données de cette imprimante", false) { refresh() })
            }
        }

        fun persistDashboardOrder() {
            val order = (0 until dashboardSections.childCount).mapNotNull { dashboardSections.getChildAt(it).tag as? String }
            prefs.edit().putString("dashboard_section_order", order.joinToString(",")).apply()
        }

        dashboardSectionViews.values.forEach { section ->
            section.setOnLongClickListener {
                val key = section.tag as? String ?: return@setOnLongClickListener false
                val clip = ClipData.newPlainText("dashboard-section", key)
                section.startDragAndDrop(clip, View.DragShadowBuilder(section), section, 0)
            }
            section.setOnDragListener { target, event ->
                when (event.action) {
                    android.view.DragEvent.ACTION_DRAG_STARTED -> true
                    android.view.DragEvent.ACTION_DRAG_ENTERED -> { target.alpha = 0.72f; true }
                    android.view.DragEvent.ACTION_DRAG_EXITED -> { target.alpha = 1f; true }
                    android.view.DragEvent.ACTION_DROP -> {
                        target.alpha = 1f
                        val dragged = event.localState as? View
                        if (dragged != null && dragged !== target && dragged.parent === dashboardSections) {
                            val from = dashboardSections.indexOfChild(dragged)
                            val to = dashboardSections.indexOfChild(target)
                            dashboardSections.removeView(dragged)
                            dashboardSections.addView(dragged, (if (from < to) to - 1 else to).coerceIn(0, dashboardSections.childCount))
                            persistDashboardOrder()
                        }
                        true
                    }
                    android.view.DragEvent.ACTION_DRAG_ENDED -> { target.alpha = 1f; true }
                    else -> true
                }
            }
        }

        val savedOrder = (prefs.getString("dashboard_section_order", "") ?: "")
            .split(",").filter { it.isNotBlank() }
        val orderedKeys = savedOrder.filter { dashboardSectionViews.containsKey(it) } +
            dashboardSectionViews.keys.filter { it !in savedOrder }
        val hiddenSections = prefs.getStringSet("dashboard_hidden_sections", emptySet())?.toSet() ?: emptySet()
        var sectionAnimationIndex = 0
        orderedKeys.forEach { key ->
            val section = dashboardSectionViews.getValue(key)
            section.visibility = if (key in hiddenSections) View.GONE else View.VISIBLE
            dashboardSections.addView(section)
            if (key !in hiddenSections) {
                animateEntrance(section, sectionAnimationIndex * 45L, 10f, 210L)
                sectionAnimationIndex++
            }
        }
        root = dashboardPage
        root.addView(dashboardSections)
        root = pages.getValue("Impression")
        root.addView(label("COMMANDES", 15f, Color.CYAN, true))

        row {
            addView(printerAction("⏸ Pause", false) {
                press("button.anycubic_kobra_x_pause")
            }, weight())

            addView(printerAction("▶ Reprendre", false) {
                press("button.anycubic_kobra_x_resume")
            }, weight())

            addView(printerAction("■ Arrêter", false) {
                confirmStop()
            }, weight())
        }

        root = pages.getValue("Caméra")
        root.addView(label("SURVEILLANCE VIDÉO", 15f, Color.CYAN, true))
        row {
            addView(printerAction("Caméra", false) {
                cameraSnapshot()
            }, weight())

            addView(printerAction("Instantané", false) {
                cameraSnapshotImage()
            }, weight())

            addView(printerAction("Lumière caméra", false) {
                toggleLight(
                    "light.salle_a_manger_anycubic_kobra_x_camera_light"
                )
            }, weight())

            addView(printerAction("Lumière enceinte", false) {
                toggleLight(
                    "light.salle_a_manger_anycubic_kobra_x_chamber_light"
                )
            }, weight())
        }

        root.addView(action("Configurer l'entité caméra", false) { configureCameraEntity() })
        val cameraChangeSwitch = registerPrinterDependent(Switch(this).apply {
            text = "Alerte si l'image caméra change fortement (contrôle toutes les 5 min pendant l'impression)"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("camera_change_alert_enabled", false)
            setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean("camera_change_alert_enabled", enabled)
                    .remove("camera_change_reference").putLong("camera_change_last_sample", 0L).apply()
                message(if (enabled) "Surveillance des changements d'image activée." else "Surveillance des changements d'image désactivée.")
            }
        })
        root.addView(cameraChangeSwitch)
        val cameraAiSwitch = registerPrinterDependent(Switch(this).apply {
            text = "Analyse automatique IA locale (toutes les 10 min pendant l'impression)"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("camera_ai_monitor_enabled", false)
            setOnCheckedChangeListener { button, enabled ->
                if (enabled && (prefs.getString("local_ai_model", "") ?: "").isBlank()) {
                    button.isChecked = false
                    message("Configure d'abord un modèle Ollama compatible vision.")
                    showLocalAiSettings()
                } else {
                    prefs.edit().putBoolean("camera_ai_monitor_enabled", enabled).putLong("camera_ai_last_check", 0L).apply()
                    message(if (enabled) "Analyse visuelle automatique activée. Les alertes restent informatives." else "Analyse visuelle automatique désactivée.")
                }
            }
        })
        root.addView(cameraAiSwitch)
        root.addView(label("Ces deux surveillances nécessitent aussi l'activation des alertes automatiques sur la page Accueil. L'analyse IA est facultative, utilise le serveur Ollama local configuré, peut se tromper et ne commande jamais l'imprimante.", 11f, Color.LTGRAY))
        root.addView(printerAction("Analyser la caméra avec l'IA locale", false) {
            analyzeCameraWithLocalAi()
        })
        root.addView(label("Analyse visuelle ponctuelle par un modèle Ollama compatible vision. Le cliché est transmis uniquement au serveur local configuré ; aucune action automatique sur l'imprimante.", 11f, Color.LTGRAY))
        root.addView(printerAction("Créer un timelapse GIF (2 minutes)", false) {
            createCameraTimelapse()
        })
        root.addView(printerAction("Galerie des captures caméra", false) { showCameraGallery() })
        root.addView(printerAction("Mode nuit : éclairage caméra + enceinte", false) { toggleNightLighting() })
        root.addView(label("Capture un cliché toutes les 10 secondes pendant 2 minutes, puis génère un GIF local à enregistrer où tu veux.", 11f, Color.LTGRAY))
        root = pages.getValue("Impression")
        root.addView(label("ENVOI D'UN FICHIER", 15f, Color.CYAN, true))
        root.addView(gap(12))
        root.addView(label("IMPRESSION", 15f, Color.CYAN, true))

        root.addView(printerAction("Envoyer un G-code à la Kobra X", true) {
            chooseFile()
        })
        root.addView(
            label(
                "Envoi via l’API OctoPrint de l’intégration Anycubic dans Home Assistant. Le fichier doit être déjà tranché pour la Kobra X.",
                12f,
                Color.LTGRAY
            )
        )

        root = pages.getValue("Slicer")
        root.addView(label("TRANCHAGE & BIBLIOTHÈQUE", 15f, Color.CYAN, true))
        root.addView(gap(8))
        root.addView(action("✂ Trancher un STL / 3MF sur le Raspberry Pi", true) {
            showSlicerSettings()
        })
        root.addView(label("Le modèle est tranché sur le Pi 5 avec OrcaSlicer. Le G-code peut ensuite être enregistré sur le téléphone.", 12f, Color.LTGRAY))
        root.addView(action("Historique des tranchages", false) {
            showSliceHistory()
        })
        root.addView(action("Gestion des bobines et du stock de filament", false) { showFilamentInventory() })
        root.addView(action("File d’attente des G-code", false) { showPrintQueue() })
        root.addView(action("Analyser un fichier G-code", false) {
            pickGcodeForAnalysis()
        })
        root.addView(action("Visualiser un G-code couche par couche", false) {
            pickGcodeForPreview()
        })
        root.addView(action("Bibliothèque locale STL / 3MF / G-code", false) {
            showLocalLibrary()
        })
        root.addView(action("Historique des modèles consultés", false) {
            showModelHistory()
        })

        root.addView(action("Configurer l'assistant IA local", false) {
            showLocalAiSettings()
        })
        root.addView(label("Analyse locale : durée estimée, couches, mouvements, filament, changements et contrôles syntaxiques simples. Aucun transfert vers l’imprimante.", 12f, Color.LTGRAY))

        root = pages.getValue("Impression")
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
            addView(printerAction("Vitesse silencieuse", false) {
                selectSpeed("silent")
            }, weight())

            addView(printerAction("Standard", false) {
                selectSpeed("standard")
            }, weight())

            addView(printerAction("Sport", false) {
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
        root = pages.getValue("Accueil")
        val startupPage = prefs.getString("startup_page", "Accueil") ?: "Accueil"
        showPage(if (startupPage in visiblePageNames) startupPage else "Accueil")
    }

    private fun showCustomProfileComparison() {
        val profiles = try { org.json.JSONArray(prefs.getString("custom_slicer_profiles", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
        val items = (0 until profiles.length()).mapNotNull { profiles.optJSONObject(it) }
        if (items.size < 2) { message("Enregistre au moins deux profils personnalisés pour les comparer."); return }
        val names = items.map { it.optString("name", "Profil") }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4) }
        val first = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, names); setSelection(0) }
        val second = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, names); setSelection(1) }
        panel.addView(label("Premier profil", 12f, Color.DKGRAY, true)); panel.addView(first)
        panel.addView(label("Second profil", 12f, Color.DKGRAY, true)); panel.addView(second)
        android.app.AlertDialog.Builder(this).setTitle("Comparer deux profils").setView(panel)
            .setNegativeButton("Annuler", null).setPositiveButton("Comparer") { _, _ ->
                val left = items[first.selectedItemPosition]
                val right = items[second.selectedItemPosition]
                if (first.selectedItemPosition == second.selectedItemPosition) { message("Choisis deux profils différents."); return@setPositiveButton }
                val keys = listOf("process", "filament", "nozzle_temperature", "bed_temperature", "layer_height", "infill", "infill_pattern", "wall_loops", "top_layers", "bottom_layers", "supports", "support_type", "support_style", "support_angle", "support_on_bed", "support_spacing", "speed_percent")
                val comparison = keys.joinToString("\n") { key ->
                    val label = key.replace('_', ' ').replaceFirstChar { it.uppercase() }
                    val a = left.opt(key)?.toString() ?: "—"
                    val b = right.opt(key)?.toString() ?: "—"
                    "$label : $a  |  $b"
                }
                android.app.AlertDialog.Builder(this).setTitle(names[first.selectedItemPosition] + " / " + names[second.selectedItemPosition])
                    .setMessage(comparison).setPositiveButton("Fermer", null).show()
            }.show()
    }
    private fun showProfileBackupMenu() {
        android.app.AlertDialog.Builder(this).setTitle("Sauvegarde des profils")
            .setItems(arrayOf("Exporter une sauvegarde chiffrée", "Importer une sauvegarde chiffrée")) { _, choice ->
                if (choice == 0) requestProfileBackupPassword(true) else {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "application/octet-stream"; addCategory(Intent.CATEGORY_OPENABLE) }
                    startActivityForResult(intent, 50)
                }
            }.setNegativeButton("Fermer", null).show()
    }

    private fun requestProfileBackupPassword(export: Boolean, uri: android.net.Uri? = null) {
        val input = EditText(this).apply { hint = "Mot de passe (10 caractères minimum)"; inputType = textPasswordType() }
        val dialog = android.app.AlertDialog.Builder(this).setTitle(if (export) "Chiffrer la sauvegarde" else "Déchiffrer la sauvegarde")
            .setMessage("Le mot de passe protège les jetons Home Assistant et slicer. Il ne peut pas être récupéré.")
            .setView(input).setNegativeButton("Annuler", null).setPositiveButton("Continuer", null).create()
        dialog.setOnShowListener { dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val password = input.text.toString().toCharArray()
            if (password.size < 10) { message("Mot de passe trop court : 10 caractères minimum."); return@setOnClickListener }
            dialog.dismiss()
            if (export) {
                pendingProfileBackupPassword?.fill(0.toChar())
                pendingProfileBackupPassword = password
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, "KX_REMOTE_profiles_backup.kxrb")
                }
                startActivityForResult(intent, 49)
            } else if (uri != null) {
                importProfileBackup(uri, password)
            } else password.fill(0.toChar())
        } }
        dialog.show()
    }

    private fun showImportBackupPassword(uri: android.net.Uri) { requestProfileBackupPassword(false, uri) }

    private fun importProfileBackup(uri: android.net.Uri, password: CharArray) {
        message("Vérification et déchiffrement de la sauvegarde…")
        thread {
            try {
                val encrypted = contentResolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 600 * 1024) throw IOException("Sauvegarde supérieure à 600 Ko.")
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: throw IOException("Fichier inaccessible.")
                val plain = ProfileBackup.decrypt(encrypted, password)
                val backup = JSONObject(String(plain, Charsets.UTF_8))
                val backupFormat = backup.optString("format")
                if (backupFormat !in setOf("kxremote-profile-backup-v1", "kxremote-profile-backup-v2")) throw IOException("Version de sauvegarde non reconnue.")
                val profiles = backup.optJSONArray("printer_profiles") ?: throw IOException("Profils absents de la sauvegarde.")
                if (profiles.length() > 12) throw IOException("La sauvegarde contient plus de 12 profils.")
                for (i in 0 until profiles.length()) {
                    val profile = profiles.optJSONObject(i) ?: throw IOException("Profil invalide.")
                    val name = profile.optString("name").trim()
                    val ha = profile.optString("ha_host").trim().trimEnd('/')
                    val haToken = profile.optString("ha_token")
                    val slicer = profile.optString("slicer_url").trim().trimEnd('/')
                    if (name.isBlank() || !isAllowedHomeAssistantUrl(ha) || haToken.isBlank()) throw IOException("Profil ${i + 1} invalide : configuration Home Assistant.")
                    if ((slicer.isNotBlank() && !isAllowedSlicerUrl(slicer))) throw IOException("Profil ${i + 1} invalide : configuration slicer.")
                }
                val inventory = backup.optJSONArray("filament_inventory") ?: JSONArray()
                val appData = backup.optJSONObject("app_data") ?: JSONObject()
                val transformData = backup.optJSONArray("transform_history") ?: JSONArray()
                val categories = arrayOf(
                    "Profils imprimantes et connexions",
                    "Stock de filaments",
                    "Projets et accessoires",
                    "Fiches techniques, coûts et comparaisons",
                    "Historique d'impression et télémétrie",
                    "Historique des transformations 3D"
                )
                runOnUiThread {
                    val selected = BooleanArray(categories.size) { true }
                    android.app.AlertDialog.Builder(this).setTitle("Restaurer une sauvegarde")
                        .setMessage("Choisis les catégories à restaurer. Les catégories non cochées resteront inchangées sur le téléphone.")
                        .setMultiChoiceItems(categories, selected) { _, which, checked -> selected[which] = checked }
                        .setNegativeButton("Annuler", null).setPositiveButton("Restaurer la sélection") { _, _ ->
                            if (!selected.any { it }) {
                                message("Aucune catégorie sélectionnée.")
                                return@setPositiveButton
                            }
                            val edit = prefs.edit()
                            if (selected[0]) {
                                edit.putString("printer_profiles", profiles.toString())
                                    .putString("active_printer_profile", backup.optString("active_printer_profile"))
                                    .putString("monitor_connection_epoch", java.util.UUID.randomUUID().toString())
                                    .putString("host", backup.optString("host"))
                                    .putString("token", backup.optString("token"))
                                    .putString("slicer_url", backup.optString("slicer_url"))
                                                        host = backup.optString("host", host)
                            }
                            if (selected[1]) edit.putString("filament_inventory", inventory.toString())
                            if (selected[2]) {
                                listOf("anyremote_projects_v1", "anyremote_accessories_v1").forEach { key ->
                                    if (appData.has(key)) edit.putString(key, appData.optString(key, "[]"))
                                }
                            }
                            if (selected[3]) {
                                val keys = appData.keys()
                                while (keys.hasNext()) {
                                    val key = keys.next()
                                    if (key.startsWith("printer_specs_v1_") || key in setOf("print_cost_estimates_v1", "print_time_comparisons_v1")) {
                                        edit.putString(key, appData.optString(key, "{}"))
                                    }
                                }
                            }
                            if (selected[4]) {
                                listOf("printer_event_history", "printer_telemetry_history").forEach { key ->
                                    if (appData.has(key)) edit.putString(key, appData.optString(key, "[]"))
                                }
                            }
                            edit.apply()
                            if (selected[5] && backup.has("transform_history")) {
                                getSharedPreferences("anyremote_model_transform_history", MODE_PRIVATE).edit()
                                    .putString("items", transformData.toString()).apply()
                            }
                            buildUi(); refresh()
                            message("Catégories sélectionnées restaurées. Vérifie les connexions et les données restaurées.")
                        }.show()
                }
            } catch (e: Exception) { runOnUiThread { message("Import impossible : ${e.message}") } }
            finally { password.fill(0.toChar()) }
        }
    }
    private fun showHomeAssistantConfigDialog() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4) }
        val address = EditText(this).apply { hint = "Adresse Home Assistant"; setSingleLine(true); setText(host) }
        val token = EditText(this).apply { hint = "Jeton longue durée Home Assistant"; inputType = textPasswordType(); setText(prefs.getString("token", "")) }
        panel.addView(label("Adresse privée ou Tailscale (port 80)", 12f, Color.DKGRAY, true)); panel.addView(address)
        panel.addView(label("Jeton HA — conservé chiffré sur le téléphone", 12f, Color.DKGRAY, true)); panel.addView(token)
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Configurer Home Assistant")
            .setView(panel).setNegativeButton("Annuler", null).setPositiveButton("Enregistrer", null).create()
        dialog.setOnShowListener { dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val newHost = address.text.toString().trim().trimEnd('/')
            val newToken = token.text.toString().trim()
            if (!isAllowedHomeAssistantUrl(newHost) || newToken.isBlank()) {
                message("Adresse refusée ou jeton HA manquant. Utilise une adresse privée/Tailscale valide.")
                return@setOnClickListener
            }
            host = newHost
            hostInput.setText(newHost)
            tokenInput.setText(newToken)
            prefs.edit().putString("host", newHost).putString("token", newToken).putString("monitor_connection_epoch", java.util.UUID.randomUUID().toString()).apply()
            syncActivePrinterProfileConnection(newHost, newToken)
            dialog.dismiss()
            refresh()
            message("Configuration Home Assistant enregistrée et profil actif synchronisé.")
        } }
        dialog.show()
    }
    private fun showConfigurationAssistant() {
        val haOk = isAllowedHomeAssistantUrl(host) && (prefs.getString("token", "") ?: "").isNotBlank()
        val slicerUrl = (prefs.getString("slicer_url", "") ?: "").trim()
                val slicerOk = slicerUrl.isNotBlank() && isAllowedSlicerUrl(slicerUrl) && haOk
        val profiles = try { org.json.JSONArray(prefs.getString("printer_profiles", "[]") ?: "[]").length() } catch (_: Exception) { 0 }
        val inventory = try { org.json.JSONArray(prefs.getString("filament_inventory", "[]") ?: "[]").length() } catch (_: Exception) { 0 }
        val summary = "1. Home Assistant : " + (if (haOk) "configuré" else "à configurer") +
            "\n2. Slicer Raspberry Pi : " + (if (slicerOk) "configuré" else "à configurer") +
            "\n3. Profils imprimantes : " + profiles + " enregistré(s)" +
            "\n4. Bobines filament : " + inventory + " enregistrée(s)" +
            "\n5. Surveillance : " + (if (monitorActive) "activée" else "désactivée") +
            "\n\nLes étapes sont indépendantes. Les identifiants restent dans le stockage chiffré Android."
        android.app.AlertDialog.Builder(this).setTitle("Assistant Any Control").setMessage(summary)
            .setItems(arrayOf("Configurer Home Assistant", "Configurer le slicer", "Gérer les imprimantes", "Gérer le stock filament", "Activer / désactiver la surveillance")) { _, choice ->
                when (choice) {
                    0 -> showHomeAssistantConfigDialog()
                    1 -> showSlicerSettings()
                    2 -> showPrinterProfiles()
                    3 -> showFilamentInventory()
                    4 -> toggleMonitoring()
                }
            }.setNegativeButton("Fermer", null).show()
    }

    private fun showComponentStatus() {
        if (isOfflineMode()) {
            val appVersion = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "inconnue" } catch (_: Exception) { "inconnue" }
            android.app.AlertDialog.Builder(this).setTitle("Centre de mises à jour et composants")
                .setMessage("Application Android : $appVersion\nMode hors ligne activé.\nHome Assistant et le slicer : état non vérifié.\nLes mises à jour automatiques ne sont pas téléchargées par l’application.")
                .setPositiveButton("Fermer", null).show()
            return
        }
        val appVersion = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "inconnue" } catch (_: Exception) { "inconnue" }
        val base = (prefs.getString("slicer_url", "") ?: "").trim().trimEnd('/')
        val token = prefs.getString("token", "") ?: ""
        val haConfigured = isAllowedHomeAssistantUrl(host) && (prefs.getString("token", "") ?: "").isNotBlank()
        val slicerConfigured = base.isNotBlank() && isAllowedSlicerUrl(base) && haConfigured
        val localSummary = "Application Android : $appVersion\nHome Assistant : " + (if (haConfigured) "configuré" else "non configuré") +
            "\nSurveillance : " + (if (monitorActive) "active" else "inactive") +
            "\nSlicer : " + (if (slicerConfigured) "configuré" else "non configuré")
        if (!slicerConfigured) {
            android.app.AlertDialog.Builder(this).setTitle("Centre de mises à jour et composants")
                .setMessage(localSummary + "\n\nVersion de l’add-on : non disponible sans connexion valide.")
                .setPositiveButton("Fermer", null).show()
            return
        }
        message("Lecture de l’état du slicer…")
        thread {
            val details = try {
                val req = Request.Builder().url("$base/health").get().build()
                slicerHttp.newCall(req).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IOException("HTTP " + response.code)
                    val json = JSONObject(raw)
                    val status = json.optJSONObject("profile_status") ?: JSONObject()
                    "\nSlicer : " + (if (json.optBoolean("ok")) "opérationnel" else "dégradé") +
                        "\nMoteur : " + json.optString("engine", "inconnu") +
                        "\nMachine : " + json.optString("machine_profile", "inconnue") +
                        "\nProfils qualité : " + status.optInt("process_count") +
                        "\nProfils filament : " + status.optInt("filament_count") +
                        "\nVersion add-on : " + json.optString("addon_version", "inconnue") +
                        "\nAuto-update : " + when (json.optString("update_status", "unknown")) {
                            "rebuilt" -> "à jour / reconstruction confirmée"
                            "rebuild_pending" -> "mise à jour installée, reconstruction en attente"
                            else -> "état non confirmé"
                        } +
                        (if (json.optLong("updated_at", 0L) > 0L) "\nDernière mise à jour : " +
                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(json.optLong("updated_at") * 1000L)) else "")
                }
            } catch (e: Exception) { "\nSlicer : indisponible (" + (e.message ?: "erreur réseau") + ")" }
            runOnUiThread {
                android.app.AlertDialog.Builder(this).setTitle("Centre de mises à jour et composants")
                    .setMessage(localSummary + details + "\n\nLes mises à jour de l’application restent distribuées via ton workflow Codemagic. Aucun build ni téléchargement automatique n’est lancé ici.")
                    .setPositiveButton("Fermer", null).show()
            }
        }
    }
    private fun toggleNightLighting() {
        val lights = org.json.JSONArray()
            .put("light.salle_a_manger_anycubic_kobra_x_camera_light")
            .put("light.salle_a_manger_anycubic_kobra_x_chamber_light")
        thread {
            try {
                var bothOn = true
                for (i in 0 until lights.length()) {
                    val entity = lights.getString(i)
                    val response = http.newCall(request("/api/states/$entity")).execute()
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IOException("Lecture éclairage HTTP " + response.code)
                    if (JSONObject(raw).optString("state") != "on") bothOn = false
                }
                val service = if (bothOn) "turn_off" else "turn_on"
                runOnUiThread {
                    callService("light", service, JSONObject().put("entity_id", lights))
                    message(if (bothOn) "Éclairage caméra et enceinte désactivé." else "Éclairage caméra et enceinte activé.")
                }
            } catch (e: Exception) { runOnUiThread { message("Mode nuit indisponible : ${e.message}") } }
        }
    }
    private fun showCameraGallery() {
        val directory = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES) ?: filesDir
        val captures = directory.listFiles()?.filter { it.isFile && it.name.startsWith("KobraX_") && it.extension.equals("jpg", true) }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
        if (captures.isEmpty()) { message("Aucune capture caméra enregistrée."); return }
        val labels = captures.map { file ->
            file.name + " · " + android.text.format.Formatter.formatShortFileSize(this, file.length()) +
                " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.lastModified()))
        }.toTypedArray()
        android.app.AlertDialog.Builder(this).setTitle("Galerie caméra (" + captures.size + ")")
            .setItems(labels) { _, index ->
                val file = captures[index]
                val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                if (bitmap == null) { message("Image illisible."); return@setItems }
                val image = android.widget.ImageView(this).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                }
                android.app.AlertDialog.Builder(this).setTitle(file.name).setView(image)
                    .setPositiveButton("Fermer") { _, _ -> if (!bitmap.isRecycled) bitmap.recycle() }
                    .setNeutralButton("Supprimer") { _, _ ->
                        if (file.delete()) message("Capture supprimée.") else message("Suppression impossible.")
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }.show()
            }.setNegativeButton("Fermer", null).show()
    }

    private fun showMultiPrinterOverview() {
        if (isOfflineMode()) { message("Mode hors ligne : vue multi-imprimantes indisponible."); return }
        val profiles = try { org.json.JSONArray(prefs.getString("printer_profiles", "[]") ?: "[]") }
            catch (_: Exception) { org.json.JSONArray() }
        if (profiles.length() == 0) { message("Aucun profil multi-imprimante enregistré."); return }
        message("Interrogation des imprimantes enregistrées…")
        thread {
            val results = java.util.Collections.synchronizedList(mutableListOf<String>())
            val workers = mutableListOf<Thread>()
            for (index in 0 until profiles.length()) {
                val profile = profiles.optJSONObject(index) ?: continue
                val name = profile.optString("name", "Imprimante " + (index + 1)).take(40)
                val base = profile.optString("ha_host").trim().trimEnd('/')
                val token = profile.optString("ha_token")
                workers += thread(start = true) {
                    var line = "$name : indisponible"
                    try {
                        if (!isAllowedHomeAssistantUrl(base) || token.isBlank()) throw IOException("configuration invalide")
                        fun readState(entity: String): String {
                            val req = Request.Builder().url("$base/api/states/$entity")
                                .header("Authorization", "Bearer $token").get().build()
                            http.newCall(req).execute().use { response ->
                                val raw = response.body?.string().orEmpty()
                                if (!response.isSuccessful) throw IOException("HTTP " + response.code)
                                return JSONObject(raw).optString("state", "—")
                            }
                        }
                        val state = readState("sensor.anycubic_kobra_x_status")
                        val percent = readState("sensor.anycubic_kobra_x_progress")
                        line = "$name : $state · $percent %"
                    } catch (e: Exception) { line = "$name : hors ligne (" + (e.message ?: "erreur") + ")" }
                    results.add(line)
                }
            }
            val deadline = System.currentTimeMillis() + 35_000L
            workers.forEach { worker ->
                val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
                if (remaining > 0) worker.join(remaining)
            }
            val report = results.sorted().joinToString("\n").ifBlank { "Aucune réponse des imprimantes." }
            runOnUiThread {
                android.app.AlertDialog.Builder(this).setTitle("Vue globale multi-imprimantes")
                    .setMessage(report + "\n\nVue en lecture seule. Les imprimantes non interrogées dans les 35 secondes peuvent encore répondre en arrière-plan.")
                    .setPositiveButton("Fermer", null).show()
                PrinterHistory.recordEvent(prefs, "multi_status", "Vue multi-imprimantes actualisée.")
            }
        }
    }
    private fun autoAssignQueuedGcode(file: File) {
        if (isOfflineMode()) { message("Mode hors ligne : affectation automatique indisponible."); return }
        val profiles = try { org.json.JSONArray(prefs.getString("printer_profiles", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
        if (profiles.length() == 0) { message("Enregistre plusieurs imprimantes avant l’affectation automatique."); return }
        message("Recherche parallèle d’une imprimante disponible…")
        thread {
            val available = java.util.concurrent.atomic.AtomicReference<JSONObject?>(null)
            val latch = java.util.concurrent.CountDownLatch(profiles.length())
            val quickClient = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
            for (i in 0 until profiles.length()) {
                val profile = profiles.optJSONObject(i)
                if (profile == null) { latch.countDown(); continue }
                thread(start = true) {
                    try {
                        val base = profile.optString("ha_host").trim().trimEnd('/')
                        val token = profile.optString("ha_token")
                        if (isAllowedHomeAssistantUrl(base) && token.isNotBlank()) {
                        fun readState(entity: String): String {
                            val req = Request.Builder().url("$base/api/states/$entity").header("Authorization", "Bearer $token").get().build()
                            quickClient.newCall(req).execute().use { response ->
                                val raw = response.body?.string().orEmpty()
                                if (!response.isSuccessful) throw IOException("HTTP " + response.code)
                                return JSONObject(raw).optString("state", "unknown").lowercase()
                            }
                        }
                        val printing = readState("binary_sensor.anycubic_kobra_x_printing")
                        val status = readState("sensor.anycubic_kobra_x_status")
                        val idleState = status in setOf("idle", "ready", "standby", "finished", "complete", "completed")
                        if (printing == "off" && idleState) available.compareAndSet(null, JSONObject(profile.toString()))
                        }
                    } catch (_: Exception) { /* Unreachable printers are skipped. */ }
                    finally { latch.countDown() }
                }
            }
            latch.await(25, TimeUnit.SECONDS)
            val selected = available.get()
            runOnUiThread {
                if (selected == null) {
                    message("Aucune imprimante libre et joignable détectée dans le délai. Aucun fichier envoyé.")
                } else {
                    val name = selected.optString("name", "Imprimante")
                    android.app.AlertDialog.Builder(this).setTitle("Imprimante disponible détectée")
                        .setMessage("Affectation proposée : " + name + "\nFichier : " + file.name + "\n\nConfirme avant tout envoi. La première couche doit être surveillée.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Envoyer") { _, _ -> sendGcodeFileToProfile(file, selected) }.show()
                }
            }
        }
    }
    private fun sendGcodeFileToProfile(file: File, profile: JSONObject) {
        if (isOfflineMode()) { message("Mode hors ligne : aucun G-code envoyé."); return }
        requestSensitiveCommandAccess { sendGcodeFileToProfileUnlocked(file, profile) }
    }

    private fun sendGcodeFileToProfileUnlocked(file: File, profile: JSONObject) {
        val base = profile.optString("ha_host").trim().trimEnd('/')
        val token = profile.optString("ha_token")
        if (!isAllowedHomeAssistantUrl(base) || token.isBlank()) { message("Configuration de cette imprimante invalide."); return }
        message("Envoi vers " + profile.optString("name") + " via Home Assistant…")
        thread {
            try {
                if (!file.isFile || file.length() !in 1L..(100L * 1024 * 1024) || file.extension.lowercase() !in setOf("gcode", "gco"))
                    throw IOException("Fichier G-code absent, vide ou trop volumineux.")
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file", file.name, file.asRequestBody("application/octet-stream".toMediaType()))
                    .addFormDataPart("select", "true").addFormDataPart("print", "true").build()
                val req = Request.Builder().url("$base/api/files/local").header("Authorization", "Bearer $token")
                    .header("Accept", "application/json").post(body).build()
                http.newCall(req).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IOException("Home Assistant HTTP " + response.code + " : " + raw.take(500))
                }
                PrinterHistory.recordEvent(prefs, "gcode_sent", "G-code " + file.name + " envoyé à " + profile.optString("name") + ".")
                runOnUiThread { message("G-code envoyé à " + profile.optString("name") + ". Surveille la première couche.") }
            } catch (e: Exception) { runOnUiThread { message("Envoi impossible : ${e.message}") } }
        }
    }
    private fun addToPrintQueue(file: File) {
        try {
            val library = libraryDirectory().canonicalFile
            if (file.canonicalFile.parentFile != library || !file.extension.equals("gcode", true) && !file.extension.equals("gc", true)) {
                message("Seuls les G-code de la bibliothèque locale peuvent être mis en file.")
                return
            }
            val queue = try { org.json.JSONArray(prefs.getString("print_queue", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
            if ((0 until queue.length()).any { queue.optString(it).equals(file.name, true) }) { message("Ce G-code est déjà dans la file."); return }
            if (queue.length() >= 50) { message("La file est limitée à 50 G-code."); return }
            queue.put(file.name)
            prefs.edit().putString("print_queue", queue.toString()).apply()
            message("${file.name} ajouté à la file d’attente.")
        } catch (e: Exception) { message("Ajout à la file impossible : ${e.message}") }
    }

    private fun showPrintQueue() {
        val queue = try { org.json.JSONArray(prefs.getString("print_queue", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
        if (queue.length() == 0) { message("La file d’attente est vide. Ajoute des G-code depuis la bibliothèque locale."); return }
        val names = (0 until queue.length()).map { queue.optString(it) }
        val details = names.mapIndexed { index, name ->
            val file = File(libraryDirectory(), name)
            "${index + 1}. $name" + if (file.isFile) " · " + android.text.format.Formatter.formatShortFileSize(this, file.length()) else " · fichier absent"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this).setTitle("File d’attente (" + names.size + ")")
            .setItems(details) { _, selected ->
                val name = names[selected]
                val file = File(libraryDirectory(), name)
                android.app.AlertDialog.Builder(this).setTitle(name)
                    .setItems(arrayOf("Envoyer à l’imprimante active", "Affecter à une imprimante libre", "Retirer de la file")) { _, action ->
                        if (action == 0) {
                            if (!file.isFile || file.parentFile?.canonicalFile != libraryDirectory().canonicalFile) {
                                message("Fichier absent de la bibliothèque. Réimporte-le avant envoi.")
                            } else {
                                android.app.AlertDialog.Builder(this).setTitle("Confirmer l’envoi")
                                    .setMessage("Le G-code sera envoyé à l’imprimante actuellement active via Home Assistant. Vérifie le fichier et surveille le démarrage.")
                                    .setNegativeButton("Annuler", null)
                                    .setPositiveButton("Envoyer") { _, _ -> sendGcodeFile(file) }.show()
                            }
                        } else if (action == 1) {
                            autoAssignQueuedGcode(file)
                        } else {
                            val updated = org.json.JSONArray()
                            for (i in 0 until queue.length()) if (i != selected) updated.put(queue.optString(i))
                            prefs.edit().putString("print_queue", updated.toString()).apply()
                            message("Élément retiré de la file.")
                        }
                    }.setNegativeButton("Fermer", null).show()
            }.setNegativeButton("Fermer", null)
            .setNeutralButton("Vider la file") { _, _ -> prefs.edit().remove("print_queue").apply(); message("File d’attente vidée.") }
            .show()
    }
    @Volatile private var aceScanInProgress = false

    private fun scanAceSlotsAndPrompt(force: Boolean = false) {
        if (isOfflineMode() || !isKobraXPrinterSelected()) return
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("ace_last_startup_scan", 0L) < 120_000L) return
        if (aceScanInProgress) return
        aceScanInProgress = true
        prefs.edit().putLong("ace_last_startup_scan", now).apply()
        thread {
            val unknown = mutableListOf<JSONObject>()
            try {
                for (slot in 1..4) {
                    http.newCall(request("/api/states/sensor.multi_color_unit_slot_$slot")).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        if (!response.isSuccessful) return@use
                        val payload = JSONObject(raw)
                        val state = payload.optString("state", "").lowercase()
                        if (state == "unavailable" || state == "unknown") return@use
                        val attributes = payload.optJSONObject("attributes") ?: return@use
                        val material = attributes.optString("material", "").trim()
                        val color = attributes.optString("color", "").trim()
                        if (material.isBlank() && color.isBlank()) return@use
                        val identity = material.lowercase(java.util.Locale.ROOT) + "|" + color.lowercase(java.util.Locale.ROOT)
                        val confirmedKey = "ace_slot_confirmed_identity_$slot"
                        val registeredKey = "ace_slot_inventory_registered_$slot"
                        val confirmed = prefs.getString(confirmedKey, null)
                        val registered = prefs.getBoolean(registeredKey, false)
                        if (confirmed == null) {
                            // Première initialisation : le stock de l'application est vide.
                            // Toute bobine déjà chargée doit être proposée à l'enregistrement.
                            unknown.add(JSONObject().put("slot", slot).put("material", material)
                                .put("color", color).put("identity", identity))
                        } else if (identity != confirmed) {
                            // Une identité différente dans le même emplacement indique un remplacement.
                            unknown.add(JSONObject().put("slot", slot).put("material", material)
                                .put("color", color).put("identity", identity))
                        } else if (!registered) {
                            // Migration depuis les versions qui mémorisaient l'identité sans confirmer
                            // l'ajout au stock : un poids HA positif indique un stock déjà renseigné.
                            val weightState = try {
                                http.newCall(request("/api/states/input_number.bobine_ace_emplacement_${slot}_restant"))
                                    .execute().use { weightResponse ->
                                        if (!weightResponse.isSuccessful) null
                                        else JSONObject(weightResponse.body?.string().orEmpty())
                                            .optString("state").toDoubleOrNull()
                                    }
                            } catch (_: Exception) { null }
                            if (weightState != null && weightState > 0.0) {
                                prefs.edit().putBoolean(registeredKey, true).apply()
                            } else {
                                unknown.add(JSONObject().put("slot", slot).put("material", material)
                                    .put("color", color).put("identity", identity))
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // A failed scan must not erase known spools or change their weights.
            } finally {
                runOnUiThread {
                    aceScanInProgress = false
                    if (unknown.isNotEmpty() && !isFinishing && !isDestroyed) presentAceSpoolPrompts(unknown, 0)
                }
            }
        }
    }

    private fun presentAceSpoolPrompts(spools: List<JSONObject>, index: Int) {
        if (index >= spools.size || isFinishing || isDestroyed) return
        val spool = spools[index]
        val slot = spool.optInt("slot")
        val material = spool.optString("material").ifBlank { "Matière inconnue" }
        val color = spool.optString("color").ifBlank { "Couleur inconnue" }
        android.app.AlertDialog.Builder(this)
            .setTitle("Nouvelle bobine détectée · ACE $slot")
            .setMessage("$material · $color\n\nCette bobine n'est pas encore enregistrée dans le stock. Comment veux-tu l'ajouter ?")
            .setPositiveButton("Bobine neuve · 1 000 g") { _, _ -> saveAceSpoolWeight(spool, 1000.0, spools, index) }
            .setNeutralButton("Saisir le poids restant") { _, _ -> showAceSpoolWeightEntry(spool, spools, index) }
            .setNegativeButton("Plus tard") { _, _ -> presentAceSpoolPrompts(spools, index + 1) }
            .setOnCancelListener { presentAceSpoolPrompts(spools, index + 1) }
            .show()
    }

    private fun showAceSpoolWeightEntry(spool: JSONObject, spools: List<JSONObject>, index: Int) {
        val input = EditText(this).apply {
            hint = "Poids restant en grammes"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
        }
        val slot = spool.optInt("slot")
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Poids restant · ACE $slot")
            .setMessage("Indique le poids réellement présent sur cette bobine, en grammes.")
            .setView(input)
            .setNegativeButton("Annuler") { _, _ -> presentAceSpoolPrompts(spools, index + 1) }
            .setPositiveButton("Enregistrer", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val grams = input.text.toString().trim().replace(',', '.').toDoubleOrNull()
                if (grams == null || !grams.isFinite() || grams < 0.0 || grams > 5000.0) {
                    message("Entre un poids valide compris entre 0 et 5 000 g.")
                    return@setOnClickListener
                }
                dialog.dismiss()
                saveAceSpoolWeight(spool, grams, spools, index)
            }
        }
        dialog.show()
    }

    private fun saveAceSpoolWeight(spool: JSONObject, grams: Double, spools: List<JSONObject>, index: Int) {
        val slot = spool.optInt("slot")
        thread {
            try {
                val body = JSONObject().put("entity_id", "input_number.bobine_ace_emplacement_${slot}_restant")
                    .put("value", grams).toString().toRequestBody("application/json".toMediaType())
                http.newCall(request("/api/services/input_number/set_value", "POST", body, "application/json"))
                    .execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException("Home Assistant ${response.code}: ${raw.take(180)}")
                    }
                prefs.edit()
                    .putString("ace_slot_confirmed_identity_${slot}", spool.optString("identity"))
                    .putBoolean("ace_slot_inventory_registered_${slot}", true)
                    .apply()
                val cache = try { JSONObject(prefs.getString("ace_slot_cache", "{}") ?: "{}") }
                    catch (_: Exception) { JSONObject() }
                cache.put(slot.toString(), JSONObject().put("slot", slot)
                    .put("material", spool.optString("material")).put("color", spool.optString("color"))
                    .put("remaining_g", grams))
                prefs.edit().putString("ace_slot_cache", cache.toString()).apply()
                runOnUiThread {
                    message("Bobine ACE $slot ajoutée au stock : ${String.format(java.util.Locale.FRANCE, "%.1f", grams)} g.")
                    presentAceSpoolPrompts(spools, index + 1)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    message("Impossible d'enregistrer la bobine ACE $slot dans Home Assistant : ${e.message ?: "erreur inconnue"}.")
                    presentAceSpoolPrompts(spools, index + 1)
                }
            }
        }
    }


    private fun archiveSpoolTag(raw: JSONObject) {
        try {
            val archive = try { JSONArray(prefs.getString("spool_tag_archive", "[]") ?: "[]") }
                catch (_: Exception) { JSONArray() }
            val entry = JSONObject(raw.toString())
            if (entry.toString().toByteArray(Charsets.UTF_8).size > 48 * 1024) {
                entry.put("archive_note", "Capture tronquée : limite par étiquette atteinte.")
                entry.remove("mifare_ultralight")
                entry.remove("nfc_v")
            }
            val updated = JSONArray().put(entry)
            for (i in 0 until archive.length()) {
                if (updated.length() >= 100) break
                updated.put(archive.getJSONObject(i))
            }
            prefs.edit().putString("spool_tag_archive", updated.toString()).apply()
        } catch (e: Exception) {
            runOnUiThread {
                message("Lecture effectuée, mais archivage impossible : " + (e.message ?: "stockage indisponible"))
            }
        }
    }

    private fun showSpoolTagArchive() {
        val archive = try { JSONArray(prefs.getString("spool_tag_archive", "[]") ?: "[]") }
            catch (_: Exception) { JSONArray() }
        if (archive.length() == 0) {
            message("Aucune étiquette enregistrée pour le moment.")
            return
        }
        val labels = Array(archive.length()) { index ->
            val item = archive.getJSONObject(index)
            val date = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE)
                .format(java.util.Date(item.optLong("captured_at")))
            date + " · " + item.optString("uid").ifBlank { "sans UID" } + " · " +
                (item.optJSONArray("technologies")?.join(", ") ?: item.optString("transport", "USB"))
        }
        android.app.AlertDialog.Builder(this).setTitle("Archives d'étiquettes · " + archive.length())
            .setItems(labels) { _, which ->
                val raw = archive.getJSONObject(which).toString(2)
                val view = TextView(this).apply {
                    text = raw
                    textSize = 11f
                    setTextIsSelectable(true)
                    setPadding(20, 12, 20, 12)
                }
                android.app.AlertDialog.Builder(this).setTitle("Données brutes conservées")
                    .setView(ScrollView(this).apply { addView(view) })
                    .setPositiveButton("Copier") { _, _ ->
                        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Données brutes étiquette", raw))
                        message("Données brutes copiées.")
                    }.setNegativeButton("Fermer", null).show()
            }.setNegativeButton("Fermer", null).show()
    }

    private fun showNfcSpoolReader(onDecoded: (JSONObject) -> Unit) {
        val input = EditText(this).apply {
            hint = "Données brutes transmises par le lecteur USB-C (mode clavier)"
            textSize = 14f
            minLines = 2
            maxLines = 5
            showSoftInputOnFocus = false
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val adapter = nfcAdapter
        val nfcStatus = when {
            adapter == null -> "NFC intégré : non disponible sur cet appareil."
            !adapter.isEnabled -> "NFC intégré : présent mais désactivé dans les réglages Android."
            else -> "NFC intégré : prêt. Approche une étiquette du téléphone."
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 4)
            addView(label(nfcStatus, 12f, Color.LTGRAY))
            addView(label("Lecture multi-technologies : NFC-A, NFC-B, NFC-F et NFC-V / ISO15693. Les données accessibles sont archivées même sans décodeur. Les secteurs protégés ne sont pas forcés.", 11f, Color.LTGRAY))
            addView(label("Lecteur externe : clavier HID pour les dumps texte, ou CCID pour les étiquettes NFC Type 4 / ISO-DEP. UHF EPC et les lecteurs propriétaires nécessitent leur protocole matériel.", 11f, Color.LTGRAY))
            addView(Button(this@MainActivity).apply { text = "Détecter un lecteur USB CCID"; setOnClickListener { startUsbCcidScan(onDecoded) } })
            addView(input)
        }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Lire une étiquette de bobine")
            .setView(panel).setPositiveButton("Conserver les données USB", null)
            .setNeutralButton("Archives", null).setNegativeButton("Fermer", null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener { showSpoolTagArchive() }
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val rawText = input.text.toString()
                val decoded = parseUsbSpoolPayload(rawText)
                if (decoded == null) {
                    message("Aucune donnée reçue du lecteur USB.")
                } else {
                    val raw = JSONObject().put("schema", 1).put("captured_at", System.currentTimeMillis())
                        .put("transport", "USB HID").put("raw_text", rawText)
                    archiveSpoolTag(raw)
                    decoded.put("archive_saved", true).put("raw_archive_json", raw.toString())
                    dialog.dismiss()
                    onDecoded(decoded)
                }
            }
        }
        dialog.setOnDismissListener { stopNfcReader() }
        dialog.show()
        input.requestFocus()
        if (adapter != null && adapter.isEnabled) {
            try {
                val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                    NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
                    NfcAdapter.FLAG_READER_NFC_BARCODE
                adapter.enableReaderMode(this, { tag ->
                    val result = try { SpoolTagReader.read(tag, this) } catch (e: Exception) {
                        val uid = tag.id?.joinToString("") { "%02X".format(it) }.orEmpty()
                        JSONObject().put("data", JSONObject().put("format", "Étiquette NFC non décodée").put("uid", uid))
                            .put("raw", JSONObject().put("captured_at", System.currentTimeMillis())
                                .put("uid", uid).put("read_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture impossible")))
                    }
                    val raw = result.optJSONObject("raw") ?: JSONObject()
                    archiveSpoolTag(raw)
                    val decoded = result.optJSONObject("data") ?: JSONObject().put("format", "Étiquette NFC non décodée")
                    decoded.put("archive_saved", true).put("raw_archive_json", raw.toString())
                    runOnUiThread {
                        stopNfcReader()
                        if (dialog.isShowing) dialog.dismiss()
                        onDecoded(decoded)
                    }
                }, flags, null)
                nfcReaderActive = true
            } catch (e: Exception) {
                message("Impossible d'activer le lecteur NFC : " + (e.message ?: "erreur Android"))
            }
        }
    }

    private fun startUsbCcidScan(onDecoded: (JSONObject) -> Unit) {
        stopNfcReader()
        val manager = getSystemService(USB_SERVICE) as android.hardware.usb.UsbManager
        val candidates = UsbCcidReader.candidates(manager)
        if (candidates.isEmpty()) {
            message("Aucun lecteur USB CCID détecté. Vérifie le câble OTG et que le lecteur expose une interface USB Smart Card (classe 0x0B).")
            return
        }
        val labels = candidates.map { candidate ->
            val device = candidate.device
            (device.manufacturerName ?: "Lecteur USB") + " · " +
                (device.productName ?: device.deviceName) + " (VID " +
                "%04X".format(device.vendorId) + " / PID " + "%04X".format(device.productId) + ")"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this).setTitle("Choisir le lecteur CCID")
            .setItems(labels) { _, index ->
                val candidate = candidates[index]
                fun performRead() {
                    thread {
                        try {
                            val transport = UsbCcidReader.readNdef(manager, candidate)
                            val encoded = transport.optString("ndef_message_base64")
                            val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                            val result = SpoolTagReader.decodeNdefMessageBytes(bytes, this)
                            val raw = result.optJSONObject("raw") ?: JSONObject()
                            raw.put("usb_ccid", transport)
                            raw.put("transport", "USB CCID / ISO-DEP")
                            archiveSpoolTag(raw)
                            val decoded = result.optJSONObject("data") ?: JSONObject().put("format", "NDEF Type 4 non décodé")
                            decoded.put("archive_saved", true).put("raw_archive_json", raw.toString())
                            runOnUiThread { onDecoded(decoded) }
                        } catch (e: Exception) {
                            val failedRaw = JSONObject().put("schema", 1)
                                .put("captured_at", System.currentTimeMillis())
                                .put("transport", "USB CCID")
                                .put("device_name", candidate.device.deviceName)
                                .put("vendor_id", candidate.device.vendorId)
                                .put("product_id", candidate.device.productId)
                                .put("read_error", e.javaClass.simpleName + ": " + (e.message ?: "lecture impossible"))
                            archiveSpoolTag(failedRaw)
                            runOnUiThread { message("Lecture CCID impossible. L'erreur et l'identité du lecteur ont été archivées : " + (e.message ?: e.javaClass.simpleName)) }
                        }
                    }
                }
                if (manager.hasPermission(candidate.device)) {
                    performRead()
                } else {
                    val action = packageName + ".USB_CCID_PERMISSION"
                    val filter = android.content.IntentFilter(action)
                    val receiver = object : android.content.BroadcastReceiver() {
                        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                            try { unregisterReceiver(this) } catch (_: Exception) { }
                            @Suppress("DEPRECATION")
                            val grantedDevice = intent.getParcelableExtra<android.hardware.usb.UsbDevice>(android.hardware.usb.UsbManager.EXTRA_DEVICE)
                            if (intent.getBooleanExtra(android.hardware.usb.UsbManager.EXTRA_PERMISSION_GRANTED, false) &&
                                (grantedDevice?.deviceId == candidate.device.deviceId)) performRead()
                            else message("Autorisation USB refusée pour ce lecteur.")
                        }
                    }
                    if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
                    else registerReceiver(receiver, filter)
                    val pending = android.app.PendingIntent.getBroadcast(
                        this, candidate.device.deviceId,
                        android.content.Intent(action).setPackage(packageName),
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                            (if (Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
                    )
                    manager.requestPermission(candidate.device, pending)
                }
            }.setNegativeButton("Annuler", null).show()
    }

    private fun stopNfcReader() {
        if (!nfcReaderActive) return
        try { nfcAdapter?.disableReaderMode(this) } catch (_: Exception) { }
        nfcReaderActive = false
    }

    private fun parseUsbSpoolPayload(raw: String): JSONObject? {
        if (raw.isBlank()) return null
        val result = JSONObject().put("format", "USB HID · données brutes")
            .put("brand", "").put("sku", "").put("material", "").put("color", "")
            .put("weight_g", JSONObject.NULL).put("raw", raw)
        try {
            val json = JSONObject(raw)
            result.put("format", json.optString("format", "USB HID · JSON"))
                .put("brand", json.optString("brand", json.optString("manufacturer")))
                .put("sku", json.optString("sku", json.optString("SKU")))
                .put("material", json.optString("material", json.optString("type")))
                .put("color", json.optString("color"))
                .put("weight_g", json.opt("weight_g") ?: json.opt("weight") ?: JSONObject.NULL)
            return result
        } catch (_: Exception) { }
        val rawTrimmed = raw.trim()
        val hasEpcPrefix = rawTrimmed.startsWith("EPC:", true) || rawTrimmed.startsWith("EPC=", true)
        val compactHex = rawTrimmed.replace(Regex("(?i)^(EPC|NFC|RAW)[:=]"), "")
            .trim().removePrefix("0x").removePrefix("0X").replace(Regex("[\\s:-]"), "")
        if (compactHex.length in 288..8192 && compactHex.length % 2 == 0 &&
            compactHex.matches(Regex("(?i)[0-9a-f]+"))) {
            val bytes = ByteArray(compactHex.length / 2) { compactHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            val memory = if (bytes.size == 144) ByteArray(160).also { System.arraycopy(bytes, 0, it, 16, bytes.size) } else bytes
            val decoded = SpoolTagReader.decodeRawMemory(memory, this)
            if (decoded != null) {
                decoded.put("raw", raw)
                return decoded
            }
        }
        if (compactHex.matches(Regex("(?i)[0-9a-f]{64}"))) {
            val bytes = ByteArray(32) { compactHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            val manufacturer = bytes.sliceArray(1..4).joinToString("") { "%02X".format(it) }
            if ((bytes[0].toInt() and 0xFF) == 0x36 && manufacturer == "EEEEEEEE") {
                val materialCode = bytes.sliceArray(7..10).joinToString("") { "%02X".format(it) }
                val materials = mapOf(
                    "00807665" to "PLA", "80698471" to "PETG", "00656683" to "ABS",
                    "00848085" to "TPU", "00008065" to "PA", "00678069" to "CPE",
                    "00008067" to "PC", "00808665" to "PVA", "00658365" to "ASA"
                )
                val subtype = String(bytes, 11, 4, Charsets.US_ASCII).trim('\u0000', ' ')
                val color = "#%02X%02X%02X".format(bytes[15].toInt() and 0xFF, bytes[16].toInt() and 0xFF, bytes[17].toInt() and 0xFF)
                val diameter = ((bytes[18].toInt() and 0xFF) shl 8) or (bytes[19].toInt() and 0xFF)
                val weight = ((bytes[20].toInt() and 0xFF) shl 8) or (bytes[21].toInt() and 0xFF)
                result.put("format", "ELEGOO EPC-256 · UHF")
                    .put("brand", "ELEGOO")
                    .put("material", (materials[materialCode] ?: ("Code " + materialCode)) + if (subtype.isBlank()) "" else "-" + subtype)
                    .put("color", color)
                    .put("raw_epc_hex", compactHex.uppercase(java.util.Locale.ROOT))
                if (diameter in 50..500) result.put("diameter_mm", diameter / 100.0)
                if (weight in 1..20000) result.put("nominal_weight_g", weight)
                return result
            }
        }
        if (hasEpcPrefix && compactHex.length in 24..128 && compactHex.length % 4 == 0 &&
            compactHex.matches(Regex("(?i)[0-9a-f]+"))) {
            return result.put("format", "UHF RFID · EPC Gen2 brut")
                .put("epc_hex", compactHex.uppercase(java.util.Locale.ROOT))
                .put("epc_bit_length", compactHex.length * 4)
        }
        val creality = Regex("^([0-9A-Fa-f]{3})\\s*(\\d{5})\\s*([0-9A-Fa-f]{4})\\s*([0-9A-Fa-f]{5})\\s*#?([0-9A-Fa-f]{6})\\s*([0-9A-Fa-f]{5})\\s*([0-9A-Fa-f]{18})$")
            .matchEntire(raw.trim())
        if (creality != null) {
            val parts = creality.groupValues
            return result.put("format", "Creality CFS RFID")
                .put("brand", "Creality")
                .put("sku", parts[4])
                .put("color", "#" + parts[5].uppercase(java.util.Locale.ROOT))
                .put("batch", parts[1])
                .put("production_date_code", parts[2])
                .put("supplier_code", parts[3])
                .put("spool_id", parts[6])
        }
        val fields = linkedMapOf<String, String>()
        raw.split(Regex("[;,&\n\\r]")).forEach { part ->
            val pair = part.split("=", ":", limit = 2)
            if (pair.size == 2) fields[pair[0].trim().lowercase(java.util.Locale.ROOT)] = pair[1].trim()
        }
        result.put("brand", fields["brand"] ?: fields["manufacturer"] ?: "")
            .put("sku", fields["sku"] ?: "")
            .put("material", fields["material"] ?: fields["type"] ?: "")
            .put("color", fields["color"] ?: "")
            .put("weight_g", fields["weight_g"] ?: fields["weight"] ?: JSONObject.NULL)
        return result
    }

    private fun showDecodedSpoolTag(data: JSONObject, onUse: (() -> Unit)? = null) {
        val weightValue = data.opt("weight_g")?.toString()?.takeUnless { it == "null" } ?: ""
        val weightLabel = if (weightValue.isBlank()) "non indiqué" else weightValue + " g"
        val details = listOf(
            "Format : " + data.optString("format", "inconnu"),
            "Fabricant : " + data.optString("brand").ifBlank { "non indiqué" },
            "Matière : " + data.optString("material").ifBlank { "non indiquée" },
            "Couleur : " + data.optString("color").ifBlank { "non indiquée" },
            "SKU : " + data.optString("sku").ifBlank { "non indiqué" },
            "Poids restant indiqué : " + weightLabel,
            "Poids nominal : " + if (data.has("nominal_weight_g")) data.optString("nominal_weight_g") + " g" else "non indiqué",
            "Matière consommée : " + if (data.has("consumed_weight_g")) data.optString("consumed_weight_g") + " g" else "non indiquée",
            "Diamètre : " + if (data.has("diameter_mm")) data.optString("diameter_mm") + " mm" else "non indiqué",
            "Température buse : " + if (data.has("nozzle_temp_c")) data.optString("nozzle_temp_c") + " °C" else if (data.has("nozzle_temp_min_c")) data.optString("nozzle_temp_min_c") + "–" + data.optString("nozzle_temp_max_c") + " °C" else "non indiquée",
            "Température plateau : " + if (data.has("bed_temp_c")) data.optString("bed_temp_c") + " °C" else if (data.has("bed_temp_min_c")) data.optString("bed_temp_min_c") + "–" + data.optString("bed_temp_max_c") + " °C" else "non indiquée",
            "Séchage : " + if (data.has("drying_temp_c")) data.optString("drying_temp_c") + " °C / " + if (data.has("drying_time_min")) data.optString("drying_time_min") + " min" else data.optString("drying_time_h") + " h" else "non indiqué",
            "Date de fabrication : " + data.optString("manufacture_date").ifBlank { "non indiquée" },
            "Longueur de filament : " + if (data.has("filament_length_m")) data.optString("filament_length_m") + " m" else "non indiquée",
            "Numéro de lot : " + data.optString("serial").ifBlank { data.optString("spool_id").ifBlank { "non indiqué" } },
            "Authenticité : " + if (data.has("signature_verified")) if (data.optBoolean("signature_verified")) "signature vérifiée" else if (data.optBoolean("signature_present")) "signature présente, non vérifiée" else "signature non vérifiée / absente" else "non applicable",
            "UID : " + data.optString("uid").ifBlank { "non fourni" },
            "Données brutes : " + if (data.optBoolean("archive_saved")) "conservées dans les archives" else "non archivées"
        ).joinToString("\n")
        val raw = data.optString("raw_archive_json")
        android.app.AlertDialog.Builder(this).setTitle("Étiquette lue").setMessage(details)
            .setPositiveButton(if (onUse != null && data.optString("material").isNotBlank()) "Préremplir une bobine" else "Copier les informations") { _, _ ->
                if (onUse != null && data.optString("material").isNotBlank()) onUse() else {
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Étiquette filament", details))
                    message("Informations de l'étiquette copiées.")
                }
            }
            .setNeutralButton("Voir données brutes") { _, _ ->
                val rawView = TextView(this).apply {
                    text = raw.ifBlank { data.optString("raw") }
                    textSize = 11f
                    setTextIsSelectable(true)
                    setPadding(20, 12, 20, 12)
                }
                android.app.AlertDialog.Builder(this).setTitle("Capture brute de l'étiquette")
                    .setView(ScrollView(this).apply { addView(rawView) })
                    .setPositiveButton("Copier") { _, _ ->
                        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Capture brute étiquette", rawView.text))
                        message("Capture brute copiée.")
                    }.setNegativeButton("Fermer", null).show()
            }.setNegativeButton("Fermer", null).show()
    }

    @Volatile private var aceInventoryLoadInProgress = false

    private fun showAceFilamentInventory() {
        if (aceInventoryLoadInProgress) {
            message("Le stock ACE est déjà en cours de chargement. Patiente quelques secondes.")
            return
        }
        if (isOfflineMode()) {
            message("Le stock ACE nécessite une connexion à Home Assistant.")
            return
        }
        aceInventoryLoadInProgress = true
        val loading = android.app.ProgressDialog(this).apply {
            setMessage("Lecture des 4 emplacements ACE dans Home Assistant…")
            setCancelable(false)
            show()
        }
        scanAceSlotsAndPrompt(force = true)
        thread {
            try {
                val cache = try {
                    JSONObject(prefs.getString("ace_slot_cache", "{}") ?: "{}")
                } catch (_: Exception) { JSONObject() }
                val slots = mutableListOf<JSONObject>()
                for (slot in 1..4) {
                    val sensorEntity = "sensor.multi_color_unit_slot_$slot"
                    val weightEntity = "input_number.bobine_ace_emplacement_${slot}_restant"
                    val cached = cache.optJSONObject(slot.toString()) ?: JSONObject()
                    var material = cached.optString("material", "")
                    var color = cached.optString("color", "")
                    var remaining = cached.optDouble("remaining_g", -1.0)

                    try {
                        http.newCall(request("/api/states/$sensorEntity")).execute().use { response ->
                            val raw = response.body?.string().orEmpty()
                            if (response.isSuccessful) {
                                val payload = JSONObject(raw)
                                val attributes = payload.optJSONObject("attributes")
                                val newMaterial = attributes?.optString("material", "").orEmpty().trim()
                                val newColor = attributes?.optString("color", "").orEmpty().trim()
                                if (newMaterial.isNotBlank()) material = newMaterial
                                if (newColor.isNotBlank()) color = newColor
                            }
                        }
                    } catch (_: Exception) { }

                    try {
                        http.newCall(request("/api/states/$weightEntity")).execute().use { response ->
                            val raw = response.body?.string().orEmpty()
                            if (response.isSuccessful) {
                                val value = JSONObject(raw).optString("state", "")
                                    .replace(',', '.').toDoubleOrNull()
                                if (value != null && value.isFinite() && value >= 0.0) remaining = value
                            }
                        }
                    } catch (_: Exception) { }

                    val row = JSONObject()
                        .put("slot", slot)
                        .put("material", material)
                        .put("color", color)
                        .put("remaining_g", remaining)
                    slots.add(row)
                    cache.put(slot.toString(), JSONObject(row.toString()))
                }
                prefs.edit().putString("ace_slot_cache", cache.toString()).apply()

                runOnUiThread {
                    val groups = linkedMapOf<String, MutableList<JSONObject>>()
                    for (row in slots) {
                        val material = row.optString("material").trim()
                        val color = row.optString("color").trim()
                        if (material.isBlank() && color.isBlank()) continue
                        val key = material.lowercase(java.util.Locale.ROOT) + "|" + color.lowercase(java.util.Locale.ROOT)
                        groups.getOrPut(key) { mutableListOf() }.add(row)
                    }
                    val report = StringBuilder()
                    var knownTotal = 0.0
                    var knownSlots = 0
                    if (groups.isEmpty()) {
                        report.append("Aucune matière/couleur ACE connue pour le moment. Les dernières informations mémorisées seront réutilisées dès qu'elles auront été détectées.\n\n")
                    } else {
                        report.append("STOCK REGROUPÉ PAR FILAMENT\n")
                        for ((_, group) in groups) {
                            val first = group.first()
                            val material = first.optString("material").ifBlank { "Matière inconnue" }
                            val color = first.optString("color").ifBlank { "Couleur inconnue" }
                            val validWeights = group.map { it.optDouble("remaining_g", -1.0) }.filter { it >= 0.0 }
                            val total = validWeights.sum()
                            knownTotal += total
                            knownSlots += validWeights.size
                            report.append("\n").append(material).append(" · ").append(color)
                                .append("\n").append(String.format(java.util.Locale.FRANCE, "%.1f g au total", total))
                                .append(" · emplacement(s) ")
                                .append(group.joinToString(", ") { it.optInt("slot").toString() })
                                .append("\n")
                        }
                        report.append("\nTOTAL DES STOCKS CONNUS : ")
                            .append(String.format(java.util.Locale.FRANCE, "%.1f g", knownTotal))
                            .append("\n")
                    }
                    report.append("\nDÉTAIL DES 4 EMPLACEMENTS ACE\n")
                    for (row in slots) {
                        val slot = row.optInt("slot")
                        val material = row.optString("material").ifBlank { "Matière inconnue" }
                        val color = row.optString("color").ifBlank { "Couleur inconnue" }
                        val grams = row.optDouble("remaining_g", -1.0)
                        report.append("\nSlot ").append(slot).append(" : ")
                            .append(material).append(" · ").append(color).append(" · ")
                        report.append(if (grams >= 0.0)
                            String.format(java.util.Locale.FRANCE, "%.1f g", grams)
                            else "poids indisponible")
                    }
                    report.append("\n\nLes poids sont lus dans Home Assistant. L'application ne les débite pas : la déduction est effectuée par ton automatisation ACE.")
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Stock filament ACE · $knownSlots/4 poids disponibles")
                        .setMessage(report.toString())
                        .setPositiveButton("Actualiser") { _, _ -> showAceFilamentInventory() }
                        .setNeutralButton("Bobines rangées") { _, _ ->
                            showFilamentInventory(showStoredInventory = true)
                        }
                        .setNegativeButton("Fermer", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    message("Lecture du stock ACE impossible : ${e.message ?: "erreur Home Assistant"}")
                }
            } finally {
                runOnUiThread {
                    loading.dismiss()
                    aceInventoryLoadInProgress = false
                }
            }
        }
    }

    private fun showFilamentInventory(showStoredInventory: Boolean = false) {
        val selectedPrinter = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        if (selectedPrinter.contains("Kobra X", ignoreCase = true) && !showStoredInventory) {
            showAceFilamentInventory()
            return
        }
        fun readInventory(): org.json.JSONArray {
            val items = try { org.json.JSONArray(prefs.getString("filament_inventory", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
            var migrated = false
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                if (item.optString("id").isBlank()) {
                    item.put("id", java.util.UUID.randomUUID().toString())
                    items.put(i, item)
                    migrated = true
                }
            }
            if (migrated) prefs.edit().putString("filament_inventory", items.toString()).apply()
            return items
        }
        fun saveInventory(items: org.json.JSONArray) { prefs.edit().putString("filament_inventory", items.toString()).apply() }
        fun addOrEdit(index: Int? = null, scanned: JSONObject? = null) {
            val items = readInventory()
            val existing = index?.let { items.optJSONObject(it) }
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4) }
            fun field(hintText: String, value: String = "", numeric: Boolean = false): EditText = EditText(this).apply {
                hint = hintText; setSingleLine(true); setText(value)
                if (numeric) inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
            val scannedWeight = scanned?.opt("weight_g")?.toString()?.takeUnless { it == "null" }.orEmpty()
            val scannedBrand = scanned?.optString("brand").orEmpty()
            val name = field("Nom / marque", existing?.optString("name").orEmpty().ifBlank {
                listOf(scannedBrand, scanned?.optString("material").orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
            })
            val spoolCode = field("Repère de cette bobine (ex. PLA blanc n°2)", existing?.optString("spool_code").orEmpty().ifBlank { scanned?.optString("sku").orEmpty() })
            val material = field("Matière (PLA, PETG, TPU…)", existing?.optString("material").orEmpty().ifBlank { scanned?.optString("material").orEmpty() })
            val color = field("Couleur", existing?.optString("color").orEmpty().ifBlank { scanned?.optString("color").orEmpty() })
            val remaining = field("Poids restant en grammes", existing?.opt("remaining_g")?.toString().orEmpty(), true)
            val initial = field("Poids initial de la bobine (g)", (existing?.opt("initial_g") ?: existing?.opt("remaining_g"))?.toString().orEmpty().ifBlank { scannedWeight }, true)
            val diameter = field("Diamètre du filament (mm)", existing?.opt("diameter_mm")?.toString() ?: "1.75", true)
            val slicerProfile = field("Profil filament OrcaSlicer (nom exact, facultatif)", existing?.optString("slicer_profile").orEmpty())
            val price = field("Prix en €/kg", existing?.opt("price_per_kg")?.toString().orEmpty(), true)
            val inputs = listOf(name, spoolCode, material, color, remaining, initial, diameter, slicerProfile, price)
            listOf("Nom / marque", "Repère individuel de la bobine", "Matière", "Couleur", "Stock restant (g)", "Poids initial (g)", "Diamètre (mm)", "Profil OrcaSlicer", "Prix (€/kg)").forEachIndexed { i, title ->
                panel.addView(label(title, 12f, Color.DKGRAY, true))
                panel.addView(inputs[i])
            }
            val dialog = android.app.AlertDialog.Builder(this).setTitle(if (existing == null) "Ajouter une bobine" else "Modifier la bobine")
                .setView(panel).setNegativeButton("Annuler", null).setPositiveButton("Enregistrer", null).create()
            dialog.setOnShowListener { dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = name.text.toString().trim().take(80)
                val grams = remaining.text.toString().trim().replace(',', '.').toFloatOrNull()
                val initialGrams = initial.text.toString().trim().replace(',', '.').toFloatOrNull()
                val diameterMm = diameter.text.toString().trim().replace(',', '.').toFloatOrNull()
                val euros = price.text.toString().trim().replace(',', '.').toFloatOrNull()
                if (title.isBlank() || grams == null || grams !in 0f..20_000f ||
                    initialGrams == null || initialGrams !in 1f..20_000f || grams > initialGrams ||
                    diameterMm == null || diameterMm !in 1f..3f ||
                    euros == null || euros !in 0f..1000f) {
                    message("Vérifie le nom, les poids (stock ≤ poids initial), le diamètre (1–3 mm) et le prix.")
                    return@setOnClickListener
                }
                val item = JSONObject().put("id", existing?.optString("id")?.takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString())
                    .put("name", title).put("spool_code", spoolCode.text.toString().trim().take(60))
                    .put("material", material.text.toString().trim().take(40))
                    .put("color", color.text.toString().trim().take(40))
                    .put("remaining_g", grams.toDouble()).put("initial_g", initialGrams.toDouble())
                    .put("diameter_mm", diameterMm.toDouble())
                    .put("slicer_profile", slicerProfile.text.toString().trim().take(100))
                    .put("price_per_kg", euros.toDouble())
                val updated = org.json.JSONArray()
                for (i in 0 until items.length()) if (i != index) items.optJSONObject(i)?.let { updated.put(it) }
                updated.put(item)
                saveInventory(updated)
                dialog.dismiss()
                message("Bobine enregistrée.")
                showFilamentInventory(showStoredInventory)
            } }
            dialog.show()
        }
        val items = readInventory()
        val activePrinterName = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        val activeSpoolPrefKey = FilamentStockSync.activeSpoolPreferenceKey(activePrinterName)
        val activeSpoolId = prefs.getString(activeSpoolPrefKey, "") ?: ""
        val activeSpool = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .firstOrNull { it.optString("id") == activeSpoolId }
        val usageEntity = prefs.getString("filament_usage_sensor_entity", "sensor.anycubic_kobra_x_filament_used")
            ?: "sensor.anycubic_kobra_x_filament_used"
        val stockSpools = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            .filter { it.optString("id") != activeSpoolId }
        val stockWeight = stockSpools.sumOf { it.optDouble("remaining_g", 0.0).coerceAtLeast(0.0) }
        val activeLabel = activeSpool?.optString("spool_code")?.takeIf { it.isNotBlank() }
            ?: activeSpool?.let { "Bobine …${it.optString("id").takeLast(4)}" }
        val status = if (activeSpool == null) "Aucune bobine chargée dans l'imprimante" else
            "BOBINE CHARGÉE : ${activeSpool.optString("name")} · ${activeLabel} · ${String.format(java.util.Locale.FRANCE, "%.1f g", activeSpool.optDouble("remaining_g"))} restants"
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 4) }
        panel.addView(label(status, 13f, if (activeSpool == null) Color.LTGRAY else Color.GREEN, true))
        panel.addView(label("EN STOCK : ${stockSpools.size} bobine(s) non chargée(s) · ${String.format(java.util.Locale.FRANCE, "%.0f g", stockWeight)} disponibles", 12f, Color.CYAN, true))
        panel.addView(label("Chaque bobine est un exemplaire indépendant, même si plusieurs ont exactement la même marque, matière et couleur. Seule la bobine marquée CHARGÉE est débitée ; les autres restent en stock.", 11f, Color.LTGRAY))
        panel.addView(label("Le stock est déduit à partir des grammes réellement consommés. Active la surveillance en arrière-plan pour une synchronisation automatique ; sinon, utilise « Actualiser les données » pendant l'impression.", 11f, Color.LTGRAY))
        panel.addView(action("Lire une étiquette NFC / lecteur USB-C", false) {
            showNfcSpoolReader { data ->
                showDecodedSpoolTag(data) {
                    addOrEdit(scanned = data)
                }
            }
        })
        panel.addView(action("Consulter les étiquettes et données brutes archivées", false) {
            showSpoolTagArchive()
        })
        panel.addView(action("Configurer le capteur de consommation", false) {
            val input = EditText(this).apply { setSingleLine(true); setText(usageEntity); hint = "sensor.anycubic_kobra_x_filament_used" }
            android.app.AlertDialog.Builder(this).setTitle("Capteur de filament consommé")
                .setMessage("Entité Home Assistant qui mesure les grammes consommés pendant l'impression. Par défaut : sensor.anycubic_kobra_x_filament_used.")
                .setView(input).setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer") { _, _ ->
                    val entity = input.text.toString().trim()
                    if (!entity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) {
                        message("Identifiant d'entité Home Assistant invalide.")
                    } else {
                        prefs.edit().putString("filament_usage_sensor_entity", entity)
                            .remove("filament_sync_last_key").remove("filament_sync_last_g").apply()
                        message("Capteur de consommation enregistré.")
                        showFilamentInventory(showStoredInventory)
                    }
                }.show()
        })
        panel.addView(action("Sélectionner la bobine actuellement chargée", true) {
            val choices = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
            if (choices.isEmpty()) {
                message("Ajoute d'abord une bobine au stock.")
            } else {
                val names = choices.map { item ->
                    item.optString("name") + " · " +
                        (item.optString("spool_code").takeIf { it.isNotBlank() } ?: "Bobine …${item.optString("id").takeLast(4)}") + " · " +
                        String.format(java.util.Locale.FRANCE, "%.0f g", item.optDouble("remaining_g")) +
                        if (item.optString("id") == activeSpoolId) " · CHARGÉE" else " · EN STOCK"
                }.toTypedArray()
                android.app.AlertDialog.Builder(this).setTitle("Quelle bobine est chargée sur $activePrinterName ?")
                    .setItems(names) { _, selected ->
                        val chosen = choices[selected]
                        prefs.edit().putString(activeSpoolPrefKey, chosen.optString("id"))
                            .remove("filament_sync_last_key").remove("filament_sync_last_g").apply()
                        PrinterHistory.recordEvent(prefs, "filament_spool_loaded", "Bobine chargée : ${chosen.optString("name")}.")
                        message("Bobine « ${chosen.optString("name")} » définie comme bobine chargée.")
                        showFilamentInventory(showStoredInventory)
                    }.setNegativeButton("Annuler", null).show()
            }
        })
        if (activeSpool != null) panel.addView(action("Décharger la bobine", false) {
            prefs.edit().remove(activeSpoolPrefKey)
                .remove("filament_sync_last_key").remove("filament_sync_last_g").apply()
            PrinterHistory.recordEvent(prefs, "filament_spool_unloaded", "Bobine déchargée dans l'application.")
            showFilamentInventory(showStoredInventory)
        })
        if (items.length() == 0) {
            panel.addView(label("Aucune bobine enregistrée. Ajoute une bobine pour commencer le suivi du stock.", 12f, Color.LTGRAY))
            android.app.AlertDialog.Builder(this).setTitle("Stock de filament").setView(panel)
                .setNegativeButton("Fermer", null).setPositiveButton("Ajouter") { _, _ -> addOrEdit() }.show()
            return
        }
        val labels = (0 until items.length()).mapNotNull { i -> items.optJSONObject(i)?.let { item ->
            val grams = String.format(java.util.Locale.FRANCE, "%.0f g", item.optDouble("remaining_g"))
            val price = String.format(java.util.Locale.FRANCE, "%.2f €/kg", item.optDouble("price_per_kg"))
            (if (item.optString("id") == activeSpoolId) "● CHARGÉE · " else "EN STOCK · ") +
                "${item.optString("name")} · " +
                (item.optString("spool_code").takeIf { it.isNotBlank() } ?: "Bobine …${item.optString("id").takeLast(4)}") + " · " +
                "${item.optString("material")} · ${item.optString("color")} · " +
                String.format(java.util.Locale.FRANCE, "%.2f mm", item.optDouble("diameter_mm", 1.75)) + " · $grams · $price"
        } }.toTypedArray()
        val listDialog = android.app.AlertDialog.Builder(this).setTitle("Toutes les bobines · ${items.length()} exemplaire(s) · ${stockSpools.size} en stock")
            .setItems(labels) { _, selected ->
                val item = items.optJSONObject(selected) ?: return@setItems
                android.app.AlertDialog.Builder(this).setTitle(item.optString("name"))
                    .setItems(arrayOf("Charger cette bobine", "Modifier", "Utiliser ce prix pour les estimations", "Supprimer")) { _, action ->
                        when (action) {
                            0 -> {
                                prefs.edit().putString(activeSpoolPrefKey, item.optString("id"))
                                    .remove("filament_sync_last_key").remove("filament_sync_last_g").apply()
                                PrinterHistory.recordEvent(prefs, "filament_spool_loaded", "Bobine chargée : ${item.optString("name")}.")
                                message("Bobine « ${item.optString("name")} » définie comme bobine chargée.")
                                showFilamentInventory(showStoredInventory)
                            }
                            1 -> addOrEdit(selected)
                            2 -> {
                                prefs.edit().putFloat("filament_price_per_kg", item.optDouble("price_per_kg", 25.0).toFloat()).apply()
                                message("Prix appliqué aux prochaines estimations de coût.")
                            }
                            3 -> android.app.AlertDialog.Builder(this).setTitle("Supprimer cette bobine ?")
                                .setMessage(item.optString("name")).setNegativeButton("Annuler", null)
                                .setPositiveButton("Supprimer") { _, _ ->
                                    val updated = org.json.JSONArray()
                                    for (i in 0 until items.length()) if (i != selected) items.optJSONObject(i)?.let { updated.put(it) }
                                    saveInventory(updated)
                                    if (item.optString("id") == activeSpoolId) prefs.edit()
                                        .remove(activeSpoolPrefKey).remove("filament_sync_last_key").remove("filament_sync_last_g").apply()
                                    message("Bobine supprimée.")
                                    showFilamentInventory(showStoredInventory)
                                }.show()
                        }
                    }.setNegativeButton("Fermer", null).show()
            }.setNegativeButton("Fermer", null).setPositiveButton("Ajouter une bobine") { _, _ -> addOrEdit() }.create()
        android.app.AlertDialog.Builder(this).setTitle("Bobines chargées et stock")
            .setView(panel).setNegativeButton("Fermer", null)
            .setPositiveButton("Voir / charger une bobine") { _, _ -> listDialog.show() }
            .setNeutralButton("Ajouter un exemplaire") { _, _ -> addOrEdit() }.show()
    }
    private fun estimatedFinishLabel(rawValue: String): String {
        val raw = rawValue.trim().lowercase()
        if (raw.isBlank() || raw in setOf("unknown", "unavailable", "—", "none")) return "—"
        var minutes: Long? = null
        val clock = Regex("^(\\d{1,3}):(\\d{2})(?::(\\d{2}))?$").matchEntire(raw)
        if (clock != null) {
            val first = clock.groupValues[1].toLongOrNull() ?: 0L
            val second = clock.groupValues[2].toLongOrNull() ?: 0L
            val third = clock.groupValues[3].toLongOrNull() ?: 0L
            minutes = if (clock.groupValues[3].isNotEmpty()) first * 60L + second + if (third >= 30) 1 else 0 else first * 60L + second
        } else {
            val hours = Regex("(\\d+)\\s*h").find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val mins = Regex("(\\d+)\\s*(?:min|m)").find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            if (hours > 0 || mins > 0) minutes = hours * 60L + mins
            if (minutes == null) raw.toLongOrNull()?.let { minutes = it }
        }
        val safeMinutes = minutes?.takeIf { it in 0L..100_000L } ?: return "—"
        val now = java.time.LocalDateTime.now()
        val finish = now.plusMinutes(safeMinutes)
        val finishClock = finish.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        val dateLabel = if (finish.toLocalDate() != now.toLocalDate()) " demain" else ""
        val duration = when {
            safeMinutes >= 1440 -> "${safeMinutes / 1440} j ${(safeMinutes % 1440) / 60} h"
            safeMinutes >= 60 -> "${safeMinutes / 60} h ${safeMinutes % 60} min"
            else -> "$safeMinutes min"
        }
        return "$finishClock$dateLabel · dans $duration"
    }
    private fun showPrinterHealth() {
        if (isOfflineMode()) {
            message("Mode hors ligne : diagnostic imprimante indisponible.")
            return
        }
        message("Lecture des capteurs Home Assistant…")
        thread {
            val fields = listOf(
                "État" to ids["État"],
                "Progression" to ids["Progression"],
                "Buse" to ids["Buse"],
                "Plateau" to ids["Plateau"],
                "Temps restant" to ids["Temps restant"],
                "Fichier" to ids["Fichier"]
            )
            val report = StringBuilder("DIAGNOSTIC IMPRIMANTE · HOME ASSISTANT\n")
            var failures = 0
            var printerOffline = false
            fields.forEach { (fieldLabel, entity) ->
                if (printerOffline && fieldLabel != "État") return@forEach
                try {
                    val entityId = entity ?: throw IOException("entité non configurée")
                    http.newCall(request("/api/states/$entityId")).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException("HTTP " + response.code)
                        val json = JSONObject(raw)
                        val value = json.optString("state", "unknown")
                        if (fieldLabel == "État" && value.trim().lowercase(java.util.Locale.ROOT) in
                            setOf("unavailable", "unknown", "offline", "disconnected", "none", "")) {
                            printerOffline = true
                            report.append("État : Éteinte ou hors ligne (imprimante non joignable)\n")
                        } else {
                            report.append(fieldLabel).append(" : ").append(value)
                            val attrs = json.optJSONObject("attributes")
                            if (attrs != null && fieldLabel == "État") {
                                attrs.optString("friendly_name").takeIf { it.isNotBlank() }?.let {
                                    report.append(" (").append(it).append(")")
                                }
                            }
                            report.append("\n")
                        }
                        if (value.trim().lowercase(java.util.Locale.ROOT) in
                            setOf("unavailable", "unknown", "offline", "disconnected", "none", "")) failures++
                    }
                } catch (e: Exception) {
                    failures++
                    if (fieldLabel == "État") printerOffline = true
                    report.append(fieldLabel).append(" : ")
                        .append(if (fieldLabel == "État") "Éteinte ou hors ligne" else "Non disponible")
                        .append(" (").append(e.message ?: "erreur").append(")\n")
                }
            }
            if (printerOffline) {
                report.append("\nL’imprimante ne répond pas à Home Assistant. Vérifie son interrupteur et sa connexion réseau. Les valeurs des capteurs peuvent être indisponibles tant qu’elle reste hors ligne.\n")
            }
            report.append("\nMaintenance suivie : ").append(MaintenanceTracker.formatHours(MaintenanceTracker.currentHours(prefs)))
            report.append("\nAlertes automatiques : ").append(if (monitorActive) "actives" else "inactives")
            report.append("\nRésultat : ").append(
                if (printerOffline) "imprimante éteinte ou hors ligne"
                else if (failures == 0) "capteurs accessibles"
                else "$failures capteur(s) à vérifier"
            )
            val safe = report.toString()
            runOnUiThread {
                android.app.AlertDialog.Builder(this).setTitle("Santé de la Kobra X")
                    .setMessage(safe)
                    .setPositiveButton("Fermer", null)
                    .setNeutralButton("Historique") { _, _ -> showPrinterHistory() }
                    .show()
                PrinterHistory.recordEvent(prefs, "health_check", "Diagnostic des capteurs Home Assistant.")
            }
        }
    }

    private fun showMaintenanceTracker() {
        val current = MaintenanceTracker.currentHours(prefs)
        val sourceEntity = MaintenanceTracker.hoursEntity(prefs)
        val jobTimeEntity = MaintenanceTracker.jobTimeEntity(prefs)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
        }
        panel.addView(label("Compteur cumulé : ${MaintenanceTracker.formatHours(current)}", 16f, paletteText(), true))
        panel.addView(label(
            when {
                sourceEntity.isNotBlank() ->
                    "Source cumulative Home Assistant : $sourceEntity. Ce compteur total est prioritaire sur les autres sources."
                jobTimeEntity.isNotBlank() ->
                    "Source automatique : $jobTimeEntity. L'intégration Anycubic fournit le temps écoulé de chaque impression ; Any Control additionne les différences entre relevés pour construire un compteur cumulatif. La surveillance en arrière-plan doit rester active."
                else ->
                    "Suivi estimé : les heures sont additionnées entre les relevés où Home Assistant confirme une impression. La surveillance en arrière-plan doit rester active."
            },
            12f, paletteMuted()
        ))
        panel.addView(gap(8))
        panel.addView(label("Corriger le compteur (heures)", 12f, paletteText(), true))
        val hoursInput = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setText(String.format(java.util.Locale.US, "%.1f", current))
            hint = "Heures cumulées"
        }
        panel.addView(hoursInput)
        panel.addView(label("Capteur Home Assistant cumulatif (facultatif)", 12f, paletteText(), true))
        val entityInput = EditText(this).apply {
            setSingleLine(true)
            setText(sourceEntity)
            hint = "sensor.imprimante_heures_impression"
        }
        panel.addView(entityInput)
        panel.addView(label("Le capteur doit mesurer un total cumulatif et exposer une unité reconnue : h, min ou s. Un capteur de durée restante ou de durée du travail en cours ne convient pas.", 11f, paletteMuted()))
        panel.addView(gap(8))
        panel.addView(label("Capteur Anycubic · durée écoulée du travail en cours (v1.5.1)", 12f, paletteText(), true))
        val jobTimeInput = EditText(this).apply {
            setSingleLine(true)
            setText(jobTimeEntity)
            hint = "sensor.anycubic_kobra_x_elapsed_time"
        }
        panel.addView(jobTimeInput)
        panel.addView(label("Ton intégration Anycubic v1.5.1 expose `sensor.anycubic_kobra_x_elapsed_time` en heures (h). L'application cumule les écarts entre relevés et détecte la remise à zéro entre deux impressions. Laisser vide pour revenir au comptage estimé par état.", 11f, paletteMuted()))
        panel.addView(label("Important : ce n'est pas un compteur usine de durée de vie. Le cumul démarre au premier relevé suivi ; l'historique antérieur doit être ajouté par correction manuelle si tu le connais.", 11f, paletteMuted()))
        val maintenanceNotifications = Switch(this).apply {
            text = "Notifications de maintenance"
            isChecked = prefs.getBoolean("alert_maintenance", true)
            setTextColor(paletteText())
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("alert_maintenance", checked).apply()
            }
        }
        panel.addView(maintenanceNotifications)
        panel.addView(label("Les rappels système sont envoyés lorsque la surveillance Home Assistant en arrière-plan est active. Le calendrier reste consultable même si la surveillance est arrêtée.", 11f, paletteMuted()))
        var dialog: android.app.AlertDialog? = null
        panel.addView(action("Enregistrer le compteur", false) {
            val value = hoursInput.text.toString().trim().replace(',', '.').toDoubleOrNull()
            if (value == null || !value.isFinite() || value !in 0.0..100000.0) {
                message("Saisis un total d'heures compris entre 0 et 100 000.")
            } else {
                MaintenanceTracker.setCurrentHours(prefs, value)
                message("Compteur corrigé.")
                dialog?.dismiss()
                showMaintenanceTracker()
            }
        })
        panel.addView(action("Enregistrer le capteur Home Assistant", false) {
            val entity = entityInput.text.toString().trim()
            if (entity.isNotBlank() && !entity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) {
                message("Entité invalide. Exemple : sensor.heures_impression")
            } else {
                MaintenanceTracker.setHoursEntity(prefs, entity)
                message(if (entity.isBlank()) "Capteur cumulatif désactivé : le temps écoulé Anycubic sera utilisé." else "Capteur enregistré. Il sera vérifié au prochain relevé Home Assistant.")
                dialog?.dismiss()
                showMaintenanceTracker()
            }
        })
        panel.addView(action("Enregistrer le capteur de durée d'impression", false) {
            val entity = jobTimeInput.text.toString().trim()
            if (entity.isNotBlank() && !entity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) {
                message("Entité invalide. Exemple : sensor.anycubic_kobra_x_elapsed_time")
            } else {
                MaintenanceTracker.setJobTimeEntity(prefs, entity)
                message(if (entity.isBlank()) "Capteur désactivé : retour au comptage estimé par état." else "Capteur de durée d'impression enregistré.")
                dialog?.dismiss()
                showMaintenanceTracker()
            }
        })
        if (sourceEntity.isNotBlank()) {
            panel.addView(action("Désactiver le compteur cumulatif HA", false) {
                MaintenanceTracker.setHoursEntity(prefs, "")
                message("Le capteur cumulatif est désactivé ; le temps écoulé Anycubic sera utilisé.")
                dialog?.dismiss()
                showMaintenanceTracker()
            })
        }
        panel.addView(gap(8))
        panel.addView(action("Ouvrir le calendrier d'entretien", false) { showMaintenanceTasks() })
        panel.addView(action("Ajouter une opération personnalisée", false) { showAddCustomMaintenanceTask() })
        panel.addView(action("Historique des interventions", false) { showMaintenanceHistory() })
        dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Maintenance préventive · Kobra X")
            .setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("Fermer", null)
            .create()
        dialog?.show()
    }

    private fun maintenanceIntervalLabel(task: MaintenanceTracker.Task): String {
        val parts = mutableListOf<String>()
        if (task.intervalDays > 0.0) parts.add("tous les ${task.intervalDays.toInt()} jour(s)")
        if (task.intervalHours > 0.0) parts.add("toutes les ${MaintenanceTracker.formatHours(task.intervalHours)} d'impression")
        if (task.afterEachPrint) parts.add("après chaque impression")
        return parts.joinToString(" · ").ifBlank { "intervalle non défini" }
    }

    private fun showMaintenanceTasks() {
        val current = MaintenanceTracker.currentHours(prefs)
        val tasks = MaintenanceTracker.tasks(prefs)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
        }
        panel.addView(label("Compteur : ${MaintenanceTracker.formatHours(current)}", 14f, paletteText(), true))
        panel.addView(label("Les échéances calendaires sont basées sur les recommandations Kobra X. Les intervalles en heures sont des seuils complémentaires configurables.", 11f, paletteMuted()))
        var calendarDialog: android.app.AlertDialog? = null
        tasks.forEach { task ->
            val state = MaintenanceTracker.status(task, current)
            val title = "${task.title}\n$state\n${maintenanceIntervalLabel(task)}"
            panel.addView(action(title, false) {
                calendarDialog?.dismiss()
                showMaintenanceTaskDetail(task.id)
            })
        }
        val scroll = ScrollView(this).apply { addView(panel) }
        calendarDialog = android.app.AlertDialog.Builder(this)
            .setTitle("Calendrier d'entretien")
            .setView(scroll)
            .setPositiveButton("Ajouter") { _, _ -> showAddCustomMaintenanceTask() }
            .setNeutralButton("Historique") { _, _ -> showMaintenanceHistory() }
            .setNegativeButton("Compteur") { _, _ -> showMaintenanceTracker() }
            .create()
        calendarDialog?.show()
    }

    private fun showMaintenanceTaskDetail(taskId: String) {
        val task = MaintenanceTracker.tasks(prefs).firstOrNull { it.id == taskId } ?: return
        val current = MaintenanceTracker.currentHours(prefs)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 8)
        }
        panel.addView(label(MaintenanceTracker.status(task, current), 14f, paletteAccent(), true))
        panel.addView(label(task.description, 13f, paletteText()))
        panel.addView(gap(8))
        panel.addView(label("Intervalle : ${maintenanceIntervalLabel(task)}", 12f, paletteMuted()))
        panel.addView(label("Dernière intervention : ${MaintenanceTracker.formatDate(task.lastAtMillis)} · compteur ${MaintenanceTracker.formatHours(task.lastAtHours)}", 11f, paletteMuted()))
        var detailDialog: android.app.AlertDialog? = null
        panel.addView(action("Marquer comme effectué", false) {
            val note = EditText(this).apply {
                hint = "Note facultative : pièce remplacée, anomalie constatée…"
                minLines = 2
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("Enregistrer l'intervention")
                .setMessage("Confirme uniquement si l'opération a réellement été effectuée.")
                .setView(note)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Confirmer") { _, _ ->
                    MaintenanceTracker.markServiced(prefs, task.id, note.text.toString())
                    PrinterHistory.recordEvent(prefs, "maintenance", task.title + " : entretien enregistré.")
                    message("Intervention enregistrée.")
                    detailDialog?.dismiss()
                    showMaintenanceTasks()
                }.show()
        })
        panel.addView(action("Modifier les intervalles", false) {
            val intervalPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 4, 12, 4) }
            val days = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(if (task.intervalDays > 0.0) task.intervalDays.toString() else "0")
                hint = "Intervalle en jours (0 = désactivé)"
            }
            val hours = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(if (task.intervalHours > 0.0) task.intervalHours.toString() else "0")
                hint = "Heures d'impression (0 = désactivé)"
            }
            intervalPanel.addView(label("Intervalle calendaire en jours", 12f, paletteText(), true))
            intervalPanel.addView(days)
            intervalPanel.addView(label("Intervalle en heures d'impression", 12f, paletteText(), true))
            intervalPanel.addView(hours)
            android.app.AlertDialog.Builder(this)
                .setTitle("Personnaliser · ${task.title}")
                .setView(intervalPanel)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer") { _, _ ->
                    val dayValue = days.text.toString().trim().replace(',', '.').toDoubleOrNull()
                    val hourValue = hours.text.toString().trim().replace(',', '.').toDoubleOrNull()
                    if (dayValue == null || hourValue == null || !dayValue.isFinite() || !hourValue.isFinite() ||
                        dayValue !in 0.0..3650.0 || hourValue !in 0.0..10000.0 ||
                        (dayValue == 0.0 && hourValue == 0.0 && !task.afterEachPrint)) {
                        message("Indique au moins un intervalle valide. Pour une opération après chaque impression, laisse les deux à zéro.")
                    } else {
                        MaintenanceTracker.updateInterval(prefs, task.id, dayValue, hourValue)
                        detailDialog?.dismiss()
                        showMaintenanceTaskDetail(task.id)
                    }
                }.show()
        })
        detailDialog = android.app.AlertDialog.Builder(this)
            .setTitle(task.title)
            .setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("Fermer", null)
            .create()
        detailDialog?.show()
    }

    private fun showAddCustomMaintenanceTask() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18, 8, 18, 4) }
        fun field(title: String, hintText: String, value: String = ""): EditText {
            panel.addView(label(title, 12f, paletteText(), true))
            return EditText(this).apply { setSingleLine(title != "Description"); hint = hintText; setText(value) }.also { panel.addView(it) }
        }
        val title = field("Nom de l'opération", "Ex. Contrôler le ventilateur")
        val description = field("Description", "Étapes ou précautions")
        val days = field("Intervalle en jours (0 = désactivé)", "30", "30").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val hours = field("Intervalle en heures d'impression (0 = désactivé)", "100", "0").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Nouvelle opération")
            .setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Ajouter", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val dayValue = days.text.toString().trim().replace(',', '.').toDoubleOrNull()
                        val hourValue = hours.text.toString().trim().replace(',', '.').toDoubleOrNull()
                        if (title.text.toString().isBlank() || dayValue == null || hourValue == null ||
                            !dayValue.isFinite() || !hourValue.isFinite() ||
                            dayValue !in 0.0..3650.0 || hourValue !in 0.0..10000.0 ||
                            (dayValue == 0.0 && hourValue == 0.0)) {
                            message("Renseigne un nom et au moins un intervalle valide.")
                            return@setOnClickListener
                        }
                        MaintenanceTracker.addCustomTask(prefs, title.text.toString(), description.text.toString(), dayValue, hourValue)
                        dialog?.dismiss()
                        message("Opération personnalisée ajoutée.")
                        showMaintenanceTasks()
                    }
                }
                dialog?.show()
            }
    }

    private fun showMaintenanceHistory() {
        android.app.AlertDialog.Builder(this)
            .setTitle("Historique des interventions")
            .setMessage(MaintenanceTracker.formatHistory(prefs))
            .setPositiveButton("Fermer", null)
            .setNeutralButton("Calendrier") { _, _ -> showMaintenanceTasks() }
            .show()
    }

    private fun showHomeAssistantScenarios() {
        if (isOfflineMode()) {
            message("Mode hors ligne : scénarios Home Assistant désactivés.")
            return
        }
        val camera = "light.salle_a_manger_anycubic_kobra_x_camera_light"
        val chamber = "light.salle_a_manger_anycubic_kobra_x_chamber_light"
        val plug = (prefs.getString("automation_plug_entity", "") ?: "").trim()

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 8, 16, 8)
        }
        fun scenarioButton(title: String, description: String, onClick: () -> Unit) {
            val button = action(title, false) {
                onClick()
            }
            button.text = "$title\n$description"
            button.textSize = 13f
            button.minHeight = (58 * resources.displayMetrics.density).toInt()
            panel.addView(button, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 4, 0, 4) })
        }

        scenarioButton("Préparation impression", "Allumer les deux éclairages") {
            callService("light", "turn_on", JSONObject().put("entity_id", org.json.JSONArray().put(camera).put(chamber)))
            PrinterHistory.recordEvent(prefs, "ha_scenario", "Préparation impression")
        }
        scenarioButton("Surveillance nocturne", "Caméra allumée, éclairage de chambre éteint") {
            callService("light", "turn_on", JSONObject().put("entity_id", camera))
            callService("light", "turn_off", JSONObject().put("entity_id", chamber))
            PrinterHistory.recordEvent(prefs, "ha_scenario", "Surveillance nocturne")
        }
        scenarioButton("Fin d'impression", "Éteindre les deux éclairages") {
            callService("light", "turn_off", JSONObject().put("entity_id", org.json.JSONArray().put(camera).put(chamber)))
            PrinterHistory.recordEvent(prefs, "ha_scenario", "Fin d'impression")
        }
        scenarioButton(
            if (plug.isBlank()) "Ajouter une prise connectée" else "Modifier la prise connectée",
            if (plug.isBlank()) "Enregistrer l'entité switch.* de Home Assistant" else plug
        ) {
            val input = EditText(this).apply {
                hint = "switch.nom_de_la_prise"
                setSingleLine(true)
                setText(plug)
            }
            android.app.AlertDialog.Builder(this).setTitle("Entité de prise Home Assistant")
                .setMessage("Renseigne l'identifiant exact d'une entité switch.* existante.")
                .setView(input).setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer") { _, _ ->
                    val entity = input.text.toString().trim()
                    if (!entity.matches(Regex("^switch\\.[a-z0-9_]+$"))) {
                        message("Entité invalide. Exemple : switch.prise_imprimante")
                    } else {
                        prefs.edit().putString("automation_plug_entity", entity).apply()
                        message("Prise connectée enregistrée : $entity")
                        showHomeAssistantScenarios()
                    }
                }.show()
        }
        if (plug.isNotBlank()) {
            scenarioButton("Activer la prise connectée", plug) {
                callService("switch", "turn_on", JSONObject().put("entity_id", plug))
            }
            scenarioButton("Désactiver la prise connectée", plug) {
                callService("switch", "turn_off", JSONObject().put("entity_id", plug))
            }
        }

        val scroll = ScrollView(this).apply { addView(panel) }
        android.app.AlertDialog.Builder(this)
            .setTitle("Scénarios Home Assistant")
            .setView(scroll)
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun showAdvancedPrinterTools() {
        AdvancedPrinterTools.show(this, prefs, selectedPrinterModel(), activePrinterProfile(),
            discoverEntities = { discoverHomeAssistantEntities() },
            showReports = { showPrinterHistory() },
            showUpdateHistory = { showPublishedUpdateHistory() },
            discoverLanDevices = { discoverPrinterLanCandidates() })
    }

    /**
     * Détection locale sans requête HTTP : un simple handshake TCP sur le port Anycubic.
     * Aucun appel à /info ou /ctrl n'est effectué, donc aucun jeton LAN tournant n'est lu.
     * Le résultat reste un candidat à confirmer, pas une identification cryptographique du modèle.
     */
    private fun discoverPrinterLanCandidates() {
        val connectivity = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val privateLinks = connectivity.allNetworks.flatMap { network ->
            connectivity.getLinkProperties(network)?.linkAddresses.orEmpty()
        }.mapNotNull { link ->
            val address = link.address as? java.net.Inet4Address ?: return@mapNotNull null
            val prefix = link.prefixLength
            if (!address.isSiteLocalAddress || address.isLoopbackAddress || prefix !in 20..30) return@mapNotNull null
            address to prefix
        }
        val subnet = privateLinks.maxByOrNull { it.second }
        if (subnet == null) {
            android.app.AlertDialog.Builder(this).setTitle("Détection réseau local")
                .setMessage("Aucun réseau IPv4 privé Wi-Fi détecté. Connecte le téléphone au même réseau local que l'imprimante, puis recommence.")
                .setPositiveButton("OK", null).show()
            return
        }
        val localAddress = subnet.first
        val prefix = subnet.second
        val localBytes = localAddress.address
        val localIp = localBytes.fold(0L) { acc, byte -> (acc shl 8) or (byte.toLong() and 0xffL) }
        val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
        val network = localIp and mask
        val broadcast = network or (mask xor 0xffffffffL)
        val hostCount = broadcast - network - 1L
        if (hostCount !in 1L..512L) {
            android.app.AlertDialog.Builder(this).setTitle("Détection réseau local")
                .setMessage("Le sous-réseau détecté contient trop d'adresses pour un balayage sûr ($hostCount hôtes). Utilise un réseau local /23 ou plus petit.")
                .setPositiveButton("OK", null).show()
            return
        }
        message("Recherche locale des appareils Anycubic…")
        thread {
            val found = java.util.concurrent.ConcurrentLinkedQueue<String>()
            val executor = java.util.concurrent.Executors.newFixedThreadPool(32)
            for (candidate in (network + 1)..(broadcast - 1)) {
                if (candidate == localIp) continue
                val ip = listOf(
                    (candidate shr 24) and 255L,
                    (candidate shr 16) and 255L,
                    (candidate shr 8) and 255L,
                    candidate and 255L
                ).joinToString(".")
                executor.execute {
                    try {
                        java.net.Socket().use { socket ->
                            socket.connect(java.net.InetSocketAddress(ip, 18910), 300)
                            found.add(ip)
                        }
                    } catch (_: Exception) {
                        // Port fermé, hôte absent ou filtrage réseau : aucune donnée applicative n'est envoyée.
                    }
                }
            }
            executor.shutdown()
            executor.awaitTermination(8, java.util.concurrent.TimeUnit.SECONDS)
            val candidates = found.toList().sortedBy { it.substringAfterLast(".").toIntOrNull() ?: 0 }
            runOnUiThread {
                if (candidates.isEmpty()) {
                    android.app.AlertDialog.Builder(this).setTitle("Aucun appareil détecté")
                        .setMessage("Aucun hôte du réseau local ne répond sur le port TCP 18910. Vérifie que l'imprimante est allumée et connectée au même réseau. La recherche n'a envoyé aucune requête HTTP et n'a lu aucun jeton.")
                        .setPositiveButton("OK", null).show()
                } else {
                    prefs.edit().putString("last_lan_printer_candidates", candidates.joinToString(","))
                        .putLong("last_lan_printer_scan_at", System.currentTimeMillis()).apply()
                    val labels = candidates.map { "$it · port TCP 18910 ouvert" }.toTypedArray()
                    android.app.AlertDialog.Builder(this).setTitle("Appareils détectés (${candidates.size})")
                        .setMessage("Sélectionne une adresse pour la copier. Le port ouvert indique un candidat Anycubic, mais ne confirme pas à lui seul le modèle.")
                        .setItems(labels) { _, index ->
                            val selected = candidates[index]
                            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Adresse imprimante", selected))
                            android.app.AlertDialog.Builder(this).setTitle("Adresse copiée")
                                .setMessage("$selected\n\nVérifie cette adresse dans ton routeur ou dans Home Assistant avant de l'utiliser.")
                                .setPositiveButton("OK", null).show()
                        }
                        .setPositiveButton("Fermer", null).show()
                }
            }
        }
    }

    /** Découverte par l'API HA authentifiée uniquement : aucun jeton LAN n'est demandé. */
    private fun discoverHomeAssistantEntities() {
        message("Recherche des entités Home Assistant…")
        thread {
            try {
                val response = http.newCall(request("/api/states")).execute()
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw IOException("Home Assistant ${response.code} : ${raw.take(180)}")
                val all = JSONArray(raw)
                val candidates = ArrayList<Pair<String, String>>()
                for (i in 0 until all.length()) {
                    val item = all.optJSONObject(i) ?: continue
                    val entity = item.optString("entity_id")
                    val friendly = item.optJSONObject("attributes")?.optString("friendly_name").orEmpty()
                    val haystack = (entity + " " + friendly).lowercase(java.util.Locale.ROOT)
                    if (listOf("anycubic", "kobra", "photon", "ace", "printer", "imprimante", "filament").any { haystack.contains(it) }) {
                        candidates.add(entity to (friendly.ifBlank { entity } + " · " + item.optString("state", "unknown")))
                    }
                }
                runOnUiThread {
                    val sorted = candidates.sortedBy { it.first }
                    if (sorted.isEmpty()) {
                        android.app.AlertDialog.Builder(this).setTitle("Aucune entité détectée")
                            .setMessage("Home Assistant répond, mais aucune entité Anycubic / Kobra / Photon / ACE / filament n'a été trouvée.")
                            .setPositiveButton("Fermer", null).show()
                    } else {
                        val labels = sorted.map { it.second + "\n" + it.first }.toTypedArray()
                        android.app.AlertDialog.Builder(this).setTitle("Entités candidates · ${sorted.size}")
                            .setMessage("Sélectionne une entité pour copier son identifiant. Aucun profil n'est modifié automatiquement.")
                            .setItems(labels) { _, which ->
                                val selected = sorted[which].first
                                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Entité Home Assistant", selected))
                                message("Identifiant copié : $selected. Vérifie sa fonction avant de l'affecter.")
                            }.setPositiveButton("Fermer", null).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { message("Détection impossible : ${e.message ?: "erreur réseau"}") }
            }
        }
    }

    private fun showPublishedUpdateHistory() {
        message("Récupération des versions publiées…")
        thread {
            try {
                val connection = java.net.URL("https://api.github.com/repos/mylan52/KobraXRemote/releases?per_page=10").openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 12000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "AnyRemote-Android")
                val status = connection.responseCode
                val body = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                if (status !in 200..299) throw IOException("GitHub HTTP $status")
                val releases = JSONArray(body)
                val entries = (0 until minOf(releases.length(), 10)).mapNotNull { i ->
                    val release = releases.optJSONObject(i) ?: return@mapNotNull null
                    val tag = release.optString("tag_name")
                    if (tag.isBlank()) return@mapNotNull null
                    val title = release.optString("name").takeIf { it.isNotBlank() && it != "null" } ?: tag
                    val date = release.optString("published_at").take(10)
                    val notes = release.optString("body").takeIf { it.isNotBlank() && it != "null" } ?: "Aucune note publiée."
                    Triple("$title · $date", notes.take(900), release.optString("html_url"))
                }
                runOnUiThread {
                    if (entries.isEmpty()) {
                        android.app.AlertDialog.Builder(this).setTitle("Historique des versions").setMessage("Aucune version publiée trouvée.").setPositiveButton("Fermer", null).show()
                    } else {
                        android.app.AlertDialog.Builder(this).setTitle("Versions publiées · GitHub")
                            .setItems(entries.map { it.first }.toTypedArray()) { _, which ->
                                val item = entries[which]
                                android.app.AlertDialog.Builder(this).setTitle(item.first).setMessage(item.second)
                                    .setNeutralButton("Ouvrir GitHub") { _, _ ->
                                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.third)))
                                    }.setPositiveButton("Fermer", null).show()
                            }
                            .setMessage("Choisis une version pour consulter ses notes. Le retour à une version plus ancienne n'est pas proposé automatiquement : Android bloque normalement les rétrogradations et une désinstallation préalable peut faire perdre les données locales.")
                            .setNegativeButton("Fermer", null).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { message("Historique GitHub indisponible : ${e.message ?: "erreur réseau"}") }
            }
        }
    }

    private fun showPrinterHistory() {
        val choices = arrayOf("Statistiques impression", "Graphiques températures", "Journal des événements", "Exporter historique JSON", "Effacer historique", "Statistiques mensuelles", "Rapport de la dernière impression")
        android.app.AlertDialog.Builder(this).setTitle("Historique local Any Control")
            .setItems(choices) { _, selected ->
                when (selected) {
                    0 -> android.app.AlertDialog.Builder(this).setTitle("Statistiques observées")
                        .setMessage(PrinterHistory.formatStatistics(prefs)).setPositiveButton("Fermer", null).show()
                    1 -> {
                        val chart = TemperatureHistoryView(this, PrinterHistory.temperatureSamples(prefs))
                        val height = (440 * resources.displayMetrics.density).toInt()
                        chart.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height)
                        chart.setPadding(12, 8, 12, 8)
                        android.app.AlertDialog.Builder(this).setTitle("Historique des températures")
                            .setView(chart).setPositiveButton("Fermer", null).show()
                            .window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, height)
                    }
                    2 -> android.app.AlertDialog.Builder(this).setTitle("Journal des événements")
                        .setMessage(PrinterHistory.formatEvents(prefs)).setPositiveButton("Fermer", null).show()
                    3 -> exportPrinterHistory()
                    6 -> android.app.AlertDialog.Builder(this).setTitle("Rapport de la dernière impression")
                        .setMessage(PrinterHistory.formatLastPrintReport(prefs)).setPositiveButton("Fermer", null).show()
                    5 -> android.app.AlertDialog.Builder(this).setTitle("Statistiques mensuelles")
                        .setMessage(PrinterHistory.formatMonthlyStatistics(prefs)).setPositiveButton("Fermer", null).show()
                    4 -> android.app.AlertDialog.Builder(this).setTitle("Effacer les données locales ?")
                        .setMessage("Les événements et échantillons de télémétrie seront supprimés. Les profils et fichiers de la bibliothèque ne seront pas touchés.")
                        .setNegativeButton("Annuler", null).setPositiveButton("Effacer") { _, _ ->
                            PrinterHistory.clear(prefs)
                            message("Historique local effacé.")
                        }.show()
                }
            }.setNegativeButton("Fermer", null).show()
    }
    private fun exportPrinterHistory() {
        pendingHistoryExport = PrinterHistory.exportJson(prefs)
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "KX_REMOTE_historique_" +
                java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".json")
        }
        try {
            startActivityForResult(intent, 52)
        } catch (e: Exception) {
            pendingHistoryExport = null
            message("Impossible d'ouvrir l'enregistrement de l'historique : ${e.message}")
        }
    }

    private fun exportDiagnosticsReport(report: String) {
        pendingDiagnosticsReport = report
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "KX_REMOTE_diagnostic_" +
                java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".txt")
        }
        try {
            startActivityForResult(intent, 51)
        } catch (e: Exception) {
            pendingDiagnosticsReport = null
            message("Impossible d'ouvrir l'enregistrement du rapport : ${e.message}")
        }
    }

    private fun runNetworkDiagnostics() {
        if (isOfflineMode()) {
            message("Mode hors ligne activé : diagnostic réseau non exécuté.")
            return
        }
        message("Diagnostic des connexions en cours…")
        thread {
            val report = StringBuilder()
            val haBase = host.trim().trimEnd('/')
            val haToken = prefs.getString("token", "") ?: ""
            report.append("HOME ASSISTANT\n")
            if (!isAllowedHomeAssistantUrl(haBase)) {
                report.append("Adresse : refusée ou invalide\n")
            } else if (haToken.isBlank()) {
                report.append("Jeton : absent\n")
            } else {
                try {
                    val response = http.newCall(request("/api/")).execute()
                    val raw = response.body?.string().orEmpty()
                    report.append("API : HTTP ").append(response.code)
                        .append(if (response.isSuccessful) " · accessible et authentifiée" else " · erreur").append("\n")
                    if (!response.isSuccessful) report.append(raw.take(240)).append("\n")
                } catch (e: Exception) {
                    report.append("API : échec · ").append(e.message ?: "erreur réseau").append("\n")
                }
            }
            val slicerBase = (prefs.getString("slicer_url", "") ?: "").trim().trimEnd('/')
            report.append("\nSLICER ORCASLICER\n")
            if (slicerBase.isBlank()) {
                report.append("Non configuré.\n")
            } else if (!isAllowedSlicerUrl(slicerBase)) {
                report.append("Adresse refusée : réseau privé/Tailscale et port 8098 requis.\n")
            } else {
                try {
                    val healthRequest = Request.Builder().url("$slicerBase/health").get().build()
                    val response = slicerHttp.newCall(healthRequest).execute()
                    val raw = response.body?.string().orEmpty()
                    report.append("Health : HTTP ").append(response.code)
                        .append(if (response.isSuccessful) " · accessible" else " · erreur").append("\n")
                    report.append("Authentification Home Assistant : ").append(if ((prefs.getString("token", "") ?: "").isNotBlank()) "configurée" else "absente").append("\n")
                    if (response.isSuccessful) report.append(raw.take(500)).append("\n")
                } catch (e: Exception) {
                    report.append("Health : échec · ").append(e.message ?: "erreur réseau").append("\n")
                }
            }
            report.append("\nSécurité : aucun endpoint de commande LAN Anycubic appelé. Les jetons ne figurent pas dans ce rapport.")
            runOnUiThread {
                val safeReport = report.toString()
                pendingDiagnosticsReport = safeReport
                android.app.AlertDialog.Builder(this).setTitle("Diagnostic Any Control").setMessage(safeReport)
                    .setNegativeButton("Fermer", null)
                    .setPositiveButton("Exporter") { _, _ -> exportDiagnosticsReport(safeReport) }
                    .setNeutralButton("Copier") { _, _ ->
                        val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Diagnostic Any Control", safeReport))
                        message("Rapport copié sans les jetons d’authentification.")
                    }.show()
                PrinterHistory.recordEvent(prefs, "diagnostic", "Diagnostic réseau exécuté.")
            }
        }
    }
    private fun addNumberControl(
        title: String,
        entity: String,
        min: Int,
        max: Int
    ) {
        root.addView(label(title, 13f, Color.WHITE, true))

        val input = registerPrinterDependent(EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            hint = "$min à $max"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }) as EditText

        root.addView(input)

        root.addView(printerAction("Appliquer", false) {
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

    private fun alertPreferenceStorageKey(baseKey: String): String {
        val printer = (prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X").trim().ifBlank { "Kobra X" }
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(printer.toByteArray(Charsets.UTF_8))
        val suffix = digest.take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "${baseKey}_printer_${suffix}"
    }

    private fun showAlertPreferences() {
        val keys = arrayOf("alert_completed", "alert_anomaly", "alert_connection", "alert_filament", "alert_first_layer", "alert_stalled", "alert_camera_change", "alert_visual_anomaly")
        val labels = arrayOf("Impression terminée", "Anomalie imprimante", "Connexion perdue / rétablie", "Fin de filament", "Première couche", "Progression bloquée", "Changement visuel important de la caméra", "Anomalie visuelle signalée par l'IA locale")
        val checked = BooleanArray(keys.size) { index ->
            prefs.getBoolean(alertPreferenceStorageKey(keys[index]), prefs.getBoolean(keys[index], true))
        }
        val printerName = prefs.getString("active_printer_profile", "Kobra X") ?: "Kobra X"
        android.app.AlertDialog.Builder(this).setTitle("Notifications · $printerName")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                val edit = prefs.edit()
                keys.forEachIndexed { index, key -> edit.putBoolean(alertPreferenceStorageKey(key), checked[index]) }
                edit.apply()
                message("Préférences de notification enregistrées.")
            }.show()
    }

    private fun showQuietHoursPreferences() {
        val enabled = prefs.getBoolean("quiet_hours_enabled", false)
        val start = prefs.getInt("quiet_hours_start", 22 * 60).coerceIn(0, 1439)
        val end = prefs.getInt("quiet_hours_end", 7 * 60).coerceIn(0, 1439)

        fun formatTime(value: Int): String =
            "${(value / 60).toString().padStart(2, '0')}:${(value % 60).toString().padStart(2, '0')}"

        fun save(enabledNow: Boolean, startNow: Int = start, endNow: Int = end) {
            prefs.edit()
                .putBoolean("quiet_hours_enabled", enabledNow)
                .putInt("quiet_hours_start", startNow)
                .putInt("quiet_hours_end", endNow)
                .apply()
            message(
                if (enabledNow) "Plage silencieuse activée : ${formatTime(startNow)} – ${formatTime(endNow)}."
                else "Plage silencieuse désactivée."
            )
        }

        fun customize() {
            android.app.TimePickerDialog(this, { _, startHour, startMinute ->
                val chosenStart = startHour * 60 + startMinute
                android.app.TimePickerDialog(this, { _, endHour, endMinute ->
                    save(true, chosenStart, endHour * 60 + endMinute)
                }, end / 60, end % 60, true).apply {
                    setTitle("Heure de fin")
                    show()
                }
            }, start / 60, start % 60, true).apply {
                setTitle("Heure de début")
                show()
            }
        }

        val current = if (enabled) {
            "Activée : ${formatTime(start)} – ${formatTime(end)}" +
                if (start == end) " (silence toute la journée)" else ""
        } else {
            "Désactivée"
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Plage silencieuse des notifications")
            .setMessage(
                "$current\n\nChoisis une action ci-dessous. " +
                    "Les anomalies de l’imprimante restent toujours notifiées."
            )
            .setNegativeButton("Fermer", null)
            .setNeutralButton(if (enabled) "Désactiver" else "Personnaliser") { _, _ ->
                if (enabled) {
                    save(false)
                } else {
                    customize()
                }
            }
            .setPositiveButton(if (enabled) "Modifier les horaires" else "Activer 22 h – 7 h") { _, _ ->
                if (enabled) customize() else save(true, 22 * 60, 7 * 60)
            }
            .create()
        dialog.show()
    }

    private fun toggleMonitoring() {
        if (!isKobraXPrinterSelected()) {
            message("La surveillance en arrière-plan est actuellement configurée pour la Kobra X uniquement.")
            return
        }
        if (isOfflineMode()) {
            message("Désactive d'abord le mode hors ligne pour activer la surveillance.")
            return
        }
        if (monitorActive) {
            monitorActive = false
            prefs.edit().putBoolean("monitor_enabled", false).apply()
            stopService(Intent(this, PrinterMonitorService::class.java))
            KobraStatusWidget.updateWidgets(this, "Surveillance désactivée", 0)
            message("Alertes automatiques désactivées.")
            buildUi()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            return
        }
        enableMonitoring()
    }

    private fun enableMonitoring() {
        if (!isKobraXPrinterSelected()) {
            message("La surveillance en arrière-plan est actuellement configurée pour la Kobra X uniquement.")
            return
        }
        if (isOfflineMode()) {
            message("Désactive d'abord le mode hors ligne pour activer la surveillance.")
            return
        }
        monitorActive = true
        prefs.edit().putBoolean("monitor_enabled", true).putBoolean("monitor_last_connected", false).apply()
        KobraStatusWidget.updateWidgets(this, "Surveillance active · connexion en attente", 0)
        startMonitorService()
        buildUi()
        refresh()
        message("Surveillance en arrière-plan activée. Vérification Home Assistant chaque minute.")
    }

    private fun startMonitorService() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val intent = Intent(this, PrinterMonitorService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) enableMonitoring()
            else message("Permission de notification refusée : les alertes restent désactivées.")
        }
    }

    override fun onResume() {
        super.onResume()
        val wasMonitoring = monitorActive
        monitorActive = prefs.getBoolean("monitor_enabled", monitorActive) && !isOfflineMode() && isKobraXPrinterSelected()
        if (!isKobraXPrinterSelected() && prefs.getBoolean("monitor_enabled", false)) {
            prefs.edit().putBoolean("monitor_enabled", false).apply()
            stopService(Intent(this, PrinterMonitorService::class.java))
        }
        if (wasMonitoring != monitorActive) buildUi()
        if (monitorActive) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            } else startMonitorService()
        }
        if (isKobraXPrinterSelected()) scanAceSlotsAndPrompt()
    }

    override fun onPause() {
        stopNfcReader()
        super.onPause()
    }

    override fun onDestroy() {
        latestRefresh.invalidate()
        pendingProfileBackupPassword?.fill(0.toChar())
        pendingProfileBackupPassword = null
        super.onDestroy()
    }

    private fun saveConfig() {
        val newHost = hostInput.text.toString().trim().trimEnd('/')

        val token = tokenInput.text.toString().trim()

        if (!isAllowedHomeAssistantUrl(newHost)) {
            message("Adresse Home Assistant refusée : HTTPS pour un domaine public, HTTP uniquement sur le réseau privé/Tailscale, sans chemin ni identifiants.")
            return
        }

        if (token.isBlank()) {
            message("Saisis ton jeton Home Assistant.")
            return
        }

        host = newHost
        prefs.edit()
            .putString("host", newHost)
            .putString("token", token)
            .putString("monitor_connection_epoch", java.util.UUID.randomUUID().toString())
            .apply()

        tokenInput.setText(token)
        syncActivePrinterProfileConnection(host, token)

        buildUi()
        refresh()
        message("Configuration enregistrée. Les identifiants sont maintenant masqués ; utilise « Modifier » pour les changer.")

    }

    /**
     * Keep the active printer profile aligned with the global Home Assistant
     * connection. This prevents a later profile activation from restoring an
     * outdated HA token and breaking Slicer SSO.
     */
    private fun syncActivePrinterProfileConnection(newHost: String, newToken: String) {
        val activeName = prefs.getString("active_printer_profile", "")?.trim().orEmpty()
        if (activeName.isBlank()) return

        val profiles = readPrinterProfiles()
        var updated = false
        val synchronizedProfiles = JSONArray()
        for (i in 0 until profiles.length()) {
            val profile = profiles.optJSONObject(i) ?: continue
            if (profile.optString("name").equals(activeName, ignoreCase = true)) {
                profile.put("ha_host", newHost)
                profile.put("ha_token", newToken)
                updated = true
            }
            synchronizedProfiles.put(profile)
        }
        if (updated) {
            prefs.edit().putString("printer_profiles", synchronizedProfiles.toString()).apply()
        }
    }

    private fun isOfflineMode(): Boolean = prefs.getBoolean("offline_mode", false)

    private fun ensureNetworkAllowed() {
        if (isOfflineMode()) throw IOException("Mode hors ligne activé : les connexions réseau sont suspendues.")
    }

    private fun sensitivePinConfigured(): Boolean =
        !prefs.getString("sensitive_pin_salt", "").isNullOrBlank() &&
            !prefs.getString("sensitive_pin_hash", "").isNullOrBlank()

    private fun deriveSensitivePin(pin: CharArray, salt: ByteArray): ByteArray {
        val spec = javax.crypto.spec.PBEKeySpec(pin, salt, 120_000, 256)
        return try {
            javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun verifySensitivePin(pin: CharArray): Boolean {
        var saltToClear: ByteArray? = null
        var expectedToClear: ByteArray? = null
        var actualToClear: ByteArray? = null
        return try {
            val salt = android.util.Base64.decode(prefs.getString("sensitive_pin_salt", ""), android.util.Base64.NO_WRAP)
            saltToClear = salt
            val expected = android.util.Base64.decode(prefs.getString("sensitive_pin_hash", ""), android.util.Base64.NO_WRAP)
            expectedToClear = expected
            val actual = deriveSensitivePin(pin, salt)
            actualToClear = actual
            java.security.MessageDigest.isEqual(expected, actual)
        } catch (_: Exception) {
            false
        } finally {
            pin.fill('\u0000')
            saltToClear?.fill(0)
            expectedToClear?.fill(0)
            actualToClear?.fill(0)
        }
    }

    private fun requestSensitiveCommandAccess(onUnlocked: () -> Unit) {
        if (!sensitivePinConfigured() || System.currentTimeMillis() < sensitiveUnlockUntil) {
            onUnlocked()
            return
        }
        val pin = EditText(this).apply {
            hint = "Code PIN"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val lockIcon = TextView(this).apply {
            text = "🔒"
            textSize = 42f
            gravity = Gravity.CENTER
            contentDescription = "Commandes verrouillées"
            setPadding(0, 4, 0, 12)
        }
        val lockStatus = TextView(this).apply {
            text = "En attente du code"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(paletteMuted())
            alpha = 0.8f
            setPadding(0, 0, 0, 10)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(12, 4, 12, 4)
            addView(lockIcon, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(lockStatus, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(pin, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Commande protégée")
            .setMessage("Saisis ton code pour déverrouiller les commandes sensibles pendant 60 secondes.")
            .setView(panel).setNegativeButton("Annuler", null).setPositiveButton("Déverrouiller", null).create()
        dialog.setOnShowListener {
            val unlockButton = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            unlockButton.setOnClickListener {
                if (!unlockButton.isEnabled) return@setOnClickListener
                val value = pin.text.toString().toCharArray()
                pin.isEnabled = false
                unlockButton.isEnabled = false
                unlockButton.text = "Vérification…"
                lockStatus.text = "Vérification du code…"
                lockStatus.setTextColor(paletteAccent())
                lockStatus.alpha = 1f
                // Start visible feedback before the expensive PBKDF2 calculation.
                panel.animate().cancel()
                panel.scaleX = 0.97f
                panel.scaleY = 0.97f
                panel.animate().scaleX(1.025f).scaleY(1.025f).setDuration(170L)
                    .withEndAction {
                        panel.animate().scaleX(1f).scaleY(1f).setDuration(170L).start()
                    }.start()
                lockIcon.animate().cancel()
                lockIcon.animate().rotationBy(8f).setDuration(120L).withEndAction {
                    lockIcon.animate().rotation(0f).setDuration(120L).start()
                }.start()

                thread {
                    val valid = verifySensitivePin(value)
                    runOnUiThread {
                        if (isFinishing || isDestroyed || !dialog.isShowing) return@runOnUiThread
                        if (valid) {
                            sensitiveUnlockUntil = System.currentTimeMillis() + 60_000L
                            lockStatus.text = "Code accepté · déverrouillage…"
                            lockStatus.setTextColor(android.graphics.Color.rgb(76, 201, 120))
                            unlockButton.text = "Déverrouillage…"
                            panel.animate().cancel()
                            panel.scaleX = 0.97f
                            panel.scaleY = 0.97f
                            panel.animate().scaleX(1.02f).scaleY(1.02f).setDuration(150L)
                                .withEndAction {
                                    panel.animate().scaleX(1f).scaleY(1f).setDuration(170L).start()
                                }.start()
                            animateLockTransition(lockIcon, unlocked = true) {
                                if (!isFinishing && !isDestroyed) {
                                    dialog.dismiss()
                                    onUnlocked()
                                }
                            }
                        } else {
                            pin.isEnabled = true
                            unlockButton.isEnabled = true
                            unlockButton.text = "Déverrouiller"
                            lockStatus.text = "Code incorrect · réessaie."
                            lockStatus.setTextColor(android.graphics.Color.rgb(235, 90, 90))
                            pin.text?.clear()
                            message("Code incorrect. Aucune commande envoyée.")
                            lockIcon.animate().cancel()
                            lockIcon.animate().rotation(-12f).setDuration(70).withEndAction {
                                lockIcon.animate().rotation(12f).setDuration(70).withEndAction {
                                    lockIcon.animate().rotation(0f).setDuration(70).start()
                                }.start()
                            }.start()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showSensitiveCommandLockSettings() {
        if (!sensitivePinConfigured()) {
            showSensitivePinSetup()
            return
        }
        requestSensitiveCommandAccess {
            android.app.AlertDialog.Builder(this).setTitle("Verrouillage des commandes")
                .setMessage("Le verrouillage est activé. Tu peux le conserver ou le désactiver.")
                .setNegativeButton("Conserver", null)
                .setNeutralButton("Changer le code") { _, _ -> showSensitivePinSetup() }
                .setPositiveButton("Désactiver") { _, _ ->
                    prefs.edit().remove("sensitive_pin_salt").remove("sensitive_pin_hash").apply()
                    sensitiveUnlockUntil = 0L
                    message("Verrouillage des commandes désactivé.")
                }.show()
        }
    }

    private fun showSensitivePinSetup() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 8, 20, 4) }
        val first = EditText(this).apply {
            hint = "Nouveau code (6 à 12 chiffres)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val second = EditText(this).apply {
            hint = "Confirmer le code"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setSingleLine(true)
        }
        val lockIcon = TextView(this).apply {
            text = "🔓"
            textSize = 42f
            gravity = Gravity.CENTER
            contentDescription = "Verrouillage désactivé"
            setPadding(0, 4, 0, 12)
        }
        val setupStatus = TextView(this).apply {
            text = "Prêt à enregistrer le code"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(paletteMuted())
            setPadding(0, 0, 0, 10)
        }
        panel.gravity = Gravity.CENTER_HORIZONTAL
        panel.addView(lockIcon, 0, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        panel.addView(setupStatus)
        panel.addView(first)
        panel.addView(second)
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Activer le verrouillage")
            .setMessage("Le code est stocké sous forme dérivée dans le stockage chiffré Android. Il sera demandé avant les commandes sensibles. Il ne peut pas être récupéré : son changement ou sa désactivation exige le code actuel.")
            .setView(panel).setNegativeButton("Annuler", null).setPositiveButton("Enregistrer", null).create()
        dialog.setOnShowListener {
            val saveButton = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            saveButton.setOnClickListener {
                if (!saveButton.isEnabled) return@setOnClickListener
                val pin = first.text.toString()
                val confirm = second.text.toString()
                if (!pin.matches(Regex("^[0-9]{6,12}$")) || pin != confirm) {
                    setupStatus.text = "Les deux codes doivent être identiques (6 à 12 chiffres)."
                    setupStatus.setTextColor(android.graphics.Color.rgb(235, 90, 90))
                    message("Le code doit contenir 6 à 12 chiffres identiques dans les deux champs.")
                    return@setOnClickListener
                }
                saveButton.isEnabled = false
                saveButton.text = "Enregistrement…"
                first.isEnabled = false
                second.isEnabled = false
                setupStatus.text = "Enregistrement sécurisé du code…"
                setupStatus.setTextColor(paletteAccent())
                // Give immediate visual feedback, then derive the PIN off the UI thread.
                panel.animate().cancel()
                panel.scaleX = 0.97f
                panel.scaleY = 0.97f
                panel.animate().scaleX(1.025f).scaleY(1.025f).setDuration(170L)
                    .withEndAction {
                        panel.animate().scaleX(1f).scaleY(1f).setDuration(170L).start()
                    }.start()
                lockIcon.animate().cancel()
                lockIcon.animate().rotationBy(-8f).setDuration(120L).withEndAction {
                    lockIcon.animate().rotation(0f).setDuration(120L).start()
                }.start()

                thread {
                    val chars = pin.toCharArray()
                    val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
                    val hash = try { deriveSensitivePin(chars, salt) } finally { chars.fill('\u0000') }
                    val encodedSalt = android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP)
                    val encodedHash = android.util.Base64.encodeToString(hash, android.util.Base64.NO_WRAP)
                    salt.fill(0)
                    hash.fill(0)
                    runOnUiThread {
                        if (isFinishing || isDestroyed || !dialog.isShowing) return@runOnUiThread
                        first.text?.clear()
                        second.text?.clear()
                        prefs.edit()
                            .putString("sensitive_pin_salt", encodedSalt)
                            .putString("sensitive_pin_hash", encodedHash)
                            .apply()
                        sensitiveUnlockUntil = 0L
                        setupStatus.text = "Code enregistré · activation…"
                        setupStatus.setTextColor(android.graphics.Color.rgb(76, 201, 120))
                        animateLockTransition(lockIcon, unlocked = false) {
                            if (!isFinishing && !isDestroyed) dialog.dismiss()
                        }
                        message("Verrouillage activé. Le code sera demandé pour les commandes sensibles.")
                    }
                }
            }
        }
        dialog.show()
    }

    private fun animateLockTransition(icon: TextView, unlocked: Boolean, onEnd: () -> Unit) {
        icon.animate().cancel()
        icon.animate()
            .scaleX(0.15f)
            .scaleY(0.15f)
            .rotationY(90f)
            .setDuration(150L)
            .withEndAction {
                icon.text = if (unlocked) "🔓" else "🔒"
                icon.contentDescription = if (unlocked) "Commandes déverrouillées" else "Commandes verrouillées"
                icon.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .rotationY(0f)
                    .setDuration(220L)
                    .withEndAction(onEnd)
                    .start()
            }
            .start()
    }

    private fun toggleOfflineMode() {
        val enable = !isOfflineMode()
        prefs.edit().putBoolean("offline_mode", enable)
            .putString("monitor_connection_epoch", java.util.UUID.randomUUID().toString())
            .putBoolean("monitor_enabled", if (enable) false else monitorActive).apply()
        if (enable) {
            monitorActive = false
            stopService(Intent(this, PrinterMonitorService::class.java))
            sensitiveUnlockUntil = 0L
            message("Mode hors ligne activé. Bibliothèque, historiques et profils locaux restent accessibles.")
        } else {
            message("Mode hors ligne désactivé. Les connexions réseau peuvent reprendre.")
        }
        buildUi()
        refresh()
    }

    private fun request(
        path: String,
        method: String = "GET",
        body: RequestBody? = null,
        contentType: String? = null
    ): Request {
        ensureNetworkAllowed()
        val token = prefs.getString("token", "") ?: ""
        if (token.isBlank()) {
            throw IOException("Jeton Home Assistant manquant. Enregistre la configuration.")
        }
        if (host.isBlank()) {
            throw IOException("Adresse Home Assistant manquante.")
        }
        if (!isAllowedHomeAssistantUrl(host)) {
            throw IOException("Adresse Home Assistant invalide ou non autorisée.")
        }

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

    private fun prepareFilamentStockFromRefresh(
        result: Map<String, String>, id: Long, connection: RefreshConnection
    ): (() -> Unit)? {
        val printerName = connection.profileName.ifBlank { "Kobra X" }
        if (printerName.contains("Kobra X", ignoreCase = true) || monitorActive || connection.offline) return null
        val status = result["État"]?.lowercase().orEmpty()
        val isPrinting = status.contains("printing") || status.contains("impression") || status.contains("busy")
        if (!isPrinting) {
            return {
                if (!monitorActive) {
                    FilamentStockSync.applySample(prefs, 0.0, false, printerName, "", false)
                    prefs.edit().putBoolean("filament_sync_refresh_was_printing", false)
                        .remove("filament_sync_refresh_last_job").apply()
                }
            }
        }
        val entity = (prefs.getString("filament_usage_sensor_entity", "sensor.anycubic_kobra_x_filament_used")
            ?: "sensor.anycubic_kobra_x_filament_used").trim()
        if (!entity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) return null
        return try {
            val response = http.newCall(refreshRequest(id, connection, "/api/states/$entity")).execute()
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) return null
            val payload = JSONObject(raw)
            val stateValue = payload.optString("state", "")
            val unit = payload.optJSONObject("attributes")?.optString("unit_of_measurement", "g") ?: "g"
            val grams = FilamentStockSync.parseGrams(stateValue, unit) ?: return null
            val jobKey = result["Fichier"]?.take(180)?.takeIf { it.isNotBlank() } ?: "job-inconnu"
            val applySample: () -> Unit = {
                if (!monitorActive) {
                    val previousJob = prefs.getString("filament_sync_refresh_last_job", "") ?: ""
                    val wasPrinting = prefs.getBoolean("filament_sync_refresh_was_printing", false)
                    val newPrintDetected = !wasPrinting || (previousJob.isNotBlank() && previousJob != jobKey)
                    val sync = FilamentStockSync.applySample(prefs, grams, true, printerName, jobKey, newPrintDetected)
                    prefs.edit().putBoolean("filament_sync_refresh_was_printing", true)
                        .putString("filament_sync_refresh_last_job", jobKey).apply()
                    if (sync.deductedGrams > 0.0001) {
                        PrinterHistory.recordEvent(
                            prefs, "filament_consumption",
                            String.format(java.util.Locale.FRANCE,
                                "%.2f g consommés ; %.1f g restants sur la bobine active. %s",
                                sync.deductedGrams, sync.remainingGrams ?: 0.0, sync.message)
                        )
                    }
                }
            }
            applySample
        } catch (_: Exception) {
            null
        }
    }

    private fun showPrinterUnavailableVisual(show: Boolean) {
        if (!::printerUnavailableView.isInitialized || !::statusText.isInitialized || !::progress.isInitialized) return
        printerUnavailableView.visibility = if (show) View.VISIBLE else View.GONE
        statusText.visibility = if (show) View.GONE else View.VISIBLE
        progress.visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun updateHomeAssistantSettingsStatus(text: String, color: Int) {
        val update = {
            if (::homeAssistantSettingsStatusText.isInitialized) {
                homeAssistantSettingsStatusText.text = text
                homeAssistantSettingsStatusText.setTextColor(color)
            }
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) update()
        else runOnUiThread { update() }
    }

    private fun currentRefreshConnection(): RefreshConnection {
        val profile = activePrinterProfile()
        return RefreshConnection(
            host,
            prefs.getString("token", "").orEmpty(),
            prefs.getString("active_printer_profile", "").orEmpty(),
            selectedPrinterModel()?.id,
            profile?.optJSONObject("entities")?.toString() ?: "{}",
            isOfflineMode()
        )
    }

    private fun refreshStillCurrent(id: Long, connection: RefreshConnection): Boolean =
        latestRefresh.isCurrent(id) && currentRefreshConnection() == connection && !connection.offline

    private fun refreshRequest(id: Long, connection: RefreshConnection, path: String): Request {
        if (!refreshStillCurrent(id, connection)) throw IOException("Actualisation remplacée.")
        if (connection.token.isBlank()) throw IOException("Jeton Home Assistant manquant.")
        if (!isAllowedHomeAssistantUrl(connection.host)) throw IOException("Adresse Home Assistant invalide ou non autorisée.")
        return Request.Builder().url(connection.host + path)
            .header("Authorization", "Bearer ${connection.token}")
            .header("Accept", "application/json")
            .get().build()
    }

    private fun finishRefresh(id: Long, connection: RefreshConnection): Boolean =
        latestRefresh.finish(id) && !isFinishing && !isDestroyed &&
            currentRefreshConnection() == connection && !connection.offline

    private fun refresh() {
        val connection = currentRefreshConnection()
        if (connection.offline) {
            latestRefresh.invalidate()
            updatePrinterConnection(false)
            if (::statusText.isInitialized) statusText.text = "Mode hors ligne · données réseau non actualisées"
            updateHomeAssistantSettingsStatus("Non vérifié (mode hors ligne)", paletteMuted())
            if (::instanceConnectionText.isInitialized) instanceConnectionText.text = "Home Assistant : non vérifié (mode hors ligne)"
            if (::printerConnectionText.isInitialized) printerConnectionText.text = "Imprimante : non vérifiée"
            return
        }
        if (!::statusText.isInitialized) return
        val refreshId = latestRefresh.begin(connection) ?: return
        // Never allow printer-specific actions until the current profile has responded.
        updatePrinterConnection(false)
        showPrinterUnavailableVisual(false)
        statusText.setTextColor(Color.WHITE)
        progress.progress = 0
        if (connection.modelId != "kobra_x") {
            statusText.text = "Lecture du profil Home Assistant…"
            updateHomeAssistantSettingsStatus("Vérification…", paletteMuted())
            if (::instanceConnectionText.isInitialized) instanceConnectionText.text = "Home Assistant : vérification…"
            if (::printerConnectionText.isInitialized) printerConnectionText.text = "Imprimante : vérification…"
            thread {
                try {
                    val apiResponse = http.newCall(refreshRequest(refreshId, connection, "/api/")).execute()
                    val apiBody = apiResponse.body?.string().orEmpty()
                    if (!apiResponse.isSuccessful) throw IOException("API Home Assistant " + apiResponse.code + " : " + apiBody)
                    val entities = JSONObject(connection.entitiesJson)
                    val values = linkedMapOf<String, String>()
                    val fields = linkedMapOf(
                        "État" to "status",
                        "Progression" to "progress",
                        "Buse" to "nozzle",
                        "Plateau" to "bed",
                        "Temps restant" to "remaining",
                        "Fichier" to "file"
                    )
                    for ((label, key) in fields) {
                        val entity = entities.optString(key).trim()
                        if (!entity.matches(Regex("^[a-z_]+\\.[a-zA-Z0-9_]+$"))) continue
                        try {
                            val response = http.newCall(refreshRequest(refreshId, connection, "/api/states/$entity")).execute()
                            val raw = response.body?.string().orEmpty()
                            if (response.isSuccessful) values[label] = JSONObject(raw).optString("state", "—")
                        } catch (_: Exception) {}
                    }
                    runOnUiThread {
                        if (!finishRefresh(refreshId, connection)) return@runOnUiThread
                        instanceConnectionText.text = "Home Assistant : connecté"
                        instanceConnectionText.setTextColor(Color.rgb(46, 190, 110))
                        updateHomeAssistantSettingsStatus("Connecté", Color.rgb(46, 190, 110))
                        val printerState = values["État"].orEmpty().lowercase(java.util.Locale.ROOT)
                        val available = printerState.isNotBlank() && printerState !in setOf("—", "unknown", "unavailable", "none", "offline", "disconnected")
                        printerConnectionText.text = if (available) "Imprimante : connectée · ${values["État"]}" else "Imprimante : entités non configurées / indisponibles"
                        printerConnectionText.setTextColor(if (available) Color.rgb(46, 190, 110) else Color.rgb(235, 166, 55))
                        updatePrinterConnection(available)
                        showPrinterUnavailableVisual(!available)
                        statusText.setTextColor(Color.WHITE)
                        progress.progress = values["Progression"]?.toFloatOrNull()?.toInt()?.coerceIn(0, 100) ?: 0
                        statusText.text = if (values.isEmpty()) "Aucune entité de télémétrie configurée. Appuie sur « Configurer les entités Home Assistant »." else values.entries.joinToString("\n") { "${it.key} : ${it.value}" }
                        prefs.edit().putBoolean("monitor_last_connected", true).apply()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (!finishRefresh(refreshId, connection)) return@runOnUiThread
                        instanceConnectionText.text = "Home Assistant : déconnecté / inaccessible"
                        instanceConnectionText.setTextColor(Color.rgb(235, 80, 80))
                        updateHomeAssistantSettingsStatus("Déconnecté / inaccessible", Color.rgb(235, 80, 80))
                        printerConnectionText.text = "Imprimante : non vérifiable"
                        printerConnectionText.setTextColor(paletteMuted())
                        updatePrinterConnection(false)
                        showPrinterUnavailableVisual(false)
                        progress.progress = 0
                        statusText.text = "ERREUR DE CONNEXION À HOME ASSISTANT\n\nVérifie que Tailscale est bien activé sur ton téléphone et que la connexion est établie. Si Tailscale est déjà actif, vérifie aussi l'adresse Home Assistant et le réseau.\n\nDétail : ${e.message ?: "connexion impossible"}"
                        statusText.setTextColor(Color.rgb(235, 105, 105))
                        prefs.edit().putBoolean("monitor_last_connected", false).apply()
                    }
                }
            }
            return
        }
        statusText.text = "Récupération des données…"
        updateHomeAssistantSettingsStatus("Vérification…", paletteMuted())
        if (::instanceConnectionText.isInitialized) instanceConnectionText.text = "Home Assistant : vérification…"
        if (::printerConnectionText.isInitialized) printerConnectionText.text = "Imprimante : vérification…"

        thread {
            var haReachable = false
            try {
                val apiResponse = http.newCall(refreshRequest(refreshId, connection, "/api/")).execute()
                val apiBody = apiResponse.body?.string().orEmpty()
                if (!apiResponse.isSuccessful) throw IOException("API Home Assistant " + apiResponse.code + " : " + apiBody)
                haReachable = true
                val result = linkedMapOf<String, String>()

                for ((name, entity) in ids) {
                    val response = http.newCall(
                        refreshRequest(refreshId, connection, "/api/states/$entity")
                    ).execute()

                    val raw = response.body?.string().orEmpty()

                    if (!response.isSuccessful) {
                        throw IOException("HA ${response.code} : $raw")
                    }

                    result[name] = JSONObject(raw).optString("state", "—")
                }
                val maintenanceState = (result["État"] ?: "").trim().lowercase(java.util.Locale.ROOT)
                val maintenancePrinting = maintenanceState.contains("printing") ||
                    maintenanceState.contains("impression") || maintenanceState.contains("busy") ||
                    maintenanceState.contains("paused") || maintenanceState.contains("pause")
                val maintenanceFinished = maintenanceState.contains("idle") ||
                    maintenanceState.contains("finished") || maintenanceState.contains("complete") ||
                    maintenanceState.contains("terminé") || maintenanceState.contains("ready")
                if (!refreshStillCurrent(refreshId, connection)) throw IOException("Actualisation remplacée.")
                var maintenanceSample: (() -> Unit)? = null
                val maintenanceEntity = MaintenanceTracker.hoursEntity(prefs)
                val jobTimeEntity = MaintenanceTracker.jobTimeEntity(prefs)
                if (maintenanceEntity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) {
                    try {
                        val sensorResponse = http.newCall(refreshRequest(refreshId, connection, "/api/states/$maintenanceEntity")).execute()
                        val sensorRaw = sensorResponse.body?.string().orEmpty()
                        if (sensorResponse.isSuccessful) {
                            val sensor = JSONObject(sensorRaw)
                            val unit = sensor.optJSONObject("attributes")?.optString("unit_of_measurement").orEmpty()
                            val stateValue = sensor.optString("state", "")
                            maintenanceSample = { MaintenanceTracker.syncHoursFromEntity(prefs, stateValue, unit) }
                        }
                    } catch (_: Exception) {
                        // Le compteur cumulatif configuré reste prioritaire ; aucune source parallèle n'est ajoutée.
                    }
                } else if (jobTimeEntity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) {
                    try {
                        val sensorResponse = http.newCall(refreshRequest(refreshId, connection, "/api/states/$jobTimeEntity")).execute()
                        val sensorRaw = sensorResponse.body?.string().orEmpty()
                        if (sensorResponse.isSuccessful) {
                            val sensor = JSONObject(sensorRaw)
                            val unit = sensor.optJSONObject("attributes")?.optString("unit_of_measurement").orEmpty()
                            val stateValue = sensor.optString("state", "")
                            maintenanceSample = {
                                MaintenanceTracker.recordJobElapsedTimeSample(
                                    prefs, stateValue, unit, maintenancePrinting,
                                    completed = maintenanceFinished,
                                    jobKey = result["Fichier"] ?: ""
                                )
                            }
                        }
                    } catch (_: Exception) {
                        // Ne pas mélanger le capteur par impression avec le comptage estimé.
                    }
                }
                result["Fin estimée"] = estimatedFinishLabel(result["Temps restant"] ?: "")
                val stockSample = prepareFilamentStockFromRefresh(result, refreshId, connection)
                val filamentEntity = prefs.getString("filament_sensor_entity", "")?.trim().orEmpty()
                if (filamentEntity.matches(Regex("^[a-z_]+\\.[a-z0-9_]+$"))) {
                    try {
                        val sensorResponse = http.newCall(refreshRequest(refreshId, connection, "/api/states/$filamentEntity")).execute()
                        val sensorRaw = sensorResponse.body?.string().orEmpty()
                        result["Filament"] = if (sensorResponse.isSuccessful) JSONObject(sensorRaw).optString("state", "—") else "Indisponible"
                    } catch (_: Exception) {
                        result["Filament"] = "Indisponible"
                    }
                }

                runOnUiThread {
                    if (!finishRefresh(refreshId, connection)) return@runOnUiThread
                    runCatching {
                        maintenanceSample?.invoke()
                        MaintenanceTracker.recordPrintObservation(
                            prefs,
                            maintenancePrinting,
                            System.currentTimeMillis(),
                            accumulate = maintenanceEntity.isBlank() && jobTimeEntity.isBlank(),
                            completed = maintenanceFinished
                        )
                    }
                    runCatching { stockSample?.invoke() }
                    val percentage =
                        result["Progression"]?.toFloatOrNull()?.toInt() ?: 0

                    statusText.setTextColor(Color.WHITE)
                    progress.progress = percentage.coerceIn(0, 100)
                    // Background monitoring owns periodic telemetry while active; avoid duplicate samples.
                    if (!monitorActive) {
                        PrinterHistory.recordSample(prefs, percentage, result["Buse"]?.toFloatOrNull(), result["Plateau"]?.toFloatOrNull())
                    }

                    val printerState = (result["État"] ?: "").trim().lowercase(java.util.Locale.ROOT)
                    val printerAvailable = printerState.isNotBlank() &&
                        printerState !in setOf("—", "unknown", "unavailable", "none", "offline", "disconnected")
                    instanceConnectionText.text = "Home Assistant : connecté"
                    instanceConnectionText.setTextColor(Color.rgb(46, 190, 110))
                    updateHomeAssistantSettingsStatus("Connecté", Color.rgb(46, 190, 110))
                    printerConnectionText.text = if (printerAvailable) {
                        "Imprimante : connectée · " + (result["État"] ?: "")
                    } else {
                        "Imprimante : non connectée / indisponible"
                    }
                    printerConnectionText.setTextColor(if (printerAvailable) Color.rgb(46, 190, 110) else Color.rgb(235, 166, 55))
                    updatePrinterConnection(printerAvailable)
                    showPrinterUnavailableVisual(!printerAvailable)
                    statusText.text = result.entries.joinToString("\n") {
                        "${it.key} : ${it.value}"
                    }
                    if (::completedPrintCountText.isInitialized) {
                        completedPrintCountText.text = "Impressions terminées observées : ${PrinterHistory.completedPrintCount(prefs)}"
                    }
                    prefs.edit().putBoolean("monitor_last_connected", true).apply()
                    KobraStatusWidget.updateWidgets(
                        this@MainActivity,
                        "État : " + (result["État"] ?: "—") + " · " + percentage + " %",
                        percentage
                    )

                    message("Données mises à jour.")
                }

            } catch (e: Exception) {
                runOnUiThread {
                    if (!finishRefresh(refreshId, connection)) return@runOnUiThread
                    if (haReachable) {
                        instanceConnectionText.text = "Home Assistant : connecté"
                        instanceConnectionText.setTextColor(Color.rgb(46, 190, 110))
                        updateHomeAssistantSettingsStatus("Connecté", Color.rgb(46, 190, 110))
                        printerConnectionText.text = "Imprimante : état non vérifiable (entités HA indisponibles)"
                        printerConnectionText.setTextColor(Color.rgb(235, 166, 55))
                        updatePrinterConnection(false)
                        showPrinterUnavailableVisual(true)
                        progress.progress = 0
                        statusText.text = "Télémétrie de l’imprimante indisponible."
                        prefs.edit().putBoolean("monitor_last_connected", true).apply()
                        message("Home Assistant est connecté, mais la télémétrie de l'imprimante est indisponible : " + e.message)
                    } else {
                        instanceConnectionText.text = "Home Assistant : déconnecté / inaccessible"
                        instanceConnectionText.setTextColor(Color.rgb(235, 80, 80))
                        updateHomeAssistantSettingsStatus("Déconnecté / inaccessible", Color.rgb(235, 80, 80))
                        printerConnectionText.text = "Imprimante : non vérifiable (instance inaccessible)"
                        printerConnectionText.setTextColor(paletteMuted())
                        updatePrinterConnection(false)
                        showPrinterUnavailableVisual(false)
                        progress.progress = 0
                        val wasConnected = prefs.getBoolean("monitor_last_connected", false)
                        // Background monitoring owns connection notifications to avoid duplicate alerts.
                        if (wasConnected && !monitorActive) PrinterHistory.recordEvent(prefs, "connection", "Connexion Home Assistant perdue.")
                        prefs.edit().putBoolean("monitor_last_connected", false).apply()
                        KobraStatusWidget.updateWidgets(this@MainActivity, "HA indisponible", 0)
                        statusText.text = "ERREUR DE CONNEXION À HOME ASSISTANT\n\nVérifie que Tailscale est bien activé sur ton téléphone et que la connexion est établie. Si Tailscale est déjà actif, vérifie aussi l'adresse Home Assistant et le réseau.\n\nDétail : ${e.message ?: "connexion impossible"}"
                        statusText.setTextColor(Color.rgb(235, 105, 105))
                        message("Connexion impossible à Home Assistant. Vérifie que Tailscale est activé sur ton téléphone.")
                    }
                }
            }
        }
    }

    /**
     * Interroge uniquement l'API de télémétrie LAN du slicer.
     * Aucun endpoint de commande ou d'impression n'est appelé ici.
     */
    private fun refreshPrinterStatus() {
        if (isOfflineMode()) { message("Mode hors ligne : statut LAN non actualisé."); return }
        if (!::printerLanText.isInitialized) return

        val base = (prefs.getString("slicer_url", "http://100.119.86.121:8098") ?: "").trimEnd('/')
        val apiToken = prefs.getString("token", "") ?: ""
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
        if (domain in setOf("button", "select", "number", "light") && !requirePrinterConnection()) return
        val dispatch = { dispatchService(domain, service, data) }
        if (domain in setOf("button", "select", "number")) {
            requestSensitiveCommandAccess(dispatch)
        } else {
            dispatch()
        }
    }

    private fun dispatchService(domain: String, service: String, data: JSONObject) {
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
        if (!requirePrinterConnection()) return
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

        if (requestCode == 41 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                val name = selectedFileName(uri)
                if (!name.lowercase().endsWith(".gcode") && !name.lowercase().endsWith(".gco")) {
                    message("Seuls les fichiers G-code (.gcode, .gco) peuvent être envoyés à l'imprimante.")
                    return
                }
                android.app.AlertDialog.Builder(this)
                    .setTitle("Envoyer et démarrer ?")
                    .setMessage("Fichier : $name\nVérifie qu'il est tranché pour la Kobra X, que le plateau est libre et que l'imprimante est prête.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Envoyer / démarrer") { _, _ -> upload(uri) }
                    .show()
            }
            return
        }

        if (requestCode == 42 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                ModelPreviewDialog(this, uri) { scaledFile, options -> sliceModel(uri, scaledFile, options) }.show()
            }
            return
        }

        if (requestCode == 47 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { compareInfillConfigs(it) }
            return
        }

        if (requestCode == 44 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { analyzeGcode(it) }
            return
        }

        if (requestCode == 46 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { previewGcode(it) }
            return
        }

        if (requestCode == 45 && resultCode == Activity.RESULT_OK) {
            data?.data?.let { importIntoLibrary(it) }
            return
        }

        if (requestCode == 52) {
            val destination = data?.data
            val history = pendingHistoryExport
            pendingHistoryExport = null
            if (resultCode == Activity.RESULT_OK && destination != null && history != null) {
                try {
                    contentResolver.openOutputStream(destination)?.use { output ->
                        output.write(history.toByteArray(Charsets.UTF_8))
                    } ?: throw IOException("Destination d'export inaccessible.")
                    message("Historique JSON exporté. Aucun jeton ni mot de passe n'est inclus.")
                } catch (e: Exception) {
                    message("Export de l'historique impossible : ${e.message}")
                }
            }
            return
        }

        if (requestCode == 51) {
            val destination = data?.data
            val report = pendingDiagnosticsReport
            pendingDiagnosticsReport = null
            if (resultCode == Activity.RESULT_OK && destination != null && report != null) {
                try {
                    contentResolver.openOutputStream(destination)?.use { output ->
                        output.write(report.toByteArray(Charsets.UTF_8))
                    } ?: throw IOException("Destination de rapport inaccessible.")
                    message("Rapport de diagnostic exporté sans jetons ni mots de passe.")
                } catch (e: Exception) {
                    message("Export du diagnostic impossible : ${e.message}")
                }
            }
            return
        }

        if (requestCode == 49) {
            val destination = data?.data
            val password = pendingProfileBackupPassword
            pendingProfileBackupPassword = null
            if (resultCode == Activity.RESULT_OK && destination != null && password != null) {
                thread {
                    try {
                        val appData = JSONObject()
                        val includedKeys = setOf("anyremote_projects_v1", "anyremote_accessories_v1", "print_cost_estimates_v1",
                            "print_time_comparisons_v1", "printer_event_history", "printer_telemetry_history")
                        for ((key, value) in prefs.all) {
                            if ((key in includedKeys || key.startsWith("printer_specs_v1_")) && value is String) appData.put(key, value)
                        }
                        val transformHistory = getSharedPreferences("anyremote_model_transform_history", MODE_PRIVATE)
                            .getString("items", "[]") ?: "[]"
                        val backup = JSONObject()
                            .put("format", "kxremote-profile-backup-v2")
                            .put("created_at", System.currentTimeMillis())
                            .put("printer_profiles", JSONArray(prefs.getString("printer_profiles", "[]") ?: "[]"))
                            .put("active_printer_profile", prefs.getString("active_printer_profile", ""))
                            .put("host", prefs.getString("host", ""))
                            .put("token", prefs.getString("token", ""))
                            .put("slicer_url", prefs.getString("slicer_url", ""))
                            .put("filament_inventory", JSONArray(prefs.getString("filament_inventory", "[]") ?: "[]"))
                            .put("app_data", appData)
                            .put("transform_history", JSONArray(transformHistory))
                        val encrypted = ProfileBackup.encrypt(backup.toString().toByteArray(Charsets.UTF_8), password)
                        contentResolver.openOutputStream(destination)?.use { it.write(encrypted) }
                            ?: throw IOException("Destination de sauvegarde inaccessible.")
                        runOnUiThread { message("Sauvegarde chiffrée enregistrée. Conserve le mot de passe séparément.") }
                    } catch (e: Exception) {
                        runOnUiThread { message("Export impossible : ${e.message}") }
                    } finally { password.fill(0.toChar()) }
                }
            } else password?.fill('\u0000')
            return
        }

        if (requestCode == 50) {
            if (resultCode == Activity.RESULT_OK) data?.data?.let { uri -> showImportBackupPassword(uri) }
            return
        }

        if (requestCode == 48) {
            val destination = data?.data
            val source = pendingTimelapseFile
            pendingTimelapseFile = null
            if (resultCode == Activity.RESULT_OK && destination != null && source != null) {
                try {
                    contentResolver.openOutputStream(destination)?.use { output ->
                        source.inputStream().use { input -> input.copyTo(output) }
                    } ?: throw IOException("Impossible d'ouvrir le fichier GIF de destination.")
                    message("Timelapse GIF enregistré.")
                } catch (e: Exception) {
                    message("Enregistrement du timelapse impossible : ${e.message}")
                } finally {
                    source.delete()
                }
            } else {
                source?.delete()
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

    private fun chooseFile() {
        if (!requirePrinterConnection()) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(intent, 41)
    }

    private fun selectedFileName(uri: android.net.Uri): String {
        return contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        } ?: "print.gcode"
    }

    private fun upload(uri: android.net.Uri) {
        message("Préparation du fichier G-code…")
        thread {
            var tempFile: File? = null
            try {
                val name = selectedFileName(uri)
                if (!name.lowercase().endsWith(".gcode") && !name.lowercase().endsWith(".gco")) throw IOException("Seuls les fichiers G-code (.gcode, .gco) sont acceptés.")
                val temp = File(cacheDir, name.replace(Regex("[^A-Za-z0-9._()+ -]"), "_"))
                tempFile = temp
                val input = contentResolver.openInputStream(uri) ?: throw IOException("Impossible de lire le fichier sélectionné.")
                input.use { source -> temp.outputStream().use { output -> source.copyTo(output) } }
                runOnUiThread { sendGcodeFile(temp, deleteWhenFinished = true) }
            } catch (e: Exception) {
                tempFile?.delete()
                runOnUiThread { message("Échec de la préparation : ${e.message}") }
            }
        }
    }

    private fun sendGcodeFile(file: File, deleteWhenFinished: Boolean = false) {
        requestSensitiveCommandAccess { sendGcodeFileUnlocked(file, deleteWhenFinished) }
    }

    private fun sendGcodeFileUnlocked(file: File, deleteWhenFinished: Boolean = false, expectedConnection: RefreshConnection? = null) {
        if (isOfflineMode()) {
            if (deleteWhenFinished) file.delete()
            message("Mode hors ligne activé : aucun G-code envoyé.")
            return
        }
        message("Envoi du G-code à Home Assistant…")
        thread {
            try {
                if (!file.isFile || file.length() == 0L || file.length() > 100L * 1024 * 1024) throw IOException("Fichier absent, vide ou supérieur à 100 Mo.")
                if (!file.name.lowercase().endsWith(".gcode") && !file.name.lowercase().endsWith(".gco")) throw IOException("Seuls les fichiers G-code (.gcode, .gco) sont acceptés.")
                val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file", file.name, file.asRequestBody("application/octet-stream".toMediaType()))
                    .addFormDataPart("select", "true")
                    .addFormDataPart("print", "true")
                    .build()
                val uploadRequest = if (expectedConnection != null) {
                    if (currentRefreshConnection() != expectedConnection || !printerIsConnected ||
                        expectedConnection.offline || !isAllowedHomeAssistantUrl(expectedConnection.host) ||
                        expectedConnection.token.isBlank()) throw IOException("Connexion ou profil modifié : envoi annulé.")
                    Request.Builder().url(expectedConnection.host + "/api/files/local")
                        .header("Authorization", "Bearer ${expectedConnection.token}")
                        .header("Accept", "application/json").post(multipart).build()
                } else request("/api/files/local", "POST", multipart)
                http.newCall(uploadRequest).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IOException("Envoi refusé (HTTP ${response.code}) : $raw")
                }
                PrinterHistory.recordEvent(prefs, "gcode_sent", "G-code envoyé à Home Assistant : " + file.name + ".")
                runOnUiThread {
                    message("G-code envoyé à Home Assistant. La demande de démarrage a été transmise ; vérifie l’écran de la Kobra X et surveille la première couche.")
                    refresh()
                }
            } catch (e: Exception) {
                runOnUiThread { message("Échec de l’envoi : ${e.message}") }
            } finally {
                if (deleteWhenFinished) file.delete()
            }
        }
    }

    private fun selectedPrinterModel(): AnycubicPrinterModel? {
        val profile = activePrinterProfile()
        if (profile == null) {
            // Preserve the original single-printer experience only for installations that have no profiles yet.
            return if (readPrinterProfiles().length() == 0) AnycubicPrinterCatalog.find("kobra_x") else null
        }
        return AnycubicPrinterCatalog.find(profile.optString("model_id"))
            ?: AnycubicPrinterCatalog.infer(profile.optString("name"))
    }

    private fun isKobraXPrinterSelected(): Boolean =
        selectedPrinterModel()?.id == "kobra_x"

    private fun showPrinterEntityConfig() {
        val profile = activePrinterProfile()
        if (profile == null) {
            message("Enregistre d'abord un profil d'imprimante.")
            return
        }
        val fields = linkedMapOf(
            "status" to "État / statut (sensor.)",
            "progress" to "Progression en % (sensor.)",
            "nozzle" to "Température buse (sensor., FDM)",
            "bed" to "Température plateau (sensor., FDM)",
            "remaining" to "Temps restant (sensor.)",
            "file" to "Nom du fichier (sensor.)",
            "pause" to "Bouton pause (button.)",
            "resume" to "Bouton reprise (button.)",
            "stop" to "Bouton arrêt (button.)",
            "camera" to "Caméra (camera.)"
        )
        val defaults = profile.optJSONObject("entities") ?: JSONObject()
        val inputs = linkedMapOf<String, EditText>()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 8, 22, 8)
        }
        panel.addView(label(
            "Profil : ${profile.optString("name")} · ${profile.optString("model_name", "Anycubic")}\nRenseigne les identifiants réellement présents dans Home Assistant. Laisse vide les fonctions absentes.",
            12f, Color.DKGRAY
        ))
        for ((key, caption) in fields) {
            val input = EditText(this).apply {
                hint = caption
                setSingleLine(true)
                setText(defaults.optString(key, ""))
                textSize = 13f
            }
            inputs[key] = input
            panel.addView(input)
        }
        val scroll = ScrollView(this).apply { addView(panel) }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Entités Home Assistant")
            .setView(scroll)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val updatedEntities = JSONObject()
                val domains = mapOf(
                    "status" to setOf("sensor", "binary_sensor"),
                    "progress" to setOf("sensor"),
                    "nozzle" to setOf("sensor"),
                    "bed" to setOf("sensor"),
                    "remaining" to setOf("sensor"),
                    "file" to setOf("sensor"),
                    "pause" to setOf("button"),
                    "resume" to setOf("button"),
                    "stop" to setOf("button"),
                    "camera" to setOf("camera")
                )
                for ((key, input) in inputs) {
                    val entity = input.text.toString().trim()
                    if (entity.isBlank()) continue
                    val domain = entity.substringBefore('.', "")
                    if (!entity.matches(Regex("^[a-z_]+\\.[a-zA-Z0-9_]+$")) ||
                        domain !in (domains[key] ?: emptySet())) {
                        message("Identifiant invalide pour « ${fields[key]} » : $entity")
                        return@setOnClickListener
                    }
                    updatedEntities.put(key, entity)
                }
                val all = readPrinterProfiles()
                val saved = org.json.JSONArray()
                for (i in 0 until all.length()) {
                    val item = all.optJSONObject(i) ?: continue
                    if (item.optString("name").equals(profile.optString("name"), true)) {
                        item.put("entities", updatedEntities)
                    }
                    saved.put(item)
                }
                prefs.edit().putString("printer_profiles", saved.toString()).apply()
                dialog.dismiss()
                buildUi()
                refresh()
                message("Entités enregistrées pour « ${profile.optString("name")} ».")
            }
        }
        dialog.show()
    }

    private fun readPrinterProfiles(): org.json.JSONArray = try {
        org.json.JSONArray(prefs.getString("printer_profiles", "[]") ?: "[]")
    } catch (_: Exception) { org.json.JSONArray() }

    private fun activePrinterProfile(): JSONObject? {
        val activeName = prefs.getString("active_printer_profile", "") ?: return null
        val profiles = readPrinterProfiles()
        for (i in 0 until profiles.length()) {
            val item = profiles.optJSONObject(i) ?: continue
            if (item.optString("name").equals(activeName, true)) return item
        }
        return null
    }

    private fun activatePrinterProfile(profile: JSONObject) {
        val selectedName = profile.optString("name").trim()
        val selectedHost = profile.optString("ha_host").trim().trimEnd('/')
        val selectedToken = profile.optString("ha_token")
        val selectedSlicerUrl = profile.optString("slicer_url").trim().trimEnd('/')
        if (selectedName.isBlank() || !isAllowedHomeAssistantUrl(selectedHost) || selectedToken.isBlank() ||
            (selectedSlicerUrl.isNotBlank() && !isAllowedSlicerUrl(selectedSlicerUrl))) {
            message("Profil incomplet ou invalide : vérifie Home Assistant et le slicer dans la gestion des imprimantes.")
            return
        }
        host = selectedHost
        prefs.edit()
            .putString("host", selectedHost)
            .putString("token", selectedToken)
            .putString("slicer_url", selectedSlicerUrl)
            .remove("slicer_token")
            .putString("active_printer_profile", selectedName)
            .putString("monitor_connection_epoch", java.util.UUID.randomUUID().toString())
            .apply()
        if (selectedPrinterModel()?.id != "kobra_x") {
            monitorActive = false
            prefs.edit().putBoolean("monitor_enabled", false).apply()
            stopService(Intent(this, PrinterMonitorService::class.java))
        }
        buildUi()
        refresh()
        message("Imprimante « $selectedName » sélectionnée.")
    }

    private fun loadPrinterTileImage(imageView: ImageView, imageUrl: String) {
        if (imageUrl.isBlank()) return
        imageView.tag = imageUrl
        thread {
            try {
                val imageRequest = Request.Builder().url(imageUrl)
                    .header("User-Agent", "AnyRemote/1.5.2")
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .get().build()
                val bitmap = printerImageHttp.newCall(imageRequest).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Image HTTP ${response.code}")
                    val bytes = response.body?.bytes() ?: throw IOException("Image vide")
                    if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) throw IOException("Image invalide")
                    val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                        ?: throw IOException("Format d'image inconnu")
                }
                runOnUiThread {
                    if (imageView.tag == imageUrl) {
                        imageView.setImageBitmap(bitmap)
                        imageView.alpha = 0f
                        imageView.animate().alpha(1f).setDuration(260L).start()
                    }
                }
            } catch (_: Exception) {
                // Keep the neutral model placeholder when the official image cannot be reached.
            }
        }
    }

    private fun renderPrinterTiles(container: LinearLayout) {
        container.removeAllViews()
        val profiles = readPrinterProfiles()
        val activeName = prefs.getString("active_printer_profile", "") ?: ""
        val tileRows = mutableListOf<LinearLayout>()
        var currentRow: LinearLayout? = null
        var tileAnimationIndex = 0

        fun addTile(
            title: String,
            subtitle: String,
            localDrawableRes: Int?,
            imageUrl: String?,
            active: Boolean,
            onClick: () -> Unit
        ) {
            if (currentRow == null || currentRow!!.childCount >= 2) {
                currentRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                }
                tileRows.add(currentRow!!)
                container.addView(currentRow, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(8, 8, 8, 10)
                background = roundedBackground(
                    if (active) paletteRaised() else paletteSurface(),
                    16f,
                    if (active) paletteAccent() else if (darkTheme) Color.rgb(48, 65, 87) else Color.rgb(218, 226, 237)
                )
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    animateButtonPress(this)
                    onClick()
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(4, 4, 4, 6)
                }
            }
            val pad = (4 * resources.displayMetrics.density).toInt()
            val photo = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Illustration $title"
                setBackgroundColor(Color.TRANSPARENT)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (104 * resources.displayMetrics.density).toInt()
                )
                setImageResource(localDrawableRes ?: R.drawable.ic_printer_fallback_fdm)
            }
            if (active) {
                card.addView(label("● IMPRIMANTE ACTIVE", 11f, paletteAccent(), true).apply {
                    gravity = Gravity.CENTER
                    setPadding(4, 2, 4, 6)
                })
            }
            card.addView(photo)
            if (localDrawableRes == null && !imageUrl.isNullOrBlank()) {
                loadPrinterTileImage(photo, imageUrl)
            }
            card.addView(label(title, 14f, paletteText(), true).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                setPadding(2, 8, 2, 2)
            })
            card.addView(label(subtitle, 11f, if (active) paletteAccent() else paletteMuted(), active).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                setPadding(2, 2, 2, 0)
            })
            currentRow!!.addView(card)
            animateEntrance(card, tileAnimationIndex * 55L, 12f, 230L)
            tileAnimationIndex++
        }

        for (i in 0 until profiles.length()) {
            val profile = profiles.optJSONObject(i) ?: continue
            val name = profile.optString("name").trim()
            if (name.isBlank()) continue
            val model = AnycubicPrinterCatalog.find(profile.optString("model_id"))
                ?: AnycubicPrinterCatalog.infer(name)
            val modelName = profile.optString("model_name").ifBlank { model?.name ?: "Anycubic" }
            val printerType = profile.optString("printer_type", model?.technology ?: "fdm")
            val typeLabel = when (printerType) {
                "resin" -> "Résine · Photon"
                else -> "Filament · FDM"
            }
            val isActive = name.equals(activeName, true)
            val localRes = model?.drawableRes ?: AnycubicPrinterCatalog.fallbackDrawableRes(printerType)
            val tileImageUrl = if (model == null) profile.optString("image_url") else null
            addTile(
                name,
                if (isActive) "✓ Active · $modelName" else "$modelName · $typeLabel",
                localRes,
                tileImageUrl,
                isActive
            ) { showPrinterTileActions(profile) }
        }

        addTile("＋ Ajouter une imprimante", "Catalogue Anycubic · FDM et résine", R.drawable.ic_printer_add, null, false) {
            showAddPrinterDialog()
        }
        if (profiles.length() == 0) {
            container.addView(label(
                "Aucune imprimante enregistrée. Appuie sur « Ajouter une imprimante » pour créer ton premier profil.",
                12f, Color.LTGRAY
            ))
        }
    }

    private fun showPrinterTileActions(profile: JSONObject) {
        val name = profile.optString("name").trim()
        val activeName = prefs.getString("active_printer_profile", "") ?: ""
        val isActive = name.equals(activeName, true)
        val options = if (isActive) {
            arrayOf("Imprimante déjà sélectionnée", "Modifier le modèle / la photo", "Supprimer de la configuration")
        } else {
            arrayOf("Sélectionner cette imprimante", "Modifier le modèle / la photo", "Supprimer de la configuration")
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(name)
            .setItems(options) { _, choice ->
                when (choice) {
                    0 -> if (!isActive) activatePrinterProfile(profile)
                    1 -> showEditPrinterModel(profile)
                    2 -> confirmRemovePrinterProfile(profile)
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun confirmRemovePrinterProfile(profile: JSONObject) {
        val name = profile.optString("name").trim()
        if (name.isBlank()) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Supprimer cette imprimante ?")
            .setMessage(
                "« $name » sera retirée des tuiles et de la configuration enregistrée. " +
                    "Cette action ne supprime pas les historiques ni les données de stock déjà conservés sur le téléphone."
            )
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                val all = readPrinterProfiles()
                val remaining = org.json.JSONArray()
                for (i in 0 until all.length()) {
                    val item = all.optJSONObject(i) ?: continue
                    if (!item.optString("name").equals(name, true)) remaining.put(item)
                }
                prefs.edit().putString("printer_profiles", remaining.toString()).apply()

                val wasActive = (prefs.getString("active_printer_profile", "") ?: "")
                    .equals(name, true)
                if (wasActive) {
                    monitorActive = false
                    stopService(Intent(this, PrinterMonitorService::class.java))
                    val next = remaining.optJSONObject(0)
                    if (next != null) {
                        activatePrinterProfile(next)
                    } else {
                        host = "http://100.119.86.121:80"
                        prefs.edit()
                            .remove("active_printer_profile")
                            .putString("monitor_connection_epoch", java.util.UUID.randomUUID().toString())
                            .putString("host", host)
                            .putString("token", "")
                            .putString("slicer_url", "")
                            .putString("slicer_token", "")
                            .putBoolean("monitor_enabled", false)
                            .apply()
                        buildUi()
                        refresh()
                        message("« $name » a été supprimée. Aucune imprimante n'est désormais sélectionnée.")
                    }
                } else {
                    buildUi()
                    message("« $name » a été supprimée de la configuration.")
                }
            }
            .show()
    }

    private fun showEditPrinterModel(profile: JSONObject) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 4)
        }
        val modelNames = AnycubicPrinterCatalog.models.map { it.name }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, modelNames)
            val current = AnycubicPrinterCatalog.find(profile.optString("model_id"))
                ?: AnycubicPrinterCatalog.infer(profile.optString("name"))
            val index = AnycubicPrinterCatalog.models.indexOfFirst { it.id == current?.id }
            if (index >= 0) setSelection(index)
        }
        panel.addView(label("Imprimante : ${profile.optString("name")}", 12f, Color.DKGRAY, true))
        panel.addView(label("Nouveau modèle", 12f, Color.DKGRAY, true))
        panel.addView(spinner)
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Modifier le modèle et la photo")
            .setView(panel)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val model = AnycubicPrinterCatalog.models.getOrNull(spinner.selectedItemPosition)
                    ?: return@setOnClickListener
                val all = readPrinterProfiles()
                val saved = org.json.JSONArray()
                var updatedProfile: JSONObject? = null
                for (i in 0 until all.length()) {
                    val item = all.optJSONObject(i) ?: continue
                    if (item.optString("name").equals(profile.optString("name"), true)) {
                        item.put("model_id", model.id)
                            .put("model_name", model.name)
                            .put("printer_type", model.technology)
                            .put("image_url", model.imageUrl)
                        updatedProfile = item
                    }
                    saved.put(item)
                }
                prefs.edit().putString("printer_profiles", saved.toString()).apply()
                dialog.dismiss()
                val active = (prefs.getString("active_printer_profile", "") ?: "")
                    .equals(profile.optString("name"), true)
                if (active && updatedProfile != null) {
                    activatePrinterProfile(updatedProfile!!)
                } else {
                    buildUi()
                    message("Modèle et photo mis à jour pour « ${profile.optString("name")} ».")
                }
            }
        }
        dialog.show()
    }

    private fun showAddPrinterDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 4)
        }
        val modelNames = AnycubicPrinterCatalog.models.map { it.name }
        val modelSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, modelNames)
        }
        val printerName = EditText(this).apply {
            hint = "Nom de cette imprimante (ex. Kobra X atelier)"
            setSingleLine(true)
        }
        val currentHost = prefs.getString("host", host) ?: host
        val currentToken = prefs.getString("token", "") ?: ""
        val haAddress = EditText(this).apply {
            hint = "Adresse Home Assistant"
            setSingleLine(true)
            setText(currentHost)
        }
        val haToken = EditText(this).apply {
            hint = "Jeton longue durée Home Assistant"
            inputType = textPasswordType()
            setText(currentToken)
        }
        panel.addView(label("1. Modèle Anycubic", 12f, Color.DKGRAY, true))
        panel.addView(modelSpinner)
        panel.addView(label("2. Nom de la tuile", 12f, Color.DKGRAY, true))
        panel.addView(printerName)
        panel.addView(label("3. Connexion Home Assistant propre à cette imprimante", 12f, Color.DKGRAY, true))
        panel.addView(haAddress)
        panel.addView(haToken)
        panel.addView(label(
            "Le slicer reste facultatif. Les entités et commandes propres au modèle seront configurées séparément avant d'activer le pilotage.",
            11f, Color.DKGRAY
        ))
        // Le nom suit le modèle tant que l'utilisateur ne l'a pas personnalisé.
        var lastSuggestedPrinterName = ""
        modelSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selected = AnycubicPrinterCatalog.models.getOrNull(position) ?: return
                val currentName = printerName.text.toString().trim()
                if (currentName.isBlank() || currentName.equals(lastSuggestedPrinterName, true)) {
                    lastSuggestedPrinterName = selected.name
                    printerName.setText(selected.name)
                    printerName.setSelection(printerName.text.length)
                }
            }
        }
        val addDialog = android.app.AlertDialog.Builder(this)
            .setTitle("Ajouter une imprimante Anycubic")
            .setView(panel)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Ajouter", null)
            .create()
        addDialog.setOnShowListener {
            addDialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val model = AnycubicPrinterCatalog.models.getOrNull(modelSpinner.selectedItemPosition)
                    ?: return@setOnClickListener
                val name = printerName.text.toString().trim().take(40)
                val newHost = haAddress.text.toString().trim().trimEnd('/')
                val newToken = haToken.text.toString().trim()
                if (name.isBlank()) {
                    message("Donne un nom à cette imprimante.")
                    return@setOnClickListener
                }
                if (!isAllowedHomeAssistantUrl(newHost) || newToken.isBlank()) {
                    message("Renseigne une adresse Home Assistant privée/Tailscale valide et un jeton.")
                    return@setOnClickListener
                }
                val current = readPrinterProfiles()
                if (current.length() >= 12) {
                    message("Limite de 12 imprimantes atteinte.")
                    return@setOnClickListener
                }
                for (i in 0 until current.length()) {
                    if (current.optJSONObject(i)?.optString("name").equals(name, true)) {
                        message("Une imprimante porte déjà ce nom.")
                        return@setOnClickListener
                    }
                }
                val selectedSlicerUrl = if (model.id == "kobra_x")
                    (prefs.getString("slicer_url", "") ?: "").trim().trimEnd('/') else ""
                val profile = JSONObject()
                    .put("name", name)
                    .put("model_id", model.id)
                    .put("model_name", model.name)
                    .put("printer_type", model.technology)
                    .put("image_url", model.imageUrl)
                    .put("ha_host", newHost)
                    .put("ha_token", newToken)
                    .put("slicer_url", selectedSlicerUrl)
                current.put(profile)
                prefs.edit().putString("printer_profiles", current.toString()).apply()
                addDialog.dismiss()
                activatePrinterProfile(profile)
            }
        }
        addDialog.show()
    }

    private fun showPrinterProfiles() {
        fun readProfiles(): org.json.JSONArray = try {
            org.json.JSONArray(prefs.getString("printer_profiles", "[]") ?: "[]")
        } catch (_: Exception) { org.json.JSONArray() }

        fun profileNames(data: org.json.JSONArray): List<String> {
            val result = mutableListOf<String>()
            for (i in 0 until data.length()) {
                val name = data.optJSONObject(i)?.optString("name")?.trim().orEmpty()
                if (name.isNotBlank()) result.add(name)
            }
            return result
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
        }
        val profiles = readProfiles()
        val names = profileNames(profiles)
        val activeName = prefs.getString("active_printer_profile", "") ?: ""
        lateinit var dialog: android.app.AlertDialog
        val activeLabel = label(
            if (activeName.isBlank()) "Aucune imprimante enregistrée comme active" else "Imprimante active : $activeName",
            13f, Color.DKGRAY, true
        )
        panel.addView(activeLabel)

        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                if (names.isEmpty()) listOf("Aucun profil enregistré") else names)
            val activeIndex = names.indexOfFirst { it.equals(activeName, true) }
            if (activeIndex >= 0) setSelection(activeIndex)
        }
        panel.addView(label("Profils enregistrés", 13f, Color.DKGRAY, true))
        panel.addView(spinner)
        panel.addView(label(
            "Chaque profil mémorise son adresse et son jeton Home Assistant ; le slicer utilise cette même authentification.",
            11f, Color.DKGRAY
        ))

        panel.addView(action("Sauvegarder / restaurer les profils (chiffré)", false) { showProfileBackupMenu() })
        fun currentConfiguration(name: String): JSONObject? {
            val currentHost = hostInput.text.toString().trim().trimEnd('/')
            val currentHaToken = tokenInput.text.toString().trim()
            val currentSlicerUrl = (prefs.getString("slicer_url", "") ?: "").trim().trimEnd('/')
            val currentSlicerToken = prefs.getString("token", "") ?: ""
            if (name.isBlank()) {
                message("Donne un nom à cette imprimante.")
                return null
            }
            if (!isAllowedHomeAssistantUrl(currentHost) || currentHaToken.isBlank()) {
                message("Renseigne une adresse Home Assistant privée/Tailscale valide et un jeton HA dans Réglages.")
                return null
            }
            if (currentSlicerUrl.isNotBlank() && !isAllowedSlicerUrl(currentSlicerUrl)) {
                message("L'adresse du slicer est invalide. Utilise une adresse privée sur le port 8098.")
                return null
            }
            val inferredModel = AnycubicPrinterCatalog.infer(name)
            return JSONObject()
                .put("name", name.trim().take(40))
                .put("model_id", inferredModel?.id ?: "custom_fdm")
                .put("model_name", inferredModel?.name ?: "Anycubic (modèle personnalisé)")
                .put("printer_type", inferredModel?.technology ?: "fdm")
                .put("image_url", inferredModel?.imageUrl ?: "")
                .put("ha_host", currentHost)
                .put("ha_token", currentHaToken)
                .put("slicer_url", currentSlicerUrl)
        }

        fun persistProfile(profile: JSONObject, replaceName: String? = null): Boolean {
            val current = readProfiles()
            val newName = profile.optString("name")
            val updated = org.json.JSONArray()
            var replaced = false
            for (i in 0 until current.length()) {
                val item = current.optJSONObject(i) ?: continue
                val existingName = item.optString("name")
                if (existingName.equals(newName, true) ||
                    (!replaceName.isNullOrBlank() && existingName.equals(replaceName, true))) {
                    if (!replaced) {
                        updated.put(profile)
                        replaced = true
                    }
                } else {
                    updated.put(item)
                }
            }
            if (!replaced) {
                if (updated.length() >= 12) {
                    message("Limite de 12 imprimantes atteinte. Supprime un profil avant d'en ajouter un autre.")
                    return false
                }
                updated.put(profile)
            }
            prefs.edit().putString("printer_profiles", updated.toString()).apply()
            return true
        }

        panel.addView(action("Dupliquer le profil sélectionné", false) {
            val selectedName = spinner.selectedItem?.toString().orEmpty()
            val selected = (0 until profiles.length()).mapNotNull { profiles.optJSONObject(it) }
                .firstOrNull { it.optString("name").equals(selectedName, true) }
            if (selected == null) {
                message("Sélectionne un profil à dupliquer.")
            } else {
                val nameInput = EditText(this).apply { hint = "Nom du nouveau profil"; setSingleLine(true) }
                android.app.AlertDialog.Builder(this).setTitle("Dupliquer $selectedName").setView(nameInput)
                    .setNegativeButton("Annuler", null).setPositiveButton("Dupliquer") { _, _ ->
                        val newName = nameInput.text.toString().trim().take(40)
                        if (newName.isBlank()) {
                            message("Indique un nom pour le profil dupliqué.")
                        } else {
                            val duplicate = JSONObject(selected.toString()).put("name", newName)
                            if (persistProfile(duplicate)) {
                                message("Profil « $newName » créé.")
                                dialog.dismiss()
                                showPrinterProfiles()
                            }
                        }
                    }.show()
            }
        })

        panel.addView(action("Enregistrer la configuration actuelle", true) {
            val nameInput = EditText(this).apply {
                hint = "Nom, ex. Kobra X atelier"
                setSingleLine(true)
            }
            val addDialog = android.app.AlertDialog.Builder(this)
                .setTitle("Enregistrer une imprimante")
                .setMessage("La configuration Home Assistant actuelle sera enregistrée. Le slicer est facultatif.")
                .setView(nameInput)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer", null)
                .create()
            addDialog.setOnShowListener {
                addDialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val profile = currentConfiguration(nameInput.text.toString())
                        ?: return@setOnClickListener
                    if (!persistProfile(profile)) return@setOnClickListener
                    host = profile.optString("ha_host")
                    prefs.edit()
                        .putString("host", profile.optString("ha_host"))
                        .putString("token", profile.optString("ha_token"))
                        .putString("slicer_url", profile.optString("slicer_url"))
                                    .putString("active_printer_profile", profile.optString("name"))
                        .putString("monitor_connection_epoch", java.util.UUID.randomUUID().toString())
                        .apply()
                    addDialog.dismiss()
                    dialog.dismiss()
                    message("Configuration « ${profile.optString("name")} » enregistrée et activée.")
                    dialogRefreshAfterPrinterProfile()
                }
            }
            addDialog.show()
        })

        panel.addView(action("Mettre à jour le profil sélectionné", false) {
            val selectedName = spinner.selectedItem?.toString().orEmpty()
            val existing = (0 until profiles.length()).mapNotNull { profiles.optJSONObject(it) }
                .firstOrNull { it.optString("name").equals(selectedName, true) }
            if (existing == null) {
                message("Sélectionne d'abord une imprimante enregistrée.")
                return@action
            }
            val profile = currentConfiguration(existing.optString("name")) ?: return@action
            if (persistProfile(profile, existing.optString("name"))) {
                message("Configuration de « ${existing.optString("name")} » mise à jour.")
                dialog.dismiss()
                showPrinterProfiles()
            }
        })

        panel.addView(action("Modifier le modèle et la photo", false) {
            val selectedName = spinner.selectedItem?.toString().orEmpty()
            val selected = (0 until profiles.length()).mapNotNull { profiles.optJSONObject(it) }
                .firstOrNull { it.optString("name").equals(selectedName, true) }
            if (selected == null) message("Sélectionne une imprimante enregistrée.")
            else {
                dialog.dismiss()
                showEditPrinterModel(selected)
            }
        })

        panel.addView(action("Activer l'imprimante sélectionnée", false) {
            val selectedName = spinner.selectedItem?.toString().orEmpty()
            val selected = (0 until profiles.length()).mapNotNull { profiles.optJSONObject(it) }
                .firstOrNull { it.optString("name").equals(selectedName, true) }
            if (selected == null) {
                message("Sélectionne une imprimante enregistrée.")
                return@action
            }
            dialog.dismiss()
            activatePrinterProfile(selected)
        })

        panel.addView(action("Supprimer l'imprimante sélectionnée", false) {
            val selectedName = spinner.selectedItem?.toString().orEmpty()
            val current = readProfiles()
            val updated = org.json.JSONArray()
            for (i in 0 until current.length()) {
                val item = current.optJSONObject(i) ?: continue
                if (!item.optString("name").equals(selectedName, true)) updated.put(item)
            }
            if (updated.length() == current.length()) {
                message("Sélectionne une imprimante à supprimer.")
                return@action
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("Supprimer « $selectedName » ?")
                .setMessage("Seul le profil enregistré sera supprimé. La configuration actuellement active ne sera pas modifiée.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer") { _, _ ->
                    val edit = prefs.edit().putString("printer_profiles", updated.toString())
                    if ((prefs.getString("active_printer_profile", "") ?: "").equals(selectedName, true)) {
                        edit.remove("active_printer_profile")
                    }
                    edit.apply()
                    dialog.dismiss()
                    message("Profil « $selectedName » supprimé.")
                }
                .show()
        })

        dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Gestion des imprimantes")
            .setView(panel)
            .setNegativeButton("Fermer", null)
            .create()
        dialog.show()
    }

    private fun dialogRefreshAfterPrinterProfile() {
        buildUi()
        refresh()
    }

    private fun showSlicerSettings() {
        if (isOfflineMode()) { message("Mode hors ligne : les profils du slicer ne peuvent pas être actualisés."); return }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 12, 32, 8) }
        // L'adresse du service reste stockée en interne ; l'interface affiche
        // uniquement l'état de connexion pour éviter d'exposer l'URL technique.
        val savedUrl = (prefs.getString("slicer_url", "") ?: "").trim().trimEnd('/')
        val base = if (savedUrl.isBlank() || savedUrl == "http://100.119.86.121:8098") {
            suggestedSlicerUrl()
        } else {
            savedUrl
        }
        val haTokenAvailable = !(prefs.getString("token", "") ?: "").isBlank()
        val slicerConnected = haTokenAvailable && isAllowedSlicerUrl(base)
        panel.addView(label("Connexion au slicer", 13f, Color.DKGRAY, true))
        val slicerConnectionStatus = label(
            if (slicerConnected) "Connecté" else "Non connecté",
            18f,
            if (slicerConnected) Color.rgb(35, 155, 90) else Color.RED,
            true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(12, 12, 12, 12)
            letterSpacing = 0.03f
            background = roundedBackground(paletteRaised(), 12f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 4, 0, 8)
            }
        }
        panel.addView(slicerConnectionStatus)
        panel.addView(label("Authentification Home Assistant automatique", 12f, Color.GRAY))
        panel.addView(label("Qualité d’impression", 13f, Color.DKGRAY, true))
        val defaultProcesses = listOf("0.08mm Standard", "0.12mm High Quality", "0.12mm Standard", "0.16mm High Quality", "0.16mm Standard", "0.20mm High Quality", "0.20mm Standard", "0.24mm Standard", "0.28mm Standard")
        val processNames = mutableListOf<String>().apply {
            try { val saved = org.json.JSONArray(prefs.getString("slicer_process_profiles", "[]") ?: "[]"); for (i in 0 until saved.length()) saved.optString(i).takeIf { it.isNotBlank() }?.let { add(it) } } catch (_: Exception) {}
            if (isEmpty()) addAll(defaultProcesses)
        }
        val processAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, processNames)
        val process = Spinner(this).apply {
            adapter = processAdapter
            setSelection(processNames.indexOf(prefs.getString("slicer_process", "0.20mm Standard")).coerceAtLeast(0))
        }
        panel.addView(process)
        panel.addView(label("Matière utilisée (filament)", 13f, Color.DKGRAY, true))
        val defaultFilaments = listOf("Anycubic PLA", "Anycubic PLA+", "Anycubic PLA Matte", "Anycubic PLA Silk", "Anycubic PLA High Speed", "Anycubic PLA Glow", "Anycubic PETG", "Anycubic PVA", "Anycubic TPU 95A", "Anycubic TPU for ACE", "Generic PETG", "Anycubic ABS", "Anycubic ASA")
        val filamentNames = mutableListOf<String>().apply {
            try { val saved = org.json.JSONArray(prefs.getString("slicer_filament_profiles", "[]") ?: "[]"); for (i in 0 until saved.length()) saved.optString(i).takeIf { it.isNotBlank() }?.let { add(it) } } catch (_: Exception) {}
            if (isEmpty()) addAll(defaultFilaments)
        }
        val filamentAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, filamentNames)
        val filament = Spinner(this).apply {
            adapter = filamentAdapter
            setSelection(filamentNames.indexOf(prefs.getString("slicer_filament", "Anycubic PLA")).coerceAtLeast(0))
        }
        panel.addView(filament)
        var profileRefreshRunning = false
        val profileRefreshProgress = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        val profileRefreshLabel = label("Actualisation des profils en cours…", 12f, Color.DKGRAY).apply {
            visibility = View.GONE
        }
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(profileRefreshProgress, LinearLayout.LayoutParams(
                (28 * resources.displayMetrics.density).toInt(),
                (28 * resources.displayMetrics.density).toInt()
            ).apply { marginEnd = (10 * resources.displayMetrics.density).toInt() })
            addView(profileRefreshLabel)
        })
        panel.addView(action("Actualiser les profils officiels Kobra X", false) {
            if (profileRefreshRunning) return@action
            val apiToken = prefs.getString("token", "") ?: ""
            if (!isAllowedSlicerUrl(base) || apiToken.isBlank()) {
                message("Connecte-toi à Home Assistant et vérifie l’adresse du slicer.")
            } else {
                profileRefreshRunning = true
                profileRefreshProgress.visibility = View.VISIBLE
                profileRefreshLabel.visibility = View.VISIBLE
                message("Récupération des profils Anycubic Kobra X…")
                thread {
                    try {
                        val request = Request.Builder().url(base + "/api/profiles")
                            .header("Authorization", "Bearer " + apiToken)
                            .header("Accept", "application/json").get().build()
                        val response = slicerHttp.newCall(request).execute()
                        val responseText = response.body?.string().orEmpty()
                        if (!response.isSuccessful) throw IOException("API profils (" + response.code + ") : " + responseText)
                        val data = JSONObject(responseText)
                        if (data.optString("machine") != "Anycubic Kobra X 0.4 nozzle") throw IOException("Le service ne renvoie pas le profil machine Kobra X attendu.")
                        val remoteProcesses = data.optJSONArray("processes") ?: throw IOException("Profils de qualité absents.")
                        val remoteFilaments = data.optJSONArray("filaments") ?: throw IOException("Profils de filaments absents.")
                        val newProcesses = (0 until remoteProcesses.length()).map { remoteProcesses.optString(it) }.filter { it.isNotBlank() }
                        val newFilaments = (0 until remoteFilaments.length()).map { remoteFilaments.optString(it) }.filter { it.isNotBlank() }
                        if (newProcesses.isEmpty() || newFilaments.isEmpty()) throw IOException("Aucun profil Anycubic disponible.")
                        runOnUiThread {
                            val oldProcess = process.selectedItem?.toString() ?: prefs.getString("slicer_process", "0.20mm Standard")
                            val oldFilament = filament.selectedItem?.toString() ?: prefs.getString("slicer_filament", "Anycubic PLA")
                            processNames.clear(); processNames.addAll(newProcesses); processAdapter.notifyDataSetChanged()
                            filamentNames.clear(); filamentNames.addAll(newFilaments); filamentAdapter.notifyDataSetChanged()
                            process.setSelection(newProcesses.indexOf(oldProcess).coerceAtLeast(0))
                            filament.setSelection(newFilaments.indexOf(oldFilament).coerceAtLeast(0))
                            prefs.edit()
                                .putString("slicer_process_profiles", org.json.JSONArray(newProcesses).toString())
                                .putString("slicer_filament_profiles", org.json.JSONArray(newFilaments).toString())
                                .putString("slicer_machine_profile", data.optString("machine"))
                                .apply()
                            profileRefreshRunning = false
                            profileRefreshProgress.visibility = View.GONE
                            profileRefreshLabel.visibility = View.GONE
                            message("Profils Kobra X actualisés : " + newProcesses.size + " qualités et " + newFilaments.size + " filaments.")
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            profileRefreshRunning = false
                            profileRefreshProgress.visibility = View.GONE
                            profileRefreshLabel.visibility = View.GONE
                            message("Impossible de récupérer les profils Anycubic : " + e.message)
                        }
                    }
                }
            }
        })
        panel.addView(label("Température de buse (°C)", 13f, Color.DKGRAY, true))
        val nozzleTemperatureOptions = listOf("Auto – température définie par le filament") + (180..260 step 5).map { it.toString() }
        val nozzleTemperature = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, nozzleTemperatureOptions)
            setSelection(nozzleTemperatureOptions.indexOf(prefs.getString("slicer_nozzle_temperature", "Profil par défaut")).coerceAtLeast(0))
        }
        panel.addView(nozzleTemperature)
        panel.addView(label("Température du plateau (°C)", 13f, Color.DKGRAY, true))
        val bedTemperatureOptions = listOf("Auto – température définie par le filament") + (0..110 step 5).map { it.toString() }
        val bedTemperature = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, bedTemperatureOptions)
            setSelection(bedTemperatureOptions.indexOf(prefs.getString("slicer_bed_temperature", "Profil par défaut")).coerceAtLeast(0))
        }
        panel.addView(bedTemperature)
        panel.addView(label("Les valeurs remplacent temporairement celles du filament pour ce tranchage uniquement.", 11f, Color.DKGRAY))
        panel.addView(label("Remplissage : 15 % par défaut", 12f, Color.DKGRAY))
        val infill = SeekBar(this).apply { max = 100; progress = prefs.getInt("slicer_infill", 15) }
        panel.addView(infill)
        panel.addView(label("Épaisseur de couche (mm)", 13f, Color.DKGRAY, true))
        val layerHeights = listOf("Auto – épaisseur définie par le profil de qualité", "0.08", "0.12", "0.16", "0.20", "0.24", "0.28", "0.32")
        val layerHeight = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, layerHeights)
            setSelection(layerHeights.indexOf(prefs.getString("slicer_layer_height", "Profil par défaut")).coerceAtLeast(0))
        }
        panel.addView(layerHeight)
        panel.addView(label("Motif de remplissage", 13f, Color.DKGRAY, true))
        val infillPatterns = listOf("rectilinear", "grid", "triangles", "stars", "cubic", "gyroid", "honeycomb", "3dhoneycomb", "adaptivecubic", "lightning")
        val infillPattern = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, infillPatterns)
            setSelection(infillPatterns.indexOf(prefs.getString("slicer_infill_pattern", "gyroid")).coerceAtLeast(0))
        }
        panel.addView(infillPattern)
        val wallLoops = SeekBar(this).apply { max = 9; progress = (prefs.getInt("slicer_wall_loops", 2) - 1).coerceIn(0, 9) }
        val wallLabel = label("Parois : " + (wallLoops.progress + 1), 12f, Color.DKGRAY)
        wallLoops.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { wallLabel.text = "Parois : " + (value + 1) }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(label("Nombre de parois", 13f, Color.DKGRAY, true)); panel.addView(wallLabel); panel.addView(wallLoops)
        val topLayers = SeekBar(this).apply { max = 20; progress = prefs.getInt("slicer_top_layers", 5).coerceIn(0, 20) }
        val topLabel = label("Couches supérieures : " + topLayers.progress, 12f, Color.DKGRAY)
        topLayers.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { topLabel.text = "Couches supérieures : " + value }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(label("Dessus", 13f, Color.DKGRAY, true)); panel.addView(topLabel); panel.addView(topLayers)
        val bottomLayers = SeekBar(this).apply { max = 20; progress = prefs.getInt("slicer_bottom_layers", 4).coerceIn(0, 20) }
        val bottomLabel = label("Couches inférieures : " + bottomLayers.progress, 12f, Color.DKGRAY)
        bottomLayers.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { bottomLabel.text = "Couches inférieures : " + value }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(label("Dessous", 13f, Color.DKGRAY, true)); panel.addView(bottomLabel); panel.addView(bottomLayers)
        panel.addView(label("Supports", 13f, Color.DKGRAY, true))
        val supportsEnabled = CheckBox(this).apply {
            text = "Générer automatiquement des supports"
            isChecked = prefs.getBoolean("slicer_supports", false)
            setTextColor(Color.DKGRAY)
        }
        panel.addView(supportsEnabled)
        val supportTypes = listOf("normal(auto)", "tree(auto)")
        val supportType = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, supportTypes)
            setSelection(supportTypes.indexOf(prefs.getString("slicer_support_type", "normal(auto)")).coerceAtLeast(0))
        }
        panel.addView(label("Type de support", 12f, Color.DKGRAY))
        panel.addView(supportType)
        val supportStyles = listOf("default", "grid", "snug", "organic", "tree_slim", "tree_strong", "tree_hybrid")
        val supportStyle = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, supportStyles)
            setSelection(supportStyles.indexOf(prefs.getString("slicer_support_style", "default")).coerceAtLeast(0))
        }
        panel.addView(label("Style (Grid / Snug / Organic / Tree)", 12f, Color.DKGRAY))
        panel.addView(supportStyle)
        val supportAngle = SeekBar(this).apply { max = 90; progress = prefs.getInt("slicer_support_angle", 30) }
        val supportAngleLabel = label("Angle de déclenchement : " + supportAngle.progress + "°", 12f, Color.DKGRAY)
        supportAngle.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { supportAngleLabel.text = "Angle de déclenchement : " + value + "°" }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(supportAngleLabel)
        panel.addView(supportAngle)
        val supportOnBed = CheckBox(this).apply {
            text = "Supports uniquement depuis le plateau"
            isChecked = prefs.getBoolean("slicer_support_on_bed", false)
            setTextColor(Color.DKGRAY)
        }
        panel.addView(supportOnBed)
        val supportSpacing = SeekBar(this).apply { max = 95; progress = (prefs.getInt("slicer_support_spacing_tenths", 25) - 5).coerceIn(0, 95) }
        val supportSpacingLabel = label("Espacement de base des supports : " + String.format(java.util.Locale.US, "%.1f", (supportSpacing.progress + 5) / 10f) + " mm", 12f, Color.DKGRAY)
        supportSpacing.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { supportSpacingLabel.text = "Espacement de base des supports : " + String.format(java.util.Locale.US, "%.1f", (value + 5) / 10f) + " mm" }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(supportSpacingLabel)
        panel.addView(supportSpacing)
        panel.addView(label("Vitesse globale (%)", 13f, Color.DKGRAY, true))
        val speedPercent = SeekBar(this).apply { max = 150; progress = (prefs.getInt("slicer_speed_percent", 100) - 50).coerceIn(0, 150) }
        val speedLabel = label("Vitesse : " + (speedPercent.progress + 50) + " %", 12f, Color.DKGRAY)
        speedPercent.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) { speedLabel.text = "Vitesse : " + (value + 50) + " %" }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        panel.addView(speedLabel)
        panel.addView(speedPercent)
        panel.addView(label("Facteur appliqué aux vitesses du profil (parois, remplissage, surface, déplacement).", 11f, Color.DKGRAY))
        panel.addView(label("Prix du filament (€/kg) — pour estimer le coût", 13f, Color.DKGRAY, true))
        val filamentPrice = EditText(this).apply {
            hint = "Ex. 25"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(prefs.getFloat("filament_price_per_kg", 25f).toString())
        }
        panel.addView(filamentPrice)
        panel.addView(label("PROFILS PERSONNALISÉS", 13f, Color.DKGRAY, true))
        var customProfiles = try { org.json.JSONArray(prefs.getString("custom_slicer_profiles", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
        val profileNames = mutableListOf<String>()
        for (i in 0 until customProfiles.length()) customProfiles.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { profileNames.add(it) }
        val profileAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, profileNames)
        val customProfileSpinner = Spinner(this).apply { adapter = profileAdapter }
        panel.addView(customProfileSpinner)
        panel.addView(action("Comparer les profils personnalisés", false) { showCustomProfileComparison() })
        val customProfileName = EditText(this).apply { hint = "Nom du profil à enregistrer"; setSingleLine(true) }
        panel.addView(customProfileName)
        panel.addView(action("Enregistrer les réglages comme profil", false) {
            val name = customProfileName.text.toString().trim().take(40)
            if (name.isBlank()) { message("Indique un nom pour le profil personnalisé.") } else {
                val profile = JSONObject()
                    .put("name", name)
                    .put("process", process.selectedItem.toString())
                    .put("filament", filament.selectedItem.toString())
                    .put("nozzle_temperature", nozzleTemperature.selectedItem.toString())
                    .put("bed_temperature", bedTemperature.selectedItem.toString())
                    .put("infill", infill.progress)
                    .put("layer_height", layerHeight.selectedItem.toString())
                    .put("infill_pattern", infillPattern.selectedItem.toString())
                    .put("wall_loops", wallLoops.progress + 1)
                    .put("top_layers", topLayers.progress)
                    .put("bottom_layers", bottomLayers.progress)
                    .put("supports", supportsEnabled.isChecked)
                    .put("support_type", supportType.selectedItem.toString())
                    .put("support_style", supportStyle.selectedItem.toString())
                    .put("support_angle", supportAngle.progress)
                    .put("support_on_bed", supportOnBed.isChecked)
                    .put("support_spacing", supportSpacing.progress + 5)
                    .put("speed_percent", speedPercent.progress + 50)
                val updated = org.json.JSONArray()
                for (i in 0 until customProfiles.length()) {
                    val existing = customProfiles.optJSONObject(i) ?: continue
                    if (!existing.optString("name").equals(name, true)) updated.put(existing)
                }
                updated.put(profile)
                customProfiles = updated
                prefs.edit().putString("custom_slicer_profiles", updated.toString()).apply()
                profileNames.clear()
                for (i in 0 until updated.length()) updated.optJSONObject(i)?.optString("name")?.let { profileNames.add(it) }
                profileAdapter.notifyDataSetChanged()
                customProfileSpinner.setSelection(profileNames.indexOf(name).coerceAtLeast(0))
                message("Profil personnalisé « " + name + " » enregistré.")
            }
        })
        panel.addView(action("Charger le profil sélectionné", false) {
            val selectedName = customProfileSpinner.selectedItem?.toString()
            val selected = (0 until customProfiles.length()).mapNotNull { customProfiles.optJSONObject(it) }.firstOrNull { it.optString("name") == selectedName }
            if (selected == null) message("Sélectionne un profil personnalisé.") else {
                fun select(spinner: Spinner, value: String) { for (i in 0 until spinner.count) if (spinner.getItemAtPosition(i).toString() == value) { spinner.setSelection(i); return } }
                select(process, selected.optString("process", process.selectedItem.toString()))
                select(filament, selected.optString("filament", filament.selectedItem.toString()))
                select(nozzleTemperature, selected.optString("nozzle_temperature", nozzleTemperature.selectedItem.toString()))
                select(bedTemperature, selected.optString("bed_temperature", bedTemperature.selectedItem.toString()))
                infill.progress = selected.optInt("infill", infill.progress)
                select(layerHeight, selected.optString("layer_height", layerHeight.selectedItem.toString()))
                select(infillPattern, selected.optString("infill_pattern", infillPattern.selectedItem.toString()))
                wallLoops.progress = (selected.optInt("wall_loops", wallLoops.progress + 1) - 1).coerceIn(0, 9)
                topLayers.progress = selected.optInt("top_layers", topLayers.progress).coerceIn(0, 20)
                bottomLayers.progress = selected.optInt("bottom_layers", bottomLayers.progress).coerceIn(0, 20)
                supportsEnabled.isChecked = selected.optBoolean("supports", supportsEnabled.isChecked)
                select(supportType, selected.optString("support_type", supportType.selectedItem.toString()))
                select(supportStyle, selected.optString("support_style", supportStyle.selectedItem.toString()))
                supportAngle.progress = selected.optInt("support_angle", supportAngle.progress).coerceIn(0, 90)
                supportOnBed.isChecked = selected.optBoolean("support_on_bed", supportOnBed.isChecked)
                supportSpacing.progress = (selected.optInt("support_spacing", supportSpacing.progress + 5) - 5).coerceIn(0, 95)
                speedPercent.progress = (selected.optInt("speed_percent", speedPercent.progress + 50) - 50).coerceIn(0, 150)
                message("Profil « " + selectedName + " » chargé. Valide ensuite pour choisir ton modèle.")
            }
        })
        panel.addView(action("Comparer les remplissages (10 / 15 / 20 / 30 %)", false) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(intent, 47)
        })
        android.app.AlertDialog.Builder(this).setTitle("Slicer Kobra X – Raspberry Pi")
            .setView(panel).setNegativeButton("Annuler", null)
            .setPositiveButton("Choisir le modèle") { _, _ ->
                val apiToken = prefs.getString("token", "") ?: ""
                if (!isAllowedSlicerUrl(base) || apiToken.isBlank()) {
                    message("URL refusée : utilise une IPv4 privée ou Tailscale sur le port 8098 et connecte-toi à Home Assistant.");
                    return@setPositiveButton
                }
                val pricePerKg = filamentPrice.text.toString().trim().replace(',', '.').toFloatOrNull()
                if (pricePerKg == null || pricePerKg !in 0f..1000f) {
                    message("Prix du filament invalide. Indique une valeur entre 0 et 1000 €/kg.")
                    return@setPositiveButton
                }
                prefs.edit().putString("slicer_url", base).remove("slicer_token")
                    .putString("slicer_process", process.selectedItem.toString())
                    .putString("slicer_filament", filament.selectedItem.toString())
                    .putString("slicer_nozzle_temperature", nozzleTemperature.selectedItem.toString())
                    .putString("slicer_bed_temperature", bedTemperature.selectedItem.toString())
                    .putInt("slicer_infill", infill.progress)
                    .putString("slicer_layer_height", layerHeight.selectedItem.toString())
                    .putString("slicer_infill_pattern", infillPattern.selectedItem.toString())
                    .putInt("slicer_wall_loops", wallLoops.progress + 1)
                    .putInt("slicer_top_layers", topLayers.progress)
                    .putInt("slicer_bottom_layers", bottomLayers.progress)
                    .putBoolean("slicer_supports", supportsEnabled.isChecked)
                    .putString("slicer_support_type", supportType.selectedItem.toString())
                    .putString("slicer_support_style", supportStyle.selectedItem.toString())
                    .putInt("slicer_support_angle", supportAngle.progress)
                    .putBoolean("slicer_support_on_bed", supportOnBed.isChecked)
                    .putInt("slicer_support_spacing_tenths", supportSpacing.progress + 5)
                    .putInt("slicer_speed_percent", speedPercent.progress + 50)
                    .putFloat("filament_price_per_kg", pricePerKg).apply()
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

    private fun isAllowedHomeAssistantUrl(value: String): Boolean {
        return try {
            val uri = java.net.URI(value)
            if (uri.scheme !in listOf("http", "https") || uri.userInfo != null ||
                uri.query != null || uri.fragment != null ||
                (uri.path != null && uri.path.isNotEmpty()) || uri.host.isNullOrBlank()) return false
            if (uri.scheme == "https") return true
            isPrivateLocalHost(uri.host)
        } catch (_: Exception) { false }
    }

    private fun isAllowedLocalAiUrl(value: String): Boolean {
        return try {
            val uri = java.net.URI(value)
            if (uri.scheme !in listOf("http", "https") || uri.userInfo != null ||
                uri.query != null || uri.fragment != null ||
                (uri.path != null && uri.path.isNotEmpty()) || uri.host.isNullOrBlank()) return false
            isPrivateLocalHost(uri.host)
        } catch (_: Exception) { false }
    }

    private fun isPrivateLocalHost(hostValue: String): Boolean {
        val host = hostValue.lowercase().trimEnd('.')
        if (host == "localhost" || host == "homeassistant" ||
            host.endsWith(".local") || host.endsWith(".ts.net")) return true
        if (!host.matches(Regex("^[0-9]{1,3}([.][0-9]{1,3}){3}$"))) return false
        return try {
            val address = java.net.InetAddress.getByName(host)
            if (address !is java.net.Inet4Address) return false
            val bytes = address.address.map { it.toInt() and 0xff }
            val a = bytes[0]
            val b = bytes[1]
            address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress ||
                (a == 100 && b in 64..127)
        } catch (_: Exception) { false }
    }

    // Déduit l'adresse du slicer depuis l'URL Home Assistant configurée.
    // Seul l'hôte et le schéma sont repris : le port du service slicer est toujours 8098.
    private fun suggestedSlicerUrl(): String {
        return try {
            val haUri = java.net.URI(host.trim())
            val scheme = haUri.scheme?.lowercase() ?: return ""
            val haHost = haUri.host ?: return ""
            if (scheme !in listOf("http", "https")) return ""
            val candidate = "$scheme://$haHost:8098"
            if (isAllowedSlicerUrl(candidate)) candidate else ""
        } catch (_: Exception) { "" }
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

    private fun slicerBase(): String =
        (prefs.getString("slicer_url", "http://100.119.86.121:8098") ?: "").trimEnd('/')

    private fun slicerRequest(path: String, method: String = "GET", body: RequestBody? = null): Request =
        slicerRequestFor(slicerBase(), prefs.getString("token", "").orEmpty(), path, method, body)

    private fun slicerRequestFor(base: String, token: String, path: String, method: String = "GET", body: RequestBody? = null): Request {
        ensureNetworkAllowed()
        if (!isAllowedSlicerUrl(base)) {
            throw IOException("URL du slicer non autorisée : réseau privé/Tailscale requis sur le port 8098.")
        }
        return Request.Builder().url(base + path).header("Authorization", "Bearer $token")
            .header("Accept", "application/json").method(method, body).build()
    }

    private fun compareInfillConfigs(uri: android.net.Uri) {
        message("Comparaison des remplissages en cours sur le Raspberry Pi…")
        thread {
            var source: File? = null
            try {
                val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else null
                } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "model.stl"
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in listOf("stl", "3mf")) throw IOException("Choisis un fichier STL ou 3MF.")
                val safeName = name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._-]"), "_")
                source = File(cacheDir, "compare_${System.currentTimeMillis()}_$safeName")
                contentResolver.openInputStream(uri)?.use { input ->
                    source!!.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IOException("Impossible de lire le modèle.")
                if (source!!.length() == 0L || source!!.length() > 200L * 1024 * 1024) {
                    throw IOException("Fichier vide ou supérieur à 200 Mo.")
                }

                val processName = prefs.getString("slicer_process", "0.20mm Standard") ?: "0.20mm Standard"
                val filamentName = prefs.getString("slicer_filament", "Anycubic PLA") ?: "Anycubic PLA"
                val pricePerKg = prefs.getFloat("filament_price_per_kg", 25f).toDouble()
                val results = mutableListOf<String>()
                for (infill in listOf(10, 15, 20, 30)) {
                    val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                        .addFormDataPart("file", name, source!!.asRequestBody("application/octet-stream".toMediaType()))
                        .build()
                    val uploadResponse = slicerHttp.newCall(slicerRequest("/api/models", "POST", multipart)).execute()
                    val uploadText = uploadResponse.body?.string().orEmpty()
                    if (!uploadResponse.isSuccessful) throw IOException("Import refusé (${uploadResponse.code}) : $uploadText")
                    val jobId = JSONObject(uploadText).getString("job_id")
                    val options = JSONObject().put("process", processName).put("filament", filamentName)
                        .put("infill", infill).put("plate", 0)
                    val body = options.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                    val sliceResponse = slicerHttp.newCall(slicerRequest("/api/jobs/$jobId/slice", "POST", body)).execute()
                    val sliceText = sliceResponse.body?.string().orEmpty()
                    if (!sliceResponse.isSuccessful) throw IOException("Tranchage à $infill % refusé (${sliceResponse.code}) : $sliceText")
                    val download = slicerHttp.newCall(slicerRequest("/api/jobs/$jobId/gcode")).execute()
                    if (!download.isSuccessful) throw IOException("G-code à $infill % indisponible (${download.code}).")
                    val gcode = File(cacheDir, "compare_$jobId.gcode")
                    try {
                        download.body?.byteStream()?.use { input -> gcode.outputStream().use { output -> input.copyTo(output) } }
                            ?: throw IOException("G-code vide pour $infill %.")
                        if (gcode.length() == 0L) throw IOException("G-code vide pour $infill %.")
                        val metrics = readSlicedGcodeMetrics(gcode)
                        val cost = metrics.filamentGrams?.let { String.format(java.util.Locale.FRANCE, "%.2f €", it / 1000.0 * pricePerKg) }
                            ?: "indisponible"
                        results.add("$infill % : durée ${metrics.durationText}, filament ${metrics.filamentText}, coût $cost")
                    } finally {
                        gcode.delete()
                    }
                }
                runOnUiThread {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Comparaison des remplissages")
                        .setMessage("Modèle : $name\nProfil : $processName\nFilament : $filamentName\n\n" +
                            results.joinToString("\n\n") +
                            "\n\nComparaison indicative : les valeurs proviennent de quatre tranchages distincts. Aucun G-code n'a été envoyé à l'imprimante.")
                        .setPositiveButton("Fermer", null).show()
                    message("Comparaison terminée.")
                }
            } catch (e: Exception) {
                runOnUiThread { message("Comparaison impossible : ${e.message}") }
            } finally {
                source?.delete()
            }
        }
    }

    private fun sliceModel(uri: android.net.Uri, scaledFile: File? = null, projectOptions: SliceProjectOptions = SliceProjectOptions()) {
        val sliceConnection = currentRefreshConnection()
        val sliceBase = slicerBase()
        fun sameConnection(): Boolean = currentRefreshConnection() == sliceConnection && slicerBase() == sliceBase && !sliceConnection.offline
        fun jobRequest(path: String, method: String = "GET", body: RequestBody? = null): Request {
            if (!sameConnection()) throw IOException("Connexion ou profil modifié pendant le tranchage. Relance depuis le profil souhaité.")
            return slicerRequestFor(sliceBase, sliceConnection.token, path, method, body)
        }
        message("Envoi du modèle au Raspberry Pi…")
        val progressText = TextView(this).apply {
            text = "Connexion au slicer et préparation de l'envoi…"
            textSize = 14f
            setTextColor(paletteText())
        }
        val progressContent = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            val inset = (20 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset, inset, inset)
            addView(ProgressBar(this@MainActivity).apply { isIndeterminate = true })
            addView(progressText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (16 * resources.displayMetrics.density).toInt()
            })
        }
        val progressDialog = android.app.AlertDialog.Builder(this)
            .setTitle("Tranchage du modèle")
            .setView(progressContent)
            .setCancelable(false)
            .create()
        progressDialog.show()
        thread {
            var temp: File? = null
            try {
                val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else null
                } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "model.stl"
                val originalExt = name.substringAfterLast('.', "").lowercase()
                if (originalExt !in listOf("stl", "3mf")) throw IOException("Choisis un fichier STL ou 3MF.")
                val preparedExtension = scaledFile?.extension?.lowercase()?.takeIf { it in listOf("stl", "3mf") } ?: "stl"
                val uploadName = if (scaledFile != null) name.substringBeforeLast('.', name) + "_prepare." + preparedExtension else name
                if (!projectOptions.arrange || projectOptions.plate != 0) {
                    val capabilities = slicerHttp.newCall(jobRequest("/health")).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("Le service slicer ne répond pas (HTTP ${response.code}).")
                        JSONObject(response.body?.string().orEmpty()).optJSONObject("capabilities")
                    }
                    if ((!projectOptions.arrange && capabilities?.optBoolean("arrangement_option") != true) ||
                        (projectOptions.plate != 0 && capabilities?.optBoolean("selective_plate") != true)) {
                        throw IOException("Cette option nécessite la mise à jour de l’add-on slicer. Mets-le à jour ou choisis la réorganisation automatique et tous les plateaux.")
                    }
                }
                temp = File.createTempFile("slicer_upload_", ".$preparedExtension", cacheDir)
                if (scaledFile != null) {
                    scaledFile.inputStream().use { input -> temp!!.outputStream().use { output -> SliceFileStore.copyBounded(input, output, SliceFileStore.MAX_MODEL_BYTES) } }
                    scaledFile.delete()
                } else {
                    contentResolver.openInputStream(uri)?.use { input -> temp!!.outputStream().use { output -> SliceFileStore.copyBounded(input, output, SliceFileStore.MAX_MODEL_BYTES) } }
                        ?: throw IOException("Impossible de lire le fichier.")
                }
                if (temp!!.length() == 0L || temp!!.length() > 200L * 1024 * 1024) throw IOException("Fichier vide ou supérieur à 200 Mo.")
                val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file", uploadName, temp!!.asRequestBody("application/octet-stream".toMediaType())).build()
                val jobId = slicerHttp.newCall(jobRequest("/api/models", "POST", multipart)).execute().use { response ->
                    val uploadText = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IOException("Import refusé (${response.code}) : $uploadText")
                    JSONObject(uploadText).getString("job_id")
                }
                if (!jobId.matches(Regex("[a-f0-9]{16}"))) throw IOException("Identifiant de tâche slicer invalide.")
                runOnUiThread {
                    progressText.text = "Modèle reçu. OrcaSlicer prépare le G-code sur le Raspberry Pi 5…"
                    message("Modèle reçu. Tranchage en cours sur le Pi 5…")
                }

                val processName = prefs.getString("slicer_process", "0.20mm Standard") ?: "0.20mm Standard"
                val filamentName = prefs.getString("slicer_filament", "Anycubic PLA") ?: "Anycubic PLA"
                val infillValue = prefs.getInt("slicer_infill", 15)
                val nozzleTemperatureValue = prefs.getString("slicer_nozzle_temperature", "Profil par défaut") ?: "Profil par défaut"
                val bedTemperatureValue = prefs.getString("slicer_bed_temperature", "Profil par défaut") ?: "Profil par défaut"
                val layerHeightValue = prefs.getString("slicer_layer_height", "Profil par défaut") ?: "Profil par défaut"
                val infillPatternValue = prefs.getString("slicer_infill_pattern", "gyroid") ?: "gyroid"
                val wallLoopsValue = prefs.getInt("slicer_wall_loops", 2)
                val topLayersValue = prefs.getInt("slicer_top_layers", 5)
                val bottomLayersValue = prefs.getInt("slicer_bottom_layers", 4)
                val supportEnabled = prefs.getBoolean("slicer_supports", false)
                val supportTypeValue = prefs.getString("slicer_support_type", "normal(auto)") ?: "normal(auto)"
                val supportStyleValue = prefs.getString("slicer_support_style", "default") ?: "default"
                val supportAngleValue = prefs.getInt("slicer_support_angle", 30)
                val supportOnBedValue = prefs.getBoolean("slicer_support_on_bed", false)
                val supportSpacingValue = prefs.getInt("slicer_support_spacing_tenths", 25) / 10.0
                val options = JSONObject().put("process", processName).put("filament", filamentName)
                    .put("infill", infillValue).put("plate", projectOptions.plate)
                    .put("arrange", projectOptions.arrange)
                    .put("nozzle_temperature", if (nozzleTemperatureValue == "Profil par défaut" || nozzleTemperatureValue == "Auto – température définie par le filament") JSONObject.NULL else nozzleTemperatureValue.toInt())
                    .put("bed_temperature", if (bedTemperatureValue == "Profil par défaut" || bedTemperatureValue == "Auto – température définie par le filament") JSONObject.NULL else bedTemperatureValue.toInt())
                    .put("layer_height", if (layerHeightValue == "Profil par défaut" || layerHeightValue == "Auto – épaisseur définie par le profil de qualité") JSONObject.NULL else layerHeightValue.toDouble())
                    .put("infill_pattern", infillPatternValue)
                    .put("wall_loops", wallLoopsValue)
                    .put("top_shell_layers", topLayersValue)
                    .put("bottom_shell_layers", bottomLayersValue)
                    .put("supports", supportEnabled).put("support_type", supportTypeValue)
                    .put("support_style", supportStyleValue)
                    .put("support_threshold_angle", supportAngleValue)
                    .put("support_on_build_plate_only", supportOnBedValue)
                    .put("support_base_pattern_spacing", supportSpacingValue)
                    .put("speed_percent", prefs.getInt("slicer_speed_percent", 100))
                val sliceBody = options.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                // Persist the job before the long request. If Android closes or the connection
                // drops, history can query the existing job rather than launching a duplicate.
                rememberSliceJob(name, processName, filamentName, infillValue, jobId, sliceBase)
                runOnUiThread { progressText.text = "Tranchage en cours… Cette opération peut prendre plusieurs minutes." }
                val result = slicerHttp.newCall(jobRequest("/api/jobs/$jobId/slice", "POST", sliceBody)).execute().use { response ->
                    val sliceText = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw IOException("Tranchage refusé (${response.code}) : $sliceText")
                    JSONObject(sliceText)
                }
                if (!sameConnection()) throw IOException("Profil ou connexion modifié pendant le tranchage.")
                if (!projectOptions.arrange && result.opt("arrange") != false)
                    throw IOException("Le slicer n’a pas confirmé la conservation de la disposition.")
                if (projectOptions.plate != 0 && result.optInt("requested_plate", -1) != projectOptions.plate)
                    throw IOException("Le slicer n’a pas confirmé le plateau demandé.")
                val plateEntries = result.optJSONArray("gcodes")?.let { array ->
                    (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                }.orEmpty()
                val plateNumbers = plateEntries.map { it.optInt("plate", -1) }
                if (plateNumbers.any { it !in 1..99 } || plateNumbers.distinct().size != plateNumbers.size)
                    throw IOException("Le slicer a retourné des numéros de plateaux invalides.")
                if (projectOptions.plate != 0 && plateNumbers != listOf(projectOptions.plate))
                    throw IOException("Le G-code reçu ne correspond pas au plateau demandé.")
                // Record every available plate before prompting. Cancelling the chooser
                // no longer loses access to the completed server-side slicing job.
                runOnUiThread {
                    if (sameConnection()) {
                        var allRecorded = plateEntries.isNotEmpty() && plateEntries.size <= 20
                        for (entry in plateEntries.asReversed()) {
                            val size = entry.optLong("size", -1L)
                            if (size in 1..SliceFileStore.MAX_GCODE_BYTES) {
                                if (!saveSliceHistory(name, processName, filamentName, infillValue, jobId, entry.optInt("plate"), sliceBase, size))
                                    allRecorded = false
                            } else allRecorded = false
                        }
                        if (allRecorded) forgetSliceJob(sliceBase, jobId)
                    }
                }
                var selectedPlate = if (plateEntries.size > 1) {
                    val selected = java.util.concurrent.atomic.AtomicInteger(-1)
                    val selectionDone = java.util.concurrent.CountDownLatch(1)
                    runOnUiThread {
                        val labels = plateEntries.map { entry ->
                            val plateNumber = entry.optInt("plate", 1)
                            val sizeKb = entry.optLong("size", 0L) / 1024L
                            "Plateau $plateNumber · $sizeKb Ko"
                        }
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Choisir le plateau (${plateEntries.size} disponibles)")
                            .setItems(labels.toTypedArray()) { _, which ->
                                selected.set(plateEntries[which].optInt("plate", which + 1))
                                selectionDone.countDown()
                            }
                            .setNegativeButton("Annuler") { _, _ -> selectionDone.countDown() }
                            .setOnCancelListener { selectionDone.countDown() }
                            .show().also { chooser ->
                                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                    if (chooser.isShowing) chooser.dismiss()
                                    selectionDone.countDown()
                                }, 5 * 60 * 1000L)
                            }
                    }
                    if (!selectionDone.await(5, java.util.concurrent.TimeUnit.MINUTES) || selected.get() < 1) {
                        throw IOException("Sélection du plateau annulée ou expirée.")
                    }
                    selected.get()
                } else {
                    plateEntries.firstOrNull()?.optInt("plate", 1) ?: 1
                }
                runOnUiThread { progressText.text = "Tranchage terminé. Récupération du fichier G-code…" }
                fun downloadPlate(plate: Int): File {
                    val expected = plateEntries.firstOrNull { it.optInt("plate") == plate }?.optLong("size", -1L)
                        ?.takeIf { it > 0L }
                    return downloadSliceGcode(sliceBase, jobId, plate, expected, jobRequest("/api/jobs/$jobId/gcode?plate=$plate"))
                }
                var gcodeFile = downloadPlate(selectedPlate)
                if (!sameConnection()) throw IOException("Connexion ou profil modifié pendant le téléchargement.")
                var currentMetrics = readSlicedGcodeMetrics(gcodeFile)
                val filamentPricePerKg = prefs.getFloat("filament_price_per_kg", 25f).toDouble().coerceAtLeast(0.0)
                fun metricsSummary(metrics: SlicedGcodeMetrics): String {
                    val cost = metrics.filamentGrams?.let {
                        String.format(java.util.Locale.FRANCE, "%.2f €", it / 1000.0 * filamentPricePerKg)
                    } ?: "indisponible (poids G-code absent)"
                    return "Durée estimée : ${metrics.durationText}\nFilament estimé : ${metrics.filamentText}\nCoût filament estimé : $cost\n"
                }
                runOnUiThread {
                    if (progressDialog.isShowing) progressDialog.dismiss()
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    saveSliceHistory(name, processName, filamentName, infillValue, jobId, selectedPlate, sliceBase, gcodeFile.length())
                    val supportSummary = if (supportEnabled) {
                        "Supports : activés · $supportTypeValue · $supportStyleValue · angle $supportAngleValue°" +
                            (if (supportOnBedValue) " · plateau uniquement" else "") +
                            " · espacement " + String.format(java.util.Locale.FRANCE, "%.1f", supportSpacingValue) + " mm\n"
                    } else "Supports : désactivés\n"
                    val plateSummary = if (plateEntries.isNotEmpty()) "Plateau sélectionné : $selectedPlate (${plateEntries.size} disponible(s))\n" else ""
                    val info = "Tranchage terminé.\n${plateSummary}Profil : $processName\nFilament : $filamentName\nRemplissage : $infillValue %\n" +
                        metricsSummary(currentMetrics) + supportSummary +
                        "Fichier G-code : ${gcodeFile.length() / 1024} Ko\n\nLe coût est calculé avec le prix au kilo enregistré dans les réglages slicer. L'électricité et l'usure ne sont pas incluses."
                    val resultPanel = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(20, 8, 20, 12)
                    }
                    val infoView = label(info, 13f, paletteText())
                    resultPanel.addView(infoView, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ))
                    val resultDialog = android.app.AlertDialog.Builder(this)
                        .setTitle("G-code prêt")
                        .setView(resultPanel)
                        .create()
                    var switchingPlate = false
                    val sendButton = action("Envoyer et démarrer", true) {
                        if (switchingPlate || !sameConnection() || !printerIsConnected || verifiedRefreshConnection != sliceConnection || !isKobraXPrinterSelected()) {
                            message("Imprimante ou profil indisponible : envoi bloqué.")
                            return@action
                        }
                        val confirmedFile = gcodeFile
                        val confirmedPlate = selectedPlate
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Confirmer le lancement")
                            .setMessage("Plateau $confirmedPlate · ${sliceConnection.profileName}\nLe G-code sera envoyé à Home Assistant avec une demande de démarrage. Vérifie que le plateau est libre, que le fichier correspond bien à la Kobra X et que l’imprimante est prête.")
                            .setNegativeButton("Annuler", null)
                            .setPositiveButton("Confirmer l’envoi") { _, _ ->
                                requestSensitiveCommandAccess {
                                    if (!sameConnection() || !printerIsConnected || verifiedRefreshConnection != sliceConnection || !isKobraXPrinterSelected() ||
                                        switchingPlate || selectedPlate != confirmedPlate) {
                                        message("Connexion, imprimante ou plateau modifié : envoi annulé.")
                                    } else {
                                        resultDialog.dismiss()
                                        sendGcodeFileUnlocked(confirmedFile, expectedConnection = sliceConnection)
                                    }
                                }
                            }
                            .show()
                    }
                    sendButton.isEnabled = sameConnection() && printerIsConnected && verifiedRefreshConnection == sliceConnection && isKobraXPrinterSelected()
                    resultPanel.addView(sendButton)
                    val previewButton = action("Aperçu du G-code", false) {
                        if (!switchingPlate) previewLocalGcode(gcodeFile)
                    }
                    val saveButton = action("Enregistrer", false) {
                        if (!switchingPlate) saveGcodeToDevice(gcodeFile)
                    }
                    var switchButton: Button? = null
                    fun setSwitching(value: Boolean) {
                        switchingPlate = value
                        switchButton?.isEnabled = !value
                        previewButton.isEnabled = !value
                        saveButton.isEnabled = !value
                        sendButton.isEnabled = !value && sameConnection() && printerIsConnected && verifiedRefreshConnection == sliceConnection && isKobraXPrinterSelected()
                    }
                    if (plateEntries.size > 1) {
                        switchButton = action("Choisir un autre plateau", false) {
                            if (switchingPlate) return@action
                            val labels = plateEntries.map { entry ->
                                val number = entry.optInt("plate", 1)
                                val sizeKb = entry.optLong("size", 0L) / 1024L
                                "Plateau $number · $sizeKb Ko"
                            }
                            android.app.AlertDialog.Builder(this)
                                .setTitle("Autres plateaux du projet")
                                .setItems(labels.toTypedArray()) { _, index ->
                                    val nextPlate = plateEntries[index].optInt("plate", index + 1)
                                    if (nextPlate == selectedPlate) return@setItems
                                    setSwitching(true)
                                    infoView.text = "Téléchargement du plateau $nextPlate…\nLe plateau $selectedPlate reste le dernier fichier validé."
                                    message("Téléchargement du G-code du plateau $nextPlate…")
                                    thread {
                                        try {
                                            val nextFile = downloadPlate(nextPlate)
                                            if (!sameConnection()) throw IOException("Connexion ou profil modifié.")
                                            val nextMetrics = readSlicedGcodeMetrics(nextFile)
                                            runOnUiThread {
                                                if (!resultDialog.isShowing) return@runOnUiThread
                                                if (!sameConnection()) {
                                                    setSwitching(false)
                                                    infoView.text = "Profil modifié : relance le tranchage."
                                                    return@runOnUiThread
                                                }
                                                gcodeFile = nextFile
                                                currentMetrics = nextMetrics
                                                selectedPlate = nextPlate
                                                saveSliceHistory(name, processName, filamentName, infillValue, jobId, selectedPlate, sliceBase, gcodeFile.length())
                                                infoView.text = "Tranchage terminé.\nPlateau sélectionné : $selectedPlate (${plateEntries.size} disponible(s))\nProfil : $processName\nFilament : $filamentName\nRemplissage : $infillValue %\n" +
                                                    metricsSummary(currentMetrics) + supportSummary + "Fichier G-code : ${gcodeFile.length() / 1024} Ko\n\nLe coût est calculé avec le prix au kilo enregistré dans les réglages slicer. L'électricité et l'usure ne sont pas incluses."
                                                setSwitching(false)
                                                message("G-code du plateau $selectedPlate prêt.")
                                            }
                                        } catch (e: Exception) {
                                            runOnUiThread {
                                                if (!resultDialog.isShowing) return@runOnUiThread
                                                setSwitching(false)
                                                infoView.text = "Échec du téléchargement du plateau $nextPlate.\nPlateau conservé : $selectedPlate.\n" +
                                                    metricsSummary(currentMetrics) + "Fichier G-code : ${gcodeFile.length() / 1024} Ko"
                                                message("Erreur de téléchargement du plateau : ${e.message}")
                                            }
                                        }
                                    }
                                }
                                .setNegativeButton("Fermer", null)
                                .show()
                        }
                        switchButton?.let { resultPanel.addView(it) }
                    }
                    resultPanel.addView(previewButton)
                    resultPanel.addView(saveButton)
                    resultPanel.addView(action("Fermer", false) {
                        resultDialog.dismiss()
                    })
                    resultDialog.show()
                    message("Tranchage terminé. G-code prêt à être enregistré.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (progressDialog.isShowing) progressDialog.dismiss()
                    val details = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Échec du tranchage")
                        .setMessage(details)
                        .setPositiveButton("Fermer", null)
                        .show()
                    message("Erreur slicer : $details")
                }
            } finally { temp?.delete(); scaledFile?.delete() }
        }
    }

    private fun downloadSliceGcode(base: String, jobId: String, plate: Int, expectedSize: Long?, req: Request): File {
        val destination = SliceFileStore.file(cacheDir, base, jobId, plate)
        return slicerHttp.newCall(req).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = if (response.code == 404) "G-code ou tâche expiré(e)." else "HTTP ${response.code}."
                throw IOException("Téléchargement impossible : $detail")
            }
            val body = response.body ?: throw IOException("Réponse G-code vide.")
            val length = body.contentLength().takeIf { it >= 0L }
            if (expectedSize != null && length != null && expectedSize != length)
                throw IOException("Taille du G-code différente de celle annoncée.")
            body.byteStream().use { SliceFileStore.install(it, destination, expectedSize ?: length) }
        }
    }

    private fun previewLocalGcode(file: File) {
        message("Lecture locale du parcours G-code…")
        thread {
            try {
                if (!SliceFileStore.valid(file, null)) throw IOException("Fichier absent ou invalide.")
                val preview = file.inputStream().use { GcodePreviewDialog.parse(it) }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (preview.segments.isEmpty()) message("Aucun déplacement exploitable dans ce G-code.")
                    else GcodePreviewDialog(this, preview).show()
                }
            } catch (e: Exception) {
                runOnUiThread { message("Aperçu impossible : ${e.message}") }
            }
        }
    }

    private data class SlicedGcodeMetrics(
        val durationText: String,
        val filamentText: String,
        val filamentGrams: Double?
    )

    private fun readSlicedGcodeMetrics(file: File): SlicedGcodeMetrics {
        var seconds: Double? = null
        var grams: Double? = null
        var filamentMm: Double? = null
        val number = Regex("""[-+]?(?:\d+(?:[.,]\d*)?|[.,]\d+)""")
        file.bufferedReader().useLines { lines ->
            lines.forEach { raw ->
                val line = raw.trim()
                val upper = line.uppercase()
                if (upper.startsWith(";TIME:")) {
                    seconds = number.find(line.substringAfter(":"))?.value?.replace(',', '.')?.toDoubleOrNull() ?: seconds
                }
                if (upper.contains("ESTIMATED PRINTING TIME")) {
                    val value = line.substringAfter("=", "").trim()
                    val hms = Regex("""(?i)(?:(\d+)\s*h)?\s*(?:(\d+)\s*m)?\s*(?:(\d+(?:[.,]\d+)?)\s*s)?""").matchEntire(value)
                    if (hms != null) {
                        val h = hms.groupValues[1].toDoubleOrNull() ?: 0.0
                        val m = hms.groupValues[2].toDoubleOrNull() ?: 0.0
                        val sec = hms.groupValues[3].replace(',', '.').toDoubleOrNull() ?: 0.0
                        if (h + m + sec > 0) seconds = h * 3600 + m * 60 + sec
                    }
                }
                if (upper.contains("FILAMENT USED [G]")) {
                    grams = number.find(line.substringAfter("="))?.value?.replace(',', '.')?.toDoubleOrNull() ?: grams
                }
                if (upper.contains("FILAMENT USED [MM]")) {
                    filamentMm = number.find(line.substringAfter("="))?.value?.replace(',', '.')?.toDoubleOrNull() ?: filamentMm
                }
            }
        }
        val durationText = seconds?.takeIf { it > 0 }?.let {
            val total = it.toLong()
            val h = total / 3600
            val m = (total % 3600) / 60
            val sec = total % 60
            if (h > 0) "${h} h ${m} min" else "${m} min ${sec} s"
        } ?: "Non indiquée"
        val filamentText = when {
            grams != null -> String.format(java.util.Locale.FRANCE, "%.1f g", grams)
            filamentMm != null -> String.format(java.util.Locale.FRANCE, "%.1f m (poids non indiqué)", filamentMm!! / 1000.0)
            else -> "Non indiqué"
        }
        return SlicedGcodeMetrics(durationText, filamentText, grams)
    }

    private fun readPendingSliceJobs(): List<JSONObject> = try {
        val array = org.json.JSONArray(prefs.getString("slice_pending", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    } catch (_: Exception) { emptyList() }

    @Synchronized private fun rememberSliceJob(name: String, process: String, filament: String, infill: Int, jobId: String, base: String) {
        try {
            val updated = org.json.JSONArray().put(JSONObject()
                .put("model", name.take(160)).put("process", process.take(80)).put("filament", filament.take(80))
                .put("infill", infill).put("job_id", jobId).put("slicer_base", base).put("date", System.currentTimeMillis()))
            readPendingSliceJobs().filterNot { it.optString("job_id") == jobId && it.optString("slicer_base") == base }
                .take(11).forEach { updated.put(it) }
            // Commit before starting the long request so process death doesn't lose the reference.
            prefs.edit().putString("slice_pending", updated.toString()).commit()
        } catch (_: Exception) {}
    }

    @Synchronized private fun forgetSliceJob(base: String, jobId: String) {
        val remaining = org.json.JSONArray()
        readPendingSliceJobs().filterNot { it.optString("job_id") == jobId && it.optString("slicer_base") == base }
            .forEach { remaining.put(it) }
        prefs.edit().putString("slice_pending", remaining.toString()).apply()
    }

    private fun showPendingSliceJob(item: JSONObject) {
        val base = item.optString("slicer_base")
        val jobId = item.optString("job_id")
        if (!isAllowedSlicerUrl(base) || !jobId.matches(Regex("[a-f0-9]{16}"))) {
            message("Référence de tranchage invalide."); return
        }
        fun forget() {
            android.app.AlertDialog.Builder(this)
                .setTitle("Retirer cette référence ?")
                .setMessage("La tâche du slicer et ses fichiers ne seront pas supprimés.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Retirer") { _, _ -> forgetSliceJob(base, jobId); showSliceHistory() }
                .show()
        }
        if (base != slicerBase() || isOfflineMode()) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Slicer d’origine indisponible")
                .setMessage("Reconnecte-toi au même slicer pour vérifier ce tranchage.")
                .setNeutralButton("Retirer", { _, _ -> forget() })
                .setPositiveButton("Fermer", null).show()
            return
        }
        val connection = currentRefreshConnection()
        val progress = android.app.AlertDialog.Builder(this)
            .setTitle("Vérification du tranchage").setMessage("Recherche de la tâche existante…")
            .setCancelable(false).show()
        thread {
            try {
                if (slicerBase() != base || currentRefreshConnection() != connection) throw IOException("Connexion modifiée.")
                val result = slicerHttp.newCall(slicerRequestFor(base, connection.token, "/api/jobs/$jobId")).execute().use { response ->
                    if (response.code == 404) throw IOException("Tâche introuvable ou expirée sur le slicer.")
                    if (!response.isSuccessful) throw IOException("Erreur slicer HTTP ${response.code}.")
                    JSONObject(response.body?.string().orEmpty())
                }
                runOnUiThread {
                    progress.dismiss()
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (currentRefreshConnection() != connection || slicerBase() != base) {
                        message("Connexion modifiée : ouvre de nouveau l’historique."); return@runOnUiThread
                    }
                    val status = result.optString("status")
                    val array = result.optJSONArray("gcodes")
                    val entries = if (array != null) (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                        else emptyList()
                    val valid = result.optString("id") == jobId && array?.length() == entries.size && entries.isNotEmpty() && entries.all {
                        it.optInt("plate", -1) in 1..99 && it.optLong("size", -1L) in 1..SliceFileStore.MAX_GCODE_BYTES
                    } && entries.map { it.optInt("plate") }.distinct().size == entries.size
                    if (status == "sliced" && valid) {
                        val labels = entries.map { "Plateau ${it.optInt("plate")} · ${it.optLong("size") / 1024} Ko" }
                        android.app.AlertDialog.Builder(this)
                            .setTitle(item.optString("model", "Tranchage récupéré"))
                            .setItems(labels.toTypedArray()) { _, index ->
                                val entry = entries[index]
                                val plate = entry.optInt("plate")
                                val size = entry.optLong("size")
                                val recovered = JSONObject(item.toString()).put("plate", plate).put("size", size)
                                // Only references are stored here. The selected file will be verified when downloaded.
                                saveSliceHistory(item.optString("model"), item.optString("process"), item.optString("filament"),
                                    item.optInt("infill"), jobId, plate, base, size)
                                if (entries.size == 1) forgetSliceJob(base, jobId)
                                showSliceHistoryEntry(recovered)
                            }
                            .setNeutralButton("Retirer") { _, _ -> forget() }
                            .setPositiveButton("Fermer", null).show()
                    } else {
                        val detail = when (status) {
                            "slicing" -> "Le slicer travaille encore. Réessaie dans quelques instants."
                            "uploaded" -> "Modèle reçu, mais le slicer n’a pas confirmé le lancement du tranchage."
                            "error" -> "Le tranchage a échoué sur le slicer. Vérifie le modèle et les réglages."
                            else -> "Le slicer n’a pas encore retourné de G-code exploitable."
                        }
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Statut du tranchage").setMessage(detail)
                            .setNeutralButton("Retirer") { _, _ -> forget() }
                            .setNegativeButton("Fermer", null)
                            .setPositiveButton("Actualiser") { _, _ -> showPendingSliceJob(item) }.show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progress.dismiss()
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Vérification impossible").setMessage(e.message ?: "Erreur slicer.")
                        .setNeutralButton("Retirer") { _, _ -> forget() }
                        .setPositiveButton("Fermer", null).show()
                }
            }
        }
    }

    private fun saveSliceHistory(
        modelName: String,
        process: String,
        filament: String,
        infill: Int,
        jobId: String,
        plate: Int,
        base: String,
        size: Long
    ): Boolean {
        return try {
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
                .put("plate", plate)
                .put("job_id", jobId)
                .put("slicer_base", base)
                .put("size", size)
                .put("date", System.currentTimeMillis()))
            for (i in 0 until history.length()) {
                if (updated.length() >= 20) break
                val item = history.optJSONObject(i) ?: continue
                if (item.optString("slicer_base") == base && item.optString("job_id") == jobId &&
                    item.optInt("plate", 1) == plate) continue
                updated.put(item)
            }
            prefs.edit().putString("slice_history", updated.toString()).apply()
            true
        } catch (_: Exception) {
            // L'historique est facultatif : une erreur de stockage ne bloque pas le G-code.
            false
        }
    }

    private fun showSliceHistory() {
        val history = try {
            org.json.JSONArray(prefs.getString("slice_history", "[]") ?: "[]")
        } catch (_: Exception) {
            org.json.JSONArray()
        }
        val pending = readPendingSliceJobs()
        if (history.length() == 0 && pending.isEmpty()) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Historique des tranchages")
                .setMessage("Aucun tranchage n’a encore été enregistré. Lance un tranchage depuis cette page : il apparaîtra ici une fois terminé.")
                .setPositiveButton("Fermer", null)
                .show()
            return
        }
        val entries = (0 until history.length()).mapNotNull { history.optJSONObject(it) }
        val completedLines = entries.mapIndexed { itemIndex, item ->
            val date = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, java.util.Locale.FRANCE
            ).format(java.util.Date(item.optLong("date")))
            (itemIndex + 1).toString() + ". " + item.optString("model") +
                "\n" + date + "\n" + item.optString("process") + " · " +
                item.optString("filament") + " · " + item.optInt("infill") + " % · plateau " + item.optInt("plate", 1)
        }
        val lines = pending.map { "⏳ À récupérer : ${it.optString("model")}\nVérifier le tranchage sur le slicer" } + completedLines
        android.app.AlertDialog.Builder(this)
            .setTitle("Historique des tranchages (" + lines.size + ")")
            .setItems(lines.toTypedArray()) { _, index ->
                if (index < pending.size) showPendingSliceJob(pending[index])
                else showSliceHistoryEntry(entries[index - pending.size])
            }
            .setNeutralButton("Effacer") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Effacer l'historique ?")
                    .setMessage("Les opérations enregistrées et références de travaux à récupérer seront effacées de l’historique local, sans supprimer les fichiers du slicer.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Effacer") { _, _ ->
                        prefs.edit().remove("slice_history").remove("slice_pending").apply()
                        message("Historique effacé.")
                    }.show()
            }
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun showSliceHistoryEntry(item: JSONObject) {
        val jobId = item.optString("job_id")
        val plate = item.optInt("plate", 1)
        val base = item.optString("slicer_base")
        val size = item.optLong("size", -1L).takeIf { it > 0L }
        if (base.isBlank() || size == null || !isAllowedSlicerUrl(base)) {
            android.app.AlertDialog.Builder(this)
                .setTitle(item.optString("model", "Tranchage"))
                .setMessage("Ancienne entrée sans référence de serveur vérifiable. Tu peux conserver l’historique, mais il faut retrancher le modèle pour récupérer son G-code.")
                .setPositiveButton("Fermer", null).show()
            return
        }
        val cached = try { SliceFileStore.file(cacheDir, base, jobId, plate) } catch (e: IOException) {
            message(e.message ?: "Référence de tranchage invalide."); return
        }
        fun showReady(file: File) {
            if (isFinishing || isDestroyed) return
            android.app.AlertDialog.Builder(this)
                .setTitle(item.optString("model", "G-code"))
                .setMessage("Plateau $plate · ${file.length() / 1024} Ko\nG-code disponible. Aucune commande ne sera envoyée à l’imprimante.")
                .setNeutralButton("Aperçu") { _, _ -> previewLocalGcode(file) }
                .setPositiveButton("Enregistrer") { _, _ -> saveGcodeToDevice(file) }
                .setNegativeButton("Fermer", null).show()
        }
        if (SliceFileStore.valid(cached, size)) {
            showReady(cached)
            return
        }
        if (slicerBase() != base || isOfflineMode()) {
            message("G-code absent du cache : reconnecte-toi au slicer d’origine pour le récupérer.")
            return
        }
        val connection = currentRefreshConnection()
        val progress = android.app.AlertDialog.Builder(this)
            .setTitle("Récupération du G-code")
            .setMessage("Téléchargement du plateau $plate…")
            .setCancelable(false).show()
        thread {
            try {
                if (slicerBase() != base || currentRefreshConnection() != connection)
                    throw IOException("Connexion modifiée.")
                val file = downloadSliceGcode(base, jobId, plate, size,
                    slicerRequestFor(base, connection.token, "/api/jobs/$jobId/gcode?plate=$plate"))
                runOnUiThread {
                    progress.dismiss()
                    if (slicerBase() == base && currentRefreshConnection() == connection) showReady(file)
                    else message("Connexion modifiée : ouvre de nouveau l’historique.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progress.dismiss()
                    message("Récupération impossible : ${e.message} Les tâches du slicer peuvent expirer après 14 jours d’inactivité.")
                }
            }
        }
    }

    private fun pickGcodeForAnalysis() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, 44)
    }

    private fun pickGcodeForPreview() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, 46)
    }

    private fun previewGcode(uri: android.net.Uri) {
        message("Lecture locale du parcours G-code…")
        thread {
            try {
                val input = contentResolver.openInputStream(uri) ?: throw IOException("Fichier illisible.")
                val preview = input.use { GcodePreviewDialog.parse(it) }
                runOnUiThread {
                    if (preview.segments.isEmpty()) {
                        message("Aucun déplacement exploitable trouvé dans ce G-code.")
                    } else {
                        GcodePreviewDialog(this, preview).show()
                        message("Aperçu G-code chargé : ${preview.layerCount} couches.")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { message("Aperçu G-code impossible : ${e.message}") }
            }
        }
    }

    private fun analyzeGcode(uri: android.net.Uri) {
        message("Analyse locale du G-code en cours…")
        thread {
            try {
                var lineCount = 0L
                var moveCount = 0L
                var layerCount = 0
                var filamentChanges = 0
                var syntaxWarnings = 0
                var timeSeconds: Double? = null
                var filamentMm: Double? = null
                var filamentGrams: Double? = null
                var hasEndCommand = false
                val warningExamples = ArrayList<String>(5)
                val timePattern = Regex("""(?i)(?:(\d+)\s*h)?\s*(?:(\d+)\s*m)?\s*(?:(\d+(?:[.,]\d+)?)\s*s)?""")
                val numberPattern = Regex("""[-+]?(?:\d+(?:\.\d*)?|\.\d+)""")
                val axisPattern = Regex("""([XYZE])([^\sXYZE;]+)""", RegexOption.IGNORE_CASE)
                val validAxisPattern = Regex("""[XYZE][-+]?(?:\d+(?:\.\d*)?|\.\d+)""", RegexOption.IGNORE_CASE)
                val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else null
                } ?: "Fichier G-code"

                contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { lines ->
                    lines.forEach { raw ->
                        lineCount++
                        val line = raw.trim()
                        if (line.isEmpty()) return@forEach
                        val upper = line.uppercase()
                        if (upper.startsWith(";LAYER_CHANGE") || upper.matches(Regex(""";\s*LAYER:\s*\d+.*""", RegexOption.IGNORE_CASE)) ||
                            upper.contains("; LAYER NUM/") || upper.contains(";LAYER_NUM:")) layerCount++
                        if (Regex("""(?:^|\s)M600(?:\s|$)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) filamentChanges++
                        if (Regex("""^(M2|M30)(?:\s|$)""", RegexOption.IGNORE_CASE).containsMatchIn(line)) hasEndCommand = true
                        if (upper.startsWith(";TIME:")) timeSeconds = upper.substringAfter(":").trim().toDoubleOrNull() ?: timeSeconds
                        if (upper.contains("ESTIMATED PRINTING TIME")) {
                            val m = timePattern.matchEntire(line.substringAfter("=").trim())
                            if (m != null) {
                                val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
                                val min = m.groupValues[2].toDoubleOrNull() ?: 0.0
                                val sec = m.groupValues[3].replace(',', '.').toDoubleOrNull() ?: 0.0
                                val total = h * 3600 + min * 60 + sec
                                if (total > 0) timeSeconds = total
                            }
                        }
                        if (upper.contains("FILAMENT USED [MM]")) filamentMm = numberPattern.find(line.substringAfter("="))?.value?.toDoubleOrNull() ?: filamentMm
                        if (upper.contains("FILAMENT USED [G]")) filamentGrams = numberPattern.find(line.substringAfter("="))?.value?.toDoubleOrNull() ?: filamentGrams

                        val commandLine = line.substringBefore(";").trim()
                        val isMove = Regex("""^G0?1(?:\s|[XYZEF])""", RegexOption.IGNORE_CASE).containsMatchIn(commandLine) ||
                            Regex("""^G0(?:\s|[XYZEF])""", RegexOption.IGNORE_CASE).containsMatchIn(commandLine)
                        if (isMove) {
                            moveCount++
                            if (Regex("""[XYZE]""", RegexOption.IGNORE_CASE).containsMatchIn(commandLine)) {
                                val validAxes = validAxisPattern.findAll(commandLine).count()
                                val axisTokens = axisPattern.findAll(commandLine).count()
                                if (validAxes == 0 || axisTokens > validAxes) {
                                    syntaxWarnings++
                                    if (warningExamples.size < 5) warningExamples.add("Ligne $lineCount : $commandLine")
                                }
                            } else if (commandLine.matches(Regex("""(?i)^G0?1\s*"""))) {
                                syntaxWarnings++
                                if (warningExamples.size < 5) warningExamples.add("Ligne $lineCount : déplacement sans coordonnée")
                            }
                        }
                    }
                } ?: throw IOException("Impossible de lire le fichier sélectionné.")

                val duration = timeSeconds?.takeIf { it > 0 }?.let { total ->
                    val seconds = total.toLong()
                    val hours = seconds / 3600
                    val minutes = (seconds % 3600) / 60
                    val secs = seconds % 60
                    if (hours > 0) "${hours} h ${minutes} min" else "${minutes} min ${secs} s"
                } ?: "Non indiquée dans le fichier"
                val sizeBytes = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                val details = buildString {
                    append("Fichier : ").append(name).append("\n")
                    if (sizeBytes >= 0) append("Taille : ").append(String.format(java.util.Locale.FRANCE, "%.2f Mo", sizeBytes / 1048576.0)).append("\n")
                    append("Lignes : ").append(lineCount).append("\n")
                    append("Mouvements G0/G1 : ").append(moveCount).append("\n")
                    append("Couches détectées : ").append(if (layerCount > 0) layerCount else "Non détectées").append("\n")
                    append("Durée estimée : ").append(duration).append("\n")
                    append("Filament : ").append(filamentMm?.let { String.format(java.util.Locale.FRANCE, "%.1f mm (%.2f m)", it, it / 1000.0) } ?: "Longueur non indiquée")
                    filamentGrams?.let { append(" · ").append(String.format(java.util.Locale.FRANCE, "%.1f g", it)) }
                    append("\nChangements de filament M600 : ").append(filamentChanges).append("\n")
                    append("Commande de fin M2/M30 : ").append(if (hasEndCommand) "présente" else "non détectée").append("\n")
                    append("Anomalies syntaxiques simples : ").append(syntaxWarnings)
                    if (warningExamples.isNotEmpty()) {
                        append("\n\nExemples à vérifier :\n")
                        warningExamples.forEach { append("• ").append(it).append("\n") }
                    }
                    append("\n\nAnalyse indicative : elle ne remplace pas la vérification du G-code dans le slicer. Aucun code n'a été exécuté ni envoyé à l'imprimante.")
                }
                runOnUiThread {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Rapport G-code")
                        .setMessage(details)
                        .setPositiveButton("Fermer", null)
                        .show()
                    message("Analyse G-code terminée.")
                }
            } catch (e: Exception) {
                runOnUiThread { message("Analyse G-code impossible : ${e.message}") }
            }
        }
    }

    private fun parseStlForAssembly(file: File, maxTriangles: Int = 500_000): FloatArray {
        if (file.length() > 200L * 1024L * 1024L) throw IOException("${file.name} dépasse 200 Mo.")
        var values = FloatArray(9000)
        var valueCount = 0
        fun appendValue(value: Float) {
            if (valueCount >= values.size) values = values.copyOf(values.size * 2)
            values[valueCount++] = value
        }
        java.io.RandomAccessFile(file, "r").use { input ->
            if (input.length() >= 84L) {
                input.seek(80)
                val count = Integer.reverseBytes(input.readInt())
                if (count in 1..maxTriangles && 84L + count.toLong() * 50L == input.length()) {
                    val binaryValues = FloatArray(count * 9)
                    var binaryIndex = 0
                    repeat(count) {
                        repeat(12) { input.readUnsignedByte() }
                        repeat(9) {
                            val raw = Integer.reverseBytes(input.readInt())
                            val value = java.lang.Float.intBitsToFloat(raw)
                            if (!value.isFinite()) throw IOException("Coordonnée invalide dans ${file.name}.")
                            binaryValues[binaryIndex++] = value
                        }
                        input.readUnsignedShort()
                    }
                    return binaryValues
                }
            }
        }
        val vertex = Regex("^\\s*vertex\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)", RegexOption.IGNORE_CASE)
        file.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { line ->
                val match = vertex.find(line) ?: return@forEach
                for (i in 1..3) {
                    val value = match.groupValues[i].toFloatOrNull() ?: throw IOException("STL ASCII invalide : ${file.name}.")
                    if (!value.isFinite()) throw IOException("Coordonnée invalide dans ${file.name}.")
                    appendValue(value)
                }
                if (valueCount / 9 > maxTriangles) throw IOException("Trop de triangles pour l'assemblage.")
            }
        }
        if (valueCount == 0 || valueCount % 9 != 0) throw IOException("STL vide ou incomplet : ${file.name}.")
        return values.copyOf(valueCount)
    }

    private fun assembleStlFiles(files: List<File>): File {
        if (files.size < 2) throw IOException("Sélectionne au moins deux fichiers STL.")
        data class Part(val name: String, val vertices: FloatArray, val minX: Float, val maxX: Float, val minY: Float, val maxY: Float, val minZ: Float)
        val parts = mutableListOf<Part>()
        var remainingTriangles = 500_000
        for (file in files) {
            if (remainingTriangles <= 0) throw IOException("L'assemblage est limité à 500 000 triangles.")
            val vertices = parseStlForAssembly(file, remainingTriangles)
            remainingTriangles -= vertices.size / 9
            var minX=Float.POSITIVE_INFINITY; var maxX=Float.NEGATIVE_INFINITY
            var minY=Float.POSITIVE_INFINITY; var maxY=Float.NEGATIVE_INFINITY
            var minZ=Float.POSITIVE_INFINITY
            for (i in vertices.indices step 3) {
                minX=kotlin.math.min(minX,vertices[i]); maxX=kotlin.math.max(maxX,vertices[i])
                minY=kotlin.math.min(minY,vertices[i+1]); maxY=kotlin.math.max(maxY,vertices[i+1])
                minZ=kotlin.math.min(minZ,vertices[i+2])
            }
            parts.add(Part(file.name,vertices,minX,maxX,minY,maxY,minZ))
        }
        val totalTriangles = parts.sumOf { it.vertices.size / 9 }
        if (totalTriangles !in 1..500_000) throw IOException("L'assemblage est limité à 500 000 triangles.")
        val directory = libraryDirectory()
        val output = File(directory, "assemblage_${System.currentTimeMillis()}.stl")
        java.io.DataOutputStream(java.io.BufferedOutputStream(output.outputStream())).use { out ->
            val header = ByteArray(80)
            "AnyRemote multi-model assembly".toByteArray(Charsets.US_ASCII).copyInto(header)
            out.write(header)
            fun writeLEInt(value: Int) {
                out.writeByte(value and 255); out.writeByte((value ushr 8) and 255)
                out.writeByte((value ushr 16) and 255); out.writeByte((value ushr 24) and 255)
            }
            fun writeLEFloat(value: Float) = writeLEInt(java.lang.Float.floatToIntBits(value))
            writeLEInt(totalTriangles)
            var cursorX = 0f
            for (part in parts) {
                val shiftX = cursorX - part.minX
                val shiftY = -(part.minY + part.maxY) * 0.5f
                val shiftZ = -part.minZ
                val v = part.vertices
                for (i in v.indices step 9) {
                    val ax=v[i]+shiftX; val ay=v[i+1]+shiftY; val az=v[i+2]+shiftZ
                    val bx=v[i+3]+shiftX; val by=v[i+4]+shiftY; val bz=v[i+5]+shiftZ
                    val cx=v[i+6]+shiftX; val cy=v[i+7]+shiftY; val cz=v[i+8]+shiftZ
                    val ux=bx-ax; val uy=by-ay; val uz=bz-az
                    val vx=cx-ax; val vy=cy-ay; val vz=cz-az
                    val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
                    val norm=kotlin.math.sqrt(nx*nx+ny*ny+nz*nz).coerceAtLeast(1e-12f)
                    writeLEFloat(nx/norm); writeLEFloat(ny/norm); writeLEFloat(nz/norm)
                    writeLEFloat(ax); writeLEFloat(ay); writeLEFloat(az)
                    writeLEFloat(bx); writeLEFloat(by); writeLEFloat(bz)
                    writeLEFloat(cx); writeLEFloat(cy); writeLEFloat(cz)
                    out.writeByte(0); out.writeByte(0)
                }
                cursorX += (part.maxX - part.minX).coerceAtLeast(0.1f) + 5f
            }
        }
        return output
    }

    private fun showLocalAiSettings() {
        if (isOfflineMode()) { message("Mode hors ligne : configuration IA consultable, mais aucun test réseau n'est lancé."); }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 12, 28, 8) }
        val url = EditText(this).apply {
            hint = "http://192.168.1.30:11434"
            setSingleLine(true)
            setText(prefs.getString("local_ai_url", "http://192.168.1.30:11434"))
        }
        val model = EditText(this).apply {
            hint = "Nom exact du modèle Ollama installé (vision pour caméra)"
            setSingleLine(true)
            setText(prefs.getString("local_ai_model", ""))
        }
        panel.addView(label("Adresse du serveur Ollama local", 13f, Color.DKGRAY, true))
        panel.addView(url)
        panel.addView(label("Modèle déjà installé dans Ollama", 13f, Color.DKGRAY, true))
        panel.addView(model)
        panel.addView(label("L'assistant envoie uniquement les mesures et diagnostics du maillage, jamais le fichier 3D. Utilise une adresse locale de confiance ; aucune clé API ni aucun service payant n'est nécessaire.", 11f, Color.DKGRAY))
        android.app.AlertDialog.Builder(this)
            .setTitle("Assistant IA local")
            .setView(panel)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                val base = url.text.toString().trim().trimEnd('/')
                val parsed = android.net.Uri.parse(base)
                val modelName = model.text.toString().trim()
                if (!isAllowedLocalAiUrl(base) || modelName.isBlank()) {
                    message("Adresse Ollama ou nom de modèle invalide.")
                } else {
                    prefs.edit().putString("local_ai_url", base).putString("local_ai_model", modelName).apply()
                    message("Assistant IA local configuré.")
                }
            }.show()
    }

    fun requestLocalAiAdvice(metrics: JSONObject, onResult: (String) -> Unit) {
        if (isOfflineMode()) { onResult("Mode hors ligne : l'assistant IA local n'a pas été contacté."); return }
        val base = (prefs.getString("local_ai_url", "http://192.168.1.30:11434") ?: "").trim().trimEnd('/')
        val model = (prefs.getString("local_ai_model", "") ?: "").trim()
        if (!isAllowedLocalAiUrl(base)) {
            onResult("Adresse Ollama refusée : le serveur doit être sur une IP privée, localhost, un nom .local ou Tailscale.")
            return
        }
        if (model.isBlank()) {
            onResult("Configure d'abord l'adresse Ollama et le nom exact d'un modèle déjà installé.")
            return
        }
        val prompt = "Tu es un assistant de préparation à l'impression 3D FDM. Analyse uniquement ces mesures de maillage : " +
            metrics.toString() +
            ". Réponds en français, avec des recommandations concrètes et hiérarchisées concernant orientation, supports, parois, remplissage et vérifications du G-code. " +
            "Distingue les faits mesurés des hypothèses. Ne prétends jamais avoir vu le modèle, vérifié l'imprimante ou garanti la réussite. " +
            "N'invente pas de dimensions ni de propriétés absentes des données."
        thread {
            try {
                val body = JSONObject().put("model", model).put("prompt", prompt).put("stream", false)
                    .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val request = Request.Builder().url("$base/api/generate")
                    .post(body).header("Accept", "application/json").build()
                val response = localAiHttp.newCall(request).execute()
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw IOException("Ollama HTTP ${response.code} : ${raw.take(500)}")
                val advice = JSONObject(raw).optString("response").trim()
                if (advice.isBlank()) throw IOException("Ollama n'a renvoyé aucun conseil.")
                runOnUiThread { onResult(advice) }
            } catch (e: Exception) {
                runOnUiThread { onResult("Assistant indisponible : ${e.message}") }
            }
        }
    }

    private fun libraryDirectory(): File {
        val dir = File(getExternalFilesDir(null) ?: filesDir, "KobraLibrary")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Impossible de créer la bibliothèque locale.")
        return dir
    }

    private fun importLibraryFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, 45)
    }

    private fun recordModelHistory(file: File) {
        try {
            val history = try {
                org.json.JSONArray(prefs.getString("model_history", "[]") ?: "[]")
            } catch (_: Exception) {
                org.json.JSONArray()
            }
            val path = file.canonicalPath
            val updated = org.json.JSONArray()
            updated.put(JSONObject()
                .put("path", path)
                .put("name", file.name.take(160))
                .put("date", System.currentTimeMillis()))
            for (i in 0 until history.length()) {
                val item = history.optJSONObject(i) ?: continue
                if (item.optString("path") == path) continue
                if (updated.length() >= 30) break
                updated.put(item)
            }
            prefs.edit().putString("model_history", updated.toString()).apply()
        } catch (_: Exception) {
            // L'historique reste facultatif et ne doit pas bloquer l'ouverture d'un modèle.
        }
    }

    private fun showModelHistory() {
        val history = try {
            org.json.JSONArray(prefs.getString("model_history", "[]") ?: "[]")
        } catch (_: Exception) {
            org.json.JSONArray()
        }
        val entries = (0 until history.length()).mapNotNull { index ->
            val item = history.optJSONObject(index) ?: return@mapNotNull null
            val file = File(item.optString("path"))
            if (!file.isFile || file.extension.lowercase() !in listOf("stl", "3mf")) return@mapNotNull null
            val date = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, java.util.Locale.FRANCE
            ).format(java.util.Date(item.optLong("date")))
            Triple(file, item.optString("name", file.name), date)
        }
        if (entries.isEmpty()) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Historique des modèles consultés")
                .setMessage("Aucun modèle STL ou 3MF consulté récemment n’est disponible. Ouvre un modèle depuis la bibliothèque locale pour l’ajouter à cet historique.")
                .setPositiveButton("Fermer", null)
                .show()
            return
        }
        val labels = entries.map { (file, name, date) ->
            name + "\n" + date + " · " + (file.length() / 1024) + " Ko"
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Modèles récents (" + entries.size + ")")
            .setItems(labels.toTypedArray()) { _, index ->
                val file = entries[index].first
                if (file.isFile) {
                    recordModelHistory(file)
                    val uri = android.net.Uri.fromFile(file)
                    ModelPreviewDialog(this, uri) { scaledFile, options -> sliceModel(uri, scaledFile, options) }.show()
                } else {
                    message("Ce fichier n'est plus disponible dans la bibliothèque.")
                }
            }
            .setNeutralButton("Effacer") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Effacer l'historique des modèles ?")
                    .setMessage("Cela efface uniquement la liste des modèles récents, pas les fichiers de la bibliothèque.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Effacer") { _, _ ->
                        prefs.edit().remove("model_history").apply()
                        message("Historique des modèles effacé.")
                    }.show()
            }
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun load3mfThumbnail(file: File): android.graphics.Bitmap? {
        return try {
            java.util.zip.ZipFile(file).use { zip ->
                val entry = zip.entries().asSequence().firstOrNull {
                    val name = it.name.lowercase()
                    name == "metadata/thumbnail.png" || name == "metadata/thumbnail.jpg" || name == "metadata/thumbnail.jpeg" ||
                        name.endsWith("/thumbnail.png") || name.endsWith("/thumbnail.jpg")
                } ?: return@use null
                val bytes = zip.getInputStream(entry).use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > 5 * 1024 * 1024) throw IOException("Vignette 3MF trop volumineuse.")
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (_: Exception) { null }
    }

    private fun stlThumbnailCacheFile(file: File): File {
        val key = file.canonicalPath + "|" + file.length() + "|" + file.lastModified()
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val cache = File(libraryDirectory(), ".thumbnails")
        if (!cache.exists() && !cache.mkdirs()) throw IOException("Impossible de créer le cache des vignettes.")
        return File(cache, "$digest.png")
    }

    private fun loadOrCreateStlThumbnail(file: File): android.graphics.Bitmap? {
        return try {
            val cached = stlThumbnailCacheFile(file)
            if (cached.isFile && cached.length() > 0) {
                android.graphics.BitmapFactory.decodeFile(cached.absolutePath)?.let { return it }
            }
            val vertices = ArrayList<Float>(36_000)
            java.io.RandomAccessFile(file, "r").use { input ->
                val length = input.length()
                if (length < 84) throw IOException("STL trop court.")
                input.seek(80)
                val count = Integer.reverseBytes(input.readInt())
                val expected = 84L + count.toLong() * 50L
                if (count in 1..2_000_000 && expected == length) {
                    val stride = kotlin.math.ceil(count / 4000.0).toInt().coerceAtLeast(1)
                    fun readFloat(): Float {
                        val raw = input.readInt()
                        return java.lang.Float.intBitsToFloat(Integer.reverseBytes(raw))
                    }
                    for (triangle in 0 until count step stride) {
                        input.seek(84L + triangle.toLong() * 50L + 12L)
                        repeat(9) {
                            val value = readFloat()
                            if (!value.isFinite()) throw IOException("Coordonnée STL invalide.")
                            vertices.add(value)
                        }
                    }
                } else {
                    val bytes = ByteArray(minOf(length, 8L * 1024L * 1024L).toInt())
                    input.seek(0)
                    input.readFully(bytes)
                    val text = bytes.toString(Charsets.UTF_8)
                    val regex = Regex("^\\s*vertex\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)", RegexOption.IGNORE_CASE)
                    var vertexIndex = 0
                    val triangleStride = 3
                    for (line in text.lineSequence()) {
                        val match = regex.find(line) ?: continue
                        val keepTriangle = (vertexIndex / 3) % triangleStride == 0
                        vertexIndex++
                        if (!keepTriangle) continue
                        for (i in 1..3) vertices.add(match.groupValues[i].toFloat())
                        if (vertices.size >= 36_000) break
                    }
                }
            }
            if (vertices.size < 9 || vertices.size % 9 != 0) return null
            val points = vertices.toFloatArray()
            var minX = Float.POSITIVE_INFINITY; var minY = minX; var minZ = minX
            var maxX = Float.NEGATIVE_INFINITY; var maxY = maxX; var maxZ = maxX
            for (i in points.indices step 3) {
                minX = kotlin.math.min(minX, points[i]); maxX = kotlin.math.max(maxX, points[i])
                minY = kotlin.math.min(minY, points[i + 1]); maxY = kotlin.math.max(maxY, points[i + 1])
                minZ = kotlin.math.min(minZ, points[i + 2]); maxZ = kotlin.math.max(maxZ, points[i + 2])
            }
            val cx = (minX + maxX) * 0.5f; val cy = (minY + maxY) * 0.5f; val cz = (minZ + maxZ) * 0.5f
            data class Face(val xy: FloatArray, val depth: Float, val shade: Float)
            val faces = ArrayList<Face>(points.size / 9)
            var minU = Float.POSITIVE_INFINITY; var maxU = Float.NEGATIVE_INFINITY
            var minV = Float.POSITIVE_INFINITY; var maxV = Float.NEGATIVE_INFINITY
            for (i in points.indices step 9) {
                val projected = FloatArray(6)
                var depth = 0f
                for (v in 0..2) {
                    val x = points[i + v * 3] - cx
                    val y = points[i + v * 3 + 1] - cy
                    val z = points[i + v * 3 + 2] - cz
                    val u = (x - y) * 0.7071068f
                    val w = (x + y) * 0.4082483f - z * 0.8164966f
                    projected[v * 2] = u; projected[v * 2 + 1] = w
                    minU = kotlin.math.min(minU, u); maxU = kotlin.math.max(maxU, u)
                    minV = kotlin.math.min(minV, w); maxV = kotlin.math.max(maxV, w)
                    depth += x + y + z
                }
                val ax=points[i]; val ay=points[i+1]; val az=points[i+2]
                val bx=points[i+3]; val by=points[i+4]; val bz=points[i+5]
                val dx=points[i+6]; val dy=points[i+7]; val dz=points[i+8]
                val nx=(by-ay)*(dz-az)-(bz-az)*(dy-ay)
                val ny=(bz-az)*(dx-ax)-(bx-ax)*(dz-az)
                val nz=(bx-ax)*(dy-ay)-(by-ay)*(dx-ax)
                val norm=kotlin.math.sqrt(nx*nx+ny*ny+nz*nz).coerceAtLeast(1e-6f)
                val light=((nx*0.25f + ny*(-0.35f) + nz*0.9f)/norm).coerceIn(-1f,1f)
                faces.add(Face(projected, depth, (0.58f + 0.32f * light).coerceIn(0.25f,0.95f)))
            }
            val bitmap = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(android.graphics.Color.rgb(24, 31, 43))
            val spanU = (maxU - minU).coerceAtLeast(0.001f)
            val spanV = (maxV - minV).coerceAtLeast(0.001f)
            val scale = minOf(270f / spanU, 142f / spanV)
            val offsetX = 160f - (minU + maxU) * 0.5f * scale
            val offsetY = 90f + (minV + maxV) * 0.5f * scale
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.FILL
            }
            faces.sortedBy { it.depth }.forEach { face ->
                val path = android.graphics.Path()
                path.moveTo(offsetX + face.xy[0] * scale, offsetY - face.xy[1] * scale)
                path.lineTo(offsetX + face.xy[2] * scale, offsetY - face.xy[3] * scale)
                path.lineTo(offsetX + face.xy[4] * scale, offsetY - face.xy[5] * scale)
                path.close()
                val shade = (face.shade * 255).toInt().coerceIn(0,255)
                paint.color = android.graphics.Color.rgb((shade * 0.32f).toInt(), (shade * 0.72f).toInt(), shade)
                canvas.drawPath(path, paint)
            }
            try {
                cached.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            } catch (_: Exception) { /* La vignette reste utilisable même si le cache échoue. */ }
            bitmap
        } catch (_: Exception) { null }
    }

    private fun showLocalLibrary() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
            setBackgroundColor(Color.rgb(20, 24, 32))
        }
        val search = EditText(this).apply {
            hint = "Rechercher un nom de fichier…"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        val categoryFilter = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Tous les fichiers", "STL uniquement", "3MF uniquement", "G-code uniquement"))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(list) }
        panel.addView(search)
        panel.addView(categoryFilter)
        panel.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Bibliothèque locale")
            .setView(panel)
            .setNegativeButton("Fermer", null)
            .create()
        panel.addView(action("Importer STL, 3MF ou G-code", true) { dialog.dismiss(); importLibraryFile() })

        fun refreshList(query: String = "", category: String = "Tous les fichiers") {
            list.removeAllViews()
            val files = try {
                libraryDirectory().listFiles()?.filter { it.isFile && it.extension.lowercase() in listOf("stl", "3mf", "gcode", "gc") }
                    ?.sortedByDescending { it.lastModified() } ?: emptyList()
            } catch (e: Exception) {
                message("Bibliothèque inaccessible : ${e.message}")
                emptyList()
            }
            val filtered = files.filter { file ->
                val ext = file.extension.lowercase()
                val categoryMatches = when (category) {
                    "STL uniquement" -> ext == "stl"
                    "3MF uniquement" -> ext == "3mf"
                    "G-code uniquement" -> ext == "gcode" || ext == "gc"
                    else -> true
                }
                categoryMatches && file.name.contains(query.trim(), ignoreCase = true)
            }
            if (filtered.isEmpty()) {
                list.addView(label(if (files.isEmpty()) "Aucun fichier. Importe un STL, 3MF ou G-code." else "Aucun résultat.", 13f, Color.LTGRAY))
                return
            }
            filtered.forEach { file ->
                val ext = file.extension.uppercase()
                val category = when (ext) {
                    "STL" -> "Modèle STL"
                    "3MF" -> "Projet 3MF"
                    else -> "G-code"
                }
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(8, 10, 8, 10)
                }
                if (ext == "STL" || ext == "3MF") {
                    val image = android.widget.ImageView(this).apply {
                        adjustViewBounds = true
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        setBackgroundColor(Color.rgb(24, 31, 43))
                        contentDescription = "Aperçu de ${file.name}"
                    }
                    val thumbHeight = (120 * resources.displayMetrics.density).toInt()
                    item.addView(image, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, thumbHeight))
                    if (ext == "3MF") {
                        load3mfThumbnail(file)?.let { image.setImageBitmap(it) }
                    } else {
                        image.setImageDrawable(null)
                        image.tag = file.canonicalPath
                        thread {
                            val thumbnail = loadOrCreateStlThumbnail(file)
                            runOnUiThread {
                                if (image.tag == file.canonicalPath && thumbnail != null) image.setImageBitmap(thumbnail)
                            }
                        }
                    }
                } else {
                    val preview = label("▤  G-CODE", 18f, Color.CYAN, true)
                    preview.gravity = Gravity.CENTER
                    preview.setBackgroundColor(Color.rgb(24, 31, 43))
                    item.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (64 * resources.displayMetrics.density).toInt()))
                }
                item.addView(label(file.name, 14f, Color.WHITE, true))
                item.addView(label("$category · ${file.length() / 1024} Ko · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.lastModified()))}", 11f, Color.LTGRAY))
                val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                if (ext == "GCODE" || ext == "GC") {
                    controls.addView(action("Ajouter à la file", false) { addToPrintQueue(file) },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                }
                controls.addView(action(if (ext == "GCODE" || ext == "GC") "Analyser" else "Ouvrir / préparer", false) {
                    if (ext == "GCODE" || ext == "GC") {
                        val uri = android.net.Uri.fromFile(file)
                        android.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle(file.name)
                            .setItems(arrayOf("Analyser", "Visualiser couche par couche")) { _, choice ->
                                if (choice == 0) analyzeGcode(uri) else previewGcode(uri)
                            }
                            .setNegativeButton("Annuler", null)
                            .show()
                    } else {
                        recordModelHistory(file)
                        val uri = android.net.Uri.fromFile(file)
                        ModelPreviewDialog(this@MainActivity, uri) { scaledFile, options -> sliceModel(uri, scaledFile, options) }.show()
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                controls.addView(action("Supprimer", false) {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Supprimer ce fichier ?")
                        .setMessage(file.name)
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ ->
                            if (file.delete()) {
                                refreshList(search.text.toString(), categoryFilter.selectedItem?.toString() ?: "Tous les fichiers")
                                message("Fichier supprimé de la bibliothèque.")
                            } else message("Suppression impossible.")
                        }.show()
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                item.addView(controls)
                list.addView(item)
                val divider = View(this).apply {
                    setBackgroundColor(Color.rgb(65, 72, 84))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                }
                list.addView(divider)
            }
        }
        panel.addView(action("Assembler plusieurs STL", false) {
            val candidates = try {
                libraryDirectory().listFiles()?.filter { it.isFile && it.extension.equals("stl", true) }?.sortedBy { it.name } ?: emptyList()
            } catch (_: Exception) { emptyList() }
            if (candidates.size < 2) {
                message("Ajoute au moins deux fichiers STL dans la bibliothèque.")
            } else {
                val selected = BooleanArray(candidates.size)
                android.app.AlertDialog.Builder(this)
                    .setTitle("Choisir les modèles à assembler")
                    .setMultiChoiceItems(candidates.map { it.name }.toTypedArray(), selected) { _, which, checked -> selected[which] = checked }
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Assembler") { _, _ ->
                        val chosen = candidates.filterIndexed { index, _ -> selected[index] }
                        if (chosen.size < 2) {
                            message("Sélectionne au moins deux STL.")
                        } else {
                            message("Assemblage des modèles en cours…")
                            thread {
                                try {
                                    val assembled = assembleStlFiles(chosen)
                                    runOnUiThread {
                                        message("Assemblage créé : ${assembled.name}")
                                        refreshList(search.text.toString(), categoryFilter.selectedItem?.toString() ?: "Tous les fichiers")
                                    }
                                } catch (e: Exception) {
                                    runOnUiThread { message("Assemblage impossible : ${e.message}") }
                                }
                            }
                        }
                    }.show()
            }
        })
        categoryFilter.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                refreshList(search.text.toString(), categoryFilter.selectedItem?.toString() ?: "Tous les fichiers")
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) { refreshList(text?.toString().orEmpty(), categoryFilter.selectedItem?.toString() ?: "Tous les fichiers") }
            override fun afterTextChanged(editable: android.text.Editable?) {}
        })
        refreshList()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            (resources.displayMetrics.heightPixels * 0.82).toInt()
        )
    }

    private fun importIntoLibrary(uri: android.net.Uri) {
        thread {
            var partialDestination: File? = null
            try {
                val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else null
                } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "fichier"
                val extension = name.substringAfterLast('.', "").lowercase()
                if (extension !in listOf("stl", "3mf", "gcode", "gc")) {
                    throw IOException("Format refusé. Formats acceptés : STL, 3MF et G-code.")
                }
                val safeName = name.replace(Regex("""[^A-Za-z0-9._ -]"""), "_").take(110)
                val directory = libraryDirectory()
                val base = safeName.substringBeforeLast('.', safeName)
                val suffix = safeName.substringAfterLast('.', "")
                var destination = File(directory, safeName)
                partialDestination = destination
                var duplicateIndex = 1
                while (destination.exists()) {
                    val candidate = if (suffix.isBlank()) "$base ($duplicateIndex)" else "$base ($duplicateIndex).$suffix"
                    destination = File(directory, candidate)
                    partialDestination = destination
                    duplicateIndex++
                }
                val input = contentResolver.openInputStream(uri) ?: throw IOException("Fichier source illisible.")
                input.use { source ->
                    destination.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > 200L * 1024 * 1024) throw IOException("Fichier supérieur à 200 Mo.")
                            output.write(buffer, 0, count)
                        }
                    }
                }
                if (destination.length() == 0L) {
                    destination.delete()
                    throw IOException("Fichier vide.")
                }
                runOnUiThread {
                    message("Fichier ajouté à la bibliothèque : ${destination.name}")
                    showLocalLibrary()
                }
            } catch (e: Exception) {
                try { partialDestination?.delete() } catch (_: Exception) {}
                runOnUiThread { message("Import impossible : ${e.message}") }
            }
        }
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
    private fun createCameraTimelapse() {
        if (timelapseRunning) {
            message("Un timelapse est déjà en cours.")
            return
        }
        timelapseRunning = true
        message("Timelapse démarré : 12 captures sur 2 minutes.")
        thread {
            val frames = mutableListOf<android.graphics.Bitmap>()
            var output: File? = null
            try {
                val entity = cameraEntity()
                repeat(12) { index ->
                    val response = http.newCall(request("/api/camera_proxy/$entity")).execute()
                    val bytes = response.body?.bytes() ?: throw IOException("Image caméra vide.")
                    if (!response.isSuccessful) throw IOException("Home Assistant ${response.code} : caméra indisponible.")
                    if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) throw IOException("Image caméra vide ou trop volumineuse.")
                    val source = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: throw IOException("Image caméra illisible.")
                    val frame = android.graphics.Bitmap.createBitmap(320, 240, android.graphics.Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(frame)
                    canvas.drawColor(Color.BLACK)
                    val scale = minOf(320f / source.width, 240f / source.height)
                    val width = source.width * scale
                    val height = source.height * scale
                    val left = (320f - width) * 0.5f
                    val top = (240f - height) * 0.5f
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                    canvas.drawBitmap(source, null, android.graphics.RectF(left, top, left + width, top + height), paint)
                    source.recycle()
                    frames.add(frame)
                    runOnUiThread { message("Timelapse : capture ${index + 1}/12.") }
                    if (index < 11) Thread.sleep(10_000L)
                }
                val generated = File(cacheDir, "kobra_timelapse_${System.currentTimeMillis()}.gif")
                output = generated
                TimelapseGif.encode(frames, generated, 20)
                runOnUiThread {
                    pendingTimelapseFile = generated
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/gif"
                        putExtra(Intent.EXTRA_TITLE, "KobraX_timelapse_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())}.gif")
                    }
                    try {
                        startActivityForResult(intent, 48)
                    } catch (e: Exception) {
                        pendingTimelapseFile?.delete()
                        pendingTimelapseFile = null
                        message("Impossible d'ouvrir l'enregistrement : ${e.message}")
                    }
                }
            } catch (e: Exception) {
                output?.delete()
                runOnUiThread { message("Timelapse interrompu : ${e.message}") }
            } finally {
                frames.forEach { if (!it.isRecycled) it.recycle() }
                timelapseRunning = false
            }
        }
    }

    private fun analyzeCameraWithLocalAi() {
        if (!requirePrinterConnection()) return
        if (isOfflineMode()) { message("Mode hors ligne activé : analyse caméra indisponible."); return }
        val base = (prefs.getString("local_ai_url", "http://192.168.1.30:11434") ?: "").trim().trimEnd('/')
        val model = (prefs.getString("local_ai_model", "") ?: "").trim()
        if (!isAllowedLocalAiUrl(base)) {
            message("Adresse Ollama refusée : un serveur strictement local ou Tailscale est requis.")
            showLocalAiSettings()
            return
        }
        if (model.isBlank()) {
            message("Configure d'abord un modèle Ollama compatible vision.")
            showLocalAiSettings()
            return
        }
        message("Capture et analyse visuelle par l'IA locale…")
        thread {
            try {
                val entity = cameraEntity()
                val response = http.newCall(request("/api/camera_proxy/$entity")).execute()
                val bytes = response.body?.bytes() ?: throw IOException("Image caméra vide.")
                if (!response.isSuccessful) throw IOException("Home Assistant ${response.code} : image indisponible.")
                if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) throw IOException("Image vide ou trop volumineuse.")
                val source = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IOException("Image caméra illisible.")
                val ratio = minOf(1f, 768f / maxOf(source.width, source.height).toFloat())
                val resized = if (ratio < 1f) android.graphics.Bitmap.createScaledBitmap(
                    source, (source.width * ratio).toInt().coerceAtLeast(1),
                    (source.height * ratio).toInt().coerceAtLeast(1), true
                ) else source
                val jpeg = java.io.ByteArrayOutputStream().use { output ->
                    resized.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, output)
                    output.toByteArray()
                }
                if (resized !== source) resized.recycle()
                source.recycle()
                val encoded = android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)
                val prompt = "Analyse cette image d'une impression 3D FDM en cours. Recherche uniquement les signes visibles de spaghetti, décollement du plateau, décalage de couches, amas de matière, défaut d'extrusion ou autre échec manifeste. Réponds en français avec : état visuel (normal / anomalie probable / image insuffisante), indices visibles, niveau de confiance et action de vérification prudente. Ne déduis pas les températures ni les paramètres invisibles. Si l'image est ambiguë, dis-le. N'ordonne jamais d'arrêter ou de modifier automatiquement l'imprimante."
                val payload = JSONObject()
                    .put("model", model)
                    .put("prompt", prompt)
                    .put("images", org.json.JSONArray().put(encoded))
                    .put("stream", false)
                val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val aiRequest = Request.Builder().url("$base/api/generate").post(body)
                    .header("Accept", "application/json").build()
                val aiResponse = localAiHttp.newCall(aiRequest).execute()
                val raw = aiResponse.body?.string().orEmpty()
                if (!aiResponse.isSuccessful) throw IOException("Ollama HTTP ${aiResponse.code} : ${raw.take(500)}")
                val advice = JSONObject(raw).optString("response").trim()
                if (advice.isBlank()) throw IOException("Ollama n'a renvoyé aucun diagnostic. Vérifie que le modèle accepte les images.")
                runOnUiThread {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Diagnostic visuel · IA locale")
                        .setMessage(advice + "\n\nAnalyse expérimentale d'un seul cliché. Elle peut manquer un défaut ou produire un faux positif ; surveille physiquement l'impression. Aucune commande n'a été envoyée.")
                        .setPositiveButton("Fermer", null)
                        .show()
                    message("Analyse visuelle terminée.")
                }
            } catch (e: Exception) {
                runOnUiThread { message("Analyse visuelle indisponible : ${e.message}") }
            }
        }
    }

    private fun cameraEntity(): String =
        (prefs.getString("camera_entity", "camera.anycubic_kobra_x_camera") ?: "camera.anycubic_kobra_x_camera").trim()

    private fun configureCameraEntity() {
        val input = EditText(this).apply {
            hint = "camera.nom_entite"
            setSingleLine(true)
            setText(cameraEntity())
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Entité caméra Home Assistant")
            .setMessage("Indique l'identifiant exact de l'entité caméra de l'imprimante.")
            .setView(input)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                val entity = input.text.toString().trim()
                if (!entity.matches(Regex("^camera\\.[a-zA-Z0-9_]+$"))) {
                    message("Entité invalide. Format attendu : camera.nom_entite")
                } else {
                    prefs.edit().putString("camera_entity", entity).apply()
                    message("Caméra configurée : $entity")
                }
            }
            .show()
    }

    private fun cameraSnapshotImage() {
        if (!requirePrinterConnection()) return
        message("Capture de la caméra…")
        thread {
            try {
                val entity = cameraEntity()
                val response = http.newCall(request("/api/camera_proxy/$entity")).execute()
                val bytes = response.body?.bytes() ?: throw IOException("Image caméra vide.")
                if (!response.isSuccessful) throw IOException("Home Assistant ${response.code} : image indisponible.")
                if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) throw IOException("Image vide ou trop volumineuse.")
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: throw IOException("Format d’image caméra non reconnu.")
                val directory = getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES) ?: filesDir
                if (!directory.exists() && !directory.mkdirs()) throw IOException("Dossier de capture inaccessible.")
                val file = File(directory, "KobraX_" + System.currentTimeMillis() + ".jpg")
                file.writeBytes(bytes)
                runOnUiThread {
                    val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 12, 12, 12) }
                    val image = android.widget.ImageView(this).apply {
                        setImageBitmap(bitmap)
                        adjustViewBounds = true
                        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    }
                    panel.addView(image, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                    panel.addView(label("Capture enregistrée dans les fichiers de l’application : " + file.name, 12f, Color.LTGRAY))
                    android.app.AlertDialog.Builder(this).setTitle("Instantané Kobra X").setView(panel).setPositiveButton("Fermer", null).show()
                    message("Instantané enregistré.")
                }
            } catch (e: Exception) {
                runOnUiThread { message("Instantané impossible : ${e.message}") }
            }
        }
    }

    private fun cameraSnapshot() {
        message("Connexion au flux vidéo de la Kobra X…")

        thread {
            try {
                val entity = cameraEntity()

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
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true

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
                                    filter: ${if (prefs.getBoolean("camera_night_mode", false)) "brightness(0.78) contrast(1.12)" else "none"};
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


    private fun maybeCheckForUpdates() {
        // Reuse a successful "already up to date" check for 30 minutes.
        checkForUpdates(showUpToDate = false)
    }

    private fun updateCheckIsFresh(): Boolean {
        val checkedAt = prefs.getLong("updates_last_check", 0L)
        return UpdateCheckCache.isFresh(
            prefs.getString("updates_last_result", ""),
            prefs.getInt("updates_last_build", -1),
            BuildConfig.VERSION_CODE,
            checkedAt,
            System.currentTimeMillis(),
            updateCheckCacheMs
        )
    }

    private fun updateCheckButtonLabel(): String {
        return if (updateCheckGate.inProgress) {
            tr("Vérification en cours…")
        } else if (updateCheckIsFresh()) {
            tr("Mise à jour vérifiée") + " · v" + BuildConfig.VERSION_NAME
        } else {
            tr("Vérifier les mises à jour")
        }
    }

    private fun refreshUpdateCheckButton() {
        updateCheckButton?.text = updateCheckButtonLabel()
    }

    private fun scheduleUpdateCheckButtonReset() {
        val button = updateCheckButton ?: return
        if (updateCheckIsFresh()) {
            val checkedAt = prefs.getLong("updates_last_check", 0L)
            val remaining = (updateCheckCacheMs - (System.currentTimeMillis() - checkedAt)).coerceAtLeast(0L)
            button.postDelayed({ refreshUpdateCheckButton() }, remaining + 50L)
        } else {
            refreshUpdateCheckButton()
        }
    }

    private fun checkForUpdates(showUpToDate: Boolean) {
        if (prefs.getBoolean("offline_mode", false)) {
            if (showUpToDate) showUpdateStatus("Vérification des mises à jour", "Vérification impossible en mode hors ligne.")
            return
        }
        if (updateCheckGate.inProgress) {
            updateCheckGate.start(showUpToDate)
            if (showUpToDate) Toast.makeText(this, tr("Vérification en cours…"), Toast.LENGTH_SHORT).show()
            return
        }
        if (updateCheckIsFresh()) {
            refreshUpdateCheckButton()
            if (showUpToDate) {
                val checkedAt = prefs.getLong("updates_last_check", 0L)
                val minutesAgo = ((System.currentTimeMillis() - checkedAt) / 60_000L).coerceAtLeast(0L)
                val verifiedVersion = prefs.getString("updates_last_version", BuildConfig.VERSION_NAME) ?: BuildConfig.VERSION_NAME
                showUpdateStatus(
                    "Vérification récente",
                    "La recherche des mises à jour a déjà été effectuée il y a $minutesAgo min.\n\nLa dernière version disponible sur GitHub a été vérifiée : Any Control est à jour (version installée ${BuildConfig.VERSION_NAME}, dernière version GitHub $verifiedVersion).\n\nUne nouvelle vérification sera possible après 30 minutes."
                )
            }
            return
        }
        if (!updateCheckGate.start(showUpToDate)) return
        refreshUpdateCheckButton()
        if (showUpToDate) {
            Toast.makeText(this, tr("Vérification en cours…"), Toast.LENGTH_SHORT).show()
        }
        thread(name = "anyremote-update-check") {
            try {
                val request = Request.Builder()
                    .url("https://api.github.com/repos/mylan52/KobraXRemote/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "AnyRemote-Android")
                    .build()
                updateHttp.newCall(request).execute().use { response ->
                    if (response.code == 404) {
                        prefs.edit()
                            .putLong("updates_last_check", System.currentTimeMillis())
                            .putString("updates_last_result", "no_release")
                            .remove("updates_last_build")
                            .remove("updates_last_version")
                            .apply()
                        runOnUiThread {
                            val showResult = updateCheckGate.finish()
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            refreshUpdateCheckButton()
                            if (showResult) showUpdateStatus("Vérification des mises à jour", "Aucune version stable n’a encore été publiée sur GitHub.")
                        }
                        return@thread
                    }
                    if (!response.isSuccessful) throw IOException("GitHub HTTP ${response.code}")
                    val release = JSONObject(response.body?.string() ?: throw IOException("Réponse GitHub vide"))
                    val tag = release.optString("tag_name")
                    val remoteVersion = tag.removePrefix("v").removePrefix("V")
                    if (!remoteVersion.matches(Regex("^\\d+(\\.\\d+){1,3}([.-][A-Za-z0-9.-]+)?$"))) {
                        throw IOException("Tag de version invalide : $tag")
                    }
                    val checkedAt = System.currentTimeMillis()
                    val isUpToDate = compareVersions(remoteVersion, BuildConfig.VERSION_NAME) <= 0
                    prefs.edit()
                        .putLong("updates_last_check", checkedAt)
                        .putInt("updates_last_build", BuildConfig.VERSION_CODE)
                        .putString("updates_last_version", remoteVersion)
                        .putString("updates_last_result", if (isUpToDate) "up_to_date" else "update_available")
                        .apply()
                    runOnUiThread {
                        val showResult = updateCheckGate.finish()
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        refreshUpdateCheckButton()
                        if (isUpToDate) {
                            scheduleUpdateCheckButtonReset()
                            if (showResult) showUpdateStatus("Application à jour", "Any Control est à jour (version ${BuildConfig.VERSION_NAME}).\n\nVérification effectuée à l’instant. Ce résultat sera conservé pendant 30 minutes.")
                        } else {
                            showUpdateAvailable(release, remoteVersion)
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    val showResult = updateCheckGate.finish()
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    refreshUpdateCheckButton()
                    if (showResult) showUpdateStatus("Échec de la vérification", e.message ?: "Erreur réseau.")
                }
            }
        }
    }

    private fun showUpdateStatus(title: String, text: String) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            android.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun compareVersions(remote: String, local: String): Int {
        fun parts(value: String) = value.substringBefore('-').substringBefore('+')
            .split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val diff = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
            if (diff != 0) return diff
        }
        return 0
    }

    private fun showUpdateAvailable(release: JSONObject, version: String) {
        fun releaseText(key: String): String? {
            val value = release.optString(key, "").trim()
            return value.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }
        val title = releaseText("name") ?: "Any Control $version"
        val notes = releaseText("body") ?: "Aucune note de version fournie."
        android.app.AlertDialog.Builder(this)
            .setTitle("Mise à jour disponible")
            .setMessage("$title\nVersion installée : ${BuildConfig.VERSION_NAME}\nNouvelle version : $version\n\n$notes")
            .setNegativeButton("Plus tard", null)
            .setPositiveButton("Télécharger et installer") { _, _ -> downloadAndInstallUpdate(release) }
            .show()
    }

    private fun showUpdateDownloadProgress(status: String) {
        if (isFinishing || isDestroyed) return
        val density = resources.displayMetrics.density
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((22 * density).toInt(), (18 * density).toInt(), (22 * density).toInt(), (18 * density).toInt())
        }
        val spinner = ProgressBar(this).apply {
            isIndeterminate = true
        }
        content.addView(spinner, LinearLayout.LayoutParams(
            (36 * density).toInt(), (36 * density).toInt()
        ).apply { marginEnd = (18 * density).toInt() })
        updateProgressText = TextView(this).apply {
            text = status
            textSize = 14f
            setTextColor(paletteText())
        }
        content.addView(updateProgressText, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        updateProgressDialog = android.app.AlertDialog.Builder(this)
            .setTitle("Mise à jour en cours")
            .setView(content)
            .setCancelable(false)
            .create()
        updateProgressDialog?.show()
    }

    private fun updateDownloadStatus(status: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) updateProgressText?.text = status
        }
    }

    private fun closeUpdateDownloadProgress() {
        runOnUiThread {
            updateProgressDialog?.dismiss()
            updateProgressDialog = null
            updateProgressText = null
        }
    }

    private fun downloadAndInstallUpdate(release: JSONObject) {
        if (updateProgressDialog?.isShowing == true) return
        showUpdateDownloadProgress("Connexion à GitHub et récupération de la mise à jour…")
        thread(name = "anyremote-update-download") {
            try {
                val assets = release.optJSONArray("assets") ?: throw IOException("Aucun fichier de publication.")
                var apkUrl: String? = null
                var checksumUrl: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true) &&
                        (name.contains("AnyRemote", true) || name.contains("app-release", true))) {
                        apkUrl = asset.optString("browser_download_url")
                    }
                    if (name.endsWith(".sha256", ignoreCase = true)) {
                        checksumUrl = asset.optString("browser_download_url")
                    }
                }
                val selectedApkUrl = apkUrl ?: throw IOException("APK Any Control introuvable dans les fichiers de cette version.")
                val selectedChecksumUrl = checksumUrl ?: throw IOException("Fichier SHA-256 absent : téléchargement refusé par sécurité.")
                updateDownloadStatus("Téléchargement de l’application… Cela peut prendre quelques instants.")
                val apkRequest = Request.Builder().url(selectedApkUrl).header("User-Agent", "AnyRemote-Android").build()
                val apkBytes = updateHttp.newCall(apkRequest).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Téléchargement APK : HTTP ${response.code}")
                    val body = response.body ?: throw IOException("APK vide")
                    if (body.contentLength() > 200L * 1024L * 1024L) throw IOException("APK trop volumineux.")
                    body.bytes()
                }
                updateDownloadStatus("Téléchargement terminé. Vérification de l’intégrité (SHA-256)…")
                val checksumRequest = Request.Builder().url(selectedChecksumUrl).header("User-Agent", "AnyRemote-Android").build()
                val expectedHash = updateHttp.newCall(checksumRequest).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Téléchargement SHA-256 : HTTP ${response.code}")
                    (response.body?.string() ?: "").trim().split(Regex("\\s+")).firstOrNull().orEmpty().lowercase()
                }
                val actualHash = MessageDigest.getInstance("SHA-256")
                    .digest(apkBytes).joinToString("") { "%02x".format(it) }
                if (!expectedHash.matches(Regex("^[a-f0-9]{64}$")) || actualHash != expectedHash) {
                    throw IOException("Échec de vérification SHA-256. L’APK n’est pas installé.")
                }
                updateDownloadStatus("Mise à jour vérifiée. Préparation de l’installateur Android…")
                val updateDir = File(cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updateDir, "anyremote-update.apk")
                apkFile.writeBytes(apkBytes)
                runOnUiThread {
                    closeUpdateDownloadProgress()
                    message("APK téléchargé et vérifié. Ouverture de l’installation Android…")
                    installDownloadedUpdate(apkFile)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    closeUpdateDownloadProgress()
                    message("Mise à jour impossible : ${e.message ?: "erreur inconnue"}")
                    if (!isFinishing && !isDestroyed) {
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Échec du téléchargement")
                            .setMessage(e.message ?: "Une erreur inconnue est survenue.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
        }
    }

    private fun installDownloadedUpdate(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .setData(Uri.parse("package:$packageName"))
            startActivity(intent)
            message("Autorise Any Control à installer cette mise à jour, puis reviens dans l’application et relance le téléchargement.")
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
        } catch (e: Exception) {
            message("Impossible d’ouvrir l’installateur Android : ${e.message}")
        }
    }

    private fun message(text: String) {
        if (::feedback.isInitialized) {
            feedback.text = tr(text)
        }
    }


    private fun showEnhancementSettings() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 4) }
        fun section(text: String) {
            panel.addView(TextView(this).apply {
                this.text = text; textSize = 13f; setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(paletteAccent()); setPadding(0, 12, 0, 4)
            })
        }
        fun toggle(title: String, key: String, default: Boolean = false) {
            panel.addView(CheckBox(this).apply {
                text = title; setTextColor(paletteText()); isChecked = prefs.getBoolean(key, default)
                setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(key, checked).apply() }
            })
        }
        section("TABLEAU DE BORD")
        toggle("Mode compact (cartes et espacements réduits)", "dashboard_compact")
        panel.addView(TextView(this).apply { text = "Taille des widgets"; setTextColor(paletteText()); textSize = 14f })
        val sizes = listOf("Petit", "Normal", "Grand")
        val sizeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, sizes)
            setSelection(sizes.indexOf(prefs.getString("dashboard_widget_scale", "Normal")).coerceAtLeast(0))
        }
        panel.addView(sizeSpinner)
        section("APPARENCE")
        panel.addView(TextView(this).apply { text = "Couleur d'accentuation"; setTextColor(paletteText()); textSize = 14f })
        val colors = linkedMapOf("Bleu" to "#5BBEFF", "Violet" to "#A78BFA", "Vert" to "#42C98A", "Orange" to "#FF9F43", "Rose" to "#F472B6", "Cyan" to "#22D3EE")
        val colorSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, colors.keys.toList())
            setSelection(colors.values.indexOf(prefs.getString("ui_accent_color", "#5BBEFF")).coerceAtLeast(0))
        }
        panel.addView(colorSpinner)
        section("DÉMARRAGE")
        val pageNames = listOf("Accueil", "Impression", "Caméra", "Slicer", "Réglages")
        val pageSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, pageNames)
            setSelection(pageNames.indexOf(prefs.getString("startup_page", "Accueil")).coerceAtLeast(0))
        }
        panel.addView(pageSpinner)
        section("SURVEILLANCE AUTOMATIQUE")
        toggle("Alerter en cas de température anormale", "thermal_anomaly_enabled")
        toggle("Détecter les variations thermiques rapides", "thermal_stability_enabled")
        toggle("Capturer une photo au début et à la fin d'une impression", "camera_event_capture_enabled")
        toggle("Alerter si l'imprimante reste inactive", "idle_alert_enabled")
        toggle("Refroidir automatiquement buse et plateau à la fin d'une impression", "auto_cooldown_enabled")
        toggle("Mode nuit caméra (affichage assombri)", "camera_night_mode")
        panel.addView(TextView(this).apply { text = "Écart à la consigne avant alerte (°C)"; setTextColor(paletteText()); textSize = 13f })
        val threshold = SeekBar(this).apply { max = 30; progress = (prefs.getInt("thermal_anomaly_threshold", 15) - 5).coerceIn(0, 25) }
        panel.addView(threshold)
        panel.addView(TextView(this).apply { text = "Alerte d'inactivité après (minutes)"; setTextColor(paletteText()); textSize = 13f })
        val idleOptions = listOf("30", "60", "90", "120", "180", "240")
        val idleSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, idleOptions)
            setSelection(idleOptions.indexOf(prefs.getInt("idle_alert_minutes", 120).toString()).coerceAtLeast(0))
        }
        panel.addView(idleSpinner)
        android.app.AlertDialog.Builder(this).setTitle("Nouvelles options Any Control")
            .setView(ScrollView(this).apply { addView(panel) })
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                prefs.edit()
                    .putString("dashboard_widget_scale", sizes[sizeSpinner.selectedItemPosition])
                    .putString("ui_accent_color", colors.values.elementAt(colorSpinner.selectedItemPosition))
                    .putString("startup_page", pageNames[pageSpinner.selectedItemPosition])
                    .putInt("thermal_anomaly_threshold", threshold.progress + 5)
                    .putInt("idle_alert_minutes", idleOptions[idleSpinner.selectedItemPosition].toInt())
                    .apply()
                buildUi()
                message("Options enregistrées. Les réglages de surveillance s'appliquent au prochain cycle.")
            }.show()
    }

    private fun showFeatureSearch() {
        val entries = listOf(
            "Tableau de bord et widgets" to "Accueil",
            "Commandes d'impression" to "Impression",
            "Caméra, zoom et captures" to "Caméra",
            "Slicer et modèles 3D" to "Slicer",
            "Apparence et surveillance" to "Réglages",
            "Préchauffage intelligent" to "preheat",
            "Historique et statistiques" to "history",
            "Galerie des captures" to "gallery"
        )
        val input = EditText(this).apply { hint = "Rechercher une fonction…"; setSingleLine(true) }
        val list = ListView(this)
        val adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, entries.map { it.first })
        list.adapter = adapter
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8)
            addView(input); addView(list, LinearLayout.LayoutParams(-1, (300 * resources.displayMetrics.density).toInt()))
        }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Recherche Any Control")
            .setView(panel).setNegativeButton("Fermer", null).create()
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.clear()
                adapter.addAll(entries.filter { it.first.contains(s.toString(), true) }.map { it.first })
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        list.setOnItemClickListener { _, _, position, _ ->
            val selected = adapter.getItem(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            when (entries.firstOrNull { it.first == selected }?.second) {
                "preheat" -> showSmartPreheat()
                "history" -> showPrinterHistory()
                "gallery" -> showCameraGallery()
                else -> {
                    val destination = entries.firstOrNull { it.first == selected }?.second ?: "Accueil"
                    val previousStartPage = prefs.getString("startup_page", "Accueil")
                    prefs.edit().putString("startup_page", destination).apply()
                    buildUi()
                    prefs.edit().putString("startup_page", previousStartPage).apply()
                }
            }
        }
        dialog.show()
    }

    private fun showSmartPreheat() {
        if (!requirePrinterConnection()) return
        val presets = arrayOf(
            "PLA · buse 200 °C / plateau 60 °C", "PLA+ · buse 210 °C / plateau 60 °C",
            "PETG · buse 240 °C / plateau 80 °C", "ABS · buse 250 °C / plateau 100 °C",
            "TPU · buse 220 °C / plateau 50 °C"
        )
        val nozzle = intArrayOf(200, 210, 240, 250, 220)
        val bed = intArrayOf(60, 60, 80, 100, 50)
        android.app.AlertDialog.Builder(this).setTitle("Préchauffage selon le filament")
            .setMessage("Choisis une matière. Vérifie les recommandations du fabricant de ta bobine.")
            .setItems(presets) { _, which ->
                android.app.AlertDialog.Builder(this).setTitle("Confirmer le préchauffage")
                    .setMessage("Régler la buse à ${nozzle[which]} °C et le plateau à ${bed[which]} °C ?")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Préchauffer") { _, _ ->
                        requestSensitiveCommandAccess {
                            dispatchService("number", "set_value", JSONObject().put("entity_id", "number.anycubic_kobra_x_nozzle_target_temperature").put("value", nozzle[which]))
                            dispatchService("number", "set_value", JSONObject().put("entity_id", "number.anycubic_kobra_x_bed_target_temperature").put("value", bed[which]))
                        }
                    }.show()
            }.show()
    }

    private fun paletteText(): Int = if (darkTheme) Color.rgb(239, 244, 252) else Color.rgb(25, 34, 48)
    private fun paletteMuted(): Int = if (darkTheme) Color.rgb(155, 169, 190) else Color.rgb(100, 113, 132)
    private fun paletteAccent(): Int {
        val configured = prefs.getString("ui_accent_color", "")?.trim().orEmpty()
        if (configured.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
            return try { Color.parseColor(configured) } catch (_: Exception) { if (darkTheme) Color.rgb(91, 190, 255) else Color.rgb(0, 112, 184) }
        }
        return if (darkTheme) Color.rgb(91, 190, 255) else Color.rgb(0, 112, 184)
    }
    private fun paletteSurface(): Int = if (darkTheme) Color.rgb(23, 32, 47) else Color.rgb(255, 255, 255)
    private fun paletteRaised(): Int = if (darkTheme) Color.rgb(31, 43, 61) else Color.rgb(232, 238, 246)

    private fun showDashboardCustomization(container: LinearLayout) {
        val sectionNames = linkedMapOf(
            "printers" to "Mes imprimantes et bibliothèque",
            "status" to "État et progression",
            "tools" to "Outils de l’imprimante",
            "alerts" to "Surveillance et alertes",
            "lan" to "Surveillance LAN directe",
            "profile" to "Profil de l’imprimante"
        )
        val keys = (0 until container.childCount)
            .mapNotNull { container.getChildAt(it).tag as? String }
        val labels = keys.map { sectionNames[it] ?: it }.toTypedArray()
        val hidden = prefs.getStringSet("dashboard_hidden_sections", emptySet())?.toMutableSet() ?: mutableSetOf()
        val checked = BooleanArray(keys.size) { keys[it] !in hidden }

        android.app.AlertDialog.Builder(this)
            .setTitle("Personnaliser le tableau de bord")
            .setMessage("Coche les sections à afficher. Pour changer leur ordre, maintiens leur en-tête puis fais-les glisser.")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNeutralButton("Tout afficher") { _, _ ->
                prefs.edit().putStringSet("dashboard_hidden_sections", emptySet()).apply()
                for (i in 0 until container.childCount) container.getChildAt(i).visibility = View.VISIBLE
            }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                val updatedHidden = keys.filterIndexed { index, _ -> !checked[index] }.toSet()
                prefs.edit().putStringSet("dashboard_hidden_sections", updatedHidden).apply()
                for (i in 0 until container.childCount) {
                    val section = container.getChildAt(i)
                    section.visibility = if ((section.tag as? String) in updatedHidden) View.GONE else View.VISIBLE
                }
                message("Personnalisation du tableau de bord enregistrée.")
            }
            .show()
    }

    private fun dashboardCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundedBackground(paletteSurface(), 20f, if (darkTheme) Color.rgb(39, 54, 75) else Color.rgb(222, 230, 240))
        val compact = prefs.getBoolean("dashboard_compact", false)
        val density = resources.displayMetrics.density
        val widgetScale = prefs.getString("dashboard_widget_scale", "Normal") ?: "Normal"
        val insetDp = when (widgetScale) { "Petit" -> 5; "Grand" -> 11; else -> 8 }
        val inset = ((if (compact) (insetDp - 2).coerceAtLeast(3) else insetDp) * density).toInt()
        setPadding(inset, inset, inset, inset)
        minimumHeight = if (widgetScale == "Grand") (if (compact) 64f else 80f).let { (it * density).toInt() } else 0
        elevation = 2f * density
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            val margin = (if (compact) 2f else when (widgetScale) { "Petit" -> 3f; "Grand" -> 6f; else -> 4f }) * density
            setMargins(0, margin.toInt(), 0, (margin * 2).toInt())
        }
    }

    private fun roundedBackground(color: Int, radiusDp: Float = 14f, strokeColor: Int? = null) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * resources.displayMetrics.density
        if (strokeColor != null) setStroke((1 * resources.displayMetrics.density).toInt().coerceAtLeast(1), strokeColor)
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = tr(text)
        textSize = size
        val section = text == text.uppercase() && text.length in 4..48 && text.any { it.isLetter() } && text.none { it.isLowerCase() }
        setTextColor(if (section) paletteAccent() else when (color) { Color.WHITE -> paletteText(); Color.LTGRAY -> paletteMuted(); Color.CYAN -> paletteAccent(); else -> color })
        if (bold || section) setTypeface(null, android.graphics.Typeface.BOLD)
        if (section) { letterSpacing = 0.09f; setPadding(2, 20, 0, 8) } else setPadding(0, 6, 0, 6)
        if (!section && size <= 12f) alpha = 0.92f
    }

    private fun edit(value: String, hintText: String) = EditText(this).apply {
        setText(value); hint = tr(hintText); textSize = 14f
        setTextColor(paletteText()); setHintTextColor(paletteMuted()); setSingleLine(true)
        setPadding(16, 10, 16, 10)
        minHeight = if (tabletMode) (56 * resources.displayMetrics.density).toInt() else (48 * resources.displayMetrics.density).toInt()
        background = roundedBackground(paletteSurface(), 12f, if (darkTheme) Color.rgb(51, 68, 91) else Color.rgb(211, 221, 234))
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


    private fun registerPrinterDependent(view: View): View {
        view.tag = "printer-dependent"
        printerDependentViews.add(view)
        view.isEnabled = printerIsConnected
        view.alpha = if (printerIsConnected) 1f else 0.42f
        return view
    }

    private fun printerAction(text: String, primary: Boolean, click: () -> Unit): Button {
        return registerPrinterDependent(action(text, primary) {
            if (!requirePrinterConnection()) return@action
            click()
        }) as Button
    }

    private fun updatePrinterConnection(connected: Boolean) {
        printerIsConnected = connected && !isOfflineMode()
        verifiedRefreshConnection = if (printerIsConnected) currentRefreshConnection() else null
        val update = {
            printerDependentViews.forEach { view ->
                view.isEnabled = printerIsConnected
                view.alpha = if (printerIsConnected) 1f else 0.42f
            }
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) update()
        else runOnUiThread { update() }
    }

    private fun requirePrinterConnection(): Boolean {
        if (printerIsConnected && !isOfflineMode() && verifiedRefreshConnection == currentRefreshConnection()) return true
        message("Imprimante déconnectée ou non vérifiée. Connecte-la puis appuie sur « Tester / actualiser ».")
        return false
    }

    /** Subtle entrance motion used for page, dashboard and printer-card transitions. */
    private fun animateEntrance(view: View, delayMs: Long = 0L, distanceDp: Float = 14f, durationMs: Long = 220L) {
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = distanceDp * resources.displayMetrics.density
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delayMs)
            .setDuration(durationMs)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
    }

    private fun animateButtonPress(view: View) {
        view.animate().cancel()
        view.scaleX = 1f
        view.scaleY = 1f
        view.animate()
            .scaleX(0.96f)
            .scaleY(0.96f)
            .setDuration(75)
            .withEndAction {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(130)
                    .start()
            }
            .start()
    }

    private fun action(text: String, primary: Boolean, click: () -> Unit) = Button(this).apply {
        var clickCooldown = false
        this.text = tr(text); isAllCaps = false
        textSize = if (tabletMode) 14f else 13f; letterSpacing = 0.01f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        minHeight = if (tabletMode) (54 * resources.displayMetrics.density).toInt() else (48 * resources.displayMetrics.density).toInt()
        minWidth = if (tabletMode) (112 * resources.displayMetrics.density).toInt() else 0
        setPadding(14, 8, 14, 8)
        setTextColor(if (primary) Color.WHITE else paletteText())
        background = roundedBackground(if (primary) paletteAccent() else paletteRaised(), 13f, if (primary) null else if (darkTheme) Color.rgb(48, 65, 87) else Color.rgb(220, 228, 238))
        stateListAnimator = null; elevation = 0f
        setOnClickListener {
            if (clickCooldown) return@setOnClickListener
            clickCooldown = true
            isEnabled = false
            animateButtonPress(this)
            try {
                click()
            } finally {
                postDelayed({
                    clickCooldown = false
                    isEnabled = if (tag == "printer-dependent") printerIsConnected else true
                }, 1200L)
            }
        }
        val params = layoutParams ?: LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        if (params is LinearLayout.LayoutParams) { params.setMargins(3, 5, 3, 5); layoutParams = params }
    }
}
