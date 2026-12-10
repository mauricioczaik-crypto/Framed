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
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {
    private lateinit var pv: PreviewView
    private lateinit var ov: OverlayView
    private lateinit var hint: TextView
    private lateinit var zoomRow: LinearLayout
    private lateinit var expBar: SeekBar
    private lateinit var grainBar: SeekBar
    private lateinit var filterScroll: HorizontalScrollView
    private lateinit var tabs: LinearLayout
    private lateinit var aiBtn: TextView
    private val fchips = ArrayList<TextView>()
    private val zchips = ArrayList<TextView>()
    private var cam: Camera? = null
    private var ic: ImageCapture? = null
    private var front = false
    private var ai = true
    private var userFilter = false
    private var filter = 0
    private var grain = 0f
    private var flashI = 0
    private var timerI = 0
    private var zoom = 1f
    private var minZ = 1f
    private var maxZ = 1f
    private var expLo = 0
    private var expHi = 0
    private var expStep = .33f
    private var curEv = 0
    private var lastEvT = 0L
    private var evPause = 0L
    private var zoomPause = 0L
    private var hasBox = false
    private val bx = RectF()
    private var curKind = "cena"
    private var lastMean = .45f
    private var lastSd = .2f
    private var sug = 0
    private var lastSug = -1
    private var stable = 0
    private var aiText = ""
    @Volatile private var busy = false
    @Volatile private var lastT = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()
    private val ana = Executors.newSingleThreadExecutor()
    private val noise by lazy { makeNoise() }
    private val hideExp = Runnable { expBar.visibility = View.GONE }
    private val names = listOf("Original", "Brilhante", "Cinematográfico", "Cardiff", "Moderno", "P&B", "Sépia", "Vintage", "Frio", "Quente")
    private val faceDet by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build()) }
    private val objDet by lazy { ObjectDetection.getClient(ObjectDetectorOptions.Builder().setDetectorMode(ObjectDetectorOptions.STREAM_MODE).enableMultipleObjects().build()) }
    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }

    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else hint.text = "Sem permissão da câmera. Ative nas configurações."
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun mark(v: TextView, on: Boolean) {
        v.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(if (on) Color.rgb(255, 214, 10) else Color.argb(120, 40, 44, 50))
        }
        v.setTextColor(if (on) Color.BLACK else Color.WHITE)
    }

    private fun chip(t: String, f: (TextView) -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 14f; gravity = Gravity.CENTER
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener { f(this) }
        mark(this, false)
    }

    private fun lp() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(3), 0, dp(3), 0) }

    private fun bar(t: String, f: (TextView) -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        setOnClickListener { f(this) }
    }

    private fun lit(v: TextView, on: Boolean) = v.setTextColor(if (on) Color.rgb(255, 214, 10) else Color.WHITE)

    private fun round(t: String, f: () -> Unit): TextView = TextView(this).apply {
        text = t; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(150, 50, 54, 60)) }
        setOnClickListener { f() }
    }

    private fun cell(v: View, size: Int): FrameLayout = FrameLayout(this).apply {
        addView(v, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
    }

    private fun fmat(i: Int): ColorMatrix {
        val m = ColorMatrix()
        when (i) {
            1 -> m.setSaturation(1.6f)
            2 -> { m.setSaturation(1.1f); m.postConcat(ColorMatrix(floatArrayOf(1.3f, 0f, 0f, 0f, -38f, 0f, 1.3f, 0f, 0f, -38f, 0f, 0f, 1.3f, 0f, -38f, 0f, 0f, 0f, 1f, 0f))) }
            3 -> { m.setSaturation(.9f); m.postConcat(ColorMatrix(floatArrayOf(1.04f, 0f, 0f, 0f, 8f, 0f, 1f, 0f, 0f, 4f, 0f, 0f, .94f, 0f, 2f, 0f, 0f, 0f, 1f, 0f))) }
            4 -> { m.setSaturation(.8f); m.postConcat(ColorMatrix(floatArrayOf(1.2f, 0f, 0f, 0f, -25f, 0f, 1.2f, 0f, 0f, -25f, 0f, 0f, 1.2f, 0f, -25f, 0f, 0f, 0f, 1f, 0f))) }
            5 -> m.setSaturation(0f)
            6 -> m.set(floatArrayOf(.393f, .769f, .189f, 0f, 0f, .349f, .686f, .168f, 0f, 0f, .272f, .534f, .131f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
            7 -> { m.setSaturation(.75f); m.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, 18f, 0f, .95f, 0f, 0f, 10f, 0f, 0f, .82f, 0f, 6f, 0f, 0f, 0f, 1f, 0f))) }
            8 -> m.set(floatArrayOf(.92f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1.15f, 0f, 8f, 0f, 0f, 0f, 1f, 0f))
            9 -> m.set(floatArrayOf(1.12f, 0f, 0f, 0f, 8f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, .86f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
        }
        return m
    }

    private fun enhance(mean: Float, sd: Float): ColorMatrix {
        val c = (.22f / sd.coerceAtLeast(.05f)).coerceIn(1f, 1.3f)
        val b = ((.46f - mean) * .6f).coerceIn(-.1f, .12f)
        val t = (.5f * (1f - c) + b) * 255f
        return ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f))
    }

    private fun applyFilter() {
        if (filter == 0) pv.setLayerType(View.LAYER_TYPE_NONE, null)
        else pv.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(fmat(filter)) })
    }

    private fun setFilter(i: Int, byUser: Boolean) {
        filter = i
        if (byUser) userFilter = true
        fchips.forEachIndexed { j, t -> mark(t, j == i) }
        applyFilter()
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val w = resources.displayMetrics.widthPixels
        val h = w * 4 / 3
        val mp = LinearLayout.LayoutParams.MATCH_PARENT
        val wc = LinearLayout.LayoutParams.WRAP_CONTENT
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }

        val flashN = listOf("⚡ Off", "⚡ Auto", "⚡ On")
        val timerN = listOf("⏱ Off", "⏱ 2s", "⏱ 5s", "⏱ 10s")
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(bar(flashN[0]) { v -> flashI = (flashI + 1) % 3; v.text = flashN[flashI]; lit(v, flashI > 0) })
        top.addView(bar(timerN[0]) { v -> timerI = (timerI + 1) % 4; v.text = timerN[timerI]; lit(v, timerI > 0) })
        top.addView(bar("▦ Grade") { v -> ov.grid = !ov.grid; lit(v, ov.grid); ov.invalidate() }.also { lit(it, true) })
        aiBtn = bar("✨ IA") { setAi(!ai) }
        lit(aiBtn, true)
        top.addView(aiBtn)
        root.addView(top, LinearLayout.LayoutParams(w, dp(48)))

        val area = FrameLayout(this)
        pv = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        ov = OverlayView(this)
        hint = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(Color.argb(130, 14, 17, 22))
            text = "Aponte para algo e siga as dicas"
        }
        expBar = SeekBar(this).apply {
            visibility = View.GONE
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) {
                    if (u) { evPause = System.currentTimeMillis() + 10000; setEv(p + expLo); removeCallbacks(hideExp); postDelayed(hideExp, 5000) }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        grainBar = SeekBar(this).apply {
            max = 100; visibility = View.GONE
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { grain = p / 100f; ov.grain = grain; ov.invalidate() }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        zoomRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), dp(4))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(Color.argb(110, 0, 0, 0)) }
        }
        area.addView(pv, FrameLayout.LayoutParams(mp, mp))
        area.addView(ov, FrameLayout.LayoutParams(mp, mp))
        area.addView(hint, FrameLayout.LayoutParams(mp, wc, Gravity.TOP))
        area.addView(grainBar, FrameLayout.LayoutParams((w * .8f).toInt(), wc, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(64) })
        area.addView(expBar, FrameLayout.LayoutParams((w * .8f).toInt(), wc, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(64) })
        area.addView(zoomRow, FrameLayout.LayoutParams(wc, wc, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        root.addView(area, LinearLayout.LayoutParams(w, h))

        val ctrl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val shutter = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(5), Color.argb(120, 255, 255, 255)) }
            setOnClickListener { shoot() }
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(cell(round("◐") { toggleFilters() }, 48), LinearLayout.LayoutParams(0, dp(96), 1f))
        row.addView(cell(shutter, 74), LinearLayout.LayoutParams(0, dp(96), 1f))
        row.addView(cell(round("⟳") { front = !front; start() }, 48), LinearLayout.LayoutParams(0, dp(96), 1f))
        ctrl.addView(row, LinearLayout.LayoutParams(w, dp(96)))

        tabs = LinearLayout(this).apply { gravity = Gravity.CENTER }
        for (n in listOf("RETRATO", "FOTO", "VÍDEO", "MAIS")) {
            tabs.addView(TextView(this).apply {
                text = n; textSize = 13f; gravity = Gravity.CENTER
                setTextColor(if (n == "FOTO") Color.WHITE else Color.GRAY)
                if (n == "FOTO") setTypeface(typeface, android.graphics.Typeface.BOLD)
                setOnClickListener { if (n != "FOTO") toast("$n: em breve") }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        ctrl.addView(tabs, LinearLayout.LayoutParams(w, dp(44)))

        val frow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        names.forEachIndexed { i, n ->
            val c = chip(n) { setFilter(i, true) }
            fchips.add(c); frow.addView(c, lp())
        }
        filterScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; visibility = View.GONE; addView(frow) }
        ctrl.addView(filterScroll, LinearLayout.LayoutParams(w, dp(44)))
        root.addView(ctrl, LinearLayout.LayoutParams(w, 0, 1f))
        setContentView(root)

        setFilter(0, false)
        buildZoom()
        ov.onTap = { x, y -> focusAt(x, y) }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else askCam.launch(Manifest.permission.CAMERA)
    }

    private fun toggleFilters() {
        val open = filterScroll.visibility != View.VISIBLE
        filterScroll.visibility = if (open) View.VISIBLE else View.GONE
        tabs.visibility = if (open) View.GONE else View.VISIBLE
        grainBar.visibility = if (open) View.VISIBLE else View.GONE
        if (open) expBar.visibility = View.GONE
    }

    private fun focusAt(x: Float, y: Float) {
        cam?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(pv.meteringPointFactory.createPoint(x, y)).build())
        if (grainBar.visibility != View.VISIBLE && expHi > expLo) {
            expBar.visibility = View.VISIBLE
            expBar.removeCallbacks(hideExp)
            expBar.postDelayed(hideExp, 5000)
        }
    }

    private fun setAi(on: Boolean) {
        ai = on; userFilter = false; hasBox = false; stable = 0
        ov.box = null; ov.ok = false
        lit(aiBtn, on)
        hint.visibility = if (on) View.VISIBLE else View.GONE
        ov.invalidate()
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
            hasBox = false
            val c = p.bindToLifecycle(this, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, pr, cap, an)
            cam = c
            val es = c.cameraInfo.exposureState
            expLo = es.exposureCompensationRange.lower
            expHi = es.exposureCompensationRange.upper
            expStep = es.exposureCompensationStep.toFloat()
            curEv = 0
            expBar.max = expHi - expLo
            expBar.progress = -expLo
            c.cameraInfo.zoomState.observe(this) { zs ->
                if (zs.minZoomRatio != minZ || zs.maxZoomRatio != maxZ) { minZ = zs.minZoomRatio; maxZ = zs.maxZoomRatio; buildZoom() }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun buildZoom() {
        zoomRow.removeAllViews(); zchips.clear()
        val vals = ArrayList<Float>()
        if (minZ < .95f) vals.add(max(.6f, minZ))
        vals.add(1f)
        for (z in listOf(2f, 3f, 5f, 10f)) { if (maxZ >= z) vals.add(z) }
        for (z in vals) {
            val label = if (z < 1f) "." + (z * 10f + .5f).toInt() else if (z == 1f) "1x" else "${z.toInt()}"
            val c = chip(label) { zoomPause = System.currentTimeMillis() + 5000; setZoom(z) }
            c.tag = z
            zchips.add(c); zoomRow.addView(c, lp())
        }
        hiliteZoom()
    }

    private fun hiliteZoom() {
        for (c in zchips) { val z = c.tag as Float; mark(c, abs(z - zoom) < .15f * z) }
    }

    private fun setZoom(z: Float) {
        zoom = z.coerceIn(minZ, max(minZ, maxZ))
        cam?.cameraControl?.setZoomRatio(zoom)
        hiliteZoom()
    }

    private fun setEv(i: Int) {
        curEv = i.coerceIn(expLo, max(expLo, expHi))
        cam?.cameraControl?.setExposureCompensationIndex(curEv)
        if (expBar.progress != curEv - expLo) expBar.progress = curEv - expLo
    }

    private fun suggest(l: List<String>, mean: Float): Int {
        val t = l.map { it.lowercase() }
        fun has(vararg k: String) = t.any { s -> k.any { s.contains(it) } }
        return when {
            has("sunset", "sunrise", "dusk", "dawn") -> 9
            has("food", "dish", "cuisine", "meal", "fruit", "dessert", "vegetable", "cake", "pizza") -> 1
            has("person", "face", "smile", "skin", "selfie", "hair", "head", "forehead", "cheek", "beard") -> 3
            has("sky", "cloud", "sea", "ocean", "water", "beach", "lake", "snow", "mountain") -> 8
            has("flower", "plant", "tree", "leaf", "grass", "garden", "nature") -> 1
            has("building", "architecture", "city", "street", "tower", "bridge", "skyscraper") -> 2
            mean < .18f -> 4
            else -> 0
        }
    }

    private fun sceneName(s: Int) = when (s) {
        1 -> "cores vivas"; 2 -> "cidade"; 3 -> "pessoa"; 4 -> "pouca luz"; 8 -> "céu ou água"; 9 -> "pôr do sol"; else -> "cena comum"
    }

    private fun analyze(img: ImageProxy) {
        val now = System.currentTimeMillis()
        if (!ai || busy || now - lastT < 350) { img.close(); return }
        busy = true; lastT = now
        val rot = img.imageInfo.rotationDegrees
        val bmp: Bitmap? = try { img.toBitmap() } catch (e: Exception) { null } finally { img.close() }
        if (bmp == null) { busy = false; return }
        try {
            val up = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
            if (up !== bmp) bmp.recycle()
            val uw = up.width.toFloat()
            val uh = up.height.toFloat()
            val gw = 24
            val gh = 32
            val small = Bitmap.createScaledBitmap(up, gw, gh, true)
            val px = IntArray(gw * gh)
            small.getPixels(px, 0, gw, 0, 0, gw, gh)
            small.recycle()
            val g = FloatArray(gw * gh) { i -> (.299f * Color.red(px[i]) + .587f * Color.green(px[i]) + .114f * Color.blue(px[i])) / 255f }
            var total = 0f
            for (v in g) total += v
            val mean = total / g.size
            var vr = 0f
            for (v in g) vr += (v - mean) * (v - mean)
            val sd = sqrt(vr / g.size)

            val s = FloatArray(gw * gh)
            var sw = 0f; var sx = 0f; var sy = 0f
            for (j in 1 until gh - 1) for (i in 1 until gw - 1) {
                val e = abs(g[j * gw + i + 1] - g[j * gw + i - 1]) + abs(g[(j + 1) * gw + i] - g[(j - 1) * gw + i])
                val dc = hypot(i / (gw - 1f) - .5f, j / (gh - 1f) - .5f)
                val wt = (e * 3f + abs(g[j * gw + i] - mean)) * (1f - .6f * dc)
                s[j * gw + i] = wt; sw += wt; sx += wt * i / (gw - 1f); sy += wt * j / (gh - 1f)
            }
            var fb: RectF? = null
            if (sw > .01f) {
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
                fb = RectF(cx - hx, cy - hy, cx + hx, cy + hy)
            }
            val fallback = fb

            val inp = InputImage.fromBitmap(up, 0)
            val tf = faceDet.process(inp)
            val tobj = objDet.process(inp)
            val tl = labeler.process(inp)
            val ex = ContextCompat.getMainExecutor(this)
            var pending = 3
            fun done() {
                pending--
                if (pending == 0) {
                    try {
                        val faces: List<Face> = if (tf.isSuccessful) (tf.result ?: emptyList()) else emptyList()
                        val objs: List<DetectedObject> = if (tobj.isSuccessful) (tobj.result ?: emptyList()) else emptyList()
                        val labs: List<ImageLabel> = if (tl.isSuccessful) (tl.result ?: emptyList()) else emptyList()
                        onAi(faces, objs, labs, uw, uh, mean, sd, fallback)
                    } finally {
                        busy = false
                        up.recycle()
                    }
                }
            }
            tf.addOnCompleteListener(ex) { done() }
            tobj.addOnCompleteListener(ex) { done() }
            tl.addOnCompleteListener(ex) { done() }
        } catch (e: Exception) {
            busy = false
        }
    }

    private fun onAi(faces: List<Face>, objs: List<DetectedObject>, labs: List<ImageLabel>, uw: Float, uh: Float, mean: Float, sd: Float, fb: RectF?) {
        if (!ai) return
        lastMean = mean; lastSd = sd
        sug = suggest(labs.map { it.text }, mean)
        if (sug == lastSug) stable++ else { lastSug = sug; stable = 0 }
        if (!userFilter && stable >= 2 && filter != sug) setFilter(sug, false)
        autoExposure(mean)
        val fi = if (userFilter) filter else sug
        aiText = "✨ IA: " + sceneName(sug) + " · filtro " + names[fi] + (if (curEv != 0) " · exposição " + (if (curEv > 0) "+" else "") + curEv else "")

        var kind = "cena"
        var rect: RectF? = null
        if (faces.isNotEmpty()) {
            kind = "rosto"
            val u = RectF(faces[0].boundingBox)
            for (f in faces) u.union(RectF(f.boundingBox))
            val bw = u.width() * 1.8f
            val bh = u.height() * 2.8f
            val top = u.top - u.height() * .4f
            rect = RectF(u.centerX() - bw / 2f, top, u.centerX() + bw / 2f, top + bh)
        } else if (objs.isNotEmpty()) {
            kind = "objeto"
            val o = objs.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            if (o != null) rect = RectF(o.boundingBox)
        } else if (fb != null) {
            rect = RectF(fb.left * uw, fb.top * uh, fb.right * uw, fb.bottom * uh)
        }
        val rc = rect
        if (rc == null) {
            ov.box = null; ov.ok = false; hasBox = false
            hint.text = "Procurando um assunto…\n" + aiText
            ov.invalidate()
            return
        }
        var l = (rc.left / uw).coerceIn(0f, 1f)
        var r = (rc.right / uw).coerceIn(0f, 1f)
        val t = (rc.top / uh).coerceIn(0f, 1f)
        val b = (rc.bottom / uh).coerceIn(0f, 1f)
        if (front) { val x = 1f - r; r = 1f - l; l = x }
        applyBox(l, t, r, b, kind, mean)
    }

    private fun autoExposure(mean: Float) {
        val now = System.currentTimeMillis()
        if (now < evPause || now - lastEvT < 1200 || expHi == expLo) return
        val d = ln(.45f / mean.coerceAtLeast(.03f)) / ln(2f)
        if (abs(d) < .35f) return
        val steps = Math.round(d / expStep * .6f)
        if (steps == 0) return
        lastEvT = now
        setEv(curEv + steps)
    }

    private fun target(kind: String, fill: Float, cx: Float, cy: Float): Pair<Float, Float> = when {
        kind == "rosto" -> Pair(.5f, .45f)
        fill > .6f -> Pair(.5f, .5f)
        else -> Pair(if (cx < .5f) 1f / 3 else 2f / 3, if (cy < .5f) 1f / 3 else 2f / 3)
    }

    private fun applyBox(l: Float, t: Float, r: Float, b: Float, kind: String, mean: Float) {
        curKind = kind
        val k = if (hasBox) .3f else 1f
        bx.set(bx.left + (l - bx.left) * k, bx.top + (t - bx.top) * k, bx.right + (r - bx.right) * k, bx.bottom + (b - bx.bottom) * k)
        hasBox = true
        val w = ov.width.toFloat()
        val h = ov.height.toFloat()
        ov.box = RectF(bx.left * w, bx.top * h, bx.right * w, bx.bottom * h)
        val fill = max(bx.width(), bx.height()).coerceAtLeast(.05f)
        val want = if (kind == "rosto") .6f else .7f
        if (System.currentTimeMillis() > zoomPause && (fill < want - .15f || fill > want + .2f)) {
            setZoom(min(5f, zoom * (want / fill).pow(.2f)))
        }
        val tg = target(kind, fill, bx.centerX(), bx.centerY())
        val dx = bx.centerX() - tg.first
        val dy = bx.centerY() - tg.second
        val good = abs(dx) < .08f && abs(dy) < .08f && fill in .35f..1f
        ov.ok = good
        val tip = when {
            mean < .12f -> "Muito escuro: ligue o flash ou procure luz"
            good -> "Perfeito 👌"
            abs(dx) >= .08f -> if (dx > 0) "Mova o celular para a direita ➡" else "⬅ Mova o celular para a esquerda"
            dy > 0 -> "Incline o celular para baixo ⬇"
            else -> "Incline o celular para cima ⬆"
        }
        hint.text = tip + "\n" + aiText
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
        val sec = listOf(0, 2, 5, 10)[timerI]
        if (sec > 0) { toast("Foto em $sec segundos"); handler.postDelayed({ go() }, sec * 1000L) } else go()
    }

    private fun save(src: Bitmap, rot: Int) {
        val m = Matrix().apply { postRotate(rot.toFloat()); if (front) postScale(-1f, 1f) }
        val upright = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (upright !== src) src.recycle()
        val name = "Enquadra_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        out(upright, null, fmat(filter), name)
        if (ai) {
            var crop: RectF? = null
            if (hasBox && !ov.ok) {
                val fill = max(bx.width(), bx.height())
                val tg = target(curKind, fill, bx.centerX(), bx.centerY())
                val sc = .8f
                val x0 = (bx.centerX() - tg.first * sc).coerceIn(0f, 1f - sc)
                val y0 = (bx.centerY() - tg.second * sc).coerceIn(0f, 1f - sc)
                crop = RectF(x0, y0, x0 + sc, y0 + sc)
            }
            val cm = ColorMatrix(fmat(if (userFilter) filter else sug))
            cm.postConcat(enhance(lastMean, lastSd))
            out(upright, crop, cm, name + "_IA")
        }
        upright.recycle()
        toast(if (ai) "Salvei a foto e a versão IA" else "Foto salva na galeria")
    }

    private fun out(up: Bitmap, cr: RectF?, cm: ColorMatrix, name: String) {
        val l = ((cr?.left ?: 0f) * up.width).toInt()
        val t = ((cr?.top ?: 0f) * up.height).toInt()
        val w = (((cr?.right ?: 1f) - (cr?.left ?: 0f)) * up.width).toInt()
        val h = (((cr?.bottom ?: 1f) - (cr?.top ?: 0f)) * up.height).toInt()
        if (w <= 0 || h <= 0) return
        val o = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(o)
        cv.drawBitmap(up, Rect(l, t, l + w, t + h), Rect(0, 0, w, h), Paint().apply { colorFilter = ColorMatrixColorFilter(cm); isFilterBitmap = true })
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
