package org.draken.usagi.reader.ui.pager

import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import androidx.core.graphics.withSave
import androidx.recyclerview.widget.RecyclerView
import org.draken.usagi.core.util.ext.animatorDurationScale
import org.draken.usagi.core.util.ext.isAnimationsEnabled
import org.draken.usagi.core.util.ext.isLowRamDevice
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

abstract class BasePageScrollListener(
	protected val rv: RecyclerView,
) : RecyclerView.ItemDecoration(),
	RecyclerView.OnItemTouchListener,
	Runnable {
	private val density = rv.resources.displayMetrics.density
	private val slop = ViewConfiguration.get(rv.context).scaledTouchSlop * 0.8f
	private val isLowRam = rv.context.isLowRamDevice()
	private val underShade = shade(0x70000000, 0x24000000, 0)
	private val frontShade = shade(0x38000000, 0x26FFFFFF, 0)
	private val flapShade = shade(0x52000000, 0x42FFFFFF, 0x14000000, 0)

	protected val sheet = RectF()
	protected var baseLeft: View? = null
	protected var under: View? = null
	protected var front: View? = null
	protected var back: View? = null
	protected open val isVertical: Boolean = false
	protected open val isDoublePage: Boolean = false

	private var active = false
	private var dir = 0
	private var diag = 0f
	private var turnP = 0f
	private var lateral = 0f
	private var mx = 0f
	private var my = 0f
	private var deg = 0f
	private var bulge = 0f
	private var shadeAlpha = 0f
	private var refX = 0f
	private var refY = 0f
	private var pointerId = -1
	private var swallow = false
	private var disallowIntercept = false
	private var velocity: VelocityTracker? = null
	private var animStart = 0L
	private var animDuration = 0L
	private var animFromP = -1f
	private var animFromSide = 0f
	private var animCommit = false

	init {
		rv.addItemDecoration(this)
		rv.addOnItemTouchListener(this)
	}

	fun detach() {
		rv.removeOnItemTouchListener(this)
		rv.removeItemDecoration(this)
		reset()
	}

	fun reset() {
		val wasActive = active
		animStart = 0L
		animDuration = 0L
		velocity?.recycle()
		velocity = null
		swallow = false
		active = false
		rv.removeCallbacks(this)
		baseLeft = null
		under = null
		front = null
		back = null
		if (wasActive) rv.invalidate()
	}

	fun turn(direction: Int): Boolean {
		if (rv.width <= 0 || rv.height <= 0 || !rv.context.isAnimationsEnabled) return false
		if (active) return true
		val ready = prepare(direction) ?: return false
		if (!ready || length() <= 0f) {
			reset()
			return true
		}
		begin(direction)
		animFromP = -1f
		animCommit = true
		startAnim(420L)
		return true
	}

	override fun onDrawOver(
		c: Canvas,
		parent: RecyclerView,
		state: RecyclerView.State,
	) {
		val w = parent.width
		val h = parent.height
		if (!active || w <= 0 || h <= 0) return
		c.withSave {
			clipRect(0, 0, w, h)
			baseLeft?.draw(this)
			val len2 = 2f * length()
			val gx = if (isVertical && lateral > 0f) sheet.left else sheet.right
			val gy = if (!isVertical && lateral > 0f) sheet.top else sheet.bottom
			val dx = if (isVertical) lateral else -turnP
			val dy = if (isVertical) -turnP else lateral
			val len = hypot(dx, dy)
			if (len < 1.5f) return@withSave drawSheet(front)
			mx = gx + dx * 0.5f
			my = gy + dy * 0.5f
			deg = atan2(dy, dx) * 57.29578f
			val held = animStart == 0L
			val r0 = if (held && dir < 0) 1f else (len / (0.14f * diag)).coerceIn(0f, 1f)
			val r1 = if (held && dir > 0) 1f else (hypot(len2 - turnP, lateral) / (0.18f * diag)).coerceIn(0f, 1f)
			val edge = minOf(r0, r1)
			val u = (turnP / len2).coerceIn(0f, 1f)
			bulge = maxOf(sqrt(maxOf(4f * u * (1f - u), 0f)), 0.45f * edge) * edge
			shadeAlpha = edge * edge * (3f - 2f * edge)
			val soft = !isLowRam && shadeAlpha > 0.01f
			val span = diag * 3f
			withSave {
				if (clipCrease(-1f)) {
					drawSheet(under)
					if (soft) drawBand(underShade, 0.08f, true)
				}
			}
			withSave {
				if (clipCrease(1f)) {
					drawSheet(front)
					if (soft) drawBand(frontShade, 0.09f, false)
				}
			}
			withSave {
				translate(mx, my)
				rotate(deg)
				clipRect(0f, -span, span, span)
				scale(-(1f - 0.07f * bulge), 1f)
				rotate(-deg)
				translate(-mx, -my)
				if (clipRect(sheet)) {
					if (back != null) drawSheet(back, true) else drawSheet(front).also { drawColor(0xB0F2EFE6.toInt()) }
					if (soft) drawBand(flapShade, 0.20f, true)
				}
			}
		}
	}

	override fun onInterceptTouchEvent(
		rv: RecyclerView,
		e: MotionEvent,
	): Boolean {
		val action = e.actionMasked
		if (action == MotionEvent.ACTION_DOWN) {
			refX = e.x
			refY = e.y
			pointerId = e.getPointerId(0)
			swallow = false
			disallowIntercept = false
		} else if (action == MotionEvent.ACTION_POINTER_DOWN && !active) {
			pointerId = -1
		} else if (action == MotionEvent.ACTION_MOVE && !active && !swallow && pointerId != -1 && !disallowIntercept) {
			if (rv.width > 0 && rv.height > 0 && rv.context.isAnimationsEnabled) return tryStart(e)
		}
		return active || swallow
	}

	override fun onTouchEvent(
		rv: RecyclerView,
		e: MotionEvent,
	) {
		if (swallow) {
			if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) swallow = false
			return
		}
		if (!active || animStart != 0L) return
		velocity?.addMovement(e)
		when (e.actionMasked) {
			MotionEvent.ACTION_MOVE -> moveTip(e)
			MotionEvent.ACTION_UP -> endDrag(false)
			MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointerId) endDrag(false)
			MotionEvent.ACTION_CANCEL -> endDrag(true)
		}
	}

	override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
		this.disallowIntercept = disallowIntercept
	}

	override fun run() {
		if (!active) return
		if (animDuration <= 0L) return reset()
		val raw = ((SystemClock.uptimeMillis() - animStart).toFloat() / animDuration).coerceIn(0f, 1f)
		if (animFromP < 0f) {
			val u = raw * raw * (3f - 2f * raw)
			val v = if (dir > 0) u else 1f - u
			val p = 2f * length() * v
			applyPose(p, -0.35f * p * (1f - v))
		} else {
			val inv = 1f - raw
			val u = 1f - inv * inv
			val toP = if (animCommit == (dir > 0)) 2f * length() else 0f
			applyPose(animFromP + (toP - animFromP) * u, animFromSide * (1f - u))
		}
		rv.invalidate()
		if (raw < 1f && rv.isAttachedToWindow) rv.postOnAnimation(this) else onAnimDone()
	}

	protected abstract fun prepare(dir: Int): Boolean?

	protected abstract fun commit(dir: Int)

	private fun length(): Float = if (isVertical) sheet.height() else sheet.width()

	private fun tryStart(e: MotionEvent): Boolean {
		val along = if (isVertical) e.y - refY else e.x - refX
		val across = if (isVertical) e.x - refX else e.y - refY
		val acrossAt = if (isVertical) refX else refY
		val acrossSize = (if (isVertical) rv.width else rv.height).toFloat()
		val near = acrossAt !in (acrossSize * 0.3f)..(acrossSize * 0.7f)
		val byCorner = abs(across) > abs(along) && near && abs(across) >= slop
		val half = (if (isVertical) rv.height else rv.width) * 0.5f
		val direction =
			when {
				byCorner -> if ((if (isVertical) refY else refX) < half) -1 else 1
				abs(along) < slop -> return false
				along < 0f -> 1
				else -> -1
			}
		val ready = prepare(direction) ?: return false
		rv.parent?.requestDisallowInterceptTouchEvent(true)
		if (!ready || length() <= 0f) {
			reset()
			swallow = true
			return true
		}
		animStart = 0L
		begin(direction)
		refX = e.x
		refY = e.y
		velocity?.recycle()
		velocity = VelocityTracker.obtain().also { it.addMovement(e) }
		return true
	}

	private fun begin(direction: Int) {
		dir = direction
		diag = hypot(sheet.width(), sheet.height())
		applyPose(if (dir > 0) 0f else 2f * length(), 0f)
		active = true
		rv.invalidate()
	}

	private fun moveTip(e: MotionEvent) {
		val i = e.findPointerIndex(pointerId)
		if (i < 0) return
		val along = if (isVertical) e.getY(i) - refY else e.getX(i) - refX
		val across = if (isVertical) e.getX(i) - refX else e.getY(i) - refY
		val mid = (if (isVertical) sheet.centerX() else sheet.centerY()) - if (isVertical) refX else refY
		val gain = if (isDoublePage) 1f else 1.6f
		val raw = maxOf(if (dir > 0) -along * gain else along * gain, 0f) + 0.2f * abs(across)
		val len2 = 2f * length()
		val t = (raw / (28f * density)).coerceIn(0f, 1f)
		val s = t * t * (3f - 2f * t)
		val v = (raw * s) / len2
		val capped = if (v <= 0.65f) v else 0.65f + 0.23f * (v - 0.65f) / (v - 0.65f + 0.23f)
		applyPose((if (dir > 0) capped else 1f - capped) * len2, (across + mid * 0.35f) * s)
		rv.invalidate()
	}

	private fun applyPose(
		p: Float,
		sideways: Float,
	) {
		val len = length()
		turnP = p.coerceIn(0f, 2f * len)
		val cone = minOf(turnP, 2f * len - turnP) * 1.3f
		lateral = sideways.coerceIn(-cone, cone)
		if (isDoublePage && len > 0f) {
			val dx = turnP - len
			val dist = hypot(dx, lateral / 0.95f)
			if (dist > len) {
				val k = len / dist
				turnP = len + dx * k
				lateral *= k
			}
		}
	}

	private fun endDrag(cancelled: Boolean) {
		velocity?.computeCurrentVelocity(1000)
		val speed = (if (isVertical) velocity?.yVelocity else velocity?.xVelocity) ?: 0f
		velocity?.recycle()
		velocity = null
		val len = length()
		val progress = if (dir > 0) turnP / (2f * len) else 1f - turnP / (2f * len)
		val towardsEnd = -speed * dir
		val fling = 700f * density
		animCommit = !cancelled && towardsEnd > -fling && (towardsEnd > fling || progress > 0.25f)
		animFromP = turnP
		animFromSide = lateral
		val toP = if (animCommit == (dir > 0)) 2f * len else 0f
		startAnim((140f + 240f * abs(toP - animFromP) / (2f * len)).toLong())
	}

	private fun startAnim(ms: Long) {
		animDuration = (ms * rv.context.animatorDurationScale).toLong()
		animStart = SystemClock.uptimeMillis().coerceAtLeast(1L)
		rv.removeCallbacks(this)
		if (animDuration <= 0L || !rv.isAttachedToWindow) onAnimDone() else rv.postOnAnimation(this)
	}

	private fun onAnimDone() {
		animDuration = 0L
		if (!animCommit) return reset()
		commit(dir)
		if (!rv.isAttachedToWindow) return reset()
		rv.postOnAnimation(this)
		rv.invalidate()
	}

	private fun Canvas.drawSheet(
		view: View?,
		mirror: Boolean = false,
	) {
		if (!mirror && view != null && sheet.left == 0f) return view.draw(this)
		val bg = if (view == null) front?.background else null
		if (view == null && bg == null) return
		withSave {
			translate(if (mirror) sheet.right else sheet.left, 0f)
			if (mirror) scale(-1f, 1f)
			if (view != null) view.draw(this) else bg?.draw(this)
		}
	}

	private fun Canvas.clipCrease(side: Float): Boolean {
		val span = diag * 3f
		clipRect(sheet)
		translate(mx, my)
		rotate(deg)
		val visible = if (side > 0f) clipRect(0f, -span, span, span) else clipRect(-span, -span, 0f, span)
		rotate(-deg)
		translate(-mx, -my)
		return visible
	}

	private fun Canvas.drawBand(
		shade: GradientDrawable?,
		base: Float,
		flip: Boolean,
	) {
		shade ?: return
		val width = base * (if (isDoublePage) 0.6f else 1f) * (0.4f + 0.6f * bulge)
		val half = (diag * 2f).toInt()
		withSave {
			translate(mx, my)
			rotate(if (flip) deg + 180f else deg)
			shade.alpha = (shadeAlpha * 255f).toInt()
			shade.setBounds(0, -half, (diag * width).toInt().coerceAtLeast(1), half)
			shade.draw(this)
		}
	}

	private fun shade(vararg c: Int) = if (isLowRam) null else GradientDrawable(LEFT_RIGHT, c)
}
