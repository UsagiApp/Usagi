package org.draken.usagi.core.prefs

import androidx.annotation.Keep
import androidx.annotation.StringRes
import org.draken.usagi.R

@Keep
enum class PaletteStyle(
	@StringRes val titleResId: Int,
) {
	SYSTEM(R.string.follow_system),
	TONAL_SPOT(R.string.palette_style_tonal_spot),
	NEUTRAL(R.string.palette_style_neutral),
	VIBRANT(R.string.palette_style_vibrant),
	EXPRESSIVE(R.string.palette_style_expressive),
	FIDELITY(R.string.palette_style_fidelity),
	CONTENT(R.string.palette_style_content),
	RAINBOW(R.string.palette_style_rainbow),
	FRUIT_SALAD(R.string.palette_style_fruit_salad),
	MONOCHROME(R.string.palette_style_monochrome),
}
