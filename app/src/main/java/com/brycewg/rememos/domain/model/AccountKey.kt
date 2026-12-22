package com.brycewg.rememos.domain.model

/**
 * Stable storage owner key binding local data to the normalized server URL and the user's
 * resource name (falling back to username only when an older server omits the resource name).
 */
fun AccountInfo.accountKey(): String {
    val server = serverUrl.trim().trimEnd('/').lowercase()
    val userResource = name.trim().ifBlank { username.trim() }
    return "$server|$userResource"
}
