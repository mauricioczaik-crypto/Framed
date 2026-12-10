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
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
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
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {
    private lateinit var pv: PreviewView
    private lateinit var ov: OverlayView
    private lateinit var zoomRow: LinearLayout
    private lateinit var expBar: SeekBar
    private lateinit var grainBar: SeekBar
    private lateinit var filterScroll: HorizontalScrollView
    private lateinit var tabs: LinearLayout
    private lateinit var aiBtn: TextView
    private lateinit var cdText: TextView
    private lateinit var flashView: View
    private lateinit var shutterView: View
    private val fchips = ArrayList<TextView>()
    private val zchips = ArrayList<TextView>()
    private var zHi = -1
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
    private var zoomGoal = 1f
    private var zoomRef = 1f
    private var minZ = 1f
    private var maxZ = 1f
    private var expLo = 0
    private var expHi = 0
    private var expStep = .33f
    private var curEv = 0
    private var lastEvT = 0L
    private var evPause = 0L
    private var zoomPause = 0L
    private var goal: RectF? = null
    private var goalT = 0L
    private var alignedAt = 0L
    private var tagName = ""
    private var sideX = 2f / 3f
    private var sideY = 2f / 3f
    private var dispInit = false
    private val disp = RectF()
    private var lastFrameNs = 0L
    private var lastMean = .45f
    private var lastSd = .2f
    private var sug = 0
    private var lastSug = -1
    private var stable = 0
    private var labels: List<String> = emptyList()
    @Volatile private var lastLabelT = 0L
    @Volatile private var busy = false
    @Volatile private var lastT = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()
    private val ana = Executors.newSingleThreadExecutor()
    private val noise by lazy { makeNoise() }
    private val hideExp = Runnable { expBar.visibility = View.GONE }
    private val names = listOf("Original", "Brilhante", "Cinematográfico", "Cardiff", "Moderno", "P&B", "Sépia", "Vintage", "Frio", "Quente", "Paisagem", "Interior")
    private val faceDet by lazy { FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build()) }
    private val objDet by lazy { ObjectDetection.getClient(ObjectDetectorOptions.Builder().setDetectorMode(ObjectDetectorOptions.STREAM_MODE).enableMultipleObjects().build()) }
    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }

    private val pt = mapOf(
        "car" to "Carro", "vehicle" to "Veículo", "land vehicle" to "Veículo", "motor vehicle" to "Veículo", "wheel" to "Roda", "tire" to "Pneu",
        "bicycle" to "Bicicleta", "motorcycle" to "Moto", "bus" to "Ônibus", "truck" to "Caminhão", "boat" to "Barco", "ship" to "Navio", "airplane" to "Avião",
        "person" to "Pessoa", "face" to "Rosto", "smile" to "Sorriso", "dog" to "Cachorro", "cat" to "Gato", "bird" to "Pássaro", "animal" to "Animal", "pet" to "Pet",
        "plant" to "Planta", "flower" to "Flor", "tree" to "Árvore", "grass" to "Grama", "forest" to "Floresta", "garden" to "Jardim",
        "sky" to "Céu", "cloud" to "Nuvem", "sea" to "Mar", "ocean" to "Oceano", "water" to "Água", "beach" to "Praia", "lake" to "Lago", "mountain" to "Montanha", "snow" to "Neve", "sunset" to "Pôr do sol",
        "building" to "Prédio", "house" to "Casa", "tower" to "Torre", "bridge" to "Ponte", "road" to "Rua", "street" to "Rua", "city" to "Cidade", "architecture" to "Arquitetura",
        "food" to "Comida", "dish" to "Prato", "fruit" to "Fruta", "cake" to "Bolo", "pizza" to "Pizza", "drink" to "Bebida", "coffee" to "Café", "cup" to "Copo", "bottle" to "Garrafa",
        "table" to "Mesa", "chair" to "Cadeira", "furniture" to "Móvel", "couch" to "Sofá", "bed" to "Cama", "room" to "Cômodo", "window" to "Janela", "door" to "Porta",
        "book" to "Livro", "laptop" to "Notebook", "computer" to "Computador", "television" to "TV", "toy" to "Brinquedo", "shoe" to "Sapato", "clothing" to "Roupa", "hat" to "Chapéu"
    )

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(ns: Long) {
            val dt = if (lastFrameNs == 0L) .016f else ((ns - lastFrameNs) / 1e9f).coerceIn(.001f, .05f)
            lastFrameNs = ns
            tick(dt)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else toast("Sem permissão da câmera. Ative nas configurações.")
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
            10 -> { m.setSaturation(1.35f); m.postConcat(ColorMatrix(floatArrayOf(1.12f, 0f, 0f, 0f, -15f, 0f, 1.12f, 0f, 0f, -15f, 0f, 0f, 1.12f, 0f, -15f, 0f, 0f, 0f, 1f, 0f))) }
            11 -> m.set(floatArrayOf(1.06f, 0f, 0f, 0f, 6f, 0f, 1.02f, 0f, 0f, 4f, 0f, 0f, .96f, 0f, 0f, 0f, 0f, 0f, 1f, 0f))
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
        flashView = View(this).apply { setBackgroundColor(Color.WHITE); alpha = 0f }
        cdText = TextView(this).apply {
            textSize = 96f; setTextColor(Color.WHITE); setShadowLayer(12f, 0f, 0f, Color.BLACK); visibility = View.GONE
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
                override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) { grain = p / 100f; ov.grain = grain }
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
        area.addView(flashView, FrameLayout.LayoutParams(mp, mp))
        area.addView(cdText, FrameLayout.LayoutParams(wc, wc, Gravity.CENTER))
        area.addView(grainBar, FrameLayout.LayoutParams((w * .8f).toInt(), wc, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(64) })
        area.addView(expBar, FrameLayout.LayoutParams((w * .8f).toInt(), wc, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(64) })
        area.addView(zoomRow, FrameLayout.LayoutParams(wc, wc, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
        root.addView(area, LinearLayout.LayoutParams(w, h))

        val ctrl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        shutterView = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(5), Color.argb(120, 255, 255, 255)) }
            setOnClickListener { shoot() }
        }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(cell(round("◐") { toggleFilters() }, 48), LinearLayout.LayoutParams(0, dp(96), 1f))
        row.addView(cell(shutterView, 74), LinearLayout.LayoutParams(0, dp(96), 1f))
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
        ov.onPinch = { f ->
            val z = (zoom * f).coerceIn(minZ, max(minZ, maxZ))
            zoomPause = System.currentTimeMillis() + 6000
            zoomGoal = z
            applyZoom(z)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else askCam.launch(Manifest.permission.CAMERA)
    }

    override fun onResume() {
        super.onResume()
        lastFrameNs = 0L
        Choreographer.getInstance().postFrameCallback(frame)
    }

    override fun onPause() {
        super.onPause()
        Choreographer.getInstance().removeFrameCallback(frame)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) { shoot(); return true }
        return super.onKeyDown(keyCode, event)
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
        ai = on; userFilter = false; stable = 0; goal = null; dispInit = false
        zoomGoal = zoom
        ov.box = null; ov.ok = false; ov.aim = false; ov.label = ""
        lit(aiBtn, on)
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
            zoom = 1f; zoomGoal = 1f; zoomRef = 1f
            goal = null; dispInit = false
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
        zoomRow.removeAllViews(); zchips.clear(); zHi = -1
        val vals = ArrayList<Float>()
        if (minZ < .95f) vals.add(max(.6f, minZ))
        vals.add(1f)
        for (z in listOf(2f, 3f, 5f, 10f)) { if (maxZ >= z) vals.add(z) }
        for (z in vals) {
            val label = if (z < 1f) "." + (z * 10f + .5f).toInt() else if (z == 1f) "1x" else "${z.toInt()}"
            val c = chip(label) { zoomPause = System.currentTimeMillis() + 6000; zoomGoal = z.coerceIn(minZ, max(minZ, maxZ)) }
            c.tag = z
            zchips.add(c); zoomRow.addView(c, lp())
        }
        hiliteZoom()
    }

    private fun hiliteZoom() {
        var bi = -1
        var bd = 1e9f
        zchips.forEachIndexed { i, c -> val d = abs((c.tag as Float) - zoom); if (d < bd) { bd = d; bi = i } }
        if (bi == zHi) return
        zHi = bi
        zchips.forEachIndexed { i, c -> mark(c, i == bi) }
    }

    private fun applyZoom(z: Float) {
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
        val w = HashSet<String>()
        for (x in l) for (p in x.lowercase().split(" ", "-")) w.add(p)
        fun has(vararg k: String) = k.any { w.contains(it) }
        return when {
            has("sunset", "sunrise", "dusk", "dawn") -> 9
            has("person", "face", "smile", "skin", "selfie", "hair", "forehead", "cheek", "beard", "eyebrow", "lip", "nose", "chin") -> 3
            has("food", "dish", "cuisine", "meal", "fruit", "dessert", "vegetable", "cake", "pizza", "drink") -> 1
            has("landscape", "sky", "cloud", "mountain", "hill", "field", "horizon", "nature", "grassland", "valley", "sea", "ocean", "beach", "lake", "water", "snow", "forest", "tree", "plant", "flower", "grass", "garden") -> 10
            has("room", "interior", "ceiling", "floor", "furniture", "wall", "bedroom", "kitchen", "couch", "table", "chair") -> 11
            has("building", "architecture", "city", "street", "tower", "bridge", "skyscraper", "house", "facade", "car", "vehicle") -> 2
            mean < .18f -> 4
            else -> 0
        }
    }

    private fun ptLabel(l: List<String>): String {
        for (x in l) { val v = pt[x.lowercase()]; if (v != null) return v }
        return l.firstOrNull() ?: ""
    }

    private fun analyze(img: ImageProxy) {
        val now = System.currentTimeMillis()
        if (!ai || busy || now - lastT < 120) { img.close(); return }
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
            var sw = 0f
            for (j in 1 until gh - 1) for (i in 1 until gw - 1) {
                val e = abs(g[j * gw + i + 1] - g[j * gw + i - 1]) + abs(g[(j + 1) * gw + i] - g[(j - 1) * gw + i])
                val wt = e * 3f + abs(g[j * gw + i] - mean)
                s[j * gw + i] = wt; sw += wt
            }
            var win: RectF? = null
            if (sw > .01f) {
                val wc = 16
                val hc = 21
                val sat = FloatArray((gw + 1) * (gh + 1))
                for (j in 0 until gh) for (i in 0 until gw) {
                    sat[(j + 1) * (gw + 1) + i + 1] = s[j * gw + i] + sat[j * (gw + 1) + i + 1] + sat[(j + 1) * (gw + 1) + i] - sat[j * (gw + 1) + i]
                }
                var best = -1f
                var bi = 0
                var bj = 0
                for (j in 0..(gh - hc)) for (i in 0..(gw - wc)) {
                    val tot = sat[(j + hc) * (gw + 1) + i + wc] - sat[j * (gw + 1) + i + wc] - sat[(j + hc) * (gw + 1) + i] + sat[j * (gw + 1) + i]
                    val ccx = (i + wc / 2f) / gw - .5f
                    val ccy = (j + hc / 2f) / gh - .5f
                    val score = tot * (1f - .5f * hypot(ccx, ccy))
                    if (score > best) { best = score; bi = i; bj = j }
                }
                win = RectF(bi.toFloat() / gw, bj.toFloat() / gh, (bi + wc).toFloat() / gw, (bj + hc).toFloat() / gh)
            }
            val fallback = win

            val inp = InputImage.fromBitmap(up, 0)
            val runLabel = now - lastLabelT > 1500
            if (runLabel) lastLabelT = now
            val tf = faceDet.process(inp)
            val tobj = objDet.process(inp)
            val tl = if (runLabel) labeler.process(inp) else null
            val ex = ContextCompat.getMainExecutor(this)
            var pending = if (runLabel) 3 else 2
            fun done() {
                pending--
                if (pending == 0) {
                    try {
                        val faces: List<Face> = if (tf.isSuccessful) (tf.result ?: emptyList()) else emptyList()
                        val objs: List<DetectedObject> = if (tobj.isSuccessful) (tobj.result ?: emptyList()) else emptyList()
                        if (tl != null && tl.isSuccessful) {
                            val labs: List<ImageLabel> = tl.result ?: emptyList()
                            labels = labs.sortedByDescending { it.confidence }.map { it.text }
                        }
                        onAi(faces, objs, uw, uh, mean, sd, fallback)
                    } finally {
                        busy = false
                        up.recycle()
                    }
                }
            }
            tf.addOnCompleteListener(ex) { done() }
            tobj.addOnCompleteListener(ex) { done() }
            tl?.addOnCompleteListener(ex) { done() }
        } catch (e: Exception) {
            busy = false
        }
    }

    private fun compose(cx: Float, cy: Float, sw: Float, sh: Float, face: Boolean): RectF {
        val bh = (max(sw, sh) / (if (face) .42f else .5f)).coerceIn(.4f, .85f)
        if (abs(cx - .5f) > .08f) sideX = if (cx < .5f) 1f / 3f else 2f / 3f
        if (abs(cy - .5f) > .08f) sideY = if (cy < .5f) 1f / 3f else 2f / 3f
        val fx = if (face) .5f else sideX
        val fy = if (face) .38f else sideY
        val l = (cx - fx * bh).coerceIn(0f, 1f - bh)
        val t = (cy - fy * bh).coerceIn(0f, 1f - bh)
        return RectF(l, t, l + bh, t + bh)
    }

    private fun onAi(faces: List<Face>, objs: List<DetectedObject>, uw: Float, uh: Float, mean: Float, sd: Float, win: RectF?) {
        if (!ai) return
        lastMean = mean; lastSd = sd
        sug = suggest(labels, mean)
        if (sug == lastSug) stable++ else { lastSug = sug; stable = 0 }
        if (!userFilter && stable >= 2 && filter != sug) setFilter(sug, false)
        autoExposure(mean)

        var box: RectF? = null
        var name = ptLabel(labels)
        if (faces.isNotEmpty()) {
            val u = RectF(faces[0].boundingBox)
            for (f in faces) u.union(RectF(f.boundingBox))
            box = compose(u.centerX() / uw, u.centerY() / uh, u.width() / uw, u.height() / uh, true)
            name = if (faces.size > 1) "Pessoas" else "Pessoa"
        } else {
            var best: DetectedObject? = null
            var bs = 0f
            for (o in objs) {
                val b = o.boundingBox
                val a = b.width() * b.height() / (uw * uh)
                if (a < .02f) continue
                val sc = a * (1.5f - hypot(b.exactCenterX() / uw - .5f, b.exactCenterY() / uh - .5f))
                if (sc > bs) { bs = sc; best = o }
            }
            val o = best
            if (o != null) {
                val b = o.boundingBox
                box = compose(b.exactCenterX() / uw, b.exactCenterY() / uh, b.width() / uw, b.height() / uh, false)
            } else if (win != null) {
                box = RectF(win)
            }
        }
        val bx = box ?: return
        if (front) { val x = 1f - bx.right; bx.right = 1f - bx.left; bx.left = x }
        setGoal(bx, name)
    }

    private fun setGoal(n: RectF, name: String) {
        val now = System.currentTimeMillis()
        val g = goal
        if (g == null) {
            goal = RectF(n)
        } else {
            val f = if (zoomRef > 0f) zoom / zoomRef else 1f
            val ol = .5f + (g.left - .5f) * f
            val ot = .5f + (g.top - .5f) * f
            val orr = .5f + (g.right - .5f) * f
            val ob = .5f + (g.bottom - .5f) * f
            goal = RectF(ol + (n.left - ol) * .6f, ot + (n.top - ot) * .6f, orr + (n.right - orr) * .6f, ob + (n.bottom - ob) * .6f)
        }
        zoomRef = zoom
        goalT = now
        tagName = name
        val gr = goal ?: return
        val fill = max(gr.width(), gr.height()).coerceAtLeast(.2f)
        val dist = hypot(gr.centerX() - .5f, (gr.centerY() - .5f) * 4f / 3f)
        if (dist < .10f) {
            alignedAt = now
            if (now > zoomPause) zoomGoal = (zoom * .9f / fill).coerceIn(minZ, min(5f, max(minZ, maxZ)))
        } else if (zoomGoal > 1.05f && now - alignedAt > 1200 && now > zoomPause) {
            zoomGoal = 1f
        }
    }

    private fun tick(dt: Float) {
        if (abs(zoomGoal - zoom) > .003f) applyZoom(zoom + (zoomGoal - zoom) * (1f - exp(-dt * 5f)))
        val now = System.currentTimeMillis()
        val g = goal
        if (g != null && now - goalT > 1600) {
            goal = null
            if (now > zoomPause) zoomGoal = 1f
        }
        val gg = goal
        if (!ai || gg == null) {
            dispInit = false
            if (ov.box != null) { ov.box = null; ov.aim = false; ov.ok = false; ov.label = ""; ov.invalidate() }
            return
        }
        val f = if (zoomRef > 0f) zoom / zoomRef else 1f
        val tl = .5f + (gg.left - .5f) * f
        val tt = .5f + (gg.top - .5f) * f
        val tr = .5f + (gg.right - .5f) * f
        val tb = .5f + (gg.bottom - .5f) * f
        if (!dispInit) {
            disp.set(tl, tt, tr, tb); dispInit = true
        } else {
            val a = 1f - exp(-dt * 14f)
            disp.set(disp.left + (tl - disp.left) * a, disp.top + (tt - disp.top) * a, disp.right + (tr - disp.right) * a, disp.bottom + (tb - disp.bottom) * a)
        }
        val w = ov.width.toFloat()
        val h = ov.height.toFloat()
        ov.box = RectF(disp.left * w, disp.top * h, disp.right * w, disp.bottom * h)
        val fill = max(disp.width(), disp.height())
        val dist = hypot(disp.centerX() - .5f, (disp.centerY() - .5f) * 4f / 3f)
        val aligned = dist < .10f
        val okNow = aligned && fill > .78f
        if (okNow && !ov.ok) ov.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        ov.ok = okNow
        ov.aim = !aligned
        ov.label = tagName
        ov.invalidate()
    }

    private fun autoExposure(mean: Float) {
        val now = System.currentTimeMillis()
        if (now < evPause || now - lastEvT < 1200 || expHi == expLo) return
        val d = ln(.5f / mean.coerceAtLeast(.03f)) / ln(2f)
        if (abs(d) < .35f) return
        val steps = Math.round(d / expStep * .5f)
        if (steps == 0) return
        lastEvT = now
        setEv((curEv + steps).coerceIn(-3, 3))
    }

    private fun toast(t: String) = runOnUiThread { Toast.makeText(this, t, Toast.LENGTH_SHORT).show() }

    private fun shoot() {
        val c = ic ?: return
        c.flashMode = listOf(ImageCapture.FLASH_MODE_OFF, ImageCapture.FLASH_MODE_AUTO, ImageCapture.FLASH_MODE_ON)[flashI]
        val sec = listOf(0, 2, 5, 10)[timerI]
        if (sec > 0) countdown(sec) { capture(c) } else capture(c)
    }

    private fun countdown(n: Int, then: () -> Unit) {
        if (n <= 0) { cdText.visibility = View.GONE; then(); return }
        cdText.text = n.toString()
        cdText.visibility = View.VISIBLE
        handler.postDelayed({ countdown(n - 1, then) }, 1000)
    }

    private fun capture(c: ImageCapture) {
        shutterView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        flashView.alpha = .85f
        flashView.animate().alpha(0f).setDuration(240).start()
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

    private fun currentGoal(): RectF? {
        val g = goal ?: return null
        val f = if (zoomRef > 0f) zoom / zoomRef else 1f
        val l = (.5f + (g.left - .5f) * f).coerceIn(0f, 1f)
        val t = (.5f + (g.top - .5f) * f).coerceIn(0f, 1f)
        val r = (.5f + (g.right - .5f) * f).coerceIn(0f, 1f)
        val b = (.5f + (g.bottom - .5f) * f).coerceIn(0f, 1f)
        if (r - l < .3f || b - t < .3f) return null
        return RectF(l, t, r, b)
    }

    private fun save(src: Bitmap, rot: Int) {
        val m = Matrix().apply { postRotate(rot.toFloat()); if (front) postScale(-1f, 1f) }
        val upright = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (upright !== src) src.recycle()
        val name = "Enquadra_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        out(upright, null, fmat(filter), name)
        if (ai) {
            val crop = if (ov.ok) null else currentGoal()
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
