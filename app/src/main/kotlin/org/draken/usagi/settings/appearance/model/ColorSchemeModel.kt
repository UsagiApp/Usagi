package org.draken.usagi.settings.appearance.model

import androidx.annotation.ColorInt
import org.draken.usagi.core.prefs.ColorScheme
import org.draken.usagi.core.prefs.PaletteStyle
import org.draken.usagi.list.ui.ListModelDiffCallback
import org.draken.usagi.list.ui.model.ListModel
import org.draken.usagi.settings.appearance.ColorSchemeDrawable

data class ColorSchemeModel(
	val scheme: ColorScheme,
	val isSelected: Boolean,
	val palette: PaletteStyle,
	@ColorInt val customColor: Int,
	val config: ColorSchemeDrawable.Config?,
) : ListModel {
	override fun areItemsTheSame(other: ListModel) = other is ColorSchemeModel && other.scheme == scheme

	override fun getChangePayload(previousState: ListModel): Any =
		if (previousState is ColorSchemeModel && previousState.copy(isSelected = isSelected) == this) {
			ListModelDiffCallback.PAYLOAD_CHECKED_CHANGED
		} else {
			ListModelDiffCallback.PAYLOAD_ANYTHING_CHANGED
		}
}
