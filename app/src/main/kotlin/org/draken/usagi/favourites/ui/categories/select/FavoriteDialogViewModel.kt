package org.draken.usagi.favourites.ui.categories.select

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.google.android.material.checkbox.MaterialCheckBox
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.draken.usagi.alternatives.domain.MigrateUseCase
import org.draken.usagi.core.db.MangaDatabase
import org.draken.usagi.core.model.FavouriteCategory
import org.draken.usagi.core.model.ids
import org.draken.usagi.core.model.parcelable.ParcelableManga
import org.draken.usagi.core.nav.AppRouter
import org.draken.usagi.core.prefs.AppSettings
import org.draken.usagi.core.prefs.observeAsFlow
import org.draken.usagi.core.ui.BaseViewModel
import org.draken.usagi.core.util.ext.MutableEventFlow
import org.draken.usagi.core.util.ext.call
import org.draken.usagi.core.util.ext.require
import org.draken.usagi.favourites.domain.FavouritesRepository
import org.draken.usagi.favourites.ui.categories.select.model.FavoriteSelectionAction
import org.draken.usagi.favourites.ui.categories.select.model.MangaCategoryItem
import org.draken.usagi.favourites.ui.categories.select.model.buildFavoriteSelectionItems
import org.draken.usagi.list.ui.model.ListModel
import org.draken.usagi.list.ui.model.LoadingState
import tsuki.model.Manga
import tsuki.util.runCatchingCancellable
import javax.inject.Inject

@HiltViewModel
class FavoriteDialogViewModel
	@Inject
	constructor(
		savedStateHandle: SavedStateHandle,
		private val favouritesRepository: FavouritesRepository,
		settings: AppSettings,
		private val migrator: MigrateUseCase,
		private val db: MangaDatabase,
	) : BaseViewModel() {
		val manga =
			savedStateHandle.require<List<ParcelableManga>>(AppRouter.KEY_MANGA_LIST).map {
				it.manga
			}

		val onDuplicate = MutableEventFlow<Pair<Manga, MangaCategoryItem>>()
		val onMigrated = MutableEventFlow<Manga>()
		private val refreshTrigger = MutableStateFlow(Any())
		private val checkMap = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
		val content =
			combine(
				favouritesRepository.observeCategories(),
				refreshTrigger,
				settings.observeAsFlow(AppSettings.KEY_TRACKER_ENABLED) { isTrackerEnabled },
				checkMap,
			) { categories, _, tracker, map -> mapList(categories, tracker, map) }
				.withErrorHandling()
				.stateIn(viewModelScope + Dispatchers.Default, SharingStarted.Eagerly, listOf(LoadingState))

		fun setChecked(
			item: MangaCategoryItem,
			isChecked: Boolean,
			force: Boolean = false,
		) {
			val categoryId = item.target.id
			checkMap.value += categoryId to isChecked
			launchJob(Dispatchers.Default) {
				if (isChecked && !force) {
					manga.firstOrNull()?.let { findDuplicate(it, categoryId) }?.let { dup ->
						checkMap.value -= categoryId
						return@launchJob onDuplicate.call(dup to item)
					}
				}
				when (val action = item.actionFor(isChecked)) {
					FavoriteSelectionAction.AddToFavorites -> favouritesRepository.addToFavourites(manga)
					FavoriteSelectionAction.RemoveFromFavorites -> favouritesRepository.removeFromFavourites(manga.ids())
					is FavoriteSelectionAction.AddToCategory -> favouritesRepository.addToCategory(action.categoryId, manga)
					is FavoriteSelectionAction.RemoveFromCategory -> favouritesRepository.removeFromCategory(action.categoryId, manga.ids())
				}
				checkMap.value -= categoryId
				refreshTrigger.value = Any()
			}
		}

		fun migrate(dup: Manga) =
			launchJob(Dispatchers.Default) {
				manga.firstOrNull()?.let { runCatchingCancellable { migrator(it, dup) } }
				onMigrated.call(dup)
			}

		private suspend fun findDuplicate(
			m: Manga,
			categoryId: Long,
		): Manga? {
			val norm: (String) -> String = { s -> s.filter { it.isLetterOrDigit() }.lowercase() }
			val titles = (m.altTitles + m.title).map(norm).filterTo(HashSet()) { it.isNotEmpty() }
			val favourites = favouritesRepository.getManga(categoryId)
			val scrobblingDao = db.getScrobblingDao()
			return scrobblingDao
				.find(m.id)
				.firstNotNullOfOrNull { scrobblingDao.findMangaId(it.scrobbler, it.targetId, m.id) }
				?.let { id -> favourites.find { it.id == id } }
				?: favourites.find { f -> f.id != m.id && (f.altTitles + f.title).any { norm(it) in titles } }
		}

		private suspend fun mapList(
			categories: List<FavouriteCategory>,
			tracker: Boolean,
			map: Map<Long, Boolean>,
		): List<ListModel> {
			var globalMembershipCount = 0
			val categoryMembershipCounts = categories.associate { it.id to 0 }.toMutableMap()
			for (m in manga) {
				if (favouritesRepository.isFavorite(m.id)) {
					globalMembershipCount++
				}
				favouritesRepository.getCategoriesIds(m.id).forEach { id ->
					categoryMembershipCounts.computeIfPresent(id) { _, count -> count + 1 }
				}
			}
			return buildFavoriteSelectionItems(
				categories = categories,
				globalMembershipCount = globalMembershipCount,
				categoryMembershipCounts = categoryMembershipCounts,
				mangaCount = manga.size,
				isTrackerEnabled = tracker,
			).map { item ->
				when (map[item.target.id]) {
					true -> item.copy(checkedState = MaterialCheckBox.STATE_CHECKED)
					false -> item.copy(checkedState = MaterialCheckBox.STATE_UNCHECKED)
					null -> item
				}
			}
		}
	}
