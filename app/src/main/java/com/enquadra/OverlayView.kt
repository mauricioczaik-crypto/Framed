package com.enquadra

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

class OverlayView(ctx: Context) : View(ctx) {
    var box: RectF? = null
    var ok = false
    var onStart: (() -> Unit)? = null
    var onLock: ((RectF) -> Unit)? = null
    private var sx = 0f
    private var sy = 0f
    private val grid = Paint().apply { color = Color.argb(110, 255, 255, 255); strokeWidth = 2f }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7f }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 1..2) {
            c.drawLine(w * i / 3f, 0f, w * i / 3f, h, grid)
            c.drawLine(0f, h * i / 3f, w, h * i / 3f, grid)
        }
        box?.let {
            stroke.color = if (ok) Color.rgb(123, 224, 164) else Color.rgb(255, 214, 10)
            c.drawRoundRect(it, 14f, 14f, stroke)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onStart?.invoke()
                sx = e.x; sy = e.y
                box = RectF(sx, sy, sx, sy)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                box = RectF(min(sx, e.x), min(sy, e.y), max(sx, e.x), max(sy, e.y))
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val b = box
                if (b != null && b.width() > 80f && b.height() > 80f) onLock?.invoke(RectF(b))
                else { box = null; invalidate() }
            }
            MotionEvent.ACTION_CANCEL -> { box = null; invalidate() }
        }
        return true
    }
}
