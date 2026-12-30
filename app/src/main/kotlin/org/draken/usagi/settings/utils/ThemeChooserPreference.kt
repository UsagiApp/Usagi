package org.draken.usagi.settings.utils

import android.content.Context
import android.content.res.TypedArray
import android.graphics.Color
import android.os.Parcelable
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.parcelize.Parcelize
import org.draken.usagi.R
import org.draken.usagi.core.prefs.ColorScheme
import org.draken.usagi.core.prefs.PaletteStyle
import org.draken.usagi.core.ui.BaseListAdapter
import org.draken.usagi.core.ui.list.OnListItemClickListener
import org.draken.usagi.databinding.PreferenceThemeBinding
import org.draken.usagi.list.ui.adapter.ListItemType
import org.draken.usagi.settings.appearance.ColorSchemeDrawable
import org.draken.usagi.settings.appearance.adapter.colorSchemeAD
import org.draken.usagi.settings.appearance.model.ColorSchemeModel
import java.lang.ref.WeakReference

class ThemeChooserPreference
	@JvmOverloads
	constructor(
		context: Context,
		attrs: AttributeSet? = null,
		defStyleAttr: Int = R.attr.themeChooserPreferenceStyle,
		defStyleRes: Int = R.style.Preference_ThemeChooser,
	) : Preference(context, attrs, defStyleAttr, defStyleRes),
		OnListItemClickListener<ColorSchemeModel>,
		View.OnAttachStateChangeListener {
		private val entries = ColorScheme.getAvailableList()
		private val adapter = BaseListAdapter<ColorSchemeModel>().addDelegate(ListItemType.NAV_ITEM, colorSchemeAD(this))
		private var default = ColorScheme.default
		private var palette = PaletteStyle.SYSTEM

		@ColorInt
		private var customColor = Color.TRANSPARENT
		private var pvConfig: ColorSchemeDrawable.Config? = null
		private var rvRef: WeakReference<RecyclerView>? = null
		private var scrollState: Parcelable? = null
		private var hasScrolledToSelection = false

		var value: String
			get() = default.name
			set(value) {
				val new = ColorScheme.safeValueOf(value) ?: return
				if (new != default) {
					default = new
					val commit =
						Runnable {
							persistString(default.name)
							notifyChanged()
						}
					if (adapter.items.isNotEmpty()) {
						submit(commit)
					} else {
						commit.run()
					}
				}
			}

		fun bindPreview(
			paletteStyle: PaletteStyle,
			@ColorInt customColor: Int,
			config: ColorSchemeDrawable.Config,
		) {
			if (this.palette != paletteStyle ||
				this.customColor != customColor ||
				this.pvConfig != config
			) {
				this.palette = paletteStyle
				this.customColor = customColor
				this.pvConfig = config
				submit()
			}
		}

		override fun onItemClick(
			item: ColorSchemeModel,
			view: View,
		) {
			value = item.scheme.name
		}

		override fun onBindViewHolder(holder: PreferenceViewHolder) {
			super.onBindViewHolder(holder)
			val rv = PreferenceThemeBinding.bind(holder.itemView).recyclerView
			rvRef = WeakReference(rv)
			if (adapter.items.isEmpty()) submit()
			if (rv.adapter === adapter) return
			rv.itemAnimator = null
			rv.adapter = adapter
			rv.removeOnAttachStateChangeListener(this)
			rv.addOnAttachStateChangeListener(this)
			val lm = rv.layoutManager as? LinearLayoutManager ?: return
			val saved = scrollState
			if (saved != null) {
				lm.onRestoreInstanceState(saved)
				hasScrolledToSelection = true
			} else if (!hasScrolledToSelection) {
				entries.indexOf(default).takeIf { it >= 0 }?.let(lm::scrollToPosition)
				hasScrolledToSelection = true
			}
		}

		override fun onSetInitialValue(defaultValue: Any?) {
			val fallback =
				(defaultValue as? ColorScheme)
					?: (defaultValue as? String)?.let(ColorScheme::safeValueOf) ?: ColorScheme.default
			value = getPersistedString(fallback.name)
		}

		override fun onGetDefaultValue(
			a: TypedArray,
			index: Int,
		): Any = a.getInt(index, 0)

		override fun onViewAttachedToWindow(v: View) = Unit

		override fun onViewDetachedFromWindow(v: View) {
			scrollState = (v as? RecyclerView)?.layoutManager?.onSaveInstanceState()
		}

		override fun onSaveInstanceState(): Parcelable? =
			super.onSaveInstanceState()?.let {
				SavedState(it, rvRef?.get()?.layoutManager?.onSaveInstanceState() ?: scrollState)
			}

		override fun onRestoreInstanceState(state: Parcelable?) {
			if (state !is SavedState) return super.onRestoreInstanceState(state)
			super.onRestoreInstanceState(state.superState)
			scrollState = state.scrollState
			state.scrollState?.let {
				hasScrolledToSelection = true
				rvRef?.get()?.layoutManager?.onRestoreInstanceState(it)
			}
		}

		private fun submit(commit: Runnable? = null) {
			adapter.setItems(entries.map { ColorSchemeModel(it, it == default, palette, customColor, pvConfig) }, commit)
		}

		@Parcelize
		private class SavedState(
			val superState: Parcelable,
			val scrollState: Parcelable?,
		) : Parcelable
	}
