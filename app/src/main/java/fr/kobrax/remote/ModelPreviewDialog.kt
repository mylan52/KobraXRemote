package fr.kobrax.remote

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.provider.OpenableColumns
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToLong

/**
 * Aperçu local STL/3MF : aucune donnée du modèle n'est envoyée au Pi avant
 * que l'utilisateur appuie explicitement sur « Trancher ce modèle ».
 */
class ModelPreviewDialog(
    private val activity: Activity,
    private val uri: Uri,
    private val onSlice: (File?) -> Unit
) {
    private var dialog: Dialog? = null
    private lateinit var preview: ModelPreviewView
    private lateinit var info: TextView
    private lateinit var dimensionOverlay: TextView
    private lateinit var loading: ProgressBar
    private lateinit var fileName: String
    private var originalModel: PreviewMesh? = null
    private var scaleX = 1f
    private var scaleY = 1f
    private var scaleZ = 1f
    private var rotationX = 0f
    private var rotationY = 0f
    private var rotationZ = 0f
    private var offsetX = 0f
    private var offsetY = 0f
    private var offsetZ = 0f
    private var mirrorX = false
    private var mirrorY = false
    private var mirrorZ = false
    private var duplicateCount = 1
    private var cutEnabled = false
    private var cutCustomPlane = false
    private var cutNormalX = 0f
    private var cutNormalY = 0f
    private var cutNormalZ = 1f
    private var cutPlaneOffset = 0f
    private var cutHeight = 0f
    private var cutAxis = 2
    private var keepAboveCut = false
    private var textOperation: String? = null
    private var textContent = ""
    private var textDepth = 0.6f
    private val supportPaintStates = LinkedHashMap<Int, Int>()
    private lateinit var supportBrushRadiusInput: EditText
    @Volatile private var supportPaintBusy = false
    private data class InsertHole(val x: Float, val y: Float, val diameter: Float, val depth: Float)
    private val insertHoles = ArrayList<InsertHole>()
    private lateinit var holeStatus: TextView
    private var lastPreparedMesh: PreviewMesh? = null
    private var lastTransformFingerprint = ""
    private lateinit var cutAxisSpinner: android.widget.Spinner
    private lateinit var cutHeightInput: EditText
    private lateinit var cutKeepAbove: CheckBox
    private var alignLargestFace = false
    private var orientationAnalysisSummary = ""
    private var selectedFaceNormal: FloatArray? = null
    private lateinit var duplicateInput: EditText
    private lateinit var positionXInput: EditText
    private lateinit var positionYInput: EditText
    private lateinit var positionZInput: EditText
    private lateinit var layFlat: CheckBox
    private lateinit var percentInput: EditText
    private lateinit var xInput: EditText
    private lateinit var yInput: EditText
    private lateinit var zInput: EditText
    private lateinit var lockProportions: CheckBox
    private var modelReady = false
    private var lastEditedField = "percent"
    private lateinit var measureStatus: TextView
    private val measuredPoints = ArrayList<FloatArray>()
    // Les dimensions affichées sont celles de la géométrie effectivement exportée vers le slicer.

    fun show() {
        fileName = activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Modèle 3D"

        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 12)
            setBackgroundColor(Color.rgb(20, 25, 34))
        }
        val title = TextView(activity).apply {
            text = "APERÇU DU MODÈLE"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 4)
        }
        panel.addView(title)
        panel.addView(TextView(activity).apply {
            text = fileName
            textSize = 12f
            setTextColor(Color.LTGRAY)
        })

        val stage = FrameLayout(activity).apply {
            setBackgroundColor(Color.rgb(12, 16, 23))
        }
        preview = ModelPreviewView(activity)
        stage.addView(preview, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        loading = ProgressBar(activity)
        stage.addView(loading, FrameLayout.LayoutParams(
            48, 48, Gravity.CENTER
        ))
        dimensionOverlay = TextView(activity).apply {
            text = "X — mm   Y — mm   Z — mm"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        stage.addView(dimensionOverlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START
        ).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
        // Hauteur explicite : le poids pouvait être réduit à quelques pixels
        // lorsque les commandes dépassaient la hauteur disponible de la fenêtre.
        panel.addView(stage, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(190)
        ).apply { topMargin = 12; bottomMargin = 8 })

        info = TextView(activity).apply {
            text = "Lecture du fichier…"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(0, 4, 0, 8)
        }
        panel.addView(info)
        panel.addView(CheckBox(activity).apply {
            text = "Afficher le modèle en transparence"
            isChecked = false
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
            setOnCheckedChangeListener { _, checked -> preview.setTransparent(checked) }
        })
        panel.addView(CheckBox(activity).apply {
            text = "Afficher les axes XYZ"
            isChecked = true
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
            setOnCheckedChangeListener { _, checked -> preview.setAxesVisible(checked) }
        })
        panel.addView(TextView(activity).apply {
            text = "MESURE ENTRE DEUX POINTS"
            textSize = 13f
            setTextColor(Color.CYAN)
            setPadding(0, 8, 0, 2)
        })
        val measureRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val measureButton = Button(activity).apply {
            text = "Activer la mesure"
            isAllCaps = false
            setOnClickListener {
                val enabled = !preview.isMeasureMode()
                measuredPoints.clear()
                preview.setMeasureMode(enabled) { point ->
                    activity.runOnUiThread {
                        if (measuredPoints.size >= 2) measuredPoints.clear()
                        measuredPoints.add(point)
                        if (measuredPoints.size == 1) {
                            measureStatus.text = String.format(java.util.Locale.FRANCE,
                                "Point 1 : X %.2f · Y %.2f · Z %.2f mm. Sélectionne le second point.",
                                point[0], point[1], point[2])
                        } else {
                            val a = measuredPoints[0]
                            val b = measuredPoints[1]
                            val dx = b[0] - a[0]
                            val dy = b[1] - a[1]
                            val dz = b[2] - a[2]
                            val distance = sqrt(dx * dx + dy * dy + dz * dz)
                            measureStatus.text = String.format(java.util.Locale.FRANCE,
                                "Distance : %.2f mm  (ΔX %.2f · ΔY %.2f · ΔZ %.2f mm)",
                                distance, dx, dy, dz)
                        }
                    }
                }
                text = if (enabled) "Désactiver la mesure" else "Activer la mesure"
                measureStatus.text = if (enabled)
                    "Touchez deux points du modèle. Accrochage au sommet de maillage le plus proche."
                else "Mesure désactivée."
            }
        }
        measureRow.addView(measureButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        measureRow.addView(Button(activity).apply {
            text = "Effacer"
            isAllCaps = false
            setOnClickListener { measuredPoints.clear(); measureStatus.text = "Mesure effacée." }
        })
        panel.addView(measureRow)
        measureStatus = TextView(activity).apply {
            text = "Active la mesure puis touche deux points du modèle."
            textSize = 12f
            setTextColor(Color.WHITE)
        }
        panel.addView(measureStatus)

        panel.addView(TextView(activity).apply {
            text = "REDIMENSIONNEMENT"
            textSize = 13f
            setTextColor(Color.CYAN)
            setPadding(0, 4, 0, 2)
        })
        lockProportions = CheckBox(activity).apply {
            text = "Conserver les proportions"
            isChecked = true
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
        }
        panel.addView(lockProportions)
        val percentRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        percentRow.addView(TextView(activity).apply {
            text = "Échelle (%)"
            setTextColor(Color.WHITE)
            textSize = 12f
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        percentInput = scaleInput("100").apply {
            setOnFocusChangeListener { _, hasFocus -> if (hasFocus) lastEditedField = "percent" }
        }
        percentRow.addView(percentInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(percentRow)
        val dimensionsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addDimension(label: String, input: EditText) {
            val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            column.addView(TextView(activity).apply {
                text = "$label (mm)"
                textSize = 11f
                setTextColor(Color.LTGRAY)
            })
            column.addView(input)
            dimensionsRow.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 5
            })
        }
        xInput = scaleInput("").apply { setOnFocusChangeListener { _, hasFocus -> if (hasFocus) lastEditedField = "x" } }
        yInput = scaleInput("").apply { setOnFocusChangeListener { _, hasFocus -> if (hasFocus) lastEditedField = "y" } }
        zInput = scaleInput("").apply { setOnFocusChangeListener { _, hasFocus -> if (hasFocus) lastEditedField = "z" } }
        addDimension("X", xInput)
        addDimension("Y", yInput)
        addDimension("Z", zInput)
        panel.addView(dimensionsRow)
        val scaleActions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        scaleActions.addView(Button(activity).apply {
            text = "Appliquer"
            isAllCaps = false
            setOnClickListener { applyScaleFromFocusedField() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        scaleActions.addView(Button(activity).apply {
            text = "Dimensions d'origine"
            isAllCaps = false
            setOnClickListener { resetScale() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(scaleActions)

        panel.addView(TextView(activity).apply {
            text = "POSITION DU MODÈLE (mm)"
            textSize = 13f
            setTextColor(Color.CYAN)
            setPadding(0, 8, 0, 2)
        })
        val positionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun addPosition(label: String, input: EditText) {
            val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            column.addView(TextView(activity).apply { text = label; textSize = 11f; setTextColor(Color.LTGRAY) })
            column.addView(input)
            positionRow.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 5 })
        }
        positionXInput = positionInput("0")
        positionYInput = positionInput("0")
        positionZInput = positionInput("0")
        addPosition("Décalage X", positionXInput)
        addPosition("Décalage Y", positionYInput)
        addPosition("Décalage Z", positionZInput)
        panel.addView(positionRow)
        panel.addView(Button(activity).apply {
            text = "Appliquer le déplacement"
            isAllCaps = false
            setOnClickListener { applyPosition() }
        })
        panel.addView(TextView(activity).apply { text = "SYMETRIE"; textSize = 13f; setTextColor(Color.CYAN); setPadding(0, 8, 0, 2) })
        val mirrorRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun mirrorCheck(label: String, axis: Int): CheckBox = CheckBox(activity).apply {
            text = label; setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
            setOnCheckedChangeListener { _, checked ->
                when (axis) { 0 -> mirrorX = checked; 1 -> mirrorY = checked; else -> mirrorZ = checked }
                updateTransformedPreview()
            }
        }
        mirrorRow.addView(mirrorCheck("Miroir X", 0), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        mirrorRow.addView(mirrorCheck("Miroir Y", 1), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        mirrorRow.addView(mirrorCheck("Miroir Z", 2), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(mirrorRow)

        panel.addView(TextView(activity).apply {
            text = "ALIGNEMENT RAPIDE DES FACES"
            textSize = 13f; setTextColor(Color.CYAN); setPadding(0, 8, 0, 2)
        })
        val alignRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun alignButton(label: String, rx: Int, ry: Int, rz: Int) {
            alignRow.addView(Button(activity).apply {
                text = label; isAllCaps = false
                setOnClickListener { alignLargestFace = false; selectedFaceNormal = null; rotationX = rx.toFloat(); rotationY = ry.toFloat(); rotationZ = rz.toFloat(); updateTransformedPreview() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        alignButton("Dessus", 0, 0, 0)
        alignButton("Dessous", 180, 0, 0)
        alignButton("Gauche", 0, 90, 0)
        alignButton("Droite", 0, 270, 0)
        panel.addView(alignRow)
        val alignRow2 = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun alignButton2(label: String, rx: Int, ry: Int, rz: Int) {
            alignRow2.addView(Button(activity).apply {
                text = label; isAllCaps = false
                setOnClickListener { rotationX = rx.toFloat(); rotationY = ry.toFloat(); rotationZ = rz.toFloat(); updateTransformedPreview() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        alignButton2("Avant", 90, 0, 0)
        alignButton2("Arrière", 270, 0, 0)
        panel.addView(alignRow2)
        panel.addView(Button(activity).apply {
            text = "Analyser et optimiser l’orientation"
            isAllCaps = false
            setOnClickListener {
                alignLargestFace = true
                selectedFaceNormal = null
                preview.setFaceSelectionMode(false) {}
                updateTransformedPreview()
                info.text = "Analyse géométrique terminée : surfaces, contact plateau, surplombs et encombrement évalués."
            }
        })
        panel.addView(Button(activity).apply {
            text = "Réorienter automatiquement le modèle"
            isAllCaps = false
            setOnClickListener {
                rotationX = 0f; rotationY = 0f; rotationZ = 0f
                selectedFaceNormal = null
                alignLargestFace = true
                preview.setFaceSelectionMode(false) {}
                layFlat.isChecked = true
                panel.findViewWithTag<TextView>("rotation_X")?.text = "Rotation X : 0°"
                panel.findViewWithTag<TextView>("rotation_Y")?.text = "Rotation Y : 0°"
                panel.findViewWithTag<TextView>("rotation_Z")?.text = "Rotation Z : 0°"
                updateTransformedPreview()
                info.text = "Orientation recalculée par analyse géométrique complète. Vérifie le résultat et les supports avant tranchage."
            }
        })
        panel.addView(TextView(activity).apply {
            text = "Analyse multi-critères du maillage complet : regroupement des normales, surface au contact, surplombs et encombrement. Le résultat reste une estimation géométrique, à valider dans le slicer."
            textSize = 11f; setTextColor(Color.LTGRAY)
        })

        val faceStatus = TextView(activity).apply {
            text = "Tu peux sélectionner une face précise dans l’aperçu."
            textSize = 11f; setTextColor(Color.LTGRAY)
        }
        panel.addView(faceStatus)
        panel.addView(Button(activity).apply {
            text = "Sélectionner une face précise"
            isAllCaps = false
            setOnClickListener {
                val enabled = !preview.isFaceSelectionMode()
                if (enabled) {
                    preview.setMeasureMode(false) {}
                    measureStatus.text = "Mesure désactivée pendant la sélection de face."
                }
                preview.setFaceSelectionMode(enabled) { normal ->
                    activity.runOnUiThread {
                        selectedFaceNormal = normal
                        alignLargestFace = false
                        updateTransformedPreview()
                        faceStatus.text = String.format(java.util.Locale.FRANCE, "Face sélectionnée · normale (%.2f, %.2f, %.2f) · posée sur le plateau.", normal[0], normal[1], normal[2])
                    }
                }
                text = if (enabled) "Terminer la sélection de face" else "Sélectionner une face précise"
                if (enabled) faceStatus.text = "Touche le centre de la face à poser sur le plateau."
            }
        })

        panel.addView(TextView(activity).apply {
            text = "TEXTE EN RELIEF / GRAVURE"
            textSize = 14f
            setTextColor(Color.CYAN)
            setPadding(0, 10, 0, 3)
        })
        val modelTextInput = EditText(activity).apply {
            hint = "Texte court à ajouter (24 caractères maximum)"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        panel.addView(modelTextInput)
        val modelTextDepth = positionInput("Profondeur / hauteur en mm (0,2 à 2,0)")
        modelTextDepth.setText("0.6")
        panel.addView(modelTextDepth)
        panel.addView(TextView(activity).apply {
            text = "Le texte est placé sur la face supérieure plane. L'engravure est limitée aux triangles coplanaires du dessus ; inspecte le maillage avant tranchage."
            textSize = 11f
            setTextColor(Color.LTGRAY)
        })
        val textRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        textRow.addView(Button(activity).apply {
            text = "Ajouter en relief"
            isAllCaps = false
            setOnClickListener { applyTextOperation("emboss", modelTextInput.text.toString(), modelTextDepth.text.toString()) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        textRow.addView(Button(activity).apply {
            text = "Graver"
            isAllCaps = false
            setOnClickListener { applyTextOperation("engrave", modelTextInput.text.toString(), modelTextDepth.text.toString()) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(textRow)
        panel.addView(Button(activity).apply {
            text = "Retirer le texte"
            isAllCaps = false
            setOnClickListener {
                textOperation = null
                textContent = ""
                updateTransformedPreview()
                info.text = info.text.toString() + "\nTexte retiré."
            }
        })

        panel.addView(TextView(activity).apply {
            text = "TROUS VERTICAUX POUR INSERTS"
            textSize = 14f
            setTextColor(Color.CYAN)
            setPadding(0, 10, 0, 3)
        })
        panel.addView(TextView(activity).apply {
            text = "Ajoute jusqu'à 12 perçages cylindriques depuis la face supérieure. Les soustractions sont exportées dans un projet 3MF OrcaSlicer ; les trous ne sont pas encore découpés dans l'aperçu du téléphone. Vérifie le résultat dans le slicer. Les coordonnées X/Y sont celles du modèle préparé affiché."
            textSize = 11f
            setTextColor(Color.LTGRAY)
        })
        val holePositionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val holeXInput = positionInput("Centre X mm")
        val holeYInput = positionInput("Centre Y mm")
        holePositionRow.addView(holeXInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        holePositionRow.addView(holeYInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(holePositionRow)
        val holeSizeRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val holeDiameterInput = positionInput("Diamètre mm")
        holeDiameterInput.setText("5.0")
        val holeDepthInput = positionInput("Profondeur mm")
        holeDepthInput.setText("8.0")
        holeSizeRow.addView(holeDiameterInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        holeSizeRow.addView(holeDepthInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(holeSizeRow)
        holeStatus = TextView(activity).apply {
            text = "Aucun trou d'insert."
            textSize = 11f
            setTextColor(Color.LTGRAY)
        }
        panel.addView(holeStatus)
        val holeActionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        holeActionRow.addView(Button(activity).apply {
            text = "Ajouter le trou"
            isAllCaps = false
            setOnClickListener {
                addInsertHole(
                    holeXInput.text.toString(), holeYInput.text.toString(),
                    holeDiameterInput.text.toString(), holeDepthInput.text.toString()
                )
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        holeActionRow.addView(Button(activity).apply {
            text = "Tout effacer"
            isAllCaps = false
            setOnClickListener {
                insertHoles.clear()
                updateHoleStatus()
                info.text = "Tous les trous d'insert ont été retirés."
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(holeActionRow)
        panel.addView(TextView(activity).apply {
            text = "Le pion est une pièce séparée. Prévois le même perçage sur les deux morceaux, avec leurs faces de jonction orientées vers le haut."
            textSize = 11f
            setTextColor(Color.LTGRAY)
        })
        panel.addView(Button(activity).apply {
            text = "Créer le pion de centrage correspondant"
            isAllCaps = false
            setOnClickListener { generateDowelForLastHole() }
        })

        panel.addView(TextView(activity).apply {
            text = "SUPPORTS PEINTS / ZONES À ÉVITER"
            textSize = 14f
            setTextColor(Color.CYAN)
            setPadding(0, 10, 0, 3)
        })
        panel.addView(TextView(activity).apply {
            text = "Active les supports automatiques dans les réglages slicer. Touche les triangles du modèle pour forcer ou bloquer localement les supports. Les marques sont exportées dans un projet 3MF."
            textSize = 11f
            setTextColor(Color.LTGRAY)
        })
        supportBrushRadiusInput = positionInput("Rayon du pinceau de supports (0,5 à 30 mm)")
        supportBrushRadiusInput.setText("3.0")
        panel.addView(supportBrushRadiusInput)
        val supportPaintRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        supportPaintRow.addView(Button(activity).apply {
            text = "Forcer"
            isAllCaps = false
            setOnClickListener { startSupportPainting(1) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        supportPaintRow.addView(Button(activity).apply {
            text = "Bloquer"
            isAllCaps = false
            setOnClickListener { startSupportPainting(2) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(supportPaintRow)
        val supportActionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        supportActionRow.addView(Button(activity).apply {
            text = "Terminer"
            isAllCaps = false
            setOnClickListener {
                preview.setSupportPaintMode(false, null)
                info.text = "Peinture des supports terminée · ${supportPaintStates.size} triangles marqués."
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        supportActionRow.addView(Button(activity).apply {
            text = "Effacer"
            isAllCaps = false
            setOnClickListener {
                supportPaintStates.clear()
                preview.setPaintedSupportTriangles(emptyMap())
                preview.setSupportPaintMode(false, null)
                info.text = "Toutes les marques de supports ont été effacées."
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(supportActionRow)

        panel.addView(TextView(activity).apply { text = "DÉCOUPE PLANAIRE (AXES OU NORMALE LIBRE)"; textSize = 14f; setTextColor(Color.CYAN) })
        panel.addView(TextView(activity).apply { text = "Coupe le maillage selon X/Y/Z ou selon un plan défini par sa normale et son décalage. La section créée reste ouverte : vérifie le résultat dans le slicer avant impression."; textSize = 11f; setTextColor(Color.LTGRAY) })
        cutAxisSpinner = android.widget.Spinner(activity).apply {
            adapter = android.widget.ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, listOf("Z · hauteur", "X · largeur", "Y · profondeur"))
            setSelection(0)
        }
        panel.addView(cutAxisSpinner)
        cutHeightInput = positionInput("Coordonnée du plan en mm")
        panel.addView(cutHeightInput)
        val customCut = CheckBox(activity).apply {
            text = "Utiliser un plan personnalisé (nx·x + ny·y + nz·z = d)"
            isChecked = false
            setTextColor(Color.WHITE)
        }
        panel.addView(customCut)
        val normalInputs = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val normalXInput = positionInput("nx"); normalXInput.setText("0")
        val normalYInput = positionInput("ny"); normalYInput.setText("0")
        val normalZInput = positionInput("nz"); normalZInput.setText("1")
        normalInputs.addView(normalXInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        normalInputs.addView(normalYInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        normalInputs.addView(normalZInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(normalInputs)
        val planeOffsetInput = positionInput("d · décalage en mm")
        planeOffsetInput.setText("0")
        customCut.setOnCheckedChangeListener { _, checked ->
            if (checked && planeOffsetInput.text.toString().trim() == "0") {
                originalModel?.bounds?.let { bounds ->
                    planeOffsetInput.setText(String.format(java.util.Locale.US, "%.2f", (bounds[2] + bounds[5]) * 0.5f))
                }
            }
        }
        panel.addView(planeOffsetInput)
        cutKeepAbove = CheckBox(activity).apply { text = "Conserver le côté positif du plan"; isChecked = false; setTextColor(Color.WHITE) }
        panel.addView(cutKeepAbove)
        val cutRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        cutRow.addView(Button(activity).apply {
            text = "Appliquer la découpe"; isAllCaps = false
            setOnClickListener {
                val axis = listOf(2, 0, 1)[cutAxisSpinner.selectedItemPosition.coerceIn(0, 2)]
                val bounds = originalModel?.bounds
                val custom = customCut.isChecked
                if (bounds == null) {
                    info.text = "Modèle non chargé."
                } else if (custom) {
                    val nx = normalXInput.text.toString().trim().replace(',', '.').toFloatOrNull()
                    val ny = normalYInput.text.toString().trim().replace(',', '.').toFloatOrNull()
                    val nz = normalZInput.text.toString().trim().replace(',', '.').toFloatOrNull()
                    val offset = planeOffsetInput.text.toString().trim().replace(',', '.').toFloatOrNull()
                    val length = if (nx != null && ny != null && nz != null) kotlin.math.sqrt(nx * nx + ny * ny + nz * nz) else 0f
                    if (nx == null || ny == null || nz == null || offset == null || !length.isFinite() || length < 1e-6f) {
                        info.text = "Plan invalide : indique une normale non nulle et un décalage numérique."
                    } else {
                        val ux = nx / length; val uy = ny / length; val uz = nz / length
                        val distances = ArrayList<Float>(8)
                        for (x in listOf(bounds[0], bounds[3])) for (y in listOf(bounds[1], bounds[4])) for (z in listOf(bounds[2], bounds[5])) {
                            distances.add(ux * x + uy * y + uz * z)
                        }
                        val normalizedOffset = offset / length
                        if (normalizedOffset <= distances.minOrNull()!! || normalizedOffset >= distances.maxOrNull()!!) {
                            info.text = "Le plan personnalisé doit traverser le volume du modèle."
                        } else {
                            cutCustomPlane = true
                            cutNormalX = ux; cutNormalY = uy; cutNormalZ = uz
                            cutPlaneOffset = normalizedOffset
                            keepAboveCut = cutKeepAbove.isChecked
                            cutEnabled = true
                            try {
                                updateTransformedPreview()
                                info.text = info.text.toString() + " · plan personnalisé activé (section ouverte)."
                            } catch (e: Exception) {
                                cutEnabled = false
                                info.text = "Découpe impossible : " + (e.message ?: "le plan ne traverse pas le maillage.")
                            }
                        }
                    }
                } else {
                    val value = cutHeightInput.text.toString().trim().replace(',', '.').toFloatOrNull()
                    val minIndex = axis
                    val maxIndex = axis + 3
                    if (value == null || value <= bounds[minIndex] || value >= bounds[maxIndex]) {
                        info.text = "Coordonnée invalide : elle doit être comprise dans les limites du modèle sur cet axe."
                    } else {
                        cutCustomPlane = false
                        cutAxis = axis
                        cutHeight = value
                        keepAboveCut = cutKeepAbove.isChecked
                        cutEnabled = true
                        try {
                            updateTransformedPreview()
                            info.text = info.text.toString() + " · découpe " + listOf("X", "Y", "Z")[axis] + " activée (section ouverte)."
                        } catch (e: Exception) {
                            cutEnabled = false
                            info.text = "Découpe impossible : " + (e.message ?: "le plan ne traverse pas le maillage.")
                        }
                    }
                }
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cutRow.addView(Button(activity).apply {
            text = "Annuler la découpe"; isAllCaps = false
            setOnClickListener { cutEnabled = false; updateTransformedPreview() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(cutRow)
        panel.addView(Button(activity).apply {
            text = "Exporter les deux parties dans la bibliothèque"; isAllCaps = false
            setOnClickListener {
                if (!cutEnabled) {
                    info.text = "Applique d'abord une découpe pour séparer le modèle."
                } else {
                    info.text = "Export des deux parties en cours…"
                    thread {
                        try {
                            val files = exportSplitParts()
                            activity.runOnUiThread {
                                info.text = "Deux fichiers créés : ${files.first().name} et ${files.last().name}. Sections ouvertes : vérifie-les dans le slicer."
                            }
                        } catch (e: Exception) {
                            activity.runOnUiThread { info.text = "Export des parties impossible : ${e.message}" }
                        }
                    }
                }
            }
        })

        panel.addView(TextView(activity).apply {
            text = "ORIENTATION DU MODÈLE"
            textSize = 13f
            setTextColor(Color.CYAN)
            setPadding(0, 8, 0, 2)
        })
        layFlat = CheckBox(activity).apply {
            text = "Poser sur le plateau (Z = 0) et recentrer X/Y"
            isChecked = true
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.CYAN)
            setOnCheckedChangeListener { _, _ -> updateTransformedPreview() }
        }
        panel.addView(layFlat)
        fun rotationRow(axis: String, current: () -> Float, change: (Float) -> Unit) {
            val line = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            line.addView(TextView(activity).apply {
                text = "Rotation $axis : ${current()}°"
                tag = "rotation_$axis"
                textSize = 12f
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            line.addView(Button(activity).apply {
                text = "+90°"
                isAllCaps = false
                setOnClickListener {
                    alignLargestFace = false
                    selectedFaceNormal = null
                    change((current() + 90f) % 360f)
                    line.findViewWithTag<TextView>("rotation_$axis")?.text = "Rotation $axis : ${current()}°"
                    updateTransformedPreview()
                }
            })
            line.addView(Button(activity).apply {
                text = "−90°"
                isAllCaps = false
                setOnClickListener {
                    alignLargestFace = false
                    selectedFaceNormal = null
                    change((current() + 270f) % 360f)
                    line.findViewWithTag<TextView>("rotation_$axis")?.text = "Rotation $axis : ${current()}°"
                    updateTransformedPreview()
                }
            })
            panel.addView(line)
        }
        rotationRow("X", { rotationX }, { rotationX = it })
        rotationRow("Y", { rotationY }, { rotationY = it })
        rotationRow("Z", { rotationZ }, { rotationZ = it })
        panel.addView(Button(activity).apply {
            text = "Réinitialiser l’orientation"
            isAllCaps = false
            setOnClickListener {
                this@ModelPreviewDialog.rotationX = 0f; this@ModelPreviewDialog.rotationY = 0f; this@ModelPreviewDialog.rotationZ = 0f
                alignLargestFace = false
                selectedFaceNormal = null
                layFlat.isChecked = true
                panel.findViewWithTag<TextView>("rotation_X")?.text = "Rotation X : 0°"
                panel.findViewWithTag<TextView>("rotation_Y")?.text = "Rotation Y : 0°"
                panel.findViewWithTag<TextView>("rotation_Z")?.text = "Rotation Z : 0°"
                updateTransformedPreview()
            }
        })

        panel.addView(TextView(activity).apply {
            text = "DUPLICATION DU MODÈLE"
            textSize = 13f; setTextColor(Color.CYAN); setPadding(0, 8, 0, 2)
        })
        val duplicateRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        duplicateRow.addView(TextView(activity).apply {
            text = "Nombre d'exemplaires (1 à 5)"
            textSize = 12f; setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        duplicateInput = positionInput("1")
        duplicateRow.addView(duplicateInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(duplicateRow)
        panel.addView(Button(activity).apply {
            text = "Disposer automatiquement sur le plateau"
            isAllCaps = false
            setOnClickListener {
                val count = duplicateInput.text.toString().toIntOrNull()
                if (count == null || count !in 1..5) {
                    info.text = "Indique un nombre d'exemplaires entre 1 et 5."
                } else {
                    duplicateCount = count
                    offsetX = 0f; offsetY = 0f; offsetZ = 0f
                    positionXInput.setText("0"); positionYInput.setText("0"); positionZInput.setText("0")
                    updateTransformedPreview()
                }
            }
        })
        panel.addView(Button(activity).apply {
            text = "Appliquer les duplications"
            isAllCaps = false
            setOnClickListener {
                val count = duplicateInput.text.toString().toIntOrNull()
                if (count == null || count !in 1..5) {
                    info.text = "Indique un nombre d'exemplaires entre 1 et 5."
                } else {
                    duplicateCount = count
                    updateTransformedPreview()
                }
            }
        })

        panel.addView(TextView(activity).apply {
            text = "ANALYSE DU MAILLAGE"
            textSize = 13f; setTextColor(Color.CYAN); setPadding(0, 8, 0, 2)
        })
        panel.addView(Button(activity).apply {
            text = "Évaluer les risques d'impression"
            isAllCaps = false
            setOnClickListener { evaluatePrintRisk() }
        })
        panel.addView(Button(activity).apply {
            text = "Conseils de préparation par IA locale"
            isAllCaps = false
            setOnClickListener {
                val model = originalModel
                val main = activity as? MainActivity
                if (model == null || main == null) {
                    info.text = "Assistant local indisponible dans ce contexte."
                } else {
                    info.text = "Analyse du maillage avant consultation de l'IA locale…"
                    thread {
                        try {
                            val report = model.analyze()
                            val b = model.bounds
                            val metrics = org.json.JSONObject()
                                .put("dimensions_mm", org.json.JSONArray(listOf(b[3]-b[0], b[4]-b[1], b[5]-b[2])))
                                .put("triangles", model.triangleCount)
                                .put("surface_mm2", report.surface)
                                .put("volume_mm3", report.volume)
                                .put("boundary_edges", report.boundaryEdges)
                                .put("non_manifold_edges", report.nonManifoldEdges)
                                .put("degenerate_triangles", report.degenerateTriangles)
                                .put("duplicate_triangles", report.duplicateTriangles)
                                .put("estimated_overhang_triangles", report.overhangTriangles)
                            activity.runOnUiThread {
                                info.text = "Consultation du modèle IA local…"
                                main.requestLocalAiAdvice(metrics) { advice ->
                                    AlertDialog.Builder(activity)
                                        .setTitle("Conseils IA locale · Ollama")
                                        .setMessage(advice + "\n\nConseils indicatifs fondés uniquement sur les métriques du maillage. Vérifie les réglages dans le slicer ; aucune commande n'est envoyée à l'imprimante.")
                                        .setPositiveButton("Fermer", null)
                                        .show()
                                    info.text = "Conseils IA locale reçus."
                                }
                            }
                        } catch (e: Exception) {
                            activity.runOnUiThread { info.text = "Analyse impossible : ${e.message}" }
                        }
                    }
                }
            }
        })
        panel.addView(Button(activity).apply {
            text = "Analyser les défauts et proposer une réparation"
            isAllCaps = false
            setOnClickListener { analyzeAndOfferRepair() }
        })

        val controls = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val reset = Button(activity).apply {
            text = "Réinitialiser la vue"
            isAllCaps = false
            setOnClickListener { preview.resetView() }
        }
        controls.addView(reset, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(controls)

        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val cancel = Button(activity).apply {
            text = "Annuler"
            isAllCaps = false
            setOnClickListener { dialog?.dismiss() }
        }
        var multiPlateWarningAccepted = false
        var sliceButton: Button? = null
        val slice = Button(activity).apply {
            text = "Trancher ce modèle"
            isAllCaps = false
            setOnClickListener {
                if (!modelReady) {
                    info.text = "Attends que le modèle soit chargé avant de lancer le tranchage."
                    return@setOnClickListener
                }
                if (fileName.substringAfterLast('.', "").equals("3mf", ignoreCase = true) &&
                    hasTransform() && !multiPlateWarningAccepted) {
                    AlertDialog.Builder(activity)
                        .setTitle("Projet 3MF modifié")
                        .setMessage("Les transformations exportent un maillage préparé et peuvent supprimer l'organisation multi-plateaux du projet. Pour conserver les plateaux d'origine, reviens en arrière et tranche le 3MF sans transformation.")
                        .setNegativeButton("Revenir", null)
                        .setPositiveButton("Continuer") { _, _ ->
                            multiPlateWarningAccepted = true
                            sliceButton?.performClick()
                        }
                        .show()
                    return@setOnClickListener
                }
                if (!hasTransform()) {
                    dialog?.dismiss()
                    onSlice(null)
                    return@setOnClickListener
                }
                setViewTreeEnabled(panel, false)
                cancel.isEnabled = true
                isEnabled = false
                loading.visibility = View.VISIBLE
                info.text = "Préparation du maillage et du fichier de tranchage…"
                thread {
                    val result = try {
                        Result.success(createTransformedStl())
                    } catch (e: Exception) {
                        Result.failure<File>(e)
                    }
                    activity.runOnUiThread {
                        val prepared = result.getOrNull()
                        if (dialog?.isShowing != true) {
                            prepared?.delete()
                            return@runOnUiThread
                        }
                        setViewTreeEnabled(panel, true)
                        loading.visibility = View.GONE
                        if (prepared == null) {
                            info.text = "Impossible de préparer le modèle : " + (result.exceptionOrNull()?.message ?: "erreur inconnue")
                        } else {
                            recordTransformSnapshot()
                            dialog?.dismiss()
                            onSlice(prepared)
                        }
                    }
                }
            }
        }
        sliceButton = slice
        actions.addView(cancel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(slice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(actions)

        val scroll = android.widget.ScrollView(activity).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            addView(panel, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        dialog = Dialog(activity).apply {
            setContentView(scroll)
            setCancelable(true)
            window?.setBackgroundDrawableResource(android.R.color.transparent)
            window?.setLayout(
                (activity.resources.displayMetrics.widthPixels * 0.96f).toInt(),
                (activity.resources.displayMetrics.heightPixels * 0.88f).toInt()
            )
            show()
            window?.setLayout(
                (activity.resources.displayMetrics.widthPixels * 0.96f).toInt(),
                (activity.resources.displayMetrics.heightPixels * 0.88f).toInt()
            )
        }
        loadModel()
    }

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    private fun positionInput(value: String): EditText = EditText(activity).apply {
        setText(value); setSingleLine(true); textSize = 13f
        setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
        setPadding(8, 2, 8, 2)
    }

    private fun applyPosition() {
        fun number(input: EditText): Float? = input.text.toString().trim().replace(',', '.').toFloatOrNull()
        val x = number(positionXInput); val y = number(positionYInput); val z = number(positionZInput)
        if (x == null || y == null || z == null || listOf(x, y, z).any { !it.isFinite() || it !in -1000f..1000f }) {
            info.text = "Déplacement invalide : chaque axe doit être compris entre −1000 et +1000 mm."
            return
        }
        offsetX = x; offsetY = y; offsetZ = z
        updateTransformedPreview()
    }

    private fun scaleInput(value: String): EditText = EditText(activity).apply {
        setText(value)
        setSingleLine(true)
        textSize = 13f
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
        inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        setPadding(8, 2, 8, 2)
    }

    private fun applyScaleFromFocusedField() {
        val model = originalModel ?: return
        fun number(input: EditText): Float? = input.text.toString().trim().replace(',', '.').toFloatOrNull()
        val b = model.bounds
        val dimensions = floatArrayOf(b[3] - b[0], b[4] - b[1], b[5] - b[2])
        val focused = lastEditedField
        if (focused == "percent") {
            val value = number(percentInput)
            if (value == null || value !in 1f..1000f) {
                info.text = "Échelle invalide : indique une valeur entre 1 et 1000 %."
                return
            }
            scaleX = value / 100f
            scaleY = scaleX
            scaleZ = scaleX
        } else {
            val axis = when (focused) { "x" -> 0; "y" -> 1; else -> 2 }
            val field = when (axis) { 0 -> xInput; 1 -> yInput; else -> zInput }
            val value = number(field)
            if (value == null || value <= 0f || value > 10000f) {
                info.text = "Dimension invalide : indique une valeur entre 0 et 10000 mm."
                return
            }
            val factor = value / dimensions[axis]
            if (lockProportions.isChecked) {
                scaleX = factor; scaleY = factor; scaleZ = factor
            } else {
                when (axis) { 0 -> scaleX = factor; 1 -> scaleY = factor; 2 -> scaleZ = factor }
            }
        }
        updateDimensionFields()
        updateTransformedPreview()
    }

    private fun updateDimensionFields() {
        val model = originalModel ?: return
        val b = model.bounds
        percentInput.setText(String.format(java.util.Locale.US, "%.1f", scaleX * 100f))
        xInput.setText(String.format(java.util.Locale.US, "%.2f", (b[3] - b[0]) * scaleX))
        yInput.setText(String.format(java.util.Locale.US, "%.2f", (b[4] - b[1]) * scaleY))
        zInput.setText(String.format(java.util.Locale.US, "%.2f", (b[5] - b[2]) * scaleZ))
    }

    private fun resetScale() {
        scaleX = 1f; scaleY = 1f; scaleZ = 1f
        updateDimensionFields()
        updateTransformedPreview()
        originalModel?.let { info.text = "Dimensions d'origine restaurées · ${it.triangleCount} triangles" }
    }

    private fun evaluatePrintRisk() {
        val mesh = originalModel ?: return
        info.text = "Évaluation des risques du maillage…"
        thread {
            try {
                val report = mesh.analyze()
                val b = mesh.bounds
                val dx = b[3] - b[0]
                val dy = b[4] - b[1]
                val dz = b[5] - b[2]
                val smallest = min(dx, min(dy, dz))
                val overhangRatio = report.overhangTriangles.toDouble() / mesh.triangleCount.coerceAtLeast(1)
                var score = 0
                val findings = ArrayList<String>()
                if (report.boundaryEdges > 0) {
                    score += if (report.boundaryEdges > 100) 35 else 20
                    findings.add("Maillage ouvert : ${report.boundaryEdges} arête(s) de bord. Vérifier l'étanchéité.")
                }
                if (report.nonManifoldEdges > 0) {
                    score += 30
                    findings.add("Topologie non-manifold : ${report.nonManifoldEdges} arête(s) partagée(s) par trop de faces.")
                }
                if (report.degenerateTriangles > 0) {
                    score += 10
                    findings.add("${report.degenerateTriangles} triangle(s) dégénéré(s). Un nettoyage est conseillé.")
                }
                if (report.duplicateTriangles > 0) {
                    score += 8
                    findings.add("${report.duplicateTriangles} triangle(s) dupliqué(s).")
                }
                if (overhangRatio > 0.30) {
                    score += 20
                    findings.add("Nombreux triangles orientés vers le bas (${String.format(java.util.Locale.FRANCE, "%.1f", overhangRatio * 100)} %). Prévoir une vérification des supports.")
                } else if (overhangRatio > 0.10) {
                    score += 10
                    findings.add("Surplombs potentiels : vérifier l'orientation et les supports.")
                }
                if (smallest < 0.5f) {
                    score += 10
                    findings.add("Une dimension est inférieure à 0,5 mm : vérifier les parois et détails fins.")
                }
                if (report.volume <= 1e-6) {
                    score += 20
                    findings.add("Volume fermé non mesurable : géométrie potentiellement ouverte ou incohérente.")
                }
                score = score.coerceAtMost(100)
                val level = when {
                    score >= 60 -> "ÉLEVÉ"
                    score >= 30 -> "MODÉRÉ"
                    else -> "FAIBLE"
                }
                val details = if (findings.isEmpty()) "Aucune anomalie majeure détectée par les contrôles disponibles."
                    else findings.joinToString("\\n• ", prefix = "• ")
                val message = "Risque estimé : $level ($score/100)\\n\\nDimensions : " +
                    String.format(java.util.Locale.FRANCE, "%.1f × %.1f × %.1f mm", dx, dy, dz) +
                    "\\nTriangles : ${mesh.triangleCount}\\n\\n$details\\n\\n" +
                    "Indice heuristique basé sur le maillage uniquement. Il ne prédit pas avec certitude l'adhérence, la résistance, les collisions ou la réussite d'impression."
                activity.runOnUiThread {
                    info.text = "Évaluation terminée · risque estimé $level ($score/100)"
                    AlertDialog.Builder(activity).setTitle("Diagnostic de préparation")
                        .setMessage(message).setPositiveButton("Fermer", null).show()
                }
            } catch (e: Exception) {
                activity.runOnUiThread { info.text = "Évaluation impossible : " + e.message }
            }
        }
    }

    private fun analyzeAndOfferRepair() {
        val model = originalModel ?: return
        thread {
            try {
                val report = model.analyze()
                val repaired = model.repaired()
                activity.runOnUiThread {
                    val summary = "Triangles : " + model.triangleCount +
                        "\nSurface : " + String.format(java.util.Locale.FRANCE, "%.2f", report.surface) + " mm²" +
                        "\nVolume absolu : " + String.format(java.util.Locale.FRANCE, "%.2f", report.volume) + " mm³" +
                        "\nArêtes ouvertes : " + report.boundaryEdges +
                        "\nArêtes non-manifold : " + report.nonManifoldEdges +
                        "\nTriangles dégénérés : " + report.degenerateTriangles +
                        "\nTriangles dupliqués : " + report.duplicateTriangles +
                        "\nSurplombs estimés (> 60°) : " + report.overhangTriangles +
                        "\n\nNettoyage proposé : suppression des triangles dégénérés et doublons. Les trous ne sont pas bouchés automatiquement."
                    if (repaired.triangleCount < model.triangleCount) {
                        AlertDialog.Builder(activity).setTitle("Analyse du maillage")
                            .setMessage(summary + "\n\nTriangles après nettoyage : " + repaired.triangleCount + ". Appliquer ?")
                            .setNegativeButton("Conserver l'original", null)
                            .setPositiveButton("Nettoyer") { _, _ ->
                                originalModel = repaired
                                updateDimensionFields()
                                updateTransformedPreview()
                                info.text = "Nettoyage appliqué : " + (model.triangleCount - repaired.triangleCount) + " triangles retirés."
                            }.show()
                    } else {
                        AlertDialog.Builder(activity).setTitle("Analyse du maillage")
                            .setMessage(summary + "\n\nAucun doublon ou triangle dégénéré supprimable détecté.")
                            .setPositiveButton("Fermer", null).show()
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread { info.text = "Analyse impossible : " + e.message }
            }
        }
    }

    private fun addInsertHole(xText: String, yText: String, diameterText: String, depthText: String) {
        val mesh = lastPreparedMesh ?: run {
            info.text = "Le modèle n'est pas encore prêt."
            return
        }
        if (insertHoles.size >= 12) {
            info.text = "Limite de 12 trous par modèle atteinte."
            return
        }
        val bounds = mesh.bounds
        val x = xText.trim().replace(',', '.').takeIf { it.isNotBlank() }?.toFloatOrNull()
            ?: (bounds[0] + bounds[3]) * 0.5f
        val y = yText.trim().replace(',', '.').takeIf { it.isNotBlank() }?.toFloatOrNull()
            ?: (bounds[1] + bounds[4]) * 0.5f
        val diameter = diameterText.trim().replace(',', '.').toFloatOrNull()
        val depth = depthText.trim().replace(',', '.').toFloatOrNull()
        val radius = (diameter ?: 0f) * 0.5f
        val height = bounds[5] - bounds[2]
        if (!x.isFinite() || !y.isFinite() || diameter == null || depth == null ||
            !diameter.isFinite() || !depth.isFinite() || diameter < 1f || diameter > 30f ||
            depth < 1f || depth > height || x - radius < bounds[0] || x + radius > bounds[3] ||
            y - radius < bounds[1] || y + radius > bounds[4]) {
            info.text = "Trou invalide : vérifie le centre, le diamètre (1–30 mm) et la profondeur (1 mm à la hauteur du modèle)."
            return
        }
        if (insertHoles.any { kotlin.math.hypot((it.x - x).toDouble(), (it.y - y).toDouble()) < (it.diameter + diameter) * 0.55 }) {
            info.text = "Ce trou chevauche déjà un autre perçage."
            return
        }
        insertHoles.add(InsertHole(x, y, diameter, depth))
        updateHoleStatus()
        info.text = "Trou d'insert ajouté en X=" + String.format(java.util.Locale.FRANCE, "%.1f", x) +
            " · Y=" + String.format(java.util.Locale.FRANCE, "%.1f", y) + "."
    }

    private fun generateDowelForLastHole() {
        val hole = insertHoles.lastOrNull() ?: run {
            info.text = "Ajoute d'abord un trou d'insert."
            return
        }
        val clearance = 0.2f
        val radius = hole.diameter * 0.5f - clearance
        val length = hole.depth * 2f - 0.4f
        if (radius <= 0.5f || length < 1f) {
            info.text = "Dimensions insuffisantes pour créer un pion avec jeu d'assemblage."
            return
        }
        thread {
            try {
                val triangles = createCylinderTriangles(0f, 0f, radius, 0f, length)
                val mesh = PreviewMesh.fromTriangles(triangles)
                val root = activity.getExternalFilesDir(null) ?: activity.filesDir
                val directory = File(root, "KobraLibrary").apply { mkdirs() }
                val file = File(directory, "pion_centrage_${System.currentTimeMillis()}.stl")
                writeMeshStl(mesh, file)
                activity.runOnUiThread {
                    if (file.exists() && file.length() > 84L) {
                        info.text = "Pion créé dans la bibliothèque locale · Ø ${String.format(java.util.Locale.FRANCE, "%.1f", radius * 2f)} mm · longueur ${String.format(java.util.Locale.FRANCE, "%.1f", length)} mm · jeu radial 0,2 mm."
                    } else {
                        info.text = "Impossible de créer le pion de centrage."
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread { info.text = "Création du pion impossible : ${e.message ?: "erreur inconnue"}" }
            }
        }
    }

    private fun updateHoleStatus() {
        if (!::holeStatus.isInitialized) return
        holeStatus.text = if (insertHoles.isEmpty()) "Aucun trou d'insert." else
            insertHoles.mapIndexed { index, hole ->
                (index + 1).toString() + ". X " + String.format(java.util.Locale.FRANCE, "%.1f", hole.x) +
                    " · Y " + String.format(java.util.Locale.FRANCE, "%.1f", hole.y) +
                    " · Ø " + String.format(java.util.Locale.FRANCE, "%.1f", hole.diameter) +
                    " · profondeur " + String.format(java.util.Locale.FRANCE, "%.1f", hole.depth) + " mm"
            }.joinToString("\n")
    }

    private fun hasTransform(): Boolean =
        scaleX != 1f || scaleY != 1f || scaleZ != 1f ||
            rotationX != 0f || rotationY != 0f || rotationZ != 0f ||
            offsetX != 0f || offsetY != 0f || offsetZ != 0f ||
            mirrorX || mirrorY || mirrorZ || layFlat.isChecked || duplicateCount > 1 || alignLargestFace || selectedFaceNormal != null || cutEnabled || textOperation != null || supportPaintStates.isNotEmpty() || insertHoles.isNotEmpty()

    private fun updateDimensionOverlay(model: PreviewMesh) {
        val b = model.bounds
        dimensionOverlay.text = String.format(java.util.Locale.FRANCE,
            "X %.1f mm   Y %.1f mm   Z %.1f mm", b[3] - b[0], b[4] - b[1], b[5] - b[2])
    }

    private fun applyTextOperation(operation: String, rawText: String, rawDepth: String) {
        val text = rawText.trim().take(24)
        val depth = rawDepth.trim().replace(',', '.').toFloatOrNull()
        if (text.isBlank()) {
            info.text = "Saisis un texte de 1 à 24 caractères."
            return
        }
        if (depth == null || depth !in 0.2f..2f) {
            info.text = "Hauteur/profondeur invalide : indique une valeur de 0,2 à 2,0 mm."
            return
        }
        val model = originalModel ?: return
        try {
            val source = if (cutEnabled) clipModel(model, keepAboveCut) else model
            val previewText = applyTextToMesh(source, text, depth, operation)
            textOperation = operation
            textContent = text
            textDepth = depth
            syncSupportPaintTransform()
            var transformed = previewText.transformed(scaleX, scaleY, scaleZ, rotationX, rotationY, rotationZ,
                layFlat.isChecked, offsetX, offsetY, offsetZ, mirrorX, mirrorY, mirrorZ)
            if (selectedFaceNormal != null) transformed = transformed.alignedToNormal(
                selectedFaceNormal!![0], selectedFaceNormal!![1], selectedFaceNormal!![2], offsetX, offsetY, offsetZ
            ) else if (alignLargestFace) transformed = transformed.bestPrintOrientation(offsetX, offsetY, offsetZ).first
            val displayed = transformed.duplicated(duplicateCount)
            lastPreparedMesh = displayed
            preview.setModel(displayed)
            preview.setPaintedSupportTriangles(supportPaintStates)
            updateDimensionOverlay(displayed)
            info.text = "Texte " + (if (operation == "emboss") "en relief" else "gravé") + " appliqué · " + text + " · " + String.format(java.util.Locale.FRANCE, "%.1f", depth) + " mm · " + displayed.triangleCount + " triangles."
        } catch (e: Exception) {
            info.text = "Texte non appliqué : " + (e.message ?: "erreur inconnue")
        }
    }

    private fun applyTextToMesh(mesh: PreviewMesh, text: String, depth: Float, operation: String): PreviewMesh {
        if (operation != "emboss" && operation != "engrave") throw IOException("Opération de texte inconnue.")
        val modelWidth = mesh.bounds[3] - mesh.bounds[0]
        val modelDepth = mesh.bounds[4] - mesh.bounds[1]
        if (modelWidth < 2f || modelDepth < 2f) throw IOException("La face supérieure est trop petite pour ajouter du texte.")
        val bitmapWidth = 160
        val bitmapHeight = 40
        val bitmap = android.graphics.Bitmap.createBitmap(bitmapWidth, bitmapHeight, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(Color.BLACK)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 30f
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                textAlign = android.graphics.Paint.Align.CENTER
                val width = measureText(text)
                if (width > bitmapWidth - 8) textSize *= (bitmapWidth - 8).toFloat() / width
            }
            val metrics = paint.fontMetrics
            canvas.drawText(text, bitmapWidth * 0.5f, bitmapHeight * 0.5f - (metrics.ascent + metrics.descent) * 0.5f, paint)
            fun ink(px: Int, py: Int): Boolean {
                val color = bitmap.getPixel(px.coerceIn(0, bitmapWidth - 1), py.coerceIn(0, bitmapHeight - 1))
                return android.graphics.Color.red(color) > 100
            }

            val textWidth = min(modelWidth * 0.72f, 60f).coerceAtLeast(1.5f)
            val textHeight = min(modelDepth * 0.42f, 15f).coerceAtLeast(1.5f)
            val centerX = (mesh.bounds[0] + mesh.bounds[3]) * 0.5f
            val centerY = (mesh.bounds[1] + mesh.bounds[4]) * 0.5f
            val left = centerX - textWidth * 0.5f
            val top = centerY + textHeight * 0.5f
            val maxZ = mesh.bounds[5]
            val points = ArrayList<Float>(mesh.triangles.size + 160_000)
            fun tri(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float) {
                points.add(ax); points.add(ay); points.add(az)
                points.add(bx); points.add(by); points.add(bz)
                points.add(cx); points.add(cy); points.add(cz)
            }

            if (operation == "emboss") {
                val pxWidth = textWidth / bitmapWidth
                val pxHeight = textHeight / bitmapHeight
                val estimatedInk = (0 until bitmapHeight).sumOf { y ->
                    (0 until bitmapWidth).count { x -> ink(x, y) }
                }
                if (estimatedInk == 0) throw IOException("Le texte ne contient aucun caractère imprimable.")
                if (mesh.triangleCount + estimatedInk * 12 > 500_000) {
                    throw IOException("Le texte ajouterait trop de triangles (limite totale : 500 000).")
                }
                for (py in 0 until bitmapHeight) for (px in 0 until bitmapWidth) {
                    if (!ink(px, py)) continue
                    val x0 = left + px * pxWidth
                    val x1 = x0 + pxWidth
                    val y1 = top - py * pxHeight
                    val y0 = y1 - pxHeight
                    val z0 = maxZ
                    val z1 = maxZ + depth
                    // Bottom (-Z), top (+Z), then the four outward-facing sides.
                    tri(x0,y0,z0, x0,y1,z0, x1,y1,z0); tri(x0,y0,z0, x1,y1,z0, x1,y0,z0)
                    tri(x0,y0,z1, x1,y0,z1, x1,y1,z1); tri(x0,y0,z1, x1,y1,z1, x0,y1,z1)
                    tri(x0,y0,z0, x0,y0,z1, x0,y1,z1); tri(x0,y0,z0, x0,y1,z1, x0,y1,z0)
                    tri(x1,y0,z0, x1,y1,z0, x1,y1,z1); tri(x1,y0,z0, x1,y1,z1, x1,y0,z1)
                    tri(x0,y0,z0, x1,y0,z0, x1,y0,z1); tri(x0,y0,z0, x1,y0,z1, x0,y0,z1)
                    tri(x0,y1,z0, x0,y1,z1, x1,y1,z1); tri(x0,y1,z0, x1,y1,z1, x1,y1,z0)
                }
                for (i in mesh.triangles.indices) points.add(mesh.triangles[i])
                return PreviewMesh.fromTriangles(points.toFloatArray())
            }

            data class EdgeData(val a: FloatArray, val b: FloatArray)
            val edgeCounts = HashMap<String, Int>()
            val edgeData = HashMap<String, EdgeData>()
            fun edgeKey(a: FloatArray, b: FloatArray): String {
                fun key(p: FloatArray) = (p[0] * 1000f).toInt().toString() + "," + (p[1] * 1000f).toInt() + "," + (p[2] * 1000f).toInt()
                val ka = key(a); val kb = key(b)
                return if (ka < kb) "$ka|$kb" else "$kb|$ka"
            }
            val removed = BooleanArray(mesh.triangleCount)
            var topTriangleCount = 0
            var removedCount = 0
            for (triangle in 0 until mesh.triangleCount) {
                val i = triangle * 9
                val ax = mesh.triangles[i]; val ay = mesh.triangles[i + 1]; val az = mesh.triangles[i + 2]
                val bx = mesh.triangles[i + 3]; val by = mesh.triangles[i + 4]; val bz = mesh.triangles[i + 5]
                val cx = mesh.triangles[i + 6]; val cy = mesh.triangles[i + 7]; val cz = mesh.triangles[i + 8]
                if (az < maxZ - 0.02f || bz < maxZ - 0.02f || cz < maxZ - 0.02f) continue
                topTriangleCount++
                val centroidX = (ax + bx + cx) / 3f
                val centroidY = (ay + by + cy) / 3f
                val px = (((centroidX - left) / textWidth) * bitmapWidth).toInt()
                val py = (((top - centroidY) / textHeight) * bitmapHeight).toInt()
                if (px !in 0 until bitmapWidth || py !in 0 until bitmapHeight || !ink(px, py)) continue
                removed[triangle] = true
                removedCount++
                val a = floatArrayOf(ax, ay, maxZ)
                var b = floatArrayOf(bx, by, maxZ)
                var c = floatArrayOf(cx, cy, maxZ)
                val normalZ = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
                if (normalZ < 0f) { val swap = b; b = c; c = swap }
                for ((p1, p2) in listOf(a to b, b to c, c to a)) {
                    val key = edgeKey(p1, p2)
                    edgeCounts[key] = (edgeCounts[key] ?: 0) + 1
                    edgeData[key] = EdgeData(p1, p2)
                }
            }
            if (topTriangleCount == 0) throw IOException("Aucune face supérieure plane détectée : l'engravure est indisponible.")
            if (removedCount == 0) throw IOException("Le texte ne recouvre aucun triangle de la face supérieure. Essaie un texte plus grand.")
            if (removedCount >= topTriangleCount) throw IOException("L'engravure recouvrirait toute la face supérieure.")
            if (mesh.triangleCount + removedCount * 3 + edgeCounts.size * 2 > 500_000) {
                throw IOException("L'engravure dépasserait la limite de 500 000 triangles.")
            }
            for (triangle in 0 until mesh.triangleCount) {
                val i = triangle * 9
                if (!removed[triangle]) {
                    for (j in 0..8) points.add(mesh.triangles[i + j])
                } else {
                    val ax = mesh.triangles[i]; val ay = mesh.triangles[i + 1]
                    var bx = mesh.triangles[i + 3]; var by = mesh.triangles[i + 4]
                    var cx = mesh.triangles[i + 6]; var cy = mesh.triangles[i + 7]
                    val orientation = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
                    if (orientation < 0f) { val tx = bx; val ty = by; bx = cx; by = cy; cx = tx; cy = ty }
                    val floorZ = maxZ - depth
                    tri(ax, ay, floorZ, cx, cy, floorZ, bx, by, floorZ)
                }
            }
            for ((key, count) in edgeCounts) {
                if (count != 1) continue
                val edge = edgeData[key] ?: continue
                val a = edge.a; val b = edge.b
                val floorZ = maxZ - depth
                tri(a[0],a[1],maxZ, b[0],b[1],maxZ, b[0],b[1],floorZ)
                tri(a[0],a[1],maxZ, b[0],b[1],floorZ, a[0],a[1],floorZ)
            }
            return PreviewMesh.fromTriangles(points.toFloatArray())
        } finally {
            bitmap.recycle()
        }
    }

    private fun setViewTreeEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) setViewTreeEnabled(view.getChildAt(index), enabled)
        }
    }

    private fun startSupportPainting(state: Int) {
        if (state !in 1..2 || lastPreparedMesh == null) {
            info.text = "Le modèle n'est pas prêt pour la peinture des supports."
            return
        }
        preview.setSupportPaintMode(true) { triangleIndex ->
            val current = lastPreparedMesh
            if (supportPaintBusy) {
                info.text = "Peinture en cours, attends la fin du coup de pinceau."
                return@setSupportPaintMode
            }
            if (current == null || triangleIndex !in 0 until current.triangleCount) return@setSupportPaintMode
            val radius = supportBrushRadiusInput.text.toString().trim().replace(',', '.').toFloatOrNull()
            if (radius == null || !radius.isFinite() || radius < 0.5f || radius > 30f) {
                info.text = "Le rayon du pinceau doit être compris entre 0,5 et 30 mm."
                return@setSupportPaintMode
            }
            supportPaintBusy = true
            val fingerprint = lastTransformFingerprint
            thread {
                val points = current.triangles
                val selected = triangleIndex * 9
                val centerX = (points[selected] + points[selected + 3] + points[selected + 6]) / 3f
                val centerY = (points[selected + 1] + points[selected + 4] + points[selected + 7]) / 3f
                val centerZ = (points[selected + 2] + points[selected + 5] + points[selected + 8]) / 3f
                val ax = points[selected + 3] - points[selected]
                val ay = points[selected + 4] - points[selected + 1]
                val az = points[selected + 5] - points[selected + 2]
                val bx = points[selected + 6] - points[selected]
                val by = points[selected + 7] - points[selected + 1]
                val bz = points[selected + 8] - points[selected + 2]
                var nx = ay * bz - az * by
                var ny = az * bx - ax * bz
                var nz = ax * by - ay * bx
                val normalLength = sqrt(nx * nx + ny * ny + nz * nz)
                if (normalLength > 1e-6f) {
                    nx /= normalLength; ny /= normalLength; nz /= normalLength
                }
                val radiusSquared = radius * radius
                val matches = ArrayList<Int>()
                for (index in 0 until current.triangleCount) {
                    val p = index * 9
                    val cx = (points[p] + points[p + 3] + points[p + 6]) / 3f
                    val cy = (points[p + 1] + points[p + 4] + points[p + 7]) / 3f
                    val cz = (points[p + 2] + points[p + 5] + points[p + 8]) / 3f
                    val dx = cx - centerX; val dy = cy - centerY; val dz = cz - centerZ
                    if (dx * dx + dy * dy + dz * dz > radiusSquared) continue
                    if (normalLength > 1e-6f) {
                        val ux = points[p + 3] - points[p]; val uy = points[p + 4] - points[p + 1]; val uz = points[p + 5] - points[p + 2]
                        val vx = points[p + 6] - points[p]; val vy = points[p + 7] - points[p + 1]; val vz = points[p + 8] - points[p + 2]
                        val tx = uy * vz - uz * vy; val ty = uz * vx - ux * vz; val tz = ux * vy - uy * vx
                        val length = sqrt(tx * tx + ty * ty + tz * tz)
                        if (length <= 1e-6f || (nx * tx + ny * ty + nz * tz) / length < 0.35f) continue
                    }
                    matches.add(index)
                    if (matches.size >= 12_000) break
                }
                activity.runOnUiThread {
                    supportPaintBusy = false
                    if (fingerprint != lastTransformFingerprint) {
                        info.text = "Le modèle a changé pendant le pinceau ; recommence sur l'aperçu actualisé."
                        return@runOnUiThread
                    }
                    matches.forEach { supportPaintStates[it] = state }
                    preview.setPaintedSupportTriangles(supportPaintStates)
                    val label = if (state == 1) "support forcé" else "support bloqué"
                    info.text = "$label · rayon ${String.format(java.util.Locale.FRANCE, "%.1f", radius)} mm · ${matches.size} triangles modifiés · ${supportPaintStates.size} au total."
                }
            }
        }
        info.text = if (state == 1) {
            "Pinceau actif : touche les zones où tu veux forcer des supports."
        } else {
            "Pinceau actif : touche les zones où tu veux empêcher les supports."
        }
    }

    private fun recordTransformSnapshot() {
        try {
            val bounds = lastPreparedMesh?.bounds
            val row = org.json.JSONObject()
                .put("file", fileName.take(180))
                .put("at", System.currentTimeMillis())
                .put("scale", org.json.JSONArray().put(scaleX).put(scaleY).put(scaleZ))
                .put("rotation", org.json.JSONArray().put(rotationX).put(rotationY).put(rotationZ))
                .put("position", org.json.JSONArray().put(offsetX).put(offsetY).put(offsetZ))
                .put("mirror", org.json.JSONArray().put(mirrorX).put(mirrorY).put(mirrorZ))
                .put("copies", duplicateCount)
                .put("cut", cutEnabled)
                .put("text_operation", textOperation ?: "")
            if (bounds != null && bounds.size >= 6) {
                row.put("dimensions_mm", org.json.JSONArray()
                    .put(bounds[3] - bounds[0]).put(bounds[4] - bounds[1]).put(bounds[5] - bounds[2]))
            }
            val store = activity.getSharedPreferences("anyremote_model_transform_history", Activity.MODE_PRIVATE)
            val previous = try { org.json.JSONArray(store.getString("items", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
            val updated = org.json.JSONArray().put(row)
            for (i in 0 until minOf(previous.length(), 49)) previous.optJSONObject(i)?.let { updated.put(it) }
            store.edit().putString("items", updated.toString()).apply()
        } catch (_: Exception) {
            // A history write must never block slicing.
        }
    }

    private fun currentTransformFingerprint(): String {
        return listOf(
            scaleX, scaleY, scaleZ, rotationX, rotationY, rotationZ,
            offsetX, offsetY, offsetZ, mirrorX, mirrorY, mirrorZ,
            duplicateCount, cutEnabled, cutCustomPlane, cutAxis, cutHeight,
            cutNormalX, cutNormalY, cutNormalZ, cutPlaneOffset, keepAboveCut,
            textOperation, textContent, textDepth, layFlat.isChecked,
            alignLargestFace, selectedFaceNormal?.joinToString(",") ?: "none"
        ).joinToString("|")
    }

    private fun syncSupportPaintTransform() {
        val fingerprint = currentTransformFingerprint()
        if (fingerprint != lastTransformFingerprint) {
            supportPaintStates.clear()
            preview.setPaintedSupportTriangles(emptyMap())
            preview.setSupportPaintMode(false, null)
            if (insertHoles.isNotEmpty()) {
                insertHoles.clear()
                updateHoleStatus()
            }
            lastTransformFingerprint = fingerprint
        }
    }

    private fun clipModel(model: PreviewMesh, keepPositive: Boolean): PreviewMesh {
        return if (cutCustomPlane) {
            model.clippedByPlane(cutNormalX, cutNormalY, cutNormalZ, cutPlaneOffset, keepPositive)
        } else {
            model.clippedAtAxis(cutAxis, cutHeight, keepPositive)
        }
    }

    private fun updateTransformedPreview() {
        val model = originalModel ?: return
        syncSupportPaintTransform()
        var source = if (cutEnabled) clipModel(model, keepAboveCut) else model
        textOperation?.let { source = applyTextToMesh(source, textContent, textDepth, it) }
        var transformed = source.transformed(scaleX, scaleY, scaleZ, rotationX, rotationY, rotationZ, layFlat.isChecked, offsetX, offsetY, offsetZ, mirrorX, mirrorY, mirrorZ)
        if (selectedFaceNormal != null) transformed = transformed.alignedToNormal(selectedFaceNormal!![0], selectedFaceNormal!![1], selectedFaceNormal!![2], offsetX, offsetY, offsetZ)
        else if (alignLargestFace) {
            val result = transformed.bestPrintOrientation(offsetX, offsetY, offsetZ)
            transformed = result.first
            orientationAnalysisSummary = result.second
        }
        val displayed = transformed.duplicated(duplicateCount)
        lastPreparedMesh = displayed
        preview.setModel(displayed)
        preview.setPaintedSupportTriangles(supportPaintStates)
        updateDimensionOverlay(displayed)
        val b = displayed.bounds
        val sizeX = b[3] - b[0]
        val sizeY = b[4] - b[1]
        val sizeZ = b[5] - b[2]
        // La surface utile est centrée sur X/Y (±130 mm) et le plateau commence à Z=0.
        // Vérifier les coordonnées réelles détecte aussi un modèle déplacé hors plateau,
        // même lorsque ses dimensions seules restent inférieures à 260 mm.
        val outside = sizeX > 260f || sizeY > 260f || sizeZ > 260f ||
            b[0] < -130f || b[3] > 130f || b[1] < -130f || b[4] > 130f ||
            b[2] < -0.05f || b[5] > 260f
        val dimensions = String.format(java.util.Locale.FRANCE,
            "%d exemplaire(s) · encombrement %.1f × %.1f × %.1f mm · X %.0f° / Y %.0f° / Z %.0f°",
            duplicateCount, sizeX, sizeY, sizeZ, rotationX, rotationY, rotationZ)
        info.text = if (outside) "$dimensions\n⚠ Hors volume Kobra X : vérifie les limites X/Y (±130 mm) et Z (0–260 mm), puis recentre ou réduis le modèle."
            else "$dimensions\nDans le volume nominal Kobra X (260 × 260 × 260 mm). Vérifie aussi les supports et les marges."
    }

    private fun exportSplitParts(): List<File> {
        val model = originalModel ?: throw IOException("Modèle non chargé.")
        val directory = File(activity.getExternalFilesDir(null) ?: activity.filesDir, "KobraLibrary")
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Bibliothèque locale inaccessible.")
        val outputs = ArrayList<File>(2)
        for ((label, above) in listOf("cote_negatif" to false, "cote_positif" to true)) {
            var part = clipModel(model, above)
            textOperation?.let { part = applyTextToMesh(part, textContent, textDepth, it) }
            part = part.transformed(scaleX, scaleY, scaleZ, rotationX, rotationY, rotationZ, layFlat.isChecked, offsetX, offsetY, offsetZ, mirrorX, mirrorY, mirrorZ)
            if (selectedFaceNormal != null) part = part.alignedToNormal(selectedFaceNormal!![0], selectedFaceNormal!![1], selectedFaceNormal!![2], offsetX, offsetY, offsetZ)
            else if (alignLargestFace) part = part.bestPrintOrientation(offsetX, offsetY, offsetZ).first
            part = part.duplicated(duplicateCount)
            val output = File(directory, fileName.substringBeforeLast('.', fileName) + "_partie_" + label + "_" + System.currentTimeMillis() + ".stl")
            writeMeshStl(part, output)
            outputs.add(output)
        }
        return outputs
    }

    private fun writeMeshStl(mesh: PreviewMesh, file: File) {
        val points = mesh.triangles
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.write(ByteArray(80))
            writeLittleInt(out, mesh.triangleCount)
            for (i in points.indices step 9) {
                val ax = points[i + 3] - points[i]; val ay = points[i + 4] - points[i + 1]; val az = points[i + 5] - points[i + 2]
                val bx = points[i + 6] - points[i]; val by = points[i + 7] - points[i + 1]; val bz = points[i + 8] - points[i + 2]
                var nx = ay * bz - az * by
                var ny = az * bx - ax * bz
                var nz = ax * by - ay * bx
                val length = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.000001f)
                nx /= length; ny /= length; nz /= length
                writeLittleFloat(out, nx); writeLittleFloat(out, ny); writeLittleFloat(out, nz)
                for (v in 0..8) writeLittleFloat(out, points[i + v])
                out.writeShort(0)
            }
        }
    }

    private fun createPaintedSupport3mf(mesh: PreviewMesh, supportPaints: Map<Int, Int>): File =
        createPrepared3mf(mesh, supportPaints, emptyList())

    private fun createPrepared3mf(mesh: PreviewMesh, supportPaints: Map<Int, Int>, holes: List<InsertHole>): File {
        if (mesh.triangleCount > 150_000) {
            throw IOException("L'export 3MF préparé est limité à 150 000 triangles pour préserver la mémoire.")
        }
        val paints = supportPaints.filterKeys { it in 0 until mesh.triangleCount }
        if (paints.isEmpty() && holes.isEmpty()) throw IOException("Aucune modification 3D à exporter.")
        if (holes.size > 12) throw IOException("Le nombre de trous dépasse la limite de 12.")
        if (holes.isNotEmpty()) {
            val report = mesh.analyze()
            if (report.boundaryEdges > 0 || report.nonManifoldEdges > 0 ||
                report.degenerateTriangles > 0 || report.volume <= 1e-8) {
                throw IOException("Les trous booléens exigent un maillage fermé et manifold. Répare d'abord le modèle puis réessaie.")
            }
        }
        val cutterMeshes = holes.map { hole ->
            createCylinderTriangles(hole.x, hole.y, hole.diameter * 0.5f,
                mesh.bounds[5] - hole.depth, mesh.bounds[5] + max(0.5f, hole.diameter * 0.1f))
        }
        val xml = StringBuilder(1024 + mesh.triangleCount * 190)
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        xml.append("<model unit=\"millimeter\" xml:lang=\"en-US\" xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\">")
        xml.append("<metadata name=\"Application\">KobraXRemote-1.1.0</metadata><resources>")
        xml.append("<object id=\"1\" type=\"model\"><components>")
        val partCount = 1 + cutterMeshes.size
        for (index in 0 until partCount) {
            xml.append("<component objectid=\"").append(index + 2).append("\"/>")
        }
        xml.append("</components></object>")

        data class VertexKey(val x: Long, val y: Long, val z: Long)
        fun appendMeshObject(objectId: Int, points: FloatArray, paint: Map<Int, Int>?) {
            if (points.isEmpty() || points.size % 9 != 0) throw IOException("Maillage 3MF invalide.")
            val triangleCount = points.size / 9
            val uniqueVertices = FloatArray(points.size)
            val faces = IntArray(triangleCount * 3)
            val indices = HashMap<VertexKey, Int>(triangleCount * 2)
            var vertexCount = 0
            for (triangle in 0 until triangleCount) {
                for (vertex in 0..2) {
                    val offset = triangle * 9 + vertex * 3
                    val x = points[offset]
                    val y = points[offset + 1]
                    val z = points[offset + 2]
                    val key = VertexKey((x * 100000.0).roundToLong(), (y * 100000.0).roundToLong(), (z * 100000.0).roundToLong())
                    val vertexIndex = indices[key] ?: run {
                        val created = vertexCount++
                        uniqueVertices[created * 3] = x
                        uniqueVertices[created * 3 + 1] = y
                        uniqueVertices[created * 3 + 2] = z
                        indices[key] = created
                        created
                    }
                    faces[triangle * 3 + vertex] = vertexIndex
                }
            }
            xml.append("<object id=\"").append(objectId).append("\" type=\"model\"><mesh><vertices>")
            for (vertex in 0 until vertexCount) {
                val p = vertex * 3
                xml.append("<vertex x=\"").append(uniqueVertices[p])
                    .append("\" y=\"").append(uniqueVertices[p + 1])
                    .append("\" z=\"").append(uniqueVertices[p + 2]).append("\"/>")
            }
            xml.append("</vertices><triangles>")
            for (triangle in 0 until triangleCount) {
                val p = triangle * 3
                xml.append("<triangle v1=\"").append(faces[p])
                    .append("\" v2=\"").append(faces[p + 1])
                    .append("\" v3=\"").append(faces[p + 2]).append("\"")
                when (paint?.get(triangle)) {
                    1 -> xml.append(" paint_supports=\"4\"")
                    2 -> xml.append(" paint_supports=\"8\"")
                }
                xml.append("/>")
            }
            xml.append("</triangles></mesh></object>")
        }
        appendMeshObject(2, mesh.triangles, paints)
        for (index in cutterMeshes.indices) appendMeshObject(index + 3, cutterMeshes[index], null)
        xml.append("</resources><build><item objectid=\"1\"/></build></model>")

        val modelSettings = StringBuilder()
        modelSettings.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><config><object id=\"1\">")
        modelSettings.append("<part id=\"2\" subtype=\"normal_part\"/>")
        for (index in cutterMeshes.indices) {
            modelSettings.append("<part id=\"").append(index + 3).append("\" subtype=\"negative_part\"/>")
        }
        modelSettings.append("</object></config>")

        val contentTypes = """<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
 <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
 <Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/>
 <Default Extension="config" ContentType="application/xml"/>
</Types>"""
        val relationships = """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
 <Relationship Target="/3D/3dmodel.model" Id="rel-1" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>
</Relationships>"""
        val file = File(activity.cacheDir, "modele_prepare_${System.currentTimeMillis()}.3mf")
        java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
            fun entry(name: String, value: String) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", contentTypes)
            entry("_rels/.rels", relationships)
            entry("3D/3dmodel.model", xml.toString())
            entry("Metadata/model_settings.config", modelSettings.toString())
        }
        if (file.length() == 0L || file.length() > 200L * 1024 * 1024) {
            file.delete()
            throw IOException("Projet 3MF préparé vide ou supérieur à 200 Mo.")
        }
        return file
    }

    private fun createCylinderTriangles(cx: Float, cy: Float, radius: Float, bottomZ: Float, topZ: Float): FloatArray {
        if (radius <= 0f || topZ <= bottomZ) throw IOException("Dimensions du trou invalides.")
        val segments = 48
        val points = FloatArray(segments * 36)
        var cursor = 0
        fun add(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float) {
            points[cursor++] = ax; points[cursor++] = ay; points[cursor++] = az
            points[cursor++] = bx; points[cursor++] = by; points[cursor++] = bz
            points[cursor++] = cx; points[cursor++] = cy; points[cursor++] = cz
        }
        val bottom = Array(segments) { index ->
            val angle = 2.0 * PI * index / segments
            floatArrayOf(cx + radius * cos(angle).toFloat(), cy + radius * sin(angle).toFloat(), bottomZ)
        }
        val top = Array(segments) { index -> floatArrayOf(bottom[index][0], bottom[index][1], topZ) }
        for (index in 0 until segments) {
            val next = (index + 1) % segments
            val b0 = bottom[index]; val b1 = bottom[next]
            val t0 = top[index]; val t1 = top[next]
            add(b0[0], b0[1], b0[2], b1[0], b1[1], b1[2], t1[0], t1[1], t1[2])
            add(b0[0], b0[1], b0[2], t1[0], t1[1], t1[2], t0[0], t0[1], t0[2])
            add(cx, cy, bottomZ, b1[0], b1[1], b1[2], b0[0], b0[1], b0[2])
            add(cx, cy, topZ, t0[0], t0[1], t0[2], t1[0], t1[1], t1[2])
        }
        return points
    }

    private fun createTransformedStl(): File {
        val transformed = lastPreparedMesh ?: throw IOException("Aperçu préparé indisponible.")
        val paints = HashMap(supportPaintStates)
        if (insertHoles.isNotEmpty()) return createPrepared3mf(transformed, paints, insertHoles.toList())
        if (paints.isNotEmpty()) return createPaintedSupport3mf(transformed, paints)
        val points = transformed.triangles
        val file = File(activity.cacheDir, "modele_prepare_${System.currentTimeMillis()}.stl")
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.write(ByteArray(80))
            writeLittleInt(out, transformed.triangleCount)
            for (i in points.indices step 9) {
                val ax = points[i + 3] - points[i]; val ay = points[i + 4] - points[i + 1]; val az = points[i + 5] - points[i + 2]
                val bx = points[i + 6] - points[i]; val by = points[i + 7] - points[i + 1]; val bz = points[i + 8] - points[i + 2]
                var nx = ay * bz - az * by
                var ny = az * bx - ax * bz
                var nz = ax * by - ay * bx
                val length = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.000001f)
                nx /= length; ny /= length; nz /= length
                writeLittleFloat(out, nx); writeLittleFloat(out, ny); writeLittleFloat(out, nz)
                for (v in 0..8) writeLittleFloat(out, points[i + v])
                out.writeShort(0)
            }
        }
        return file
    }

    private fun writeLittleInt(out: DataOutputStream, value: Int) {
        out.writeByte(value and 255); out.writeByte((value ushr 8) and 255)
        out.writeByte((value ushr 16) and 255); out.writeByte((value ushr 24) and 255)
    }

    private fun writeLittleFloat(out: DataOutputStream, value: Float) =
        writeLittleInt(out, java.lang.Float.floatToIntBits(value))

    private fun loadModel() {
        thread {
            try {
                val model = activity.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = readLimited(input, MAX_PREVIEW_BYTES)
                    if (bytes.isEmpty()) throw IOException("Fichier vide.")
                    when (fileName.substringAfterLast('.', "").lowercase()) {
                        "stl" -> parseStl(bytes)
                        "3mf" -> parse3mf(bytes)
                        else -> throw IOException("Format non pris en charge : utilise STL ou 3MF.")
                    }
                } ?: throw IOException("Impossible de lire le fichier.")

                activity.runOnUiThread {
                    loading.visibility = View.GONE
                    originalModel = model
                    modelReady = true
                    // À l'import : recherche d'une orientation de départ, puis
                    // centrage XY et pose à Z=0 via la case "Poser sur le plateau".
                    alignLargestFace = true
                    selectedFaceNormal = null
                    rotationX = 0f; rotationY = 0f; rotationZ = 0f
                    updateDimensionFields()
                    updateTransformedPreview()
                    val b = (lastPreparedMesh ?: model).bounds
                    info.text = String.format(
                        java.util.Locale.FRANCE,
                        "Dimensions : %.1f × %.1f × %.1f mm\nTriangles : %,d\n%s\nGlisse pour faire pivoter · Pince pour zoomer",
                        b[3] - b[0], b[4] - b[1], b[5] - b[2], model.triangleCount, orientationAnalysisSummary
                    )
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    loading.visibility = View.GONE
                    info.text = "Aperçu indisponible : ${e.message}\nTu peux tout de même continuer vers le tranchage."
                }
            }
        }
    }

    private fun parseStl(bytes: ByteArray): PreviewMesh {
        if (bytes.size >= 84) {
            val count = littleInt(bytes, 80)
            val expected = 84L + count.toLong() * 50L
            if (count in 1..MAX_TRIANGLES && expected == bytes.size.toLong()) {
                val buffer = ByteArrayInputStream(bytes, 84, bytes.size - 84)
                val data = DataInputStream(buffer)
                val coords = FloatArray(count * 9)
                var p = 0
                repeat(count) {
                    repeat(12) { data.readUnsignedByte() }
                    repeat(9) { coords[p++] = java.lang.Float.intBitsToFloat(readLittleInt(data)) }
                    data.readUnsignedShort()
                }
                return PreviewMesh.fromTriangles(coords)
            }
        }

        val text = bytes.toString(Charsets.UTF_8)
        val values = ArrayList<Float>()
        val vertex = Regex("^\\s*vertex\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)\\s+([-+0-9.eE]+)", RegexOption.IGNORE_CASE)
        for (line in text.lineSequence()) {
            val match = vertex.find(line) ?: continue
            for (i in 1..3) values.add(match.groupValues[i].toFloat())
            if (values.size / 9 >= MAX_TRIANGLES) break
        }
        if (values.size < 9 || values.size % 9 != 0) throw IOException("STL ASCII invalide ou sans triangles.")
        return PreviewMesh.fromTriangles(values.toFloatArray())
    }

    private fun parse3mf(bytes: ByteArray): PreviewMesh {
        // Les fichiers 3MF multi-objets (notamment ceux exportés par les slicers)
        // peuvent stocker le maillage dans 3D/Objects/*.model et ne laisser dans
        // 3D/3dmodel.model que des références <components>. On inspecte donc
        // toutes les entrées .model au lieu de supposer que la première contient
        // directement le maillage.
        val zip = ZipInputStream(ByteArrayInputStream(bytes))
        val modelEntries = ArrayList<Pair<String, ByteArray>>()
        var totalModelBytes = 0
        while (true) {
            val entry = zip.nextEntry ?: break
            if (!entry.isDirectory && entry.name.endsWith(".model", true)) {
                val xml = readLimited(zip, MAX_PREVIEW_BYTES)
                totalModelBytes += xml.size
                if (totalModelBytes > MAX_PREVIEW_BYTES) {
                    throw IOException("Données 3MF trop volumineuses pour l'aperçu local (limite 64 Mo).")
                }
                modelEntries.add(entry.name to xml)
            }
        }
        if (modelEntries.isEmpty()) throw IOException("Aucun fichier 3D trouvé dans l'archive 3MF.")

        // Le modèle racine est prioritaire, puis les maillages des objets séparés.
        val orderedEntries = modelEntries.sortedBy {
            if (it.first.equals("3D/3dmodel.model", true)) 0 else 1
        }
        var lastError: Exception? = null
        for ((_, xml) in orderedEntries) {
            try {
                return parse3mfModelXml(xml)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IOException(
            "Maillage 3MF introuvable dans les fichiers de modèle de l'archive.",
            lastError
        )
    }

    private fun parse3mfModelXml(xml: ByteArray): PreviewMesh {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xml), "UTF-8")

        data class MeshObject(val id: String, val vertices: FloatArray, val indices: IntArray)
        data class BuildItem(val id: String, val transform: FloatArray?)
        val objects = ArrayList<MeshObject>()
        val buildItems = ArrayList<BuildItem>()
        var inObject = false
        var inMesh = false
        var inBuild = false
        var objectDepth = -1
        var objectId = ""
        var vertices = ArrayList<Float>()
        var indices = ArrayList<Int>()

        fun attribute(name: String): String? {
            parser.getAttributeValue(null, name)?.let { return it }
            for (i in 0 until parser.attributeCount) {
                if (parser.getAttributeName(i).substringAfter(':') == name) {
                    return parser.getAttributeValue(i)
                }
            }
            return null
        }

        fun parseTransform(value: String?): FloatArray? {
            if (value.isNullOrBlank()) return null
            val parts = value.trim().split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }
            if (parts.size != 12 || parts.any { !it.isFinite() }) return null
            return parts.toFloatArray()
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.substringAfter(':')) {
                    "object" -> if (!inObject) {
                        inObject = true
                        inMesh = false
                        objectDepth = parser.depth
                        objectId = attribute("id") ?: "object_${objects.size}"
                        vertices = ArrayList()
                        indices = ArrayList()
                    }
                    "mesh" -> if (inObject) inMesh = true
                    "vertex" -> if (inObject && inMesh) {
                        if (vertices.size / 3 >= MAX_VERTICES) {
                            throw IOException("Maillage 3MF supérieur à la limite de $MAX_VERTICES sommets.")
                        }
                        val x = attribute("x")?.toFloatOrNull()
                        val y = attribute("y")?.toFloatOrNull()
                        val z = attribute("z")?.toFloatOrNull()
                        if (x != null && y != null && z != null &&
                            x.isFinite() && y.isFinite() && z.isFinite()) {
                            vertices.add(x); vertices.add(y); vertices.add(z)
                        }
                    }
                    "triangle" -> if (inObject && inMesh) {
                        if (indices.size / 3 >= MAX_TRIANGLES) {
                            throw IOException("Maillage 3MF supérieur à la limite de $MAX_TRIANGLES triangles.")
                        }
                        val a = attribute("v1")?.toIntOrNull()
                        val b = attribute("v2")?.toIntOrNull()
                        val c = attribute("v3")?.toIntOrNull()
                        val count = vertices.size / 3
                        if (a != null && b != null && c != null &&
                            a in 0 until count && b in 0 until count && c in 0 until count) {
                            indices.add(a); indices.add(b); indices.add(c)
                        }
                    }
                    "build" -> inBuild = true
                    "item" -> if (inBuild) {
                        val id = attribute("objectid")
                        if (!id.isNullOrBlank()) buildItems.add(BuildItem(id, parseTransform(attribute("transform"))))
                    }
                }
                XmlPullParser.END_TAG -> when (parser.name.substringAfter(':')) {
                    "object" -> if (inObject && parser.depth == objectDepth) {
                        if (vertices.isNotEmpty() && indices.isNotEmpty()) {
                            objects.add(MeshObject(objectId, vertices.toFloatArray(), indices.toIntArray()))
                        }
                        inObject = false
                        inMesh = false
                    }
                    "mesh" -> if (inObject) inMesh = false
                    "build" -> inBuild = false
                }
            }
            event = parser.next()
        }

        if (objects.isEmpty()) throw IOException("Cette entrée 3MF ne contient aucun maillage direct.")
        val byId = objects.associateBy { it.id }
        val selected = if (buildItems.isNotEmpty()) {
            buildItems.mapNotNull { item -> byId[item.id]?.let { it to item.transform } }
                .ifEmpty { objects.map { it to null } }
        } else {
            objects.map { it to null }
        }
        val totalTriangles = selected.sumOf { it.first.indices.size / 3 }
        if (totalTriangles !in 1..MAX_TRIANGLES) {
            throw IOException("Assemblage 3MF supérieur à la limite de $MAX_TRIANGLES triangles.")
        }
        val coords = FloatArray(totalTriangles * 9)
        var out = 0
        for ((mesh, transform) in selected) {
            for (index in mesh.indices) {
                val offset = index * 3
                val x = mesh.vertices[offset]
                val y = mesh.vertices[offset + 1]
                val z = mesh.vertices[offset + 2]
                val tx = if (transform == null) x else
                    transform[0] * x + transform[1] * y + transform[2] * z + transform[9]
                val ty = if (transform == null) y else
                    transform[3] * x + transform[4] * y + transform[5] * z + transform[10]
                val tz = if (transform == null) z else
                    transform[6] * x + transform[7] * y + transform[8] * z + transform[11]
                if (!tx.isFinite() || !ty.isFinite() || !tz.isFinite()) {
                    throw IOException("Transformation 3MF non finie ou invalide.")
                }
                coords[out++] = tx
                coords[out++] = ty
                coords[out++] = tz
            }
        }
        return PreviewMesh.fromTriangles(coords)
    }

    private fun readLimited(input: java.io.InputStream, limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) throw IOException("Fichier trop volumineux pour l'aperçu local (limite 64 Mo). Le tranchage reste possible.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun littleInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 255) or
            ((bytes[offset + 1].toInt() and 255) shl 8) or
            ((bytes[offset + 2].toInt() and 255) shl 16) or
            ((bytes[offset + 3].toInt() and 255) shl 24)

    private fun readLittleInt(input: DataInputStream): Int {
        val a = input.readUnsignedByte()
        val b = input.readUnsignedByte()
        val c = input.readUnsignedByte()
        val d = input.readUnsignedByte()
        return a or (b shl 8) or (c shl 16) or (d shl 24)
    }

    companion object {
        private const val MAX_TRIANGLES = 100_000
        private const val MAX_VERTICES = MAX_TRIANGLES * 3
        private const val MAX_PREVIEW_BYTES = 64 * 1024 * 1024
    }
}

private data class MeshReport(
    val surface: Double,
    val volume: Double,
    val boundaryEdges: Int,
    val nonManifoldEdges: Int,
    val degenerateTriangles: Int,
    val duplicateTriangles: Int,
    val overhangTriangles: Int
)

private data class PreviewMesh(
    val triangles: FloatArray,
    val bounds: FloatArray,
    val triangleCount: Int
) {
    companion object {
        fun fromTriangles(points: FloatArray): PreviewMesh {
            if (points.size < 9 || points.size % 9 != 0) throw IOException("Maillage invalide.")
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            for (i in points.indices step 3) {
                val x = points[i]; val y = points[i + 1]; val z = points[i + 2]
                if (!x.isFinite() || !y.isFinite() || !z.isFinite()) throw IOException("Coordonnées 3D invalides.")
                minX = min(minX, x); minY = min(minY, y); minZ = min(minZ, z)
                maxX = max(maxX, x); maxY = max(maxY, y); maxZ = max(maxZ, z)
            }
            if (max(maxX - minX, max(maxY - minY, maxZ - minZ)) <= 0f) throw IOException("Modèle sans volume.")
            return PreviewMesh(points, floatArrayOf(minX, minY, minZ, maxX, maxY, maxZ), points.size / 9)
        }
    }

    fun clippedAtZ(height: Float, keepAbove: Boolean): PreviewMesh = clippedAtAxis(2, height, keepAbove)

    fun clippedAtAxis(axis: Int, plane: Float, keepPositive: Boolean): PreviewMesh {
        if (axis !in 0..2) throw IOException("Axe de découpe invalide.")
        val output = ArrayList<Float>(triangles.size)
        data class P(val x: Float, val y: Float, val z: Float) {
            fun coordinate() = when (axis) { 0 -> x; 1 -> y; else -> z }
        }
        fun inside(p: P) = if (keepPositive) p.coordinate() >= plane else p.coordinate() <= plane
        fun intersect(a: P, b: P): P {
            val delta = b.coordinate() - a.coordinate()
            val t = if (kotlin.math.abs(delta) < 1e-9f) 0f else ((plane - a.coordinate()) / delta).coerceIn(0f, 1f)
            val x = a.x + (b.x - a.x) * t
            val y = a.y + (b.y - a.y) * t
            val z = a.z + (b.z - a.z) * t
            return when (axis) { 0 -> P(plane, y, z); 1 -> P(x, plane, z); else -> P(x, y, plane) }
        }
        for (i in triangles.indices step 9) {
            val polygon = listOf(P(triangles[i], triangles[i+1], triangles[i+2]), P(triangles[i+3], triangles[i+4], triangles[i+5]), P(triangles[i+6], triangles[i+7], triangles[i+8]))
            val clipped = ArrayList<P>(4)
            var previous = polygon.last()
            var previousInside = inside(previous)
            for (current in polygon) {
                val currentInside = inside(current)
                if (currentInside != previousInside) clipped.add(intersect(previous, current))
                if (currentInside) clipped.add(current)
                previous = current
                previousInside = currentInside
            }
            if (clipped.size >= 3) for (j in 1 until clipped.size - 1) {
                val a = clipped[0]; val b = clipped[j]; val d = clipped[j + 1]
                output.add(a.x); output.add(a.y); output.add(a.z)
                output.add(b.x); output.add(b.y); output.add(b.z)
                output.add(d.x); output.add(d.y); output.add(d.z)
            }
        }
        if (output.isEmpty()) throw IOException("La découpe ne conserve aucun triangle. Choisis une autre position.")
        return fromTriangles(output.toFloatArray())
    }

    fun clippedByPlane(nx: Float, ny: Float, nz: Float, offset: Float, keepPositive: Boolean): PreviewMesh {
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (!length.isFinite() || length < 1e-6f || !offset.isFinite()) {
            throw IOException("Normale ou décalage du plan personnalisé invalide.")
        }
        val ux = nx / length
        val uy = ny / length
        val uz = nz / length
        val d = offset / length
        data class P(val x: Float, val y: Float, val z: Float) {
            fun distance() = ux * x + uy * y + uz * z - d
        }
        fun inside(point: P): Boolean {
            val value = point.distance()
            return if (keepPositive) value >= -1e-6f else value <= 1e-6f
        }
        fun intersect(a: P, b: P): P {
            val da = a.distance()
            val db = b.distance()
            val denominator = da - db
            val t = if (kotlin.math.abs(denominator) < 1e-9f) 0f else (da / denominator).coerceIn(0f, 1f)
            return P(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)
        }
        val output = ArrayList<Float>(triangles.size)
        for (i in triangles.indices step 9) {
            val polygon = listOf(
                P(triangles[i], triangles[i + 1], triangles[i + 2]),
                P(triangles[i + 3], triangles[i + 4], triangles[i + 5]),
                P(triangles[i + 6], triangles[i + 7], triangles[i + 8])
            )
            val clipped = ArrayList<P>(4)
            var previous = polygon.last()
            var previousInside = inside(previous)
            for (current in polygon) {
                val currentInside = inside(current)
                if (currentInside != previousInside) clipped.add(intersect(previous, current))
                if (currentInside) clipped.add(current)
                previous = current
                previousInside = currentInside
            }
            if (clipped.size >= 3) {
                for (j in 1 until clipped.size - 1) {
                    val a = clipped[0]; val b = clipped[j]; val c = clipped[j + 1]
                    output.add(a.x); output.add(a.y); output.add(a.z)
                    output.add(b.x); output.add(b.y); output.add(b.z)
                    output.add(c.x); output.add(c.y); output.add(c.z)
                }
            }
        }
        if (output.isEmpty()) throw IOException("Le plan personnalisé ne conserve aucun triangle.")
        return fromTriangles(output.toFloatArray())
    }

    /**
     * Dispose les exemplaires en grille compacte, centrée sur le plateau.
     * Cherche d'abord une grille qui tient dans le plateau Kobra X (260 × 260 mm).
     */
    fun duplicated(count: Int): PreviewMesh {
        if (count <= 1) return this
        if (count !in 1..5 || triangleCount.toLong() * count > 500_000L) {
            throw IOException("Trop de triangles pour dupliquer ce modèle en toute sécurité.")
        }
        val width = (bounds[3] - bounds[0]).coerceAtLeast(0.1f)
        val depth = (bounds[4] - bounds[1]).coerceAtLeast(0.1f)
        val gap = max(3f, max(width, depth) * 0.05f)
        var bestColumns = 1
        var bestRows = count
        var bestScore = Float.MAX_VALUE
        for (columns in 1..count) {
            val rows = (count + columns - 1) / columns
            val totalX = columns * width + (columns - 1) * gap
            val totalY = rows * depth + (rows - 1) * gap
            val overflowX = max(0f, totalX - 260f)
            val overflowY = max(0f, totalY - 260f)
            val score = if (overflowX == 0f && overflowY == 0f) {
                totalX * totalY
            } else {
                1_000_000f + overflowX * overflowX + overflowY * overflowY + totalX * totalY * 0.001f
            }
            if (score < bestScore) {
                bestScore = score
                bestColumns = columns
                bestRows = rows
            }
        }
        val stepX = width + gap
        val stepY = depth + gap
        val totalX = bestColumns * width + (bestColumns - 1) * gap
        val totalY = bestRows * depth + (bestRows - 1) * gap
        val combined = FloatArray(triangles.size * count)
        for (copy in 0 until count) {
            val row = copy / bestColumns
            val column = copy % bestColumns
            val shiftX = -totalX * 0.5f + width * 0.5f + column * stepX
            val shiftY = totalY * 0.5f - depth * 0.5f - row * stepY
            val destination = copy * triangles.size
            for (i in triangles.indices step 3) {
                combined[destination + i] = triangles[i] + shiftX
                combined[destination + i + 1] = triangles[i + 1] + shiftY
                combined[destination + i + 2] = triangles[i + 2]
            }
        }
        return fromTriangles(combined)
    }

    fun analyze(): MeshReport {
        val edges = HashMap<String, Int>()
        val trianglesSeen = HashSet<String>()
        var degenerate = 0
        var duplicate = 0
        var overhang = 0
        var surface = 0.0
        var signedVolume = 0.0
        fun vertex(i: Int): String = (triangles[i] * 10000f).toLong().toString() + "," +
            (triangles[i + 1] * 10000f).toLong() + "," + (triangles[i + 2] * 10000f).toLong()
        fun edge(a: String, b: String) = if (a < b) a + "|" + b else b + "|" + a
        for (i in triangles.indices step 9) {
            val ax=triangles[i]; val ay=triangles[i+1]; val az=triangles[i+2]
            val bx=triangles[i+3]; val by=triangles[i+4]; val bz=triangles[i+5]
            val cx=triangles[i+6]; val cy=triangles[i+7]; val cz=triangles[i+8]
            val ux=bx-ax; val uy=by-ay; val uz=bz-az
            val vx=cx-ax; val vy=cy-ay; val vz=cz-az
            val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
            val area2=sqrt((nx*nx+ny*ny+nz*nz).toDouble())
            if (area2 > 1e-8 && nz / area2 < -0.5) overhang++
            if (area2 < 1e-8) degenerate++
            surface += area2 * 0.5
            signedVolume += (ax.toDouble()*(by*cz-bz*cy) + ay.toDouble()*(bz*cx-bx*cz) + az.toDouble()*(bx*cy-by*cx)) / 6.0
            val va=vertex(i); val vb=vertex(i+3); val vc=vertex(i+6)
            if (!trianglesSeen.add(listOf(va,vb,vc).sorted().joinToString(";"))) duplicate++
            listOf(edge(va,vb),edge(vb,vc),edge(vc,va)).forEach { edges[it]=(edges[it]?:0)+1 }
        }
        return MeshReport(surface, kotlin.math.abs(signedVolume), edges.values.count { it == 1 },
            edges.values.count { it > 2 }, degenerate, duplicate, overhang)
    }

    fun repaired(): PreviewMesh {
        val kept = ArrayList<Float>(triangles.size)
        val seen = HashSet<String>()
        for (i in triangles.indices step 9) {
            val ax=triangles[i]; val ay=triangles[i+1]; val az=triangles[i+2]
            val bx=triangles[i+3]; val by=triangles[i+4]; val bz=triangles[i+5]
            val cx=triangles[i+6]; val cy=triangles[i+7]; val cz=triangles[i+8]
            val ux=bx-ax; val uy=by-ay; val uz=bz-az
            val vx=cx-ax; val vy=cy-ay; val vz=cz-az
            val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
            if (nx*nx+ny*ny+nz*nz < 1e-16f) continue
            fun key(x: Float,y: Float,z: Float) = (x*10000f).toLong().toString() + "," + (y*10000f).toLong() + "," + (z*10000f).toLong()
            val signature=listOf(key(ax,ay,az),key(bx,by,bz),key(cx,cy,cz)).sorted().joinToString(";")
            if (!seen.add(signature)) continue
            for (j in 0..8) kept.add(triangles[i+j])
        }
        if (kept.isEmpty()) throw IOException("La réparation supprimerait tout le maillage.")
        return fromTriangles(kept.toFloatArray())
    }

    fun alignedToNormal(normalX: Float, normalY: Float, normalZ: Float, offsetX: Float, offsetY: Float, offsetZ: Float): PreviewMesh {
        var nx = normalX; var ny = normalY; var nz = normalZ
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (length <= 1e-8f) return this
        nx /= length; ny /= length; nz /= length
        var axisX = ny; var axisY = -nx
        val axisLength = sqrt(axisX * axisX + axisY * axisY)
        val angle = kotlin.math.acos(nz.coerceIn(-1f, 1f))
        if (axisLength > 1e-6f) { axisX /= axisLength; axisY /= axisLength } else { axisX = 1f; axisY = 0f }
        val cosine = cos(angle); val sine = sin(angle)
        val cx = (bounds[0] + bounds[3]) * 0.5f
        val cy = (bounds[1] + bounds[4]) * 0.5f
        val cz = (bounds[2] + bounds[5]) * 0.5f
        val rotated = triangles.copyOf()
        for (i in rotated.indices step 3) {
            val x = rotated[i] - cx; val y = rotated[i + 1] - cy; val z = rotated[i + 2] - cz
            val dot = axisX * x + axisY * y
            val crossX = axisY * z; val crossY = -axisX * z; val crossZ = axisX * y - axisY * x
            rotated[i] = x * cosine + crossX * sine + axisX * dot * (1f - cosine)
            rotated[i + 1] = y * cosine + crossY * sine + axisY * dot * (1f - cosine)
            rotated[i + 2] = z * cosine + crossZ * sine
        }
        val rotatedMesh = fromTriangles(rotated)
        val centerX = (rotatedMesh.bounds[0] + rotatedMesh.bounds[3]) * 0.5f
        val centerY = (rotatedMesh.bounds[1] + rotatedMesh.bounds[4]) * 0.5f
        val minZ = rotatedMesh.bounds[2]
        val placed = rotatedMesh.triangles.copyOf()
        for (i in placed.indices step 3) {
            placed[i] = placed[i] - centerX + offsetX
            placed[i + 1] = placed[i + 1] - centerY + offsetY
            placed[i + 2] = placed[i + 2] - minZ + offsetZ
        }
        return fromTriangles(placed)
    }

    /**
     * Recherche d'orientation multi-critères à partir de la géométrie complète.
     * Les normales sont regroupées par direction, puis chaque orientation candidate
     * est évaluée sur l'ensemble du maillage (surface réellement au contact, surplombs,
     * encombrement XY et hauteur). Ce n'est pas une simple sélection du plus grand triangle.
     */
    fun bestPrintOrientation(offsetX: Float, offsetY: Float, offsetZ: Float): Pair<PreviewMesh, String> {
        data class NormalBin(var x: Double = 0.0, var y: Double = 0.0, var z: Double = 0.0, var area: Double = 0.0)
        data class Candidate(val x: Float, val y: Float, val z: Float, val area: Double)
        val bins = HashMap<String, NormalBin>()
        var totalSurface = 0.0
        for (i in triangles.indices step 9) {
            val ax = triangles[i]; val ay = triangles[i + 1]; val az = triangles[i + 2]
            val ux = triangles[i + 3] - ax; val uy = triangles[i + 4] - ay; val uz = triangles[i + 5] - az
            val vx = triangles[i + 6] - ax; val vy = triangles[i + 7] - ay; val vz = triangles[i + 8] - az
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val area2 = sqrt((nx * nx + ny * ny + nz * nz).toDouble())
            if (area2 <= 1e-8) continue
            val area = area2 * 0.5
            totalSurface += area
            nx /= area2.toFloat(); ny /= area2.toFloat(); nz /= area2.toFloat()
            // Une normale et son opposée décrivent la même possibilité de pose.
            if (nz < -1e-5f || (kotlin.math.abs(nz) <= 1e-5f && (ny < -1e-5f || (kotlin.math.abs(ny) <= 1e-5f && nx < 0f)))) {
                nx = -nx; ny = -ny; nz = -nz
            }
            val qx = (nx * 12f).roundToLong()
            val qy = (ny * 12f).roundToLong()
            val qz = (nz * 12f).roundToLong()
            val bin = bins.getOrPut("$qx,$qy,$qz") { NormalBin() }
            bin.x += nx * area; bin.y += ny * area; bin.z += nz * area; bin.area += area
        }
        if (bins.isEmpty()) throw IOException("Aucune surface exploitable pour calculer une orientation.")
        val candidates = bins.values.mapNotNull { bin ->
            val length = sqrt(bin.x * bin.x + bin.y * bin.y + bin.z * bin.z)
            if (length <= 1e-9) null else Candidate((bin.x / length).toFloat(), (bin.y / length).toFloat(), (bin.z / length).toFloat(), bin.area)
        }.sortedByDescending { it.area }.take(18).flatMap { listOf(it, Candidate(-it.x, -it.y, -it.z, it.area)) }

        val cx = (bounds[0] + bounds[3]) * 0.5f
        val cy = (bounds[1] + bounds[4]) * 0.5f
        val cz = (bounds[2] + bounds[5]) * 0.5f
        data class Evaluation(val candidate: Candidate, val score: Double, val contact: Double, val overhang: Double, val width: Double, val depth: Double, val height: Double)
        fun evaluate(candidate: Candidate): Evaluation {
            val nx = candidate.x; val ny = candidate.y; val nz = candidate.z
            var ax = ny; var ay = -nx
            val axisLength = sqrt(ax * ax + ay * ay)
            val angle = kotlin.math.acos(nz.coerceIn(-1f, 1f))
            if (axisLength > 1e-6f) { ax /= axisLength; ay /= axisLength } else { ax = 1f; ay = 0f }
            val c = cos(angle); val sn = sin(angle)
            fun rotatedZ(x: Float, y: Float, z: Float): Float {
                val px = x - cx; val py = y - cy; val pz = z - cz
                val dot = ax * px + ay * py
                val crossZ = ax * py - ay * px
                return sn * crossZ + c * pz + cz
            }
            var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
            for (i in triangles.indices step 3) {
                val x = triangles[i] - cx; val y = triangles[i + 1] - cy; val z = triangles[i + 2] - cz
                val dot = ax * x + ay * y
                val rx = x * c + (ay * z) * sn + ax * dot * (1f - c) + cx
                val ry = y * c - (ax * z) * sn + ay * dot * (1f - c) + cy
                val rz = rotatedZ(triangles[i], triangles[i + 1], triangles[i + 2])
                minX = min(minX, rx); maxX = max(maxX, rx)
                minY = min(minY, ry); maxY = max(maxY, ry)
                minZ = min(minZ, rz); maxZ = max(maxZ, rz)
            }
            var contact = 0.0
            var overhang = 0.0
            val tolerance = max(0.03f, (bounds[5] - bounds[2]) * 0.0005f)
            for (i in triangles.indices step 9) {
                val z0 = rotatedZ(triangles[i], triangles[i + 1], triangles[i + 2])
                val z1 = rotatedZ(triangles[i + 3], triangles[i + 4], triangles[i + 5])
                val z2 = rotatedZ(triangles[i + 6], triangles[i + 7], triangles[i + 8])
                val ux = triangles[i + 3] - triangles[i]; val uy = triangles[i + 4] - triangles[i + 1]; val uz = triangles[i + 5] - triangles[i + 2]
                val vx = triangles[i + 6] - triangles[i]; val vy = triangles[i + 7] - triangles[i + 1]; val vz = triangles[i + 8] - triangles[i + 2]
                val tx = uy * vz - uz * vy; val ty = uz * vx - ux * vz; val tz = ux * vy - uy * vx
                val area = sqrt((tx * tx + ty * ty + tz * tz).toDouble()) * 0.5
                if (area <= 1e-10) continue
                if (z0 <= minZ + tolerance && z1 <= minZ + tolerance && z2 <= minZ + tolerance) contact += area
                val normalZ = (tz * c + sn * (ax * ty - ay * tx)).toDouble() / (2.0 * area)
                if (normalZ < -0.5) overhang += area
            }
            val width = (maxX - minX).toDouble().coerceAtLeast(0.01)
            val depth = (maxY - minY).toDouble().coerceAtLeast(0.01)
            val height = (maxZ - minZ).toDouble().coerceAtLeast(0.01)
            val contactRatio = (contact / totalSurface.coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
            val overhangRatio = (overhang / totalSurface.coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
            val footprintPenalty = (width * depth / (260.0 * 260.0)).coerceAtMost(2.0)
            val heightPenalty = (height / 260.0).coerceAtMost(2.0)
            val score = contactRatio * 6.0 - overhangRatio * 2.2 - footprintPenalty * 0.7 - heightPenalty * 0.35
            return Evaluation(candidate, score, contact, overhang, width, depth, height)
        }
        val best = candidates.map { evaluate(it) }.maxByOrNull { it.score }
            ?: throw IOException("Impossible d'évaluer les orientations du modèle.")
        val mesh = alignedToNormal(best.candidate.x, best.candidate.y, best.candidate.z, offsetX, offsetY, offsetZ)
        val contactPercent = if (totalSurface > 0.0) best.contact / totalSurface * 100.0 else 0.0
        val overhangPercent = if (totalSurface > 0.0) best.overhang / totalSurface * 100.0 else 0.0
        val details = String.format(java.util.Locale.FRANCE,
            "Analyse de %d triangles · %d orientations candidates · contact géométrique %.1f %% · surplombs estimés %.1f %% · empreinte %.1f × %.1f mm · hauteur %.1f mm",
            triangleCount, candidates.size, contactPercent, overhangPercent, best.width, best.depth, best.height)
        return mesh to details
    }

    fun alignedToLargestFace(offsetX: Float, offsetY: Float, offsetZ: Float): PreviewMesh {
        var bestArea = 0f
        var nx = 0f; var ny = 0f; var nz = 1f
        for (i in triangles.indices step 9) {
            val ux = triangles[i + 3] - triangles[i]
            val uy = triangles[i + 4] - triangles[i + 1]
            val uz = triangles[i + 5] - triangles[i + 2]
            val vx = triangles[i + 6] - triangles[i]
            val vy = triangles[i + 7] - triangles[i + 1]
            val vz = triangles[i + 8] - triangles[i + 2]
            val tx = uy * vz - uz * vy
            val ty = uz * vx - ux * vz
            val tz = ux * vy - uy * vx
            val area = sqrt(tx * tx + ty * ty + tz * tz)
            if (area > bestArea) { bestArea = area; nx = tx / area; ny = ty / area; nz = tz / area }
        }
        if (bestArea <= 1e-8f) return this
        if (nz < 0f) { nx = -nx; ny = -ny; nz = -nz }
        var axisX = ny
        var axisY = -nx
        val axisZ = 0f
        val axisLength = sqrt(axisX * axisX + axisY * axisY)
        val angle = kotlin.math.acos(nz.coerceIn(-1f, 1f))
        if (axisLength > 1e-6f) { axisX /= axisLength; axisY /= axisLength }
        else { axisX = 1f; axisY = 0f }
        val cosine = cos(angle)
        val sine = sin(angle)
        val cx = (bounds[0] + bounds[3]) * 0.5f
        val cy = (bounds[1] + bounds[4]) * 0.5f
        val cz = (bounds[2] + bounds[5]) * 0.5f
        val rotated = triangles.copyOf()
        for (i in rotated.indices step 3) {
            val x = rotated[i] - cx; val y = rotated[i + 1] - cy; val z = rotated[i + 2] - cz
            val dot = axisX * x + axisY * y
            val crossX = axisY * z
            val crossY = -axisX * z
            val crossZ = axisX * y - axisY * x
            rotated[i] = x * cosine + crossX * sine + axisX * dot * (1f - cosine)
            rotated[i + 1] = y * cosine + crossY * sine + axisY * dot * (1f - cosine)
            rotated[i + 2] = z * cosine + crossZ * sine
        }
        val rotatedMesh = fromTriangles(rotated)
        val centerX = (rotatedMesh.bounds[0] + rotatedMesh.bounds[3]) * 0.5f
        val centerY = (rotatedMesh.bounds[1] + rotatedMesh.bounds[4]) * 0.5f
        val minZ = rotatedMesh.bounds[2]
        val placed = rotatedMesh.triangles.copyOf()
        for (i in placed.indices step 3) {
            placed[i] = placed[i] - centerX + offsetX
            placed[i + 1] = placed[i + 1] - centerY + offsetY
            placed[i + 2] = placed[i + 2] - minZ + offsetZ
        }
        return fromTriangles(placed)
    }

    fun transformed(
        sx: Float, sy: Float, sz: Float,
        rx: Float, ry: Float, rz: Float,
        placeOnBed: Boolean,
        offsetX: Float = 0f, offsetY: Float = 0f, offsetZ: Float = 0f,
        mirrorX: Boolean = false, mirrorY: Boolean = false, mirrorZ: Boolean = false
    ): PreviewMesh {
        val b = bounds
        val cx = (b[0] + b[3]) * 0.5f
        val cy = (b[1] + b[4]) * 0.5f
        val cz = (b[2] + b[5]) * 0.5f
        val ax = rx * PI.toFloat() / 180f
        val ay = ry * PI.toFloat() / 180f
        val az = rz * PI.toFloat() / 180f
        val cX = cos(ax); val sX = sin(ax)
        val cY = cos(ay); val sY = sin(ay)
        val cZ = cos(az); val sZ = sin(az)
        val result = triangles.copyOf()
        for (i in result.indices step 3) {
            var x = (result[i] - cx) * sx * (if (mirrorX) -1f else 1f)
            var y = (result[i + 1] - cy) * sy * (if (mirrorY) -1f else 1f)
            var z = (result[i + 2] - cz) * sz * (if (mirrorZ) -1f else 1f)
            val y1 = y * cX - z * sX
            val z1 = y * sX + z * cX
            y = y1; z = z1
            val x2 = x * cY + z * sY
            val z2 = -x * sY + z * cY
            x = x2; z = z2
            val x3 = x * cZ - y * sZ
            val y3 = x * sZ + y * cZ
            x = x3; y = y3
            result[i] = x; result[i + 1] = y; result[i + 2] = z
        }
        // Une réflexion inverse l'orientation des faces : inverser l'ordre des sommets
        // conserve des normales cohérentes dans le STL exporté.
        if (mirrorX xor mirrorY xor mirrorZ) {
            for (i in result.indices step 9) {
                for (axis in 0..2) {
                    val second = i + 3 + axis
                    val third = i + 6 + axis
                    val value = result[second]
                    result[second] = result[third]
                    result[third] = value
                }
            }
        }
        var mesh = fromTriangles(result)
        if (placeOnBed) {
            val mb = mesh.bounds
            val centerX = (mb[0] + mb[3]) * 0.5f
            val centerY = (mb[1] + mb[4]) * 0.5f
            val minZ = mb[2]
            val placed = mesh.triangles.copyOf()
            for (i in placed.indices step 3) {
                placed[i] -= centerX
                placed[i + 1] -= centerY
                placed[i + 2] -= minZ
            }
            mesh = fromTriangles(placed)
        }
        if (offsetX != 0f || offsetY != 0f || offsetZ != 0f) {
            val moved = mesh.triangles.copyOf()
            for (i in moved.indices step 3) {
                moved[i] += offsetX
                moved[i + 1] += offsetY
                moved[i + 2] += offsetZ
            }
            mesh = fromTriangles(moved)
        }
        return mesh
    }
}

private class ModelPreviewView(activity: Activity) : GLSurfaceView(activity), GLSurfaceView.Renderer {
    @Volatile private var mesh: PreviewMesh? = null
    @Volatile private var yaw = -0.65f
    @Volatile private var pitch = 0.55f
    @Volatile private var zoom = 1f
    @Volatile private var transparent = false
    @Volatile private var axesVisible = true
    @Volatile private var measurementMode = false
    @Volatile private var measurementCallback: ((FloatArray) -> Unit)? = null
    private var faceSelectionMode = false
    @Volatile private var faceSelectionCallback: ((FloatArray) -> Unit)? = null
    @Volatile private var supportPaintMode = false
    @Volatile private var supportPaintCallback: ((Int) -> Unit)? = null
    @Volatile private var lastPickedTriangleIndex = -1
    @Volatile private var paintedSupportStates: Map<Int, Int> = emptyMap()
    private var paintEnforcerBufferId = 0
    private var paintBlockerBufferId = 0
    private var paintEnforcerVertexCount = 0
    private var paintBlockerVertexCount = 0
    private val pickLock = Any()
    private val pickMvp = FloatArray(16)
    @Volatile private var pickWidth = 1
    @Volatile private var pickHeight = 1
    private var downX = 0f
    private var downY = 0f
    private var touchMoved = false
    private var axesBufferId = 0
    private var lastX = 0f
    private var lastY = 0f

    private var program = 0
    private var positionHandle = 0
    private var normalHandle = 0
    private var mvpHandle = 0
    private var alphaHandle = 0
    private var colorHandle = 0
    private var vertexBufferId = 0
    private var vertexCount = 0
    private var aspect = 1f

    private val projection = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val modelView = FloatArray(16)
    private val mvp = FloatArray(16)

    private val scaleDetector = ScaleGestureDetector(activity,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(0.35f, 5f)
                requestRender()
                return true
            }
        })

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true
    }

    fun setTransparent(value: Boolean) {
        transparent = value
        requestRender()
    }

    fun setAxesVisible(value: Boolean) {
        axesVisible = value
        requestRender()
    }

    fun isMeasureMode(): Boolean = measurementMode

    fun setMeasureMode(enabled: Boolean, callback: (FloatArray) -> Unit) {
        measurementMode = enabled
        measurementCallback = if (enabled) callback else null
    }

    fun isFaceSelectionMode(): Boolean = faceSelectionMode

    fun setFaceSelectionMode(enabled: Boolean, callback: (FloatArray) -> Unit) {
        faceSelectionMode = enabled
        faceSelectionCallback = if (enabled) callback else null
    }

    fun setSupportPaintMode(enabled: Boolean, callback: ((Int) -> Unit)?) {
        supportPaintMode = enabled
        supportPaintCallback = if (enabled) callback else null
    }

    fun setPaintedSupportTriangles(states: Map<Int, Int>) {
        paintedSupportStates = HashMap(states)
        queueEvent { uploadPaintedSupportBuffers() }
        requestRender()
    }

    private fun pickNearestVertex(screenX: Float, screenY: Float): FloatArray? {
        lastPickedTriangleIndex = -1
        val current = mesh ?: return null
        val matrix = FloatArray(16)
        val width: Int
        val height: Int
        synchronized(pickLock) {
            System.arraycopy(pickMvp, 0, matrix, 0, 16)
            width = pickWidth
            height = pickHeight
        }
        if (width <= 1 || height <= 1) return null
        // Ray casting on the actual triangles gives a true surface point instead of
        // snapping the measurement to a nearby mesh vertex.
        val inverse = FloatArray(16)
        if (Matrix.invertM(inverse, 0, matrix, 0)) {
            val ndcX = 2f * screenX / width - 1f
            val ndcY = 1f - 2f * screenY / height
            fun unproject(z: Float): FloatArray? {
                val input = floatArrayOf(ndcX, ndcY, z, 1f)
                val output = FloatArray(4)
                Matrix.multiplyMV(output, 0, inverse, 0, input, 0)
                if (kotlin.math.abs(output[3]) < 1e-7f) return null
                val w = output[3]
                return floatArrayOf(output[0] / w, output[1] / w, output[2] / w)
            }
            val near = unproject(-1f)
            val far = unproject(1f)
            if (near != null && far != null) {
                val direction = floatArrayOf(far[0] - near[0], far[1] - near[1], far[2] - near[2])
                val b = current.bounds
                val centerX = (b[0] + b[3]) * 0.5f
                val centerY = (b[1] + b[4]) * 0.5f
                val centerZ = (b[2] + b[5]) * 0.5f
                val extent = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(0.001f)
                val normalize = 1.65f / extent
                val coords = current.triangles
                var bestT = Float.POSITIVE_INFINITY
                var bestTriangleIndex = -1
                var hitX = 0f; var hitY = 0f; var hitZ = 0f
                for (i in coords.indices step 9) {
                    val ax=(coords[i]-centerX)*normalize; val ay=(coords[i+1]-centerY)*normalize; val az=(coords[i+2]-centerZ)*normalize
                    val e1x=(coords[i+3]-centerX)*normalize-ax; val e1y=(coords[i+4]-centerY)*normalize-ay; val e1z=(coords[i+5]-centerZ)*normalize-az
                    val e2x=(coords[i+6]-centerX)*normalize-ax; val e2y=(coords[i+7]-centerY)*normalize-ay; val e2z=(coords[i+8]-centerZ)*normalize-az
                    val hx=direction[1]*e2z-direction[2]*e2y
                    val hy=direction[2]*e2x-direction[0]*e2z
                    val hz=direction[0]*e2y-direction[1]*e2x
                    val determinant=e1x*hx+e1y*hy+e1z*hz
                    if (kotlin.math.abs(determinant)<1e-8f) continue
                    val invDet=1f/determinant
                    val sx=near[0]-ax; val sy=near[1]-ay; val sz=near[2]-az
                    val u=(sx*hx+sy*hy+sz*hz)*invDet
                    if (u<0f || u>1f) continue
                    val qx=sy*e1z-sz*e1y
                    val qy=sz*e1x-sx*e1z
                    val qz=sx*e1y-sy*e1x
                    val v=(direction[0]*qx+direction[1]*qy+direction[2]*qz)*invDet
                    if (v<0f || u+v>1f) continue
                    val t=(e2x*qx+e2y*qy+e2z*qz)*invDet
                    if (t<=0f || t>=bestT) continue
                    bestT=t
                    bestTriangleIndex = i / 9
                    hitX=(ax+u*e1x+v*e2x)/normalize+centerX
                    hitY=(ay+u*e1y+v*e2y)/normalize+centerY
                    hitZ=(az+u*e1z+v*e2z)/normalize+centerZ
                }
                if (bestT.isFinite()) {
                    lastPickedTriangleIndex = bestTriangleIndex
                    return floatArrayOf(hitX, hitY, hitZ)
                }
            }
        }
        val b = current.bounds
        val cx = (b[0] + b[3]) * 0.5f
        val cy = (b[1] + b[4]) * 0.5f
        val cz = (b[2] + b[5]) * 0.5f
        val extent = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(0.001f)
        val normalize = 1.65f / extent
        // Entrée et sortie distinctes : multiplyMV ne doit pas écraser le vecteur source.
        val input = FloatArray(4)
        val clip = FloatArray(4)
        var bestDistance = Float.MAX_VALUE
        var bestDepth = Float.MAX_VALUE
        var bestX = 0f
        var bestY = 0f
        var bestZ = 0f
        var found = false
        val coords = current.triangles
        for (i in coords.indices step 3) {
            input[0] = (coords[i] - cx) * normalize
            input[1] = (coords[i + 1] - cy) * normalize
            input[2] = (coords[i + 2] - cz) * normalize
            input[3] = 1f
            Matrix.multiplyMV(clip, 0, matrix, 0, input, 0)
            val w = clip[3]
            if (w <= 0.0001f) continue
            val ndcX = clip[0] / w
            val ndcY = clip[1] / w
            val ndcZ = clip[2] / w
            if (ndcZ !in -1f..1f) continue
            val px = (ndcX + 1f) * 0.5f * width
            val py = (1f - ndcY) * 0.5f * height
            val dx = px - screenX
            val dy = py - screenY
            val distance = dx * dx + dy * dy
            // Priorité au sommet le plus proche à l'écran ; la profondeur départage les quasi-égalités.
            if (distance < bestDistance - 0.01f ||
                (kotlin.math.abs(distance - bestDistance) <= 0.01f && ndcZ < bestDepth)) {
                bestDistance = distance
                bestDepth = ndcZ
                bestX = coords[i]
                bestY = coords[i + 1]
                bestZ = coords[i + 2]
                found = true
            }
        }
        val threshold = 36f * resources.displayMetrics.density
        return if (found && bestDistance <= threshold * threshold) {
            floatArrayOf(bestX, bestY, bestZ)
        } else null
    }

    private fun pickNearestTriangleIndex(screenX: Float, screenY: Float): Int? {
        pickNearestVertex(screenX, screenY) ?: return null
        return lastPickedTriangleIndex.takeIf { it >= 0 }
    }

    private fun pickNearestFaceNormal(screenX: Float, screenY: Float): FloatArray? {
        val current = mesh ?: return null
        val matrix = FloatArray(16)
        val width: Int
        val height: Int
        synchronized(pickLock) {
            System.arraycopy(pickMvp, 0, matrix, 0, 16)
            width = pickWidth
            height = pickHeight
        }
        if (width <= 1 || height <= 1) return null
        val b = current.bounds
        val centerX = (b[0] + b[3]) * 0.5f
        val centerY = (b[1] + b[4]) * 0.5f
        val centerZ = (b[2] + b[5]) * 0.5f
        val extent = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(0.001f)
        val normalize = 1.65f / extent
        val input = FloatArray(4)
        val clip = FloatArray(4)
        val coords = current.triangles
        var bestDistance = Float.MAX_VALUE
        var bestDepth = Float.MAX_VALUE
        var bestNormal: FloatArray? = null
        for (i in coords.indices step 9) {
            val ax = coords[i]; val ay = coords[i + 1]; val az = coords[i + 2]
            val bx = coords[i + 3]; val by = coords[i + 4]; val bz = coords[i + 5]
            val cx = coords[i + 6]; val cy = coords[i + 7]; val cz = coords[i + 8]
            input[0] = ((ax + bx + cx) / 3f - centerX) * normalize
            input[1] = ((ay + by + cy) / 3f - centerY) * normalize
            input[2] = ((az + bz + cz) / 3f - centerZ) * normalize
            input[3] = 1f
            Matrix.multiplyMV(clip, 0, matrix, 0, input, 0)
            val w = clip[3]
            if (w <= 0.0001f) continue
            val ndcX = clip[0] / w; val ndcY = clip[1] / w; val ndcZ = clip[2] / w
            if (ndcZ !in -1f..1f) continue
            val px = (ndcX + 1f) * 0.5f * width
            val py = (1f - ndcY) * 0.5f * height
            val dx = px - screenX; val dy = py - screenY
            val distance = dx * dx + dy * dy
            if (distance < bestDistance - 0.01f || (kotlin.math.abs(distance - bestDistance) <= 0.01f && ndcZ < bestDepth)) {
                val ux = bx - ax; val uy = by - ay; val uz = bz - az
                val vx = cx - ax; val vy = cy - ay; val vz = cz - az
                var nx = uy * vz - uz * vy
                var ny = uz * vx - ux * vz
                var nz = ux * vy - uy * vx
                val length = sqrt(nx * nx + ny * ny + nz * nz)
                if (length <= 1e-8f) continue
                nx /= length; ny /= length; nz /= length
                bestDistance = distance; bestDepth = ndcZ
                bestNormal = floatArrayOf(nx, ny, nz)
            }
        }
        val threshold = 64f * resources.displayMetrics.density
        return bestNormal.takeIf { bestDistance <= threshold * threshold }
    }

    fun setModel(value: PreviewMesh) {
        mesh = value
        queueEvent {
            uploadMesh(value)
        }
        requestRender()
    }

    fun resetView() {
        yaw = -0.65f
        pitch = 0.55f
        zoom = 1f
        requestRender()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Dès le début du geste sur l'aperçu, empêcher le ScrollView
                // parent de récupérer les glissements verticaux destinés à la rotation.
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                touchMoved = false
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                if (kotlin.math.abs(event.x - downX) > 8f || kotlin.math.abs(event.y - downY) > 8f) touchMoved = true
                yaw += (event.x - lastX) * 0.009f
                pitch = (pitch + (event.y - lastY) * 0.009f).coerceIn(-1.45f, 1.45f)
                lastX = event.x
                lastY = event.y
                requestRender()
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!touchMoved) {
                    if (supportPaintMode) {
                        pickNearestTriangleIndex(event.x, event.y)?.let { supportPaintCallback?.invoke(it) }
                    } else if (faceSelectionMode) {
                        pickNearestFaceNormal(event.x, event.y)?.let { faceSelectionCallback?.invoke(it) }
                    } else if (measurementMode) {
                        pickNearestVertex(event.x, event.y)?.let { measurementCallback?.invoke(it) }
                    }
                }
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onSurfaceCreated(gl: javax.microedition.khronos.opengles.GL10?, config: javax.microedition.khronos.egl.EGLConfig?) {
        GLES20.glClearColor(0.047f, 0.063f, 0.09f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        val vertexShader = """
            uniform mat4 uMvp;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            varying vec3 vNormal;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vNormal = aNormal;
            }
        """.trimIndent()
        val fragmentShader = """
            precision mediump float;
            uniform float uAlpha;
            uniform vec3 uColor;
            varying vec3 vNormal;
            void main() {
                vec3 lightDir = normalize(vec3(-0.35, 0.55, 0.75));
                float diffuse = abs(dot(normalize(vNormal), lightDir));
                float shade = 0.38 + 0.62 * diffuse;
                gl_FragColor = vec4(uColor * shade, uAlpha);
            }
        """.trimIndent()

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexShader)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentShader)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteProgram(program)
            program = 0
            return
        }

        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        normalHandle = GLES20.glGetAttribLocation(program, "aNormal")
        mvpHandle = GLES20.glGetUniformLocation(program, "uMvp")
        alphaHandle = GLES20.glGetUniformLocation(program, "uAlpha")
        colorHandle = GLES20.glGetUniformLocation(program, "uColor")
        // Repère XYZ centré : X rouge, Y vert, Z bleu.
        val axes = floatArrayOf(
            0f,0f,0f, 0f,0f,1f, 1.15f,0f,0f, 0f,0f,1f,
            0f,0f,0f, 0f,0f,1f, 0f,1.15f,0f, 0f,0f,1f,
            0f,0f,0f, 0f,0f,1f, 0f,0f,1.15f, 0f,0f,1f
        )
        val axisData = ByteBuffer.allocateDirect(axes.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        axisData.put(axes).position(0)
        val axisIds = IntArray(1)
        GLES20.glGenBuffers(1, axisIds, 0)
        axesBufferId = axisIds[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, axesBufferId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, axes.size * 4, axisData, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        mesh?.let { uploadMesh(it) }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val error = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Erreur shader OpenGL : $error")
        }
        return shader
    }

    private fun uploadMesh(value: PreviewMesh) {
        if (program == 0) return
        if (vertexBufferId != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(vertexBufferId), 0)
            vertexBufferId = 0
        }

        val points = value.triangles
        val triangleCount = points.size / 9
        val data = ByteBuffer.allocateDirect(triangleCount * 3 * 6 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()

        val bounds = value.bounds
        val cx = (bounds[0] + bounds[3]) * 0.5f
        val cy = (bounds[1] + bounds[4]) * 0.5f
        val cz = (bounds[2] + bounds[5]) * 0.5f
        val extent = max(bounds[3] - bounds[0],
            max(bounds[4] - bounds[1], bounds[5] - bounds[2])).coerceAtLeast(0.001f)
        val normalize = 1.65f / extent

        for (i in points.indices step 9) {
            val ax = points[i + 3] - points[i]
            val ay = points[i + 4] - points[i + 1]
            val az = points[i + 5] - points[i + 2]
            val bx = points[i + 6] - points[i]
            val by = points[i + 7] - points[i + 1]
            val bz = points[i + 8] - points[i + 2]
            var nx = ay * bz - az * by
            var ny = az * bx - ax * bz
            var nz = ax * by - ay * bx
            val length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.000001f)
            nx /= length
            ny /= length
            nz /= length

            for (v in 0..2) {
                data.put((points[i + v * 3] - cx) * normalize)
                data.put((points[i + v * 3 + 1] - cy) * normalize)
                data.put((points[i + v * 3 + 2] - cz) * normalize)
                data.put(nx); data.put(ny); data.put(nz)
            }
        }
        data.position(0)

        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        vertexBufferId = ids[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBufferId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.capacity() * 4, data, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        vertexCount = triangleCount * 3
    }

    private fun uploadPaintedSupportBuffers() {
        if (program == 0) return
        if (paintEnforcerBufferId != 0) GLES20.glDeleteBuffers(1, intArrayOf(paintEnforcerBufferId), 0)
        if (paintBlockerBufferId != 0) GLES20.glDeleteBuffers(1, intArrayOf(paintBlockerBufferId), 0)
        paintEnforcerBufferId = 0
        paintBlockerBufferId = 0
        paintEnforcerVertexCount = 0
        paintBlockerVertexCount = 0
        val current = mesh ?: return
        val points = current.triangles
        val bounds = current.bounds
        val cx = (bounds[0] + bounds[3]) * 0.5f
        val cy = (bounds[1] + bounds[4]) * 0.5f
        val cz = (bounds[2] + bounds[5]) * 0.5f
        val extent = max(bounds[3] - bounds[0], max(bounds[4] - bounds[1], bounds[5] - bounds[2])).coerceAtLeast(0.001f)
        val normalize = 1.65f / extent
        fun upload(state: Int): Pair<Int, Int> {
            val selected = paintedSupportStates.keys.filter { it in 0 until current.triangleCount && paintedSupportStates[it] == state }
            if (selected.isEmpty()) return 0 to 0
            val data = ByteBuffer.allocateDirect(selected.size * 3 * 6 * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (triangle in selected) {
                val i = triangle * 9
                val ax = points[i]; val ay = points[i + 1]; val az = points[i + 2]
                val bx = points[i + 3]; val by = points[i + 4]; val bz = points[i + 5]
                val cxv = points[i + 6]; val cyv = points[i + 7]; val czv = points[i + 8]
                val ux = bx - ax; val uy = by - ay; val uz = bz - az
                val vx = cxv - ax; val vy = cyv - ay; val vz = czv - az
                var nx = uy * vz - uz * vy
                var ny = uz * vx - ux * vz
                var nz = ux * vy - uy * vx
                val length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.000001f)
                nx /= length; ny /= length; nz /= length
                for (v in 0..2) {
                    data.put((points[i + v * 3] - cx) * normalize)
                    data.put((points[i + v * 3 + 1] - cy) * normalize)
                    data.put((points[i + v * 3 + 2] - cz) * normalize)
                    data.put(nx); data.put(ny); data.put(nz)
                }
            }
            data.position(0)
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.capacity() * 4, data, GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            return ids[0] to selected.size * 3
        }
        val enforcer = upload(1)
        paintEnforcerBufferId = enforcer.first
        paintEnforcerVertexCount = enforcer.second
        val blocker = upload(2)
        paintBlockerBufferId = blocker.first
        paintBlockerVertexCount = blocker.second
    }

    override fun onSurfaceChanged(gl: javax.microedition.khronos.opengles.GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        pickWidth = width
        pickHeight = height
        aspect = width.toFloat() / height.coerceAtLeast(1)
        Matrix.perspectiveM(projection, 0, 42f, aspect, 0.1f, 100f)
    }

    override fun onDrawFrame(gl: javax.microedition.khronos.opengles.GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (program == 0 || vertexBufferId == 0 || vertexCount == 0) return

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(yaw.toDouble()).toFloat(), 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, Math.toDegrees(pitch.toDouble()).toFloat(), 1f, 0f, 0f)
        Matrix.scaleM(modelMatrix, 0, zoom, zoom, zoom)

        Matrix.setLookAtM(viewMatrix, 0, 0f, 0f, 3.8f, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(modelView, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvp, 0, projection, 0, modelView, 0)
        synchronized(pickLock) {
            System.arraycopy(mvp, 0, pickMvp, 0, 16)
        }

        GLES20.glUseProgram(program)
        GLES20.glUniform3f(colorHandle, 0.20f, 0.49f, 0.78f)
        val alpha = if (transparent) 0.38f else 1f
        GLES20.glUniform1f(alphaHandle, alpha)
        if (transparent) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES20.glDisable(GLES20.GL_BLEND)
        }
        GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBufferId)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glEnableVertexAttribArray(normalHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 24, 0)
        GLES20.glVertexAttribPointer(normalHandle, 3, GLES20.GL_FLOAT, false, 24, 12)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(normalHandle)

        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        if (paintEnforcerBufferId != 0 && paintEnforcerVertexCount > 0) {
            GLES20.glUniform1f(alphaHandle, 1f)
            GLES20.glUniform3f(colorHandle, 0.12f, 0.95f, 0.32f)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, paintEnforcerBufferId)
            GLES20.glEnableVertexAttribArray(positionHandle)
            GLES20.glEnableVertexAttribArray(normalHandle)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 24, 0)
            GLES20.glVertexAttribPointer(normalHandle, 3, GLES20.GL_FLOAT, false, 24, 12)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, paintEnforcerVertexCount)
            GLES20.glDisableVertexAttribArray(positionHandle)
            GLES20.glDisableVertexAttribArray(normalHandle)
        }
        if (paintBlockerBufferId != 0 && paintBlockerVertexCount > 0) {
            GLES20.glUniform1f(alphaHandle, 1f)
            GLES20.glUniform3f(colorHandle, 1f, 0.22f, 0.18f)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, paintBlockerBufferId)
            GLES20.glEnableVertexAttribArray(positionHandle)
            GLES20.glEnableVertexAttribArray(normalHandle)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 24, 0)
            GLES20.glVertexAttribPointer(normalHandle, 3, GLES20.GL_FLOAT, false, 24, 12)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, paintBlockerVertexCount)
            GLES20.glDisableVertexAttribArray(positionHandle)
            GLES20.glDisableVertexAttribArray(normalHandle)
        }

        GLES20.glDepthFunc(GLES20.GL_LESS)
        if (axesVisible && axesBufferId != 0) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, axesBufferId)
            GLES20.glEnableVertexAttribArray(positionHandle)
            GLES20.glEnableVertexAttribArray(normalHandle)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 24, 0)
            GLES20.glVertexAttribPointer(normalHandle, 3, GLES20.GL_FLOAT, false, 24, 12)
            GLES20.glUniform1f(alphaHandle, 1f)
            GLES20.glLineWidth(3f)
            GLES20.glUniform3f(colorHandle, 1f, 0.18f, 0.18f)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
            GLES20.glUniform3f(colorHandle, 0.20f, 0.95f, 0.30f)
            GLES20.glDrawArrays(GLES20.GL_LINES, 2, 2)
            GLES20.glUniform3f(colorHandle, 0.20f, 0.55f, 1f)
            GLES20.glDrawArrays(GLES20.GL_LINES, 4, 2)
            GLES20.glDisableVertexAttribArray(positionHandle)
            GLES20.glDisableVertexAttribArray(normalHandle)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }
}
