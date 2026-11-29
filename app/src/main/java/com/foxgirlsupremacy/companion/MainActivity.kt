package com.foxgirlsupremacy.companion

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.media.projection.MediaProjectionManager
import android.provider.Settings as AndroidSettings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.RadioButton
import android.widget.RadioGroup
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
    private lateinit var ghostTouchSwitch: MaterialSwitch
    private lateinit var positionXSlider: Slider
    private lateinit var positionYSlider: Slider
    private lateinit var positionXValue: TextView
    private lateinit var positionYValue: TextView
    private lateinit var modelGroup: ChipGroup
    private lateinit var menuColorGroup: ChipGroup
    private lateinit var animContainer: LinearLayout
    private lateinit var sizeSlider: Slider
    private lateinit var sizeValue: TextView
    private lateinit var minimumFpsSlider: Slider
    private lateinit var minimumFpsValue: TextView
    private lateinit var permissionsText: TextView
    private lateinit var grantButton: MaterialButton
    private var studioLaunchReceiver: BroadcastReceiver? = null
    private var studioLaunchPending = false
    private var selectedAudioMode = ScreenRecordingService.AUDIO_NONE
    private var recording = false
    private lateinit var recordButton: MaterialButton
    private lateinit var audioStatus: TextView
    private lateinit var audioChoices: RadioGroup
    private var recordingReceiverRegistered = false
    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            ScreenRecordingService.start(this, result.resultCode, result.data!!, selectedAudioMode)
            recording = true
            recordButton.text = getString(R.string.stop_recording)
            audioStatus.text = getString(R.string.recording_in_progress)
        } else audioStatus.text = getString(R.string.capture_permission_denied)
    }
    private val microphonePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) requestScreenCapture()
        else Toast.makeText(this, R.string.microphone_permission_denied, Toast.LENGTH_LONG).show()
    }
    private val recordingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                ScreenRecordingService.ACTION_ERROR -> {
                    recording = false
                    updateRecordingUi()
                    audioStatus.text = intent.getStringExtra(ScreenRecordingService.EXTRA_ERROR) ?: getString(R.string.recording_failed)
                }
                ScreenRecordingService.ACTION_SAVED -> {
                    recording = false
                    updateRecordingUi()
                    val warning = intent.getStringExtra(ScreenRecordingService.EXTRA_WARNING).orEmpty()
                    audioStatus.text = if (warning.isBlank()) getString(R.string.video_saved) else getString(R.string.video_saved_warning, warning)
                }
            }
        }
    }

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
        ghostTouchSwitch = findViewById(R.id.switch_ghost_touch)
        positionXSlider = findViewById(R.id.slider_position_x)
        positionYSlider = findViewById(R.id.slider_position_y)
        positionXValue = findViewById(R.id.text_position_x)
        positionYValue = findViewById(R.id.text_position_y)
        modelGroup = findViewById(R.id.model_group)
        menuColorGroup = findViewById(R.id.menu_color_group)
        findViewById<MaterialButton>(R.id.button_import).setOnClickListener {
            importLauncher.launch(null)
        }
        findViewById<MaterialButton>(R.id.button_studio).setOnClickListener {
            openStudioAfterOverlayStops()
        }
        findViewById<MaterialButton>(R.id.button_recalibrate).setOnClickListener {
            val requested = OverlayService.recalibrate(this)
            Toast.makeText(
                this,
                if (requested) "Recalibrando posição neutra…" else "Ative o personagem e o rastreamento facial primeiro.",
                Toast.LENGTH_LONG,
            ).show()
        }
        animContainer = findViewById(R.id.anim_container)
        sizeSlider = findViewById(R.id.slider_size)
        sizeValue = findViewById(R.id.text_size_value)
        minimumFpsSlider = findViewById(R.id.slider_minimum_tracking_fps)
        minimumFpsValue = findViewById(R.id.text_minimum_tracking_fps)
        permissionsText = findViewById(R.id.text_permissions)
        grantButton = findViewById(R.id.button_grant)
        recordButton = findViewById(R.id.button_record)
        audioStatus = findViewById(R.id.text_recording_status)
        audioChoices = findViewById(R.id.audio_choices)
        bindAudioChoices()
        recordButton.setOnClickListener { toggleScreenRecording() }
        val filter = IntentFilter().apply {
            addAction(ScreenRecordingService.ACTION_ERROR)
            addAction(ScreenRecordingService.ACTION_SAVED)
        }
        ContextCompat.registerReceiver(this, recordingReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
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
        updateRecordingUi()
        if (::positionXSlider.isInitialized) {
            positionXSlider.value = currentPositionPercent(true)
            positionYSlider.value = currentPositionPercent(false)
            updatePositionLabels()
        }

        if (settings.companionEnabled && permissionsGranted()) {
            OverlayService.start(this)
        }
    }

    private fun bindControls() {

        companionSwitch.isChecked = settings.companionEnabled
        reactionsSwitch.isChecked = settings.reactionsEnabled
        wanderSwitch.isChecked = settings.wanderEnabled
        faceTrackingSwitch.isChecked = settings.faceTrackingEnabled
        ghostTouchSwitch.isChecked = settings.ghostTouchEnabled
        positionXSlider.value = currentPositionPercent(true)
        positionYSlider.value = currentPositionPercent(false)
        updatePositionLabels()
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

        ghostTouchSwitch.setOnCheckedChangeListener { _, checked ->
            settings.ghostTouchEnabled = checked
        }

        positionXSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) moveOverlayToPercent(value, currentPositionPercent(false))
        }
        positionYSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) moveOverlayToPercent(currentPositionPercent(true), value)
        }
        findViewById<MaterialButton>(R.id.button_position_reset).setOnClickListener {
            moveOverlayToPercent(50f, 85f)
            positionXSlider.value = 50f
            positionYSlider.value = 85f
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

    private fun bindAudioChoices() {
        val choices = listOf(
            getString(R.string.audio_none) to ScreenRecordingService.AUDIO_NONE,
            getString(R.string.audio_microphone) to ScreenRecordingService.AUDIO_MIC,
            getString(R.string.audio_internal) to ScreenRecordingService.AUDIO_INTERNAL,
            getString(R.string.audio_both) to ScreenRecordingService.AUDIO_BOTH
        )
        audioChoices.removeAllViews()
        for ((label, mode) in choices) {
            val radio = RadioButton(this).apply {
                id = android.view.View.generateViewId()
                text = label
                tag = mode
                setOnClickListener {
                    if ((mode == ScreenRecordingService.AUDIO_INTERNAL || mode == ScreenRecordingService.AUDIO_BOTH) && Build.VERSION.SDK_INT < 29) {
                        Toast.makeText(this@MainActivity, R.string.internal_audio_android_version, Toast.LENGTH_LONG).show()
                        val previous = (0 until audioChoices.childCount).map { audioChoices.getChildAt(it) as RadioButton }.firstOrNull { it.tag == selectedAudioMode }
                        previous?.let { audioChoices.check(it.id) }
                    } else selectedAudioMode = mode
                }
            }
            audioChoices.addView(radio)
            if (mode == selectedAudioMode) audioChoices.check(radio.id)
        }
    }
    private fun toggleScreenRecording() {
        if (recording) {
            ScreenRecordingService.stop(this)
            recording = false
            recordButton.isEnabled = false
            recordButton.text = getString(R.string.finishing_recording)
            audioStatus.text = getString(R.string.saving_video)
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
        "#FF9800" -> R.style.Theme_VTuber_Orange
        "#FDD835" -> R.style.Theme_VTuber_Yellow
        "#4CAF50" -> R.style.Theme_VTuber_Green
        "#2196F3" -> R.style.Theme_VTuber_Blue
        "#00BCD4" -> R.style.Theme_VTuber_Cyan
        "#E91E63" -> R.style.Theme_VTuber_Pink
        "#9C27B0" -> R.style.Theme_VTuber_Purple
        else -> R.style.Theme_VTuber
    }

    private fun overlayScreenSize(): android.graphics.Point {
        val point = android.graphics.Point()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as android.view.WindowManager)
            .defaultDisplay.getRealSize(point)
        return point
    }

    private fun maxOverlayPosition(): android.graphics.Point {
        val screen = overlayScreenSize()
        val density = resources.displayMetrics.density
        val width = (96f * density * settings.scale).toInt()
        val height = (width * 1.6f).toInt()
        return android.graphics.Point(
            (screen.x - width).coerceAtLeast(0),
            (screen.y - height).coerceAtLeast(0),
        )
    }

    private fun currentPositionPercent(horizontal: Boolean): Float {
        val max = maxOverlayPosition()
        val limit = if (horizontal) max.x else max.y
        val saved = if (horizontal) settings.posX else settings.posY
        if (saved < 0 || limit <= 0) return if (horizontal) 50f else 85f
        return (saved * 100f / limit).coerceIn(0f, 100f)
    }

    private fun moveOverlayToPercent(xPercent: Float, yPercent: Float) {
        val max = maxOverlayPosition()
        val x = (max.x * xPercent.coerceIn(0f, 100f) / 100f).toInt()
        val y = (max.y * yPercent.coerceIn(0f, 100f) / 100f).toInt()
        OverlayService.moveOverlay(this, x, y)
        updatePositionLabels(xPercent, yPercent)
    }

    private fun updatePositionLabels(
        xPercent: Float = positionXSlider.value,
        yPercent: Float = positionYSlider.value,
    ) {
        positionXValue.text = "${xPercent.toInt()}%"
        positionYValue.text = "${yPercent.toInt()}%"
    }

    private fun updateSizeLabel(scale: Float) {
        sizeValue.text = "${(scale * 100).toInt()} %"
    }

    private fun updateMinimumFpsLabel(value: Int) {
        minimumFpsValue.text = if (value == 0) "Desativado" else "$value FPS"
    }

    private fun updateRecordingUi() {
        if (!::recordButton.isInitialized || !::audioStatus.isInitialized) return
        when {
            ScreenRecordingService.isStopping -> {
                recordButton.isEnabled = false
                recordButton.text = getString(R.string.finishing_recording)
                audioStatus.text = getString(R.string.saving_video)
            }
            recording -> {
                recordButton.isEnabled = true
                recordButton.text = getString(R.string.stop_recording)
                audioStatus.text = getString(R.string.recording_in_progress)
            }
            else -> {
                recordButton.isEnabled = true
                recordButton.text = getString(R.string.start_recording)
            }
        }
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
            val dest = File(Live2DModels.importRoot(this), id)
            try {
                if (dest.exists()) dest.deleteRecursively()
                copyTree(tree, dest)

                val model = findFirstModelDir(dest, MAX_IMPORT_DEPTH)
                runOnUiThread {
                    importBtn.isEnabled = true
                    importBtn.setText(R.string.import_model)
                    if (model != null) {
                        settings.modelId = model.name
                        populateModels()
                        populateAnimations()
                        Toast.makeText(this, getString(R.string.import_done, model.name), Toast.LENGTH_LONG).show()
                    } else {
                        dest.deleteRecursively()
                        Toast.makeText(this, R.string.import_invalid, Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                dest.deleteRecursively()
                runOnUiThread {
                    importBtn.isEnabled = true
                    importBtn.setText(R.string.import_model)
                    Toast.makeText(this, R.string.import_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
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
        val models = Live2DModels.list(this)
        if (models.isNotEmpty() && models.none { it.id == settings.modelId }) {
            settings.modelId = models.first().id
        }
        for (model in models) {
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
