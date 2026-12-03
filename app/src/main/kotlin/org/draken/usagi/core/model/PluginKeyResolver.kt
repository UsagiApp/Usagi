package org.draken.usagi.core.model

import androidx.room.withTransaction
import org.draken.usagi.core.db.MangaDatabase
import org.draken.usagi.filter.data.SavedFiltersRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PluginKeyResolver
	@Inject
	constructor() {
		fun uniqueLegacyShortToCompound(): Map<String, String> {
			val sources = MangaSourceRegistry.snapshot.sources
			if (sources.isEmpty()) return emptyMap()
			val plugins = sources.filterIsInstance<PluginMangaSource>()
			val byShort = plugins.groupBy { it.sourceName }
			val out = LinkedHashMap<String, String>()
			for ((short, list) in byShort) {
				if (list.size != 1) continue
				if (':' in short) continue
				val compound = list.single().name
				if (compound != short) out[short] = compound
			}
			return out
		}

		suspend fun normalize(
			database: MangaDatabase,
			savedFiltersRepository: SavedFiltersRepository,
		) {
			val map = uniqueLegacyShortToCompound()
			if (map.isEmpty()) return
			database.withTransaction {
				for ((short, compound) in map) {
					database.getSourcesDao().mergeSourceKeys(short, compound)
					database.getMangaDao().rewriteStoredSourceKey(short, compound)
					database.getChaptersDao().rewriteStoredSourceKey(short, compound)
				}
			}
			for ((short, compound) in map) {
				savedFiltersRepository.remapFiltersStorageKey(short, compound)
			}
		}

		/** Migrates stored keys after a native plugin file is renamed. */
		suspend fun renamePluginJarKeys(
			database: MangaDatabase,
			savedFiltersRepository: SavedFiltersRepository,
			oldJarName: String,
			newJarName: String,
		) {
			if (oldJarName == newJarName) return
			val sourceNames =
				MangaSourceRegistry.snapshot.sources
					.filterIsInstance<PluginMangaSource>()
					.filter { it.jarName == newJarName }
					.map { it.sourceName }
					.toSet()
			if (sourceNames.isEmpty()) return
			val keys = sourceNames.map { "${oldJarName}:${it}" to "${newJarName}:${it}" }
			database.withTransaction {
				for ((oldKey, newKey) in keys) {
					database.getSourcesDao().mergeSourceKeys(oldKey, newKey)
					database.getMangaDao().rewriteStoredSourceKey(oldKey, newKey)
					database.getChaptersDao().rewriteStoredSourceKey(oldKey, newKey)
				}
			}
			for ((oldKey, newKey) in keys) {
				savedFiltersRepository.remapFiltersStorageKey(oldKey, newKey)
			}
		}
	}
