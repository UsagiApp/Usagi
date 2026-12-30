package org.draken.usagi.core.network.webview.adblock

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Matches requests against declarativeNetRequest rules the way Chrome does: of all matching rules,
 * the one with the highest priority wins, and at equal priority allow beats block, which beats redirect.
 *
 * Rules are indexed by request domain or by a token of their url filter, so a request is only
 * tested against the rules that could match it.
 */
class DnrEngine(
	rules: Iterable<DnrRule>,
) {
	private val byDomain = HashMap<String, MutableList<DnrRule>>()
	private val byToken = HashMap<String, MutableList<DnrRule>>()
	private val unindexed = ArrayList<DnrRule>()

	val size: Int

	init {
		var n = 0
		for (rule in rules) {
			n++
			val token = rule.urlFilter?.indexToken()
			val domains = rule.requestDomains
			when {
				token != null -> byToken.getOrPut(token) { ArrayList(2) }.add(rule)
				domains != null -> domains.forEach { byDomain.getOrPut(it) { ArrayList(2) }.add(rule) }
				else -> unindexed.add(rule)
			}
		}
		size = n
	}

	val unindexedCount: Int get() = unindexed.size

	/** The rule that decides this request, or null if no rule matches. */
	fun match(request: AdRequest): DnrRule? {
		var best: DnrRule? = null

		fun consider(rule: DnrRule) {
			val b = best
			if (b != null && !rule.outranks(b)) return
			if (rule.matches(request)) best = rule
		}
		unindexed.forEach(::consider)
		var host = request.host
		while (true) {
			byDomain[host]?.forEach(::consider)
			val dot = host.indexOf('.')
			if (dot < 0) break
			host = host.substring(dot + 1)
		}
		for (token in UrlFilter.tokenize(request.url)) {
			byToken[token]?.forEach(::consider)
		}
		return best
	}

	private fun DnrRule.outranks(other: DnrRule): Boolean = priority > other.priority || priority == other.priority && action.rank > other.action.rank

	companion object {
		fun parseRules(
			json: JsonArray,
			strictBlock: Boolean = false,
		): List<DnrRule> = json.mapNotNull { item -> (item as? JsonObject)?.let { DnrRule.parse(it, strictBlock) } }
	}
}
