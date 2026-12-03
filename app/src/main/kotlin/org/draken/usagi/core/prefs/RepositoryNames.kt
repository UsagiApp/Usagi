package org.draken.usagi.core.prefs

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import org.draken.tsukimix.core.parser.external.ExtensionProvider
import javax.inject.Inject
import javax.inject.Singleton

/**
 * User-defined names for external extension repositories.
 *
 * Kept separately from TsukiMix's own storage: loading a repository catalog writes
 * the name declared in its index into TsukiMix preferences, which would otherwise
 * overwrite a name set by the user.
 */
@Singleton
class RepositoryNames
	@Inject
	constructor(
		@ApplicationContext private val context: Context,
		private val catalogProvider: ExtensionProvider,
	) {
		private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

		fun customName(url: String): String? {
			val raw = url.trim().removeSuffix("/")
			if (raw.isBlank()) return null
			keysFor(raw).firstNotNullOfOrNull { prefs.getString(it, null)?.takeIf { name -> name.isNotBlank() } }?.let {
				return it
			}
			val canonical = catalogProvider.canonicalKey(raw)
			val entry =
				prefs.all.entries.firstOrNull { (key, value) ->
					value is String && value.isNotBlank() && catalogProvider.canonicalKey(key) == canonical
				}
			return entry?.value as? String
		}

		fun resolve(url: String): String? = customName(url) ?: catalogProvider.repositoryName(url)

		fun set(
			url: String,
			name: String?,
		) {
			val raw = url.trim().removeSuffix("/")
			if (raw.isBlank()) return
			val value = name?.trim()?.takeIf { it.isNotBlank() }
			prefs.edit {
				keysFor(raw).forEach { key ->
					if (value == null) {
						remove(key)
					} else {
						putString(key, value)
					}
				}
			}
			catalogProvider.setRepositoryName(raw, value)
		}

		fun remove(url: String) = set(url, null)

		private fun keysFor(url: String): Set<String> =
			buildSet {
				add(url)
				catalogProvider.normalizeUrl(url)?.let { add(it) }
				add(catalogProvider.canonicalKey(url))
			}

		private companion object {
			const val PREFS_NAME = "usagi_repository_names"
		}
	}
