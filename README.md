# 云合（YunHe）· 多网盘聚合第三方 Android 客户端

一款免费、无广告的第三方多网盘聚合 Android 客户端，在一个应用内统一管理 **123 云盘**、**光鸭云盘**、**115 网盘**、**百度网盘** 与 **PikPak** 的文件、传输、分享、媒体库与资源检索，内置 FFmpeg/libass 播放器、多源在线字幕、AI 字幕翻译与 Emby 媒体库查重。

> **声明：** 本项目基于 [ssabv/cloud123-android](https://github.com/ssabv/cloud123-android) 进行二次开发（光鸭协议参考 [ngfchl/guangya_flutter](https://github.com/ngfchl/guangya_flutter)，在线字幕与 CID 校验思路参考 [91270/MeiamSubtitles](https://github.com/91270/MeiamSubtitles)，PikPak 协议基于 [NihilDigit/pikpak-kotlin](https://github.com/NihilDigit/pikpak-kotlin)），由第三方独立维护与分发，不是 123 云盘、光鸭云盘、115 网盘、百度网盘或 PikPak 官方产品，与各网盘运营方均无隶属、授权或背书关系。应用完全免费、无广告，使用前请自行评估账号风险。

## 五网盘能力一览

| 网盘 | 登录方式 | 文件 / 分享 / 回收站 | 离线下载 | 秒传 / 跨盘秒传 | 特色能力 |
| --- | --- | :---: | :---: | --- | --- |
| **123 云盘** | 账号密码 / 手机登录、多凭证切换 | 支持 | 支持 | `123FLCPV2$` 口令 / JSON 秒传 | 123 保险箱、动态照片配对、社区搜索转存与投稿、臻影、光影阁默认保存盘、云解压 |
| **光鸭云盘** | 微信扫码 / 短信验证码、多凭证切换 | 支持 | 支持 | GCID/CID 秒传、光鸭 → 123 秒传 | 官方「TOKEN管理」与「多号秒传」、复用 PikPak 官方云端字幕（需本机已登录 PikPak） |
| **115 网盘** | 全部 20 端扫码 / Cookie 导入 | 支持 | 支持（可指定目录） | — | `m115` 加密直链播放下载、「老乡」原生聊天与本地群发防风控、在线流式 ED2K 生成器 |
| **百度网盘** | 百度 App 扫码 / Cookie / 裸 `BDUSS` 导入 | 支持 | **不支持** | — | PCS 多节点直链 + `/api/streaming` HLS M3U8 回退播放（按策略隐藏离线入口） |
| **PikPak** | 密码 / RFC 8628 浏览器授权 / Token 导入 | 支持（含有效期与递归搜索） | 支持（含失败重试） | GCID 秒传、PikPak → 光鸭秒传（60KB Range 采样 CID） | 多连接并发播放加速（`pikpak-stream://`）、磁力免离线秒转选文件、云端压缩包免解压浏览、官方云端字幕 |

> 五网盘凭据、队列与缓存按网盘及账号命名空间独立隔离，顶栏可随时切换数据源且不会互相退出。

## 核心功能

### 播放与字幕
- **ExoPlayer（Media3 1.8）多内核增强**：默认开启 NextLib FFmpeg 音频软解优先与 5.1/7.1 → 立体声 PCM 下混（解决 TrueHD / Atmos / E-AC-3 / AC-3 / DTS 等无声问题），内置 libass 渲染 ASS/SSA 字幕，支持 HLS 回退（百度等）与系统画中画（PiP）。
- **竖屏大 UI 与交互优化**：竖屏播放页采用放大后的图标、热区、进度条与底栏按钮（横屏独立保持）；锁定态自动隐藏解锁键，上下滑动调节音量/亮度采用顶部居中胶囊 HUD 且不唤出其他 UI；配备播放信息抽屉、音轨/字幕/AI 字幕大字号锚定浮窗及片头片尾跳过。
- **轻量 MKV 头部解析**：仅在打开单个文件详情页时通过 HTTP Range 轻量探测 EBML 头部，完整展示内封音轨与字幕轨道信息并缓存复用。
- **多源在线字幕与压缩包解压**：
  - **迅雷**（免 Token + 60KB Range CID 精确匹配）
  - **伪射手 Assrt.net**（自备 API Token）
  - **SubHD**（`subhd.me` / `subhdtw.com` / `subhd.one` 三域名一键测速与切换，内置可见 WebView 由用户亲自完成验证或下载后复用会话）
  - **PikPak 官方云端字幕**（PikPak 模式及已登录 PikPak 的光鸭模式免配置直查 `/oracle/subtitle`）
  - 本地安全解压 **ZIP / RAR4-5-7 / 7Z** 字幕压缩包，自动兼容 UTF-8 / UTF-16 / GB18030 转码并按视频缓存复用。
- **AI 字幕翻译与清洗（BYOK）**：支持自定义 OpenAI 兼容接口（内置 DeepSeek / 硅基流动 / OpenAI / 本地 Ollama 预设），覆盖内封/外挂/本地字幕双语或仅译文显示、批量预翻译与缓存，支持独立开关「去除语气词」与「去除听障词（SDH）」（API Key 与常规备份隔离）。

### 资源库与 Emby 查重
- **磁力播放**。在「资源库 → 站源设置 → 磁力播放与离线目录」选择已登录的 PikPak、115 或光鸭，分别指定目录。点击资源库中的磁力条目后，依次尝试会在失败或超时后切换网盘。同时离线会向所有选中的网盘提交任务，优先播放先就绪的视频，各盘保留已提交的任务和文件。只想保存时可选「仅转存」。
- **四大资源板块**：蜜柑计划、观影、**光影阁（LUMEN）**（123 云盘单/多目录后台自动转存、双通道秒级确认、默认展开 MediaInfo 与 DV+HDR 徽章）与 **磁力搜索**（7 个内置站点、全部站点并发、多关键词批量搜索、内置可见 WebView 人机验证引导与会话复用、统一排序/时间/大小筛选）。
- **Emby 媒体库查重**：单服务器加密接入（API 密钥 / 账号密码，AndroidKeyStore AES-GCM-256），支持仅索引指定媒体库筛选、海报墙「在库」角标及详情页多版本规格/季集对比。

### 文件管理、媒体库与工具
- **文件管理与查重**：浏览、搜索、上传、下载、移动、复制、重命名、分享管理、回收站、115 风格「重复文件」整页查重与 `ⓘ` 属性页、全盘存储清理、跨网盘秒传（光鸭 → 123、PikPak → 光鸭）与 `magnet:` 系统链接接管。
- **媒体库 / 音乐库 / 整理**：影视海报墙与播放记录、后台音乐播放器（歌词/定时暂停/锁屏控制）、TMDB/Bangumi 自动识别整理（可预览/还原）。
- **批量重命名 17 类规则与预设库**：支持提取音视频真实媒体参数、图像 EXIF、音频 ID3 与 CSV 映射改名，常用组合跨网盘共用。
- **界面与设置**：Miuix 风格（浅色 / 深色 / 跟随系统），支持自定义底栏标签、通用设置与分盘独立设置、强制高刷、配置备份与还原。

完整更新记录见 [CHANGELOG.md](CHANGELOG.md)。

## 早期界面预览

> 以下截图采集自早期双网盘版本（v1.2.3 时期），仅作基础交互参考；五网盘聚合、新版播放器、资源库与 Emby 等截图将在后续补充。

| 双网盘登录（123 / 光鸭扫码 & 短信） | 光鸭云盘主界面与顶栏切换 |
| :---: | :---: |
| ![双网盘登录](docs/images/guangya_login_overview.png) | ![光鸭主界面](docs/images/guangya_main_overview.png) |

| 光鸭秒传到 123 云盘全流程 | 分享管理与自定义底栏 |
| :---: | :---: |
| ![光鸭秒传到 123](docs/images/guangya_to_123_overview.png) | ![分享管理与自定义底栏](docs/images/share_and_nav_overview.png) |

| 通用设置与分盘独立设置 | 批量重命名与媒体参数提取 |
| :---: | :---: |
| ![设置拆分与预设库](docs/images/settings_overview.png) | ![批量重命名](docs/images/rename_overview.png) |

## 安装与构建

- **系统要求**：Android 8.0（API 26）及以上
- **安装包安装**：前往 [Releases](https://github.com/20172280m/yunhe-android/releases) 下载 APK 安装；如系统提示未知来源，允许后继续。应用包名保持 `com.cloud123.app` 不变，同签名版本可直接覆盖安装并保留全部数据与登录态（签名不一致时请先备份再卸载重装）。
- **本地构建**：
  ```bash
  ./gradlew assembleDebug
  ```
  如需构建正式签名 Release 包，在项目根目录配置 `keystore.properties` 后执行 `./gradlew assembleRelease`。

## 内置更新与发布新版本

打开「我的 → 设置 → 检查更新」即可检查新版本。客户端会并行请求以下 GitHub 镜像，对 APK 进行 512 KiB 真实吞吐测速，支持 HTTP Range 断点续传与低速自动换源，完成后校验 SHA-256：

- `edgeone.gh-proxy.com` / `gh-proxy.com` / `hk.gh-proxy.com` / `gh.dpik.top`

### 发布新版本

1. 修改 `app/build.gradle.kts` 中的 `versionCode` 和 `versionName`，并在 `CHANGELOG.md` 中补充对应版本的更新内容后提交代码。
2. 创建并推送对应的 `v版本号` 标签（例如 `v1.2.39`），或在 GitHub Actions 手动运行 `Build Release`。
3. GitHub Actions 会自动运行单测、构建 APK 并生成 `update.json` 发布到 GitHub Release：
   - 配置好签名 Secrets（`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`）时，构建正式签名 `yunhe-<version>.apk`；
   - 未配置签名 Secrets 时，自动降级构建可直接安装的 `yunhe-<version>-debug.apk`。

## 隐私与致谢

- 应用不集成广告或行为分析 SDK，账号令牌与使用记录保存在本机应用私有存储中（详见 [PRIVACY.md](PRIVACY.md) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，应用内「设置 → 关于」也可离线查看）。
- 感谢以下上游项目与参考实现：
  - [ssabv/cloud123-android](https://github.com/ssabv/cloud123-android)（MIT，二次开发上游基础）
  - [ngfchl/guangya_flutter](https://github.com/ngfchl/guangya_flutter)（光鸭云盘协议参考）
  - [91270/MeiamSubtitles](https://github.com/91270/MeiamSubtitles)（在线字幕检索与 CID 校验思路参考）
  - [NihilDigit/pikpak-kotlin](https://github.com/NihilDigit/pikpak-kotlin)（MIT，PikPak 协议 SDK）
