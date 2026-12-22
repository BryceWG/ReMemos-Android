package com.brycewg.rememos.ui.navigation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
sealed interface Route : NavKey {
    @Serializable
    @SerialName("login")
    data object Login : Route

    @Serializable
    @SerialName("shell")
    data object Shell : Route

    @Serializable
    @SerialName("detail")
    data class Detail(val name: String) : Route

    @Serializable
    @SerialName("editor")
    data class Editor(val name: String? = null) : Route

    @Serializable
    @SerialName("search")
    data object Search : Route

    @Serializable
    @SerialName("settings_group")
    data class SettingsGroup(val groupId: String) : Route
}
