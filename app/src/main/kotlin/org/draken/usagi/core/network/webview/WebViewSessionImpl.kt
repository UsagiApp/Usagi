package org.draken.usagi.core.network.webview

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.draken.usagi.core.util.ext.configureForParser
import org.draken.usagi.core.util.ext.printStackTraceDebug
import org.draken.usagi.core.util.ext.sanitizeHeaderValue
import org.json.JSONTokener
import tsuki.webview.WebViewRequest
import tsuki.webview.WebViewSession
import tsuki.webview.WebViewSessionConfig
import java.io.IOException

class WebViewSessionImpl
	@MainThread
	constructor(
		context: Context,
		config: WebViewSessionConfig,
	) : WebViewSession() {
		private val webView = WebView(context)
		private val lock = Any()

		// All guarded by lock
		private val recorded = ArrayDeque<WebViewRequest>()
		private val pending = HashSet<CompletableDeferred<*>>()
		private val requestWaiters = ArrayList<Pair<Regex, CompletableDeferred<WebViewRequest>>>()
		private var failure: Throwable? = null

		// Main thread only
		private var pageLoad: PageLoad? = null
		private val processGone = CompletableDeferred<Unit>()

		override val requests: List<WebViewRequest>
			get() = synchronized(lock) { recorded.toList() }

		init {
			webView.configureForParser(config.userAgent?.sanitizeHeaderValue()?.takeIf { it.isNotBlank() })
			if (config.blockImages) {
				webView.settings.loadsImagesAutomatically = false
				webView.settings.blockNetworkImage = true
			}
			val script = config.startScript?.takeIf { it.isNotBlank() }
			val isScriptAttached = script != null && attachStartScript(script)
			webView.webViewClient = Client(script.takeUnless { isScriptAttached })
			// It is never attached to a window, so pages would see a 0x0 viewport
			val metrics = context.resources.displayMetrics
			webView.measure(
				View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY),
			)
			webView.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
			webView.onResume()
			webView.resumeTimers()
		}

		override suspend fun loadUrl(
			url: String,
			headers: Headers?,
		) {
			val httpUrl = requireHttpUrl(url)
			load(httpUrl) { webView.loadUrl(httpUrl, headers?.toMap().orEmpty()) }
		}

		override suspend fun loadHtml(
			baseUrl: String,
			html: String,
		) {
			val httpUrl = requireHttpUrl(baseUrl)
			load(httpUrl) { webView.loadDataWithBaseURL(httpUrl, html, "text/html", "UTF-8", null) }
		}

		override suspend fun evaluateJs(script: String): String? =
			await { result ->
				webView.evaluateJavascript(script) { result.complete(decodeJsValue(it)) }
			}

		override suspend fun awaitRequest(urlPattern: Regex): WebViewRequest {
			var waiter: Pair<Regex, CompletableDeferred<WebViewRequest>>? = null
			try {
				return await { result ->
					synchronized(lock) {
						val existing = recorded.firstOrNull { urlPattern.containsMatchIn(it.url) }
						if (existing != null) {
							result.complete(existing)
						} else {
							waiter = (urlPattern to result).also { requestWaiters.add(it) }
						}
					}
				}
			} finally {
				synchronized(lock) { waiter?.let { requestWaiters.remove(it) } }
			}
		}

		/** Must be called if the session has not ended normally, so that it does not block the others */
		@MainThread
		suspend fun terminateProcessIfHung() {
			fail(closedException())
			webView.terminateProcessIfHung(processGone)
		}

		@MainThread
		fun close() {
			fail(closedException())
			webView.stopLoading()
			webView.destroy()
		}

		private suspend fun load(
			url: String,
			block: () -> Unit,
		) = await { result ->
			pageLoad = PageLoad(url, result)
			block()
		}

		/** Runs [start] on the main thread and waits until it, or whatever ends the session, completes the result */
		private suspend fun <T> await(start: (CompletableDeferred<T>) -> Unit): T =
			withContext(Dispatchers.Main.immediate) {
				val result = CompletableDeferred<T>()
				synchronized(lock) {
					failure?.let { throw it }
					pending.add(result)
				}
				try {
					start(result)
					result.await()
				} finally {
					synchronized(lock) { pending.remove(result) }
				}
			}

		private fun closedException() = IllegalStateException("WebView session is closed")

		private fun fail(error: Throwable) {
			val interrupted =
				synchronized(lock) {
					if (failure == null) {
						failure = error
					}
					pending.toList()
				}
			interrupted.forEach { it.completeExceptionally(error) }
		}

		@SuppressLint("RequiresFeature")
		private fun attachStartScript(script: String): Boolean {
			if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
				return false
			}
			WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
			return true
		}

		private fun requireHttpUrl(url: String): String = requireNotNull(url.toHttpUrlOrNull()) { "Only http/https URLs are supported" }.toString()

		private fun decodeJsValue(value: String?): String? =
			when {
				value == null || value == "null" -> null
				value.startsWith('"') -> JSONTokener(value).nextValue().toString()
				else -> value
			}

		private class PageLoad(
			val url: String,
			val result: CompletableDeferred<Unit>,
		) {
			var isStarted = false
		}

		private inner class Client(
			private val startScript: String?,
		) : WebViewClient() {
			@Deprecated("Deprecated in Java")
			override fun shouldOverrideUrlLoading(
				view: WebView?,
				url: String?,
			): Boolean = url?.toHttpUrlOrNull() == null

			@WorkerThread
			override fun shouldInterceptRequest(
				view: WebView?,
				request: WebResourceRequest,
			): WebResourceResponse? {
				record(
					WebViewRequest(
						url = request.url.toString(),
						method = request.method ?: "GET",
						headers = request.requestHeaders.orEmpty().toSafeHeaders(),
					),
				)
				return null
			}

			override fun onPageStarted(
				view: WebView,
				url: String?,
				favicon: Bitmap?,
			) {
				pageLoad?.isStarted = true
				if (startScript != null) {
					view.evaluateJavascript(startScript, null)
				}
			}

			override fun onPageFinished(
				view: WebView,
				url: String?,
			) {
				val load = pageLoad ?: return
				// WebView also reports the page that this load has interrupted
				if (load.isStarted || url == load.url) {
					pageLoad = null
					load.result.complete(Unit)
				}
			}

			@Deprecated("Deprecated in Java")
			override fun onReceivedError(
				view: WebView,
				errorCode: Int,
				description: String?,
				failingUrl: String?,
			) = onPageError(description)

			@RequiresApi(Build.VERSION_CODES.M)
			override fun onReceivedError(
				view: WebView,
				request: WebResourceRequest,
				error: WebResourceError,
			) {
				if (request.isForMainFrame) {
					onPageError(error.description)
				}
			}

			@TargetApi(Build.VERSION_CODES.O)
			override fun onRenderProcessGone(
				view: WebView?,
				detail: RenderProcessGoneDetail?,
			): Boolean {
				fail(IOException("WebView process is gone"))
				processGone.complete(Unit)
				return true // the app would be killed otherwise
			}

			private fun onPageError(description: CharSequence?) {
				val load = pageLoad ?: return
				pageLoad = null
				load.result.completeExceptionally(IOException("Cannot load ${load.url}: $description"))
			}
		}

		private fun record(request: WebViewRequest) {
			val waiters =
				synchronized(lock) {
					if (recorded.size == MAX_RECORDED_REQUESTS) {
						recorded.removeFirst()
					}
					recorded.addLast(request)
					requestWaiters.filter { (pattern, _) -> pattern.containsMatchIn(request.url) }
				}
			waiters.forEach { (_, result) -> result.complete(request) }
		}

		private fun Map<String, String>.toSafeHeaders(): Headers {
			val builder = Headers.Builder()
			for ((name, value) in this) {
				try {
					builder.add(name, value)
				} catch (e: IllegalArgumentException) {
					e.printStackTraceDebug()
				}
			}
			return builder.build()
		}

		private companion object {
			const val MAX_RECORDED_REQUESTS = 500
		}
	}
