package org.draken.usagi.reader.ui.pager.doublepage

import android.content.Context
import android.util.AttributeSet
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class DoublePageLayoutManager(
	context: Context,
	attrs: AttributeSet?,
	defStyleAttr: Int,
	defStyleRes: Int,
) : LinearLayoutManager(context, attrs, defStyleAttr, defStyleRes) {
	var prefetchFullSpread = false
		set(value) {
			if (field != value) {
				field = value
				requestLayout()
			}
		}

	override fun checkLayoutParams(lp: RecyclerView.LayoutParams?): Boolean {
		lp?.width = (width + 1) / 2
		return super.checkLayoutParams(lp)
	}

	override fun calculateExtraLayoutSpace(
		state: RecyclerView.State,
		extraLayoutSpace: IntArray,
	) {
		val offscreenSpace = (width + 1) / 2 * if (prefetchFullSpread) 2 else 1
		extraLayoutSpace[0] = offscreenSpace
		extraLayoutSpace[1] = offscreenSpace
	}
}
