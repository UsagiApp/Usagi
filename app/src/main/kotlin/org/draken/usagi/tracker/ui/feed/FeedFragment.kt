package org.draken.usagi.tracker.ui.feed

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.view.ActionMode
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import coil3.ImageLoader
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.drop
import org.draken.usagi.R
import org.draken.usagi.core.exceptions.resolve.SnackbarErrorObserver
import org.draken.usagi.core.nav.router
import org.draken.usagi.core.ui.BaseFragment
import org.draken.usagi.core.ui.list.ListSelectionController
import org.draken.usagi.core.ui.list.OnListItemClickListener
import org.draken.usagi.core.ui.list.PaginationScrollListener
import org.draken.usagi.core.ui.list.RecyclerScrollKeeper
import org.draken.usagi.core.ui.util.MenuInvalidator
import org.draken.usagi.core.ui.util.RecyclerViewOwner
import org.draken.usagi.core.ui.util.ReversibleActionObserver
import org.draken.usagi.core.ui.widgets.TipView
import org.draken.usagi.core.util.ext.addMenuProvider
import org.draken.usagi.core.util.ext.consumeAll
import org.draken.usagi.core.util.ext.findAppCompatDelegate
import org.draken.usagi.core.util.ext.observe
import org.draken.usagi.core.util.ext.observeEvent
import org.draken.usagi.databinding.FragmentListBinding
import org.draken.usagi.list.domain.ListFilterOption
import org.draken.usagi.list.ui.adapter.MangaListListener
import org.draken.usagi.list.ui.adapter.TypedListSpacingDecoration
import org.draken.usagi.list.ui.model.ListHeader
import org.draken.usagi.list.ui.model.MangaListModel
import org.draken.usagi.list.ui.size.StaticItemSizeResolver
import org.draken.usagi.tracker.ui.feed.adapter.FeedAdapter
import org.draken.usagi.tracker.ui.feed.adapter.FeedSelectionDecoration
import org.draken.usagi.tracker.ui.feed.model.FeedItem
import tsuki.model.Manga
import tsuki.model.MangaTag
import javax.inject.Inject

@AndroidEntryPoint
class FeedFragment :
	BaseFragment<FragmentListBinding>(),
	PaginationScrollListener.Callback,
	RecyclerViewOwner,
	MangaListListener,
	SwipeRefreshLayout.OnRefreshListener,
	ListSelectionController.Callback {
	@Inject
	lateinit var coil: ImageLoader

	private val viewModel by viewModels<FeedViewModel>()
	private var feedAdapter: FeedAdapter? = null
	private var selectionController: ListSelectionController? = null

	override val recyclerView: RecyclerView?
		get() = viewBinding?.recyclerView

	override fun onCreateViewBinding(
		inflater: LayoutInflater,
		container: ViewGroup?,
	) = FragmentListBinding.inflate(inflater, container, false)

	override fun onViewBindingCreated(
		binding: FragmentListBinding,
		savedInstanceState: Bundle?,
	) {
		super.onViewBindingCreated(binding, savedInstanceState)
		val sizeResolver = StaticItemSizeResolver(resources.getDimensionPixelSize(R.dimen.smaller_grid_width))
		feedAdapter =
			FeedAdapter(
				listener = this,
				sizeResolver = sizeResolver,
				feedClickListener =
					object : OnListItemClickListener<FeedItem> {
						override fun onItemClick(
							item: FeedItem,
							view: View,
						) {
							if (selectionController?.onItemClick(item.id) == true) {
								return
							}
							viewModel.onItemClick(item)
							router.openDetails(item.toMangaWithOverride())
						}

						override fun onItemLongClick(
							item: FeedItem,
							view: View,
						): Boolean = selectionController?.onItemLongClick(view, item.id) == true

						override fun onItemContextClick(
							item: FeedItem,
							view: View,
						): Boolean = selectionController?.onItemContextClick(view, item.id) == true
					},
			)
		selectionController =
			ListSelectionController(
				appCompatDelegate = checkNotNull(findAppCompatDelegate()),
				decoration = FeedSelectionDecoration(binding.root.context),
				registryOwner = this,
				callback = this,
			)
		with(binding.recyclerView) {
			val paddingVertical = resources.getDimensionPixelSize(R.dimen.list_spacing_normal)
			setPadding(0, paddingVertical, 0, paddingVertical)
			layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
			adapter = feedAdapter
			checkNotNull(selectionController).attachToRecyclerView(this)
			setHasFixedSize(true)
			addOnScrollListener(PaginationScrollListener(4, this@FeedFragment))
			addItemDecoration(TypedListSpacingDecoration(context, true))
			RecyclerScrollKeeper(this).attach()
		}
		binding.swipeRefreshLayout.setOnRefreshListener(this)
		addMenuProvider(FeedMenuProvider(binding.recyclerView, viewModel))

		viewModel.isHeaderEnabled.drop(1).observe(viewLifecycleOwner, MenuInvalidator(requireActivity()))
		viewModel.content.observe(viewLifecycleOwner, checkNotNull(feedAdapter))
		viewModel.onError.observeEvent(viewLifecycleOwner, SnackbarErrorObserver(binding.recyclerView, this))
		viewModel.onActionDone.observeEvent(viewLifecycleOwner, ReversibleActionObserver(binding.recyclerView))
		viewModel.isRunning.observe(viewLifecycleOwner, this::onIsTrackerRunningChanged)
	}

	override fun onDestroyView() {
		feedAdapter = null
		selectionController = null
		super.onDestroyView()
	}

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		val typeMask = WindowInsetsCompat.Type.systemBars()
		val barsInsets = insets.getInsets(typeMask)
		val paddingVertical = resources.getDimensionPixelSize(R.dimen.list_spacing_normal)
		viewBinding?.recyclerView?.setPadding(
			left = barsInsets.left,
			top = paddingVertical,
			right = barsInsets.right,
			bottom = barsInsets.bottom + paddingVertical,
		)
		return insets.consumeAll(typeMask)
	}

	override fun onRefresh() {
		viewModel.update()
	}

	override fun onFilterOptionClick(option: ListFilterOption) {
		selectionController?.clear()
		viewModel.toggleFilterOption(option)
	}

	override fun onRetryClick(error: Throwable) = Unit

	override fun onFilterClick(view: View?) = Unit

	override fun onEmptyActionClick() = Unit

	override fun onPrimaryButtonClick(tipView: TipView) = Unit

	override fun onSecondaryButtonClick(tipView: TipView) = Unit

	override fun onListHeaderClick(
		item: ListHeader,
		view: View,
	) {
		router.openMangaUpdates()
	}

	private fun onIsTrackerRunningChanged(isRunning: Boolean) {
		requireViewBinding().swipeRefreshLayout.isRefreshing = isRunning
	}

	override fun onScrolledToEnd() {
		viewModel.requestMoreItems()
	}

	override fun onItemClick(
		item: MangaListModel,
		view: View,
	) {
		router.openDetails(item.toMangaWithOverride())
	}

	override fun onReadClick(
		manga: Manga,
		view: View,
	) = Unit

	override fun onTagClick(
		manga: Manga,
		tag: MangaTag,
		view: View,
	) = Unit

	override fun onSelectionChanged(
		controller: ListSelectionController,
		count: Int,
	) {
		viewBinding?.recyclerView?.invalidateItemDecorations()
	}

	override fun onCreateActionMode(
		controller: ListSelectionController,
		menuInflater: MenuInflater,
		menu: Menu,
	): Boolean {
		menuInflater.inflate(R.menu.mode_feed, menu)
		return menu.hasVisibleItems()
	}

	override fun onActionItemClicked(
		controller: ListSelectionController,
		mode: ActionMode?,
		item: MenuItem,
	): Boolean =
		when (item.itemId) {
			R.id.action_mark_as_read -> {
				viewModel.markAsRead(controller.snapshot())
				mode?.finish()
				true
			}

			R.id.action_unfollow -> {
				val items = collectSelectedFeedItems().distinctBy { it.manga.id }
				if (items.isNotEmpty()) {
					showUnfollowConfirmDialog(requireContext(), items) {
						viewModel.unfollow(items.mapTo(HashSet()) { it.manga.id })
						mode?.finish()
					}
				}
				true
			}

			R.id.action_select_all -> {
				val ids =
					feedAdapter
						?.items
						?.filterIsInstance<FeedItem>()
						?.map { it.id }
						.orEmpty()
				selectionController?.addAll(ids)
				true
			}

			else -> {
				false
			}
		}

	private fun collectSelectedFeedItems(): List<FeedItem> {
		val checkedIds = selectionController?.peekCheckedIds() ?: return emptyList()
		return feedAdapter
			?.items
			?.filterIsInstance<FeedItem>()
			?.filter { it.id in checkedIds }
			.orEmpty()
	}
}
