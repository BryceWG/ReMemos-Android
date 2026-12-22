package com.brycewg.rememos.domain.model

data class AccountInfo(
    val serverUrl: String,
    val username: String,
    val displayName: String = "",
    /** Resource name returned by `/api/auth/me`, e.g. `users/1`. */
    val name: String = "",
)
