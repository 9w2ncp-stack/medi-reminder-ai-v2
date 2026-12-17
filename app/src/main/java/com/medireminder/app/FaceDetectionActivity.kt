package com.medireminder.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.Executors

class FaceDetectionActivity : FragmentActivity() {
    companion object {
        const val EXTRA_REGISTRATION_MODE = "registration_mode"
        private const val CAMERA_REQUEST = 8401
    }

    private lateinit var previewView: PreviewView
    private lateinit var status: TextView
    private lateinit var detector: FaceDetector
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var faceDetected = false
    private var cameraProvider: ProcessCameraProvider? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val registrationMode = intent.getBooleanExtra(EXTRA_REGISTRATION_MODE, false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val heading = TextView(this).apply {
            text = if (registrationMode) "Semakan wajah untuk pendaftaran profil" else "Pengesanan wajah langsung"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(16, 20, 16, 16)
        }
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        val cameraFrame = FrameLayout(this)
        cameraFrame.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        cameraFrame.addView(FaceGuideOverlay(this), FrameLayout.LayoutParams(-1, -1))
        status = TextView(this).apply {
            text = "Letakkan wajah di hadapan kamera."
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(16, 18, 16, 18)
        }
        val close = Button(this).apply {
            text = "SELESAI DAN KEMBALI"
            setTextColor(Color.WHITE)
            textSize = 16f
            isAllCaps = false
            gravity = Gravity.CENTER
            minHeight = (56 * resources.displayMetrics.density).toInt()
            setPadding(20, 12, 20, 12)
            backgroundTintList = ColorStateList.valueOf(Color.rgb(0, 150, 136))
            isEnabled = true
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setResult(if (faceDetected) RESULT_OK else RESULT_CANCELED)
                finish()
            }
        }
        root.addView(heading, LinearLayout.LayoutParams(-1, -2))
        root.addView(cameraFrame, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        val closeParams = LinearLayout.LayoutParams(-1, (56 * resources.displayMetrics.density).toInt()).apply {
            setMargins(
                (16 * resources.displayMetrics.density).toInt(),
                (4 * resources.displayMetrics.density).toInt(),
                (16 * resources.displayMetrics.density).toInt(),
                (8 * resources.displayMetrics.density).toInt()
            )
        }
        root.addView(close, closeParams)
        // Pastikan butang tindakan tidak masuk ke kawasan Navigation Bar telefon.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val navigationBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, navigationBar.bottom)
            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .enableTracking()
            .build()
        detector = FaceDetection.getClient(options)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), CAMERA_REQUEST)
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            cameraProvider = provider
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { proxy ->
                val mediaImage = proxy.image
                if (mediaImage == null) {
                    proxy.close()
                } else {
                    val image = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                    detector.process(image)
                        .addOnSuccessListener { faces ->
                            faceDetected = faces.isNotEmpty()
                            val message = when {
                                faces.isEmpty() -> "Tiada wajah dikesan. Laraskan kedudukan di hadapan kamera."
                                faces.size > 1 -> "Dikesan ${faces.size} wajah. Pastikan hanya seorang berada di hadapan kamera."
                                else -> {
                                    val box = faces.first().boundingBox
                                    val centerX = box.centerX().toFloat() / proxy.width.coerceAtLeast(1)
                                    if (centerX in 0.25f..0.75f) "Wajah dikesan dan berada dalam bingkai." else "Wajah dikesan. Laraskan kedudukan ke tengah."
                                }
                            }
                            runOnUiThread { status.text = message }
                        }
                        .addOnFailureListener {
                            runOnUiThread { status.text = "Pengesanan tidak berjaya. Cuba lagi." }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
            }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
            } catch (_: Exception) {
                runOnUiThread { status.text = "Kamera hadapan tidak tersedia pada peranti ini." }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_REQUEST && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            status.text = "Kebenaran kamera diperlukan untuk mengesan wajah. Tiada imej disimpan."
        }
    }

    override fun onDestroy() {
        cameraProvider?.unbindAll()
        if (::detector.isInitialized) detector.close()
        cameraExecutor.shutdown()
        super.onDestroy()
    }
}


/** Panduan visual untuk membantu pengguna meletakkan wajah di tengah kamera. */
private class FaceGuideOverlay(context: android.content.Context) : View(context) {
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f * resources.displayMetrics.density
        alpha = 230
    }
    private val guideRect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val guideWidth = width * 0.68f
        val guideHeight = height * 0.58f
        val left = (width - guideWidth) / 2f
        val top = (height - guideHeight) / 2f
        guideRect.set(left, top, left + guideWidth, top + guideHeight)
        canvas.drawOval(guideRect, guidePaint)
    }
}
