// ROJ additions © 2026 ROJ (@rojbots) · SPDX-License-Identifier: Apache-2.0
package mihon.feature.support

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import eu.kanade.tachiyomi.ui.reader.roj.RojUi

fun openRojGuide(context: Context, section: String = "start") {
    context.startActivity(Intent(context, RojGuideActivity::class.java).putExtra("section", section))
}

/** The same static guide ships in the APK and on GitHub Pages. No script or network access is needed. */
class RojGuideActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = if (resources.configuration.locales[0].language == "ar") "ar" else "index"
        val section = intent.getStringExtra("section")?.takeIf { it.matches(Regex("[a-z-]+")) } ?: "start"
        val browser = WebView(this).apply {
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "file" && uri.path in listOf("/android_asset/ar.html", "/android_asset/index.html")) {
                        return false
                    }
                    if (request.isForMainFrame && uri.scheme in listOf("https", "mailto")) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, uri))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, RojUi.translate("غير متوفر"), Toast.LENGTH_SHORT).show()
                        }
                    }
                    return true
                }
            }
            loadUrl("file:///android_asset/$page.html#$section")
        }
        onBackPressedDispatcher.addCallback(this) {
            if (browser.canGoBack()) browser.goBack() else finish()
        }
        setContent {
            AndroidView(factory = { browser }, modifier = Modifier.safeDrawingPadding(), onRelease = { it.destroy() })
        }
    }
}
