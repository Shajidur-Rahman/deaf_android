package com.shajidur.disable_android_project

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import android.util.Size
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.*
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.shajidur.disable_android_project.ui.theme.Disable_android_projectTheme
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity(), GestureRecognizerHelper.GestureRecognizerListener, TextToSpeech.OnInitListener {
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var gestureRecognizerHelper: GestureRecognizerHelper
    private var results by mutableStateOf<GestureRecognizerHelper.ResultBundle?>(null)
    private var detectedGesture by mutableStateOf("")

    // Gesture Mapping
    private val gestureMap = mapOf(
        "Open_Palm" to "SALAM",
        "Closed_Fist" to "FOOD",
        "Thumb_Up" to "YES",
        "Thumb_Down" to "NO",
        "Victory" to "OK",
        "Pointing_Up" to "HELP",
        "ILoveYou" to "WATER"
    )

    // TTS State
    private var tts: TextToSpeech? = null
    private var lastSpokenTime = 0L
    private val speechCooldown = 2500L // 2.5 seconds
    private var lastSpokenWord = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        cameraExecutor = Executors.newSingleThreadExecutor()
        tts = TextToSpeech(this, this)

        gestureRecognizerHelper = GestureRecognizerHelper(
            context = this,
            runningMode = RunningMode.LIVE_STREAM,
            currentDelegate = GestureRecognizerHelper.DELEGATE_GPU,
            gestureRecognizerListener = this
        )

        setContent {
            Disable_android_projectTheme {
                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            this,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                    )
                }

                val launcher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = { granted ->
                        hasCameraPermission = granted
                    }
                )

                LaunchedEffect(key1 = true) {
                    launcher.launch(Manifest.permission.CAMERA)
                }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    if (hasCameraPermission) {
                        Box(modifier = Modifier.padding(innerPadding)) {
                            CameraPreview(
                                executor = cameraExecutor,
                                onFrame = { imageProxy ->
                                    gestureRecognizerHelper.recognizeLiveStream(
                                        imageProxy = imageProxy,
                                        isFrontCamera = true
                                    )
                                }
                            )
                            GestureOverlay(results)

                            // Gesture Label UI
                            if (detectedGesture.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(bottom = 80.dp),
                                    contentAlignment = Alignment.BottomCenter
                                ) {
                                    Text(
                                        text = detectedGesture,
                                        color = Color.White,
                                        fontSize = 48.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.Black.copy(alpha = 0.6f))
                                            .padding(horizontal = 32.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = "Camera permission is required")
                        }
                    }
                }
            }
        }
    }

    override fun onResults(resultBundle: GestureRecognizerHelper.ResultBundle) {
        results = resultBundle
        val result = resultBundle.results.firstOrNull()

        if (result != null && result.gestures().isNotEmpty()) {
            val gestureName = result.gestures()[0][0].categoryName()
            val mappedGesture = gestureMap[gestureName] ?: ""
            detectedGesture = mappedGesture

            if (mappedGesture.isNotEmpty()) {
                speakGesture(mappedGesture)
            }
        } else {
            detectedGesture = ""
        }
    }

    private fun speakGesture(word: String) {
        val currentTime = System.currentTimeMillis()
        if (word != lastSpokenWord || (currentTime - lastSpokenTime > speechCooldown)) {
            tts?.speak(word, TextToSpeech.QUEUE_FLUSH, null, null)
            lastSpokenTime = currentTime
            lastSpokenWord = word
        }
    }

    override fun onInit(p0: Int) {
        if (p0 == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
        }
    }

    override fun onError(error: String) {
        Log.e("MainActivity", "Error: $error")
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        gestureRecognizerHelper.clearGestureRecognizer()
        tts?.stop()
        tts?.shutdown()
    }
}

@Composable
fun GestureOverlay(resultBundle: GestureRecognizerHelper.ResultBundle?) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        resultBundle?.let { bundle ->
            val results = bundle.results.firstOrNull() ?: return@let
            val inputWidth = bundle.inputImageWidth
            val inputHeight = bundle.inputImageHeight

            val scale = maxOf(size.width / inputWidth, size.height / inputHeight)
            val drawWidth = inputWidth * scale
            val drawHeight = inputHeight * scale
            val offsetX = (size.width - drawWidth) / 2
            val offsetY = (size.height - drawHeight) / 2

            for (landmarks in results.landmarks()) {
                val handConnections = listOf(
                    Pair(0, 1), Pair(1, 2), Pair(2, 3), Pair(3, 4),
                    Pair(0, 5), Pair(5, 6), Pair(6, 7), Pair(7, 8),
                    Pair(5, 9), Pair(9, 10), Pair(10, 11), Pair(11, 12),
                    Pair(9, 13), Pair(13, 14), Pair(14, 15), Pair(15, 16),
                    Pair(13, 17), Pair(17, 18), Pair(18, 19), Pair(19, 20),
                    Pair(0, 17)
                )

                handConnections.forEach { (startIdx, endIdx) ->
                    val start = landmarks[startIdx]
                    val end = landmarks[endIdx]
                    drawLine(
                        color = Color.Green,
                        start = Offset(start.x() * drawWidth + offsetX, start.y() * drawHeight + offsetY),
                        end = Offset(end.x() * drawWidth + offsetX, end.y() * drawHeight + offsetY),
                        strokeWidth = 8f,
                        cap = StrokeCap.Round
                    )
                }

                landmarks.forEach { landmark ->
                    drawCircle(
                        color = Color.Yellow,
                        radius = 12f,
                        center = Offset(landmark.x() * drawWidth + offsetX, landmark.y() * drawHeight + offsetY)
                    )
                }
            }
        }
    }
}

@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
    executor: ExecutorService,
    onFrame: (ImageProxy) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraProviderFuture = remember { ProcessCameraProvider.getInstance(context) }

    AndroidView(
        factory = { ctx ->
            PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
        },
        modifier = modifier.fillMaxSize(),
        update = { previewView ->
            cameraProviderFuture.addListener({
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(resolutionSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also {
                        it.setAnalyzer(executor) { imageProxy ->
                            onFrame(imageProxy)
                        }
                    }

                val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA

                try {
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        imageAnalysis
                    )
                } catch (exc: Exception) {
                    Log.e("CameraPreview", "Use case binding failed", exc)
                }
            }, ContextCompat.getMainExecutor(context))
        }
    )
}
