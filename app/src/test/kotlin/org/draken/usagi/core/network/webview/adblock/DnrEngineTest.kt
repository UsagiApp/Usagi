package org.draken.usagi.core.network.webview.adblock

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnrEngineTest {
	private fun engine(json: String) = DnrEngine(DnrEngine.parseRules(Json.parseToJsonElement(json) as JsonArray))

	private fun req(
		url: String,
		page: String? = "https://site.example/page",
		type: ResourceType? = ResourceType.SCRIPT,
		method: String = "get",
	) = AdRequest.create(url, page, type, method, ::lastTwoLabels)!!

	// OkHttp's public suffix list is not on the JVM test classpath; these tests only use two-label domains.
	private fun lastTwoLabels(host: String) = host.split('.').takeLast(2).joinToString(".")

	@Test
	fun urlFilter_domainAnchor() {
		val f = UrlFilter("||ads.example.com^")
		assertTrue(f.matches("https://ads.example.com/x.js"))
		assertTrue(f.matches("https://cdn.ads.example.com/"))
		assertTrue(f.matches("http://ads.example.com"))
		assertTrue(f.matches("https://ads.example.com:8080/"))
		assertFalse(f.matches("https://badads.example.com/"))
		assertFalse(f.matches("https://ads.example.com.evil.org/"))
		assertFalse(f.matches("https://site.example/?u=https://ads.example.com/"))
	}

	@Test
	fun urlFilter_wildcardsAndAnchors() {
		assertTrue(UrlFilter("/banner/*/img^").matches("https://a.com/banner/123/img?x=1"))
		assertFalse(UrlFilter("/banner/*/img^").matches("https://a.com/banner/123/imgs"))
		assertTrue(UrlFilter("|https://a.com/x|").matches("https://a.com/x"))
		assertFalse(UrlFilter("|https://a.com/x|").matches("https://a.com/xy"))
		assertTrue(UrlFilter("ADS.JS").matches("https://a.com/ads.js"))
		assertFalse(UrlFilter("ADS.JS", caseSensitive = true).matches("https://a.com/ads.js"))
		assertTrue(UrlFilter("a.com^").matches("https://a.com"))
	}

	@Test
	fun urlFilter_indexTokenIsInEveryMatchingUrl() {
		val cases =
			mapOf(
				"||ads.example.com^" to "https://cdn.ads.example.com/x",
				"/banner/*/img^" to "https://a.com/banner/1/img",
				"|https://a.com/x|" to "https://a.com/x",
				"-adserver." to "https://x.com/my-adserver.js",
			)
		for ((pattern, url) in cases) {
			val f = UrlFilter(pattern)
			assertTrue(pattern, f.matches(url))
			val token = f.indexToken()
			if (token != null) assertTrue("$pattern -> $token", token in UrlFilter.tokenize(url))
		}
		// "adserver" is preceded by '-' which is not a token character, so it is a whole token.
		assertEquals("adserver", UrlFilter("-adserver.").indexToken())
		// A token touching '*' or an unanchored edge may be part of a longer token, so it is not used.
		assertNull(UrlFilter("ads*").indexToken())
	}

	@Test
	fun blockAllowRedirect_priorities() {
		val e =
			engine(
				"""
				[
				 {"id":1,"priority":1,"action":{"type":"block"},"condition":{"urlFilter":"||tracker.example^"}},
				 {"id":2,"priority":1,"action":{"type":"allow"},"condition":{"urlFilter":"||tracker.example/ok.js"}},
				 {"id":3,"priority":10,"action":{"type":"block"},"condition":{"urlFilter":"||tracker.example/ok.js?force"}},
				 {"id":4,"priority":1,"action":{"type":"redirect","redirect":{"extensionPath":"/web_accessible_resources/noop.js"}},
				  "condition":{"urlFilter":"||tracker.example/ima3.js","resourceTypes":["script"]}}
				]
				""",
			)
		assertEquals(DnrRule.Action.BLOCK, e.match(req("https://tracker.example/a.js"))?.action)
		assertEquals(DnrRule.Action.ALLOW, e.match(req("https://tracker.example/ok.js"))?.action)
		assertEquals(DnrRule.Action.BLOCK, e.match(req("https://tracker.example/ok.js?force"))?.action)
		// block (rule 1) beats redirect (rule 4) at the same priority
		assertEquals(DnrRule.Action.BLOCK, e.match(req("https://tracker.example/ima3.js"))?.action)
		assertNull(e.match(req("https://site.example/app.js")))
	}

	@Test
	fun redirect_keepsItsPath() {
		val e =
			engine(
				"""[{"id":1,"priority":5,"action":{"type":"redirect","redirect":{"extensionPath":"/web_accessible_resources/noop.js"}},
				"condition":{"urlFilter":"||imasdk.example/ima3.js","resourceTypes":["script"]}}]""",
			)
		val rule = e.match(req("https://imasdk.example/ima3.js"))
		assertEquals(DnrRule.Action.REDIRECT, rule?.action)
		assertEquals("/web_accessible_resources/noop.js", rule?.redirectPath)
		assertNull(e.match(req("https://imasdk.example/ima3.js", type = ResourceType.IMAGE)))
	}

	@Test
	fun domainConditions() {
		val e =
			engine(
				"""
				[
				 {"id":1,"action":{"type":"block"},"condition":{"requestDomains":["cdn.example"],"excludedRequestDomains":["ok.cdn.example"]}},
				 {"id":2,"action":{"type":"block"},"condition":{"urlFilter":"/pixel.","domainType":"thirdParty"}},
				 {"id":3,"action":{"type":"block"},"condition":{"urlFilter":"/only-on-news.","initiatorDomains":["news.example"]}},
				 {"id":4,"action":{"type":"block"},"condition":{"urlFilter":"/not-on-shop.","excludedInitiatorDomains":["shop.example"]}}
				]
				""",
			)
		assertTrue(e.match(req("https://img.cdn.example/a.png")) != null)
		assertNull(e.match(req("https://ok.cdn.example/a.png")))
		assertTrue(e.match(req("https://other.example/pixel.gif")) != null)
		assertNull(e.match(req("https://www.site.example/pixel.gif", page = "https://site.example/")))
		assertTrue(e.match(req("https://x.example/only-on-news.js", page = "https://www.news.example/")) != null)
		assertNull(e.match(req("https://x.example/only-on-news.js")))
		assertNull(e.match(req("https://x.example/not-on-shop.js", page = "https://shop.example/")))
		assertTrue(e.match(req("https://x.example/not-on-shop.js")) != null)
	}

	@Test
	fun resourceTypes() {
		val e =
			engine(
				"""
				[
				 {"id":1,"action":{"type":"block"},"condition":{"urlFilter":"||any.example^"}},
				 {"id":2,"action":{"type":"block"},"condition":{"urlFilter":"||page.example^","resourceTypes":["main_frame"]}},
				 {"id":3,"action":{"type":"block"},"condition":{"urlFilter":"||noimg.example^","excludedResourceTypes":["image"]}},
				 {"id":4,"action":{"type":"block"},"condition":{"urlFilter":"||post.example^","requestMethods":["post"]}},
				 {"id":5,"priority":10,"action":{"type":"block"},"condition":{"domainType":"thirdParty","resourceTypes":["ping"]}},
				 {"id":6,"action":{"type":"block"},"condition":{"urlFilter":"||scripts.example^","resourceTypes":["script","image"]}},
				 {"id":7,"action":{"type":"block"},"condition":{"urlFilter":"||nonscript.example^","excludedResourceTypes":["script","xmlhttprequest"]}}
				]
				""",
			)
		// No resourceTypes: every type except main_frame.
		assertTrue(e.match(req("https://any.example/x", type = ResourceType.IMAGE)) != null)
		assertNull(e.match(req("https://any.example/x", type = ResourceType.MAIN_FRAME)))
		assertTrue(e.match(req("https://page.example/", type = ResourceType.MAIN_FRAME)) != null)
		// An unknown type is never taken for a page navigation.
		assertNull(e.match(req("https://page.example/", type = null)))
		assertTrue(e.match(req("https://any.example/x", type = null)) != null)
		assertNull(e.match(req("https://noimg.example/a.png", type = ResourceType.IMAGE)))
		assertTrue(e.match(req("https://noimg.example/a.js", type = ResourceType.SCRIPT)) != null)
		// A request of unknown type is taken for a script or an XHR: a ping-only rule must not catch it
		// (EasyPrivacy blocks every third-party ping this way).
		assertNull(e.match(req("https://fonts.other.example/css2?family=Inter", type = null)))
		assertTrue(e.match(req("https://fonts.other.example/beacon", type = ResourceType.PING)) != null)
		assertTrue(e.match(req("https://scripts.example/x", type = null)) != null)
		assertNull(e.match(req("https://nonscript.example/x", type = null)))
		assertNull(e.match(req("https://post.example/x")))
		assertTrue(e.match(req("https://post.example/x", method = "POST")) != null)
	}

	@Test
	fun regexFilter() {
		val e =
			engine(
				"""[{"id":1,"action":{"type":"block"},"condition":{"regexFilter":"^https://[a-z]+\\.example/[0-9]{3}\\.js$"}}]""",
			)
		assertTrue(e.match(req("https://abc.example/123.js")) != null)
		assertNull(e.match(req("https://abc.example/12.js")))
	}

	@Test
	fun unsupportedRulesAreSkipped() {
		val rules =
			DnrEngine.parseRules(
				Json.parseToJsonElement(
					"""
					[
					 {"id":1,"action":{"type":"modifyHeaders","responseHeaders":[]},"condition":{"urlFilter":"x"}},
					 {"id":2,"action":{"type":"block"},"condition":{"urlFilter":"x","responseHeaders":[{"header":"a"}]}},
					 {"id":3,"action":{"type":"block"},"condition":{"urlFilter":"x","resourceTypes":["unknown_type"]}},
					 {"id":4,"action":{"type":"block"},"condition":{"urlFilter":"x"}}
					]
					""",
				) as JsonArray,
			)
		assertEquals(1, rules.size)
	}

	@Test
	fun strictBlock_onlyBlocksNavigations() {
		// Same shape as uBOL's rulesets/strictblock/<id>.json
		val rules =
			DnrEngine.parseRules(
				Json.parseToJsonElement(
					"""[{"id":1,"action":{"type":"redirect","redirect":{"regexSubstitution":"/strictblock.html#\\0"}},
					"condition":{"regexFilter":"^https?://.*","requestDomains":["badsite.example"],"excludedRequestDomains":["ok.badsite.example"]}}]""",
				) as JsonArray,
				strictBlock = true,
			)
		val e = DnrEngine(rules)
		assertEquals(DnrRule.Action.BLOCK, e.match(req("https://www.badsite.example/landing", type = ResourceType.MAIN_FRAME))?.action)
		assertNull(e.match(req("https://ok.badsite.example/", type = ResourceType.MAIN_FRAME)))
		assertNull(e.match(req("https://www.badsite.example/x.js", type = ResourceType.SCRIPT)))
		assertNull(e.match(req("https://www.badsite.example/x", type = null)))
		// Read as an ordinary rule, a redirect without an extension path is skipped.
		assertTrue(DnrEngine.parseRules(Json.parseToJsonElement("[{\"id\":1,\"action\":{\"type\":\"redirect\",\"redirect\":{\"regexSubstitution\":\"x\"}},\"condition\":{}}]") as JsonArray).isEmpty())
	}

	@Test
	fun resourceTypeGuess() {
		assertEquals(ResourceType.SCRIPT, ResourceType.guess("https://a.com/x/app.min.js?v=1", null))
		assertEquals(ResourceType.IMAGE, ResourceType.guess("https://a.com/x", "image/avif,image/webp,*/*"))
		assertEquals(ResourceType.STYLESHEET, ResourceType.guess("https://a.com/x", "text/css,*/*;q=0.1"))
		assertEquals(ResourceType.SUB_FRAME, ResourceType.guess("https://a.com/x", "text/html,application/xhtml+xml"))
		assertNull(ResourceType.guess("https://a.com/api/list", "*/*"))
	}
}
