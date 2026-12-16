# 123 云盘 Android 1.1.16 · Compose 预览清单

当前源码包含 **134 个预览函数、324 个 Compose 配置**；分组统计与函数行号由 Kotlin 预览注解自动刷新。

Miuix 版本为 `0.9.5-rc06`。预览清单按 debug 源码中的 Kotlin 注解统计。

## 在 Android Studio 中定位

1. 打开含 `settings.gradle.kts` 的项目根目录，选择 `app` 的 `debug` 变体。
2. 进入 `app/src/debug/java/com/cloud123/app/ui/previews/`，打开下表中的任意 `*Previews.kt`，切换至 **Split** 或 **Design**。可以直接搜索下表中的函数名。
3. 推荐优先打开 `HomePreviews.kt` 中的 `InteractiveHomePreview`，点击 Compose 面板上的播放按钮启动调试预览，可在模拟器中操作四个首页标签、合成文件夹、详情与单文件更多操作。在 Preview 面板中启用 **Interactive Mode** 时，也可与控件交互。静态预览在 `HomeWithMiniPlayerPreview`。媒体库目录列表见 `MediaRootPickerPreview`。横屏控制层见 `PlayerControlsPreview`。

尺寸单位均为 dp。`@PhonePreviews` 提供 390×844 浅色、390×844 深色、320×640 小屏浅色。`@PlayerPreviews` 提供 844×390 浅色、844×390 深色、640×320 小屏浅色。单个 `@Preview` 的尺寸直接写在表中。所有配置使用简体中文。

## 实现范围

- `PreviewHost.kt` 统一调用项目 `Cloud123Theme` 及其内部 `MiuixTheme`。深浅由 `uiMode` 决定。检查模式下外观采用应用默认值，跳过偏好文件。首页使用正式的 `HomeNavigationBar` 和 `MusicBarContent`。
- `Samples.kt` 和各组文件提供虚构的账号、目录、播放记录、上传下载、影库与文档数据。回调使用空操作或预览内状态。带 ViewModel 的页面复用由状态和回调驱动的内容函数。运行时的数据获取、操作与导航继续由原入口负责。
- 预览入口、假数据和示例容器只存在于 `app/src/debug`。`main` 通过 UI 函数的参数、可见性、作用域和外观读取支持预览。沿用项目已有 Compose Tooling 依赖。
- 预览只使用虚构样例数据。整理工作流预览展示结果页的信息层级，不替代登录后的真实扫描和执行。

### 离线整理工作流

`OrganizeWorkflowPreview` 展示整理预览页的信息层级与真实候选卡片。它只使用固定虚构数据，不会读取账号凭据或调用网盘/TMDB。该预览不替代登录后完整扫描和执行验证。

## 无法完整复现的内容

| 页面或操作 | 提供的替代展示与限制 |
| --- | --- |
| AppRoot 启动、会话和账号门禁 | 通过样例容器组合四个主页、底栏和可选迷你播放器。启动过程依赖真实账号、本地存储与服务，预览跳过这些步骤。 |
| 液态玻璃、动态封面及过渡 | 按项目能力判断选择背景采样。Layoutlib 的着色器支持会影响玻璃折射与模糊。头像、海报、封面使用空路径或本地样例。 |
| 验证码和第三方登录 | 验证码预览展示外框与明确标注的离线占位，短信表单及会员按钮单独展示。远程 SDK、WebView、短信和登录流程需要在线服务。 |
| 视频、音频、实况照片 | 播放器展示控件、进度、歌词、字幕、播放完成等静态状态。解码、原生视频画面、实况照片播放和系统画中画依赖设备运行环境。 |
| 图片、PDF、Office 及文本 | 使用内存位图、已解析的文档模型和示例文本。文本和树形样例直接提供首帧内容。未验证真实文件下载、文件格式兼容和解码。 |
| 弹窗、菜单、底部面板 | 复用正式面板的内容函数。部分样例用静态 Miuix Card 承载正文，以免首帧透明。定位、动画、拖动关闭、软键盘和系统弹窗仍需运行时核验。 |
| 网络任务、权限与系统选择器 | 展示预设任务、文件、结果和确认表单。云端操作、系统授权、文件选择和后台服务无法在静态预览中完成。 |

## 分组统计

| 文件 | 函数 | 含深色与小屏 | 配置 |
| --- | ---: | ---: | ---: |
| `AccountPreviews.kt` | 15 | 12 | 39 |
| `ComponentPreviews.kt` | 7 | 5 | 17 |
| `HomePreviews.kt` | 14 | 9 | 32 |
| `LibraryPreviews.kt` | 8 | 6 | 20 |
| `MediaPreviews.kt` | 12 | 7 | 26 |
| `MorePreviews.kt` | 8 | 6 | 20 |
| `OrganizePreviews.kt` | 20 | 20 | 60 |
| `PlayerPreviews.kt` | 16 | 13 | 42 |
| `ReaderPreviews.kt` | 12 | 8 | 28 |
| `SheetPreviews.kt` | 22 | 9 | 40 |
| 合计 | 134 | 95 | 324 |

## 逐项预览

下表行号指向对应文件中的函数声明。

### 首页、文件和传输

`HomePreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 文件列表 | `FilesPreview` | 191 | 竖屏三种 |
| 文件平铺网格 | `FileTilesPreview` | 199 | 竖屏三种 |
| 文件多选和操作栏 | `FileSelectionPreview` | 207 | 竖屏三种 |
| 首页、底栏和迷你播放器 | `HomeWithMiniPlayerPreview` | 215 | 竖屏三种 |
| 媒体库和继续观看 | `MediaLibraryPreview` | 223 | 竖屏三种 |
| 我的 | `MinePreview` | 265 | 竖屏三种 |
| 音乐库单曲 | `MusicLibraryPreview` | 319 | 竖屏三种 |
| 音乐专辑 | `AlbumsPreview` | 327 | 浅色 390×844 |
| 音乐艺术家 | `ArtistsPreview` | 335 | 浅色 390×844 |
| 传输上传任务 | `TransferPreview` | 378 | 竖屏三种 |
| 下载任务 | `DownloadsPreview` | 386 | 竖屏三种 |
| 离线任务 | `OfflinePreview` | 394 | 浅色 390×844 |
| 添加上传菜单 | `AddTransferPreview` | 402 | 浅色 390×844 |
| 四页联动交互首页 | `InteractiveHomePreview` | 416 | 浅色 390×844 |


### 登录、设置、搜索和管理

`AccountPreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 登录表单 | `LoginPreview` | 25 | 竖屏三种 |
| 设置 | `SettingsPreview` | 42 | 竖屏三种 |
| 退出登录确认 | `LogoutPreview` | 59 | 浅色 390×844 |
| 主题外观设置 | `ThemeSettingsPreview` | 67 | 竖屏三种 |
| 备份和恢复 | `BackupPreview` | 75 | 竖屏三种 |
| 登录设备 | `DevicesPreview` | 89 | 竖屏三种 |
| WebDAV 挂载 | `MountPreview` | 138 | 竖屏三种 |
| 第三方授权 | `ToolAccessPreview` | 146 | 浅色 390×844 |
| 文件搜索结果 | `SearchPreview` | 176 | 竖屏三种 |
| 搜索历史 | `SearchHistoryPreview` | 184 | 浅色 390×844 |
| 回收站 | `TrashPreview` | 192 | 竖屏三种 |
| 保险箱目录 | `SafeBoxPreview` | 214 | 竖屏三种 |
| 保险箱解锁 | `SafeBoxUnlockPreview` | 240 | 竖屏三种 |
| 我的分享列表 | `ShareListPreview` | 248 | 竖屏三种 |
| 短信安全验证表单 | `SafetyVerifyPreview` | 273 | 竖屏三种 |


### 收藏、标签和云解压

`LibraryPreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 收藏列表及分组 | `FavoritesPreview` | 62 | 竖屏三种 |
| 收藏空态 | `EmptyFavoritesPreview` | 70 | 竖屏三种 |
| 收藏多选 | `FavoriteSelectionPreview` | 78 | 竖屏三种 |
| 标签列表 | `TagsPreview` | 86 | 竖屏三种 |
| 标签空态 | `EmptyTagsPreview` | 94 | 竖屏三种 |
| 标签关联文件 | `TagFilesPreview` | 102 | 浅色 390×844 |
| 云解压目录和选择 | `ArchivePreview` | 137 | 竖屏三种 |
| 空压缩包 | `EmptyArchivePreview` | 145 | 浅色 390×844 |


### 媒体库详情、播放设置和音乐

`MediaPreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 播放设置 | `PlaybackSettingsPreview` | 26 | 竖屏三种 |
| 播放历史 | `PlaybackHistoryPreview` | 54 | 竖屏三种 |
| 影片详情与剧集 | `MediaDetailPreview` | 66 | 竖屏三种 |
| 媒体库扫描进度 | `ScanProgressPreview` | 76 | 浅色 390×844 |
| 音乐播放器 | `MusicPlayerPreview` | 109 | 竖屏三种 |
| 滚动歌词 | `LyricsPreview` | 117 | 竖屏三种 |
| 音乐队列 | `MusicQueuePreview` | 125 | 浅色 390×844 |
| 音乐定时关闭 | `MusicTimerPreview` | 133 | 浅色 390×844 |
| 歌曲信息 | `MusicInfoPreview` | 141 | 浅色 390×844 |
| 音乐更多操作 | `MusicMenuPreview` | 149 | 浅色 390×844 |
| 媒体库设置 | `MediaSettingsPreview` | 157 | 竖屏三种 |
| 重新匹配 TMDB | `RematchPreview` | 167 | 竖屏三种 |


### 整理和批量重命名

`OrganizePreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 媒体整理设置 | `OrganizePreview` | 45 | 竖屏三种 |
| 媒体库根目录选择 | `MediaRootPickerPreview` | 75 | 竖屏三种 |
| 清理规则 | `CleanupRulesPreview` | 97 | 竖屏三种 |
| 识别词规则 | `WordRulesPreview` | 105 | 竖屏三种 |
| 特殊分组 | `SpecialGroupsPreview` | 113 | 竖屏三种 |
| 特殊类型 | `SpecialKindsPreview` | 121 | 竖屏三种 |
| 固定映射 | `FixedMappingsPreview` | 129 | 竖屏三种 |
| 命名规则 | `NamingRulesPreview` | 137 | 竖屏三种 |
| 分类规则 | `CategoryRulesPreview` | 145 | 竖屏三种 |
| 批量重命名和结果 | `BatchRenamePreview` | 153 | 竖屏三种 |
| 设置名称规则 | `RenameRulePreview` | 187 | 竖屏三种 |
| 日期时间规则 | `DateRulePreview` | 201 | 竖屏三种 |
| 全角半角规则 | `WidthRulePreview` | 209 | 竖屏三种 |
| 整理候选行 | `OrganizeCandidatePreview` | 240 | 竖屏三种 |
| 候选详情及剧集 | `OrganizeDetailPreview` | 248 | 竖屏三种 |
| 整理历史 | `OrganizeHistoryPreview` | 259 | 竖屏三种 |
| 整理还原列表 | `OrganizeRestorePreview` | 265 | 竖屏三种 |
| 还原详情 | `RestoreDetailPreview` | 276 | 竖屏三种 |
| 整理搜索匹配 | `OrganizeSearchPreview` | 282 | 竖屏三种 |
| 离线整理工作流结果页 | `OrganizeWorkflowPreview` | 298 | 竖屏三种 |


### 账号资料、重命名历史和转存

`MorePreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 个人信息和账号安全 | `PersonalInfoPreview` | 19 | 竖屏三种 |
| 密码设置 | `PasswordSettingsPreview` | 43 | 竖屏三种 |
| 更换手机号 | `ChangePhonePreview` | 68 | 竖屏三种 |
| 重命名历史 | `RenameHistoryPreview` | 94 | 竖屏三种 |
| 分享转存列表 | `SharedLinkPreview` | 148 | 竖屏三种 |
| 输入分享链接 | `SharedInputPreview` | 156 | 浅色 390×844 |
| 输入提取码 | `SharedPasswordPreview` | 164 | 浅色 390×844 |
| 臻影搜索结果 | `ZySearchPreview` | 172 | 竖屏三种 |


### 文件预览和阅读器

`ReaderPreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 中文纯文本 | `TextReaderPreview` | 95 | 竖屏三种 |
| Markdown 文档 | `MarkdownReaderPreview` | 103 | 竖屏三种 |
| JSON 结构树 | `JsonReaderPreview` | 111 | 浅色 390×844 |
| Kotlin 代码高亮 | `CodeReaderPreview` | 119 | 浅色 390×844 |
| YAML 结构树 | `StructuredReaderPreview` | 127 | 浅色 390×844 |
| NFO 影片资料卡 | `NfoReaderPreview` | 135 | 浅色 390×844 |
| PDF 示例页 | `PdfReaderPreview` | 143 | 竖屏三种 |
| 图片查看器 | `ImageViewerPreview` | 151 | 竖屏三种 |
| 音频预览控制栏 | `AudioViewerPreview` | 161 | 竖屏三种 |
| Word 段落和表格 | `WordReaderPreview` | 176 | 竖屏三种 |
| Excel 工作表 | `SpreadsheetPreview` | 189 | 竖屏三种 |
| PowerPoint 幻灯片 | `SlidesPreview` | 197 | 竖屏三种 |


### 视频控制层和播放器菜单

`PlayerPreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 横屏控制层、标题栏和音量提示 | `PlayerControlsPreview` | 75 | 横屏三种 |
| 视频进度条和时间 | `VideoProgressPreview` | 106 | 竖屏三种 |
| 播放完成与连播倒计时 | `CompletionPanelPreview` | 114 | 横屏三种 |
| 字幕叠层 | `SubtitlesPreview` | 122 | 浅色 844×390 |
| 音频封面 | `AudioArtworkPreview` | 130 | 浅色 390×844 |
| 倍速菜单 | `SpeedMenuPreview` | 138 | 竖屏三种 |
| 字幕设置 | `SubtitleMenuPreview` | 148 | 竖屏三种 |
| 音轨切换 | `AudioMenuPreview` | 158 | 竖屏三种 |
| 剧集选择 | `EpisodesMenuPreview` | 168 | 竖屏三种 |
| 解码方式 | `DecodeMenuPreview` | 178 | 竖屏三种 |
| 画面比例和缩放 | `ScaleMenuPreview` | 188 | 竖屏三种 |
| 播放模式 | `PlayModeMenuPreview` | 198 | 竖屏三种 |
| 定时关闭 | `SleepMenuPreview` | 208 | 竖屏三种 |
| 片头片尾 | `IntroOutroMenuPreview` | 218 | 竖屏三种 |
| 媒体信息 | `MediaInfoMenuPreview` | 239 | 竖屏三种 |
| 播放快捷菜单 | `PlayerQuickMenuPreview` | 249 | 浅色 390×844 |


### 文件详情、笔记、弹窗和菜单

`SheetPreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 文件详情和收藏卡 | `FileDetailPreview` | 56 | 竖屏三种 |
| 文件夹详情 | `FolderDetailPreview` | 97 | 竖屏三种 |
| 单文件夹全部操作交互流程 | `SingleFolderMoreFlowPreview` | 123 | 竖屏三种 |
| 多选文件全部操作 | `BatchMorePreview` | 163 | 竖屏三种 |
| 笔记编辑器 | `NoteEditorPreview` | 176 | 竖屏三种 |
| 收藏卡 Markdown 备注 | `FavoriteNotePreview` | 184 | 浅色 390×350 |
| 文件操作菜单 | `FileActionsPreview` | 192 | 浅色 390×844 |
| 新建及添加菜单 | `CreateMenuPreview` | 216 | 浅色 390×844 |
| 重命名输入框 | `RenameDialogPreview` | 226 | 竖屏三种 |
| 删除确认 | `DeletePreview` | 248 | 浅色 390×844 |
| 批量前缀编辑 | `BatchPrefixPreview` | 258 | 浅色 390×844 |
| 移入保险箱确认 | `SafeMovePreview` | 268 | 浅色 390×844 |
| 移动目录选择 | `MovePickerPreview` | 278 | 竖屏三种 |
| 分享详情 | `ShareDetailsPreview` | 302 | 浅色 390×844 |
| 回收站文件操作 | `TrashActionsPreview` | 312 | 浅色 390×844 |
| 彻底删除确认 | `TrashConfirmPreview` | 322 | 浅色 390×844 |
| 排序菜单 | `FileSortPreview` | 332 | 浅色 390×844 |
| 文件类型筛选 | `FileFilterPreview` | 342 | 浅色 390×844 |
| 批量分享结果 | `BatchSharePreview` | 352 | 竖屏三种 |
| 批量秒传结果 | `BatchFastlinkPreview` | 367 | 竖屏三种 |
| 单项分享结果 | `SingleSharePreview` | 381 | 浅色 390×844 |
| 单项秒传结果 | `SingleFastlinkPreview` | 396 | 浅色 390×844 |


### 其他组件和表单

`ComponentPreviews.kt`

| 页面或状态 | 函数 | 行号 | 适配 |
| --- | --- | ---: | --- |
| 媒体、NFO、压缩包及文档信息 | `FileFactsPreview` | 26 | 竖屏三种 |
| 多选文件操作菜单 | `BatchActionsPreview` | 44 | 竖屏三种 |
| 批量添加离线任务 | `AddOfflinePreview` | 59 | 竖屏三种 |
| 验证码弹窗外框和离线占位 | `CaptchaFramePreview` | 75 | 竖屏三种 |
| 新建标签 | `CreateTagPreview` | 88 | 浅色 390×844 |
| 编辑昵称 | `NicknamePreview` | 96 | 浅色 390×844 |
| 臻影设置和会员按钮 | `ZySettingsPreview` | 104 | 竖屏三种 |
