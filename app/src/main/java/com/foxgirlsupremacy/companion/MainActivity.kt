package com.foxgirlsupremacy.companion

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.documentfile.provider.DocumentFile
import java.io.File
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider

private const val MAX_IMPORT_DEPTH = 5

class MainActivity : AppCompatActivity() {

    private lateinit var settings: Settings

    private lateinit var companionSwitch: MaterialSwitch
    private lateinit var reactionsSwitch: MaterialSwitch
    private lateinit var wanderSwitch: MaterialSwitch
    private lateinit var faceTrackingSwitch: MaterialSwitch
    private lateinit var modelGroup: ChipGroup
    private lateinit var menuColorGroup: ChipGroup
    private lateinit var animContainer: LinearLayout
    private lateinit var sizeSlider: Slider
    private lateinit var sizeValue: TextView
    private lateinit var permissionsText: TextView
    private lateinit var grantButton: MaterialButton
    private lateinit var minimumFpsSlider: Slider
    private lateinit var minimumFpsValue: TextView
    private lateinit var recordButton: MaterialButton
    private lateinit var audioStatus: TextView
    private lateinit var audioChoices: RadioGroup
    private var selectedAudioMode = ScreenRecordingService.AUDIO_NONE
    private var recording = false
    private var recordingPending = false
    private var recordingReceiverRegistered = false
    private var studioLaunchReceiver: BroadcastReceiver? = null
    private var studioLaunchPending = false

    private val overlayPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            syncFromPermissions()
        }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {

            requestMissingPermissions()
        }

    private val cameraPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        settings.faceTrackingEnabled = granted
        faceTrackingSwitch.isChecked = granted
        if (!granted) Toast.makeText(this, R.string.camera_permission_denied, Toast.LENGTH_LONG).show()
        if (settings.companionEnabled && permissionsGranted()) OverlayService.start(this)
    }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) importModel(uri)
        }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                recordingPending = true
                recordButton.isEnabled = false
                recordButton.text = "Iniciando…"
                audioStatus.text = "Preparando gravação…"
                try {
                    ScreenRecordingService.start(this, result.resultCode, result.data!!, selectedAudioMode)
                } catch (error: Exception) {
                    recordingPending = false
                    recording = false
                    updateRecordingUi()
                    audioStatus.text = "Não foi possível iniciar a gravação: ${error.message ?: "erro desconhecido"}"
                }
            } else {
                recordingPending = false
                audioStatus.text = "Permissão de captura de tela não concedida."
                updateRecordingUi()
            }
        }

    private val microphonePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) requestScreenCapture()
            else Toast.makeText(this, "Permissão do microfone negada. Escolha sem áudio.", Toast.LENGTH_LONG).show()
        }

    private val recordingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                ScreenRecordingService.ACTION_STARTED -> {
                    recordingPending = false
                    recording = true
                    updateRecordingUi()
                }
                ScreenRecordingService.ACTION_ERROR -> {
                    recordingPending = false
                    recording = false
                    recordingPending = false
                    updateRecordingUi()
                    audioStatus.text = intent.getStringExtra(ScreenRecordingService.EXTRA_ERROR) ?: "Falha na gravação."
                }
                ScreenRecordingService.ACTION_SAVED -> {
                    recording = false
                    recordingPending = false
                    updateRecordingUi()
                    val warning = intent.getStringExtra(ScreenRecordingService.EXTRA_WARNING).orEmpty()
                    audioStatus.text = if (warning.isBlank()) "Vídeo salvo na galeria!" else "Vídeo salvo, mas atenção: $warning"
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        settings = Settings(this)

        setTheme(themeForMenuColor(settings.menuColor))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rootScroll = findViewById<ScrollView>(R.id.root_scroll)
        ViewCompat.setOnApplyWindowInsetsListener(rootScroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, bars.top, v.paddingRight, bars.bottom)
            insets
        }

        companionSwitch = findViewById(R.id.switch_companion)
        reactionsSwitch = findViewById(R.id.switch_reactions)
        wanderSwitch = findViewById(R.id.switch_wander)
        faceTrackingSwitch = findViewById(R.id.switch_face_tracking)
        modelGroup = findViewById(R.id.model_group)
        menuColorGroup = findViewById(R.id.menu_color_group)
        findViewById<MaterialButton>(R.id.button_import).setOnClickListener {
            importLauncher.launch(null)
        }
        findViewById<MaterialButton>(R.id.button_studio).setOnClickListener {
            openStudioAfterOverlayStops()
        }
        animContainer = findViewById(R.id.anim_container)
        sizeSlider = findViewById(R.id.slider_size)
        sizeValue = findViewById(R.id.text_size_value)
        permissionsText = findViewById(R.id.text_permissions)
        grantButton = findViewById(R.id.button_grant)
        minimumFpsSlider = findViewById(R.id.slider_minimum_tracking_fps)
        minimumFpsValue = findViewById(R.id.text_minimum_tracking_fps)
        recordButton = findViewById(R.id.button_record)
        audioStatus = findViewById(R.id.text_record_status)
        audioChoices = findViewById(R.id.radio_audio_source)
        populateAudioChoices()
        findViewById<MaterialButton>(R.id.button_recalibrate).setOnClickListener {
            val requested = OverlayService.recalibrate(this)
            Toast.makeText(
                this,
                if (requested) "Recalibrando posição neutra…" else "Ative o personagem e o rastreamento facial primeiro.",
                Toast.LENGTH_LONG,
            ).show()
        }
        recordButton.setOnClickListener { toggleScreenRecording() }
        val recordingFilter = IntentFilter().apply {
            addAction(ScreenRecordingService.ACTION_STARTED)
            addAction(ScreenRecordingService.ACTION_ERROR)
            addAction(ScreenRecordingService.ACTION_SAVED)
        }
        ContextCompat.registerReceiver(this, recordingReceiver, recordingFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        recordingReceiverRegistered = true

        bindControls()
    }

    private fun openStudioAfterOverlayStops() {
        if (studioLaunchPending) return
        studioLaunchPending = true

        // Register before requesting shutdown so the completion signal cannot
        // be missed. The Studio shares Cubism's native singleton with overlay.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                launchStudioAfterOverlayStops()
            }
        }
        studioLaunchReceiver = receiver
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter(OverlayService.ACTION_STOPPED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        if (OverlayService.isRunning) {
            OverlayService.stop(this)
        } else {
            launchStudioAfterOverlayStops()
        }
    }

    private fun launchStudioAfterOverlayStops() {
        if (!studioLaunchPending) return
        studioLaunchPending = false
        studioLaunchReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        studioLaunchReceiver = null

        if (!isFinishing && !isDestroyed) {
            startActivity(Intent(this, StudioActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        syncFromPermissions()
        recording = ScreenRecordingService.isRecording
        if (!recordingPending) updateRecordingUi()

        if (settings.companionEnabled && permissionsGranted()) {
            OverlayService.start(this)
        }
    }

    private fun bindControls() {

        companionSwitch.isChecked = settings.companionEnabled
        reactionsSwitch.isChecked = settings.reactionsEnabled
        wanderSwitch.isChecked = settings.wanderEnabled
        faceTrackingSwitch.isChecked = settings.faceTrackingEnabled
        minimumFpsSlider.value = settings.minimumTrackingFps.toFloat()
        updateMinimumFpsLabel(settings.minimumTrackingFps)
        sizeSlider.value = settings.scale.coerceIn(0.5f, 5.0f)
        updateSizeLabel(settings.scale)
        populateModels()
        populateMenuColors()
        populateAnimations()

        companionSwitch.setOnCheckedChangeListener { _, checked ->
            settings.companionEnabled = checked
            if (checked) {
                if (permissionsGranted()) OverlayService.start(this) else requestMissingPermissions()
            } else {
                OverlayService.stop(this)
            }
        }

        reactionsSwitch.setOnCheckedChangeListener { _, checked ->
            settings.reactionsEnabled = checked
        }

        wanderSwitch.setOnCheckedChangeListener { _, checked ->
            settings.wanderEnabled = checked
        }

        faceTrackingSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            } else {
                settings.faceTrackingEnabled = checked
                if (settings.companionEnabled && permissionsGranted()) OverlayService.start(this)
            }
        }

        modelGroup.setOnCheckedStateChangeListener { group, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val modelId = group.findViewById<Chip>(checkedId)?.tag as? String ?: return@setOnCheckedStateChangeListener
            if (modelId != settings.modelId) {
                settings.modelId = modelId

                populateAnimations()
            }
        }

        sizeSlider.addOnChangeListener { _, value, _ ->
            settings.scale = value
            updateSizeLabel(value)
        }

        minimumFpsSlider.addOnChangeListener { _, value, _ ->
            settings.minimumTrackingFps = value.toInt()
            updateMinimumFpsLabel(value.toInt())
        }

        grantButton.setOnClickListener { requestMissingPermissions() }
    }

    override fun onDestroy() {
        if (recordingReceiverRegistered) {
            runCatching { unregisterReceiver(recordingReceiver) }
            recordingReceiverRegistered = false
        }
        studioLaunchReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        studioLaunchReceiver = null
        super.onDestroy()
    }

    private fun themeForMenuColor(color: String): Int = when (color.uppercase()) {
        "#F44336" -> R.style.Theme_VTuber_Red
        "#FDD835" -> R.style.Theme_VTuber_Yellow
        "#4CAF50" -> R.style.Theme_VTuber_Green
        "#2196F3" -> R.style.Theme_VTuber_Blue
        "#00BCD4" -> R.style.Theme_VTuber_Cyan
        "#E91E63" -> R.style.Theme_VTuber_Pink
        "#9C27B0" -> R.style.Theme_VTuber_Purple
        else -> R.style.Theme_VTuber
    }

    private fun updateSizeLabel(scale: Float) {
        sizeValue.text = "${(scale * 100).toInt()} %"
    }

    private fun updateMinimumFpsLabel(value: Int) {
        minimumFpsValue.text = if (value == 0) "Desativado" else "$value FPS"
    }

    private fun populateAudioChoices() {
        val choices = listOf(
            "Sem áudio" to ScreenRecordingService.AUDIO_NONE,
            "Microfone" to ScreenRecordingService.AUDIO_MIC,
            "Áudio interno do celular" to ScreenRecordingService.AUDIO_INTERNAL,
            "Áudio interno + microfone" to ScreenRecordingService.AUDIO_BOTH,
        )
        audioChoices.removeAllViews()
        choices.forEach { (label, mode) ->
            audioChoices.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                tag = mode
                isChecked = mode == selectedAudioMode
            })
        }
        audioChoices.setOnCheckedChangeListener { group, checkedId ->
            val selected = group.findViewById<RadioButton>(checkedId) ?: return@setOnCheckedChangeListener
            val mode = selected.tag as? String ?: return@setOnCheckedChangeListener
            if ((mode == ScreenRecordingService.AUDIO_INTERNAL || mode == ScreenRecordingService.AUDIO_BOTH) &&
                Build.VERSION.SDK_INT < 29
            ) {
                Toast.makeText(this, "Áudio interno requer Android 10 ou superior.", Toast.LENGTH_LONG).show()
                (0 until group.childCount)
                    .map { group.getChildAt(it) as RadioButton }
                    .firstOrNull { it.tag == selectedAudioMode }
                    ?.let { group.check(it.id) }
            } else {
                selectedAudioMode = mode
            }
        }
    }

    private fun toggleScreenRecording() {
        if (recording) {
            ScreenRecordingService.stop(this)
            recordButton.isEnabled = false
            recordButton.text = "Finalizando…"
            audioStatus.text = "Salvando vídeo…"
            return
        }
        if (selectedAudioMode != ScreenRecordingService.AUDIO_NONE &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            requestScreenCapture()
        }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun updateRecordingUi() {
        if (!::recordButton.isInitialized || !::audioStatus.isInitialized) return
        recordButton.isEnabled = !recordingPending
        recordButton.text = when {
            recordingPending -> "Iniciando…"
            recording -> "Parar gravação"
            else -> "Iniciar gravação MP4"
        }
        if (recording) audioStatus.text = "Gravação em andamento…"
    }

    private fun importModel(treeUri: Uri) {
        val tree = DocumentFile.fromTreeUri(this, treeUri) ?: return
        val id = (tree.name ?: "model")
            .lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .ifEmpty { "model" }

        val importBtn = findViewById<MaterialButton>(R.id.button_import)
        importBtn.isEnabled = false
        importBtn.setText(R.string.import_progress)
        Thread {
            val root = Live2DModels.importRoot(this)
            val dest = File(root, id)
            val staging = File(root, ".${id}_importing")
            try {
                root.mkdirs()
                staging.deleteRecursively()
                copyTree(tree, staging)

                val stagedModel = findFirstModelDir(staging, MAX_IMPORT_DEPTH)
                    ?: throw IllegalArgumentException("A pasta selecionada não contém um arquivo .model3.json.")
                val relativeModelPath = stagedModel.relativeTo(staging)
                if (dest.exists() && !dest.deleteRecursively()) {
                    throw IllegalStateException("Não foi possível substituir a importação anterior.")
                }
                if (!staging.renameTo(dest)) {
                    throw IllegalStateException("Não foi possível finalizar a cópia do modelo.")
                }
                val importedModel = File(dest, relativeModelPath.path)
                runOnUiThread {
                    importBtn.isEnabled = true
                    importBtn.setText(R.string.import_model)
                    applyImportedModel(importedModel.name)
                    Toast.makeText(this, getString(R.string.import_done, importedModel.name), Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                staging.deleteRecursively()
                runOnUiThread {
                    importBtn.isEnabled = true
                    importBtn.setText(R.string.import_model)
                    Toast.makeText(this, e.message ?: getString(R.string.import_failed), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    /**
     * Stop the floating renderer completely before changing the selected model.
     * Cubism uses process-wide native singletons; rebuilding the overlay while an
     * import is being selected can otherwise initialize two renderers at once.
     */
    private fun applyImportedModel(modelId: String) {
        val restartOverlay = OverlayService.isRunning
        val applySelection = {
            settings.modelId = modelId
            populateModels()
            populateAnimations()
            if (restartOverlay && settings.companionEnabled && permissionsGranted()) {
                OverlayService.start(this)
            }
        }

        if (!restartOverlay) {
            applySelection()
            return
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                runCatching { unregisterReceiver(this) }
                applySelection()
            }
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter(OverlayService.ACTION_STOPPED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        OverlayService.stop(this)
    }

    private fun findFirstModelDir(dir: File, depth: Int): File? {
        val children = dir.listFiles() ?: return null
        if (children.any { it.name.endsWith(".model3.json") }) return dir
        if (depth <= 0) return null
        for (child in children.filter { it.isDirectory }) {
            findFirstModelDir(child, depth - 1)?.let { return it }
        }
        return null
    }

    private fun copyTree(dir: DocumentFile, dest: File) {
        dest.mkdirs()
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            val target = File(dest, name)
            if (child.isDirectory) {
                copyTree(child, target)
            } else {
                contentResolver.openInputStream(child.uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private fun populateMenuColors() {
        val palette = listOf(
            "Vermelho" to "#F44336", "Laranja" to "#FF9800", "Amarelo" to "#FDD835",
            "Verde" to "#4CAF50", "Azul" to "#2196F3", "Ciano" to "#00BCD4",
            "Rosa" to "#E91E63", "Roxo" to "#9C27B0",
        )
        menuColorGroup.removeAllViews()
        for ((name, hex) in palette) {
            val chip = Chip(this).apply {
                text = name
                isCheckable = true
                chipBackgroundColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor(hex))
                setTextColor(if (name == "Amarelo") android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                isChecked = settings.menuColor.equals(hex, ignoreCase = true)
                setOnClickListener { if (!settings.menuColor.equals(hex, true)) { settings.menuColor = hex; recreate() } }
            }
            menuColorGroup.addView(chip)
        }
    }

    private fun populateAnimations() {
        animContainer.removeAllViews()
        val entry = Live2DModels.resolve(this, settings.modelId) ?: return
        val inv = Live2DModels.inventory(this, entry)
        val mapping = settings.animMapping()

        if (inv.expressions.isEmpty() && inv.motions.isEmpty()) {
            animContainer.addView(animSub(getString(R.string.anim_empty)))
            return
        }
        if (inv.expressions.isNotEmpty()) {
            animContainer.addView(animSection(getString(R.string.anim_expressions)))
            for (name in inv.expressions) {
                addAnimRow(AnimMapping.expressionKey(name), name, mapping) {
                    OverlayService.playExpression(this, name)
                }
            }
        }
        for ((group, list) in inv.motions.groupBy { it.group }) {
            animContainer.addView(
                animSection(if (group.isEmpty()) getString(R.string.anim_motions) else group),
            )
            for (m in list) {
                addAnimRow(AnimMapping.motionKey(m.group, m.index), m.label, mapping) {
                    OverlayService.playMotion(this, m.group, m.index)
                }
            }
        }
    }

    private fun addAnimRow(
        animKey: String,
        label: String,
        mapping: AnimMapping,
        preview: () -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val previewBtn = MaterialButton(
            this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle,
        ).apply {
            text = label
            gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { preview() }
        }
        val weightBtn = MaterialButton(
            this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle,
        ).apply {
            text = "×${mapping.weightOf(animKey)}"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(6) }
            setOnClickListener {
                val next = mapping.weightOf(animKey) % AnimMapping.MAX_WEIGHT + 1
                mapping.setWeight(animKey, next)
                text = "×$next"
            }
        }
        topRow.addView(previewBtn)
        topRow.addView(weightBtn)
        row.addView(topRow)

        val chips = ChipGroup(this).apply { isSingleLine = false }
        for ((actionId, actionLabel) in AnimMapping.ACTIONS) {
            val chip = Chip(this).apply {
                text = actionLabel
                isCheckable = true
                isChecked = actionId in mapping.actionsOf(animKey)
                setOnClickListener { mapping.toggle(animKey, actionId) }
            }
            chips.addView(chip)
        }
        row.addView(chips)

        animContainer.addView(row)
    }

    private fun animSub(text: String) = TextView(this).apply {
        setText(text); textSize = 13f; alpha = 0.7f
    }

    private fun animSection(text: String) = TextView(this).apply {
        setText(text); textSize = 14f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        val tv = android.util.TypedValue()
        theme.resolveAttribute(com.google.android.material.R.attr.colorPrimary, tv, true)
        setTextColor(tv.data)
        setPadding(0, dp(14), 0, 0)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun populateModels() {
        modelGroup.removeAllViews()
        for (model in Live2DModels.list(this)) {
            val chip = Chip(this).apply {
                id = android.view.View.generateViewId()
                text = model.id.replaceFirstChar { it.uppercase() }
                isCheckable = true
                tag = model.id
                isChecked = (model.id == settings.modelId)
            }
            modelGroup.addView(chip)
        }
    }

    private fun requestMissingPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        if (!AndroidSettings.canDrawOverlays(this)) {
            overlayPermissionLauncher.launch(
                Intent(
                    AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName"),
                ),
            )
            return
        }

        if (settings.companionEnabled) OverlayService.start(this)
        syncFromPermissions()
    }

    private fun overlayGranted() = AndroidSettings.canDrawOverlays(this)

    private fun notifGranted() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun permissionsGranted() = overlayGranted() && notifGranted()

    private fun syncFromPermissions() {
        val overlayOk = overlayGranted()
        val notifOk = notifGranted()

        fun line(label: String, ok: Boolean) =
            "${if (ok) "✓" else "✗"} $label — " +
                getString(if (ok) R.string.perm_granted else R.string.perm_missing)

        permissionsText.text = buildString {
            appendLine(line(getString(R.string.perm_overlay), overlayOk))
            append(line(getString(R.string.perm_notif), notifOk))
        }

        grantButton.visibility = if (overlayOk && notifOk) android.view.View.GONE
        else android.view.View.VISIBLE
    }
}
