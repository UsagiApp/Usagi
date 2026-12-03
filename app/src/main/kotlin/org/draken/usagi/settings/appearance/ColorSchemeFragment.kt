package org.draken.usagi.settings.appearance

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isNotEmpty
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usagi.R
import org.draken.usagi.core.prefs.AppSettings
import org.draken.usagi.core.ui.AlertDialogFragment
import org.draken.usagi.core.util.ext.toHex
import org.draken.usagi.databinding.DialogColorPickerBinding
import javax.inject.Inject

@AndroidEntryPoint
class ColorSchemeFragment : AlertDialogFragment<DialogColorPickerBinding>() {
	@Inject
	lateinit var settings: AppSettings
	private var color = Color.BLACK

	override fun onCreateViewBinding(
		inflater: LayoutInflater,
		container: ViewGroup?,
	) = DialogColorPickerBinding.inflate(inflater, container, false)

	override fun onViewBindingCreated(
		binding: DialogColorPickerBinding,
		savedInstanceState: Bundle?,
	) {
		super.onViewBindingCreated(binding, savedInstanceState)
		color = savedInstanceState?.getInt(KEY_COLOR) ?: settings.customThemeColor
		val ctx = binding.root.context
		val size = binding.viewPreview.layoutParams.width
		val spacing = resources.getDimensionPixelOffset(R.dimen.list_spacing_small)
		for (seed in intArrayOf(ContextCompat.getColor(ctx, R.color.usagi_primary)) + PRESET_COLORS) {
			val swatch =
				ImageView(ctx).apply {
					tag = seed
					contentDescription = seed.toHex()
					scaleType = ImageView.ScaleType.CENTER
					background =
						GradientDrawable().apply {
							shape = GradientDrawable.OVAL
							setColor(seed)
						}
					imageTintList = ColorStateList.valueOf(if (ColorUtils.calculateLuminance(seed) > 0.5) Color.BLACK else Color.WHITE)
					setOnClickListener { setColor(seed) }
				}
			binding.layoutSwatches.addView(
				swatch,
				LinearLayout.LayoutParams(size, size).apply {
					if (binding.layoutSwatches.isNotEmpty()) marginStart = spacing
				},
			)
		}
		binding.picker.onColorChangeListener = ::setColor
		binding.editHex.doAfterTextChanged { s ->
			s
				?.toString()
				?.takeIf { it.length == 6 }
				?.toIntOrNull(16)
				?.let { setColor(it or Color.BLACK) }
		}
		setColor(color)
	}

	override fun onBuildDialog(builder: MaterialAlertDialogBuilder) =
		super
			.onBuildDialog(builder)
			.setTitle(R.string.theme_color)
			.setNegativeButton(android.R.string.cancel, null)
			.setPositiveButton(android.R.string.ok) { _, _ -> settings.customThemeColor = color }

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putInt(KEY_COLOR, color)
	}

	private fun setColor(value: Int) {
		color = ColorUtils.setAlphaComponent(value, 0xFF)
		val binding = viewBinding ?: return
		if (binding.picker.color != color) binding.picker.color = color
		val hex = color.toHex().removePrefix("#")
		if (!binding.editHex.text.contentEquals(hex, ignoreCase = true)) {
			binding.editHex.setText(hex)
			binding.editHex.setSelection(hex.length)
		}
		binding.viewPreview.setBackgroundColor(color)
		binding.layoutSwatches.children.forEach {
			(it as? ImageView)?.setImageResource(if (it.tag == color) R.drawable.ic_check else 0)
		}
	}

	private companion object {
		const val KEY_COLOR = "color"
		val PRESET_COLORS =
			intArrayOf(
				0xFF1E88E5.toInt(),
				0xFF039BE5.toInt(),
				0xFF00897B.toInt(),
				0xFF43A047.toInt(),
				0xFF7CB342.toInt(),
				0xFFFDD835.toInt(),
				0xFFFB8C00.toInt(),
				0xFFE53935.toInt(),
				0xFFD81B60.toInt(),
				0xFF8E24AA.toInt(),
				0xFF5E35B1.toInt(),
				0xFF6D4C41.toInt(),
				0xFF546E7A.toInt(),
			)
	}
}
