package org.draken.usagi.core.util.ext

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.ContextThemeWrapper
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.FloatRange
import androidx.annotation.Px
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.content.res.use
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.ColorResourcesOverride
import com.google.android.material.color.MaterialColorUtilitiesHelper
import com.google.android.material.color.utilities.Hct
import com.google.android.material.color.utilities.SchemeContent
import com.google.android.material.color.utilities.SchemeExpressive
import com.google.android.material.color.utilities.SchemeFidelity
import com.google.android.material.color.utilities.SchemeFruitSalad
import com.google.android.material.color.utilities.SchemeMonochrome
import com.google.android.material.color.utilities.SchemeNeutral
import com.google.android.material.color.utilities.SchemeRainbow
import com.google.android.material.color.utilities.SchemeTonalSpot
import com.google.android.material.color.utilities.SchemeVibrant
import org.draken.usagi.core.prefs.ColorScheme
import org.draken.usagi.core.prefs.PaletteStyle

val Resources.isNightMode: Boolean
	get() = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

fun Context.getThemeContext(
	scheme: ColorScheme,
	style: PaletteStyle,
	@ColorInt color: Int,
): Context {
	val themed = ContextThemeWrapper(this, scheme.styleResId)
	val seed = getThemeSeed(scheme, style, color)
	if (seed != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
		themed.applyOverrideConfiguration(Configuration())
		themed.theme
		themed.getThemePalette(seed, style)
	}
	return themed
}

fun Context.getThemeDrawable(
	@AttrRes resId: Int,
) = obtainStyledAttributes(intArrayOf(resId)).use {
	it.getDrawable(0)
}

@ColorInt
fun Context.getThemeColor(
	@AttrRes resId: Int,
	@ColorInt fallback: Int = Color.TRANSPARENT,
) = obtainStyledAttributes(intArrayOf(resId)).use {
	it.getColor(0, fallback)
}

@Px
fun Context.getThemeDimensionPixelSize(
	@AttrRes resId: Int,
	@Px fallback: Int = 0,
) = obtainStyledAttributes(intArrayOf(resId)).use {
	it.getDimensionPixelSize(0, fallback)
}

@Px
fun Context.getThemeDimensionPixelOffset(
	@AttrRes resId: Int,
	@Px fallback: Int = 0,
) = obtainStyledAttributes(intArrayOf(resId)).use {
	it.getDimensionPixelOffset(0, fallback)
}

@ColorInt
fun Context.getThemeColor(
	@AttrRes resId: Int,
	@FloatRange(from = 0.0, to = 1.0) alphaFactor: Float,
	@ColorInt fallback: Int = Color.TRANSPARENT,
): Int {
	if (alphaFactor <= 0f) {
		return Color.TRANSPARENT
	}
	val color = getThemeColor(resId, fallback)
	if (alphaFactor >= 1f) {
		return color
	}
	return ColorUtils.setAlphaComponent(color, (0xFF * alphaFactor).toInt())
}

fun Context.getThemeColorStateList(
	@AttrRes resId: Int,
) = obtainStyledAttributes(intArrayOf(resId)).use {
	it.getColorStateList(0)
}

fun Context.getThemeResId(
	@AttrRes resId: Int,
	fallback: Int,
): Int =
	obtainStyledAttributes(intArrayOf(resId)).use {
		it.getResourceId(0, fallback)
	}

fun Context.getThemeSeed(
	scheme: ColorScheme,
	style: PaletteStyle,
	@ColorInt color: Int,
): Int? =
	when {
		scheme == ColorScheme.CUSTOM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> color

		scheme == ColorScheme.MONET && style != PaletteStyle.SYSTEM &&
			Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> getColor(android.R.color.system_accent1_500)

		else -> null
	}

@SuppressLint("RestrictedApi")
@RequiresApi(Build.VERSION_CODES.R)
fun Context.getThemePalette(
	@ColorInt seed: Int,
	style: PaletteStyle,
) {
	val source = Hct.fromInt(seed)
	val dark = resources.isNightMode
	val contrast =
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
			getSystemService<UiModeManager>()?.contrast?.toDouble() ?: 0.0
		} else {
			0.0
		}
	val scheme =
		when (style) {
			PaletteStyle.SYSTEM, PaletteStyle.TONAL_SPOT -> SchemeTonalSpot(source, dark, contrast)
			PaletteStyle.NEUTRAL -> SchemeNeutral(source, dark, contrast)
			PaletteStyle.VIBRANT -> SchemeVibrant(source, dark, contrast)
			PaletteStyle.EXPRESSIVE -> SchemeExpressive(source, dark, contrast)
			PaletteStyle.FIDELITY -> SchemeFidelity(source, dark, contrast)
			PaletteStyle.CONTENT -> SchemeContent(source, dark, contrast)
			PaletteStyle.RAINBOW -> SchemeRainbow(source, dark, contrast)
			PaletteStyle.FRUIT_SALAD -> SchemeFruitSalad(source, dark, contrast)
			PaletteStyle.MONOCHROME -> SchemeMonochrome(source, dark, contrast)
		}
	ColorResourcesOverride.getInstance()?.applyIfPossible(this, MaterialColorUtilitiesHelper.createColorResourcesIdsToColorValues(scheme))
}

@Deprecated("")
fun TypedArray.getDrawableCompat(
	context: Context,
	index: Int,
): Drawable? {
	val resId = getResourceId(index, 0)
	return if (resId != 0) ContextCompat.getDrawable(context, resId) else null
}
