package org.draken.usagi.core.network.webview

import android.content.Context
import android.util.AndroidRuntimeException
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.annotation.MainThread
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.draken.usagi.core.exceptions.CloudFlareException
import org.draken.usagi.core.network.CommonHeaders
import org.draken.usagi.core.network.cookies.MutableCookieJar
import org.draken.usagi.core.network.proxy.ProxyProvider
import org.draken.usagi.core.parser.MangaParserRepository
import org.draken.usagi.core.parser.MangaRepository
import org.draken.usagi.core.util.ext.configureForParser
import org.draken.usagi.core.util.ext.printStackTraceDebug
import tsuki.model.MangaSource
import tsuki.util.runCatchingCancellable
import tsuki.webview.WebViewSession
import tsuki.webview.WebViewSessionConfig
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.SocketTimeoutException
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class WebViewExecutor
	@Inject
	constructor(
		@ApplicationContext private val context: Context,
		private val proxyProvider: ProxyProvider,
		private val cookieJar: MutableCookieJar,
		private val mangaRepositoryFactoryProvider: Provider<MangaRepository.Factory>,
	) {
		private var webViewCached: WeakReference<WebView>? = null
		private val mutex = Mutex()

		// Belong to the cached WebView, main thread only
		private var processGone = CompletableDeferred<Unit>()
		private var pendingCallback: CancellableContinuation<*>? = null

		private val sessionSemaphore = Semaphore(MAX_SESSIONS)

		val defaultUserAgent: String? by lazy {
			try {
				WebSettings.getDefaultUserAgent(context)
			} catch (e: AndroidRuntimeException) {
				e.printStackTraceDebug()
				// Probably WebView is not available
				null
			}
		}

		suspend fun evaluateJs(
			baseUrl: String?,
			script: String,
		): String? =
			withCachedWebView { webView ->
				if (!baseUrl.isNullOrEmpty()) {
					awaitCallback { cont ->
						webView.webViewClient = ContinuationResumeWebViewClient(cont, ::onProcessGone)
						webView.loadDataWithBaseURL(baseUrl, " ", "text/html", null, null)
					}
				}
				awaitCallback { cont ->
					webView.evaluateJavascript(script) { result ->
						if (cont.isActive) {
							cont.resume(result?.takeUnless { it == "null" })
						}
					}
				}
			}

		suspend fun <T> withSession(
			config: WebViewSessionConfig,
			block: suspend WebViewSession.() -> T,
		): T =
			sessionSemaphore
				.withPermit {
					val timeout = config.timeout.coerceAtMost(MAX_SESSION_TIMEOUT)
					// The result is wrapped because block may return null too
					val result = withTimeoutOrNull(timeout) { Result.success(runSession(config, block)) }
					result ?: throw SocketTimeoutException("WebView session timed out after $timeout ms")
				}.getOrThrow()

		private suspend fun <T> runSession(
			config: WebViewSessionConfig,
			block: suspend WebViewSession.() -> T,
		): T {
			var session: WebViewSessionImpl? = null
			try {
				withContext(Dispatchers.Main.immediate) {
					proxyProvider.applyWebViewConfig()
					session = WebViewSessionImpl(context, config)
				}
				return checkNotNull(session).block()
			} catch (e: Throwable) {
				withContext(NonCancellable + Dispatchers.Main.immediate) { session?.terminateProcessIfHung() }
				throw e
			} finally {
				withContext(NonCancellable + Dispatchers.Main.immediate) { session?.close() }
			}
		}

		suspend fun tryResolveCaptcha(
			exception: CloudFlareException,
			timeout: Long,
		): Boolean =
			runCatchingCancellable {
				withCachedWebView { webView ->
					exception.source.getUserAgent()?.let {
						webView.settings.userAgentString = it
					}
					withTimeout(timeout) {
						awaitCallback { cont ->
							webView.webViewClient =
								CaptchaContinuationClient(
									cookieJar = cookieJar,
									targetUrl = exception.url,
									continuation = cont,
									onProcessGone = ::onProcessGone,
								)
							webView.loadUrl(exception.url)
						}
					}
				}
			}.onFailure { e ->
				exception.addSuppressed(e)
				e.printStackTraceDebug()
			}.isSuccess

		private suspend fun <T> withCachedWebView(block: suspend (WebView) -> T): T =
			mutex.withLock {
				withContext(Dispatchers.Main.immediate) {
					val webView = obtainWebView()
					try {
						block(webView)
					} catch (e: Throwable) {
						withContext(NonCancellable) { webView.terminateProcessIfHung(processGone) }
						throw e
					} finally {
						if (webViewCached?.get() === webView) {
							webView.reset()
						}
					}
				}
			}

		/** Waits for a callback of the cached WebView, fails if its process is gone */
		@MainThread
		private suspend fun <T> awaitCallback(block: (CancellableContinuation<T>) -> Unit): T =
			try {
				suspendCancellableCoroutine { cont ->
					pendingCallback = cont
					block(cont)
				}
			} finally {
				pendingCallback = null
			}

		@MainThread
		private fun onProcessGone(webView: WebView) {
			if (webViewCached?.get() === webView) {
				webViewCached = null
				processGone.complete(Unit)
				pendingCallback
					?.takeIf { it.isActive }
					?.resumeWithException(IOException("WebView process is gone"))
			}
			webView.destroy()
		}

		private suspend fun obtainWebView(): WebView {
			webViewCached?.get()?.let {
				return it
			}
			return withContext(Dispatchers.Main.immediate) {
				webViewCached?.get()?.let {
					return@withContext it
				}
				WebView(context).also {
					it.configureForParser(null)
					it.webViewClient = RenderProcessAwareClient(::onProcessGone)
					webViewCached = WeakReference(it)
					processGone = CompletableDeferred()
					proxyProvider.applyWebViewConfig()
					it.onResume()
					it.resumeTimers()
				}
			}
		}

		private fun MangaSource.getUserAgent(): String? {
			val repository = mangaRepositoryFactoryProvider.get().create(this) as? MangaParserRepository
			return repository?.getRequestHeaders()?.get(CommonHeaders.USER_AGENT)
		}

		@MainThread
		private fun WebView.reset() {
			stopLoading()
			webViewClient = RenderProcessAwareClient(::onProcessGone)
			settings.userAgentString = defaultUserAgent
			loadDataWithBaseURL(null, " ", "text/html", null, null)
			clearHistory()
		}

		private companion object {
			const val MAX_SESSIONS = 2
			const val MAX_SESSION_TIMEOUT = 60_000L
		}
	}
