package com.brycewg.rememos.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.local.prefs.ALLOWED_PAGE_SIZES
import com.brycewg.rememos.data.local.prefs.DEFAULT_COLLAPSE_HEIGHT_DP
import com.brycewg.rememos.ui.services.LocalReMemosServices
import com.brycewg.rememos.ui.components.ReMemosIconButton
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AddCircle
import top.yukonga.miuix.kmp.icon.symbol.Remove2
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun WritingSettingsPage(onBack: () -> Unit) {
    val services = LocalReMemosServices.current
    val prefs by services.appPreferences.preferences.collectAsStateWithLifecycle(
        initialValue = com.brycewg.rememos.data.local.prefs.UserPreferences(),
    )
    val scope = rememberCoroutineScope()
    val visibilityOptions = listOf("仅自己（私密）", "登录用户可见", "所有人可见")
    val visibilityValues = listOf("PRIVATE", "PROTECTED", "PUBLIC")

    fun save(
        visibility: String = prefs.defaultVisibility,
        preserve: Boolean = prefs.preserveLineBreaks,
        collapse: Int = prefs.collapseHeightDp,
        preview: Boolean = prefs.composerPreview,
        pageSize: Int? = null,
    ) {
        scope.launch {
            services.appPreferences.setWritingPreferences(
                defaultVisibility = visibility,
                preserveLineBreaks = preserve,
                collapseHeightDp = collapse,
                composerPreview = preview,
                pageSize = pageSize,
            )
        }
    }

    SettingsSubpageScaffold(title = "写作与偏好", onBack = onBack) { innerPadding, scrollConnection ->
        SettingsLazyColumn(innerPadding, scrollConnection = scrollConnection) {
            item(key = "writing-visibility") {
                SettingsSectionTitle("新建笔记")
                SettingsPreferenceCard {
                    OverlayDropdownPreference(
                        items = visibilityOptions,
                        selectedIndex = visibilityValues.indexOf(prefs.defaultVisibility).coerceAtLeast(0),
                        onSelectedIndexChange = { index ->
                            save(visibility = visibilityValues.getOrElse(index) { "PRIVATE" })
                        },
                        title = "默认可见性",
                        summary = "新建笔记时默认选择的可见范围",
                    )
                    SwitchPreference(
                        title = "默认打开 Markdown 实时预览",
                        summary = "进入编辑器时直接显示实时预览，可随时切换回编辑",
                        checked = prefs.composerPreview,
                        onCheckedChange = { checked -> save(preview = checked) },
                    )
                }
            }
            item(key = "writing-render") {
                SettingsSectionTitle("正文与长笔记")
                SettingsPreferenceCard {
                    SwitchPreference(
                        title = "保留单换行",
                        summary = "开启后，笔记中的单个回车将直接换行显示（与 Memos 网页端一致）",
                        checked = prefs.preserveLineBreaks,
                        onCheckedChange = { checked -> save(preserve = checked) },
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SettingsRow(
                            title = "长笔记自动折叠高度",
                            summary = if (prefs.collapseHeightDp <= 0) {
                                "已关闭自动折叠，长笔记完整显示"
                            } else {
                                "超过 ${prefs.collapseHeightDp} dp 时折叠并显示展开按钮"
                            },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                ReMemosIconButton(
                                    symbol = MiuixIcons.Symbol.Remove2,
                                    contentDescription = stringResource(R.string.settings_collapse_decrease),
                                    iconSize = 20.dp,
                                    onClick = {
                                        val next = if (prefs.collapseHeightDp <= 0) 1600 else {
                                            (prefs.collapseHeightDp - 40).coerceAtLeast(140)
                                        }
                                        save(collapse = next)
                                    },
                                )
                                Text(
                                    text = if (prefs.collapseHeightDp <= 0) "关闭" else "${prefs.collapseHeightDp}",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                ReMemosIconButton(
                                    symbol = MiuixIcons.Symbol.AddCircle,
                                    contentDescription = stringResource(R.string.settings_collapse_increase),
                                    iconSize = 20.dp,
                                    onClick = {
                                        val next = if (prefs.collapseHeightDp <= 0) 140 else {
                                            (prefs.collapseHeightDp + 40).coerceAtMost(1600)
                                        }
                                        save(collapse = next)
                                    },
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SettingsActionPill(
                                label = "关闭折叠",
                                selected = prefs.collapseHeightDp <= 0,
                                onClick = { save(collapse = 0) },
                            )
                            SettingsActionPill(
                                label = "默认 ${DEFAULT_COLLAPSE_HEIGHT_DP}dp",
                                selected = prefs.collapseHeightDp == DEFAULT_COLLAPSE_HEIGHT_DP,
                                onClick = { save(collapse = DEFAULT_COLLAPSE_HEIGHT_DP) },
                            )
                            SettingsActionPill(
                                label = "480dp",
                                selected = prefs.collapseHeightDp == 480,
                                onClick = { save(collapse = 480) },
                            )
                        }
                    }
                }
            }
            item(key = "writing-page-size") {
                SettingsSectionTitle("每页加载笔记条数")
                SettingsCard {
                    SettingsHint("时间线每页加载 ${prefs.pageSize} 条笔记，向下滚动时继续加载下一页。")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (size in ALLOWED_PAGE_SIZES) {
                            SettingsActionPill(
                                label = "$size 条",
                                selected = prefs.pageSize == size,
                                onClick = { save(pageSize = size) },
                            )
                        }
                    }
                }
            }
            item(key = "writing-hint") {
                SettingsHint(
                    "所有偏好会立即生效并持久化到本机；默认可见性与预览用于之后新建的笔记。",
                    modifier = Modifier.padding(horizontal = 28.dp),
                )
            }
        }
    }
}
