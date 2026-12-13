package dev.myleshen.fokus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

object WidgetRing {
    private const val TRACK = 0x33FFFFFF
    private const val PROGRESS = 0xFFB8C4FF.toInt()

    fun bitmap(context: Context, progress: Float, sizeDp: Int): Bitmap {
        val size = (sizeDp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val stroke = size * 0.09f
        val inset = stroke / 2f
        val bounds = RectF(inset, inset, size - inset, size - inset)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
        }

        paint.color = TRACK
        canvas.drawCircle(size / 2f, size / 2f, (size - stroke) / 2f, paint)

        paint.color = PROGRESS
        canvas.drawArc(bounds, -90f, 360f * progress.coerceIn(0f, 1f), false, paint)
        return bitmap
    }
}
