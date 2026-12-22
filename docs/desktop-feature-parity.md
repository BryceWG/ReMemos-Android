# ReMemos Android × 桌面版功能对照清单（Phase E / 0.6.0）

桌面基线：`rememos origin/main` 的 `internal/ui/*`、`internal/ai/*`、`internal/vectorstore/*`、`internal/fonts/*`、`internal/updater/*` 与 `internal/config/config.go`。本清单记录 Android 端对齐情况、移动端合理差异与仍缺项。

## 1. 设置页（对照 `docs/android-design.md` §6.2）

| 桌面功能 | Android 状态 | 实现 / 说明 |
| --- | --- | --- |
| 账号与连接（服务器、用户名、退出登录） | 已对齐 | `SettingsGroup.ACCOUNT` → `AccountSettingsPage`；退出登录确认、草稿数量提示、清理本地数据/令牌但保留 AI 配置与密文 |
| 外观与字体（主题模式、莫奈取色） | 已对齐 | `SettingsGroup.APPEARANCE`；`AppThemeMode` 持久化，莫奈开关 |
| 分角色字体（UI / 编辑器 / 笔记 / 代码） | 已对齐 | 四种角色独立字体键，`curated:<id>` / `imported:<file>`，空值=系统默认；`ReMemosTheme` 注入 UI 字体，`LocalReMemosTypography` 注入其余角色 |
| 精选开源字体库（8 个，OFL-1.1） | 已对齐 | 与桌面 `internal/fonts/catalog.go` 的 8 项一致；仅内置 HTTPS 目录可下载，流式写入 `.part`，40MB 上限、TTF/OTF/TTC 头校验、`rename` 原子替换、启动清理残留 `.part` |
| 导入本地字体 | 已对齐（移动端差异） | SAF 选择文件；文件名由应用生成 `imported-<uuid>.<ext>`，不采用外部文件名；损坏文件不落盘，缺失/损坏时回退系统默认字体 |
| 独立字号（UI / 编辑器 / 笔记） | 已对齐 | 11–18 / 12–22 / 12–22 范围；实时预览并全局生效 |
| 主题、字体、字号持久化 | 已对齐 | `AppPreferences` DataStore 持久化；设置页改动立即写入 |
| 账号与连接：退出登录保留 AI 配置 | Android 策略 | `clearSession` 只清除 Memos 令牌/账号，AI 公开配置与 Keystore 密文保留；下次登录无需重填 AI Key |
| 桌面“快捷键与桌面”标签 | 移动端不适用 | Android 无全局快捷键/托盘/Dock/菜单栏；对应更新与版本设置独立为「版本与更新」子页 |

## 2. 写作与偏好

| 桌面功能 | Android 状态 | 实现 / 说明 |
| --- | --- | --- |
| 默认可见性（PRIVATE / PROTECTED / PUBLIC） | 已对齐 | 新建笔记默认可见性持久化并传给编辑器 |
| 保留单换行 | 已对齐 | `preserveLineBreaks` 持久化，`MarkdownContent` 与分享渲染读取 |
| 长笔记自动折叠高度 | 已对齐 | `collapseHeightDp` 0/140–1600 默认 360；`CollapsibleMarkdown` 使用；设置页支持 A-/A+ 与快捷值 |
| 默认打开 Markdown 实时预览 | 已对齐 | `composerPreview` 持久化，新建/编辑编辑器默认进入预览 |
| 每页加载笔记条数（20/30/50/100） | 已对齐（本次补齐） | `pageSize` 持久化默认 30；`WritingSettingsPage` 可选 20/30/50/100；`NotesViewModel` 分页与加载更多按该值动态查询 Room |

## 3. AI 助手（对照桌面 `internal/ai`、`ai_state.go`、`ai_views.go`）

| 桌面功能 | Android 状态 | 实现 / 说明 |
| --- | --- | --- |
| OpenAI 兼容供应商预设（OpenAI / DeepSeek / OpenRouter / 硅基流动 / Gemini / Ollama / 自定义） | 已对齐 | `AI_PROVIDER_PRESETS` 同桌面地址；切换地址源变化时清空旧 API Key 并提示重填 |
| 对话模型设置：Base URL / Key / 模型、拉取模型列表 | 已对齐 | 独立 `AiClient` 无自动重定向；同源重定向保留认证，跨源直接拒绝且不携带 Key；Key 仅发 AI 基址同源 |
| Embedding 独立配置 / 复用对话 Key | 已对齐 | `embedReuseChatKey`、独立 Provider/URL/Key/Model；`/embeddings` 请求严格只含 `model` 与 `input`，不传 `dimensions` |
| API Key 安全存储 | 已对齐并强化 | 非密钥 JSON 存 DataStore；Key 经 `SecureVault`（Keystore + 按用途 AAD）加密，仅内存明文；不写日志/异常/SavedState；AI 设置页 `FLAG_SECURE` 防截屏；错误消息 scrub Key |
| 解密失败处理 | Android 强化 | 区分“无密钥”与“解密失败”：失败保留原密文并提示重填，未成功 load 前拒绝 save；`savePolishPresets` 仅更新预设字段不动密钥 |
| 润色预设（5 个默认 + 自定义增删改/恢复默认） | 已对齐 | 与桌面 `DefaultPolishPresets` 名称与 Prompt 一致；`savePolishPresets` 不重置未保存的地址/密钥表单 |
| AI 标签建议 | 已对齐 | 读取现有标签体系生成 2–6 个建议，弹窗勾选、去重追加到草稿 |
| AI 排版优化 | 已对齐 | 只改编辑器草稿；可取消；空结果保留原文；等待期间正文变更需用户决定；应用后可撤销；离页取消不写回；不会自动提交 |
| AI 多风格润色 | 已对齐 | 使用预设 Prompt；与排版共用草稿保护、取消、撤销、冲突决策流程；点击保存先取消进行中的 AI 请求，保存期间不应用 AI 结果，旧任务取消回调仅在仍是当前任务时更新状态 |
| 嵌入附件图片（可选） | 已对齐并优化 | 开关明确提示会下载图片并发送给视觉模型；contentHash 只用正文、标签、附件名/类型、模型、embedImages 计算，哈希未变不下载图片、不请求描述；视觉 401/429 立即停止整轮 |
| 隐私说明 | 已对齐 | AI 页明确说明使用 AI 时笔记内容发送给填写服务商；配置 Embedding 后自动发送新增/修改笔记；图片开关说明会发送图片 |

## 4. 语义搜索与本地向量库（对照桌面 `internal/vectorstore`）

| 桌面功能 | Android 状态 | 实现 / 说明 |
| --- | --- | --- |
| 向量存储按账号隔离 | 已对齐 | Room `memo_embeddings` 表，主键 `(accountKey, memoName)`，含 `contentHash/model/dimension/embedImages/vector/updatedAtMs`；DB v5 `MIGRATION_4_5` 非破坏迁移 |
| 同模型同维度 Top 15 余弦相似度 | 已对齐 | 分页查询 `memoName, vector`（每页 128）避免整表读入内存；`Dispatchers.Default` 计算并维护 Top 15；仅用 `SELECT name` DAO 查询未归档笔记名，不读取正文 |
| 关键词 / 语义搜索切换 | 已对齐 | `SearchMode` 保存到 SavedStateHandle；语义空态与配置/空库/模型维度不一致提示对齐桌面 |
| 向量库统计 | 已对齐（性能优化） | 使用 `GROUP BY model, dimension` 聚合查询统计数量/模型/维度，不再加载全部向量 |
| 增量嵌入 / 全部重建二次确认 / 清空二次确认 / 进度 / 取消 / 统计 | 已对齐 | AI 设置页提供完整操作；重建与清空显示二次确认条数；嵌入中可取消 |
| 自动增量嵌入 | Android 实现选择 | 使用应用级协程 `EmbeddingManager`（单任务串行、batch=12、401/429 清空待办并暂停自动直到手动触发或 AI 配置变化、取消/退出等待任务结束）而非 WorkManager：AI Key 仅内存可解密，不落持久化 Worker 参数；切账号/退出可立即 `cancelAndJoin` 并清库；WorkManager 无法保证凭据不持久化与实时停止 |
| 删除 / 归档 / 同步孤儿 / 退出 / 切账号清理向量 | 已对齐 | Room 事务内删除/归档即时清理；全量同步 `deleteOrphans`；退出 `clearAllData` 清空；切换账号取消旧任务、等待写入结束后清理旧账号向量 |
| 限并发 | 已对齐 | 单嵌入任务串行、每批 12 条；图片描述逐张处理；`Dispatchers.Default` 仅用于相似度计算 |

## 5. 分享卡片（对照桌面 `internal/ui/share_card.go`）

| 桌面功能 | Android 状态 | 实现 / 说明 |
| --- | --- | --- |
| 6 个主题（简约白卡 / 暖纸书摘 / 暗夜极客 / 翠林薄雾 / 晨曦暖橘 / 暮色紫罗） | 已对齐 | ID、名称与配色对齐桌面 `shareThemes` |
| 可选显示时间、标签、落款与字数 | 已对齐 | 对话框内开关；作者名取自当前账号显示名/用户名，缺失回退 ReMemos |
| 渲染 Markdown 正文、标题、列表、引用、代码块、行内代码、待办复选框、#标签高亮、图片 | 已对齐并优化 | 复用 Markdown 渲染器并注入分享主题颜色；附件仅加载实际显示的前 4 张，内嵌图只从截断后的正文提取，总计最多 12 张，按卡片显示宽度采样解码；超出上限或加载失败的图片显示占位文字，附件超出时显示数量占位提示 |
| 图片加载完成后再导出 | 已对齐并优化 | 预加载中禁用导出按钮并显示提示；导出前从已预加载 Bitmap 渲染，不触发二次网络；对话框关闭/替换图片集时回收 bitmap |
| 长笔记限高防 OOM 并提示 | 已对齐并移动端约束 | 字符 2400 + 行 70 初始限制；同时按实际测量高度以像素为上限（≤12000px 且不超过设备最大纹理尺寸），超限时继续缩短正文直到完整卡片（含全部标签与落款）放得下并显示“已截断”提示；落款字数始终取原文 trim 后字数；导出 OOM 提示“图片过大” |
| PNG 分享 | 移动端实现 | GraphicsLayer 导出 PNG → `cacheDir/share_exports` 临时文件 → FileProvider 临时读权限分享 Intent；启动清理超过 24 小时旧文件，退出登录/清理本地数据清空目录，刚分享/复制文件不立即删除 |
| 保存 PNG | 移动端实现 | MediaStore `Pictures/ReMemos` 写入（minSdk 33，无需存储权限） |
| 复制图片 | 移动端实现 | 导出 PNG 写入缓存并经 FileProvider 提供 URI 到剪贴板 |
| 桌面“保存对话框 / 保存并复制” | 移动端差异 | 使用系统分享面板、相册与剪贴板替代桌面文件选择/另存为 |

## 6. 更新检查（对照桌面 `internal/updater`）

| 桌面功能 | Android 状态 | 实现 / 说明 |
| --- | --- | --- |
| 仓库根 `version.json` 字段 | 已对齐 | `version/releaseDate/notes/downloadUrl`；当前 0.6.0 / versionCode 6 |
| 默认更新源指向 ReMemos-Android `main` | 已对齐 | `DEFAULT_UPDATE_URL = https://raw.githubusercontent.com/BryceWG/ReMemos-Android/main/version.json`；设置页可自定义，留空用默认 |
| 启动自动检查可关闭 | 已对齐 | 默认开启；`UpdateManager.checkIfAutoOnce()` 仅启动一次；开关持久化 |
| 手动检查与失败提示 | 已对齐 | 手动检查显示结果/失败原因；自动检查失败静默不打扰 |
| 新版本时间线顶部提示条 → https Releases | 已对齐 | `NotesPage` 顶部卡片显示版本与 notes，跳转 `downloadUrl`（仅 https）或默认 Releases（https）；提供“关闭”按钮（`DismissUpdateBanner` 语义），本次进程会话内不再显示 |
| 应用内自动下载安装 / 发布流程 | 移动端不适用 | Android 不自行下载安装 APK，统一跳转 GitHub Releases；不发布 Release、不写签名工作流 |

## 7. 仍缺项 / 移动端不适用项

1. **桌面专属交互不迁移**：全局快速记录快捷键、系统托盘、Dock 菜单、原生菜单栏、单实例/窗口尺寸与置顶、桌面“保存/另存为”对话框（Android 用系统分享/相册/剪贴板替代）。
2. **桌面时间线列数 / 全宽**：Android 手机为单列自适应布局，未提供列数与全宽开关（桌面多列布局在手机屏幕不适用）。
3. **系统字体枚举与筛选**：Android 不提供桌面式本机系统字体列表/搜索筛选，仅提供“系统默认”+ 8 个精选字体 + 本地导入字体；导入字体持久化文件名由应用生成。
4. **发布签名与 Release 发布**：按任务约束不新增签名文件/发布工作流，仅验证本地 debug 覆盖安装与 release 构建启动。
5. **桌面历史遗留问题未照搬**：桌面 `buildMemoEmbeddingText` 每次重新请求图片描述的缺陷在 Android 端已改为“先比对稳定指纹，变化才请求描述”。

## 8. Phase E 集中验证项

- 单元测试：AI 响应解析/错误脱敏/跨源重定向、正文变更不覆盖与取消/离页/空结果、保存取消 AI 与旧取消回调身份保护、向量检索与账号隔离、401/429 停止不循环、内容指纹哈希、字体校验、版本比较、设置持久化、分享卡片截断/高度预算/图片数量上限/采样与图片文件名清理规则、设置首次加载不重置分页、分页设置。
- 仪器测试：Room v1/v2/v4 迁移至最新 v5（含向量表）、向量表按账号/模型/维度隔离与删除/归档/全量同步/清空清理。
- 设备验证：模拟器 `emulator-5556` 上 debug 覆盖安装并检查界面；release 构建安装启动；写入/AI 均使用 fake server 与假数据，不使用真实密钥；截图仅保存文件不读入对话。
