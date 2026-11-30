package org.draken.usagi.core.ui.theme

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.ContextThemeWrapper
import androidx.annotation.ColorInt
import androidx.annotation.RequiresApi
import androidx.core.content.getSystemService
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
import org.draken.usagi.core.util.ext.isNightMode

fun Context.getSeed(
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

fun Context.addContext(
	scheme: ColorScheme,
	style: PaletteStyle,
	@ColorInt color: Int,
): Context {
	val themed = ContextThemeWrapper(this, scheme.styleResId)
	val seed = getSeed(scheme, style, color)
	if (seed != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
		themed.applyOverrideConfiguration(Configuration())
		themed.theme
		themed.applyPalette(seed, style)
	}
	return themed
}

@SuppressLint("RestrictedApi")
@RequiresApi(Build.VERSION_CODES.R)
fun Context.applyPalette(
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
