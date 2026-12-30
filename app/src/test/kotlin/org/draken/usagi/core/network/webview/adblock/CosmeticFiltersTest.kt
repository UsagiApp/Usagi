package org.draken.usagi.core.network.webview.adblock

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CosmeticFiltersTest {
	@Test
	fun hostnameCandidates() {
		assertEquals(
			listOf(
				"www.example.co.uk",
				"example.co.uk",
				"co.uk",
				"uk",
				"*",
				"www.example.co.*",
				"www.example.*",
				"www.*",
				"example.co.*",
				"example.*",
				"co.*",
			),
			SpecificCosmetics.hostnameCandidates("www.example.co.uk"),
		)
	}

	@Test
	fun specific_selectorsAndExceptions() {
		// Same layout as uBOL's rulesets/scripting/specific/<id>.json; a negative index i means the exception selectors[~i]
		val json =
			Json.parseToJsonElement(
				"""
				{
				 "selectors": [".ad-top", ".sponsor", "{\"selector\":\".x\",\"action\":[\"remove\",\"\"]}", ".popup"],
				 "selectorLists": ["0,1", "-2", "2", "3"],
				 "selectorListRefs": [0, 1, 2, 3],
				 "hostnames": ["example.com", "shop.example.com", "proc.org", "example.*"],
				 "hasEntities": true,
				 "regexes": []
				}
				""",
			) as JsonObject
		val sc = SpecificCosmetics.parse(json)

		val onShop = SpecificCosmetics.Result().also { sc.collect("shop.example.com", it) }
		assertTrue(".ad-top" in onShop.selectors)
		assertTrue(".sponsor" in onShop.exceptions)
		assertTrue(".popup" in onShop.selectors) // from the example.* entity

		val elsewhere = SpecificCosmetics.Result().also { sc.collect("other.net", it) }
		assertTrue(elsewhere.selectors.isEmpty())
	}

	@Test
	fun generic_parse() {
		val script =
			"""
			(function uBOL_cssGenericImport() {

			const lowlyGeneric = new Map(/* 2 */[[28830,"#AC_ad"],[26280,"#AD_160,\n.ad-160"]]);
			const highlyGeneric = /* 2 */"AD-SLOT,\nDFP-AD";
			const exceptions = /* 2 */[".boxAds","#leftad\n#rightad"];
			const hostnames = /* 2 */["9l.pl","dr.dk"];
			const hasEntities = false;

			self.genericSelectorMaps = self.genericSelectorMaps ?? [];
			})();
			""".trimIndent()
		val g = GenericCosmetics.parse(script)
		assertEquals("#AC_ad", g.lowly[28830])
		assertEquals("#AD_160,\n.ad-160", g.lowly[26280])
		assertEquals("AD-SLOT,\nDFP-AD", g.highly)
		val ex = HashSet<String>().also { g.collectExceptions("www.dr.dk", it) }
		assertEquals(setOf("#leftad", "#rightad"), ex)
		val none = HashSet<String>().also { g.collectExceptions("example.com", it) }
		assertTrue(none.isEmpty())
	}

	@Test
	fun popup_blockAndAllow() {
		val script =
			"""
			(function() {
			const details = {"block":{"hostnames":["adsrv.example","clickgate.test"],"regexes":["/go/","[{\"re\":\"^https?://[^/]+/go/[0-9]+\",\"f\":\"i\"}]"]},"allow":{"hostnames":["ok.clickgate.test"],"regexes":[]}};
			self.preventPopupDetails = self.preventPopupDetails || [];
			})();
			""".trimIndent()
		val details = PopupFilter.parseDetails(script)!!
		val popup = PopupFilter.merge(listOf(details))
		assertTrue(popup.shouldBlock("https://adsrv.example/landing", "adsrv.example"))
		assertTrue(popup.shouldBlock("https://www.clickgate.test/x", "www.clickgate.test"))
		assertFalse(popup.shouldBlock("https://ok.clickgate.test/x", "ok.clickgate.test"))
		assertTrue(popup.shouldBlock("https://any.site/go/123", "any.site"))
		assertFalse(popup.shouldBlock("https://any.site/go/abc", "any.site"))
		assertFalse(popup.shouldBlock("https://news.example/", "news.example"))
	}
}
