package com.enquadra

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View

fun makeNoise(): Bitmap {
    val n = 128
    val px = IntArray(n * n) { val v = (Math.random() * 255).toInt(); Color.rgb(v, v, v) }
    return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
}

fun grainPaint(noise: Bitmap, g: Float): Paint = Paint().apply {
    shader = BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
    alpha = (g * 190).toInt().coerceIn(0, 255)
}

class OverlayView(ctx: Context) : View(ctx) {
    var box: RectF? = null
    var ok = false
    var grid = true
    var grain = 0f
    var focus: PointF? = null
    var onTap: ((Float, Float) -> Unit)? = null
    private val nb = makeNoise()
    private val gp = Paint().apply { color = Color.argb(110, 255, 255, 255); strokeWidth = 2f }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7f }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.rgb(255, 214, 10) }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (grain > 0f) c.drawRect(0f, 0f, w, h, grainPaint(nb, grain))
        if (grid) for (i in 1..2) {
            c.drawLine(w * i / 3f, 0f, w * i / 3f, h, gp)
            c.drawLine(0f, h * i / 3f, w, h * i / 3f, gp)
        }
        box?.let {
            stroke.color = if (ok) Color.rgb(123, 224, 164) else Color.rgb(255, 214, 10)
            c.drawRoundRect(it, 14f, 14f, stroke)
        }
        focus?.let { c.drawCircle(it.x, it.y, 60f, ring) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            focus = PointF(e.x, e.y)
            invalidate()
            onTap?.invoke(e.x, e.y)
            postDelayed({ focus = null; invalidate() }, 800)
        }
        return true
    }
}
