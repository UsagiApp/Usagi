package org.draken.usagi.core.network.webview.adblock

import android.content.Context
import android.util.Log
import android.webkit.WebResourceResponse
import androidx.annotation.WorkerThread
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.sink
import org.draken.usagi.BuildConfig
import org.draken.usagi.core.network.BaseHttpClient
import org.draken.usagi.core.prefs.AppSettings
import org.draken.usagi.core.util.ext.printStackTraceDebug
import tsuki.util.await
import tsuki.util.runCatchingCancellable
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ad blocking for the built-in browser, using the rulesets uBlock Origin Lite compiles from its default filter lists
 * (https://github.com/uBlockOrigin/uBOL-home, GPL-3.0). The rulesets are downloaded by [Updater]; nothing is bundled.
 *
 * - Requests are matched against the declarativeNetRequest rules, as Chrome would ([DnrEngine]).
 * - Navigations to known pop-up/ad targets and to the sites of uBOL's strict blocking lists are cancelled.
 * - Ad elements are hidden with uBOL's generic and site-specific selectors ([cosmeticScript]).
 */
@Singleton
class AdBlock
	@Inject
	constructor(
		@ApplicationContext private val context: Context,
		private val settings: AppSettings,
	) {
		@Volatile
		private var filters: Filters? = null
		private val lock = Any()

		val isEnabled: Boolean
			get() = settings.isAdBlockEnabled

		val hasRulesets: Boolean
			get() = idsFile(context).exists()

		/** Loaded filters, loading them first if needed (slow: call off the main thread). */
		@WorkerThread
		fun load(): Filters? {
			if (!isEnabled) return null
			filters?.let { return it }
			synchronized(lock) {
				filters?.let { return it }
				return loadFilters().also { filters = it }
			}
		}

		/** Loaded filters, or null if they are not loaded yet. Never blocks. */
		fun loadedOrNull(): Filters? = if (isEnabled) filters else null

		fun invalidate() {
			filters = null
		}

		/**
		 * What to answer a sub-resource request with: null to let it load, an empty response to block it,
		 * or a stand-in resource for a redirect rule.
		 */
		@WorkerThread
		fun interceptRequest(
			url: String,
			pageUrl: String?,
			accept: String?,
			method: String,
		): WebResourceResponse? {
			if (!url.startsWith("http")) return null
			val f = load() ?: return null
			val request = AdRequest.create(url, pageUrl, ResourceType.guess(url, accept), method) ?: return null
			val rule = f.engine.match(request) ?: return null
			return when (rule.action) {
				DnrRule.Action.ALLOW -> {
					null
				}

				DnrRule.Action.BLOCK -> {
					log { "Blocked $url (rule ${rule.id}, type ${request.type})" }
					emptyResponse()
				}

				DnrRule.Action.REDIRECT -> {
					log { "Redirected $url to ${rule.redirectPath} (rule ${rule.id}, type ${request.type})" }
					resourceResponse(rule.redirectPath)
				}
			}
		}

		/**
		 * True if the page should not navigate to [url]: a known pop-up or ad target, or a page the rules block.
		 * Navigations within the same site are never blocked. Never blocks the calling thread: before the filters
		 * are loaded, every navigation is allowed.
		 */
		fun shouldBlockNavigation(
			url: String,
			pageUrl: String?,
		): Boolean {
			val f = loadedOrNull() ?: return false
			val request = AdRequest.create(url, pageUrl, ResourceType.MAIN_FRAME) ?: return false
			if (request.isThirdParty != true) return false
			if (f.popup.shouldBlock(url, request.host)) {
				log { "Blocked navigation to $url (pop-up list)" }
				return true
			}
			f.strictBlock.match(request)?.let {
				log { "Blocked navigation to $url (strict blocking, rule ${it.id})" }
				return true
			}
			val rule = f.engine.match(request)
			if (rule != null && rule.action != DnrRule.Action.ALLOW) {
				log { "Blocked navigation to $url (rule ${rule.id})" }
				return true
			}
			return false
		}

		/** A script that hides ad elements on [pageUrl], or null if there is nothing to hide or filters are not loaded. */
		fun cosmeticScript(pageUrl: String): String? {
			val f = loadedOrNull() ?: return null
			val host = pageUrl.toHttpUrlOrNull()?.host ?: return null
			return f.cosmeticScript(host)
		}

		@WorkerThread
		private fun loadFilters(): Filters? =
			runCatchingCancellable {
				val dir = rulesetDir(context)
				val ids = idsFile(context).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: return@runCatchingCancellable null
				val rules = ArrayList<DnrRule>()
				val strictRules = ArrayList<DnrRule>()
				val specific = ArrayList<SpecificCosmetics>()
				val generic = ArrayList<GenericCosmetics>()
				val popups = ArrayList<JsonObject>()
				for (id in ids) {
					for (kind in arrayOf(KIND_MAIN, KIND_REGEX)) {
						val file = File(dir, fileName(kind, id))
						if (file.exists()) rules += DnrEngine.parseRules(Json.parseToJsonElement(file.readText()) as JsonArray)
					}
					File(dir, fileName(KIND_STRICT, id)).takeIf { it.exists() }?.let {
						strictRules += DnrEngine.parseRules(Json.parseToJsonElement(it.readText()) as JsonArray, strictBlock = true)
					}
					File(dir, fileName(KIND_SPECIFIC, id)).takeIf { it.exists() }?.let {
						specific += SpecificCosmetics.parse(Json.parseToJsonElement(it.readText()) as JsonObject)
					}
					File(dir, fileName(KIND_GENERIC, id)).takeIf { it.exists() }?.let {
						generic += GenericCosmetics.parse(it.readText())
					}
					File(dir, fileName(KIND_POPUP, id)).takeIf { it.exists() }?.let {
						PopupFilter.parseDetails(it.readText())?.let(popups::add)
					}
				}
				val template =
					context.assets
						.open(COSMETIC_SCRIPT)
						.bufferedReader()
						.use { it.readText() }
				Filters(
					engine = DnrEngine(rules),
					strictBlock = DnrEngine(strictRules),
					specific = specific,
					generic = generic,
					popup = PopupFilter.merge(popups),
					scriptTemplate = template.substringAfter("(function").let { "(function$it" }.trim(),
				).also { log { "Loaded ${it.engine.size} rules and ${it.strictBlock.size} strict-blocking rules from ${ids.size} rulesets" } }
			}.onFailure { e ->
				e.printStackTraceDebug()
			}.getOrNull()

		private fun resourceResponse(path: String?): WebResourceResponse {
			val name = path?.substringAfterLast('/')
			val file = name?.let { File(resourceDir(context), it) }?.takeIf { it.exists() }
			val mime = name?.let(::mimeType) ?: "text/plain"
			return if (file != null) {
				WebResourceResponse(mime, "utf-8", file.inputStream())
			} else {
				WebResourceResponse(mime, "utf-8", ByteArrayInputStream(byteArrayOf()))
			}
		}

		class Filters(
			val engine: DnrEngine,
			/** Navigations to these sites are blocked (uBOL's "strict blocking", on by default in uBOL for Chromium). */
			val strictBlock: DnrEngine,
			private val specific: List<SpecificCosmetics>,
			private val generic: List<GenericCosmetics>,
			val popup: PopupFilter,
			private val scriptTemplate: String,
		) {
			private val key = "__usagi_" + UUID.randomUUID().toString().replace("-", "")

			private val lowlyJson: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
				val merged = HashMap<Int, String>()
				for (g in generic) {
					for ((hash, selectors) in g.lowly) {
						merged[hash] = merged[hash]?.let { "$it,\n$selectors" } ?: selectors
					}
				}
				buildJsonObject { merged.forEach { (k, v) -> put(k.toString(), v) } }.toString()
			}

			private val highly: String? by lazy(LazyThreadSafetyMode.PUBLICATION) {
				generic.mapNotNull { it.highly }.joinToString(",\n").ifEmpty { null }
			}

			fun cosmeticScript(host: String): String {
				val result = SpecificCosmetics.Result()
				specific.forEach { it.collect(host, result) }
				val exceptions = HashSet(result.exceptions)
				generic.forEach { it.collectExceptions(host, exceptions) }
				// Selectors starting with '{' are procedural filters, which need uBOL's procedural engine.
				val selectors = result.selectors.filter { !it.startsWith('{') }
				return buildString {
					append('(').append(scriptTemplate).append(")(")
					append(JsonPrimitive(key)).append(',')
					append(JsonArray(selectors.map { JsonPrimitive(it) })).append(',')
					append(highly?.let { JsonPrimitive(it) } ?: "null").append(',')
					append(lowlyJson).append(',')
					append(JsonArray(exceptions.map { JsonPrimitive(it) }))
					append(");")
				}
			}
		}

		class Updater
			@Inject
			constructor(
				@ApplicationContext private val context: Context,
				@BaseHttpClient private val okHttpClient: OkHttpClient,
				private val adBlock: AdBlock,
			) {
				/** Downloads uBOL's default rulesets and the stand-in resources their redirect rules use. */
				suspend fun updateList() {
					val dir = rulesetDir(context)
					val checked = File(dir, CHECKED_FILE)
					if (idsFile(context).exists() && System.currentTimeMillis() - checked.lastModified() < UPDATE_INTERVAL_MS) {
						return
					}
					var failed = false
					val ids = fetchDefaultIds() ?: idsFile(context).takeIf { it.exists() }?.readLines() ?: DEFAULT_IDS
					var changed = false
					val redirects = HashSet<String>()
					for (id in ids) {
						for (kind in KINDS) {
							val file = File(dir, fileName(kind, id))
							when (download("$BASE_URL/rulesets/${remotePath(kind, id)}", file)) {
								Download.CHANGED -> changed = true
								Download.FAILED -> failed = true
								Download.UNCHANGED -> Unit
							}
							if ((kind == KIND_MAIN || kind == KIND_REGEX) && file.exists()) {
								REDIRECT_PATH.findAll(file.readText()).forEach { redirects += it.groupValues[1] }
							}
						}
					}
					for (name in redirects) {
						if (name.contains('/') || name.startsWith('.')) continue
						if (download("$BASE_URL/web_accessible_resources/$name", File(resourceDir(context), name)) == Download.FAILED) {
							failed = true
						}
					}
					val idsFile = idsFile(context)
					val idsText = ids.joinToString("\n")
					if (!idsFile.exists() || idsFile.readText() != idsText) {
						idsFile.writeText(idsText)
						changed = true
					}
					if (changed) adBlock.invalidate()
					if (!failed) {
						// Check again in a day; after a failure, at the next start.
						checked.writeText("")
						checked.setLastModified(System.currentTimeMillis())
					}
				}

				/** The ids of the rulesets uBOL enables by default, from `ruleset-details.json`. */
				private suspend fun fetchDefaultIds(): List<String>? =
					runCatchingCancellable {
						val request =
							Request
								.Builder()
								.url("$BASE_URL/rulesets/ruleset-details.json")
								.get()
								.build()
						okHttpClient.newCall(request).await().use { response ->
							if (!response.isSuccessful) return@use null
							(Json.parseToJsonElement(response.body.string()) as JsonArray)
								.mapNotNull { item ->
									val o = item as? JsonObject ?: return@mapNotNull null
									val enabled = (o["enabled"] as? JsonPrimitive)?.booleanOrNull ?: false
									val id = (o["id"] as? JsonPrimitive)?.content
									if (enabled && id != null && ID_PATTERN.matches(id)) id else null
								}.takeIf { it.isNotEmpty() }
						}
					}.onFailure { it.printStackTraceDebug() }.getOrNull()

				/** Downloads [url] to [file] unless it is unchanged (ETag). */
				private suspend fun download(
					url: String,
					file: File,
				): Download {
					val etagFile = File(file.parentFile, file.name + ".etag")
					val builder = Request.Builder().url(url).get()
					if (file.exists() && etagFile.exists()) builder.header("If-None-Match", etagFile.readText())
					return runCatchingCancellable {
						okHttpClient.newCall(builder.build()).await().use { response ->
							when {
								response.code == HttpURLConnection.HTTP_NOT_MODIFIED -> {
									Download.UNCHANGED
								}

								response.code == HttpURLConnection.HTTP_NOT_FOUND -> {
									// This ruleset has no file of this kind.
									val existed = file.exists()
									file.delete()
									etagFile.delete()
									if (existed) Download.CHANGED else Download.UNCHANGED
								}

								response.isSuccessful -> {
									val tmp = File(file.parentFile, file.name + ".tmp")
									response.body.source().use { source -> tmp.sink().use { source.readAll(it) } }
									if (!tmp.renameTo(file)) {
										file.delete()
										tmp.renameTo(file)
									}
									response.header("ETag")?.let { etagFile.writeText(it) } ?: etagFile.delete()
									Download.CHANGED
								}

								else -> {
									Download.FAILED
								}
							}
						}
					}.onFailure { it.printStackTraceDebug() }.getOrDefault(Download.FAILED)
				}

				private enum class Download { CHANGED, UNCHANGED, FAILED }
			}

		private companion object {
			const val TAG = "AdBlock"
			const val BASE_URL = "https://raw.githubusercontent.com/uBlockOrigin/uBOL-home/main/chromium"
			const val COSMETIC_SCRIPT = "adblock/cosmetic.js"
			const val CHECKED_FILE = "last-check"
			const val UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000

			// uBOL's default rulesets (ruleset-details.json, "enabled": true), used if that file can't be read.
			val DEFAULT_IDS = listOf("ublock-filters", "easylist", "easyprivacy", "pgl", "ublock-badware", "urlhaus-full")
			val ID_PATTERN = Regex("[a-z0-9-]+")
			val REDIRECT_PATH = Regex(""""extensionPath"\s*:\s*"/web_accessible_resources/([^"]+)"""")

			const val KIND_MAIN = "main"
			const val KIND_REGEX = "regex"
			const val KIND_SPECIFIC = "specific"
			const val KIND_GENERIC = "generic"
			const val KIND_POPUP = "popup"
			const val KIND_STRICT = "strictblock"
			val KINDS = arrayOf(KIND_MAIN, KIND_REGEX, KIND_STRICT, KIND_SPECIFIC, KIND_GENERIC, KIND_POPUP)

			fun remotePath(
				kind: String,
				id: String,
			) = when (kind) {
				KIND_MAIN -> "main/$id.json"
				KIND_REGEX -> "regex/$id.json"
				KIND_STRICT -> "strictblock/$id.json"
				KIND_SPECIFIC -> "scripting/specific/$id.json"
				KIND_GENERIC -> "scripting/generic/$id.js"
				else -> "scripting/popup/$id.js"
			}

			fun fileName(
				kind: String,
				id: String,
			) = "$kind-$id." + if (kind == KIND_GENERIC || kind == KIND_POPUP) "js" else "json"

			fun rootDir(context: Context) = File(context.externalCacheDir ?: context.cacheDir, "adblock")

			fun rulesetDir(context: Context) = File(rootDir(context), "ubol").also { it.mkdirs() }

			fun resourceDir(context: Context) = File(rulesetDir(context), "resources").also { it.mkdirs() }

			fun idsFile(context: Context) = File(rulesetDir(context), "rulesets.txt")

			fun mimeType(name: String) =
				when (name.substringAfterLast('.', "").lowercase()) {
					"js" -> "application/javascript"
					"css" -> "text/css"
					"html" -> "text/html"
					"json" -> "application/json"
					"xml" -> "text/xml"
					"gif" -> "image/gif"
					"png" -> "image/png"
					"mp3" -> "audio/mpeg"
					"mp4" -> "video/mp4"
					else -> "text/plain"
				}

			fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(byteArrayOf()))

			inline fun log(message: () -> String) {
				if (BuildConfig.DEBUG) Log.d(TAG, message())
			}
		}
	}
