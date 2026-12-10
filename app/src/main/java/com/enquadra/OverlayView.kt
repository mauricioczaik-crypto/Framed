package com.enquadra

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max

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
    var aim = false
    var label = ""
    var grid = true
    var grain = 0f
        set(v) { field = v; gp = if (v > 0f) grainPaint(nb, v) else null; invalidate() }
    var focus: PointF? = null
    var onTap: ((Float, Float) -> Unit)? = null
    var onPinch: ((Float) -> Unit)? = null
    private val d = ctx.resources.displayMetrics.density
    private val nb = makeNoise()
    private var gp: Paint? = null
    private var scaled = false
    private val sg = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(det: ScaleGestureDetector): Boolean {
            scaled = true
            onPinch?.invoke(det.scaleFactor)
            return true
        }
    })
    private val gridP = Paint().apply { color = Color.argb(110, 255, 255, 255); strokeWidth = 2f }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f }
    private val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(22f, 16f), 0f)
    }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val reticle = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = Color.argb(200, 255, 255, 255) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.rgb(255, 214, 10) }
    private val textP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 14f * d; isFakeBoldText = true }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        gp?.let { c.drawRect(0f, 0f, w, h, it) }
        if (grid) for (i in 1..2) {
            c.drawLine(w * i / 3f, 0f, w * i / 3f, h, gridP)
            c.drawLine(0f, h * i / 3f, w, h * i / 3f, gridP)
        }
        c.drawCircle(w / 2f, h / 2f, 8f * d, reticle)
        val b = box
        if (b != null) {
            val col = if (ok) Color.rgb(123, 224, 164) else Color.rgb(255, 214, 10)
            stroke.color = col
            c.drawRoundRect(b, 14f, 14f, stroke)
            if (aim && !ok) {
                lineP.color = col
                c.drawLine(w / 2f, h / 2f, b.centerX(), b.centerY(), lineP)
                fillP.color = col
                c.drawCircle(b.centerX(), b.centerY(), 7f * d, fillP)
            }
            if (label.isNotEmpty()) {
                val pad = 8f * d
                val tw = textP.measureText(label)
                val ph = textP.descent() - textP.ascent() + pad
                val x = b.left.coerceIn(4f * d, max(4f * d, w - tw - 2f * pad - 4f * d))
                val yb = (b.top - 6f * d).coerceAtLeast(ph + 4f * d)
                fillP.color = col
                c.drawRoundRect(x, yb - ph, x + tw + 2f * pad, yb, 10f * d, 10f * d, fillP)
                c.drawText(label, x + pad, yb - pad / 2f - textP.descent(), textP)
            }
        }
        focus?.let { c.drawCircle(it.x, it.y, 60f, ring) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        sg.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) scaled = false
        if (e.actionMasked == MotionEvent.ACTION_UP && !scaled && e.pointerCount == 1) {
            focus = PointF(e.x, e.y)
            invalidate()
            onTap?.invoke(e.x, e.y)
            postDelayed({ focus = null; invalidate() }, 800)
        }
        return true
    }
}
