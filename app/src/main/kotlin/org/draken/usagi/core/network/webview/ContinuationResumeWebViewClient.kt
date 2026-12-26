package org.draken.usagi.core.network.webview

import android.webkit.WebView
import kotlinx.coroutines.CancellableContinuation
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume

open class ContinuationResumeWebViewClient(
	private val continuation: Continuation<Unit>,
	onProcessGone: (WebView) -> Unit,
) : RenderProcessAwareClient(onProcessGone) {
	override fun onPageFinished(
		view: WebView?,
		url: String?,
	) {
		resumeContinuation(view)
	}

	protected fun resumeContinuation(view: WebView?) {
		if (continuation !is CancellableContinuation || continuation.isActive) {
			view?.webViewClient = RenderProcessAwareClient(onProcessGone) // reset to default
			continuation.resume(Unit)
		}
	}
}
