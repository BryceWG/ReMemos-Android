package com.brycewg.rememos.domain.model

data class AccountInfo(
    val serverUrl: String,
    val username: String,
    val displayName: String = "",
)
