package fr.kobrax.remote

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.max
import kotlin.math.min
import kotlin.math.cos
import kotlin.math.sin

/**
 * Aperçu local et strictement passif d'un G-code.
 * Les commandes ne sont jamais interprétées par une machine : seuls les segments G0/G1 sont dessinés.
 */
class GcodePreviewDialog(
    private val context: Context,
    private val data: PreviewData
) {
    data class Segment(
        val x1: Double, val y1: Double, val z1: Double,
        val x2: Double, val y2: Double, val z2: Double,
        val extrusion: Boolean,
        val support: Boolean,
        val layer: Int
    )

    data class PreviewData(val segments: List<Segment>, val layerCount: Int)

    companion object {
        private val tokenPattern = Regex("""([XYZEF])([-+]?(?:\d+(?:\.\d*)?|\.\d+))""", RegexOption.IGNORE_CASE)

        fun parse(input: InputStream): PreviewData {
            val result = ArrayList<Segment>()
            var x = 0.0; var y = 0.0; var z = 0.0; var e = 0.0
            var absoluteXYZ = true
            var absoluteE = true
            var layer = 0
            var lastLayerZ = Double.NaN
            var supportFeature = false
            val maxSegments = 160000
            BufferedReader(InputStreamReader(input)).use { reader ->
                while (result.size < maxSegments) {
                    val inputLine: String = reader.readLine() ?: break
                    val line = inputLine.trim()
                    if (line.isEmpty()) continue
                    val comment = line.substringAfter(';', "")
                    val upperComment = comment.uppercase()
                    if (upperComment.contains("TYPE:SUPPORT") ||
                        upperComment.contains("TYPE: SUPPORT") ||
                        upperComment.contains("FEATURE: SUPPORT") ||
                        upperComment.contains("FEATURE:SUPPORT")) {
                        supportFeature = true
                    } else if (upperComment.contains("TYPE:") || upperComment.contains("FEATURE:")) {
                        supportFeature = false
                    }
                    if (upperComment.contains("LAYER_CHANGE") ||
                        Regex("""^\s*LAYER\s*:\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(comment) ||
                        upperComment.contains("LAYER_NUM:")) {
                        layer++
                    }
                    val command = line.substringBefore(';').trim().uppercase()
                    if (command.isEmpty()) continue
                    when {
                        command == "G90" -> { absoluteXYZ = true; continue }
                        command == "G91" -> { absoluteXYZ = false; continue }
                        command == "M82" -> { absoluteE = true; continue }
                        command == "M83" -> { absoluteE = false; continue }
                        command.startsWith("G92") -> {
                            val values = tokenPattern.findAll(command).associate {
                                it.groupValues[1].uppercase() to it.groupValues[2].toDouble()
                            }
                            if (values.containsKey("X")) x = values["X"]!!
                            if (values.containsKey("Y")) y = values["Y"]!!
                            if (values.containsKey("Z")) z = values["Z"]!!
                            if (values.containsKey("E")) e = values["E"]!!
                            continue
                        }
                    }
                    if (!(command.startsWith("G0 ") || command.startsWith("G1 ") ||
                        command == "G0" || command == "G1" ||
                        command.startsWith("G0\t") || command.startsWith("G1\t"))) continue
                    val values = tokenPattern.findAll(command).associate {
                        it.groupValues[1].uppercase() to it.groupValues[2].toDouble()
                    }
                    val nx = values["X"]?.let { if (absoluteXYZ) it else x + it } ?: x
                    val ny = values["Y"]?.let { if (absoluteXYZ) it else y + it } ?: y
                    val nz = values["Z"]?.let { if (absoluteXYZ) it else z + it } ?: z
                    val ne = values["E"]?.let { if (absoluteE) it else e + it } ?: e
                    if (nz.isFinite() && !lastLayerZ.isFinite()) lastLayerZ = nz
                    if (nz.isFinite() && lastLayerZ.isFinite() && kotlin.math.abs(nz - lastLayerZ) > 0.0001) {
                        layer++
                        lastLayerZ = nz
                    }
                    if (nx.isFinite() && ny.isFinite() && nz.isFinite() &&
                        (nx != x || ny != y || nz != z)) {
                        result.add(Segment(x, y, z, nx, ny, nz, ne > e + 1e-7, supportFeature, layer))
                    }
                    x = nx; y = ny; z = nz; e = ne
                }
            }
            val maxLayer = result.maxOfOrNull { it.layer } ?: 0
            return PreviewData(result, maxLayer + 1)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var playing = false
    private var selectedLayer = max(0, data.layerCount - 1)
    private lateinit var dialog: AlertDialog
    private lateinit var layerLabel: TextView
    private lateinit var seek: SeekBar
    private lateinit var drawing: ToolpathView
    private var showSupports = true

    fun show() {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 12, 20, 12)
        }
        layerLabel = TextView(context).apply {
            textSize = 14f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
        }
        drawing = ToolpathView(context, data.segments).apply {
            setLayer(selectedLayer)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val supportToggle = android.widget.CheckBox(context).apply {
            text = "Afficher les supports séparément"
            isChecked = true
            setTextColor(Color.DKGRAY)
            setOnCheckedChangeListener { _, checked ->
                showSupports = checked
                drawing.setShowSupports(checked)
            }
        }
        seek = SeekBar(context).apply {
            max = max(0, data.layerCount - 1)
            progress = selectedLayer
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                    selectedLayer = value
                    updateLayer()
                }
                override fun onStartTrackingTouch(bar: SeekBar?) { pause() }
                override fun onStopTrackingTouch(bar: SeekBar?) {}
            })
        }
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val previous = Button(context).apply {
            text = "−1 couche"
            setOnClickListener { seek.progress = max(0, seek.progress - 1) }
        }
        val next = Button(context).apply {
            text = "+1 couche"
            setOnClickListener { seek.progress = min(seek.max, seek.progress + 1) }
        }
        val play = Button(context).apply {
            text = "▶ Simulation"
            setOnClickListener {
                if (playing) {
                    pause()
                    text = "▶ Simulation"
                } else {
                    playing = true
                    text = "Ⅱ Pause"
                    advance.run()
                }
            }
        }
        controls.addView(previous, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(play, LinearLayout.LayoutParams(0, -2, 1.2f))
        controls.addView(next, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(layerLabel)
        root.addView(drawing)
        root.addView(supportToggle)
        root.addView(seek)
        root.addView(controls)
        root.addView(TextView(context).apply {
            text = "Vue isométrique simplifiée · déplacements extrudés et déplacements à vide différenciés. Lecture locale uniquement : aucune commande n'est envoyée à l'imprimante."
            textSize = 11f
            setTextColor(Color.DKGRAY)
        })
        dialog = AlertDialog.Builder(context)
            .setTitle("Aperçu du parcours G-code")
            .setView(root)
            .setPositiveButton("Fermer", null)
            .create()
        dialog.setOnDismissListener { pause() }
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.96).toInt(),
            (context.resources.displayMetrics.heightPixels * 0.88).toInt()
        )
        updateLayer()
    }

    private val advance = object : Runnable {
        override fun run() {
            if (!playing || !::seek.isInitialized) return
            if (seek.progress >= seek.max) {
                pause()
                return
            }
            seek.progress = seek.progress + 1
            handler.postDelayed(this, 220)
        }
    }

    private fun pause() {
        playing = false
        if (::dialog.isInitialized) handler.removeCallbacks(advance)
    }

    private fun updateLayer() {
        if (!::layerLabel.isInitialized) return
        layerLabel.text = "Couche ${selectedLayer + 1} / ${max(1, data.layerCount)} · ${data.segments.count { it.layer <= selectedLayer }} segments affichés"
        drawing.setLayer(selectedLayer)
    }

    private class ToolpathView(context: Context, private val segments: List<Segment>) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            strokeWidth = 1f * resources.displayMetrics.density
        }
        private var layer = 0
        private var showSupports = true
        private var azimuth = Math.PI / 4.0
        private var elevation = Math.PI / 5.0
        private var zoom = 1.0f
        private var lastTouchX = 0f
        private var lastTouchY = 0f
        private val scaleDetector = ScaleGestureDetector(context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    zoom = (zoom * detector.scaleFactor).coerceIn(0.35f, 5.0f)
                    invalidate()
                    return true
                }
            })
        private val minX = segments.minOfOrNull { min(it.x1, it.x2) } ?: 0.0
        private val maxX = segments.maxOfOrNull { max(it.x1, it.x2) } ?: 1.0
        private val minY = segments.minOfOrNull { min(it.y1, it.y2) } ?: 0.0
        private val maxY = segments.maxOfOrNull { max(it.y1, it.y2) } ?: 1.0
        private val minZ = segments.minOfOrNull { min(it.z1, it.z2) } ?: 0.0
        private val maxZ = segments.maxOfOrNull { max(it.z1, it.z2) } ?: 1.0

        fun setLayer(value: Int) { layer = value; invalidate() }
        fun setShowSupports(value: Boolean) { showSupports = value; invalidate() }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.x
                    lastTouchY = event.y
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        azimuth += dx * 0.009
                        elevation = (elevation + dy * 0.009).coerceIn(-1.35, 1.35)
                        invalidate()
                    }
                    lastTouchX = event.x
                    lastTouchY = event.y
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(Color.rgb(248, 249, 251))
            val density = resources.displayMetrics.density
            val pad = 28f * density
            val usableW = max(1f, width - 2 * pad)
            val usableH = max(1f, height - 2 * pad)
            val centerX = (minX + maxX) / 2.0
            val centerY = (minY + maxY) / 2.0
            val centerZ = minZ
            val range = max(1.0, max(maxX - minX, max(maxY - minY, maxZ - minZ)))
            val scale = min(usableW, usableH) / (range * 1.8).toFloat() * zoom
            val ca = cos(azimuth); val sa = sin(azimuth)
            val ce = cos(elevation); val se = sin(elevation)
            val projected = ArrayList<FloatArray>(8)

            fun project(x: Double, y: Double, z: Double): Pair<Float, Float> {
                val dx = x - centerX
                val dy = y - centerY
                val dz = z - centerZ
                val rotatedX = ca * dx - sa * dy
                val rotatedY = sa * dx + ca * dy
                val screenY = ce * rotatedY - se * dz
                val screenX = rotatedX
                return Pair(width / 2f + screenX.toFloat() * scale,
                    height * 0.58f - screenY.toFloat() * scale)
            }

            val bedCorners = listOf(
                project(minX, minY, minZ), project(maxX, minY, minZ),
                project(maxX, maxY, minZ), project(minX, maxY, minZ)
            )
            val bed = Path().apply {
                moveTo(bedCorners[0].first, bedCorners[0].second)
                for (i in 1 until bedCorners.size) lineTo(bedCorners[i].first, bedCorners[i].second)
                close()
            }
            gridPaint.color = Color.rgb(205, 211, 220)
            gridPaint.style = Paint.Style.FILL
            canvas.drawPath(bed, gridPaint)
            gridPaint.style = Paint.Style.STROKE
            gridPaint.color = Color.rgb(150, 160, 174)
            canvas.drawPath(bed, gridPaint)

            for (s in segments) {
                if (s.layer > layer || (!showSupports && s.support)) continue
                val a = project(s.x1, s.y1, s.z1)
                val b = project(s.x2, s.y2, s.z2)
                paint.color = when {
                    s.support && s.extrusion -> Color.rgb(170, 80, 190)
                    s.extrusion -> Color.rgb(0, 125, 190)
                    else -> Color.rgb(220, 145, 35)
                }
                paint.strokeWidth = if (s.extrusion) 2.4f * density else 1.2f * density
                canvas.drawLine(a.first, a.second, b.first, b.second, paint)
            }

            paint.color = Color.DKGRAY
            paint.textSize = 12f * density
            paint.style = Paint.Style.FILL
            canvas.drawText(
                "X ${String.format(java.util.Locale.US, "%.1f", maxX - minX)} mm   Y ${String.format(java.util.Locale.US, "%.1f", maxY - minY)} mm   Z ${String.format(java.util.Locale.US, "%.1f", maxZ - minZ)} mm",
                pad, height - pad / 2f, paint
            )
            canvas.drawText("Glisser : rotation  ·  Pincer : zoom", pad, pad, paint)
            paint.style = Paint.Style.STROKE
        }
    }
}
