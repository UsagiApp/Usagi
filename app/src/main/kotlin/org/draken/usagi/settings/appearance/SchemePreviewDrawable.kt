package org.draken.usagi.settings.appearance

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.collection.ArrayMap
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import org.draken.usagi.R
import org.draken.usagi.core.prefs.ListMode
import org.draken.usagi.core.prefs.NavItem
import org.draken.usagi.core.ui.image.PaintDrawable
import org.draken.usagi.core.util.ext.getThemeColor
import org.draken.usagi.list.domain.ReadingProgress
import kotlin.math.roundToInt
import androidx.appcompat.R as appcompatR
import com.google.android.material.R as materialR

class SchemePreviewDrawable(
	private val assets: Assets,
) : PaintDrawable() {
	override val paint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
	private val rect = RectF()
	private var palette: Palette? = null
	private var config: Config? = null

	fun bind(
		palette: Palette,
		config: Config?,
	) {
		if (this.palette !== palette || this.config != config) {
			this.palette = palette
			this.config = config
			invalidateSelf()
		}
	}

	override fun draw(canvas: Canvas) {
		val p = palette ?: return
		val c = config ?: return
		if (bounds.isEmpty) return
		textPaint.colorFilter = paint.colorFilter
		val navTop = c.heightDp - c.bottomInsetDp - 80f
		canvas.withSave {
			translate(bounds.left.toFloat(), bounds.top.toFloat())
			scale(bounds.width() / c.widthDp, bounds.height() / c.heightDp)
			clipRect(0f, 0f, c.widthDp, c.heightDp)
			withSave {
				clipRect(0f, 0f, c.widthDp, navTop)
				drawItems(c, p, navTop)
			}
			drawChrome(c, p, navTop)
		}
	}

	private fun Canvas.drawChrome(
		c: Config,
		p: Palette,
		navTop: Float,
	) {
		val h = c.statusBarDp
		val s = h * 0.3f
		val r = c.widthDp - 27f
		val b = h * 0.58f + s * 0.5f
		text("12:30", 29f, h * 0.71f, h * 0.36f, p.onSurface, assets.medium)
		box(r - s * 2.2f, b - s * 0.9f, r - s * 0.2f, b, s * 0.2f, p.onSurface, s * 0.1f)
		box(r - s * 2.05f, b - s * 0.75f, r - s * 0.8f, b - s * 0.15f, s * 0.15f, p.onSurface)
		for (i in 0..3) {
			val l = r - s * 2.7f - (4 - i) * s * 0.31f
			box(l, b - s * (0.3f + 0.23f * i), l + s * 0.22f, b, s * 0.07f, p.onSurface)
		}
		paint.color = tint(p.onSurface)
		rect.set(r - s * 5.8f, b - s, r - s * 3.8f, b + s)
		drawArc(rect, 225f, 90f, true, paint)

		val st = h + 16f
		box(16f, st, c.widthDp - 16f, st + 56f, 28f, p.surfaceContainerHigh)
		icon(assets.searchIcon, 32f, st + 16f, 24f, p.onSurface)
		text(assets.searchHint, 68f, st + 33.5f, 16f, p.onSurfaceVariant, Typeface.DEFAULT)
		icon(assets.overflowIcon, c.widthDp - 56f, st + 16f, 24f, p.onSurfaceVariant)

		val fabR = c.widthDp - 16f
		val fabL = fabR - (72f + tp(14f, assets.medium).measureText(assets.fab.first))
		val fabB = navTop - 27.7f
		box(fabL, fabB - 56f, fabR, fabB, 16f, p.primaryContainer)
		icon(assets.fab.second, fabL + 16f, fabB - 40f, 24f, p.onPrimaryContainer)
		text(assets.fab.first, fabL + 52f, fabB - 23f, 14f, p.onPrimaryContainer, assets.medium)

		box(0f, navTop, c.widthDp, c.heightDp, 0f, p.surfaceContainer)
		val active = c.navItems.indexOf(NavItem.HISTORY).coerceAtLeast(0)
		val step = c.widthDp / c.navItems.size.coerceAtLeast(1)
		c.navItems.forEachIndexed { idx, nav ->
			val (title, navIcon) = assets.navBadge(nav)
			val cx = step * (idx + 0.5f)
			val sel = idx == active
			if (sel) box(cx - 32f, navTop + 12f, cx + 32f, navTop + 44f, 16f, p.secondaryContainer)
			navIcon?.state = if (sel) STATE_CHECKED else STATE_EMPTY
			navIcon?.jumpToCurrentState()
			icon(navIcon, cx - 12f, navTop + 16f, 24f, if (sel) p.onSecondaryContainer else p.onSurfaceVariant)
			val tf = if (sel) assets.medium else Typeface.DEFAULT
			text(
				title,
				cx - tp(12f, tf).measureText(title) * 0.5f,
				navTop + 60f,
				12f,
				if (sel) p.onSurface else p.onSurfaceVariant,
				tf,
			)
		}
	}

	private fun Canvas.drawItems(
		c: Config,
		p: Palette,
		navTop: Float,
	) {
		var y = c.statusBarDp + 96f
		if (c.showQuickFilters) {
			var x = 16f
			for ((title, ic) in assets.chips) {
				if (x >= c.widthDp) break
				val r = x + tp(14f, assets.medium).measureText(title) + 54f
				box(x, y + 2f, r, y + 34f, 8f, p.outline, 1f)
				icon(ic, x + 8f, y + 9f, 18f, p.onSurfaceVariant)
				text(title, x + 37f, y + 23f, 14f, p.onSurfaceVariant, assets.medium)
				x = r + 8f
			}
			y += 40.2f
		}
		val listW = c.widthDp - 16f
		val span = (listW / (120f * c.gridScale + 8f)).roundToInt().coerceAtLeast(2)
		val coverW = listW / span - 16f
		val coverH = coverW * 18f / 13f
		var i = 0
		while (i < SAMPLE_PROGRESS.size && y < navTop) {
			when (c.listMode) {
				ListMode.GRID, ListMode.COVER_ONLY -> {
					val showTitle = c.listMode == ListMode.GRID
					val count = minOf(span, SAMPLE_PROGRESS.size - i)
					val ind = (coverW * 0.36f).coerceIn(24f, 48f)
					for (col in 0 until count) {
						val idx = i + col
						val l = 16f + col * (listW / span)
						val t = y + 8f
						box(l, t, l + coverW, t + coverH, 12f, p.coverTone(idx))
						progress(p, l + coverW, t + coverH, ind, SAMPLE_PROGRESS[idx])
						if (showTitle) titleBars(p, l, t + coverH + 8f, coverW, idx, 2)
					}
					i += count
					y += coverH + if (showTitle) 54f else 16f
				}

				ListMode.LIST -> {
					val tw = c.widthDp - 88f
					box(16f, y + 8f, 56f, y + 48f, 4f, p.coverTone(i))
					titleBars(p, 72f, y + 12f, tw, i++, 1)
					box(72f, y + 35f, 72f + tw * 0.3f, y + 41f, 3f, p.onSurfaceVariant)
					y += 56f
				}

				ListMode.DETAILED_LIST -> {
					val t = y + 8f
					val tw = c.widthDp - 138.6f
					box(16f, t, 94.6f, t + 118f, 8f, p.coverTone(i))
					progress(p, 94.6f, t + 118f, 32f, SAMPLE_PROGRESS[i])
					titleBars(p, 110.6f, t + 4f, tw, i++, 2)
					box(110.6f, t + 48f, 110.6f + tw * 0.35f, t + 55f, 3.5f, p.onSurfaceVariant)
					box(110.6f, t + 69f, 110.6f + tw, t + 75f, 3f, p.onSurfaceVariant)
					box(110.6f, t + 83f, 110.6f + tw * 0.6f, t + 89f, 3f, p.onSurfaceVariant)
					y += 134f
				}
			}
		}
	}

	private fun Canvas.progress(
		p: Palette,
		right: Float,
		bottom: Float,
		size: Float,
		value: Float,
	) {
		if (value < 0f) return
		val r = size * 0.5f
		val cx = right - 8f - r
		val cy = bottom - 8f - r
		paint.color = tint(p.primary)
		drawCircle(cx, cy, r, paint)
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = 4f
		paint.strokeCap = Paint.Cap.ROUND
		paint.color = tint(p.surfaceVariant)
		rect.set(cx - r + 2f, cy - r + 2f, cx + r - 2f, cy + r - 2f)
		drawArc(rect, -90f, 360f * value, false, paint)
		paint.style = Paint.Style.FILL
		paint.strokeCap = Paint.Cap.BUTT
		if (ReadingProgress.isCompleted(value)) {
			icon(assets.checkIcon, cx - size * 0.3f, cy - size * 0.3f, size * 0.6f, p.onPrimary)
		} else {
			val label = "${(value * 100).toInt()}%"
			val fit = 48f * (size - 8f) / tp(48f, Typeface.DEFAULT).measureText("100%")
			text(
				label,
				cx - tp(fit, Typeface.DEFAULT).measureText(label) * 0.5f,
				cy + fit * 0.35f,
				fit,
				p.onPrimary,
				Typeface.DEFAULT,
			)
		}
	}

	private fun Canvas.titleBars(
		p: Palette,
		l: Float,
		t: Float,
		w: Float,
		idx: Int,
		maxLines: Int,
	) {
		val lines = if (maxLines > 1 && idx % 3 != 2) 2 else 1
		for (line in 0 until lines) {
			val fill = if (line < lines - 1) 0.88f else 0.45f + (idx % 4) * 0.13f
			box(l, t + line * 14f, l + w * fill, t + line * 14f + 7f, 3.5f, p.onSurface)
		}
	}

	private fun Canvas.box(
		l: Float,
		t: Float,
		r: Float,
		b: Float,
		rad: Float,
		@ColorInt color: Int,
		stroke: Float = 0f,
	) {
		paint.color = tint(color)
		paint.style = if (stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
		paint.strokeWidth = stroke
		rect.set(l, t, r, b)
		drawRoundRect(rect, rad, rad, paint)
		paint.style = Paint.Style.FILL
	}

	private fun Canvas.text(
		s: String,
		x: Float,
		y: Float,
		size: Float,
		@ColorInt color: Int,
		tf: Typeface,
	) {
		drawText(s, x, y, tp(size, tf).apply { this.color = tint(color) })
	}

	private fun tp(
		size: Float,
		tf: Typeface,
	) = textPaint.apply {
		textSize = size
		typeface = tf
	}

	private fun Canvas.icon(
		d: Drawable?,
		l: Float,
		t: Float,
		size: Float,
		@ColorInt tint: Int,
	) {
		d ?: return
		withSave {
			translate(l, t)
			d
				.apply {
					setBounds(0, 0, size.toInt(), size.toInt())
					setTint(tint)
					alpha = paint.alpha
					colorFilter = paint.colorFilter
				}.draw(this)
		}
	}

	private fun tint(
		@ColorInt color: Int,
	) = ColorUtils.setAlphaComponent(color, Color.alpha(color) * paint.alpha / 255)

	data class Config(
		val widthDp: Float,
		val heightDp: Float,
		val statusBarDp: Float,
		val bottomInsetDp: Float,
		val showQuickFilters: Boolean,
		val navItems: List<NavItem>,
		val listMode: ListMode,
		val gridScale: Float,
	)

	class Palette(
		c: Context,
	) {
		@ColorInt val background = c.getThemeColor(android.R.attr.colorBackground)

		@ColorInt val surfaceContainer = c.getThemeColor(materialR.attr.colorSurfaceContainer)

		@ColorInt val surfaceContainerHigh = c.getThemeColor(materialR.attr.colorSurfaceContainerHigh)

		@ColorInt val surfaceVariant = c.getThemeColor(materialR.attr.colorSurfaceVariant)

		@ColorInt val onSurface = c.getThemeColor(materialR.attr.colorOnSurface)

		@ColorInt val onSurfaceVariant = c.getThemeColor(materialR.attr.colorOnSurfaceVariant)

		@ColorInt val outline = c.getThemeColor(materialR.attr.colorOutline)

		@ColorInt val primary = c.getThemeColor(appcompatR.attr.colorPrimary)

		@ColorInt val onPrimary = c.getThemeColor(materialR.attr.colorOnPrimary)

		@ColorInt val primaryContainer = c.getThemeColor(materialR.attr.colorPrimaryContainer)

		@ColorInt val onPrimaryContainer = c.getThemeColor(materialR.attr.colorOnPrimaryContainer)

		@ColorInt val secondaryContainer = c.getThemeColor(materialR.attr.colorSecondaryContainer)

		@ColorInt val onSecondaryContainer = c.getThemeColor(materialR.attr.colorOnSecondaryContainer)
		private val covers =
			intArrayOf(
				primaryContainer,
				secondaryContainer,
				surfaceContainerHigh,
				c.getThemeColor(materialR.attr.colorTertiaryContainer),
				c.getThemeColor(materialR.attr.colorPrimaryFixedDim),
				c.getThemeColor(materialR.attr.colorSecondaryFixedDim),
				c.getThemeColor(materialR.attr.colorTertiaryFixedDim),
			)

		@ColorInt fun coverTone(index: Int): Int = covers[index % covers.size]
	}

	class Assets(
		c: Context,
	) {
		val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
		val searchHint = c.getString(R.string.search_manga)
		val checkIcon = c.icon(R.drawable.ic_check)
		val searchIcon = c.icon(appcompatR.drawable.abc_ic_search_api_material)
		val overflowIcon = c.icon(appcompatR.drawable.abc_ic_menu_overflow_material)
		val fab = c.getString(R.string._continue) to c.icon(R.drawable.ic_read)
		val chips =
			listOf(
				c.getString(R.string.on_device) to c.icon(R.drawable.ic_storage),
				c.getString(R.string.new_chapters) to c.icon(R.drawable.ic_updated),
				c.getString(R.string.status_completed) to c.icon(R.drawable.ic_state_finished),
				c.getString(R.string.favourites) to c.icon(R.drawable.ic_heart_outline),
			)
		private val navBadges =
			ArrayMap<NavItem, Pair<String, Drawable?>>(NavItem.entries.size).apply {
				NavItem.entries.forEach { put(it, c.getString(it.title) to c.icon(it.icon)) }
			}

		fun navBadge(item: NavItem) = checkNotNull(navBadges[item])

		private fun Context.icon(
			@DrawableRes id: Int,
		) = AppCompatResources.getDrawable(this, id)?.mutate()
	}

	private companion object {
		val SAMPLE_PROGRESS = floatArrayOf(0.72f, 1f, 0.35f, -1f, 0.58f, 0.15f, 1f, 0.44f, -1f, 0.85f, 0.2f, 0.64f)
		val STATE_CHECKED = intArrayOf(android.R.attr.state_checked)
		val STATE_EMPTY = intArrayOf()
	}
}
