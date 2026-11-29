package com.foxgirlsupremacy.companion

import android.content.Context
import android.content.SharedPreferences

class Settings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var companionEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var scale: Float
        get() = prefs.getFloat(KEY_SCALE, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_SCALE, value).apply()

    var reactionsEnabled: Boolean
        get() = prefs.getBoolean(KEY_REACTIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_REACTIONS, value).apply()

    var animationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANIMATIONS, true)
        set(value) = prefs.edit().putBoolean(KEY_ANIMATIONS, value).apply()

    var studioRenderFps: Int
        get() = prefs.getInt(KEY_STUDIO_RENDER_FPS, 60).coerceIn(30, 60)
        set(value) = prefs.edit().putInt(KEY_STUDIO_RENDER_FPS, value.coerceIn(30, 60)).apply()

    var trackingSmoothing: Float
        get() = prefs.getFloat(KEY_TRACKING_SMOOTHING, 0.5f).coerceIn(0f, 1f)
        set(value) = prefs.edit().putFloat(KEY_TRACKING_SMOOTHING, value.coerceIn(0f, 1f)).apply()

    var minimumTrackingFps: Int
        get() = prefs.getInt(KEY_MINIMUM_TRACKING_FPS, 2).coerceIn(0, 10)
        set(value) = prefs.edit().putInt(KEY_MINIMUM_TRACKING_FPS, value.coerceIn(0, 10)).apply()

    var ghostTouchMode: Boolean
        get() = prefs.getBoolean(KEY_GHOST_TOUCH, false)
        set(value) = prefs.edit().putBoolean(KEY_GHOST_TOUCH, value).apply()

    var overlayOpacity: Float
        get() = prefs.getFloat(KEY_OVERLAY_OPACITY, 1.0f).coerceIn(0.1f, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_OVERLAY_OPACITY, value.coerceIn(0.1f, 1.0f)).apply()

    var faceTrackingEnabled: Boolean
        get() = prefs.getBoolean(KEY_FACE_TRACKING, false)
        set(value) = prefs.edit().putBoolean(KEY_FACE_TRACKING, value).apply()

    var wanderEnabled: Boolean
        get() = prefs.getBoolean(KEY_WANDER, true)
        set(value) = prefs.edit().putBoolean(KEY_WANDER, value).apply()

    var menuColor: String
        get() {
            val stored = prefs.getString(KEY_MENU_COLOR, "#9C27B0") ?: "#9C27B0"
            return if (stored.equals("#FF7043", ignoreCase = true)) "#FF9800" else stored
        }
        set(value) = prefs.edit().putString(KEY_MENU_COLOR, value).apply()

    var modelId: String
        get() {
            val stored = prefs.getString(KEY_MODEL, "") ?: ""
            return if (stored.equals("hiyori", ignoreCase = true)) "" else stored
        }
        set(value) = prefs.edit().putString(KEY_MODEL, value).apply()

    var posX: Int
        get() = prefs.getInt(KEY_POS_X, -1)
        set(value) = prefs.edit().putInt(KEY_POS_X, value).apply()

    var posY: Int
        get() = prefs.getInt(KEY_POS_Y, -1)
        set(value) = prefs.edit().putInt(KEY_POS_Y, value).apply()

    fun saveOrientationPosition(landscape: Boolean, x: Float, y: Float) {
        val keyX = if (landscape) KEY_LANDSCAPE_X else KEY_PORTRAIT_X
        val keyY = if (landscape) KEY_LANDSCAPE_Y else KEY_PORTRAIT_Y
        prefs.edit().putFloat(keyX, x.coerceIn(0f, 1f))
            .putFloat(keyY, y.coerceIn(0f, 1f)).apply()
    }

    fun orientationPosition(landscape: Boolean): Pair<Float, Float>? {
        val keyX = if (landscape) KEY_LANDSCAPE_X else KEY_PORTRAIT_X
        val keyY = if (landscape) KEY_LANDSCAPE_Y else KEY_PORTRAIT_Y
        if (!prefs.contains(keyX) || !prefs.contains(keyY)) return null
        return prefs.getFloat(keyX, 0.5f) to prefs.getFloat(keyY, 0.75f)
    }

    fun savePosition(x: Int, y: Int) {
        prefs.edit().putInt(KEY_POS_X, x).putInt(KEY_POS_Y, y).apply()
    }

    fun animMapping(): AnimMapping = AnimMapping(prefs, modelId)

    /** Apply the Studio's shared render/tracking configuration to any renderer. */
    fun applyStudioConfiguration(renderer: VirtualFaceCaptureRenderer) {
        renderer.setTargetRenderFps(studioRenderFps)
        renderer.setTrackingSmoothing(trackingSmoothing)
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS = "fgs_settings"
        const val KEY_ENABLED = "companion_enabled"
        const val KEY_SCALE = "scale"
        const val KEY_REACTIONS = "reactions_enabled"
        const val KEY_ANIMATIONS = "animations_enabled"
        const val KEY_WANDER = "wander_enabled"
        const val KEY_FACE_TRACKING = "face_tracking_enabled"
        const val KEY_GHOST_TOUCH = "ghost_touch_mode"
        const val KEY_OVERLAY_OPACITY = "overlay_opacity"
        private const val KEY_PORTRAIT_X = "portrait_pos_x_norm"
        private const val KEY_PORTRAIT_Y = "portrait_pos_y_norm"
        private const val KEY_LANDSCAPE_X = "landscape_pos_x_norm"
        private const val KEY_LANDSCAPE_Y = "landscape_pos_y_norm"
        const val KEY_STUDIO_RENDER_FPS = "studio_render_fps"
        const val KEY_TRACKING_SMOOTHING = "tracking_smoothing"
        const val KEY_MINIMUM_TRACKING_FPS = "minimum_tracking_fps"
        const val KEY_MODEL = "model_id"
        const val KEY_MENU_COLOR = "menu_color"
        const val KEY_POS_X = "pos_x"
        const val KEY_POS_Y = "pos_y"
    }
}
