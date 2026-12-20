package com.fitlock.app.workout

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.fitlock.app.Config
import com.fitlock.app.data.Prefs
import com.fitlock.app.ui.FitLockTheme
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Workout screen: pick an exercise, then do it.
 *
 * Privacy & battery:
 *  - Camera frames are analysed in memory by the on-device ML Kit model and dropped.
 *  - Low resolution (640x480), max 12 fps, lightweight pose model.
 *  - The camera turns off as soon as the set ends or you leave the screen.
 *  - Walking uses the phone's low-power step sensor; the camera is not used.
 */
class WorkoutActivity : ComponentActivity() {

    private lateinit var poseDetector: PoseDetector
    private lateinit var analysisExecutor: ExecutorService

    private val selected = MutableStateFlow<Exercise?>(null)
    private val progress = MutableStateFlow<Progress?>(null)

    @Volatile private var tracker: Tracker? = null
    private var stepTracker: StepTracker? = null
    private var rewardGranted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        poseDetector = PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
        )
        analysisExecutor = Executors.newSingleThreadExecutor()

        intent.getStringExtra(EXTRA_EXERCISE)
            ?.let { name -> runCatching { Exercise.valueOf(name) }.getOrNull() }
            ?.let { start(it) }

        // Back during a workout returns to the list; back on the list closes the screen.
        onBackPressedDispatcher.addCallback(this) {
            if (selected.value != null && progress.value?.finished != true) stopExercise() else finish()
        }

        setContent {
            FitLockTheme {
                val exercise by selected.collectAsState()
                val current by progress.collectAsState()
                val ex = exercise
                when {
                    ex == null -> PickerScreen(onPick = { start(it) }, onClose = { finish() })
                    current?.finished == true -> DoneScreen(ex, onClose = { finish() })
                    ex.usesCamera -> CameraWorkoutScreen(
                        exercise = ex,
                        progress = current,
                        analyzer = PoseAnalyzer(poseDetector) { onPose(it) },
                        executor = analysisExecutor,
                        onCancel = { stopExercise() }
                    )
                    else -> WalkScreen(
                        exercise = ex,
                        progress = current,
                        onStepTotal = { onStepTotal(it) },
                        onCancel = { stopExercise() }
                    )
                }
            }
        }
    }

    private fun start(e: Exercise) {
        rewardGranted = false
        tracker = e.newTracker()
        stepTracker = if (e.usesCamera) null else StepTracker(e.target)
        progress.value = Progress(0, e.target, if (e.usesCamera) Hint.NOT_VISIBLE else Hint.WALK)
        selected.value = e
        // Keep the screen on only for camera workouts; walking works with the screen off.
        if (e.usesCamera) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun stopExercise() {
        tracker = null
        stepTracker = null
        progress.value = null
        selected.value = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Main thread, once per analysed camera frame. */
    private fun onPose(pose: Pose) {
        val t = tracker ?: return
        if (rewardGranted) return
        report(t.update(pose.toBody(), SystemClock.elapsedRealtime()))
    }

    /** Main thread, whenever the step sensor reports. */
    private fun onStepTotal(total: Float) {
        val s = stepTracker ?: return
        if (rewardGranted) return
        report(s.onStepTotal(total))
    }

    private fun report(p: Progress) {
        progress.value = p
        if (p.finished && !rewardGranted) {
            rewardGranted = true
            tracker = null
            stepTracker = null
            val e = selected.value ?: return
            lifecycleScope.launch { Prefs.grantUnlock(this@WorkoutActivity, e.rewardMinutes, 1) }
        }
    }

    override fun onDestroy() {
        poseDetector.close()
        analysisExecutor.shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_EXERCISE = "exercise"
    }
}

private class PoseAnalyzer(
    private val detector: PoseDetector,
    private val onPose: (Pose) -> Unit,
) : ImageAnalysis.Analyzer {

    private val minFrameGapMs = 1000L / Config.MAX_POSE_FPS
    private var lastFrameAt = 0L

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(proxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        val media = proxy.image
        if (media == null || now - lastFrameAt < minFrameGapMs) {
            proxy.close()
            return
        }
        lastFrameAt = now
        val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        detector.process(input)
            .addOnSuccessListener { onPose(it) }
            .addOnCompleteListener { proxy.close() }
    }
}

@Composable
private fun PickerScreen(onPick: (Exercise) -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Text(
            "Choose a workout",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp)
        )
        Text(
            "Finish it to unlock your apps.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(Exercise.entries.toList()) { e ->
                Card(Modifier.fillMaxWidth().clickable { onPick(e) }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                e.goal,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "+${e.rewardMinutes} min",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Close")
        }
    }
}

@Composable
private fun CameraWorkoutScreen(
    exercise: Exercise,
    progress: Progress?,
    analyzer: ImageAnalysis.Analyzer,
    executor: ExecutorService,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasCamera = it
    }
    LaunchedEffect(Unit) { if (!hasCamera) askCamera.launch(Manifest.permission.CAMERA) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasCamera) {
            CameraPreview(analyzer, executor)
        } else {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Camera permission is needed to check your workout. " +
                        "Video is processed on your phone and never saved.",
                    color = Color.White, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { askCamera.launch(Manifest.permission.CAMERA) }) {
                    Text("Allow camera")
                }
            }
        }

        Text(
            exercise.setupTip,
            color = Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .safeDrawingPadding()
                .padding(16.dp)
                .background(Color(0x99000000), RoundedCornerShape(12.dp))
                .padding(12.dp)
        )

        ProgressPanel(
            exercise = exercise,
            progress = progress,
            onCancel = onCancel,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun ProgressPanel(
    exercise: Exercise,
    progress: Progress?,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val done = progress?.done ?: 0
    Column(
        modifier
            .fillMaxWidth()
            .safeDrawingPadding()
            .padding(16.dp)
            .background(Color(0xCC000000), RoundedCornerShape(16.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(exercise.title, color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            (progress?.hint ?: Hint.NOT_VISIBLE).text,
            color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "$done / ${exercise.target} ${exercise.unit}",
            color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { done / exercise.target.toFloat() },
            modifier = Modifier.fillMaxWidth().height(8.dp)
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onCancel) { Text("Choose another workout", color = Color.White) }
    }
}

@Composable
private fun WalkScreen(
    exercise: Exercise,
    progress: Progress?,
    onStepTotal: (Float) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val needsPermission = Build.VERSION.SDK_INT >= 29
    var granted by remember {
        mutableStateOf(
            !needsPermission || ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
    }
    LaunchedEffect(Unit) {
        if (!granted && needsPermission) ask.launch(Manifest.permission.ACTIVITY_RECOGNITION)
    }

    var noSensor by remember { mutableStateOf(false) }
    if (granted) {
        DisposableEffect(Unit) {
            val sm = context.getSystemService(SensorManager::class.java)
            val counter = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            val detector = sm?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
            var detected = 0f
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    if (event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
                        onStepTotal(event.values[0])
                    } else {
                        detected += 1f
                        onStepTotal(detected)
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            val sensor = counter ?: detector
            if (sm == null || sensor == null) {
                noSensor = true
            } else {
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
            onDispose { sm?.unregisterListener(listener) }
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            !granted -> {
                Text(
                    "Allow physical activity access so FitLock can count your steps. " +
                        "Step data stays on your phone.",
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { ask.launch(Manifest.permission.ACTIVITY_RECOGNITION) }) {
                    Text("Allow")
                }
            }
            noSensor -> Text(
                "This phone has no step sensor. Please choose another workout.",
                textAlign = TextAlign.Center
            )
            else -> {
                Text(exercise.setupTip, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                Text(
                    "${progress?.done ?: 0} / ${exercise.target} steps",
                    fontSize = 34.sp, fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { (progress?.done ?: 0) / exercise.target.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(8.dp)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel) { Text("Choose another workout") }
    }
}

@Composable
private fun CameraPreview(analyzer: ImageAnalysis.Analyzer, executor: ExecutorService) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    // Battery: release the camera as soon as this preview leaves the screen.
    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(view.surfaceProvider)
                }
                val resolution = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(640, 480),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    ).build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolution)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(executor, analyzer) }
                val selector =
                    if (provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA
                    else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            }, ContextCompat.getMainExecutor(ctx))
            view
        }
    )
}

@Composable
private fun DoneScreen(exercise: Exercise, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.CheckCircle, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.height(72.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text("Great work!", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "${exercise.title} done. You earned ${exercise.rewardMinutes} minutes of screen time.",
            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
    }
}
