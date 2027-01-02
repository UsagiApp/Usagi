package org.draken.usagi.browser

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.widget.Toast
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.draken.usagi.R
import org.draken.usagi.core.model.MangaSource
import org.draken.usagi.core.nav.AppRouter
import org.draken.usagi.core.network.CommonHeaders
import org.draken.usagi.core.network.proxy.ProxyProvider
import org.draken.usagi.core.network.webview.adblock.AdBlock
import org.draken.usagi.core.parser.MangaParserRepository
import org.draken.usagi.core.parser.MangaRepository
import org.draken.usagi.core.ui.BaseActivity
import org.draken.usagi.core.util.ext.configureForParser
import org.draken.usagi.core.util.ext.consumeAll
import org.draken.usagi.databinding.ActivityBrowserBinding
import tsuki.model.MangaSource
import tsuki.util.nullIfEmpty
import javax.inject.Inject

@AndroidEntryPoint
abstract class BaseBrowserActivity :
	BaseActivity<ActivityBrowserBinding>(),
	BrowserCallback {
	@Inject
	lateinit var proxyProvider: ProxyProvider

	@Inject
	lateinit var mangaRepositoryFactory: MangaRepository.Factory

	@Inject
	lateinit var adBlock: AdBlock

	private lateinit var onBackPressedCallback: WebViewBackPressedCallback

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!setContentViewWebViewSafe { ActivityBrowserBinding.inflate(layoutInflater) }) {
			return
		}
		viewBinding.webView.webChromeClient = ProgressChromeClient(viewBinding.progressBar)
		onBackPressedCallback = WebViewBackPressedCallback(viewBinding.webView)
		onBackPressedDispatcher.addCallback(onBackPressedCallback)

		val mangaSource = MangaSource(intent?.getStringExtra(AppRouter.KEY_SOURCE))
		val repository = mangaRepositoryFactory.create(mangaSource) as? MangaParserRepository
		val userAgent =
			intent?.getStringExtra(AppRouter.KEY_USER_AGENT)?.nullIfEmpty()
				?: repository?.getRequestHeaders()?.get(CommonHeaders.USER_AGENT)
		viewBinding.webView.configureForParser(userAgent)

		if (adBlock.isEnabled) {
			if (!adBlock.hasRulesets) {
				startService(Intent(this, AdListUpdateService::class.java))
			}
			// Load the filters before the first page needs them.
			lifecycleScope.launch(Dispatchers.Default) { adBlock.load() }
		}

		onCreate2(savedInstanceState, mangaSource, repository)
	}

	protected abstract fun onCreate2(
		savedInstanceState: Bundle?,
		source: MangaSource,
		repository: MangaParserRepository?,
	)

	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		val type = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
		val barsInsets = insets.getInsets(type)
		viewBinding.webView.updatePadding(
			left = barsInsets.left,
			right = barsInsets.right,
			bottom = barsInsets.bottom,
		)
		viewBinding.appbar.updatePadding(
			left = barsInsets.left,
			right = barsInsets.right,
			top = barsInsets.top,
		)
		return insets.consumeAll(type)
	}

	override fun onPause() {
		runCatching { CookieManager.getInstance().flush() }
		viewBinding.webView.onPause()
		super.onPause()
	}

	override fun onResume() {
		super.onResume()
		viewBinding.webView.onResume()
	}

	override fun onDestroy() {
		super.onDestroy()
		if (hasViewBinding()) {
			runCatching { CookieManager.getInstance().flush() }
			viewBinding.webView.stopLoading()
			viewBinding.webView.destroy()
		}
	}

	override fun onLoadingStateChanged(isLoading: Boolean) {
		viewBinding.progressBar.isVisible = isLoading
	}

	override fun onTitleChanged(
		title: CharSequence,
		subtitle: CharSequence?,
	) {
		this.title = title
		supportActionBar?.subtitle = subtitle
	}

	override fun onRenderProcessGone() {
		// This WebView cannot be used anymore
		Toast.makeText(this, R.string.error_occurred, Toast.LENGTH_SHORT).show()
		finish()
	}

	override fun onHistoryChanged() {
		onBackPressedCallback.onHistoryChanged()
	}
}
