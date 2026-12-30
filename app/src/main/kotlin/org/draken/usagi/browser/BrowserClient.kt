package org.draken.usagi.browser

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.graphics.Bitmap
import android.os.Build
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.draken.usagi.core.network.webview.adblock.AdBlock
import java.io.ByteArrayInputStream

open class BrowserClient(
	private val callback: BrowserCallback,
	private val adBlock: AdBlock?,
) : WebViewClient() {
	// The page the WebView is on, kept here so request threads need not ask the main thread.
	@Volatile
	private var pageUrl: String? = null

	// The page the ad-hiding script was last sent to: it is large, so it is sent once per page.
	private var cosmeticsUrl: String? = null

	/**
	 * https://stackoverflow.com/questions/57414530/illegalstateexception-reasonphrase-cant-be-empty-with-android-webview
	 */

	override fun onPageFinished(
		webView: WebView,
		url: String,
	) {
		super.onPageFinished(webView, url)
		callback.onLoadingStateChanged(isLoading = false)
		injectCosmetics(webView, url)
	}

	override fun onPageStarted(
		view: WebView?,
		url: String?,
		favicon: Bitmap?,
	) {
		super.onPageStarted(view, url, favicon)
		pageUrl = url
		cosmeticsUrl = null
		callback.onLoadingStateChanged(isLoading = true)
	}

	override fun onPageCommitVisible(
		view: WebView,
		url: String,
	) {
		super.onPageCommitVisible(view, url)
		callback.onTitleChanged(view.title.orEmpty(), url)
		injectCosmetics(view, url)
	}

	override fun shouldOverrideUrlLoading(
		view: WebView?,
		request: WebResourceRequest?,
	): Boolean {
		if (request != null && request.isForMainFrame && adBlock != null) {
			if (adBlock.shouldBlockNavigation(request.url.toString(), pageUrl ?: view?.url)) {
				return true
			}
		}
		return super.shouldOverrideUrlLoading(view, request)
	}

	override fun doUpdateVisitedHistory(
		view: WebView?,
		url: String?,
		isReload: Boolean,
	) {
		super.doUpdateVisitedHistory(view, url, isReload)
		callback.onHistoryChanged()
	}

	@WorkerThread
	@Deprecated("Deprecated in Java")
	override fun shouldInterceptRequest(
		view: WebView?,
		url: String?,
	): WebResourceResponse? =
		url?.let { adBlock?.interceptRequest(it, pageUrl ?: view?.getUrlSafe(), null, "GET") }
			?: super.shouldInterceptRequest(view, url)

	@WorkerThread
	override fun shouldInterceptRequest(
		view: WebView?,
		request: WebResourceRequest?,
	): WebResourceResponse? {
		if (request == null || request.isForMainFrame || adBlock == null) {
			return super.shouldInterceptRequest(view, request)
		}
		return adBlock.interceptRequest(
			url = request.url.toString(),
			pageUrl = pageUrl ?: view?.getUrlSafe(),
			accept =
				request.requestHeaders
					?.entries
					?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }
					?.value,
			method = request.method ?: "GET",
		) ?: super.shouldInterceptRequest(view, request)
	}

	@TargetApi(Build.VERSION_CODES.O)
	override fun onRenderProcessGone(
		view: WebView?,
		detail: RenderProcessGoneDetail?,
	): Boolean {
		callback.onRenderProcessGone()
		return true // the app would be killed otherwise
	}

	private fun emptyResponse(): WebResourceResponse =
		WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(byteArrayOf()))
	
	private fun injectCosmetics(
		view: WebView,
		url: String,
	) {
		if (url == cosmeticsUrl) return
		val script = adBlock?.cosmeticScript(url) ?: return
		cosmeticsUrl = url
		view.evaluateJavascript(script, null)
	}

	@SuppressLint("WrongThread")
	@AnyThread
	private fun WebView.getUrlSafe(): String? =
		if (Looper.myLooper() == Looper.getMainLooper()) {
			url
		} else {
			runBlocking(Dispatchers.Main.immediate) {
				url
			}
		}
}
