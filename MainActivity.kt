package com.example.scenecam

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import com.example.scenecam.databinding.ActivityMainBinding
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var zoomLiveData: LiveData<ZoomState>? = null

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var flashOn = false
    private var burstMode = false
    private var capturing = false
    private var lastSavedUri: Uri? = null

    private lateinit var labeler: ImageLabeler
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var lastAnalysisMs = 0L
    private var missCount = 0

    private lateinit var zoomButtons: List<TextView>

    private val requiredPermissions: Array<String> = buildList {
        add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }.toTypedArray()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.CAMERA] == true || cameraGranted()) {
                startCamera()
            } else {
                Toast.makeText(this, "Cần quyền camera để dùng ứng dụng", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        labeler = ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(0.55f).build()
        )
        zoomButtons = listOf(binding.zoom05, binding.zoom1, binding.zoom2, binding.zoom4, binding.zoom8)

        setupControls()
        setupGestures()
        showScanning()

        if (requiredPermissions.all { granted(it) }) {
            startCamera()
        } else {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    // ------------------------------------------------------------------ UI

    private fun setupControls() {
        binding.btnFlash.setOnClickListener {
            flashOn = !flashOn
            imageCapture?.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
            binding.btnFlash.setImageResource(if (flashOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off)
        }

        binding.btnFlip.setOnClickListener {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            bindCamera()
        }

        binding.tvPhoto.setOnClickListener { setBurstMode(false) }
        binding.tvBurst.setOnClickListener { setBurstMode(true) }
        binding.tvPhoto.isSelected = true

        zoomButtons.forEach { btn ->
            btn.setOnClickListener { zoomTo((btn.tag as String).toFloat()) }
        }

        binding.shutter.setOnClickListener {
            binding.shutter.animate().scaleX(0.88f).scaleY(0.88f).setDuration(70).withEndAction {
                binding.shutter.animate().scaleX(1f).scaleY(1f).setDuration(70).start()
            }.start()
            capture(if (burstMode) BURST_COUNT else 1)
        }

        binding.thumb.setOnClickListener { openLastPhoto() }

        // Chạm vào thẻ mô tả để sao chép caption (tiện dùng làm prompt AI).
        binding.captionCard.setOnClickListener {
            val text = binding.tvCaption.text?.toString().orEmpty()
            if (text.isNotBlank()) {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("caption", text))
                Toast.makeText(this, "Đã sao chép caption", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setBurstMode(burst: Boolean) {
        burstMode = burst
        binding.tvPhoto.isSelected = !burst
        binding.tvBurst.isSelected = burst
    }

    private fun setupGestures() {
        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val cam = camera ?: return true
                    val state = cam.cameraInfo.zoomState.value ?: return true
                    val target = (state.zoomRatio * detector.scaleFactor)
                        .coerceIn(state.minZoomRatio, state.maxZoomRatio)
                    cam.cameraControl.setZoomRatio(target)
                    return true
                }
            })
        val tapDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    focusAt(e.x, e.y)
                    return true
                }
            })

        binding.previewView.setOnTouchListener { v, event ->
            scaleDetector.onTouchEvent(event)
            if (!scaleDetector.isInProgress) tapDetector.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP) v.performClick()
            true
        }
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        val point = binding.previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        cam.cameraControl.startFocusAndMetering(action)
        binding.overlay.showFocus(x, y)
    }

    private fun zoomTo(ratio: Float) {
        val cam = camera ?: return
        val state = cam.cameraInfo.zoomState.value ?: return
        cam.cameraControl.setZoomRatio(ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio))
    }

    /** Ẩn các mức zoom máy không hỗ trợ và đánh dấu mức gần nhất với zoom hiện tại. */
    private fun updateZoomUi(state: ZoomState) {
        var best: TextView? = null
        var bestDiff = Float.MAX_VALUE
        for (btn in zoomButtons) {
            val ratio = (btn.tag as String).toFloat()
            val supported = ratio >= state.minZoomRatio - 0.15f && ratio <= state.maxZoomRatio + 0.01f
            btn.visibility = if (supported) View.VISIBLE else View.GONE
            if (supported) {
                val diff = abs(ratio - state.zoomRatio)
                if (diff < bestDiff) {
                    bestDiff = diff
                    best = btn
                }
            }
        }
        zoomButtons.forEach { it.isSelected = it === best }
    }

    private fun showScanning() {
        binding.tvChip.visibility = View.GONE
        binding.tvStatus.text = "SCANNING"
        binding.tvCaption.text = "Point at something interesting…"
        binding.tvLocked.text = "Searching…"
        binding.overlay.locked = false
    }

    private fun showScene(title: String, percent: Int, caption: String) {
        binding.tvChip.text = "$title $percent%"
        binding.tvChip.visibility = View.VISIBLE
        binding.tvStatus.text = "READY"
        binding.tvCaption.text = caption
        binding.tvLocked.text = "🔒 Locked · Centered"
        binding.overlay.locked = true
    }

    // -------------------------------------------------------------- Camera

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            cameraProvider = future.get()
            bindCamera()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return

        var selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        if (!provider.hasCamera(selector)) {
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            if (!provider.hasCamera(selector)) {
                Toast.makeText(this, "Không tìm thấy camera", Toast.LENGTH_LONG).show()
                return
            }
        }

        val preview = Preview.Builder()
            .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            .build()
            .also { it.setSurfaceProvider(binding.previewView.surfaceProvider) }

        val capture = ImageCapture.Builder()
            .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setFlashMode(if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
            .build()
        imageCapture = capture

        val analysis = ImageAnalysis.Builder()
            .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { it.setAnalyzer(analysisExecutor) { proxy -> analyze(proxy) } }

        try {
            provider.unbindAll()
            val cam = provider.bindToLifecycle(this, selector, preview, capture, analysis)
            camera = cam

            zoomLiveData?.removeObservers(this)
            zoomLiveData = cam.cameraInfo.zoomState.also { live ->
                live.observe(this) { state -> updateZoomUi(state) }
            }
            showScanning()
        } catch (e: Exception) {
            Toast.makeText(this, "Không mở được camera: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------ Nhận diện cảnh

    @OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        val media = proxy.image
        if (media == null || now - lastAnalysisMs < ANALYSIS_INTERVAL_MS) {
            proxy.close()
            return
        }
        lastAnalysisMs = now

        val luma = averageLuma(proxy)
        val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        labeler.process(input)
            .addOnSuccessListener { labels -> onLabels(labels, luma) }
            .addOnCompleteListener { proxy.close() }
    }

    /** Độ sáng trung bình 0..1, lấy mẫu thưa từ mặt phẳng Y. */
    private fun averageLuma(proxy: ImageProxy): Float {
        val buf = proxy.planes[0].buffer
        val size = buf.remaining()
        if (size == 0) return 0.5f
        var sum = 0L
        var count = 0
        var i = 0
        while (i < size) {
            sum += buf.get(i).toInt() and 0xFF
            count++
            i += 97
        }
        return sum.toFloat() / count / 255f
    }

    private fun onLabels(labels: List<ImageLabel>, luma: Float) {
        val best = labels
            .sortedByDescending { it.confidence }
            .firstOrNull { it.text.lowercase(Locale.ROOT) !in GENERIC_LABELS }
            ?: labels.maxByOrNull { it.confidence }

        if (best == null) {
            // Chờ 3 lần liên tiếp không thấy gì mới trở về trạng thái quét, tránh nhấp nháy.
            if (++missCount >= 3) showScanning()
            return
        }
        missCount = 0
        val info = SceneNarrator.describe(best.text, luma)
        showScene(info.title, (best.confidence * 100).roundToInt(), info.caption)
    }

    // -------------------------------------------------------------- Chụp ảnh

    private fun capture(total: Int) {
        val ic = imageCapture ?: return
        if (capturing) return
        capturing = true
        shoot(ic, total, 0)
    }

    private fun shoot(ic: ImageCapture, total: Int, index: Int) {
        val name = "SceneCam_" +
            SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + "_$index"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/SceneCam")
            }
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()

        ic.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    output.savedUri?.let { lastSavedUri = it }
                    if (index + 1 < total) {
                        shoot(ic, total, index + 1)
                    } else {
                        capturing = false
                        lastSavedUri?.let { loadThumb(it) }
                        if (total > 1) {
                            Toast.makeText(this@MainActivity, "Đã lưu $total ảnh", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    Toast.makeText(
                        this@MainActivity, "Chụp lỗi: ${exception.message}", Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    private fun loadThumb(uri: Uri) {
        ioExecutor.execute {
            val bmp: Bitmap? = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    contentResolver.loadThumbnail(uri, Size(192, 192), null)
                } else {
                    decodeSampled(uri)
                }
            } catch (e: Exception) {
                decodeSampled(uri)
            }
            runOnUiThread { bmp?.let { binding.thumb.setImageBitmap(it) } }
        }
    }

    private fun decodeSampled(uri: Uri): Bitmap? = try {
        contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(
                stream, null, BitmapFactory.Options().apply { inSampleSize = 8 }
            )
        }
    } catch (e: Exception) {
        null
    }

    private fun openLastPhoto() {
        val uri = lastSavedUri ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Không có ứng dụng xem ảnh", Toast.LENGTH_SHORT).show()
        }
    }

    // --------------------------------------------------------------- Khác

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun cameraGranted() = granted(Manifest.permission.CAMERA)

    override fun onDestroy() {
        super.onDestroy()
        labeler.close()
        analysisExecutor.shutdown()
        ioExecutor.shutdown()
    }

    companion object {
        private const val BURST_COUNT = 5
        private const val ANALYSIS_INTERVAL_MS = 600L
        private val GENERIC_LABELS = setOf(
            "sky", "cloud", "atmosphere", "daytime", "azure", "blue", "horizon",
            "photograph", "sunlight", "light", "darkness", "morning", "night"
        )
    }
}
