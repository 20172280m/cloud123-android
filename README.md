# 123 & 光鸭云盘第三方 Android 客户端

一款免费的第三方 Android 双网盘客户端，支持在一个应用内同时管理 **123 云盘** 与 **光鸭云盘** 的文件、传输、媒体库与分享任务，并支持 **光鸭文件直接秒传到 123 云盘**。

> **声明：**本项目基于 [ssabv/cloud123-android](https://github.com/ssabv/cloud123-android) 进行二次开发（光鸭协议部分参考 [ngfchl/guangya_flutter](https://github.com/ngfchl/guangya_flutter)），由第三方独立维护与分发，不是 123 云盘或光鸭云盘官方产品，与两家云盘运营方无隶属、授权或背书关系。应用完全免费、无广告，使用前请自行评估账号风险。

## 二开新增亮点（v1.2.3）

- **在线字幕搜索（参考 MeiamSubtitles）**：支持迅雷（免 Token + 60KB Range CID 精确匹配）与伪射手 Assrt.net（自备 Token + 原生 ZIP 解压与多条选择）双源并行检索，严格校验并自动兼容 UTF-8 / UTF-16 / GB18030 转码；下载后按视频缓存在本机自动复用，并无缝衔接 AI 字幕翻译。
- **AI 字幕翻译与清洗（BYOK）**：支持自定义 OpenAI 兼容接口（内置 DeepSeek / 硅基流动 / OpenAI / 本地 Ollama 预设），覆盖内封/外挂/本地 `.srt`/`.vtt`/`.ass`/`.ssa` 字幕双语或仅译文显示、批量预翻译与本地缓存；支持独立开关「去除语气词」与「去除听障词（SDH）」（API Key 与常规备份隔离）。
- **NextLib FFmpeg 软解与立体声下混**：默认开启 FFmpeg 音频软解优先与 5.1/7.1 → 立体声 PCM 下混，解决 TrueHD / Atmos / E-AC-3 / AC-3 / DTS 等高码率视频无声问题（详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）。
- **大字号锚定浮窗、播放信息抽屉与画中画**：音轨/字幕/AI 字幕设置浮窗改为更易阅读与点按的圆角卡片，新增右侧深色「播放信息」抽屉与系统 PiP 支持。
- **光鸭秒传（GCID/CID）与 Token 管理**：分享页火箭秒传按当前网盘自动切换并接入光鸭秒传工具（本地/光鸭生成 JSON、并发导入）；新增双网盘 Token 管理与多账号已存凭证快速切换。
- **全新沉浸式播放页 UI**：顶部状态栏显示时间/网速/电量与来源徽章，右上角集中提供选集、片头片尾快捷卡、铺满全屏与播放设置；左右边缘极简无框锁定与最右居中旋转屏幕；左下角实时展示 `EXO  MKV  码率  帧率` 参数摘要与「播放/暂停 + 下一集」。
- **通用设置新增「强制高刷」**：支持在高刷设备上锁定最高屏幕刷新率（切回应用自动重应用），并纳入配置备份/还原校验。
- **光鸭短信登录修复**：自动规范 `+86 ` 号码格式并兼容安全校验重初始化与滑块验证跳转。
- **双网盘独立切换**：登录页与顶栏支持随时在「123 云盘 / 光鸭云盘」间切换数据源，支持光鸭微信扫码与短信验证码登录；两套凭据、文件队列与缓存分区隔离，切换不会互相退出。
- **光鸭秒传到 123 云盘**：自动识别光鸭元数据 MD5、响应头 `Content-MD5` / 单片 `ETag`，缺失时可选内存流式计算 MD5（不落盘大文件）后提交 123 秒传；支持自动重建多级目录、重名策略选择、123 未命中时流式分片补传，以及仅导出 `123FLCPV2$` 口令 / JSON。
- **批量重命名 17 类规则与预设库**：新增提取视频/音频/图像真实媒体信息（分辨率、编码、HDR、帧率、声道等）、图像 EXIF 参数、音频 ID3 标签及 CSV 映射改名，重命名常用组合跨网盘共用。
- **通用设置与分盘独立设置**：主题、底栏显示、播放、整理规则与重命名预设统一归入通用设置；各云盘账号管理、媒体库目录、下载路径、冲突策略与秒传开关互不干扰。
- **分享管理与自定义底栏**：新增分享管理页（状态筛选、按转存/下载排序、批量导出与取消）；支持自定义底部导航栏显示标签与实时预览。
- **磁力链接关联与体验优化**：支持浏览器点击 `magnet:` 链接直接唤起离线下载；压缩文件列表顶部留白并修复大数据量离线任务分页异常。

完整更新记录见 [CHANGELOG.md](CHANGELOG.md)。

## 界面预览

| 双网盘登录（123 / 光鸭扫码 & 短信） | 光鸭云盘主界面与顶栏切换 |
| :---: | :---: |
| ![双网盘登录](docs/images/guangya_login_overview.png) | ![光鸭主界面](docs/images/guangya_main_overview.png) |

| 光鸭秒传到 123 云盘全流程 | 分享管理与自定义底栏 |
| :---: | :---: |
| ![光鸭秒传到 123](docs/images/guangya_to_123_overview.png) | ![分享管理与自定义底栏](docs/images/share_and_nav_overview.png) |

| 通用设置与分盘独立设置 | 批量重命名与媒体参数提取 |
| :---: | :---: |
| ![设置拆分与预设库](docs/images/settings_overview.png) | ![批量重命名](docs/images/rename_overview.png) |

## 核心功能

- **文件管理**：浏览、搜索、上传、下载、移动、复制、重命名、分享管理、回收站、123 保险箱，支持批量操作、秒传与跨盘秒传
- **媒体库**：扫描云盘目录生成影视库，海报墙、季集分组、播放记录
- **视频播放**：ExoPlayer 内核，支持内嵌与外挂字幕（ASS/SSA 由 libass 渲染）、音轨切换、倍速、跳过片头片尾、断点续播
- **音乐库**：扫描云盘音乐，后台播放、歌词、定时暂停、锁屏控制
- **媒体整理**：按 TMDB 信息自动识别电影、剧集与动漫（动漫不误判成电影），支持字幕组命名与中文季目录，标准化命名并归档到分类目录，可预览、可还原
- **社区搜索转存**：在应用内搜索 123 资源社区帖子，登录后自动回复解锁并转存分享链接，支持双域名切换
- **投稿到社区**：整理好的影视文件夹一键生成标题、标签与海报卡片投稿到社区，链接回复可见；也可投稿到臻影
- **失效标记共享**：转存时确认失效的帖子会被标记，别人看帖时显示疑似失效，省去无效回复（可在社区设置中关闭）
- **传输与离线**：上传/下载队列、断点续传、磁力 / HTTP(S) / `.torrent` 离线下载及系统 `magnet:` 链接接管
- **其他**：文件预览（图片、文本、PDF、压缩包等）、配置备份与还原、第三方挂载、设备管理
- **界面**：Miuix 风格，支持浅色 / 深色 / 跟随系统及底栏标签自定义

## 安装与构建

- **系统要求**：Android 8.0（API 26）及以上
- **安装包安装**：前往 [Releases](https://github.com/20172280m/cloud123-android/releases) 下载 APK 安装；如系统提示未知来源，允许后继续；覆盖安装可保留数据（签名不一致时请先备份再卸载重装）
- **本地构建**：
  ```bash
  ./gradlew assembleDebug
  ```
  如需构建正式签名 Release 包，在项目根目录配置 `keystore.properties` 后执行 `./gradlew assembleRelease`。

## 隐私与致谢

- 应用不集成广告或行为分析 SDK，账号令牌与使用记录保存在本机应用私有存储中。详见 [PRIVACY.md](PRIVACY.md) 与 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)（应用内「设置 → 关于」也可离线查看）。
- 感谢上游项目 [ssabv/cloud123-android](https://github.com/ssabv/cloud123-android) 与光鸭参考实现 [ngfchl/guangya_flutter](https://github.com/ngfchl/guangya_flutter)。

## 内置更新与发布新版本

打开「我的 → 设置 → 检查更新」即可检查新版本。客户端会并行探测以下 GitHub 镜像并对 APK 测速，按实测最快镜像下载并校验 SHA-256：

- `gh.dpik.top` / `gh-proxy.com` / `hk.gh-proxy.com` / `edgeone.gh-proxy.com`

### 发布新版本

1. 修改 `app/build.gradle.kts` 中的 `versionCode` 和 `versionName`，并在 `CHANGELOG.md` 中补充对应版本的更新内容后提交代码。
2. 创建并推送对应的 `v版本号` 标签（例如 `v1.2.0`），或在 GitHub Actions 手动运行 `Build Release`。
3. GitHub Actions 会自动构建可直接安装的 APK 并生成 `update.json` 发布到 GitHub Release：
   - 配置好签名 Secrets（`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`）时，构建正式签名 `123cloud-<version>.apk`；
   - 未配置签名 Secrets 时，自动降级构建可直接安装的 `123cloud-<version>-debug.apk`。
