package org.draken.usagi.core.network.webview.adblock

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class ResourceType(
	val dnrName: String,
) {
	MAIN_FRAME("main_frame"),
	SUB_FRAME("sub_frame"),
	STYLESHEET("stylesheet"),
	SCRIPT("script"),
	IMAGE("image"),
	FONT("font"),
	OBJECT("object"),
	XMLHTTPREQUEST("xmlhttprequest"),
	PING("ping"),
	CSP_REPORT("csp_report"),
	MEDIA("media"),
	WEBSOCKET("websocket"),
	WEBTRANSPORT("webtransport"),
	WEBBUNDLE("webbundle"),
	OTHER("other"),
	;

	companion object {
		private val byName = entries.associateBy { it.dnrName }

		fun of(name: String): ResourceType? = byName[name]

		private val SCRIPT_EXT = setOf("js", "mjs")
		private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "gif", "webp", "avif", "svg", "ico", "bmp")
		private val FONT_EXT = setOf("woff", "woff2", "ttf", "otf", "eot")
		private val MEDIA_EXT = setOf("mp4", "webm", "m3u8", "mp3", "ogg", "m4a", "ts", "mpd")

		/**
		 * WebView does not report what a sub-resource is, so it is guessed from the Accept header
		 * and the file extension; null when neither says.
		 */
		fun guess(
			url: String,
			accept: String?,
		): ResourceType? {
			val acceptLower = accept?.lowercase().orEmpty()
			when {
				acceptLower.startsWith("text/html") -> return SUB_FRAME
				acceptLower.startsWith("text/css") -> return STYLESHEET
				acceptLower.startsWith("image/") -> return IMAGE
			}
			val path = url.substringBefore('#').substringBefore('?')
			val name = path.substringAfterLast('/')
			val ext = name.substringAfterLast('.', "").lowercase()
			return when (ext) {
				in SCRIPT_EXT -> SCRIPT
				in IMAGE_EXT -> IMAGE
				in FONT_EXT -> FONT
				in MEDIA_EXT -> MEDIA
				"css" -> STYLESHEET
				"json" -> XMLHTTPREQUEST
				else -> null
			}
		}
	}
}

/** A request as the engine sees it. [type] is null when it could not be guessed. */
class AdRequest(
	val url: String,
	val host: String,
	val initiatorHost: String?,
	val type: ResourceType?,
	val method: String,
	private val registrableDomain: (String) -> String = ::registrableDomainOf,
) {
	/** Null when there is no initiator to compare with. */
	val isThirdParty: Boolean? by lazy(LazyThreadSafetyMode.NONE) {
		initiatorHost?.let { registrableDomain(it) != registrableDomain(host) }
	}

	companion object {
		fun create(
			url: String,
			initiatorUrl: String?,
			type: ResourceType?,
			method: String = "get",
			registrableDomain: (String) -> String = ::registrableDomainOf,
		): AdRequest? {
			val host = url.toHttpUrlOrNull()?.host ?: return null
			return AdRequest(
				url = url,
				host = host,
				initiatorHost = initiatorUrl?.toHttpUrlOrNull()?.host,
				type = type,
				method = method.lowercase(),
				registrableDomain = registrableDomain,
			)
		}

		/** The registrable domain (eTLD+1) of [host], from OkHttp's public suffix list; [host] itself if it can't be found. */
		fun registrableDomainOf(host: String): String = runCatching { "https://$host/".toHttpUrlOrNull()?.topPrivateDomain() }.getOrNull() ?: host
	}
}
