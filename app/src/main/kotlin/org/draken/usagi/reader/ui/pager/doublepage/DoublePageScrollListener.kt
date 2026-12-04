package org.draken.usagi.reader.ui.pager.doublepage

import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.draken.usagi.reader.ui.pager.BasePageScrollListener

class DoublePageScrollListener(
	rv: RecyclerView,
) : BasePageScrollListener(rv) {
	private var start = 0

	override val isDoublePage: Boolean = true

	override fun prepare(dir: Int): Boolean? {
		val lm = rv.layoutManager as? LinearLayoutManager ?: return null
		val count = rv.adapter?.itemCount ?: return null
		val first = lm.findFirstVisibleItemPosition()
		if (first == RecyclerView.NO_POSITION) return false
		val aligned = first and 1.inv()
		if ((dir > 0 && aligned + 2 >= count) || (dir < 0 && aligned < 2)) return null
		if (rv.scrollState != RecyclerView.SCROLL_STATE_IDLE) return false
		val startView = lm.findViewByPosition(aligned) ?: return false
		if (startView.left != 0) {
			val next = if (-startView.left > startView.width && aligned + 2 < count) aligned + 2 else aligned
			lm.scrollToPositionWithOffset(next and 1.inv(), 0)
			return false
		}
		val s0 = if (dir > 0) aligned else aligned - 2
		val left = pageView(s0) ?: return false
		val sheetFront = pageView(s0 + 1) ?: return false
		val sheetBack = pageView(s0 + 2) ?: return false
		val pw = startView.width.toFloat()
		start = aligned
		baseLeft = left
		under = if (s0 + 3 < count) pageView(s0 + 3) else null
		front = sheetFront
		back = sheetBack
		sheet.set(pw, 0f, pw * 2f, rv.height.toFloat())
		return true
	}

	override fun commit(dir: Int) {
		(rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset((start + 2 * dir) and 1.inv(), 0)
	}

	private fun pageView(pos: Int): View? = rv.findViewHolderForAdapterPosition(pos)?.itemView
}
