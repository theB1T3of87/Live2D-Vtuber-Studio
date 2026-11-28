package com.foxgirlsupremacy.companion

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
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

        // The overlay and Studio share one native Cubism singleton. Stop the
        // overlay before creating the preview renderer; MainActivity restarts
        // it when the user returns.
        OverlayService.stop(this)

        val settings = Settings(this)
        val model = Live2DModels.resolve(this, settings.modelId)
        if (model == null) {
            Toast.makeText(this, "Importe um modelo Live2D primeiro.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val rootScroll = ScrollView(this).apply {
            isFillViewport = true
            isSmoothScrollingEnabled = true
            setBackgroundColor(Color.rgb(20, 18, 28))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
            setBackgroundColor(Color.rgb(20, 18, 28))
        }
        // FrameLayout supplies the child layout params required by ScrollView.
        rootScroll.addView(root, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))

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
                dp(280),
            ),
        )

        renderer = VirtualFaceCaptureRenderer(this, model.dir, model.jsonFile) {
            runOnUiThread {
                statusText.text = "Modelo carregado: ${model.id}"
                applyManualParameters()
            }
        }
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

        val parameterPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(24))
        }
        root.addView(parameterPanel)

        val smoothingTitle = TextView(this).apply {
            text = "Suavização do Face Tracking"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, dp(12), 0, dp(4))
        }
        parameterPanel.addView(smoothingTitle)
        val smoothingHint = TextView(this).apply {
            text = "0% = resposta imediata • 100% = mais suave e gradual. As alterações também valem para o overlay."
            textSize = 12f
            setTextColor(Color.LTGRAY)
        }
        parameterPanel.addView(smoothingHint)
        val smoothingSettings = Settings(this)
        addSmoothingControl(parameterPanel, "Geral", smoothingSettings.smoothingOverall) { smoothingSettings.smoothingOverall = it }
        addSmoothingControl(parameterPanel, "Cabeça", smoothingSettings.smoothingHead) { smoothingSettings.smoothingHead = it }
        addSmoothingControl(parameterPanel, "Olhos", smoothingSettings.smoothingEyes) { smoothingSettings.smoothingEyes = it }
        addSmoothingControl(parameterPanel, "Boca", smoothingSettings.smoothingMouth) { smoothingSettings.smoothingMouth = it }
        addSmoothingControl(parameterPanel, "Olhar", smoothingSettings.smoothingGaze) { smoothingSettings.smoothingGaze = it }

        val manualTitle = TextView(this).apply {
            text = "Parâmetros manuais do modelo"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, dp(18), 0, dp(4))
        }
        parameterPanel.addView(manualTitle)

        addParameter(parameterPanel, "Ângulo X", -1f, 1f, angleX) { angleX = it }
        addParameter(parameterPanel, "Ângulo Y", -1f, 1f, angleY) { angleY = it }
        addParameter(parameterPanel, "Ângulo Z", -1f, 1f, angleZ) { angleZ = it }
        addParameter(parameterPanel, "Olho esquerdo", 0f, 1f, eyeLeft) { eyeLeft = it }
        addParameter(parameterPanel, "Olho direito", 0f, 1f, eyeRight) { eyeRight = it }
        addParameter(parameterPanel, "Forma da boca", -1f, 1f, mouthForm) { mouthForm = it }
        addParameter(parameterPanel, "Abertura da boca", 0f, 1f, mouthOpen) { mouthOpen = it }
        addParameter(parameterPanel, "Olhar X", -1f, 1f, gazeX) { gazeX = it }
        addParameter(parameterPanel, "Olhar Y", -1f, 1f, gazeY) { gazeY = it }

        setContentView(rootScroll)
    }

    private fun addSmoothingControl(
        parent: LinearLayout,
        label: String,
        initial: Int,
        onValue: (Int) -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val valueText = TextView(this).apply {
            text = "$label: $initial%"
            textSize = 13f
            setTextColor(Color.WHITE)
        }
        val seek = SeekBar(this).apply {
            max = 100
            progress = initial.coerceIn(0, 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    valueText.text = "$label: $progress%"
                    onValue(progress)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        row.addView(valueText)
        row.addView(seek)
        parent.addView(row)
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
        if (::renderer.isInitialized) renderer.onPause()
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
