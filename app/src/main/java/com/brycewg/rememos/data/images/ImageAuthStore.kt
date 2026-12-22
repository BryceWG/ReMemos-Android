package com.brycewg.rememos.data.images

import com.brycewg.rememos.data.remote.memos.isSameOriginUrl

/**
 * Holds the active server origin and PAT for Coil image requests. Authorization is only returned
 * for same-origin URLs so external image links and third-party CDNs never receive the token.
 */
class ImageAuthStore {
    @Volatile
    private var baseUrl: String = ""

    @Volatile
    private var token: String = ""

    fun update(serverUrl: String, pat: String) {
        baseUrl = serverUrl.trim()
        token = pat.trim()
    }

    fun clear() {
        baseUrl = ""
        token = ""
    }

    fun authorizationFor(url: String): String? {
        val currentBase = baseUrl
        val currentToken = token
        if (currentBase.isEmpty() || currentToken.isEmpty()) return null
        return if (isSameOriginUrl(currentBase, url)) "Bearer $currentToken" else null
    }
}
