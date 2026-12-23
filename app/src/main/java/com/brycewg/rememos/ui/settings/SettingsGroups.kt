package com.brycewg.rememos.ui.settings

enum class SettingsGroup(val id: String, val title: String, val summary: String) {
    ACCOUNT("account", "账号与连接", "查看账号、服务器与退出登录"),
    APPEARANCE("appearance", "外观与字体", "主题、字体、字号与预览"),
    WRITING("writing", "写作与偏好", "默认可见性、换行与折叠"),
    AI("ai", "AI 助手", "对话与 Embedding 模型配置"),
    UPDATE("update", "版本与更新", "当前版本与更新源");

    companion object {
        fun fromId(id: String): SettingsGroup? = entries.firstOrNull { it.id == id }
    }
}
