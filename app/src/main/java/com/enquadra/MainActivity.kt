package com.enquadra

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

class MainActivity : ComponentActivity(), SensorEventListener {
    private lateinit var previewView: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var hint: TextView
    private lateinit var sm: SensorManager
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    private val fovDeg = 56.0

    private val rm = FloatArray(9)
    private var haveRot = false
    private var minZ = 1f
    private var maxZ = 1f
    private var zoom = 1f
    private var locked = false
    private val wt = FloatArray(3)
    private var boxWTan = 0f
    private var boxHTan = 0f
    private var zTarget = 1f

    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else hint.text = "Sem permissão da câmera. Ative nas configurações do celular."
    }

    private fun tanW(z: Float): Float = (tan(Math.toRadians(fovDeg / 2.0)) / z).toFloat()
    private fun tanH(z: Float): Float = tanW(z) * 4f / 3f

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        sm = getSystemService(SENSOR_SERVICE) as SensorManager
        val dm = resources.displayMetrics
        val d = dm.density
        val w = dm.widthPixels
        val h = w * 4 / 3

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val area = FrameLayout(this)
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        overlay = OverlayView(this)
        hint = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            setPadding(24, 18, 24, 18); setBackgroundColor(Color.argb(150, 14, 17, 22))
            text = IDLE
        }
        area.addView(previewView, FrameLayout.LayoutParams(w, h))
        area.addView(overlay, FrameLayout.LayoutParams(w, h))
        area.addView(hint, FrameLayout.LayoutParams(w, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        root.addView(area, FrameLayout.LayoutParams(w, h, Gravity.TOP))

        val shutter = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.WHITE)
                setStroke((8 * d).toInt(), Color.argb(120, 255, 255, 255))
            }
            setOnClickListener { takePhoto() }
        }
        val size = (84 * d).toInt()
        root.addView(shutter, FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = (40 * d).toInt() })

        val clear = TextView(this).apply {
            text = "Limpar"; setTextColor(Color.WHITE); textSize = 17f
            setPadding((18 * d).toInt(), (12 * d).toInt(), (18 * d).toInt(), (12 * d).toInt())
            setOnClickListener { clearLock() }
        }
        root.addView(clear, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            bottomMargin = (58 * d).toInt(); marginStart = (16 * d).toInt()
        })
        setContentView(root)

        overlay.onStart = { clearLock() }
        overlay.onLock = { r -> lockOn(r) }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else askCam.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val prev = Preview.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).build()
            prev.setSurfaceProvider(previewView.surfaceProvider)
            val ic = ImageCapture.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .build()
            imageCapture = ic
            provider.unbindAll()
            val cam = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, prev, ic)
            camera = cam
            cam.cameraInfo.zoomState.observe(this) { zs ->
                minZ = zs.minZoomRatio
                maxZ = zs.maxZoomRatio
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun applyZoom(z: Float) {
        val zz = z.coerceIn(minZ, max(minZ, maxZ))
        zoom = zz
        camera?.cameraControl?.setZoomRatio(zz)
    }

    private fun clearLock() {
        locked = false
        overlay.box = null
        overlay.ok = false
        applyZoom(1f)
        hint.text = IDLE
        overlay.invalidate()
    }

    private fun lockOn(r: RectF) {
        if (!haveRot) { hint.text = "Este celular não tem sensor de movimento."; return }
        val w = overlay.width.toFloat()
        val h = overlay.height.toFloat()
        val tw = tanW(zoom)
        val th = tanH(zoom)
        val u = (r.centerX() - w / 2f) / (w / 2f)
        val v = -(r.centerY() - h / 2f) / (h / 2f)
        val d0 = u * tw
        val d1 = v * th
        val d2 = -1f
        wt[0] = rm[0] * d0 + rm[1] * d1 + rm[2] * d2
        wt[1] = rm[3] * d0 + rm[4] * d1 + rm[5] * d2
        wt[2] = rm[6] * d0 + rm[7] * d1 + rm[8] * d2
        boxWTan = r.width() / w * 2f * tw
        boxHTan = r.height() / h * 2f * th
        val frac = max(boxWTan / (2f * tanW(1f)), boxHTan / (2f * tanH(1f)))
        zTarget = (0.9f / frac).coerceIn(1f, max(1f, maxZ))
        locked = true
        hint.text = FOLLOW
    }

    private fun track() {
        val w = overlay.width.toFloat()
        val h = overlay.height.toFloat()
        if (w == 0f) return
        val d0 = rm[0] * wt[0] + rm[3] * wt[1] + rm[6] * wt[2]
        val d1 = rm[1] * wt[0] + rm[4] * wt[1] + rm[7] * wt[2]
        val d2 = rm[2] * wt[0] + rm[5] * wt[1] + rm[8] * wt[2]
        if (d2 > -0.1f) {
            overlay.box = null; overlay.ok = false
            hint.text = "Vire o celular para o quadro"
            applyZoom(zoom + (1f - zoom) * 0.2f)
            overlay.invalidate()
            return
        }
        val tx = d0 / -d2
        val ty = d1 / -d2
        val off = hypot(tx / tanW(1f), ty / tanH(1f))
        val t = (1f - off / 0.8f).coerceIn(0f, 1f)
        val wanted = zTarget.pow(t)
        val nz = zoom + (wanted - zoom) * 0.2f
        if (abs(nz - zoom) > 0.003f) applyZoom(nz)

        val sx = w / 2f + tx / tanW(zoom) * (w / 2f)
        val sy = h / 2f - ty / tanH(zoom) * (h / 2f)
        val bw = boxWTan / (2f * tanW(zoom)) * w
        val bh = boxHTan / (2f * tanH(zoom)) * h
        overlay.box = RectF(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f)
        val centered = hypot(sx - w / 2f, sy - h / 2f) < 0.07f * w
        val ok = t > 0.9f && centered && abs(zoom - zTarget) / zTarget < 0.1f
        overlay.ok = ok
        hint.text = if (ok) "Perfeito 👌" else FOLLOW
        overlay.invalidate()
    }

    private fun takePhoto() {
        val ic = imageCapture ?: return
        val name = "Enquadra_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Enquadra")
        }
        val opts = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv).build()
        ic.takePicture(opts, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                Toast.makeText(this@MainActivity, "Foto salva na galeria", Toast.LENGTH_SHORT).show()
            }
            override fun onError(e: ImageCaptureException) {
                Toast.makeText(this@MainActivity, "Não consegui salvar a foto", Toast.LENGTH_LONG).show()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    override fun onPause() {
        super.onPause()
        sm.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rm, e.values)
        haveRot = true
        if (locked) track()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    companion object {
        const val IDLE = "Arraste na tela para desenhar um quadro no que quer fotografar"
        const val FOLLOW = "Aponte o celular para o quadro. O zoom ajusta sozinho"
    }
}
