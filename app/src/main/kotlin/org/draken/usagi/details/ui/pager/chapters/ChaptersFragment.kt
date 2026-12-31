package org.draken.usagi.details.ui.pager.chapters

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.draken.usagi.R
import org.draken.usagi.core.nav.ReaderIntent
import org.draken.usagi.core.nav.dismissParentDialog
import org.draken.usagi.core.nav.router
import org.draken.usagi.core.ui.BaseFragment
import org.draken.usagi.core.ui.list.ListSelectionController
import org.draken.usagi.core.ui.list.OnListItemClickListener
import org.draken.usagi.core.ui.util.PagerNestedScrollHelper
import org.draken.usagi.core.ui.util.RecyclerViewOwner
import org.draken.usagi.core.ui.widgets.ChipsView
import org.draken.usagi.core.util.RecyclerViewScrollCallback
import org.draken.usagi.core.util.ext.findAppCompatDelegate
import org.draken.usagi.core.util.ext.findParentCallback
import org.draken.usagi.core.util.ext.observe
import org.draken.usagi.core.util.ext.setTextAndVisible
import org.draken.usagi.databinding.FragmentChaptersBinding
import org.draken.usagi.details.ui.adapter.ChaptersAdapter
import org.draken.usagi.details.ui.adapter.ChaptersSelectionDecoration
import org.draken.usagi.details.ui.model.ChapterListItem
import org.draken.usagi.details.ui.pager.ChaptersPagesViewModel
import org.draken.usagi.details.ui.withVolumeHeaders
import org.draken.usagi.list.domain.ListFilterOption
import org.draken.usagi.list.ui.adapter.TypedListSpacingDecoration
import org.draken.usagi.list.ui.model.ListModel
import org.draken.usagi.reader.ui.ReaderNavigationCallback
import org.draken.usagi.reader.ui.ReaderState
import kotlin.math.roundToInt

@AndroidEntryPoint
class ChaptersFragment :
	BaseFragment<FragmentChaptersBinding>(),
	OnListItemClickListener<ChapterListItem>,
	RecyclerViewOwner,
	ChipsView.OnChipClickListener {
	private val viewModel by ChaptersPagesViewModel.ActivityVMLazy(this)

	private var chaptersAdapter: ChaptersAdapter? = null
	private var selectionController: ListSelectionController? = null
	private var isListReversed: Boolean? = null

	override val recyclerView: RecyclerView?
		get() = viewBinding?.recyclerViewChapters

	override fun onCreateViewBinding(
		inflater: LayoutInflater,
		container: ViewGroup?,
	) = FragmentChaptersBinding.inflate(inflater, container, false)

	override fun onViewBindingCreated(
		binding: FragmentChaptersBinding,
		savedInstanceState: Bundle?,
	) {
		super.onViewBindingCreated(binding, savedInstanceState)
		val isClassic = activity is org.draken.usagi.details.ui.DetailsClassicActivity
		val isInline = parentFragment == null
		chaptersAdapter = ChaptersAdapter(this)
		selectionController =
			ListSelectionController(
				appCompatDelegate = checkNotNull(findAppCompatDelegate()),
				decoration = ChaptersSelectionDecoration(binding.root.context),
				registryOwner = this,
				callback = ChaptersSelectionCallback(viewModel, router, binding.recyclerViewChapters),
			)
		viewModel.isChaptersInGridView.observe(viewLifecycleOwner) { chaptersInGridView ->
			binding.recyclerViewChapters.layoutManager =
				if (chaptersInGridView) {
					GridLayoutManager(context, ChapterGridSpanHelper.getSpanCount(binding.recyclerViewChapters)).apply {
						spanSizeLookup = ChapterGridSpanHelper.SpanSizeLookup(binding.recyclerViewChapters)
					}
				} else {
					LinearLayoutManager(context)
				}
		}
		if (isInline) {
			binding.root.layoutParams =
				(binding.root.layoutParams ?: ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)).apply {
					height = ViewGroup.LayoutParams.WRAP_CONTENT
				}
			(binding.recyclerViewChapters.layoutParams as? android.widget.RelativeLayout.LayoutParams)?.apply {
				height = ViewGroup.LayoutParams.WRAP_CONTENT
				removeRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM)
			}
			val list = binding.recyclerViewChapters
			list.maxHeight = resources.displayMetrics.heightPixels
			activity?.findViewById<View>(R.id.scrollView)?.addOnLayoutChangeListener { page, _, _, _, _, _, _, _, _ ->
				list.post { list.maxHeight = page.height - page.paddingTop - page.paddingBottom }
			}
		}
		with(binding.recyclerViewChapters) {
			addItemDecoration(TypedListSpacingDecoration(context, true))
			checkNotNull(selectionController).attachToRecyclerView(this)
			setHasFixedSize(!isInline)
			PagerNestedScrollHelper(this).bind(viewLifecycleOwner)
			adapter = chaptersAdapter
			ChapterGridSpanHelper.attach(this)
		}
		if (isClassic) {
			binding.scrollViewFilter.isGone = true
		} else {
			binding.chipsFilter.onChipClickListener = this
			viewModel.quickFilter.observe(viewLifecycleOwner, this::onFilterChanged)
		}
		viewModel.isLoading.observe(viewLifecycleOwner, this::onLoadingStateChanged)
		viewModel.chapters
			.map { it.withVolumeHeaders(requireContext()) }
			.flowOn(Dispatchers.Default)
			.observe(viewLifecycleOwner, this::onChaptersChanged)
		viewModel.emptyReason.observe(viewLifecycleOwner) {
			binding.textViewHolder.setTextAndVisible(it?.msgResId ?: 0)
		}
	}

	override fun onDestroyView() {
		chaptersAdapter = null
		selectionController = null
		super.onDestroyView()
	}

	override fun onItemClick(
		item: ChapterListItem,
		view: View,
	) {
		if (selectionController?.onItemClick(item.chapter.id) == true) {
			return
		}
		val listener = findParentCallback(ReaderNavigationCallback::class.java)
		if (listener != null && listener.onChapterSelected(item.chapter)) {
			dismissParentDialog()
		} else {
			router.openReader(
				ReaderIntent
					.Builder(view.context)
					.manga(viewModel.getMangaOrNull() ?: return)
					.state(ReaderState(item.chapter.id, 0, 0))
					.chapter(
						viewModel.chapters.value
							.map { it.chapter.id }
							.toLongArray(),
					).build(),
			)
		}
	}

	override fun onItemLongClick(
		item: ChapterListItem,
		view: View,
	): Boolean = selectionController?.onItemLongClick(view, item.chapter.id) == true

	override fun onItemContextClick(
		item: ChapterListItem,
		view: View,
	): Boolean = selectionController?.onItemContextClick(view, item.chapter.id) == true

	override fun onChipClick(
		chip: Chip,
		data: Any?,
	) {
		if (data !is ListFilterOption.Branch) return
		viewModel.setSelectedBranch(data.titleText)
	}

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		viewBinding?.run {
			val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
			recyclerViewChapters.updatePadding(
				left = bars.left,
				right = bars.right,
				bottom = bars.bottom,
			)
			chipsFilter.updatePadding(
				left = bars.left,
				right = bars.right,
			)
		}
		return WindowInsetsCompat.CONSUMED
	}

	private fun onChaptersChanged(list: List<ListModel>) {
		val adapter = chaptersAdapter ?: return
		val isReversed = viewModel.isChaptersReversed.value
		val isOrderChanged = isReversed != isListReversed
		isListReversed = isReversed
		if (adapter.itemCount == 0) {
			val position = list.indexOfFirst { it is ChapterListItem && it.isCurrent } - 1
			if (position > 0) {
				val offset = (resources.getDimensionPixelSize(R.dimen.chapter_list_item_height) * 0.6).roundToInt()
				adapter.setItems(
					list,
					RecyclerViewScrollCallback(requireViewBinding().recyclerViewChapters, position, offset),
				)
			} else {
				adapter.items = list
			}
		} else if (isOrderChanged && parentFragment == null) {
			adapter.setItems(list, RecyclerViewScrollCallback(requireViewBinding().recyclerViewChapters, 0, 0))
		} else {
			adapter.items = list
		}
	}

	private fun onFilterChanged(list: List<ChipsView.ChipModel>) {
		viewBinding?.chipsFilter?.run {
			setChips(list)
			isGone = list.isEmpty()
		}
	}

	private fun onLoadingStateChanged(isLoading: Boolean) {
		requireViewBinding().progressBar.isVisible = isLoading
	}
}
