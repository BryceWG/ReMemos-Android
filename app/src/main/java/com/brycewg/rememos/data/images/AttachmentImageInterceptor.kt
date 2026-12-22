package com.brycewg.rememos.data.images

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds the PAT only when the current hop is same-origin as the configured Memos server.
 * Redirects are followed manually so each hop is re-authorized independently; a cross-origin
 * redirect therefore never carries the bearer header. OkHttp's automatic redirects are expected
 * to be disabled on the client using this interceptor.
 */
class AttachmentImageInterceptor(
    private val authStore: ImageAuthStore,
    private val maxRedirects: Int = 5,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var url = chain.request().url
        var redirects = 0
        while (true) {
            val requestBuilder = chain.request().newBuilder()
                .url(url)
                .removeHeader("Authorization")
            authStore.authorizationFor(url.toString())?.let { auth ->
                requestBuilder.header("Authorization", auth)
            }
            val response = chain.proceed(requestBuilder.build())
            if (response.code !in REDIRECT_CODES) return response
            val location = response.header("Location")
            if (location.isNullOrBlank() || redirects >= maxRedirects) return response
            val next = url.resolve(location) ?: return response
            if (next.scheme != "http" && next.scheme != "https") return response
            response.close()
            url = next
            redirects++
        }
    }

    companion object {
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
