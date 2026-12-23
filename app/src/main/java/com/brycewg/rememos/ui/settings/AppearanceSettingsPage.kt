package com.brycewg.rememos.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.prefs.DEFAULT_EDITOR_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.DEFAULT_NOTE_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.DEFAULT_UI_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.MAX_EDITOR_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.MAX_NOTE_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.MAX_UI_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.MIN_EDITOR_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.MIN_NOTE_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.MIN_UI_FONT_SIZE
import com.brycewg.rememos.data.local.prefs.UserPreferences
import com.brycewg.rememos.domain.model.FONT_CATALOG
import com.brycewg.rememos.domain.model.FontRole
import com.brycewg.rememos.domain.model.curatedFontKey
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.ui.markdown.MarkdownContent
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.services.LocalReMemosServices
import com.brycewg.rememos.ui.theme.ThemePreferences
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AddCircle
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Remove2
import top.yukonga.miuix.kmp.icon.symbol.Reset
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AppearanceSettingsPage(
    themePreferences: ThemePreferences,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onMonetEnabledChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val services = LocalReMemosServices.current
    val prefs by services.appPreferences.preferences.collectAsStateWithLifecycle(
        initialValue = UserPreferences(),
    )
    val installed by services.fontManager.installed.collectAsStateWithLifecycle(
        initialValue = emptyList(),
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var selectedRole by rememberSaveable { mutableStateOf(FontRole.NOTE.name) }
    val role = runCatching { FontRole.valueOf(selectedRole) }.getOrDefault(FontRole.NOTE)
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val themeModeOptions = listOf(
        stringResource(R.string.settings_theme_mode_system),
        stringResource(R.string.settings_theme_mode_light),
        stringResource(R.string.settings_theme_mode_dark),
    )

    fun familyFor(preference: UserPreferences, target: FontRole): String = when (target) {
        FontRole.UI -> preference.uiFontFamily
        FontRole.EDITOR -> preference.editorFontFamily
        FontRole.NOTE -> preference.noteFontFamily
        FontRole.CODE -> preference.codeFontFamily
    }

    fun roleSizeFor(preference: UserPreferences, target: FontRole): Int = when (target) {
        FontRole.UI -> preference.uiFontSize
        FontRole.EDITOR -> preference.editorFontSize
        FontRole.NOTE -> preference.noteFontSize
        FontRole.CODE -> preference.noteFontSize
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        scope.launch {
            val result = services.fontManager.importFromUri(uri)
            importing = false
            result.onSuccess { font ->
                services.appPreferences.setFontFamily(role, font.key)
                snackbarHostState.showSnackbar("已导入并应用到「${role.title}」：${font.displayName}")
            }.onFailure { error ->
                snackbarHostState.showSnackbar("导入字体失败：${error.message ?: "请检查文件格式"}")
            }
        }
    }

    SettingsSubpageScaffold(
        title = "外观与字体",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) { innerPadding, scrollConnection ->
        SettingsLazyColumn(innerPadding, scrollConnection = scrollConnection) {
            item(key = "appearance-theme") {
                SettingsSectionTitle("界面主题")
                SettingsPreferenceCard {
                    OverlayDropdownPreference(
                        items = themeModeOptions,
                        selectedIndex = AppThemeMode.entries.indexOf(themePreferences.mode),
                        onSelectedIndexChange = { index ->
                            onThemeModeChange(AppThemeMode.entries.getOrElse(index) { AppThemeMode.FollowSystem })
                        },
                        title = stringResource(R.string.settings_theme_mode_title),
                        summary = stringResource(R.string.settings_theme_mode_summary),
                    )
                    SwitchPreference(
                        title = stringResource(R.string.settings_monet_title),
                        summary = stringResource(R.string.settings_monet_summary),
                        checked = themePreferences.monetEnabled,
                        onCheckedChange = onMonetEnabledChange,
                    )
                }
            }

            item(key = "appearance-roles") {
                SettingsSectionTitle("分角色字体")
                SettingsCard {
                    SettingsHint("为界面、编辑器、笔记正文与代码块分别选择字体；点击卡片后在下方切换。")
                    val roleEntries = FontRole.entries
                    for (rowStart in roleEntries.indices step 2) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (index in rowStart until minOf(rowStart + 2, roleEntries.size)) {
                                val item = roleEntries[index]
                                val selected = item == role
                                val currentKey = familyFor(prefs, item)
                                val family = services.fontManager.fontFamilyFor(currentKey)
                                val display = services.fontManager.displayNameFor(currentKey)
                                val scheme = MiuixTheme.colorScheme
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) scheme.surfaceContainer else scheme.surface)
                                        .border(
                                            1.dp,
                                            if (selected) scheme.primary else scheme.outline.copy(alpha = 0.5f),
                                            RoundedCornerShape(10.dp),
                                        )
                                        .clickable { selectedRole = item.name }
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MiuixTheme.textStyles.body2,
                                        fontWeight = FontWeight.SemiBold,
                                        color = scheme.onSurface,
                                    )
                                    Text(
                                        text = display,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = scheme.primary,
                                        maxLines = 1,
                                    )
                                    val specimenStyle = MiuixTheme.textStyles.footnote1.copy(
                                        color = scheme.onSurface,
                                        fontFamily = family ?: MiuixTheme.textStyles.footnote1.fontFamily,
                                    )
                                    Text(
                                        text = when (item) {
                                            FontRole.UI -> "时间线 · 标签 · 2026"
                                            FontRole.EDITOR -> "此刻的想法 #灵感"
                                            FontRole.NOTE -> "落霞与孤鹜齐飞"
                                            FontRole.CODE -> "func main() { 42 }"
                                        },
                                        style = specimenStyle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.description,
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = scheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "appearance-picker") {
                SettingsCard {
                    SettingsHint("正在为「${role.title}」选择字体；选择会立即生效并持久化。")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsActionPill(
                            label = "系统默认",
                            selected = familyFor(prefs, role).isBlank(),
                            onClick = {
                                scope.launch { services.appPreferences.setFontFamily(role, "") }
                            },
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (importing) {
                                IconButton(onClick = {}, enabled = false) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                }
                            } else {
                                ReMemosIconButton(
                                    symbol = MiuixIcons.Symbol.Import,
                                    contentDescription = stringResource(R.string.settings_import_font),
                                    enabled = !importing,
                                    onClick = {
                                        importLauncher.launch(
                                            arrayOf(
                                                "font/ttf",
                                                "font/otf",
                                                "font/ttc",
                                                "application/x-font-ttf",
                                                "application/octet-stream",
                                            ),
                                        )
                                    },
                                )
                            }
                            ReMemosIconButton(
                                symbol = MiuixIcons.Symbol.Reset,
                                contentDescription = stringResource(R.string.settings_reset_fonts),
                                onClick = {
                                    scope.launch {
                                        services.appPreferences.resetFontFamilies()
                                        snackbarHostState.showSnackbar("已恢复全部角色为系统默认字体")
                                    }
                                },
                            )
                        }
                    }
                    val allChoices = installed
                    if (allChoices.isEmpty()) {
                        SettingsHint("尚未安装精选字体或导入本地字体。")
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (font in allChoices) {
                                val selected = familyFor(prefs, role) == font.key
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(
                                            1.dp,
                                            if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.outline.copy(alpha = 0.4f),
                                            RoundedCornerShape(8.dp),
                                        )
                                        .clickable {
                                            scope.launch {
                                                services.appPreferences.setFontFamily(role, font.key)
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = font.displayName,
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.onSurface,
                                        )
                                        SettingsHint(if (font.spec != null) font.spec.category else "本地导入")
                                    }
                                    if (selected) {
                                        Icon(
                                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                                            contentDescription = stringResource(R.string.settings_font_in_use),
                                            tint = MiuixTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "appearance-catalog") {
                SettingsSectionTitle("精选开源字体库（OFL 1.1）")
                SettingsCard {
                    SettingsHint("下载地址均为固定 HTTPS；写入前校验字体文件头与大小上限，失败不会留下损坏文件。")
                    for (spec in FONT_CATALOG) {
                        val installedEntry = installed.firstOrNull { it.spec?.id == spec.id }
                        val isInstalled = installedEntry != null
                        val applied = familyFor(prefs, role) == curatedFontKey(spec)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.surface)
                                .border(
                                    1.dp,
                                    MiuixTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = spec.name,
                                        style = MiuixTheme.textStyles.body2,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.onSurface,
                                    )
                                    SettingsHint("${spec.category} · ${spec.license}")
                                }
                                if (isInstalled) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        ReMemosIconButton(
                                            symbol = MiuixIcons.Symbol.Ok,
                                            contentDescription = if (applied) {
                                                stringResource(R.string.settings_font_in_use)
                                            } else {
                                                stringResource(R.string.settings_apply_font, role.title)
                                            },
                                            enabled = !applied,
                                            tint = MiuixTheme.colorScheme.primary,
                                            onClick = {
                                                scope.launch {
                                                    services.appPreferences.setFontFamily(
                                                        role,
                                                        curatedFontKey(spec),
                                                    )
                                                }
                                            },
                                        )
                                        ReMemosIconButton(
                                            symbol = MiuixIcons.Symbol.Delete,
                                            contentDescription = stringResource(R.string.settings_remove_font),
                                            tint = MiuixTheme.colorScheme.error,
                                            onClick = {
                                                scope.launch {
                                                    val key = curatedFontKey(spec)
                                                    if (prefs.uiFontFamily == key) {
                                                        services.appPreferences.setFontFamily(FontRole.UI, "")
                                                    }
                                                    if (prefs.editorFontFamily == key) {
                                                        services.appPreferences.setFontFamily(FontRole.EDITOR, "")
                                                    }
                                                    if (prefs.noteFontFamily == key) {
                                                        services.appPreferences.setFontFamily(FontRole.NOTE, "")
                                                    }
                                                    if (prefs.codeFontFamily == key) {
                                                        services.appPreferences.setFontFamily(FontRole.CODE, "")
                                                    }
                                                    services.fontManager.deleteFont(key)
                                                    snackbarHostState.showSnackbar("已移除字体：${spec.name}")
                                                }
                                            },
                                        )
                                    }
                                } else if (downloadingId == spec.id) {
                                    IconButton(onClick = {}, enabled = false) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    ReMemosIconButton(
                                        symbol = MiuixIcons.Symbol.Download,
                                        contentDescription = stringResource(R.string.settings_download_font),
                                        enabled = downloadingId == null,
                                        tint = MiuixTheme.colorScheme.primary,
                                        onClick = {
                                            downloadingId = spec.id
                                            scope.launch {
                                                val result = services.fontManager.downloadCurated(spec)
                                                downloadingId = null
                                                result.onSuccess {
                                                    services.appPreferences.setFontFamily(
                                                        role,
                                                        curatedFontKey(spec),
                                                    )
                                                    snackbarHostState.showSnackbar("已下载并应用：${spec.name}")
                                                }.onFailure { error ->
                                                    snackbarHostState.showSnackbar(
                                                        "下载字体失败：${error.message ?: "请检查网络"}",
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                            SettingsHint(spec.description)
                            val sampleFamily = if (isInstalled) {
                                services.fontManager.fontFamilyFor(curatedFontKey(spec))
                            } else {
                                null
                            }
                            Text(
                                text = spec.sample,
                                style = MiuixTheme.textStyles.body2.copy(
                                    fontFamily = sampleFamily ?: MiuixTheme.textStyles.body2.fontFamily,
                                ),
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            item(key = "appearance-sizes") {
                SettingsSectionTitle("字体大小")
                SettingsCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "独立字号",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            SettingsHint("界面、编辑器与笔记正文字号相互独立，调整后立即全局生效。")
                        }
                        ReMemosIconButton(
                            symbol = MiuixIcons.Symbol.Reset,
                            contentDescription = stringResource(R.string.settings_reset_font_size),
                            onClick = {
                                scope.launch {
                                    services.appPreferences.setTypography(
                                        DEFAULT_UI_FONT_SIZE,
                                        DEFAULT_EDITOR_FONT_SIZE,
                                        DEFAULT_NOTE_FONT_SIZE,
                                        prefs.preserveLineBreaks,
                                        prefs.collapseHeightDp,
                                        prefs.composerPreview,
                                    )
                                }
                            },
                        )
                    }
                    FontSizeRow(
                        title = "界面字号 (UI)",
                        description = "标签、按钮与日期元信息",
                        value = prefs.uiFontSize,
                        min = MIN_UI_FONT_SIZE,
                        max = MAX_UI_FONT_SIZE,
                        onChange = { next ->
                            scope.launch {
                                services.appPreferences.setTypography(
                                    next,
                                    prefs.editorFontSize,
                                    prefs.noteFontSize,
                                    prefs.preserveLineBreaks,
                                    prefs.collapseHeightDp,
                                    prefs.composerPreview,
                                )
                            }
                        },
                    )
                    FontSizeRow(
                        title = "编辑器字号",
                        description = "写作输入框与行内编辑",
                        value = prefs.editorFontSize,
                        min = MIN_EDITOR_FONT_SIZE,
                        max = MAX_EDITOR_FONT_SIZE,
                        onChange = { next ->
                            scope.launch {
                                services.appPreferences.setTypography(
                                    prefs.uiFontSize,
                                    next,
                                    prefs.noteFontSize,
                                    prefs.preserveLineBreaks,
                                    prefs.collapseHeightDp,
                                    prefs.composerPreview,
                                )
                            }
                        },
                    )
                    FontSizeRow(
                        title = "笔记正文字号",
                        description = "时间线卡片、详情与分享正文",
                        value = prefs.noteFontSize,
                        min = MIN_NOTE_FONT_SIZE,
                        max = MAX_NOTE_FONT_SIZE,
                        onChange = { next ->
                            scope.launch {
                                services.appPreferences.setTypography(
                                    prefs.uiFontSize,
                                    prefs.editorFontSize,
                                    next,
                                    prefs.preserveLineBreaks,
                                    prefs.collapseHeightDp,
                                    prefs.composerPreview,
                                )
                            }
                        },
                    )
                }
            }

            item(key = "appearance-preview") {
                SettingsSectionTitle("实时效果预览")
                SettingsCard {
                    SettingsHint("UI ${prefs.uiFontSize}px · 正文 ${prefs.noteFontSize}px · ${prefs.preserveLineBreaks.let { if (it) "保留单换行" else "合并单换行" }}")
                    MarkdownContent(
                        accountKey = "settings",
                        name = "typography-preview",
                        content = "今天整理了多级标签与分角色字体配置，阅读体验舒服很多。\n\n---\n\n- [x] 暖纸背景与柔和点缀\n- [ ] 试试 `CodeFont` 等宽代码与分割线\n\n```kotlin\nval memo = \"ReMemos\"\n```",
                        updateTimeEpochMs = 0L,
                        onTaskClick = { _, _ -> },
                        modifier = Modifier.fillMaxWidth(),
                        tasksEnabled = false,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "#个人/随笔",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                        Text(
                            text = "#效率",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.10f))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FontSizeRow(
    title: String,
    description: String,
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface,
            )
            SettingsHint(description)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ReMemosIconButton(
                symbol = MiuixIcons.Symbol.Remove2,
                contentDescription = stringResource(R.string.settings_decrease_font, title),
                enabled = value > min,
                iconSize = 20.dp,
                onClick = { if (value > min) onChange(value - 1) },
            )
            Text(
                text = "$value",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface,
            )
            ReMemosIconButton(
                symbol = MiuixIcons.Symbol.AddCircle,
                contentDescription = stringResource(R.string.settings_increase_font, title),
                enabled = value < max,
                iconSize = 20.dp,
                onClick = { if (value < max) onChange(value + 1) },
            )
        }
    }
}
