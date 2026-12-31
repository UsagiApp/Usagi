package org.draken.usagi.details.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.core.widget.NestedScrollView

/**
 * Scrolls the page to its end before a list inside it starts to scroll.
 */
class DetailsScrollView
	@JvmOverloads
	constructor(
		context: Context,
		attrs: AttributeSet? = null,
	) : NestedScrollView(context, attrs) {
		override fun onNestedPreScroll(
			target: View,
			dx: Int,
			dy: Int,
			consumed: IntArray,
			type: Int,
		) {
			super.onNestedPreScroll(target, dx, dy, consumed, type)
			val unconsumed = dy - consumed[1]
			if (unconsumed > 0) {
				val oldScrollY = scrollY
				scrollBy(0, unconsumed)
				consumed[1] += scrollY - oldScrollY
			}
		}
	}
