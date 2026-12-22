package com.brycewg.rememos.domain.model

/** Resource name returned by `/api/auth/me`, falling back to username for older servers. */
fun AccountInfo.userResource(): String = name.trim().ifBlank { username.trim() }

/**
 * Stable storage owner key binding local data to the normalized server URL and the user's
 * resource name (falling back to username only when an older server omits the resource name).
 */
fun AccountInfo.accountKey(): String {
    val server = serverUrl.trim().trimEnd('/').lowercase()
    return "$server|${userResource()}"
}
