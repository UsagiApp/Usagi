package org.draken.usagi.core.network.webview.adblock

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int

/**
 * The generic element hiding data of one uBlock Origin Lite ruleset (`rulesets/scripting/generic/<id>.js`).
 *
 * - [lowly]: selectors keyed by a 16-bit hash of an id or class name; they are only applied when an
 *   element with that id or class shows up on the page (uBOL's `css-generic.js` surveys the page for them).
 * - [highly]: selectors applied to every page.
 * - [exceptionsByHostname]: generic selectors a site turns off.
 */
class GenericCosmetics(
	val lowly: Map<Int, String>,
	val highly: String?,
	private val exceptionsByHostname: Map<String, String>,
) {
	fun collectExceptions(
		hostname: String,
		out: MutableSet<String>,
	) {
		for (candidate in SpecificCosmetics.hostnameCandidates(hostname)) {
			exceptionsByHostname[candidate]?.split('\n')?.forEach { if (it.isNotEmpty()) out += it }
		}
	}

	companion object {
		/** Reads the `const` lines of a uBOL generic cosmetic script. */
		fun parse(script: String): GenericCosmetics {
			val lowly = HashMap<Int, String>()
			var highly: String? = null
			var exceptions: List<String> = emptyList()
			var hostnames: List<String> = emptyList()
			for (line in script.lineSequence()) {
				val trimmed = line.trim()
				when {
					trimmed.startsWith("const lowlyGeneric") -> {
						(literal(trimmed) as? JsonArray)?.forEach { pair ->
							val p = pair as? JsonArray ?: return@forEach
							val hash = (p.getOrNull(0) as? JsonPrimitive)?.int ?: return@forEach
							val sel = (p.getOrNull(1) as? JsonPrimitive)?.content ?: return@forEach
							lowly[hash] = sel
						}
					}

					trimmed.startsWith("const highlyGeneric") -> {
						highly = (literal(trimmed) as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }
					}

					trimmed.startsWith("const exceptions") -> {
						exceptions = (literal(trimmed) as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()
					}

					trimmed.startsWith("const hostnames") -> {
						hostnames = (literal(trimmed) as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()
					}
				}
			}
			val map = HashMap<String, String>(hostnames.size * 2)
			hostnames.forEachIndexed { i, hn -> exceptions.getOrNull(i)?.let { map[hn] = it } }
			return GenericCosmetics(lowly, highly, map)
		}

		/** The JSON value of a line like `const name = /* count */ VALUE;` or `const name = new Map(/* count */ VALUE);`. */
		private fun literal(line: String) =
			runCatching {
				var value = line.substringAfter('=').trim()
				if (value.startsWith("new Map(")) value = value.removePrefix("new Map(")
				if (value.startsWith("/*")) value = value.substringAfter("*/")
				value = value.trim().removeSuffix(";").trim()
				if (line.contains("new Map(")) value = value.removeSuffix(")")
				Json.parseToJsonElement(value)
			}.getOrNull()
	}
}
