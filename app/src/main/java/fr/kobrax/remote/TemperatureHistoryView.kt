package fr.kobrax.remote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import android.graphics.Color
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lightweight offline chart for recorded nozzle and bed telemetry. */
class TemperatureHistoryView(context: Context, private val samples: List<TemperatureSample>) : View(context) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 12f }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(65, 75, 92); strokeWidth = 1f }
    private val nozzlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.CYAN; strokeWidth = 3f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val bedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 170, 80); strokeWidth = 3f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dateFormat = SimpleDateFormat("HH:mm", Locale.FRANCE)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(17, 24, 39))
        if (samples.isEmpty()) {
            textPaint.textSize = 15f
            canvas.drawText("Aucune température enregistrée.", 20f, 42f, textPaint)
            return
        }
        val left = 54f
        val right = width - 18f
        val panelHeight = (height - 36f) / 2f
        drawSeries(canvas, "Température buse", samples.map { it.nozzle }, 300f, 12f, left, right, 14f, panelHeight, nozzlePaint)
        drawSeries(canvas, "Température plateau", samples.map { it.bed }, 120f, panelHeight + 22f, left, right, 14f, panelHeight, bedPaint)
        textPaint.textSize = 10f
        textPaint.color = Color.LTGRAY
        canvas.drawText(dateFormat.format(Date(samples.first().timestamp)), left, height - 8f, textPaint)
        val lastLabel = dateFormat.format(Date(samples.last().timestamp))
        canvas.drawText(lastLabel, right - textPaint.measureText(lastLabel), height - 8f, textPaint)
    }

    private fun drawSeries(canvas: Canvas, title: String, values: List<Float?>, maxValue: Float, top: Float, left: Float, right: Float, margin: Float, panelHeight: Float, linePaint: Paint) {
        textPaint.color = Color.WHITE
        textPaint.textSize = 13f
        textPaint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(title, left, top + 14f, textPaint)
        textPaint.typeface = Typeface.DEFAULT
        val plotTop = top + 26f
        val plotBottom = top + panelHeight - 22f
        val plotHeight = (plotBottom - plotTop).coerceAtLeast(1f)
        for (step in 0..4) {
            val y = plotBottom - plotHeight * step / 4f
            canvas.drawLine(left, y, right, y, gridPaint)
            textPaint.color = Color.LTGRAY
            textPaint.textSize = 9f
            canvas.drawText((maxValue * step / 4f).toInt().toString(), 8f, y + 3f, textPaint)
        }
        val path = Path()
        var started = false
        val denominator = (values.size - 1).coerceAtLeast(1)
        values.forEachIndexed { index, value ->
            if (value == null || !value.isFinite()) { started = false; return@forEachIndexed }
            val x = left + (right - left) * index / denominator.toFloat()
            val y = plotBottom - (value.coerceIn(0f, maxValue) / maxValue) * plotHeight
            if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint)
    }
}