package com.brycewg.rememos.domain.model

import java.net.URI
import java.util.Locale

/** Only explicit web and mail links may be handed to an external application. */
fun isAllowedExternalUri(raw: String): Boolean {
    val uri = try {
        URI(raw.trim())
    } catch (_: Exception) {
        return false
    }
    return when (uri.scheme?.lowercase(Locale.ROOT)) {
        "http", "https" -> !uri.host.isNullOrBlank()
        "mailto" -> !uri.schemeSpecificPart.isNullOrBlank()
        else -> false
    }
}
