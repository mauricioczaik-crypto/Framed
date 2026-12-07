package com.enquadra

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {
    private lateinit var pv: PreviewView
    private lateinit var ov: OverlayView
    private lateinit var hint: TextView
    private lateinit var autoChip: TextView
    private var cam: Camera? = null
    private var ic: ImageCapture? = null
    private var front = false
    private var auto = true
    private var filter = 0
    private var grain = 0f
    private var flashI = 0
    private var timer = false
    private var zoom = 1f
    private var maxZ = 1f
    private var hasBox = false
    private val bx = RectF()
    private val bg = Executors.newSingleThreadExecutor()
    private val ana = Executors.newSingleThreadExecutor()
    private val noise by lazy { makeNoise() }
    private val names = listOf("Normal", "Vivo", "P&B", "Sépia", "Vintage", "Frio", "Quente", "Drama")

    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else hint.text = "Sem permissão da câmera. Ative nas configurações."
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun mark(v: TextView, on: Boolean) {
        v.background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(if (on) Color.rgb(255, 214, 10) else Color.argb(130, 30, 34, 40))
        }
        v.setTextColor(if (on) Color.BLACK else Color.WHITE)
    }

    private fun chip(t: String, f: (TextView) -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 14f; gravity = Gravity.CENTER
        setPadding(dp(12), dp(7), dp(12), dp(7))
        setOnClickListener { f(this) }
        mark(this, false)
    }

    private fun lp() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(4), 0, dp(4), 0) }

    private fun cell(v: View) = FrameLayout(this).apply {
        addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    private fun matrix(i: Int): ColorMatrix {
        val m = ColorMatrix()
        when (i) {
            1 -> m.setSaturation(1.6f)
            2 -> m.setSaturation(0f)
            3 -> m.set(floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f, .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            4 -> { m.setSaturation(.75f); m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, 18f, 0f, .95f, 0f, 0f, 10f, 0f, 0f, .82f, 0f, 6f, 0f, 0f, 0f, 1f, 0f))) }
            5 -> m.set(floatArrayOf(.92f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1.15f, 0f, 8f, 0f, 0f, 0f, 1f, 0f))
            6 -> m.set(floatArrayOf(1.12f, 0f, 0f, 0f, 8f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, .86f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            7 -> { m.setSaturation(1.15f); m.postConcat(ColorMatrix(floatArrayOf(1.35f, 0f, 0f, 0f, -45f, 0f, 1.35f, 0f, 0f, -45f, 0f, 0f, 1.35f, 0f, -45f, 0f, 0f, 0f, 1f, 0f))) }
        }
        return m
    }

    private fun applyFilter() {
        if (filter == 0) pv.setLayerType(View.LAYER_TYPE_NONE, null)
        else pv.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix(filter)) })
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val w = resources.displayMetrics.widthPixels
        val h = w * 4 / 3
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        pv = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        ov = OverlayView(this)
        hint = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10)); setBackgroundColor(Color.argb(140, 14, 17, 22))
            text = "Aponte para algo e siga as dicas"
        }
        val area = FrameLayout(this)
        area.addView(pv, FrameLayout.LayoutParams(w, h))
        area.addView(ov, FrameLayout.LayoutParams(w, h))

        val top = LinearLayout(this).apply { gravity = Gravity.CENTER }
        val flashNames = listOf("⚡ Off", "⚡ Auto", "⚡ On")
        top.addView(chip(flashNames[0]) { v -> flashI = (flashI + 1) % 3; v.text = flashNames[flashI]; mark(v, flashI > 0) }, lp())
        top.addView(chip("Grade") { v -> ov.grid = !ov.grid; mark(v, ov.grid); ov.invalidate() }.also { mark(it, true) }, lp())
        top.addView(chip("⏱ 3s") { v -> timer = !timer; mark(v, timer) }, lp())
        area.addView(top, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = dp(8) })
        area.addView(hint, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = dp(56) })

        val zr = LinearLayout(this).apply { gravity = Gravity.CENTER }
        for (z in listOf(1f, 2f, 5f)) zr.addView(chip("${z.toInt()}x") { setAuto(false); setZoom(z) }, lp())
        area.addView(zr, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = dp(8) })
        root.addView(area, FrameLayout.LayoutParams(w, h, Gravity.TOP))

        val fchips = ArrayList<TextView>()
        val frow = LinearLayout(this).apply { setPadding(dp(8), 0, dp(8), 0) }
        names.forEachIndexed { i, n ->
            val c = chip(n) { filter = i; fchips.forEachIndexed { j, t -> mark(t, j == i) }; applyFilter() }
            fchips.add(c); frow.addView(c, lp())
        }
        mark(fchips[0], true)
        val fscroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(frow) }

        val grow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(6), dp(16), dp(6)) }
        grow.addView(TextView(this).apply { text = "Grão"; setTextColor(Color.WHITE); textSize = 14f })
        grow.addView(SeekBar(this).apply {
            max = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { grain = p / 100f; ov.grain = grain; ov.invalidate() }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val shutter = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(6), Color.argb(120, 255, 255, 255)) }
            setOnClickListener { shoot() }
        }
        autoChip = chip("Auto") { setAuto(!auto) }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(16)) }
        row.addView(cell(chip("Virar") { front = !front; start() }), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(cell(shutter.also { it.layoutParams = FrameLayout.LayoutParams(dp(76), dp(76)) }), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(cell(autoChip), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(fscroll); addView(grow); addView(row) }
        root.addView(panel, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
        setAuto(true)

        ov.onTap = { x, y ->
            val c = cam
            if (c != null) c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(pv.meteringPointFactory.createPoint(x, y)).build())
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else askCam.launch(Manifest.permission.CAMERA)
    }

    private fun start() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            val p = f.get()
            val pr = Preview.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).build()
            pr.setSurfaceProvider(pv.surfaceProvider)
            val cap = ImageCapture.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            ic = cap
            val an = ImageAnalysis.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            an.setAnalyzer(ana) { img -> analyze(img) }
            p.unbindAll()
            zoom = 1f
            val c = p.bindToLifecycle(this, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, pr, cap, an)
            cam = c
            c.cameraInfo.zoomState.observe(this) { maxZ = it.maxZoomRatio }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setZoom(z: Float) {
        zoom = z.coerceIn(1f, max(1f, maxZ))
        cam?.cameraControl?.setZoomRatio(zoom)
    }

    private fun setAuto(on: Boolean) {
        auto = on; hasBox = false; ov.box = null; ov.ok = false
        mark(autoChip, on)
        hint.visibility = if (on) View.VISIBLE else View.GONE
        ov.invalidate()
    }

    private fun up(x: Float, y: Float, r: Int): Pair<Float, Float> = when (r) {
        90 -> Pair(1f - y, x)
        180 -> Pair(1f - x, 1f - y)
        270 -> Pair(y, 1f - x)
        else -> Pair(x, y)
    }

    private fun analyze(img: ImageProxy) {
        try {
            if (!auto) return
            val pl = img.planes[0]
            val buf = pl.buffer
            val rs = pl.rowStride
            val ps = pl.pixelStride
            val gw = 32
            val gh = 24
            val g = FloatArray(gw * gh)
            var sum = 0f
            for (j in 0 until gh) for (i in 0 until gw) {
                val x = ((i + .5f) / gw * img.width).toInt()
                val y = ((j + .5f) / gh * img.height).toInt()
                val v = (buf.get(y * rs + x * ps).toInt() and 0xFF) / 255f
                g[j * gw + i] = v; sum += v
            }
            val mean = sum / (gw * gh)
            val s = FloatArray(gw * gh)
            var sw = 0f; var sx = 0f; var sy = 0f
            for (j in 1 until gh - 1) for (i in 1 until gw - 1) {
                val e = abs(g[j * gw + i + 1] - g[j * gw + i - 1]) + abs(g[(j + 1) * gw + i] - g[(j - 1) * gw + i])
                val dc = hypot(i / (gw - 1f) - .5f, j / (gh - 1f) - .5f)
                val wt = (e * 3f + abs(g[j * gw + i] - mean)) * (1f - .6f * dc)
                s[j * gw + i] = wt; sw += wt; sx += wt * i / (gw - 1f); sy += wt * j / (gh - 1f)
            }
            if (sw < .01f) return
            val cx = sx / sw
            val cy = sy / sw
            var vx = 0f; var vy = 0f
            for (j in 1 until gh - 1) for (i in 1 until gw - 1) {
                val wt = s[j * gw + i]
                val p = i / (gw - 1f) - cx
                val q = j / (gh - 1f) - cy
                vx += wt * p * p; vy += wt * q * q
            }
            val hx = (2f * sqrt(vx / sw)).coerceIn(.1f, .5f)
            val hy = (2f * sqrt(vy / sw)).coerceIn(.1f, .5f)
            val rot = img.imageInfo.rotationDegrees
            val a = up(cx - hx, cy - hy, rot)
            val b = up(cx + hx, cy + hy, rot)
            var l = min(a.first, b.first)
            var r = max(a.first, b.first)
            if (front) { val tmp = 1f - r; r = 1f - l; l = tmp }
            val t = min(a.second, b.second)
            val bt = max(a.second, b.second)
            runOnUiThread { applyBox(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), bt.coerceIn(0f, 1f)) }
        } finally {
            img.close()
        }
    }

    private fun target(fill: Float, cx: Float, cy: Float): Pair<Float, Float> =
        if (fill > .6f) Pair(.5f, .5f) else Pair(if (cx < .5f) 1f / 3 else 2f / 3, if (cy < .5f) 1f / 3 else 2f / 3)

    private fun applyBox(l: Float, t: Float, r: Float, b: Float) {
        if (!auto) return
        val k = if (hasBox) .25f else 1f
        bx.set(bx.left + (l - bx.left) * k, bx.top + (t - bx.top) * k, bx.right + (r - bx.right) * k, bx.bottom + (b - bx.bottom) * k)
        hasBox = true
        val w = ov.width.toFloat()
        val h = ov.height.toFloat()
        ov.box = RectF(bx.left * w, bx.top * h, bx.right * w, bx.bottom * h)
        val fill = max(bx.width(), bx.height())
        if (fill < .55f || fill > .85f) setZoom(zoom * (.7f / fill).pow(.15f))
        val tg = target(fill, bx.centerX(), bx.centerY())
        val dx = bx.centerX() - tg.first
        val dy = bx.centerY() - tg.second
        val good = abs(dx) < .08f && abs(dy) < .08f && fill in .4f..1f
        ov.ok = good
        hint.text = when {
            good -> "Perfeito 👌"
            abs(dx) >= .08f -> if (dx > 0) "Mova o celular para a direita ➡" else "⬅ Mova o celular para a esquerda"
            dy > 0 -> "Incline o celular para baixo ⬇"
            else -> "Incline o celular para cima ⬆"
        }
        ov.invalidate()
    }

    private fun toast(t: String) = runOnUiThread { Toast.makeText(this, t, Toast.LENGTH_SHORT).show() }

    private fun shoot() {
        val c = ic ?: return
        c.flashMode = listOf(ImageCapture.FLASH_MODE_OFF, ImageCapture.FLASH_MODE_AUTO, ImageCapture.FLASH_MODE_ON)[flashI]
        val go = {
            c.takePicture(bg, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val rot = image.imageInfo.rotationDegrees
                    val src = image.toBitmap()
                    image.close()
                    save(src, rot)
                }
                override fun onError(exception: ImageCaptureException) { toast("Não consegui tirar a foto") }
            })
        }
        if (timer) { toast("Foto em 3 segundos"); Handler(Looper.getMainLooper()).postDelayed({ go() }, 3000) } else go()
    }

    private fun save(src: Bitmap, rot: Int) {
        val m = Matrix().apply { postRotate(rot.toFloat()); if (front) postScale(-1f, 1f) }
        val upright = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        src.recycle()
        val name = "Enquadra_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        out(upright, null, name)
        if (auto && hasBox && !ov.ok) {
            val fill = max(bx.width(), bx.height())
            val tg = target(fill, bx.centerX(), bx.centerY())
            val sc = .8f
            val x0 = (bx.centerX() - tg.first * sc).coerceIn(0f, 1f - sc)
            val y0 = (bx.centerY() - tg.second * sc).coerceIn(0f, 1f - sc)
            out(upright, RectF(x0, y0, x0 + sc, y0 + sc), name + "_auto")
        }
        upright.recycle()
        toast("Foto salva na galeria")
    }

    private fun out(up: Bitmap, cr: RectF?, name: String) {
        val l = ((cr?.left ?: 0f) * up.width).toInt()
        val t = ((cr?.top ?: 0f) * up.height).toInt()
        val w = (((cr?.right ?: 1f) - (cr?.left ?: 0f)) * up.width).toInt()
        val h = (((cr?.bottom ?: 1f) - (cr?.top ?: 0f)) * up.height).toInt()
        val o = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(o)
        cv.drawBitmap(up, Rect(l, t, l + w, t + h), Rect(0, 0, w, h), Paint().apply { colorFilter = ColorMatrixColorFilter(matrix(filter)); isFilterBitmap = true })
        if (grain > 0f) cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), grainPaint(noise, grain))
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Enquadra")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) contentResolver.openOutputStream(uri)?.use { o.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        o.recycle()
    }
}
