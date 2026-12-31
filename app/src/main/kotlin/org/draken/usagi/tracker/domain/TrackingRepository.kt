package org.draken.usagi.tracker.domain

import androidx.annotation.VisibleForTesting
import androidx.room.withTransaction
import dagger.Reusable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import org.draken.usagi.core.db.MangaDatabase
import org.draken.usagi.core.db.entity.toManga
import org.draken.usagi.core.db.entity.toMangaTags
import org.draken.usagi.core.prefs.AppSettings
import org.draken.usagi.core.ui.util.ReversibleHandle
import org.draken.usagi.core.util.ext.mapItems
import org.draken.usagi.core.util.ext.toInstantOrNull
import org.draken.usagi.details.domain.ProgressUpdateUseCase
import org.draken.usagi.favourites.domain.FavouritesRepository
import org.draken.usagi.list.domain.ListFilterOption
import org.draken.usagi.tracker.data.TrackEntity
import org.draken.usagi.tracker.data.TrackLogEntity
import org.draken.usagi.tracker.data.toTrackingLogItem
import org.draken.usagi.tracker.domain.model.MangaTracking
import org.draken.usagi.tracker.domain.model.MangaUpdates
import org.draken.usagi.tracker.domain.model.TrackingLogItem
import tsuki.model.Manga
import tsuki.util.ifZero
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

private const val NO_ID = 0L
private const val MAX_LOG_SIZE = 120

@Reusable
class TrackingRepository
	@Inject
	constructor(
		private val db: MangaDatabase,
		private val settings: AppSettings,
		private val progressUpdateUseCase: ProgressUpdateUseCase,
		private val favouritesRepository: FavouritesRepository,
	) {
		private var isGcCalled = AtomicBoolean(false)

		suspend fun getNewChaptersCount(mangaId: Long): Int = db.getTracksDao().findNewChapters(mangaId)

		fun observeNewChaptersCount(mangaId: Long): Flow<Int> = db.getTracksDao().observeNewChapters(mangaId)

		@Deprecated("")
		fun observeUpdatedMangaCount(): Flow<Int> =
			db
				.getTracksDao()
				.observeUpdateMangaCount()
				.onStart { gcIfNotCalled() }

		fun observeUnreadUpdatesCount(): Flow<Int> = db.getTrackLogsDao().observeUnreadCount()

		fun observeUpdatedManga(
			limit: Int,
			filterOptions: Set<ListFilterOption>,
		): Flow<List<MangaTracking>> =
			db
				.getTracksDao()
				.observeUpdatedManga(limit, filterOptions)
				.mapItems {
					MangaTracking(
						manga = it.manga.toManga(it.tags.toMangaTags(), null),
						lastChapterId = it.track.lastChapterId,
						lastCheck = it.track.lastCheckTime.toInstantOrNull(),
						lastChapterDate = it.track.lastChapterDate.toInstantOrNull(),
						newChapters = it.track.newChapters,
					)
				}.distinctUntilChanged()
				.onStart { gcIfNotCalled() }

		suspend fun getTracks(
			offset: Int,
			limit: Int,
		): List<MangaTracking> =
			db.getTracksDao().findAll(offset = offset, limit = limit).map {
				MangaTracking(
					manga = it.manga.toManga(emptySet(), null),
					lastChapterId = it.track.lastChapterId,
					lastCheck = it.track.lastCheckTime.toInstantOrNull(),
					lastChapterDate = it.track.lastChapterDate.toInstantOrNull(),
					newChapters = it.track.newChapters,
				)
			}

		@Deprecated("")
		suspend fun getTrack(manga: Manga): MangaTracking =
			getTrackOrNull(manga) ?: MangaTracking(
				manga = manga,
				lastChapterId = NO_ID,
				lastCheck = null,
				lastChapterDate = null,
				newChapters = 0,
			)

		suspend fun getTrackOrNull(manga: Manga): MangaTracking? {
			val track = db.getTracksDao().find(manga.id) ?: return null
			return MangaTracking(
				manga = manga,
				lastChapterId = track.lastChapterId,
				lastCheck = track.lastCheckTime.toInstantOrNull(),
				lastChapterDate = track.lastChapterDate.toInstantOrNull(),
				newChapters = track.newChapters,
			)
		}

		@VisibleForTesting
		@Suppress("unused")
		suspend fun deleteTrack(mangaId: Long) {
			db.getTracksDao().delete(mangaId)
		}

		fun observeTrackingLog(
			limit: Int,
			filterOptions: Set<ListFilterOption>,
		): Flow<List<TrackingLogItem>> =
			db
				.getTrackLogsDao()
				.observeAll(limit, filterOptions)
				.mapItems { it.toTrackingLogItem() }
				.onStart { gcIfNotCalled() }

		suspend fun getLogsCount() = db.getTrackLogsDao().count()

		suspend fun clearLogs() = db.getTrackLogsDao().clear()

		suspend fun clearCounters() = db.getTracksDao().clearCounters()

		suspend fun markAsRead(trackLogId: Long) = db.getTrackLogsDao().markAsRead(trackLogId)

		suspend fun markAsRead(trackLogIds: Collection<Long>) {
			if (trackLogIds.isNotEmpty()) {
				db.getTrackLogsDao().markAsRead(trackLogIds)
			}
		}

		suspend fun unfollow(mangaIds: Collection<Long>): ReversibleHandle {
			val ids = mangaIds.toSet()
			if (ids.isEmpty()) {
				return ReversibleHandle {}
			}
			val previousExcluded = settings.unfollowedMangaIds
			val tracks = db.getTracksDao().findAll(ids)
			val logs = db.getTrackLogsDao().findAll(ids)
			// one transaction: updateTracks() drops the exclusion for manga that are in tracked favourites
			val favouritesHandle =
				db.withTransaction {
					db.getTracksDao().deleteAll(ids)
					db.getTrackLogsDao().deleteByMangaIds(ids)
					favouritesRepository.removeFromFavourites(ids).also {
						settings.unfollowedMangaIds = previousExcluded + ids
					}
				}
			return ReversibleHandle {
				settings.unfollowedMangaIds = previousExcluded
				db.withTransaction {
					for (track in tracks) {
						db.getTracksDao().upsert(track)
					}
					for (log in logs) {
						db.getTrackLogsDao().insert(log)
					}
				}
				favouritesHandle.reverse()
			}
		}

		suspend fun gc() =
			db.withTransaction {
				db.getTracksDao().gc()
				db.getTrackLogsDao().run {
					gc()
					trim(MAX_LOG_SIZE)
				}
			}

		@Suppress("DEPRECATION")
		suspend fun saveUpdates(updates: MangaUpdates): Boolean {
			return db.withTransaction {
				val track = getOrCreateTrack(updates.manga.id)
				if (updates is MangaUpdates.Success && updates.isValid && updates.isNotEmpty()) {
					val chaptersText = updates.newChapters.joinToString("\n") { x -> x.name }
					if (db.getTrackLogsDao().findLast(updates.manga.id)?.chapters == chaptersText) {
						db.getTracksDao().upsert(
							track.copy(
								lastCheckTime = System.currentTimeMillis(),
								lastChapterId = updates.lastChapterId(),
								lastChapterDate = updates.lastChapterDate().ifZero { track.lastChapterDate },
								lastResult = TrackEntity.RESULT_NO_UPDATE,
							),
						)
						return@withTransaction false
					}
					progressUpdateUseCase(updates.manga)
					db.getTrackLogsDao().insert(
						TrackLogEntity(
							mangaId = updates.manga.id,
							chapters = chaptersText,
							createdAt = System.currentTimeMillis(),
							isUnread = true,
						),
					)
				}
				db.getTracksDao().upsert(track.mergeWith(updates))
				updates is MangaUpdates.Success && updates.isNotEmpty()
			}
		}

		suspend fun clearUpdates(ids: Collection<Long>) {
			when {
				ids.isEmpty() -> {
					return
				}

				ids.size == 1 -> {
					db.getTracksDao().clearCounter(ids.single())
				}

				else -> {
					db.withTransaction {
						for (id in ids) {
							db.getTracksDao().clearCounter(id)
						}
					}
				}
			}
		}

		suspend fun mergeWith(tracking: MangaTracking) {
			val entity =
				TrackEntity(
					mangaId = tracking.manga.id,
					lastChapterId = tracking.lastChapterId,
					newChapters = tracking.newChapters,
					lastCheckTime = tracking.lastCheck?.toEpochMilli() ?: 0L,
					lastChapterDate = tracking.lastChapterDate?.toEpochMilli() ?: 0L,
					lastResult = TrackEntity.RESULT_EXTERNAL_MODIFICATION,
					lastError = null,
				)
			db.getTracksDao().upsert(entity)
		}

		suspend fun getCategoriesCount(): IntArray {
			val categories = db.getFavouriteCategoriesDao().findAll()
			return intArrayOf(
				categories.count { it.track },
				categories.size,
			)
		}

		suspend fun updateTracks() =
			db.withTransaction {
				val favoritesIds = db.getFavouritesDao().findIdsWithTrack()
				val unfollowed = settings.unfollowedMangaIds
				// adding manga back to tracked favourites means following it again
				val excluded = unfollowed - favoritesIds.toSet()
				if (excluded.size != unfollowed.size) {
					settings.unfollowedMangaIds = excluded
				}
				val dao = db.getTracksDao()
				if (excluded.isNotEmpty()) {
					dao.deleteAll(excluded)
				}
				dao.gc()
				val ids = dao.findAllIds().toMutableSet()
				val size = ids.size
				// history
				if (AppSettings.TRACK_HISTORY in settings.trackSources) {
					val historyIds = db.getHistoryDao().findAllIds()
					for (mangaId in historyIds) {
						if (mangaId !in excluded && !ids.remove(mangaId)) {
							dao.upsert(TrackEntity.create(mangaId))
						}
					}
				}
				// favorites
				if (AppSettings.TRACK_FAVOURITES in settings.trackSources) {
					for (mangaId in favoritesIds) {
						if (!ids.remove(mangaId)) {
							dao.upsert(TrackEntity.create(mangaId))
						}
					}
				}
				// remove unused
				for (mangaId in ids) {
					dao.delete(mangaId)
				}
				size - ids.size
			}

		private suspend fun getOrCreateTrack(mangaId: Long): TrackEntity = db.getTracksDao().find(mangaId) ?: TrackEntity.create(mangaId)

		private fun TrackEntity.mergeWith(updates: MangaUpdates): TrackEntity =
			when (updates) {
				is MangaUpdates.Failure -> {
					TrackEntity(
						mangaId = mangaId,
						lastChapterId = lastChapterId,
						newChapters = newChapters,
						lastCheckTime = System.currentTimeMillis(),
						lastChapterDate = lastChapterDate,
						lastResult = TrackEntity.RESULT_FAILED,
						lastError = updates.error?.toString(),
					)
				}

				is MangaUpdates.Success -> {
					TrackEntity(
						mangaId = mangaId,
						lastChapterId = updates.lastChapterId(),
						newChapters = if (updates.isValid) newChapters + updates.newChapters.size else 0,
						lastCheckTime = System.currentTimeMillis(),
						lastChapterDate = updates.lastChapterDate().ifZero { lastChapterDate },
						lastResult = if (updates.isNotEmpty()) TrackEntity.RESULT_HAS_UPDATE else TrackEntity.RESULT_NO_UPDATE,
						lastError = null,
					)
				}
			}

		private suspend fun gcIfNotCalled() {
			if (isGcCalled.compareAndSet(false, true)) {
				gc()
			}
		}
	}
