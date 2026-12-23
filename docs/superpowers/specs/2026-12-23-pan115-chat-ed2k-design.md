# 115「老乡」原生功能与 115 ED2K 流式生成器设计方案

## 1. 背景与目标
在已完成 115 网盘接入与实测修复（提交 `ab979bf`）的基础上，新增两项仅面向 **115 网盘** 的能力：
1. **115「老乡」（网页端 `https://115.com/chat`）原生实用版**：复用当前登录 Cookie 与现有 Miuix UI 体系，支持查看会话/老乡/群聊、浏览与搜索聊天记录、收发文字与 115 网盘文件、接收并转存对方发送的网盘文件、查看通知频道与处理新老乡申请。
2. **115 ED2K 流式生成器**：仅对 115 网盘文件开放入口，通过 115 直链流式分块（9,728,000 字节/块）计算标准 RFC 1320 MD4 哈希，不落盘、可显示实时进度与取消，支持单选/多选批量复制及一键发送到 115「老乡」。

## 2. 非目标与约束
- **不做**：语音消息录制/播放、红包/传说/游戏/村庄帖子、WebSocket 实时长连接（首版采用下拉刷新 + 打开会话/发送后刷新，留后续扩展接口）、求职 `JOB_` 会话。
- **不挤占底栏**：保持现有 6 个底栏标签不变。
- **仅限 115 网盘**：ED2K 入口和「老乡」入口仅在 `activeProvider == CloudProvider.PAN115` 时显示，不影响 123 和光鸭。
- **安全与流量透明**：ED2K 大文件计算会消耗对应下载流量，弹层内明确展示文件大小与实时已读取字节数，支持随时取消；不记录 Cookie/直链/消息正文到日志。
- **暂不提前发版**：改动验证完成前不推送或发布 `v1.2.21`。

## 3. 方案对比与已选决策
1. **「老乡」形态**：已选 **A. 原生接入实用版**（舍弃仅只读最小版和体验割裂的内嵌 WebView）。
2. **「老乡」入口位置**：已选 **A.「我的」页顶部独立入口卡片 + 「分享」页右上角快捷图标**（仅 115 显示，不改底栏）。
3. **「ED2K 生成」范围**：已选 **在线流式计算，仅给 115 网盘文件开放入口**（因 115 官方无直接返回 `ed2k://` 的 API，仅返回 SHA1，故采用直链流式分块 MD4 零落盘计算）。

## 4. 关键接口（已从 `115.com/chat` 公开前端核实）
- **基础域名**：
  - `https://pmsg.115.com`（老乡、群聊、会话、消息、接收文件、频道列表）
  - `https://msg.115.com`（通知列表与删除）
  - `https://home.115.com`（系统通知 `/?ct=notice&ac=ls&type=sys_notice`）
- **主要接口**：
  - 会话列表：`GET /api/1.0/web/2.0/contact/ls?limit=50&skip=0&t=1&compact_notice=1&hide_sys_notice=1`
  - 老乡列表：`GET /api/1.0/web/26.0/friend/list?page=0&limit=50&status=1`
  - 群聊列表：`GET /api/1.0/web/26.0/round_table/list?skip=0&limit=50`
  - 搜索用户：`GET /api/1.0/web/26.0/friend/search?keyword=...`
  - 好友申请列表：`GET /api/1.0/web/26.0/friend/check_list?page=0&limit=20&yun=0`
  - 发送好友申请：`POST /api/1.0/web/2.0/friend/add_friend_request`
  - 通过好友申请：`POST /api/1.0/web/2.0/friend/add_friend`（`fid`, `ignore=0`）
  - 聊天历史：`GET /api/1.0/web/1.0/chat_history/ls?contacts={"<cid>":[<start>,<end>]}&limit=20&order=0&include=1`
  - 搜聊天记录：`GET /api/1.0/web/26.0/message_history/search`
  - 发送文字/网盘文件：`POST /api/1.0/web/1.0/chat/send`（`contact_id`, `from=0`, `session_id`, `message` JSON：文字 `{"b":"..."}`；文件 `{"file":[{"pickcode","pid","t","n","s","folder","sha1","video"}]}`）
  - 接收转存文件：`POST /api/1.0/web/26.0/chat_history/receive_files`（`contact_id`, `mid`, `snap_ids`, `target`）
  - 已读 / 撤回 / 删除：`POST /api/1.0/web/1.0/chat/set_read`、`POST /api/1.0/web/2.0/chat_history/take_back`、`POST /api/1.0/web/1.0/chat_history/delete`
  - 通知频道 / 通知列表：`GET /api/1.0/web/26.0/notice/channels`、`GET https://msg.115.com/api/1.0/web/1.0/notices/gets`、`GET https://home.115.com/?ct=notice&ac=ls&type=sys_notice`

## 5. 模块设计
1. **ED2K 生成器（纯 JVM + 零落盘）**
   - `app/src/main/java/com/cloud123/app/data/pan115/Md4.kt`：RFC 1320 纯 Kotlin MD4 实现（不依赖 Android/第三方库，单测可直接跑官方测试向量）。
   - `app/src/main/java/com/cloud123/app/data/pan115/Ed2kGenerator.kt`：
     - 标准 9,728,000 字节分块哈希：单块（`< 9,728,000`）直接取该块 MD4；整块边界与多块按 eMule 规范拼接块哈希后再做一次 MD4。
     - 输出格式：`ed2k://|file|<文件名>|<字节数>|<MD4大写>|/`（转义 `|` 等非法分隔符）。
     - 通过 `Pan115FileBackend.directDownloadUrls(file)` + `Pan115HttpClient.downloadHeaders()` 以 OkHttp 流式读取，内存恒定，支持协程取消与进度回调（字节数/速率/百分比）。
   - `app/src/main/java/com/cloud123/app/ui/files/Ed2kSheet.kt`：
     - 展示文件列表与总大小提示、流量确认按钮（`开始计算`，避免误点直接跑几十 GB）、进度条、取消按钮、单条/批量复制、以及「发送到 115 老乡」按钮。
   - **入口**：`FilesScreen.kt`、`FileActionSheets.kt` 中仅当 `activeProvider == CloudProvider.PAN115` 且选中项包含非文件夹文件时显示「ED2K」入口（详情底栏、单文件菜单、多选更多菜单）。

2. **115「老乡」后端与原生 UI**
   - `app/src/main/java/com/cloud123/app/core/Pan115Config.kt`：补充 `pmsg.115.com`、`msg.115.com`、`home.115.com` 常量。
   - `app/src/main/java/com/cloud123/app/data/pan115/Pan115ChatModels.kt`：会话、老乡、群聊、好友申请、消息（文本/图片/文件/未知）、通知频道、通知条目数据模型。
   - `app/src/main/java/com/cloud123/app/data/pan115/Pan115ChatBackend.kt`：封装上述全部 HTTP 接口与容错解析。
   - `app/src/main/java/com/cloud123/app/ui/pan115/Pan115ChatViewModel.kt` & `Pan115ChatScreen.kt`（Miuix 风格）：
     - 顶部三段切换：`会话` / `老乡` / `通知`（`会话` 含置顶/未读/时间/预览；`老乡` 含新老乡申请角标与处理按钮、搜索添加老乡、我的老乡列表、群聊列表；`通知` 含通知频道与系统通知）。
     - 二级聊天详情页：消息列表（支持上拉加载历史、搜聊天记录、文本气泡、图片缩略图、网盘文件卡片带「转存到网盘」选目录按钮、长按复制/撤回/删除）、底部输入框 + 「发文件」选盘内文件面板（也支持直接接收预填文本如 ED2K 链接一键发出）。
   - **入口**：
     - `MineScreen.kt`：仅 115 显示「老乡」独立卡片（位于「账号/容量」卡片下方、「快捷入口」上方，一目了然）。
     - `ShareListScreen.kt`：仅 115 在右上角 `actions` 增加「老乡」图标按钮。
     - `AppRoot.kt`：挂载 `"pan115Chat"` overlay（支持传入可选 `initialDraftText` / `initialShareFiles`）。

## 6. 实现边界与默认决策（构建者决定）
- 发送网盘文件直接复用现有 `FolderPickerDialog` / 轻量 115 文件选择弹层（仅允许浏览与勾选当前目录文件）。
- ED2K 计算支持多选按顺序串行执行，避免同时拉满带宽并触发 115 风控。
- `Pan115HttpClient.postForm` / `getJson` 增加可选 `referer`/`origin` 适配 `pmsg.115.com`，沿用 120ms 节流与登录失效检测。
- 实测时重点验证：拉取真实会话/老乡/通知列表、打开某个会话看历史、对小文件跑通流式 ED2K 计算并校验标准结果、无崩溃（发送消息/加好友等写操作不在用户未确认时擅自向真实联系人发送）。

## 7. 验收与验证
1. **单元测试**：RFC 1320 MD4 官方测试向量、ED2K 单块/零字节/边界（9,728,000B）/多块（>9,728,000B）链接测试、老乡 JSON 解析（会话/好友/群聊/文本/文件消息/通知）测试。
2. **构建与模拟器实测**：全量 `testDebugUnitTest assembleDebug` 通过；安装至 `emulator-5554` 实测「我的」卡片与「分享」顶栏入口、「老乡」三段列表、会话详情页、文件页 ED2K 生成弹层及小文件真实流式计算，并附上真实 UI 预览图。
