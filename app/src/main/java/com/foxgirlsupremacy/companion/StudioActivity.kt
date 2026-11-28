package com.foxgirlsupremacy.companion

import android.Manifest
import android.content.pm.PackageManager
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.view.View
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Dedicated Live2D studio: previews the selected model, starts/stops the
 * VirtualFaceCapture camera pipeline, exposes live FPS/calibration state and
 * provides direct Cubism parameter controls for model validation.
 */
class StudioActivity : AppCompatActivity() {
    private lateinit var renderer: VirtualFaceCaptureRenderer
    private lateinit var statusText: TextView
    private lateinit var fpsText: TextView
    private lateinit var calibrationText: TextView
    private lateinit var trackingButton: Button
    private var tracker: VirtualFaceCaptureController? = null
    private var tracking = false
    private var selectedAudioMode = ScreenRecordingService.AUDIO_NONE
    private var recording = false
    private lateinit var recordButton: Button
    private lateinit var audioStatus: TextView
    private var receiverRegistered = false
    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            ScreenRecordingService.start(this, result.resultCode, result.data!!, selectedAudioMode)
            recording = true
            recordButton.text = "Parar gravação"
            audioStatus.text = "Gravação em andamento…"
        } else audioStatus.text = "Permissão de captura de tela não concedida."
    }
    private val microphonePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestScreenCapture()
        else Toast.makeText(this, "Permissão do microfone negada. Escolha sem áudio.", Toast.LENGTH_LONG).show()
    }
    private val recordingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                ScreenRecordingService.ACTION_ERROR -> {
                    recording = false
                    recordButton.text = "Iniciar gravação MP4"
                    audioStatus.text = intent.getStringExtra(ScreenRecordingService.EXTRA_ERROR) ?: "Falha na gravação."
                }
                ScreenRecordingService.ACTION_SAVED -> {
                    recording = false
                    recordButton.text = "Iniciar gravação MP4"
                    val warning = intent.getStringExtra(ScreenRecordingService.EXTRA_WARNING).orEmpty()
                    audioStatus.text = if (warning.isBlank()) "Vídeo salvo na galeria!" else "Vídeo salvo, mas atenção: $warning"
                }
            }
        }
    }

    private var angleX = 0f
    private var angleY = 0f
    private var angleZ = 0f
    private var eyeLeft = 1f
    private var eyeRight = 1f
    private var mouthForm = 0f
    private var mouthOpen = 0f
    private var gazeX = 0f
    private var gazeY = 0f

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startTracking()
            else statusText.text = "A permissão da câmera é necessária para testar o rastreamento."
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // MainActivity stops the overlay and waits for its GL teardown before
        // launching Studio. Do not issue a second asynchronous stop here.

        val settings = Settings(this)
        val model = Live2DModels.resolve(this, settings.modelId)
        if (model == null) {
            Toast.makeText(this, "Importe um modelo Live2D primeiro.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(20, 18, 28))
        }

        val title = TextView(this).apply {
            text = "Estúdio Live2D"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(title)

        val preview = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(35, 31, 46))
        }
        root.addView(
            preview,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) 170 else 280),
            ),
        )

        renderer = VirtualFaceCaptureRenderer(
            appContext = this,
            modelDir = model.dir,
            modelJson = model.jsonFile,
            onReady = {
                runOnUiThread {
                    statusText.text = "Modelo carregado: ${model.id}"
                    applyManualParameters()
                }
            },
            onError = {
                runOnUiThread {
                    statusText.text = "Falha ao carregar o modelo. Confira os arquivos importados."
                }
            },
        )
        preview.addView(
            renderer.createView(this),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        statusText = TextView(this).apply {
            text = "Carregando modelo…"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, dp(10), 0, dp(4))
        }
        root.addView(statusText)

        val metrics = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fpsText = TextView(this).apply {
            text = "Tracking: — FPS"
            textSize = 14f
            setTextColor(Color.CYAN)
        }
        calibrationText = TextView(this).apply {
            text = "Calibração: parada"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(dp(16), 0, 0, 0)
        }
        metrics.addView(fpsText)
        metrics.addView(calibrationText)
        root.addView(metrics)

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        trackingButton = Button(this).apply {
            text = "Iniciar rastreamento"
            setOnClickListener { toggleTracking() }
        }
        val recalibrateButton = Button(this).apply {
            text = "Recalibrar"
            setOnClickListener {
                tracker?.recalibrate()
                renderer.recalibrateAdapter()
                statusText.text = "Recalibrando posição neutra…"
            }
        }
        val backButton = Button(this).apply {
            text = "Voltar"
            setOnClickListener { finish() }
        }
        actions.addView(trackingButton, LinearLayout.LayoutParams(0, dp(52), 1f))
        actions.addView(recalibrateButton, LinearLayout.LayoutParams(0, dp(52), 1f))
        actions.addView(backButton, LinearLayout.LayoutParams(0, dp(52), 1f))
        root.addView(actions)
        val recorderPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(43, 37, 55))
        }
        recorderPanel.addView(TextView(this).apply {
            text = "Gravação de tela"
            textSize = 18f
            setTextColor(Color.WHITE)
        })
        recorderPanel.addView(TextView(this).apply {
            text = "Fonte de áudio"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(8), 0, 0)
        })
        val audioChoices = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val choices = listOf(
            "Sem áudio" to ScreenRecordingService.AUDIO_NONE,
            "Microfone" to ScreenRecordingService.AUDIO_MIC,
            "Áudio interno do celular" to ScreenRecordingService.AUDIO_INTERNAL,
            "Áudio interno + microfone" to ScreenRecordingService.AUDIO_BOTH
        )
        choices.forEach { (label, mode) ->
            val radio = RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                setTextColor(Color.WHITE)
                tag = mode
                setOnClickListener {
                    if ((mode == ScreenRecordingService.AUDIO_INTERNAL || mode == ScreenRecordingService.AUDIO_BOTH) && android.os.Build.VERSION.SDK_INT < 29) {
                        Toast.makeText(this@StudioActivity, "Áudio interno requer Android 10 ou superior.", Toast.LENGTH_LONG).show()
                        val previous = (0 until audioChoices.childCount).map { audioChoices.getChildAt(it) as RadioButton }.firstOrNull { it.tag == selectedAudioMode }
                        if (previous != null) audioChoices.check(previous.id)
                    } else selectedAudioMode = mode
                }
            }
            audioChoices.addView(radio)
            if (mode == selectedAudioMode) audioChoices.check(radio.id)
        }
        recorderPanel.addView(audioChoices)
        recordButton = Button(this).apply {
            text = "Iniciar gravação MP4"
            setOnClickListener { toggleScreenRecording() }
        }
        recorderPanel.addView(recordButton)
        audioStatus = TextView(this).apply {
            text = "O Android pedirá autorização antes de capturar a tela."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(6), 0, 0)
        }
        recorderPanel.addView(audioStatus)
        root.addView(recorderPanel)

        val parameterPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(24))
        }
        root.addView(
            parameterPanel,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        addParameter(parameterPanel, "FPS máximo do render", 30f, 60f, settings.studioRenderFps.toFloat()) {
            settings.studioRenderFps = it.toInt()
            renderer.setTargetRenderFps(it.toInt())
        }
        addParameter(parameterPanel, "Suavização facial", 0f, 1f, settings.trackingSmoothing) {
            settings.trackingSmoothing = it
            renderer.setTrackingSmoothing(it)
        }
        addParameter(parameterPanel, "Ângulo X", -1f, 1f, angleX) { angleX = it }
        addParameter(parameterPanel, "Ângulo Y", -1f, 1f, angleY) { angleY = it }
        addParameter(parameterPanel, "Ângulo Z", -1f, 1f, angleZ) { angleZ = it }
        addParameter(parameterPanel, "Olho esquerdo", 0f, 1f, eyeLeft) { eyeLeft = it }
        addParameter(parameterPanel, "Olho direito", 0f, 1f, eyeRight) { eyeRight = it }
        addParameter(parameterPanel, "Forma da boca", -1f, 1f, mouthForm) { mouthForm = it }
        addParameter(parameterPanel, "Abertura da boca", 0f, 1f, mouthOpen) { mouthOpen = it }
        addParameter(parameterPanel, "Olhar X", -1f, 1f, gazeX) { gazeX = it }
        addParameter(parameterPanel, "Olhar Y", -1f, 1f, gazeY) { gazeY = it }

        renderer.setTargetRenderFps(settings.studioRenderFps)
        renderer.setTrackingSmoothing(settings.trackingSmoothing)

        // One page-level scroll container keeps the header, preview, action
        // buttons and parameter controls reachable in landscape orientation.
        val pageScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(Color.rgb(20, 18, 28))
            addView(
                root,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        setContentView(pageScroll)
        val filter = IntentFilter().apply {
            addAction(ScreenRecordingService.ACTION_ERROR)
            addAction(ScreenRecordingService.ACTION_SAVED)
        }
        ContextCompat.registerReceiver(this, recordingReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    private fun addParameter(
        parent: LinearLayout,
        label: String,
        min: Float,
        max: Float,
        initial: Float,
        onValue: (Float) -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val valueText = TextView(this).apply {
            text = "$label: ${"%.2f".format(initial)}"
            textSize = 13f
            setTextColor(Color.WHITE)
        }
        val seek = SeekBar(this).apply {
            this.max = 200
            progress = (((initial - min) / (max - min)) * this.max).toInt().coerceIn(0, this.max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = min + (max - min) * progress / 200f
                    valueText.text = "$label: ${"%.2f".format(value)}"
                    onValue(value)
                    if (!tracking) applyManualParameters()
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        row.addView(valueText)
        row.addView(seek)
        parent.addView(row)
    }

    private fun toggleScreenRecording() {
        if (recording) {
            ScreenRecordingService.stop(this)
            recording = false
            recordButton.text = "Finalizando…"
            audioStatus.text = "Salvando vídeo…"
            return
        }
        if (selectedAudioMode != ScreenRecordingService.AUDIO_NONE && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else requestScreenCapture()
    }
    private fun requestScreenCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }
    private fun toggleTracking() {
        if (tracking) stopTracking()
        else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startTracking()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startTracking() {
        if (tracking) return
        tracking = true
        trackingButton.text = "Parar rastreamento"
        renderer.setFaceTrackingActive(true)
        statusText.text = "Iniciando VirtualFaceCapture…"
        tracker = VirtualFaceCaptureController(
            context = this,
            onFrame = { blendShapes, headPose ->
                renderer.onFaceCaptureFrame(blendShapes, headPose)
            },
            onStatus = { message -> statusText.text = message },
            onFps = { fps -> fpsText.text = "Tracking: ${"%.1f".format(fps)} FPS" },
            onCalibration = { calibrating ->
                calibrationText.text = if (calibrating) "Calibração: em andamento" else "Calibração: pronta"
            },
        ).also { it.start() }
    }

    private fun stopTracking() {
        tracking = false
        tracker?.stop()
        tracker = null
        renderer.setFaceTrackingActive(false)
        trackingButton.text = "Iniciar rastreamento"
        fpsText.text = "Tracking: — FPS"
        calibrationText.text = "Calibração: parada"
        statusText.text = "Rastreamento desligado"
    }

    private fun applyManualParameters() {
        renderer.setManualParameters(
            angleX, angleY, angleZ,
            eyeLeft, eyeRight,
            mouthForm, mouthOpen,
            gazeX, gazeY,
        )
    }

    override fun onResume() {
        super.onResume()
        if (::renderer.isInitialized) renderer.onResume()
    }

    override fun onPause() {
        // Release Camera2 when Studio leaves the foreground. When finishing,
        // keep the GL thread alive until dispose() queues native teardown.
        if (tracking) stopTracking()
        if (::renderer.isInitialized && !isFinishing && !isChangingConfigurations) {
            renderer.onPause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        // ScreenRecordingService is intentionally independent from this Activity.
        // Leaving Studio must not stop an active recording: the overlay is loaded
        // by MainActivity after this Activity finishes.
        if (receiverRegistered) {
            runCatching { unregisterReceiver(recordingReceiver) }
            receiverRegistered = false
        }
        tracker?.stop()
        tracker = null
        if (::renderer.isInitialized) renderer.dispose()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
