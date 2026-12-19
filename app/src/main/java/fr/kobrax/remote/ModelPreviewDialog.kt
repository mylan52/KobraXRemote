package fr.kobrax.remote

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.Button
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
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Aperçu local STL/3MF : aucune donnée du modèle n'est envoyée au Pi avant
 * que l'utilisateur appuie explicitement sur « Trancher ce modèle ».
 */
class ModelPreviewDialog(
    private val activity: Activity,
    private val uri: Uri,
    private val onSlice: () -> Unit
) {
    private var dialog: Dialog? = null
    private lateinit var preview: ModelPreviewView
    private lateinit var info: TextView
    private lateinit var loading: ProgressBar
    private lateinit var fileName: String

    fun show() {
        fileName = activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        } ?: "Modèle 3D"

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
        panel.addView(stage, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = 12; bottomMargin = 8 })

        info = TextView(activity).apply {
            text = "Lecture du fichier…"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(0, 4, 0, 8)
        }
        panel.addView(info)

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
        val slice = Button(activity).apply {
            text = "Trancher ce modèle"
            isAllCaps = false
            setOnClickListener {
                dialog?.dismiss()
                onSlice()
            }
        }
        actions.addView(cancel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(slice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(actions)

        dialog = Dialog(activity).apply {
            setContentView(panel)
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
                    preview.setModel(model)
                    val b = model.bounds
                    info.text = String.format(
                        java.util.Locale.FRANCE,
                        "Dimensions : %.1f × %.1f × %.1f mm\nTriangles : %,d\nGlisse pour faire pivoter · Pince pour zoomer",
                        b[3] - b[0], b[4] - b[1], b[5] - b[2], model.triangleCount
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

        val vertices = ArrayList<Float>()
        val triangles = ArrayList<Int>()
        var inObject = false
        var foundMesh = false
        var objectDepth = -1
        var vertexCount = 0

        fun attribute(name: String): String? {
            parser.getAttributeValue(null, name)?.let { return it }
            for (i in 0 until parser.attributeCount) {
                if (parser.getAttributeName(i).substringAfter(':') == name) {
                    return parser.getAttributeValue(i)
                }
            }
            return null
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name.substringAfter(':')) {
                    "object" -> if (!foundMesh) {
                        inObject = true
                        objectDepth = parser.depth
                    }
                    "mesh" -> if (inObject) foundMesh = true
                    "vertex" -> if (inObject && foundMesh && vertices.size / 3 < MAX_VERTICES) {
                        val x = attribute("x")?.toFloatOrNull()
                        val y = attribute("y")?.toFloatOrNull()
                        val z = attribute("z")?.toFloatOrNull()
                        if (x != null && y != null && z != null &&
                            x.isFinite() && y.isFinite() && z.isFinite()) {
                            vertices.add(x); vertices.add(y); vertices.add(z)
                            vertexCount++
                        }
                    }
                    "triangle" -> if (inObject && foundMesh &&
                        triangles.size / 3 < MAX_TRIANGLES) {
                        val a = attribute("v1")?.toIntOrNull()
                        val b = attribute("v2")?.toIntOrNull()
                        val c = attribute("v3")?.toIntOrNull()
                        if (a != null && b != null && c != null &&
                            a in 0 until vertexCount && b in 0 until vertexCount &&
                            c in 0 until vertexCount) {
                            triangles.add(a); triangles.add(b); triangles.add(c)
                        }
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name.substringAfter(':') == "object" &&
                    inObject && parser.depth == objectDepth) {
                    inObject = false
                    if (triangles.isNotEmpty()) break
                }
            }
            event = parser.next()
        }

        if (vertices.isEmpty() || triangles.isEmpty()) {
            throw IOException("Cette entrée 3MF ne contient pas de maillage direct.")
        }
        val points = vertices.toFloatArray()
        val coords = FloatArray(triangles.size * 3)
        var out = 0
        for (index in triangles) {
            val offset = index * 3
            coords[out++] = points[offset]
            coords[out++] = points[offset + 1]
            coords[out++] = points[offset + 2]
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
}

private class ModelPreviewView(activity: Activity) : View(activity) {
    private var mesh: PreviewMesh? = null
    private var yaw = -0.65f
    private var pitch = 0.55f
    private var zoom = 1f
    private var lastX = 0f
    private var lastY = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.7f
        color = Color.argb(55, 230, 240, 255)
    }
    private val scaleDetector = ScaleGestureDetector(activity,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(0.35f, 5f)
                invalidate()
                return true
            }
        })

    fun setModel(value: PreviewMesh) {
        mesh = value
        resetView()
    }

    fun resetView() {
        yaw = -0.65f
        pitch = 0.55f
        zoom = 1f
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = event.x; lastY = event.y; return true }
            MotionEvent.ACTION_POINTER_DOWN -> { lastX = event.x; lastY = event.y }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                yaw += (event.x - lastX) * 0.009f
                pitch = (pitch + (event.y - lastY) * 0.009f).coerceIn(-1.45f, 1.45f)
                lastX = event.x; lastY = event.y
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val model = mesh ?: return
        val b = model.bounds
        val cx = (b[0] + b[3]) / 2f
        val cy = (b[1] + b[4]) / 2f
        val cz = (b[2] + b[5]) / 2f
        val extent = max(b[3] - b[0], max(b[4] - b[1], b[5] - b[2])).coerceAtLeast(0.001f)
        val factor = min(width, height) * 0.70f / extent * zoom
        val cosY = cos(yaw); val sinY = sin(yaw)
        val cosX = cos(pitch); val sinX = sin(pitch)

        data class Face(val points: FloatArray, val depth: Float, val shade: Int)
        val faces = ArrayList<Face>(model.triangleCount)
        val values = model.triangles
        val renderStride = max(1, model.triangleCount / 20_000)
        for (i in values.indices step (9 * renderStride)) {
            val projected = FloatArray(9)
            val rotated = Array(3) { FloatArray(3) }
            for (v in 0..2) {
                val x = values[i + v * 3] - cx
                val y = values[i + v * 3 + 1] - cy
                val z = values[i + v * 3 + 2] - cz
                val rx = x * cosY - z * sinY
                val rz = x * sinY + z * cosY
                val ry = y * cosX - rz * sinX
                val depth = y * sinX + rz * cosX
                rotated[v][0] = rx
                rotated[v][1] = ry
                rotated[v][2] = depth
                projected[v * 3] = width / 2f + rx * factor
                projected[v * 3 + 1] = height / 2f - ry * factor
                projected[v * 3 + 2] = depth
            }
            val ax = rotated[1][0] - rotated[0][0]
            val ay = rotated[1][1] - rotated[0][1]
            val az = rotated[1][2] - rotated[0][2]
            val bx = rotated[2][0] - rotated[0][0]
            val by = rotated[2][1] - rotated[0][1]
            val bz = rotated[2][2] - rotated[0][2]
            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            val nz = ax * by - ay * bx
            val length = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(0.0001f)
            val light = ((nx * -0.35f + ny * 0.55f + nz * 0.75f) / length).coerceIn(-1f, 1f)
            val shade = (105 + (light + 1f) * 65f).toInt().coerceIn(90, 235)
            faces.add(Face(projected, (projected[2] + projected[5] + projected[8]) / 3f, shade))
        }
        faces.sortBy { it.depth }
        for (face in faces) {
            val p = face.points
            val path = Path().apply {
                moveTo(p[0], p[1]); lineTo(p[3], p[4]); lineTo(p[6], p[7]); close()
            }
            fill.color = Color.rgb((face.shade * 0.48f).toInt(), (face.shade * 0.72f).toInt(), face.shade)
            canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)
        }
    }
}
