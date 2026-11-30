package org.draken.usagi.settings.appearance

import android.content.res.ColorStateList
import androidx.annotation.ColorInt
import androidx.collection.ArrayMap
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.ImageViewCompat
import com.hannesdorfmann.adapterdelegates4.AdapterDelegate
import com.hannesdorfmann.adapterdelegates4.dsl.adapterDelegateViewBinding
import org.draken.usagi.core.prefs.ColorScheme
import org.draken.usagi.core.prefs.PaletteStyle
import org.draken.usagi.core.ui.list.AdapterDelegateClickListenerAdapter
import org.draken.usagi.core.ui.list.OnListItemClickListener
import org.draken.usagi.core.ui.theme.addContext
import org.draken.usagi.databinding.ItemColorSchemeBinding
import org.draken.usagi.list.ui.ListModelDiffCallback
import org.draken.usagi.list.ui.model.ListModel
import com.google.android.material.R as materialR

data class ColorSchemeModel(
	val scheme: ColorScheme,
	val isSelected: Boolean,
	val palette: PaletteStyle,
	@ColorInt val customColor: Int,
	val config: SchemePreviewDrawable.Config?,
) : ListModel {
	override fun areItemsTheSame(other: ListModel) = other is ColorSchemeModel && other.scheme == scheme

	override fun getChangePayload(previousState: ListModel): Any =
		if (previousState is ColorSchemeModel && previousState.copy(isSelected = isSelected) == this) {
			ListModelDiffCallback.PAYLOAD_CHECKED_CHANGED
		} else {
			ListModelDiffCallback.PAYLOAD_ANYTHING_CHANGED
		}
}

fun colorSchemeAD(clickListener: OnListItemClickListener<ColorSchemeModel>): AdapterDelegate<List<ColorSchemeModel>> {
	var cacheKey = 0
	var assets: SchemePreviewDrawable.Assets? = null
	val palettes = ArrayMap<ColorScheme, SchemePreviewDrawable.Palette>(ColorScheme.entries.size)
	return adapterDelegateViewBinding<ColorSchemeModel, ColorSchemeModel, ItemColorSchemeBinding>(
		{ inflater, parent -> ItemColorSchemeBinding.inflate(inflater, parent, false) },
	) {
		val start = binding.root.paddingStart
		val stroke = context.resources.getDimensionPixelSize(materialR.dimen.m3_comp_outlined_card_outline_width)
		val preview = SchemePreviewDrawable(assets ?: SchemePreviewDrawable.Assets(context).also { assets = it })
		binding.preview.background = preview
		AdapterDelegateClickListenerAdapter(this, clickListener).run {
			attach(binding.root)
			attach(binding.card)
		}

		bind { payloads ->
			if (payloads.isEmpty() || !payloads.all { it === ListModelDiffCallback.PAYLOAD_CHECKED_CHANGED }) {
				val key = (item.palette.ordinal * 31 + item.customColor) * 31 + context.resources.configuration.uiMode
				if (cacheKey != key) {
					palettes.clear()
					cacheKey = key
				}
				val palette =
					palettes.getOrPut(item.scheme) {
						SchemePreviewDrawable.Palette(context.addContext(item.scheme, item.palette, item.customColor))
					}
				binding.root.updatePaddingRelative(start = if (bindingAdapterPosition == 0) 0 else start)
				binding.textViewTitle.setText(item.scheme.titleResId)
				binding.card.setCardBackgroundColor(palette.background)
				binding.card.strokeColor = palette.outline
				ImageViewCompat.setImageTintList(binding.imageViewCheck, ColorStateList.valueOf(palette.primary))
				preview.bind(palette, item.config)
				item.config?.let { cfg ->
					val h = (binding.card.layoutParams.width * cfg.heightDp / cfg.widthDp).toInt()
					if (binding.card.layoutParams.height != h) binding.card.updateLayoutParams { height = h }
				}
			}
			binding.card.isChecked = item.isSelected
			binding.card.strokeWidth = if (item.isSelected) stroke else 0
			binding.imageViewCheck.isVisible = item.isSelected
		}
	}
}
