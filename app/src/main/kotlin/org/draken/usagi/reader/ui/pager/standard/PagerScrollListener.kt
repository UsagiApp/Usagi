package org.draken.usagi.reader.ui.pager.standard

import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import org.draken.usagi.reader.ui.pager.BasePageScrollListener

class PagerScrollListener(
	private val pager: ViewPager2,
	rv: RecyclerView,
) : BasePageScrollListener(rv) {
	override val isVertical: Boolean
		get() = pager.orientation == ViewPager2.ORIENTATION_VERTICAL

	override fun prepare(dir: Int): Boolean? {
		val count = pager.adapter?.itemCount ?: return null
		val page = pager.currentItem
		if (page + dir !in 0 until count) return null
		if (pager.scrollState != ViewPager2.SCROLL_STATE_IDLE) return false
		val now = rv.findViewHolderForAdapterPosition(page)?.itemView ?: return false
		val other = rv.findViewHolderForAdapterPosition(page + dir)?.itemView ?: return false
		front = if (dir > 0) now else other
		under = if (dir > 0) other else now
		sheet.set(0f, 0f, rv.width.toFloat(), rv.height.toFloat())
		return true
	}

	override fun commit(dir: Int) = pager.setCurrentItem(pager.currentItem + dir, false)
}
