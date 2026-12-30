package com.prempoddar.oaf.ui

import android.app.Application
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.prempoddar.oaf.ui.browser.configureHtmlPreview
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HtmlThumbTest {
    @Test fun htmlPreviewLoadsWithTheViewersSettings() {
        val view = WebView(ApplicationProvider.getApplicationContext())
        val html = "<h1>Hello</h1><script>document.title='x'</script>"
        configureHtmlPreview(view, html, "file:///data/docs/")

        val s = view.settings
        assertThat(s.javaScriptEnabled).isTrue()
        assertThat(s.domStorageEnabled).isTrue()
        assertThat(s.allowFileAccess).isTrue()
        assertThat(s.blockNetworkLoads).isTrue()
        assertThat(s.loadWithOverviewMode).isTrue()
        assertThat(s.useWideViewPort).isTrue()
        val loaded = Shadows.shadowOf(view).lastLoadDataWithBaseURL
        assertThat(loaded).isNotNull()
        assertThat(loaded.data).isEqualTo(html)
        assertThat(loaded.baseUrl).isEqualTo("file:///data/docs/")
        assertThat(loaded.mimeType).isEqualTo("text/html")
        assertThat(loaded.encoding).isEqualTo("utf-8")
    }
}
