package org.draken.usagi.core.ui.widgets

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.annotation.ColorInt
import org.draken.usagi.R

@SuppressLint("ClickableViewAccessibility")
class ColorPickerView
	@JvmOverloads
	constructor(
		context: Context,
		attrs: AttributeSet? = null,
	) : View(context, attrs) {
		private val hsv = floatArrayOf(0f, 1f, 1f)
		private val hueHsv = floatArrayOf(0f, 1f, 1f)
		private val squareRect = RectF()
		private val hueRect = RectF()
		private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
		private val thumbStroke = resources.getDimension(R.dimen.selection_stroke_width)
		private val thumbRadius = resources.getDimension(R.dimen.toolbar_button_margin)
		private val hueHeight = resources.getDimension(R.dimen.card_indicator_size_small)
		private val cornerRadius = resources.getDimension(R.dimen.m3_card_corner)
		private var satShader: Shader? = null
		private var valShader: Shader? = null
		private var hueShader: Shader? = null
		private var dragTarget: RectF? = null

		var onColorChangeListener: ((Int) -> Unit)? = null

		@get:ColorInt
		var color: Int
			get() = Color.HSVToColor(hsv)
			set(value) {
				Color.colorToHSV(value, hsv)
				updateSatShader()
				invalidate()
			}

		override fun onSizeChanged(
			w: Int,
			h: Int,
			oldw: Int,
			oldh: Int,
		) {
			hueRect.set(thumbRadius, h - thumbRadius - hueHeight, w - thumbRadius, h - thumbRadius)
			squareRect.set(thumbRadius, thumbRadius, w - thumbRadius, hueRect.top - thumbRadius * 2f)
			valShader =
				LinearGradient(
					0f,
					squareRect.top,
					0f,
					squareRect.bottom,
					Color.TRANSPARENT,
					Color.BLACK,
					Shader.TileMode.CLAMP,
				)
			hueShader =
				LinearGradient(
					hueRect.left,
					0f,
					hueRect.right,
					0f,
					IntArray(7) { Color.HSVToColor(hueHsv.apply { set(0, it * 60f) }) },
					null,
					Shader.TileMode.CLAMP,
				)
			updateSatShader()
		}

		override fun onDraw(canvas: Canvas) {
			paint.shader = satShader
			canvas.drawRoundRect(squareRect, cornerRadius, cornerRadius, paint)
			paint.shader = valShader
			canvas.drawRoundRect(squareRect, cornerRadius, cornerRadius, paint)
			paint.shader = hueShader
			canvas.drawRoundRect(hueRect, cornerRadius, cornerRadius, paint)
			drawThumb(canvas, squareRect.left + hsv[1] * squareRect.width(), squareRect.top + (1f - hsv[2]) * squareRect.height())
			drawThumb(canvas, hueRect.left + hsv[0] / 360f * hueRect.width(), hueRect.centerY())
		}

		override fun onTouchEvent(event: MotionEvent): Boolean {
			when (event.actionMasked) {
				MotionEvent.ACTION_DOWN -> {
					dragTarget =
						when {
							event.y >= hueRect.top - thumbRadius -> hueRect
							event.y <= squareRect.bottom + thumbRadius -> squareRect
							else -> return false
						}
					parent?.requestDisallowInterceptTouchEvent(true)
					onDrag(event)
				}

				MotionEvent.ACTION_MOVE -> {
					onDrag(event)
				}

				MotionEvent.ACTION_UP -> {
					if (dragTarget != null) {
						dragTarget = null
						performClick()
					}
				}

				MotionEvent.ACTION_CANCEL -> {
					dragTarget = null
				}
			}
			return true
		}

		private fun onDrag(event: MotionEvent) {
			val target = dragTarget?.takeUnless { it.isEmpty } ?: return
			val x = ((event.x - target.left) / target.width()).coerceIn(0f, 1f)
			if (target === hueRect) {
				hsv[0] = x * 360f
				updateSatShader()
			} else {
				hsv[1] = x
				hsv[2] = 1f - ((event.y - target.top) / target.height()).coerceIn(0f, 1f)
			}
			invalidate()
			onColorChangeListener?.invoke(color)
		}

		private fun updateSatShader() {
			if (squareRect.isEmpty) return
			val hue = Color.HSVToColor(hueHsv.apply { set(0, hsv[0]) })
			satShader =
				LinearGradient(
					squareRect.left,
					0f,
					squareRect.right,
					0f,
					Color.WHITE,
					hue,
					Shader.TileMode.CLAMP,
				)
		}

		private fun drawThumb(
			canvas: Canvas,
			x: Float,
			y: Float,
		) {
			thumbPaint.color = 0x60000000
			thumbPaint.strokeWidth = thumbStroke * 2f
			canvas.drawCircle(x, y, thumbRadius, thumbPaint)
			thumbPaint.color = Color.WHITE
			thumbPaint.strokeWidth = thumbStroke
			canvas.drawCircle(x, y, thumbRadius, thumbPaint)
		}
	}
