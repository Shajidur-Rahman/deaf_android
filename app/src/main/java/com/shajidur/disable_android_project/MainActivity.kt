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
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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

class MainActivity : ComponentActivity(), HandLandmarkerHelper.LandmarkerListener {
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var handLandmarkerHelper: HandLandmarkerHelper
    private var results by mutableStateOf<HandLandmarkerHelper.ResultBundle?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        cameraExecutor = Executors.newSingleThreadExecutor()

        handLandmarkerHelper = HandLandmarkerHelper(
            context = this,
            runningMode = RunningMode.LIVE_STREAM,
            handLandmarkerHelperListener = this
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
                                onFrame = { imageProxy ->
                                    handLandmarkerHelper.detectLiveStream(
                                        imageProxy = imageProxy,
                                        isFrontCamera = true
                                    )
                                }
                            )
                            HandLandmarkerOverlay(results)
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

    override fun onResults(resultBundle: HandLandmarkerHelper.ResultBundle) {
        results = resultBundle
    }

    override fun onError(error: String) {
        Log.e("MainActivity", "Error: $error")
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        handLandmarkerHelper.clearHandLandmarker()
    }
}

@Composable
fun HandLandmarkerOverlay(resultBundle: HandLandmarkerHelper.ResultBundle?) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        resultBundle?.results?.firstOrNull()?.let { handLandmarkerResult ->
            for (landmarks in handLandmarkerResult.landmarks()) {
                // Draw skeleton lines
                val connections = listOf(
                    Pair(0, 1), Pair(1, 2), Pair(2, 3), Pair(3, 4), // Thumb
                    Pair(0, 5), Pair(5, 6), Pair(6, 7), Pair(7, 8), // Index
                    Pair(5, 9), Pair(9, 10), Pair(10, 11), Pair(11, 12), // Middle
                    Pair(9, 13), Pair(13, 14), Pair(14, 15), Pair(15, 16), // Ring
                    Pair(13, 17), Pair(17, 18), Pair(18, 19), Pair(19, 20), // Pinky
                    Pair(0, 17) // Palm base
                )

                for (connection in connections) {
                    val start = landmarks[connection.first]
                    val end = landmarks[connection.second]
                    drawLine(
                        color = Color.Green,
                        start = Offset(start.x() * size.width, start.y() * size.height),
                        end = Offset(end.x() * size.width, end.y() * size.height),
                        strokeWidth = 5f,
                        cap = StrokeCap.Round
                    )
                }

                // Draw landmark points
                for (landmark in landmarks) {
                    drawCircle(
                        color = Color.Yellow,
                        radius = 10f,
                        center = Offset(landmark.x() * size.width, landmark.y() * size.height)
                    )
                }
            }
        }
    }
}

@Composable
fun CameraPreview(
    modifier: Modifier = Modifier,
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

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also {
                        it.setAnalyzer(Executors.newSingleThreadExecutor()) { imageProxy ->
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
