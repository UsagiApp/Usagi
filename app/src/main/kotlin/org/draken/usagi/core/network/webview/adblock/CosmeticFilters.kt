package org.draken.usagi.core.network.webview.adblock

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * The site-specific element hiding data of one uBlock Origin Lite ruleset
 * (`rulesets/scripting/specific/<id>.json`), read the way uBOL's `css-specific.js` reads it.
 */
class SpecificCosmetics(
	private val selectors: List<String>,
	private val selectorLists: List<List<Int>>,
	private val listByHostname: Map<String, Int>,
	private val regexes: List<RegexEntry>,
) {
	class RegexEntry(
		val needle: String,
		val pattern: String,
		val listIndex: Int,
	) {
		val regex: Regex? by lazy(LazyThreadSafetyMode.PUBLICATION) { runCatching { Regex(pattern) }.getOrNull() }
	}

	/** Adds the selectors and exceptions that apply to a page on [hostname] to [out]. */
	fun collect(
		hostname: String,
		out: Result,
	) {
		for (candidate in hostnameCandidates(hostname)) {
			listByHostname[candidate]?.let { addList(it, out) }
		}
		for (entry in regexes) {
			if (!hostname.contains(entry.needle)) continue
			if (entry.regex?.containsMatchIn(hostname) != true) continue
			addList(entry.listIndex, out)
		}
	}

	private fun addList(
		index: Int,
		out: Result,
	) {
		val list = selectorLists.getOrNull(index) ?: return
		for (i in list) {
			if (i >= 0) {
				selectors.getOrNull(i)?.let(out.selectors::add)
			} else {
				selectors.getOrNull(i.inv())?.let(out.exceptions::add)
			}
		}
	}

	class Result {
		val selectors = LinkedHashSet<String>()
		val exceptions = HashSet<String>()
	}

	companion object {
		fun parse(json: JsonObject): SpecificCosmetics {
			val selectors = (json["selectors"] as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()
			val selectorLists =
				(json["selectorLists"] as? JsonArray)
					?.map { item ->
						(item as JsonPrimitive).content.split(',').mapNotNull { it.trim().toIntOrNull() }
					}.orEmpty()
			val hostnames = (json["hostnames"] as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()
			val refs = (json["selectorListRefs"] as? JsonArray)?.map { (it as JsonPrimitive).intOrNull ?: -1 }.orEmpty()
			val map = HashMap<String, Int>(hostnames.size * 2)
			hostnames.forEachIndexed { i, hn -> refs.getOrNull(i)?.takeIf { it >= 0 }?.let { map[hn] = it } }
			val regexItems = (json["regexes"] as? JsonArray).orEmpty()
			val regexes = ArrayList<RegexEntry>()
			var i = 0
			while (i + 2 < regexItems.size) {
				val needle = (regexItems[i] as? JsonPrimitive)?.content
				val pattern = (regexItems[i + 1] as? JsonPrimitive)?.content
				val list = (regexItems[i + 2] as? JsonPrimitive)?.intOrNull
				if (needle != null && pattern != null && list != null) regexes += RegexEntry(needle, pattern, list)
				i += 3
			}
			return SpecificCosmetics(selectors, selectorLists, map, regexes)
		}

		/**
		 * The keys a page on [hostname] is looked up by, as in uBOL's `isolated-api.js`:
		 * the hostname, each parent domain, `*`, and the "entity" forms with the last label
		 * replaced by `*` (`www.example.com` -> `www.example.*`, `www.*`, `example.*`).
		 */
		fun hostnameCandidates(hostname: String): List<String> {
			val hns = ArrayList<String>()
			var hn = hostname
			while (hn.isNotEmpty()) {
				hns += hn
				val dot = hn.indexOf('.')
				if (dot < 0) break
				hn = hn.substring(dot + 1)
			}
			val out = ArrayList<String>(hns.size * 3 + 1)
			out += hns
			out += "*"
			for (h in hns) {
				var e = h
				while (true) {
					val dot = e.lastIndexOf('.')
					if (dot < 0) break
					e = e.substring(0, dot)
					out += "$e.*"
				}
			}
			return out
		}
	}
}

/**
 * uBlock Origin Lite's pop-up lists (`rulesets/scripting/popup/<id>.js`): a new window or a
 * navigation to one of these targets is an ad. Read the way uBOL's `prevent-popup.js` reads it.
 */
class PopupFilter(
	private val blockHostnames: Set<String>,
	private val blockRegexes: List<Entry>,
	private val allowHostnames: Set<String>,
	private val allowRegexes: List<Entry>,
) {
	class Entry(
		val needle: String,
		val pattern: String,
		val flags: String,
		val to: Set<String>?,
		val notTo: Set<String>?,
	) {
		val regex: Regex? by lazy(LazyThreadSafetyMode.PUBLICATION) {
			val options = if ('i' in flags) setOf(RegexOption.IGNORE_CASE) else emptySet()
			runCatching { Regex(pattern, options) }.getOrNull()
		}
	}

	fun shouldBlock(
		url: String,
		host: String,
	): Boolean {
		val targets = parents(host)
		if (!matches(url, targets, blockHostnames, blockRegexes)) return false
		return !matches(url, targets, allowHostnames, allowRegexes)
	}

	private fun matches(
		url: String,
		targets: List<String>,
		hostnames: Set<String>,
		regexes: List<Entry>,
	): Boolean {
		if (targets.any { it in hostnames }) return true
		for (entry in regexes) {
			if (!url.contains(entry.needle)) continue
			if (entry.notTo != null && targets.any { it in entry.notTo }) continue
			if (entry.to != null && targets.none { it in entry.to }) continue
			if (entry.regex?.containsMatchIn(url) == true) return true
		}
		return false
	}

	companion object {
		private val DETAILS = Regex("""const details = (\{.*\});""")

		/** Reads the `details` object of a uBOL pop-up script; null if the script has none. */
		fun parseDetails(script: String): JsonObject? {
			val text = DETAILS.find(script)?.groupValues?.get(1) ?: return null
			return runCatching {
				kotlinx.serialization.json.Json
					.parseToJsonElement(text) as? JsonObject
			}.getOrNull()
		}

		fun merge(details: List<JsonObject>): PopupFilter {
			val blockHosts = HashSet<String>()
			val allowHosts = HashSet<String>()
			val blockRe = ArrayList<Entry>()
			val allowRe = ArrayList<Entry>()
			for (d in details) {
				(d["block"] as? JsonObject)?.let { readPart(it, blockHosts, blockRe) }
				(d["allow"] as? JsonObject)?.let { readPart(it, allowHosts, allowRe) }
			}
			return PopupFilter(blockHosts, blockRe, allowHosts, allowRe)
		}

		private fun readPart(
			part: JsonObject,
			hosts: MutableSet<String>,
			regexes: MutableList<Entry>,
		) {
			(part["hostnames"] as? JsonArray)?.forEach { hosts += (it as JsonPrimitive).content }
			val items = (part["regexes"] as? JsonArray) ?: return
			var i = 0
			while (i + 1 < items.size) {
				val needle = (items[i] as JsonPrimitive).content
				val entries =
					runCatching {
						kotlinx.serialization.json.Json
							.parseToJsonElement((items[i + 1] as JsonPrimitive).content) as JsonArray
					}.getOrNull()
				entries?.forEach { e ->
					val o = e as? JsonObject ?: return@forEach
					val re = (o["re"] as? JsonPrimitive)?.content ?: return@forEach
					regexes +=
						Entry(
							needle = needle,
							pattern = re,
							flags = (o["f"] as? JsonPrimitive)?.content.orEmpty(),
							to = (o["to"] as? JsonArray)?.mapTo(HashSet()) { (it as JsonPrimitive).content },
							notTo = (o["xto"] as? JsonArray)?.mapTo(HashSet()) { (it as JsonPrimitive).content },
						)
				}
				i += 2
			}
		}

		private fun parents(host: String): List<String> {
			val out = ArrayList<String>()
			var h = host
			while (h.isNotEmpty()) {
				out += h
				val dot = h.indexOf('.')
				if (dot < 0) break
				h = h.substring(dot + 1)
			}
			return out
		}
	}
}
