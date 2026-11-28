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
 * Dedicated Live2D studio with a single scrollable content area so all
 * controls remain reachable in portrait and landscape orientations.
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

        val settings = Settings(this)
        val model = Live2DModels.resolve(this, settings.modelId)
        if (model == null) {
            Toast.makeText(this, "Importe um modelo Live2D primeiro.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
            setBackgroundColor(Color.rgb(20, 18, 28))
        }

        val title = TextView(this).apply {
            text = "Estúdio Live2D"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        }
        content.addView(title)

        val preview = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(35, 31, 46))
        }
        content.addView(
            preview,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(240)),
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
        content.addView(statusText)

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
            setPadding(dp(12), 0, 0, 0)
        }
        metrics.addView(fpsText)
        metrics.addView(calibrationText)
        content.addView(metrics)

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
        content.addView(actions)

        val controlsTitle = TextView(this).apply {
            text = "Ajustes de movimento"
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(0, dp(14), 0, dp(4))
        }
        content.addView(controlsTitle)

        val smoothingLabel = TextView(this).apply {
            text = "Suavização: 1,00×"
            textSize = 14f
            setTextColor(Color.WHITE)
        }
        content.addView(smoothingLabel)
        val smoothingSeek = SeekBar(this).apply {
            max = 275
            progress = 75 // 0.25× to 3.00×; default 1.00×
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val strength = 0.25f + progress / 100f
                    smoothingLabel.text = "Suavização: ${"%.2f".format(strength)}×"
                    renderer.setSmoothingStrength(strength)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        }
        content.addView(smoothingSeek)

        val physicsInfo = TextView(this).apply {
            text = "Física do modelo: o controle ainda não está disponível na ponte nativa Cubism usada pelo app."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, dp(4), 0, dp(8))
        }
        content.addView(physicsInfo)

        val parameterTitle = TextView(this).apply {
            text = "Parâmetros manuais"
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(0, dp(12), 0, dp(4))
        }
        content.addView(parameterTitle)

        addParameter(content, "Ângulo X", -1f, 1f, angleX) { angleX = it }
        addParameter(content, "Ângulo Y", -1f, 1f, angleY) { angleY = it }
        addParameter(content, "Ângulo Z", -1f, 1f, angleZ) { angleZ = it }
        addParameter(content, "Olho esquerdo", 0f, 1f, eyeLeft) { eyeLeft = it }
        addParameter(content, "Olho direito", 0f, 1f, eyeRight) { eyeRight = it }
        addParameter(content, "Forma da boca", -1f, 1f, mouthForm) { mouthForm = it }
        addParameter(content, "Abertura da boca", 0f, 1f, mouthOpen) { mouthOpen = it }
        addParameter(content, "Olhar X", -1f, 1f, gazeX) { gazeX = it }
        addParameter(content, "Olhar Y", -1f, 1f, gazeY) { gazeY = it }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content)
        }
        setContentView(scroll)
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
            onFrame = { blendShapes, headPose -> renderer.onFaceCaptureFrame(blendShapes, headPose) },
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
        if (tracking) stopTracking()
        if (::renderer.isInitialized && !isFinishing && !isChangingConfigurations) renderer.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        tracker?.stop()
        tracker = null
        if (::renderer.isInitialized) renderer.dispose()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
