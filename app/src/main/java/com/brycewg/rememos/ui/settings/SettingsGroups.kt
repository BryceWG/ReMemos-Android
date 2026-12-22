package com.brycewg.rememos.ui.settings

enum class SettingsGroup(val id: String, val title: String, val summary: String) {
    ACCOUNT("account", "账号与连接", "查看当前账号、服务器地址与退出登录"),
    APPEARANCE("appearance", "外观与字体", "主题、分角色字体、字号与排版预览"),
    WRITING("writing", "写作与偏好", "默认可见性、换行、长笔记折叠与默认预览"),
    AI("ai", "AI 助手", "对话与 Embedding 模型、密钥、润色预设与向量库"),
    UPDATE("update", "版本与更新", "当前版本、启动检查与自定义 version.json 地址");

    companion object {
        fun fromId(id: String): SettingsGroup? = entries.firstOrNull { it.id == id }
    }
}
