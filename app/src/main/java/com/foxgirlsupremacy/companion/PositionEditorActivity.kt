package com.foxgirlsupremacy.companion

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

/**
 * Lets the user choose independent normalized overlay positions for portrait
 * and landscape displays. The preview is schematic; the real Live2D model
 * keeps its normal renderer and dimensions in the overlay service.
 */
class PositionEditorActivity : AppCompatActivity() {
    private lateinit var settings: Settings
    private lateinit var portraitPreview: FrameLayout
    private lateinit var landscapePreview: FrameLayout
    private lateinit var portraitModel: TextView
    private lateinit var landscapeModel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        fun text(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(Color.rgb(20, 19, 27))
        }
        root.addView(text("Editar posição do modelo", 22f).apply {
            setTextColor(Color.rgb(220, 190, 255))
            setPadding(0, 0, 0, dp(8))
        })
        root.addView(text("Arraste o marcador para escolher onde o VTuber ficará em cada orientação. As posições são salvas separadamente.", 14f).apply {
            alpha = 0.85f
        })

        root.addView(text("Retrato", 17f).apply {
            setTextColor(Color.rgb(220, 190, 255))
            setPadding(0, dp(18), 0, dp(8))
        })
        portraitPreview = previewFrame(dp(190), dp(310))
        portraitModel = modelMarker()
        portraitPreview.addView(portraitModel)
        root.addView(portraitPreview, LinearLayout.LayoutParams(dp(190), dp(310)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        root.addView(text("Paisagem", 17f).apply {
            setTextColor(Color.rgb(220, 190, 255))
            setPadding(0, dp(18), 0, dp(8))
        })
        landscapePreview = previewFrame(dp(310), dp(175))
        landscapeModel = modelMarker()
        landscapePreview.addView(landscapeModel)
        root.addView(landscapePreview, LinearLayout.LayoutParams(dp(310), dp(175)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        root.addView(text("Dica: o marcador representa a área ocupada pelo modelo. A posição real é aplicada ao overlay quando a tela gira ou o serviço é iniciado.", 12f).apply {
            alpha = 0.7f
            setPadding(0, dp(12), 0, dp(8))
        })

        val save = MaterialButton(this).apply {
            text = "Salvar posições"
            setOnClickListener {
                savePreview(false, portraitPreview, portraitModel)
                savePreview(true, landscapePreview, landscapeModel)
                Toast.makeText(this@PositionEditorActivity, "Posições salvas!", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        root.addView(save, LinearLayout.LayoutParams(-1, dp(52)).apply {
            topMargin = dp(14)
        })

        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)

        portraitPreview.post { restorePreview(false, portraitPreview, portraitModel) }
        landscapePreview.post { restorePreview(true, landscapePreview, landscapeModel) }
    }

    private fun previewFrame(width: Int, height: Int): FrameLayout =
        FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.rgb(42, 40, 52))
                setStroke((2 * resources.displayMetrics.density).toInt(), Color.rgb(145, 105, 190))
                cornerRadius = 22 * resources.displayMetrics.density
            }
            clipToPadding = true
        }

    private fun modelMarker(): TextView = TextView(this).apply {
        text = "✦ VTuber"
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(Color.rgb(112, 73, 153))
            cornerRadius = 14 * resources.displayMetrics.density
            setStroke((1.5f * resources.displayMetrics.density).toInt(), Color.rgb(220, 190, 255))
        }
        elevation = 8 * resources.displayMetrics.density
        val w = (82 * resources.displayMetrics.density).toInt()
        val h = (48 * resources.displayMetrics.density).toInt()
        layoutParams = FrameLayout.LayoutParams(w, h)
        setOnTouchListener { view, event ->
            val parent = view.parent as? FrameLayout ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val location = IntArray(2)
                    parent.getLocationOnScreen(location)
                    view.tag = floatArrayOf(
                        event.rawX - location[0] - view.x,
                        event.rawY - location[1] - view.y,
                    )
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val offset = view.tag as? FloatArray ?: return@setOnTouchListener false
                    val location = IntArray(2)
                    parent.getLocationOnScreen(location)
                    view.x = (event.rawX - location[0] - offset[0]).coerceIn(0f, (parent.width - view.width).coerceAtLeast(0).toFloat())
                    view.y = (event.rawY - location[1] - offset[1]).coerceIn(0f, (parent.height - view.height).coerceAtLeast(0).toFloat())
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun restorePreview(landscape: Boolean, frame: FrameLayout, marker: TextView) {
        val position = settings.orientationPosition(landscape) ?: (0.68f to 0.72f)
        marker.post {
            marker.x = position.first * (frame.width - marker.width).coerceAtLeast(0)
            marker.y = position.second * (frame.height - marker.height).coerceAtLeast(0)
        }
    }

    private fun savePreview(landscape: Boolean, frame: FrameLayout, marker: TextView) {
        val maxX = (frame.width - marker.width).coerceAtLeast(1)
        val maxY = (frame.height - marker.height).coerceAtLeast(1)
        settings.saveOrientationPosition(landscape, marker.x / maxX, marker.y / maxY)
    }
}
