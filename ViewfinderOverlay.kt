package com.example.scenecam

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Lớp phủ khung ngắm: lưới 1/3, 4 góc bo tròn, tâm ngắm và vòng lấy nét khi chạm.
 * Không chặn thao tác chạm (để PreviewView nhận pinch-zoom và tap-to-focus).
 */
class ViewfinderOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x44FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD54F.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }

    private val path = Path()
    private val box = RectF()
    private var focusPoint: PointF? = null
    private val clearFocus = Runnable {
        focusPoint = null
        invalidate()
    }

    /** Khi true: vẽ khung chủ thể quanh tâm (đã "khóa" vào một vật thể). */
    var locked: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    fun showFocus(x: Float, y: Float) {
        focusPoint = PointF(x, y)
        invalidate()
        removeCallbacks(clearFocus)
        postDelayed(clearFocus, 900)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        // Lưới 1/3
        canvas.drawLine(w / 3f, 0f, w / 3f, h, gridPaint)
        canvas.drawLine(2f * w / 3f, 0f, 2f * w / 3f, h, gridPaint)
        canvas.drawLine(0f, h / 3f, w, h / 3f, gridPaint)
        canvas.drawLine(0f, 2f * h / 3f, w, 2f * h / 3f, gridPaint)

        // 4 góc bo tròn
        val l = w * 0.09f
        val r = w - l
        val t = h * 0.09f
        val b = h * 0.84f
        val arm = w * 0.17f
        val rad = w * 0.10f

        path.reset()
        path.moveTo(l, t + arm); path.lineTo(l, t + rad)
        path.quadTo(l, t, l + rad, t); path.lineTo(l + arm, t)
        path.moveTo(r - arm, t); path.lineTo(r - rad, t)
        path.quadTo(r, t, r, t + rad); path.lineTo(r, t + arm)
        path.moveTo(l, b - arm); path.lineTo(l, b - rad)
        path.quadTo(l, b, l + rad, b); path.lineTo(l + arm, b)
        path.moveTo(r - arm, b); path.lineTo(r - rad, b)
        path.quadTo(r, b, r, b - rad); path.lineTo(r, b - arm)
        canvas.drawPath(path, bracketPaint)

        // Tâm ngắm
        val cx = w / 2f
        val cy = h * 0.42f
        canvas.drawCircle(cx, cy, w * 0.045f, reticlePaint)
        canvas.drawLine(cx - w * 0.20f, cy + h * 0.12f, cx + w * 0.20f, cy + h * 0.12f, reticlePaint)

        // Khung chủ thể khi đã khóa
        if (locked) {
            box.set(cx - w * 0.14f, cy - h * 0.22f, cx + w * 0.14f, cy + h * 0.12f)
            canvas.drawRoundRect(box, 18f * density, 18f * density, reticlePaint)
        }

        // Vòng lấy nét khi chạm
        focusPoint?.let { canvas.drawCircle(it.x, it.y, 36f * density, focusPaint) }
    }
}
