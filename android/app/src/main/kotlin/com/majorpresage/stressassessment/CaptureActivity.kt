package com.majorpresage.stressassessment

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.presagetech.smartspectra.CameraPosition
import com.presagetech.smartspectra.ProcessingStatus
import com.presagetech.smartspectra.SmartSpectraConfig
import com.presagetech.smartspectra.SmartSpectraSdk
import com.presagetech.smartspectra.proto.MetricTypesProto.MetricType
import com.presagetech.smartspectra.proto.MetricsProto.ExpressionType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The live capture screen -- was MainActivity/the app's only screen before the UI
 * restructure; reached from HomeActivity via "New Assessment". Stopping a session (once at
 * least one prediction has landed) hands off to RecommendationActivity with that prediction
 * and finishes this Activity, so back-stack-wise the flow is Home -> Capture (removed) ->
 * Recommendation -> Home. Backing out before any prediction lands just returns to Home via
 * the system back button, same as before.
 *
 * Extends Presage's SmartSpectra quickstart demo with our own stress classifier: Presage
 * supplies mean_hr_bpm/sdnn_ms/rmssd_ms (Layer 2, cardio) AND the raw face landmarks we
 * compute blink/EAR features from ourselves (Layer 2, behavioral) -- our TFLite model
 * (Layer 1, models/stress_classifier.tflite) turns a calibrated feature window into a
 * Relaxed/Moderate/High prediction, saved locally via Room (see AppDatabase.kt) on every
 * prediction. See PLAN.md's "Phase 3" section for the full architecture.
 *
 * Milestone 3 (real blink/EAR features) resolved by inspecting Presage's own public
 * docs/source (github.com/Presage-Security/SmartSpectra, android/docs/metrics.md +
 * docs/data-types.md + docs/model-cards-and-limitations.md), not by guessing:
 * `Face.landmarksList` -> `Landmarks.valueList: List<Point2dFloat>` (named x/y fields,
 * NOT a flat float list as originally suspected), 478 points in pixel coordinates using
 * the same numbering as MediaPipe's face mesh (confirmed by Presage's own model card,
 * which links the identical MediaPipe landmark reference image our Python training
 * pipeline's face_mesh.py already uses) -- so FaceEarExtractor's existing landmark
 * indices apply directly with no remapping.
 */
class CaptureActivity : ComponentActivity() {
    private companion object {
        const val API_KEY = "YOUR_API_KEY"
    }

    private val sdk by lazy { SmartSpectraSdk.shared }

    private lateinit var stressClassifier: StressClassifier
    private lateinit var calibrationSession: CalibrationSession
    private lateinit var cardioAccumulator: PresageCardioAccumulator
    private val faceEarAccumulator = FaceEarExtractor.BehavioralWindowAccumulator()
    private lateinit var pipelineController: StressPipelineController
    private lateinit var stressLevelLabel: TextView
    private var latestLandmarksTimestamp: Long = Long.MIN_VALUE

    private lateinit var heartRateLabel: TextView
    private lateinit var expressionLabel: TextView
    private lateinit var breathingRateLabel: TextView
    private lateinit var hrvLabel: TextView
    private lateinit var chestGraphView: SignalGraphView
    private lateinit var abdomenGraphView: SignalGraphView
    private lateinit var arterialPressureGraphView: SignalGraphView
    private lateinit var statusLabel: TextView
    private lateinit var validationLabel: TextView
    private lateinit var toggleButton: Button
    private lateinit var permissionOverlay: FrameLayout
    private lateinit var permissionButton: Button
    private lateinit var noFaceHintView: TextView

    private var latestChestTimestamp: Long = Long.MIN_VALUE
    private var latestAbdomenTimestamp: Long = Long.MIN_VALUE
    private var latestPressureTimestamp: Long = Long.MIN_VALUE
    private var latestHrvTimestamp: Long = Long.MIN_VALUE
    private var lastFaceFrameWallClockMs: Long = 0L
    private var permissionPermanentlyDenied = false
    private var latestPrediction: StressClassifier.Prediction? = null

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            hidePermissionOverlay()
            startProcessing()
        } else {
            // If the system won't show a rationale anymore, the user picked "Don't ask
            // again" (or it's permanently denied on this OS version) -- a second
            // launch() call would silently no-op, so route to the app's system Settings
            // page instead.
            permissionPermanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.CAMERA)
            showPermissionOverlay()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Without this, the screen locking mid-session pauses the Activity, which stops the
        // SDK (see onPause() below) and silently kills an in-progress capture -- including,
        // worst case, live in front of evaluators.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sdk.config.apiKey = API_KEY
        sdk.config.imageOutputEnabled = false
        sdk.config.cameraPosition = CameraPosition.FRONT
        sdk.config.requestedMetrics =
            SmartSpectraConfig.breathingMetrics +
                    SmartSpectraConfig.cardioMetrics +
                    // FACE_LANDMARKS added for Milestone 3 -- without explicitly requesting
                    // it, metrics.face.landmarksList stays empty (same "empty unless
                    // requested" rule the SDK docs describe for cardio fields). We do NOT
                    // request BLINKING: we compute blinks ourselves from EAR, matching the
                    // Python training pipeline exactly (see FaceEarExtractor's class doc).
                    listOf(MetricType.EXPRESSIONS, MetricType.FACE_LANDMARKS)

        stressClassifier = StressClassifier(this)
        calibrationSession = CalibrationSession()
        cardioAccumulator = PresageCardioAccumulator()
        pipelineController = StressPipelineController(
            cardioAccumulator = cardioAccumulator,
            faceEarAccumulator = faceEarAccumulator,
            calibrationSession = calibrationSession,
            stressClassifier = stressClassifier,
            onCalibrationProgress = { elapsed, total ->
                val secondsLeft = ((total - elapsed) / 1000).coerceAtLeast(0)
                stressLevelLabel.text = "Calibrating... ${secondsLeft}s left"
            },
            onCalibrationComplete = {
                stressLevelLabel.text = "Calibrated -- predicting..."
            },
            onPrediction = { prediction ->
                val pct = (prediction.confidence * 100).roundToInt()
                stressLevelLabel.text = "${prediction.level} ($pct%)"
                savePrediction(prediction)  // new: persist every prediction locally
                latestPrediction = prediction
                // A session is a single reading, not a continuous monitor -- stop right
                // after the first live prediction lands and hand off to Recommendation
                // (breathing exercise for Moderate/High, guided meditation option for
                // Relaxed -- see RecommendationActivity's per-level UI) instead of looping
                // live windows until the user manually taps Stop.
                stopAndHandOff(prediction)
            },
            onWindowSkipped = { /* no-op for now -- see SETUP.md if this fires constantly */ },
            onCalibrationFailed = {
                // pipelineController already called stop() on itself -- just release the SDK
                // and back out to Home rather than leaving "Calibrating..." stuck forever.
                lifecycleScope.launch { runCatching { sdk.stop() } }
                Toast.makeText(
                    this,
                    "Couldn't get a clear signal -- check your lighting and hold steady, then try again",
                    Toast.LENGTH_LONG,
                ).show()
                finish()
            },
        )

        buildUi()
        bindSdk()
        resetMeasurementUi()
        statusLabel.text = "Status: Idle"
    }

    /** Room writes must be off the main thread; lifecycleScope.launch's default dispatcher
     * (Dispatchers.Main.immediate) is fine here because Room's suspend DAO functions
     * internally switch to a background thread themselves -- no explicit
     * Dispatchers.IO needed. Fire-and-forget: if this fails, the live prediction still
     * displayed correctly, so we don't want a storage error interrupting the session --
     * logged via runCatching rather than crashing. */
    private fun savePrediction(prediction: StressClassifier.Prediction) {
        lifecycleScope.launch {
            runCatching {
                val probs = prediction.probabilities
                AppDatabase.get(this@CaptureActivity).assessmentDao().insert(
                    AssessmentResult(
                        timestampMs = System.currentTimeMillis(),
                        stressLevel = prediction.level.name,
                        confidence = prediction.confidence,
                        relaxedProb = probs.getOrElse(0) { 0f },
                        moderateProb = probs.getOrElse(1) { 0f },
                        highProb = probs.getOrElse(2) { 0f },
                    ),
                )
            }
        }
    }

    override fun onPause() {
        super.onPause()
        lifecycleScope.launch {
            when (sdk.processingStatus.value) {
                ProcessingStatus.RUNNING,
                ProcessingStatus.STARTING,
                ProcessingStatus.STOPPING,
                    -> runCatching { sdk.stop() }
                else -> Unit
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        pipelineController.stop()
        stressClassifier.close()
    }

    private fun bindSdk() {
        sdk.processingStatus.observe(this) { updateProcessingStatus(it) }
        sdk.validationStatus.observe(this) { status ->
            validationLabel.text = "Validation: ${status?.code?.name?.replace('_', ' ') ?: "--"}"
        }
        sdk.error.observe(this) { error ->
            if (error != null) {
                statusLabel.text = "Error: ${error.message ?: "Unknown"}"
            }
        }
        sdk.metrics.observe(this) { metrics ->
            if (metrics == null) return@observe
            if (metrics.hasCardio()) {
                val pulse = metrics.cardio.pulseRateList
                    .lastOrNull { it.timestamp > 0 }
                    ?.value
                    ?.roundToInt()
                if (pulse != null) {
                    heartRateLabel.text = "$pulse bpm"
                    cardioAccumulator.onPulseRateSample(pulse.toDouble())
                }
                metrics.cardio.arterialPressureTraceList.forEach { sample ->
                    if (sample.timestamp > latestPressureTimestamp) {
                        latestPressureTimestamp = sample.timestamp
                        arterialPressureGraphView.appendValue(sample.value)
                    }
                }
                // Gate on the SDK's own hrv.timestamp advancing (same pattern as
                // latestChestTimestamp/latestLandmarksTimestamp below) rather than calling
                // onHrvSample() on every metrics payload -- hrvList.lastOrNull() otherwise
                // returns the same stale Hrv object repeatedly between real updates, which
                // would make PresageCardioAccumulator's own staleness clock look fresh when
                // nothing new has actually arrived.
                metrics.cardio.hrvList.lastOrNull { it.timestamp > 0 }?.let { hrv ->
                    if (hrv.timestamp > latestHrvTimestamp) {
                        latestHrvTimestamp = hrv.timestamp
                        if (hrv.rmssd > 0) {
                            hrvLabel.text = "${(hrv.rmssd * 10).roundToInt() / 10.0} ms"
                        }
                        cardioAccumulator.onHrvSample(hrv.sdnn, hrv.rmssd)
                    }
                }
            }
            if (metrics.hasBreathing()) {
                if (metrics.breathing.rateCount > 0) {
                    val breathingRate = metrics.breathing.rateList.last().value.roundToInt()
                    breathingRateLabel.text = "$breathingRate bpm"
                }
                metrics.breathing.upperTraceList.forEach { sample ->
                    if (sample.timestamp > latestChestTimestamp) {
                        latestChestTimestamp = sample.timestamp
                        chestGraphView.appendValue(sample.value)
                    }
                }
                metrics.breathing.lowerTraceList.forEach { sample ->
                    if (sample.timestamp > latestAbdomenTimestamp) {
                        latestAbdomenTimestamp = sample.timestamp
                        abdomenGraphView.appendValue(sample.value)
                    }
                }
            }
            if (metrics.hasFace()) {
                val expression = metrics.face.expressionList.lastOrNull()
                if (expression != null) {
                    val topScore = expression.scoresList
                        .filter { it.confidence > 0f }
                        .maxByOrNull { it.confidence }
                    val expressionName = topScore?.type?.expressionName()
                    if (expressionName != null) {
                        expressionLabel.text = "%-8.8s %3d%%".format(expressionName, topScore.confidence.roundToInt())
                    }
                }

                // Feed every NEW landmark sample into our own EAR/blink accumulator.
                // Iterate the full list (not just lastOrNull()) and track timestamps the
                // same way chest/abdomen/pressure traces already do above -- landmarks are
                // a frame-driven trace (~30Hz per Presage's docs), so relying on LiveData's
                // latest-only delivery would silently drop frames and corrupt short
                // (~0.1s) blink-duration detection.
                metrics.face.landmarksList.forEach { sample ->
                    if (sample.timestamp > latestLandmarksTimestamp) {
                        latestLandmarksTimestamp = sample.timestamp
                        lastFaceFrameWallClockMs = System.currentTimeMillis()
                        val points = sample.valueList
                        val maxIdxNeeded = maxOf(
                            FaceEarExtractor.RIGHT_EYE_EAR_IDX.max(),
                            FaceEarExtractor.LEFT_EYE_EAR_IDX.max(),
                        )
                        val earAvg = if (points.size > maxIdxNeeded) {
                            fun eyePoints(idx: IntArray) = idx.map { i ->
                                FaceEarExtractor.Point(points[i].x, points[i].y)
                            }
                            val earRight = FaceEarExtractor.eyeAspectRatio(eyePoints(FaceEarExtractor.RIGHT_EYE_EAR_IDX))
                            val earLeft = FaceEarExtractor.eyeAspectRatio(eyePoints(FaceEarExtractor.LEFT_EYE_EAR_IDX))
                            (earLeft + earRight) / 2f
                        } else {
                            null // fewer points than expected this sample -- treat like "no face" (breaks a blink run)
                        }
                        faceEarAccumulator.addFrame(earAvg)
                    }
                }
            }
        }
    }

    private fun buildUi() {
        val horizontalInset = dp(14)
        val topInsetSpacing = dp(8)
        val bottomInsetSpacing = dp(12)
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Theme.BACKGROUND_TOP, Theme.BACKGROUND_BOTTOM),
            )
        }
        val previewView = PreviewView(this).apply {
            contentDescription = "SmartSpectra preview output"
            setBackgroundColor(Color.BLACK)
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        sdk.config.previewSurfaceProvider = previewView.surfaceProvider
        val previewParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(465),
            Gravity.TOP,
        )
        root.addView(previewView, previewParams)
        val previewOverlay = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x33000000, 0x00000000, 0xCC05070C.toInt()),
            )
        }
        val previewOverlayParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(465),
            Gravity.TOP,
        )
        root.addView(
            previewOverlay,
            previewOverlayParams,
        )
        val topPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(horizontalInset, topInsetSpacing, horizontalInset, 0)
        }
        root.addView(
            topPanel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )
        val topRow = horizontalRow()
        statusLabel = statusPill("Status", "Idle", Theme.CORAL)
        validationLabel = statusPill("Validation", "--", Theme.AMBER)
        toggleButton = Button(this).apply {
            text = "Start"
            setAllCaps(false)
            setTextColor(Color.BLACK)
            backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            setOnClickListener { toggleProcessing() }
        }
        topRow.addView(statusLabel, weightedParams(endMargin = dp(8)))
        topRow.addView(validationLabel, weightedParams(endMargin = dp(8)))
        topRow.addView(toggleButton, LinearLayout.LayoutParams(dp(92), dp(42)))
        topPanel.addView(topRow)
        noFaceHintView = textView(
            "No face detected — center your face in frame",
            sizeSp = 12f, color = Theme.TEXT_PRIMARY, bold = true,
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Theme.colorWithAlpha(Theme.AMBER, 46))
                setStroke(dp(1), Theme.colorWithAlpha(Theme.AMBER, 140))
                cornerRadius = dp(14).toFloat()
            }
            visibility = View.GONE
        }
        topPanel.addView(noFaceHintView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(8); gravity = Gravity.CENTER_HORIZONTAL })
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(horizontalInset, 0, horizontalInset, 0)
        }
        val panelParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        )
        root.addView(
            panel,
            panelParams,
        )
        heartRateLabel = textView(sizeSp = 23f, color = Theme.CORAL, bold = true)
        breathingRateLabel = textView(sizeSp = 23f, color = Theme.TEAL, bold = true)
        val rateRow = horizontalRow()
        rateRow.addView(metricCard("Pulse Rate", heartRateLabel, Theme.CORAL), weightedParams(endMargin = dp(8)))
        rateRow.addView(metricCard("Breathing Rate", breathingRateLabel, Theme.TEAL), weightedParams())
        panel.addView(rateRow, matchWrapBottomMargin(dp(10)))
        hrvLabel = textView(sizeSp = 23f, color = Theme.TEXT_PRIMARY, bold = true)
        expressionLabel = textView(sizeSp = 20f, color = Theme.TEXT_PRIMARY, bold = true).apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            includeFontPadding = false
        }
        val summaryRow = horizontalRow()
        summaryRow.addView(metricCard("HRV RMSSD", hrvLabel, Theme.MINT), weightedParams(endMargin = dp(8)))
        summaryRow.addView(metricCard("Expression", expressionLabel, Theme.AMBER), weightedParams())
        panel.addView(summaryRow, matchWrapBottomMargin(dp(10)))

        stressLevelLabel = textView(sizeSp = 20f, color = Theme.TEXT_PRIMARY, bold = true)
        panel.addView(metricCard("Stress Level", stressLevelLabel, Theme.VIOLET), matchWrapBottomMargin(dp(10)))

        arterialPressureGraphView = SignalGraphView(this, Theme.VIOLET)
        panel.addView(waveformCard("Arterial Pressure", arterialPressureGraphView), matchWrapBottomMargin(dp(10)))
        chestGraphView = SignalGraphView(this, Theme.TEAL)
        abdomenGraphView = SignalGraphView(this, Theme.BLUE)
        val breathingRow = horizontalRow()
        breathingRow.addView(waveformCard("Chest Waveform", chestGraphView), weightedParams(endMargin = dp(8)))
        breathingRow.addView(waveformCard("Abdomen Waveform", abdomenGraphView), weightedParams())
        panel.addView(breathingRow, matchHeight(dp(126)))

        // Camera-permission-denied state -- shown over everything else instead of just
        // rewriting statusLabel's text, since a bare status-pill message gives the user no
        // way to actually recover from a denial.
        permissionOverlay = FrameLayout(this).apply {
            setBackgroundColor(0xF2080B14.toInt())
            visibility = View.GONE
        }
        val permissionColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(32), 0, dp(32), 0)
        }
        permissionColumn.addView(textView(
            "Camera access needed", sizeSp = 19f, color = Theme.TEXT_PRIMARY, bold = true,
        ).apply { gravity = Gravity.CENTER })
        permissionColumn.addView(textView(
            "CalmSense needs your camera to read pulse and facial signals for this assessment. Nothing is recorded or leaves your phone.",
            sizeSp = 14f, color = Theme.TEXT_MUTED,
        ).apply { gravity = Gravity.CENTER }, matchWrapTopMargin(dp(10)))
        permissionButton = Button(this).apply {
            text = "Grant Camera Access"
            setAllCaps(false)
            setTextColor(Color.BLACK)
            backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            setOnClickListener { onPermissionButtonClick() }
        }
        permissionColumn.addView(permissionButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(52),
        ).apply { topMargin = dp(22) })
        permissionOverlay.addView(permissionColumn, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
        ))
        root.addView(permissionOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
            val systemBars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val previewTopMargin = systemBars.top + topInsetSpacing
            previewParams.topMargin = previewTopMargin
            previewView.layoutParams = previewParams
            previewOverlayParams.topMargin = previewTopMargin
            previewOverlay.layoutParams = previewOverlayParams
            topPanel.setPadding(
                horizontalInset + systemBars.left,
                previewTopMargin,
                horizontalInset + systemBars.right,
                0,
            )
            panel.setPadding(
                horizontalInset + systemBars.left,
                0,
                horizontalInset + systemBars.right,
                0,
            )
            panelParams.bottomMargin = systemBars.bottom + bottomInsetSpacing
            panel.layoutParams = panelParams
            windowInsets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun toggleProcessing() {
        when (sdk.processingStatus.value) {
            ProcessingStatus.RUNNING -> {
                // In practice this only fires if Stop is tapped before the first live
                // prediction lands (e.g. still calibrating) -- once onPrediction's own
                // stopAndHandOff() runs, the Activity is already finishing. Hand off with
                // whatever we last predicted if there is one; otherwise there's nothing to
                // hand off, so just stay here rather than launching with no data.
                lifecycleScope.launch { runCatching { sdk.stop() } }
                pipelineController.stop()
                latestPrediction?.let { navigateToRecommendation(it) }
            }
            ProcessingStatus.STARTING, ProcessingStatus.STOPPING -> Unit
            else -> startProcessing()
        }
    }

    /** A capture session is a single reading, not a continuous monitor -- called from
     * onPrediction as soon as the first live window produces a result, so the user lands on
     * Recommendation automatically instead of having to tap Stop themselves. */
    private fun stopAndHandOff(prediction: StressClassifier.Prediction) {
        lifecycleScope.launch { runCatching { sdk.stop() } }
        pipelineController.stop()
        navigateToRecommendation(prediction)
    }

    private fun navigateToRecommendation(prediction: StressClassifier.Prediction) {
        startActivity(
            Intent(this, RecommendationActivity::class.java).apply {
                putExtra(RecommendationActivity.EXTRA_LEVEL, prediction.level.name)
                putExtra(RecommendationActivity.EXTRA_CONFIDENCE, prediction.confidence)
            },
        )
        finish()
    }

    private fun startProcessing() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        hidePermissionOverlay()
        lifecycleScope.launch {
            resetMeasurementUi()
            runCatching { sdk.start() }
                .onSuccess {
                    pipelineController.startCalibration()
                    startFaceDetectionWatcher()
                }
                .onFailure {
                    statusLabel.text = "Error: ${it.message ?: "Unknown"}"
                }
        }
    }

    private fun showPermissionOverlay() {
        permissionButton.text = if (permissionPermanentlyDenied) "Open Settings" else "Grant Camera Access"
        permissionOverlay.visibility = View.VISIBLE
    }

    private fun hidePermissionOverlay() {
        permissionOverlay.visibility = View.GONE
    }

    private fun onPermissionButtonClick() {
        if (permissionPermanentlyDenied) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                },
            )
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    /** Polls once a second while RUNNING and shows a hint if no new face-landmark frame has
     * arrived in 3s -- otherwise the metric cards just silently freeze on stale values with
     * no indication the camera has lost the user's face. Runs inside lifecycleScope so it's
     * automatically cancelled on stop/destroy; the while-condition itself ends the loop
     * within ~1s of processing actually stopping. */
    private fun startFaceDetectionWatcher() {
        lifecycleScope.launch {
            while (sdk.processingStatus.value == ProcessingStatus.RUNNING) {
                val staleMs = System.currentTimeMillis() - lastFaceFrameWallClockMs
                noFaceHintView.visibility =
                    if (lastFaceFrameWallClockMs > 0 && staleMs > 3000) View.VISIBLE else View.GONE
                delay(1000)
            }
            noFaceHintView.visibility = View.GONE
        }
    }

    private fun updateProcessingStatus(status: ProcessingStatus?) {
        when (status) {
            ProcessingStatus.IDLE -> {
                statusLabel.text = "Status: Idle"
                toggleButton.text = "Start"
                toggleButton.isEnabled = true
            }
            ProcessingStatus.STARTING -> {
                statusLabel.text = "Status: Starting"
                toggleButton.text = "Starting..."
                toggleButton.isEnabled = false
            }
            ProcessingStatus.RUNNING -> {
                statusLabel.text = "Status: Running"
                toggleButton.text = "Stop"
                toggleButton.isEnabled = true
            }
            ProcessingStatus.STOPPING -> {
                statusLabel.text = "Status: Stopping"
                toggleButton.text = "Stopping..."
                toggleButton.isEnabled = false
            }
            ProcessingStatus.ERROR -> {
                toggleButton.text = "Start"
                toggleButton.isEnabled = true
            }
            null -> Unit
        }
    }

    private fun resetMeasurementUi() {
        latestChestTimestamp = Long.MIN_VALUE
        latestAbdomenTimestamp = Long.MIN_VALUE
        latestPressureTimestamp = Long.MIN_VALUE
        latestHrvTimestamp = Long.MIN_VALUE
        lastFaceFrameWallClockMs = 0L
        noFaceHintView.visibility = View.GONE
        latestPrediction = null
        chestGraphView.reset()
        abdomenGraphView.reset()
        arterialPressureGraphView.reset()
        heartRateLabel.text = "-- bpm"
        expressionLabel.text = "--"
        breathingRateLabel.text = "-- bpm"
        hrvLabel.text = "-- ms"
        stressLevelLabel.text = "--"
    }

    private fun card(buildChildren: LinearLayout.() -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Theme.CARD_OVERLAY)
                cornerRadius = dp(20).toFloat()
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            buildChildren()
        }

    private fun metricCard(title: String, value: TextView, accent: Int): LinearLayout =
        card {
            addView(textView(title, sizeSp = 12f, color = Theme.TEXT_MUTED, bold = true))
            addView(value, matchWrapTopMargin(dp(4)))
        }.apply {
            background = GradientDrawable().apply {
                setColor(Theme.CARD_OVERLAY)
                setStroke(dp(1), Theme.colorWithAlpha(accent, 70))
                cornerRadius = dp(20).toFloat()
            }
        }

    private fun waveformCard(title: String, graphView: SignalGraphView): LinearLayout =
        card {
            addView(textView(title, sizeSp = 12f, color = Theme.TEXT_PRIMARY, bold = true))
            addView(graphView, matchHeight(dp(78)).apply { topMargin = dp(6) })
        }

    private fun statusPill(title: String, value: String, accent: Int): TextView =
        textView("$title: $value", sizeSp = 12f, color = Theme.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            background = GradientDrawable().apply {
                setColor(0x26FFFFFF)
                setStroke(dp(1), Theme.colorWithAlpha(accent, 90))
                cornerRadius = dp(18).toFloat()
            }
        }

    private fun horizontalRow(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun textView(
        text: String = "",
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private fun matchWrapBottomMargin(bottomMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { this.bottomMargin = bottomMargin }

    private fun matchHeight(height: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            height,
        )

    private fun matchWrapTopMargin(topMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { this.topMargin = topMargin }

    private fun weightedParams(endMargin: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = endMargin
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun ExpressionType.expressionName(): String? =
        when (this) {
            ExpressionType.ANGRY -> "Angry"
            ExpressionType.CONTEMPT -> "Contempt"
            ExpressionType.DISGUST -> "Disgust"
            ExpressionType.FEAR -> "Fear"
            ExpressionType.HAPPY -> "Happy"
            ExpressionType.NEUTRAL -> "Neutral"
            ExpressionType.SAD -> "Sad"
            ExpressionType.SURPRISE -> "Surprise"
            else -> null
        }
}

private class SignalGraphView(
    context: android.content.Context,
    private val graphColor: Int,
) : View(context) {
    private companion object {
        const val GRID_ALPHA = 12
        const val LINE_ALPHA = 170
    }
    private val samples = ArrayDeque<Float>()
    private val maxPoints = 200
    private val inset = 10f
    private val linePath = Path()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(GRID_ALPHA, 255, 255, 255)
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorWithAlpha(LINE_ALPHA)
        strokeWidth = 3.5f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    fun appendValue(value: Float) {
        samples.addLast(value)
        while (samples.size > maxPoints) {
            samples.removeFirst()
        }
        invalidate()
    }
    fun reset() {
        samples.clear()
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sampleCount = samples.size
        if (sampleCount < 2) return
        val drawLeft = inset
        val drawTop = inset
        val drawRight = width - inset
        val drawBottom = height - inset
        val drawWidth = drawRight - drawLeft
        val drawHeight = drawBottom - drawTop
        for (gridLine in 1..3) {
            val y = drawTop + drawHeight * (1f - gridLine / 4f)
            canvas.drawLine(drawLeft, y, drawRight, y, gridPaint)
        }
        var minValue = Float.POSITIVE_INFINITY
        var maxValue = Float.NEGATIVE_INFINITY
        samples.forEach {
            minValue = min(minValue, it)
            maxValue = max(maxValue, it)
        }
        val range = if (maxValue - minValue == 0f) 1f else maxValue - minValue
        linePath.reset()
        samples.forEachIndexed { index, value ->
            val x = drawLeft + drawWidth * index / (sampleCount - 1)
            val normalized = (value - minValue) / range
            val y = drawBottom - normalized * drawHeight
            if (index == 0) {
                linePath.moveTo(x, y)
            } else {
                linePath.lineTo(x, y)
            }
        }
        canvas.drawPath(linePath, linePaint)
    }
    private fun colorWithAlpha(alpha: Int): Int =
        Color.argb(alpha, Color.red(graphColor), Color.green(graphColor), Color.blue(graphColor))
}
