package com.shajidur.disable_android_project

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.airbnb.lottie.compose.*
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
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity(), GestureRecognizerHelper.GestureRecognizerListener {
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

    // Audio Playback State
    private var lastPlayedTime = 0L
    private val playbackCooldown = 2500L
    private var lastPlayedWord = ""
    private var mediaPlayer: MediaPlayer? = null

    // Recording State
    private var mediaRecorder: MediaRecorder? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        cameraExecutor = Executors.newSingleThreadExecutor()

        gestureRecognizerHelper = GestureRecognizerHelper(
            context = this,
            runningMode = RunningMode.LIVE_STREAM,
            currentDelegate = GestureRecognizerHelper.DELEGATE_GPU,
            gestureRecognizerListener = this
        )

        setContent {
            Disable_android_projectTheme {
                var permissionsGranted by remember {
                    mutableStateOf(
                        checkPermission(Manifest.permission.CAMERA) &&
                                checkPermission(Manifest.permission.RECORD_AUDIO)
                    )
                }

                val launcher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                    onResult = { permissions ->
                        permissionsGranted = permissions.values.all { it }
                    }
                )

                LaunchedEffect(key1 = true) {
                    launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }

                var showSettings by remember { mutableStateOf(false) }

                if (permissionsGranted) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        floatingActionButton = {
                            FloatingActionButton(onClick = { showSettings = !showSettings }) {
                                Icon(
                                    if (showSettings) Icons.Default.PlayArrow else Icons.Default.Settings,
                                    contentDescription = if (showSettings) "Back to Camera" else "Settings"
                                )
                            }
                        }
                    ) { innerPadding ->
                        Box(modifier = Modifier.padding(innerPadding)) {
                            if (showSettings) {
                                RecordingScreen(gestureMap.values.toList())
                            } else {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    SpeechToSignScreen(modifier = Modifier.weight(1f))
                                    CameraScreen(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(text = "Camera and Microphone permissions are required")
                    }
                }
            }
        }
    }

    private fun checkPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    @Composable
    fun CameraScreen(modifier: Modifier = Modifier) {
        Box(modifier = modifier.fillMaxSize()) {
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
    }

    @Composable
    fun SpeechToSignScreen(modifier: Modifier = Modifier) {
        var animationRes by remember { mutableIntStateOf(R.raw.idle) }
        var recognizedText by remember { mutableStateOf("") }
        val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(animationRes))
        val progress by animateLottieCompositionAsState(
            composition,
            iterations = LottieConstants.IterateForever
        )

        val context = LocalContext.current
        val speechRecognizer = remember { SpeechRecognizer.createSpeechRecognizer(context) }

        DisposableEffect(Unit) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }

            val listener = object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    Log.d("SpeechToSign", "Ready for speech")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    Log.e("SpeechToSign", "Error: $error")
                    speechRecognizer.startListening(intent)
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        val text = matches[0].lowercase()
                        recognizedText = text
                        animationRes = when {
                            text.contains("hello") || text.contains("salam") -> R.raw.salam
                            text.contains("water") -> R.raw.water
                            text.contains("help") -> R.raw.help
                            text.contains("yes") -> R.raw.yes
                            text.contains("no") -> R.raw.no
                            else -> R.raw.idle
                        }
                    } else {
                        animationRes = R.raw.idle
                    }
                    speechRecognizer.startListening(intent)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        val text = matches[0].lowercase()
                        recognizedText = text
                        animationRes = when {
                            text.contains("hello") || text.contains("salam") -> R.raw.salam
                            text.contains("water") -> R.raw.water
                            text.contains("help") -> R.raw.help
                            text.contains("yes") -> R.raw.yes
                            text.contains("no") -> R.raw.no
                            else -> animationRes
                        }
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            }

            speechRecognizer.setRecognitionListener(listener)
            speechRecognizer.startListening(intent)

            onDispose {
                speechRecognizer.destroy()
            }
        }

        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(Color.Black)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            LottieAnimation(
                composition = composition,
                progress = { progress },
                modifier = Modifier.fillMaxSize()
            )
            if (recognizedText.isNotEmpty()) {
                Text(
                    text = recognizedText,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 20.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp)
                        .background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }

    @Composable
    fun RecordingScreen(gestures: List<String>) {
        var currentlyRecording by remember { mutableStateOf<String?>(null) }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text("Record Voice for Signs", style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(16.dp))
            }
            items(gestures) { gesture ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (currentlyRecording == gesture) 
                            MaterialTheme.colorScheme.errorContainer 
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(gesture, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            val file = File(filesDir, "${gesture}_audio.mp3")
                            Text(
                                if (file.exists()) "Audio recorded" else "No recording yet",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row {
                            IconButton(
                                onClick = {
                                    if (currentlyRecording == gesture) {
                                        stopRecording()
                                        currentlyRecording = null
                                    } else {
                                        startRecording(gesture)
                                        currentlyRecording = gesture
                                    }
                                }
                            ) {
                                Icon(
                                    if (currentlyRecording == gesture) Icons.Default.Stop else Icons.Default.Mic,
                                    contentDescription = "Record",
                                    tint = if (currentlyRecording == gesture) Color.Red else MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            IconButton(
                                onClick = { playAudio(gesture) },
                                enabled = File(filesDir, "${gesture}_audio.mp3").exists()
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Play")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startRecording(gesture: String) {
        val file = File(filesDir, "${gesture}_audio.mp3")
        try {
            mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                MediaRecorder()
            }.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            Log.d("MainActivity", "Started recording: ${file.absolutePath}")
        } catch (e: Exception) {
            Log.e("MainActivity", "Recording failed", e)
        }
    }

    private fun stopRecording() {
        try {
            mediaRecorder?.apply {
                stop()
                release()
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Stop recording failed", e)
        }
        mediaRecorder = null
    }

    private fun playAudio(gesture: String) {
        val file = File(filesDir, "${gesture}_audio.mp3")
        if (!file.exists()) return

        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Playback failed", e)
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
                handleGestureAudio(mappedGesture)
            }
        } else {
            detectedGesture = ""
        }
    }

    private fun handleGestureAudio(word: String) {
        val currentTime = System.currentTimeMillis()
        // Play if gesture changed OR cooldown passed
        if (word != lastPlayedWord || (currentTime - lastPlayedTime > playbackCooldown)) {
            playAudio(word)
            lastPlayedTime = currentTime
            lastPlayedWord = word
        }
    }

    override fun onError(error: String) {
        Log.e("MainActivity", "Error: $error")
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        gestureRecognizerHelper.clearGestureRecognizer()
        mediaPlayer?.release()
        mediaRecorder?.release()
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
