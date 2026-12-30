package org.draken.usagi.core.network.webview.adblock

/**
 * A declarativeNetRequest `urlFilter`:
 * - `||` at the start anchors to the start of the host or of one of its labels,
 * - `|` at the start or end anchors to the start or end of the URL,
 * - `*` matches any run of characters,
 * - `^` matches one separator character (anything except a letter, a digit, `_`, `-`, `.` or `%`)
 *   or the end of the URL.
 */
class UrlFilter(
	val pattern: String,
	private val caseSensitive: Boolean = false,
) {
	private val regex: Regex by lazy(LazyThreadSafetyMode.PUBLICATION) { toRegex() }

	fun matches(url: String): Boolean = regex.containsMatchIn(url)

	/**
	 * A token every URL this filter matches must contain as a whole token (see [tokenize]),
	 * or null if the filter has none. Used to index rules.
	 */
	fun indexToken(): String? {
		var body = pattern
		var leftBounded = false
		var rightBounded = false
		when {
			body.startsWith("||") -> {
				body = body.substring(2)
				leftBounded = true
			}

			body.startsWith("|") -> {
				body = body.substring(1)
				leftBounded = true
			}
		}
		if (body.endsWith("|")) {
			body = body.dropLast(1)
			rightBounded = true
		}
		val lower = body.lowercase()
		var best: String? = null
		var i = 0
		while (i < lower.length) {
			if (!lower[i].isTokenChar()) {
				i++
				continue
			}
			val start = i
			while (i < lower.length && lower[i].isTokenChar()) i++
			val end = i
			val leftOk = if (start == 0) leftBounded else lower[start - 1] != '*'
			val rightOk = if (end == lower.length) rightBounded else lower[end] != '*'
			if (leftOk && rightOk) {
				val token = lower.substring(start, end)
				if (token.length >= 2 && token !in COMMON_TOKENS && (best == null || token.length > best.length)) {
					best = token
				}
			}
		}
		return best
	}

	private fun toRegex(): Regex {
		val sb = StringBuilder()
		var body = pattern
		when {
			body.startsWith("||") -> {
				// scheme, optional user info, then zero or more whole host labels
				sb.append("^[a-z][a-z0-9+.\\-]*://(?:[^/?#@]*@)?(?:[^/?#.:]+\\.)*")
				body = body.substring(2)
			}

			body.startsWith("|") -> {
				sb.append('^')
				body = body.substring(1)
			}
		}
		val anchoredEnd = body.endsWith("|")
		if (anchoredEnd) body = body.dropLast(1)
		for (c in body) {
			when (c) {
				'*' -> sb.append(".*")
				'^' -> sb.append("(?:[^a-z0-9_\\-.%]|$)")
				else -> sb.append(Regex.escape(c.toString()))
			}
		}
		if (anchoredEnd) sb.append('$')
		return if (caseSensitive) Regex(sb.toString()) else Regex(sb.toString(), RegexOption.IGNORE_CASE)
	}

	override fun toString(): String = pattern

	companion object {
		private val COMMON_TOKENS = setOf("http", "https", "www", "com", "net", "org", "html", "php", "js")

		/** Splits a URL into the tokens [indexToken] can return. */
		fun tokenize(url: String): Set<String> {
			val out = HashSet<String>()
			val lower = url.lowercase()
			var i = 0
			while (i < lower.length) {
				if (!lower[i].isTokenChar()) {
					i++
					continue
				}
				val start = i
				while (i < lower.length && lower[i].isTokenChar()) i++
				if (i - start >= 2) out.add(lower.substring(start, i))
			}
			return out
		}

		private fun Char.isTokenChar() = this in 'a'..'z' || this in '0'..'9' || this == '%'
	}
}
