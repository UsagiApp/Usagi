package org.draken.usagi.core.network.webview

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.os.Build
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

private const val HANG_TIMEOUT = 5_000L
private const val TERMINATE_TIMEOUT = 2_000L

/**
 * All WebViews of the app share a single render process.
 * If any of them does not handle its death, the system kills the whole app
 */
open class RenderProcessAwareClient(
	protected val onProcessGone: (WebView) -> Unit,
) : WebViewClient() {
	@TargetApi(Build.VERSION_CODES.O)
	override fun onRenderProcessGone(
		view: WebView?,
		detail: RenderProcessGoneDetail?,
	): Boolean {
		view?.let(onProcessGone)
		return true
	}
}

/**
 * An endless script blocks every WebView of the app, even after its own WebView is destroyed.
 * The only way to stop it is to terminate the render process, a new one is started on demand.
 *
 * @param processGone must be completed from [WebViewClient.onRenderProcessGone] of this WebView
 */
@SuppressLint("RequiresFeature")
@MainThread
suspend fun WebView.terminateProcessIfHung(processGone: Deferred<Unit>) {
	if (processGone.isCompleted) {
		return
	}
	stopLoading()
	val response = CompletableDeferred<Unit>()
	evaluateJavascript("1") { response.complete(Unit) }
	val isResponsive =
		withTimeoutOrNull(HANG_TIMEOUT) {
			select {
				response.onAwait { true }
				processGone.onAwait { true }
			}
		} ?: false
	if (
		!isResponsive &&
		WebViewFeature.isFeatureSupported(WebViewFeature.GET_WEB_VIEW_RENDERER) &&
		WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_TERMINATE) &&
		WebViewCompat.getWebViewRenderProcess(this)?.terminate() == true
	) {
		// A WebView created before this moment may join the dying process
		withTimeoutOrNull(TERMINATE_TIMEOUT) { processGone.await() }
	}
}
