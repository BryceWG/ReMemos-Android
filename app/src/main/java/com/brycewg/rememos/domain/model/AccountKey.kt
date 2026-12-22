package com.brycewg.rememos.domain.model

/** Resource name returned by `/api/auth/me`, falling back to username for older servers. */
fun AccountInfo.userResource(): String = name.trim().ifBlank { username.trim() }

/**
 * Compares a memo's creator resource against the current user. Servers that omit `users/{name}`
 * resource names fall back to the username, so compare both sides with the `users/` prefix
 * removed as well as raw.
 */
fun isOwnedByUser(creator: String, currentUserResource: String): Boolean {
    val c = creator.trim()
    val u = currentUserResource.trim()
    if (c.isEmpty() || u.isEmpty()) return false
    if (c == u) return true
    val creatorId = c.removePrefix("users/")
    val userId = u.removePrefix("users/")
    return creatorId.isNotEmpty() && creatorId == userId
}

/**
 * Stable storage owner key binding local data to the normalized server URL and the user's
 * resource name (falling back to username only when an older server omits the resource name).
 */
fun AccountInfo.accountKey(): String {
    val server = serverUrl.trim().trimEnd('/').lowercase()
    return "$server|${userResource()}"
}
