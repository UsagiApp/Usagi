package org.draken.usagi.core.network.webview.adblock

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One rule of a uBlock Origin Lite ruleset, in Chrome's declarativeNetRequest format
 * (https://developer.chrome.com/docs/extensions/reference/api/declarativeNetRequest#type-Rule).
 */
class DnrRule(
	val id: Int,
	val action: Action,
	val priority: Int,
	/** Path of the surrogate resource for [Action.REDIRECT], e.g. `/web_accessible_resources/noop.js`. */
	val redirectPath: String?,
	val urlFilter: UrlFilter?,
	private val regexSource: String?,
	private val caseSensitive: Boolean,
	val requestDomains: List<String>?,
	private val excludedRequestDomains: List<String>?,
	private val initiatorDomains: List<String>?,
	private val excludedInitiatorDomains: List<String>?,
	private val domainType: DomainType?,
	private val resourceTypes: Set<ResourceType>?,
	private val excludedResourceTypes: Set<ResourceType>?,
	private val requestMethods: Set<String>?,
	private val excludedRequestMethods: Set<String>?,
) {
	enum class Action(
		val rank: Int,
	) {
		// Chrome: at equal priority, allow beats block, which beats redirect.
		ALLOW(3),
		BLOCK(2),
		REDIRECT(1),
	}

	enum class DomainType { FIRST_PARTY, THIRD_PARTY }

	private val regex: Regex? by lazy(LazyThreadSafetyMode.PUBLICATION) {
		regexSource?.let {
			runCatching {
				if (caseSensitive) Regex(it) else Regex(it, RegexOption.IGNORE_CASE)
			}.getOrNull()
		}
	}

	fun matches(request: AdRequest): Boolean {
		if (!matchesType(request.type)) return false
		if (requestMethods != null && request.method !in requestMethods) return false
		if (excludedRequestMethods != null && request.method in excludedRequestMethods) return false
		if (requestDomains != null && requestDomains.none { request.host.isSubdomainOf(it) }) return false
		if (excludedRequestDomains != null && excludedRequestDomains.any { request.host.isSubdomainOf(it) }) return false
		val initiator = request.initiatorHost
		if (initiatorDomains != null && (initiator == null || initiatorDomains.none { initiator.isSubdomainOf(it) })) {
			return false
		}
		if (excludedInitiatorDomains != null && initiator != null && excludedInitiatorDomains.any { initiator.isSubdomainOf(it) }) {
			return false
		}
		if (domainType != null) {
			val isThirdParty = request.isThirdParty ?: return false
			if (isThirdParty != (domainType == DomainType.THIRD_PARTY)) return false
		}
		if (urlFilter != null && !urlFilter.matches(request.url)) return false
		if (regexSource != null) {
			val re = regex ?: return false
			if (!re.containsMatchIn(request.url)) return false
		}
		return true
	}

	private fun matchesType(type: ResourceType?): Boolean {
		if (type == null) {
			// WebView does not tell the type of a sub-resource, and neither the Accept header nor the file
			// extension said. Such a request is almost always a script or an XHR/fetch, so it is taken for one
			// of those: a rule only for, say, pings or images must not catch it.
			if (excludedResourceTypes != null && UNKNOWN_TYPES.all { it in excludedResourceTypes }) return false
			return resourceTypes?.any { it in UNKNOWN_TYPES } ?: true
		}
		if (excludedResourceTypes != null && type in excludedResourceTypes) return false
		return if (resourceTypes != null) {
			type in resourceTypes
		} else {
			// Chrome: a rule without resourceTypes applies to every type except main_frame.
			type != ResourceType.MAIN_FRAME
		}
	}

	companion object {
		private val UNKNOWN_TYPES = setOf(ResourceType.SCRIPT, ResourceType.XMLHTTPREQUEST)

		/**
		 * Returns null for rules this engine cannot apply in a WebView: header-changing rules
		 * (modifyHeaders, upgradeScheme, allowAllRequests) and rules that depend on response headers.
		 *
		 * With [strictBlock], [json] is a rule of uBOL's "strictblock" rulesets, which send page navigations to known
		 * ad, tracker and malware sites to a warning page: it is read as a rule that blocks those navigations.
		 */
		fun parse(
			json: JsonObject,
			strictBlock: Boolean = false,
		): DnrRule? {
			val actionJson = json["action"]?.jsonObject ?: return null
			val action =
				when (if (strictBlock) "block" else actionJson.string("type")) {
					"allow" -> Action.ALLOW
					"block" -> Action.BLOCK
					"redirect" -> Action.REDIRECT
					else -> return null
				}
			val redirectPath =
				if (action == Action.REDIRECT) {
					actionJson["redirect"]?.jsonObject?.string("extensionPath") ?: return null
				} else {
					null
				}
			val condition = json["condition"]?.jsonObject ?: JsonObject(emptyMap())
			if ("responseHeaders" in condition || "excludedResponseHeaders" in condition) return null
			if ("tabIds" in condition || "excludedTabIds" in condition) return null
			val caseSensitive = condition.bool("isUrlFilterCaseSensitive") ?: false
			val resourceTypes =
				if (strictBlock) {
					hashSetOf(ResourceType.MAIN_FRAME)
				} else {
					condition.strings("resourceTypes")?.mapNotNullTo(HashSet()) { ResourceType.of(it) }
				}
			if (resourceTypes != null && resourceTypes.isEmpty()) return null
			return DnrRule(
				id = json["id"]?.jsonPrimitive?.intOrNull ?: 0,
				action = action,
				priority = json["priority"]?.jsonPrimitive?.intOrNull ?: 1,
				redirectPath = redirectPath,
				urlFilter = condition.string("urlFilter")?.let { UrlFilter(it, caseSensitive) },
				regexSource = condition.string("regexFilter"),
				caseSensitive = caseSensitive,
				requestDomains = condition.domains("requestDomains"),
				excludedRequestDomains = condition.domains("excludedRequestDomains"),
				// Without frame details from WebView, the top page stands in for the initiator and top domain.
				initiatorDomains = condition.domains("initiatorDomains") ?: condition.domains("topDomains"),
				excludedInitiatorDomains =
					condition.domains("excludedInitiatorDomains") ?: condition.domains("excludedTopDomains"),
				domainType =
					when (condition.string("domainType")) {
						"firstParty" -> DomainType.FIRST_PARTY
						"thirdParty" -> DomainType.THIRD_PARTY
						else -> null
					},
				resourceTypes = resourceTypes,
				excludedResourceTypes = condition.strings("excludedResourceTypes")?.mapNotNullTo(HashSet()) { ResourceType.of(it) },
				requestMethods = condition.strings("requestMethods")?.mapTo(HashSet()) { it.lowercase() },
				excludedRequestMethods = condition.strings("excludedRequestMethods")?.mapTo(HashSet()) { it.lowercase() },
			)
		}

		private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

		private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

		private fun JsonObject.strings(key: String): List<String>? = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

		private fun JsonObject.domains(key: String): List<String>? = strings(key)?.map { it.lowercase() }
	}
}

/** True if this host is [domain] or one of its subdomains. */
internal fun String.isSubdomainOf(domain: String): Boolean =
	length == domain.length && this == domain ||
		length > domain.length && endsWith(domain) && this[length - domain.length - 1] == '.'
