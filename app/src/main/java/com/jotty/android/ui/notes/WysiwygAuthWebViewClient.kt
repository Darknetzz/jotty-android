package com.jotty.android.ui.notes

import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.jotty.android.util.createNoteImageAuthClient
import com.jotty.android.util.wysiwygMediaRequestUrl
import okhttp3.Request

/**
 * Loads same-host / Jotty media images in the WYSIWYG WebView with [x-api-key] auth
 * (and optional custom headers), matching [com.jotty.android.util.createNoteImageLoader]
 * behavior for note view mode.
 */
internal class WysiwygAuthWebViewClient(
    private val baseUrl: String?,
    apiKey: String?,
    capabilitiesKey: String?,
    customHeaders: Map<String, String> = emptyMap(),
    private val onPageFinished: (WebView?) -> Unit,
    private val onRendererGone: () -> Unit,
) : WebViewClient() {
    private val authClient = createNoteImageAuthClient(baseUrl, apiKey, capabilitiesKey, customHeaders)

    override fun onPageFinished(
        view: WebView?,
        url: String?,
    ) {
        onPageFinished(view)
    }

    override fun onRenderProcessGone(
        view: WebView?,
        detail: RenderProcessGoneDetail?,
    ): Boolean {
        onRendererGone()
        return true
    }

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse? {
        val client = authClient ?: return super.shouldInterceptRequest(view, request)
        val mediaUrl = if (request.isForMainFrame) null else wysiwygMediaRequestUrl(request.url.toString(), baseUrl)
        if (mediaUrl != null) {
            return runCatching {
                val response =
                    client.newCall(
                        Request.Builder().url(mediaUrl).build(),
                    ).execute()
                if (!response.isSuccessful) return super.shouldInterceptRequest(view, request)
                val body = response.body ?: return super.shouldInterceptRequest(view, request)
                val mime = response.header("Content-Type")?.substringBefore(';')?.trim()
                WebResourceResponse(
                    mime,
                    response.header("Content-Encoding"),
                    body.byteStream(),
                )
            }.getOrNull() ?: super.shouldInterceptRequest(view, request)
        }
        return super.shouldInterceptRequest(view, request)
    }
}
