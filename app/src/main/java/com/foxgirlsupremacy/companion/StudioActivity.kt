package com.foxgirlsupremacy.companion

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.util.Log
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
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
            text = "Rastreamento: — FPS"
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

        settings.applyStudioConfiguration(renderer)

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

        try {
            val controller = VirtualFaceCaptureController(
                context = this,
                onFrame = { blendShapes, headPose ->
                    renderer.onFaceCaptureFrame(blendShapes, headPose)
                },
                onStatus = { message ->
                    if (!isFinishing && !isDestroyed) statusText.text = message
                },
                onFps = { fps ->
                    if (!isFinishing && !isDestroyed) {
                        fpsText.text = "Rastreamento: ${"%.1f".format(fps)} FPS"
                    }
                },
                onCalibration = { calibrating ->
                    if (!isFinishing && !isDestroyed) {
                        calibrationText.text =
                            if (calibrating) "Calibração: em andamento" else "Calibração: pronta"
                    }
                },
            )
            tracker = controller
            controller.start()
        } catch (error: Throwable) {
            // Creating the native PipelineFaceTracker can fail before start()
            // gets a chance to run. Restore the Studio instead of crashing it.
            Log.e("StudioActivity", "Could not create face tracker", error)
            tracker = null
            tracking = false
            renderer.setFaceTrackingActive(false)
            trackingButton.text = "Iniciar rastreamento"
            statusText.text =
                "Não foi possível iniciar o rastreamento: ${error.javaClass.simpleName}"
        }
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
        tracker?.stop()
        tracker = null
        if (::renderer.isInitialized) renderer.dispose()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
