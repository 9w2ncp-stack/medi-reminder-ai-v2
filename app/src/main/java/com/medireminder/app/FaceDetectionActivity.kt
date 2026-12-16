package com.medireminder.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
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
    @Volatile private var centeredFaceFrames = 0
    private lateinit var finishButton: TextView
    private var registrationMode = false
    private var cameraProvider: ProcessCameraProvider? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registrationMode = intent.getBooleanExtra(EXTRA_REGISTRATION_MODE, false)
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
        status = TextView(this).apply {
            text = "Letakkan wajah di hadapan kamera."
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(16, 18, 16, 18)
        }
        finishButton = TextView(this).apply {
            text = "Letakkan wajah di tengah dahulu"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(16, 18, 16, 22)
            isEnabled = false
            alpha = 0.45f
            setOnClickListener {
                val result = Intent().putExtra(EXTRA_REGISTRATION_MODE, registrationMode)
                setResult(if (faceDetected && centeredFaceFrames >= 3) RESULT_OK else RESULT_CANCELED, result)
                finish()
            }
        }
        root.addView(heading, LinearLayout.LayoutParams(-1, -2))
        root.addView(previewView, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        root.addView(finishButton, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)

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
                                faces.isEmpty() -> { centeredFaceFrames = 0; "Tiada wajah dikesan. Laraskan kedudukan di hadapan kamera." }
                                faces.size > 1 -> { centeredFaceFrames = 0; "Dikesan ${faces.size} wajah. Pastikan hanya seorang berada di hadapan kamera." }
                                else -> {
                                    val box = faces.first().boundingBox
                                    val centerX = box.centerX().toFloat() / proxy.width.coerceAtLeast(1)
                                    if (centerX in 0.25f..0.75f) {
                                        centeredFaceFrames = (centeredFaceFrames + 1).coerceAtMost(3)
                                        if (centeredFaceFrames >= 3) "Wajah disahkan. Tekan butang di bawah untuk kembali." else "Wajah dikesan. Kekalkan kedudukan seketika..."
                                    } else { centeredFaceFrames = 0; "Wajah dikesan. Laraskan kedudukan ke tengah." }
                                }
                            }
                            runOnUiThread {
                                status.text = message
                                val ready = faceDetected && centeredFaceFrames >= 3
                                finishButton.isEnabled = ready
                                finishButton.alpha = if (ready) 1f else 0.45f
                                finishButton.text = if (ready) "Sahkan wajah dan kembali" else "Letakkan wajah di tengah dahulu"
                            }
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
