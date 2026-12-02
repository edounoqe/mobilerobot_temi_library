package kr.kw.libri.photobooth

import kr.kw.libri.R
import kr.kw.libri.MainActivity

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File

/**
 * 촬영 화면. CameraX 로 미리보기를 보여주고, '촬영 시작'을 한 번 누르면 5초 카운트다운 → 찰칵을
 * [TOTAL_SHOTS]번 이어서 찍어 캐시 폴더(cache/shots)에 JPEG 로 저장한다.
 * 다 찍으면 고르기 화면(PhotoPickActivity)에서 프레임에 넣을 4장을 고른다.
 *
 * CameraX 는 LifecycleOwner 가 필요해서 android.app.Activity 대신 androidx ComponentActivity 를 쓴다.
 * (AppCompat 테마가 필요 없어서 기존 테마를 그대로 쓸 수 있다.)
 */
class PhotoCaptureActivity : ComponentActivity() {
    private var selectedFrameName = "프레임 1 (frame_1_library)"
    private var selectedFrameResId = R.drawable.frame_1_library
    private var currentShot = 1
    private var isCounting = false
    private var cameraReady = false
    private var usingFrontCamera = false
    private val handler = Handler(Looper.getMainLooper())
    private val photoPaths = ArrayList<String>()
    private var imageCapture: ImageCapture? = null

    private lateinit var previewView: PreviewView
    private lateinit var txtCameraStatus: TextView
    private lateinit var txtFrameTitle: TextView
    private lateinit var txtShotProgress: TextView
    private lateinit var txtCountdown: TextView
    private lateinit var btnTakeNextPhoto: Button

    private val slots = ArrayList<TextView>()

    // 권한 요청 결과는 onCreate 이전(STARTED 전)에 등록해야 하므로 프로퍼티 초기화에서 등록한다.
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else showCameraProblem("카메라 권한이 필요해요.\n아래 버튼을 눌러 권한을 허용해주세요.", "카메라 권한 허용하기")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_photo_capture)

        selectedFrameName = intent.getStringExtra("selected_frame") ?: "프레임 1 (frame_1_library)"
        selectedFrameResId = intent.getIntExtra("selected_frame_res", R.drawable.frame_1_library)

        previewView = findViewById(R.id.previewView)
        txtCameraStatus = findViewById(R.id.cameraPreviewText)
        txtFrameTitle = findViewById(R.id.txtFrameTitle)
        txtShotProgress = findViewById(R.id.txtShotProgress)
        txtCountdown = findViewById(R.id.txtCountdown)
        btnTakeNextPhoto = findViewById(R.id.btnTakeNextPhoto)

        buildSlots(findViewById(R.id.slotRow))

        txtFrameTitle.text = selectedFrameName
        txtShotProgress.text = "1 / $TOTAL_SHOTS"

        // 이전 촬영 세션의 사진 파일 정리
        shotsDir().listFiles()?.forEach { it.delete() }

        btnTakeNextPhoto.isEnabled = false
        btnTakeNextPhoto.text = "카메라 준비 중..."
        btnTakeNextPhoto.setOnClickListener {
            when {
                isCounting -> Unit
                !cameraReady -> ensureCameraPermissionAndStart()
                currentShot <= TOTAL_SHOTS -> startCountdown()
                else -> Unit
            }
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnHome).setOnClickListener { navigateToHome() }

        ensureCameraPermissionAndStart()
    }

    // ---------------------------------------------------------------- 카메라

    private fun ensureCameraPermissionAndStart() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) startCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        txtCameraStatus.visibility = View.VISIBLE
        txtCameraStatus.text = "카메라 준비 중..."
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (isFinishing || isDestroyed) return@addListener
            try {
                val provider = providerFuture.get()
                if (provider.availableCameraInfos.isEmpty()) {
                    showCameraProblem("사용할 수 있는 카메라를 찾지 못했어요.", "다시 시도")
                    return@addListener
                }

                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()

                provider.unbindAll()
                provider.bindToLifecycle(this, pickCameraSelector(provider), preview, capture)

                imageCapture = capture
                cameraReady = true
                txtCameraStatus.visibility = View.GONE
                btnTakeNextPhoto.isEnabled = true
                updateShotProgressUI()
            } catch (e: Exception) {
                Log.e(TAG, "카메라 시작 실패", e)
                showCameraProblem("카메라를 시작하지 못했어요.", "다시 시도")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** 앞면 카메라 우선 -> 뒷면 -> 그 외(외장 카메라 등) 순서로 고른다. */
    private fun pickCameraSelector(provider: ProcessCameraProvider): CameraSelector {
        usingFrontCamera = false
        return when {
            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> {
                usingFrontCamera = true
                CameraSelector.DEFAULT_FRONT_CAMERA
            }
            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
            else -> CameraSelector.Builder().build()
        }
    }

    private fun showCameraProblem(message: String, buttonLabel: String) {
        cameraReady = false
        txtCameraStatus.visibility = View.VISIBLE
        txtCameraStatus.text = message
        btnTakeNextPhoto.isEnabled = true
        btnTakeNextPhoto.text = buttonLabel
    }

    // ---------------------------------------------------------------- 촬영

    private fun startCountdown() {
        isCounting = true
        btnTakeNextPhoto.isEnabled = false
        updateShotProgressUI()
        txtCountdown.visibility = View.VISIBLE

        var count = COUNTDOWN_SEC
        txtCountdown.text = count.toString()

        val runnable = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                count--
                if (count > 0) {
                    txtCountdown.text = count.toString()
                    handler.postDelayed(this, 1000)
                } else {
                    txtCountdown.text = "찰칵!"
                    takePhoto()
                }
            }
        }
        handler.postDelayed(runnable, 1000)
    }

    private fun takePhoto() {
        val capture = imageCapture
        if (capture == null) {
            onCaptureFailed()
            return
        }

        val dir = shotsDir()
        dir.mkdirs()
        val file = File(dir, "shot_${currentShot}_${System.currentTimeMillis()}.jpg")

        // 앞면 카메라는 거울처럼 좌우 반전해서 저장한다. 반전이 싫으면 MIRROR_FRONT_CAMERA 를 false 로.
        val metadata = ImageCapture.Metadata().apply { isReversedHorizontal = usingFrontCamera && MIRROR_FRONT_CAMERA }
        val options = ImageCapture.OutputFileOptions.Builder(file).setMetadata(metadata).build()
        capture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0

        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onPhotoSaved(file)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "촬영 실패", exception)
                    onCaptureFailed()
                }
            }
        )
    }

    private fun onPhotoSaved(file: File) {
        if (isFinishing || isDestroyed) return
        photoPaths.add(file.absolutePath)
        markCurrentSlotCompleted()

        handler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            currentShot++
            if (currentShot > TOTAL_SHOTS) {
                txtCountdown.visibility = View.GONE
                isCounting = false
                finishAndGoToPick()
            } else {
                // 다음 컷은 버튼을 다시 누르지 않아도 이어서 찍는다 (포즈만 바꾸면 된다)
                updateShotProgressUI()
                startCountdown()
            }
        }, 800)
    }

    private fun onCaptureFailed() {
        if (isFinishing || isDestroyed) return
        txtCountdown.visibility = View.GONE
        isCounting = false
        btnTakeNextPhoto.isEnabled = true
        btnTakeNextPhoto.text = "${currentShot}번째부터 다시 찍기"
        Toast.makeText(this, "촬영에 실패했어요. 다시 시도해주세요.", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- UI

    private fun buildSlots(row: LinearLayout) {
        val gap = (6 * resources.displayMetrics.density).toInt()
        repeat(TOTAL_SHOTS) { i ->
            val slot = TextView(this).apply {
                text = "${i + 1}"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@PhotoCaptureActivity, R.color.libri_pencil))
                setBackgroundResource(R.drawable.bg_frame_box)
                layoutParams = LinearLayout.LayoutParams(0, (48 * resources.displayMetrics.density).toInt(), 1f).apply {
                    if (i < TOTAL_SHOTS - 1) marginEnd = gap
                }
            }
            row.addView(slot)
            slots.add(slot)
        }
    }

    private fun markCurrentSlotCompleted() {
        val slot = slots.getOrNull(currentShot - 1) ?: return
        slot.setBackgroundResource(R.drawable.bg_photo_slot_filled)
        slot.text = "${currentShot} ✓"
        slot.setTextColor(0xFF780804.toInt())
    }

    private fun updateShotProgressUI() {
        txtShotProgress.text = "$currentShot / $TOTAL_SHOTS"
        btnTakeNextPhoto.text = if (isCounting || currentShot > 1) "촬영 중… ${currentShot}번째 / $TOTAL_SHOTS" else "촬영 시작 (${COUNTDOWN_SEC}초씩 ${TOTAL_SHOTS}장)"
    }

    private fun shotsDir(): File = File(cacheDir, "shots")

    private fun finishAndGoToPick() {
        val intent = Intent(this, PhotoPickActivity::class.java)
        intent.putExtra("selected_frame", selectedFrameName)
        intent.putExtra("selected_frame_res", selectedFrameResId)
        intent.putStringArrayListExtra("photo_paths", photoPaths)
        startActivity(intent)
        finish()
    }

    private fun navigateToHome() {
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        private const val TAG = "PhotoCapture"
        private const val MIRROR_FRONT_CAMERA = true
        /** 몇 장 찍을지 — 다 찍은 뒤 이 중에서 프레임에 넣을 4장을 고른다 */
        const val TOTAL_SHOTS = 8
        /** 한 장마다 카운트다운 초 */
        private const val COUNTDOWN_SEC = 5
    }
}
