package org.draken.usagi.core.network.webview

import android.graphics.Bitmap
import android.webkit.WebView
import org.draken.usagi.core.network.cookies.MutableCookieJar
import tsuki.network.CloudFlareHelper
import kotlin.coroutines.Continuation

class CaptchaContinuationClient(
	private val cookieJar: MutableCookieJar,
	private val targetUrl: String,
	continuation: Continuation<Unit>,
	onProcessGone: (WebView) -> Unit,
) : ContinuationResumeWebViewClient(continuation, onProcessGone) {
	private val oldClearance = CloudFlareHelper.getClearanceCookie(cookieJar, targetUrl)

	override fun onPageFinished(
		view: WebView?,
		url: String?,
	) = Unit

	override fun onPageStarted(
		view: WebView?,
		url: String?,
		favicon: Bitmap?,
	) {
		super.onPageStarted(view, url, favicon)
		checkClearance(view)
	}

	private fun checkClearance(view: WebView?) {
		val clearance = CloudFlareHelper.getClearanceCookie(cookieJar, targetUrl)
		if (clearance != null && clearance != oldClearance) {
			resumeContinuation(view)
		}
	}
}
