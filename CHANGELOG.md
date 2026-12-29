# 更新日志（Changelog）

## v1.2.57 (2026-12-29)

扩展片库磁力链接排版升级、全站多标识补齐与会话状态保持修复。

### 下载链接与磁力标识

- 详情页「下载链接」预览卡改为双行通栏布局，第一行全宽展示磁力文件名（默认最多 2 行），支持点击右上角展开图标原地查看完整不截断文件名（最多 8 条）或一键跳转「全部磁力」。
- 「全部磁力」卡片取消右侧并排按钮占宽，改为顶部全宽文件名（最多 3 行）与底部标识/体积/日期/预览/更多操作行；存在 `LTX` 磁力时筛选栏自动出现 `LTX` 筛选；操作弹窗文件名放宽至 4 行。
- 全站片库卡片与磁力补齐 `字幕`、`高清`、`4K`、`有资源`、`LTX` 标识解析与展示：HTML 模式补齐 `.cover .tag-can-play` 与 `.tags > span` 解析及 `-C` / `-UC` 字幕识别，JSON 插件支持 `is_ltx` / `ltx` / `crack_model` 映射，本地足迹/收藏同步持久化 `isLtx`。
- 三列海报卡封面左上角、双联卡与排行榜封面左下角展示青蓝色 `LTX` 角标；列表与排行榜元数据行完整展示 `编号 / 日期 / 字幕 / 高清 / 有资源 / LTX`；详情元数据卡同步展示条目标识。

### 封面与切换稳定性

- 修复详情页「她们还出演过」与「你可能喜欢」竖版封面空白问题，`/small_covers/` 路径接入图床镜像并补齐 `/thumbs/` 与横版封面自动回退。
- 新增 `ExtCatalogSessionCache` 与资源库会话状态保持，在文件/媒体库页切换网盘或切回资源库时保留扩展片库当前页面、详情/演员堆栈与滚动位置，不再强制重载。

### 验证

- 963 项 Android 单元测试全部通过（0 失败，0 错误）。
- Release 签名包构建并在 Android 模拟器实测通过主页、排行榜、详情元数据、下载链接展开、全部磁力与推荐行封面。



## v1.2.56 (2026-12-29)

磁力资源库联动与自动播放升级。

### 磁力播放与多网盘离线

- 点击磁力后可按设置自动播放，支持依次尝试、同时离线和仅转存三种模式。
- 接入 PikPak、115 网盘和光鸭云盘的任务跟踪、指定目录、失败切换和视频定位。
- 每个网盘、每个账号独立保存离线目录和播放记录，避免账号或网盘之间串用。
- 自动选择离线资源中的视频文件，等待目录同步后再获取播放地址。
- 资源库设置页支持网盘顺序、参与网盘和等待时间设置。
- 保留干净的磁力操作面板、截图预览、复制和分享功能，不包含第三方下载广告。

### 扩展片库稳定性

- 插件接管站点域名、图床、语言和图片解码参数，未导入插件时不再裸连旧域名。
- WhatsLink 截图使用独立图片通道和 IPv6 优先连接，改善灰块和首屏等待。
- 修复搜索页系统返回跳回网盘主页的问题。

### 验证

- 950 项 Android 单测全部通过，新增磁力并行、失败切换、账号目录隔离测试。
- 公开授权的 Big Buck Bunny 样片实测，光鸭从提交到首帧约 6.5 秒。115 因登录失效跳过，PikPak 因任务确认超时暂不排名。



## v1.2.55 (2026-12-29)

网页 HTML 模式数据源插件全面对齐对标 App 的浏览体验：自动访客会话预热、无水印封面与头像、完整排行榜与详情信息、双推荐行与演员主页，并压缩搜索页顶部布局。

### 网页插件体验对齐与稳定性修复

- **访客会话自动预热**：新增 `ExtSessionCookieStore` 独立按域持久化会话 Cookie（只累积服务端下发项，不污染语言偏好），请求前自动跟随站点年龄确认链接换取正式访客会话，未登录状态下影片搜索与演员搜索可直接返回真实结果；需账号登录的分区、榜单与评论显示「请先登录」并提供「网页登录」入口。
- **无水印封面与缓存稳定性**：支持图床镜像 `pathReplacements` 路径映射与详情封面路径互换，列表/推荐/推荐双行统一使用正面竖封、详情 Hero 使用无水印横封、剧照墙只保留真实剧照并按序号排序；图片拦截器剥离条件请求头并替换过期缓存响应头，仅将校验通过的合法图片写入磁盘缓存，修复二次冷启动后图片变灰的问题。
- **排行榜与详情页对齐**：有码/欧美分区番号识别与英文页面字段适配（评分、日期、标签、演员），演员榜头像走镜像解码并支持扩展名回退；详情页元信息中英文去重，「她们还出演过」「你可能喜欢」使用真实竖封数据，磁力标题清理体积与文件数冗余后缀。
- **列表切换防串页与搜索页紧凑布局**：为列表请求引入上下文标识，切换 Tab / 排序 / 搜索关键词时不再短暂显示上一页列表或误编排行榜名次；搜索态顶栏合并为「返回 + 搜索框 + 搜索 + 翻译 + 刷新」单行，精简重复标题行并压缩筛选胶囊间距，首屏结果展示空间提升约四分之一。
- **验证**：新增 `ExtPluginParityTest` 与镜像缓存单测；全量 `145` 个测试套件 / `931` 项用例全通过（0 失败 / 0 错误）；合规扫描通过；Android 模拟器与对标 App 线上逐项实测对照通过。

## v1.2.54 (2026-12-28)

补齐扩展片库 P0 核心体验三项：剧照网格墙与可缩放/导出大图浏览器、搜索历史与「影片 / 演员 / 磁力」分 Tab 搜索、以及详情页磁力筛选排序与一键 WhatsLink 磁力内容预览联动。

### 剧照浏览器、搜索与磁力预览升级

- **剧照网格墙与大图缩放/导出**：新增 `ExtPhotoBrowserOverlay` 与 `file_paths.xml` 中的 `shared_images/` 临时共享目录；详情页点击「全部 N >」进入 3 列网格墙，点击任意剧照直达全屏大图浏览器，支持双指/双击缩放（`1x` 时不抢 `HorizontalPager` 横滑手势）、底部缩略图条（已避让悬浮底栏）、保存到相册（`Pictures/云合`）、复制图片与系统分享。
- **搜索历史与分 Tab 搜索**：`ResourceSourcePrefs`、`ExtCatalogStore` 与 `ExtCatalogSection` 新增最多 `20` 条搜索历史持久化（支持一键重搜、单条删除、清空）与 **影片 / 演员 / 磁力** 三个搜索 Tab；演员搜索兼容 HTML 与 JSON 插件模式并直达演员主页，磁力搜索优先按磁力排序并支持一键跳转「全网磁力」。
- **磁力筛选排序与 WhatsLink 预览联动**：`ExtCatalogDetailScreen` 磁力区升级为 `全部 / 高清 / 含字幕` + `默认序 / 按体积 / 按日期`（纯函数 `filterAndSortExtMagnets`）；每条磁力（含顶部预览卡与展开列表）新增「预览」按钮拉起 `ExtWhatsLinkPreviewDialog`，复用 `WhatsLinkService` 展示文件名、体积、文件数、类型与视频截图（点截图复用 `ExtPhotoBrowserOverlay` 放大），并提供一键复制与转存。
- **验证**：新增 `ExtP0FeaturesTest`；`10` 个测试套件 / `41` 项用例全通过（0 失败 / 0 错误 / 0 跳过）；`lintVitalRelease` 与 Release 打包通过（`63,836,354` 字节）；合规扫描通过；Android 模拟器实测通过搜索历史、演员/磁力分 Tab、3 列剧照网格墙、修复遮挡后的大图缩略图条、保存图片至 `Pictures/云合`、磁力按体积/按日期排序以及 WhatsLink 预览弹窗。

## v1.2.53 (2026-12-28)

补齐扩展片库详情页的「她们还出演过」与「你可能喜欢」横滑推荐行，打通 JSON 插件与 HTML 网页双模式解析并支持按首位演员回退拉取。

### 详情页双推荐行补齐

- **「她们还出演过」**：`ExtCatalogDetail` 新增 `actorItems`；`ExtCatalogService` 解析 `.actor-movies / .co-star / .same-actor` 等容器；`ExtSourcePluginEngine` 新增可配置字段 `actorItems`（默认兼容 `actor_movies / actor_items / also_starred / same_actor_movies`）并自动排除当前影片自身；`ExtCatalogDetailScreen` 在「下载链接」下方新增「她们还出演过」横滑海报行，详情响应未内嵌该列表但存在演员时会自动按首位演员拉取一次兜底。
- **「你可能喜欢」**：`ExtSourcePluginEngine` 补齐 `relatedItems`（默认兼容 `relative_movies / related_movies / related_items / similar_movies / recommendations`）解析并自动排除当前影片自身；`ExtCatalogDetailScreen` 统一标题为「你可能喜欢」，修复 `resolveInlineSectionIndex` 索引计算避免点击定位偏移。
- **验证**：扩展 `ExtSourcePluginTest` 覆盖双列表解析与当前影片去重；`9` 个测试套件 / `38` 项用例全通过（0 失败 / 0 错误 / 0 跳过）；`lintVitalRelease` 与 Release 打包通过（`63,787,153` 字节）；合规扫描通过；Android 模拟器实测通过详情页同时展示「她们还出演过」（`ACT-101 ~ 103`）与「你可能喜欢」（`LIK-201 ~ 203`）并自动排除当前影片，点击 `ACT-101` 正常跳转至新详情页。

## v1.2.52 (2026-12-28)

为扩展片库新增通用的声明式数据源插件引擎（`schemaVersion = 1`），支持导入 `json` / `html` 插件覆盖推荐、排行榜、搜索、详情、磁力、评论、演员与专题接口，公开仓库保持零硬编码域名或私有常量。

### 通用数据源插件与排行榜适配

- **声明式插件引擎**：新增 `ExtSourcePlugin` 与 `ExtSourcePluginEngine`，支持 `json` 与 `html` 双模式、`fallbackBaseUrls` 自动故障切换、`none` / `static_header` / `timestamp_md5_dot` 通用签名模板、自定义分区与排行榜周期映射、字段路径候选解析、以及 `<= 256 KB` 严格校验与空白占位模板（仅含 `example.test`）。
- **全链路路由与持久化**：`ResourceSourcePrefs` 新增插件 JSON、订阅链接、启停状态与解析缓存；`ExtCatalogService` 的列表、筛选、排行榜、详情、剧照、演员主页、专题列表及图片请求头均按需路由至已启用的插件。
- **插件导入管理与排行榜分区**：`ResourceLibraryScreen` 在「站源设置 → 扩展片库」新增 `数据源插件（可选）` 入口，支持 **粘贴 JSON / 订阅链接 / 本地 `.json` 文件** 三种导入方式、复制空白模板、启停切换、更新订阅与移除（导入后自动同步站点名、地址、图床前缀与混淆解码开关）；`ExtCatalogSection` 在排行榜中接入插件自定义周期文案与分区胶囊切换。
- **验证**：新增 `ExtSourcePluginTest`（校验配置约束、签名头、故障切换、JSON 排行榜/详情/磁力/评论解析及 HTML 自定义排行路径覆盖）；`9` 个测试套件 / `38` 项用例全通过（0 失败 / 0 错误 / 0 跳过）；`lintVitalRelease` 与 Release 打包通过（`63,787,156` 字节）；合规扫描通过；Android 模拟器实测通过「订阅链接导入插件 → 自动同步站点名与签名头 → 排行榜周榜/日榜/月榜与剧集分区切换 → 点击进入详情加载剧照、演员、磁力（`8.4 GB`）与评论」。

## v1.2.51 (2026-12-28)

重构扩展片库首页分区与列表二级筛选以贴近原生体验，补齐柔和交互动效，并新增默认关闭的自定义图片图床前缀、单字节混淆图片解码与原图自动回退机制（公开仓库零硬编码站点域名或私有常量）。

### 扩展片库分区筛选与动效优化

- **首页动态分区与列表二级筛选**：`ExtCatalogService` 新增 `ExtCatalogSectionLink`、`sectionLinks`、`sortLinks`、`hasMagnet` 与 `extractSectionLinks`（保留顶级分区如 `/movies` 并排除 `/movies/<id>` 详情链接）及 `extractSortLinks`，首页「近期更新」改用站点真实解析的分区胶囊（无分区时优雅回退）；列表页「全部 / 分类 / 磁力」升级为二级筛选（一层横向分区下划线 Tab + 二层左侧 `全部 / 可下载 / 含字幕` 胶囊 + 右侧固定 `AnchoredActionMenu` 排序下拉 `最新发布 / 磁力更新 / 评分优先`）；「全部 >」继承当前分区，「磁力」快捷入口预设 `可下载 + 磁力更新`。
- **柔和切换动画**：`ExtCatalogSection` 补齐 `animateColorAsState` 胶囊/Tab 变色、`animateDpAsState(spring)` 指示条滑动、`animateContentSize` 容器高度过渡、`AnimatedContent` 切换与弹性轮播圆点。

### 可选图床前缀与单字节混淆解码

- **零硬编码设置项（默认关闭）**：`ResourceSourcePrefs` 与 `ResourceLibraryScreen` 在「站源设置 → 扩展片库」新增 `自动解码单字节混淆图片` 开关，并在「扩展片库设置」弹窗新增可选 `图片图床前缀（可选，失败自动回退原图）` 输入框；副标题在填写前缀后标注 `· 自定义图床`。
- **独立图片加载器与透明回退**：新增 `ExtImageDecoder` 与专用 `ExtImageLoader`（独立磁盘缓存 `ext_img_cache`，共享底层连接池，不影响其它网盘图片），发往远端前自动剥离内部头 `X-Ext-Xor-Decode` / `X-Ext-Fallback-Url`，仅对魔数校验通过的 JPEG/PNG/GIF/WEBP 输出解码结果；镜像请求异常、`4xx/5xx` 或返回非图片内容时透明回退原图地址。列表页、双联预览卡、剧照轮播、演员主页与详情页均已接入。
- **验证**：新增 `ExtImageDecoderTest` 并扩展 `ExtCatalogServiceTest`；`8` 个测试套件 / `35` 项用例全通过（0 失败 / 0 错误 / 0 跳过）；`lintVitalRelease` 与 Release 打包通过（`63,738,001` 字节）；合规扫描通过；Android 模拟器实测通过动态分区与二级筛选/排序下拉、设置开关与弹窗、单字节 XOR 混淆镜像解码（列表绿图）及镜像 `404` 透明回退原图（列表与详情页紫图）。

## v1.2.50 (2026-12-28)

修复扩展片库「高清 / 中字 / 4K」分栏点击无效的问题，补齐卡片多标签解析与站内真实筛选链接提取，并消除静默回退逻辑。

### 扩展片库分栏与筛选修复

- **多标签解析与站内真实筛选链接**：`ExtCatalogService` 将卡片标签提取从首个标签扩展为全部标签（`tags`，上限 `8` 个），新增 `isHd` / `is4k` 字段与繁简/画质/字幕正则（同步更新 `ExtCatalogItemCodec` 编解码，兼容旧缓存）；新增 `extractFilterLinks`（同源且排除详情/登录等路径）与 `fetchListByUrl`，页面含真实「高清 / 中字 / 4K / 热门」筛选链接时优先请求服务端真实结果；新增 `matchesItemFilter` 与 `filterLatestItems`，无站内链接时改为基于当前页完整去重条目（`latestItems + allItems`）真实筛选。
- **移除 `.ifEmpty { raw }` 并完善空态与分类入口**：`ExtCatalogSection` 彻底移除静默回退；远端筛选结果按分栏名配对缓存避免闪现上一分栏数据；切换分栏自动回到 `HorizontalPager` 第 `1` 页，右上展示 `N 部` 或加载圆圈，并保留标题栏与胶囊便于切回；命中为 `0` 时展示 `当前页暂无「...」条目` 轻卡片与 **查看全部** / **搜「...」** 按钮；「分类」快捷入口不再对内置 `高清 / 中字 / 4K / 热门` 硬拼 `&cat=高清`；卡片角标在 `4K` / `高清` 分栏下直接标注 `4K` / `高清`。
- **验证**：新增 `ExtCatalogServiceTest.parsesMultiTagCardsFilterLinksAndFiltersHonestlyWithoutFallback`；`5` 个测试套件 / `27` 项用例全通过（0 失败 / 0 错误 / 0 跳过）；`lintVitalRelease` 与 Release 打包通过（`63,705,247` 字节）；Android 模拟器实测通过「高清」多标签本地筛选（`2 部`）、「中字」站内链接远端拉取（`2 部`）与「4K」无匹配诚实空筛选态（`0 部`）。

## v1.2.49 (2026-12-28)

优化扩展片库双联预览卡右横幅剧照轮播逻辑，并将扩展片库实体列表页与光影阁的排序交互统一升级为固定可见的下拉选择菜单。

### 资源库交互与展示优化

- **右横幅剧照轮播与无剧照回退**：`ExtCatalogService` 将封面变体与真实剧照分离，列表中无剧照时静默按需并发预取（上限 `2` 路）详情页剧照且不触发验证弹窗或误记浏览足迹，补充匹配 `.tile-images / .preview-image / .movie-images / .video-preview` 并跳过 `.preview-video-container / .video-player / [data-fancybox='video']` 与 `href="#..."` 预告片缩略图；`ExtCatalogSection` 新增 `ExtStillBanner`（推荐/列表、演员主页、制作商/分类页三处共用），有剧照时支持左右滑动及轻点切图（`2~5` 张圆点、`>5` 张显示 `N / M`），无剧照或加载全失败时回退长封面。
- **扩展片库制作商/分类页排序下拉菜单**：`ExtCatalogCollectionScreen` 将原有点击轮询切换改为复用原生 `AnchoredActionMenu`（宽度 `212.dp` 确保「发布日期倒序」单行完整显示），触发图标改为 `MiuixSymbols.chevronDown`，支持直选 `发布日期倒序 / 评分最高 / 默认顺序` 及当前选中态高亮打勾，并支持返回键收起。
- **光影阁排序按钮固定右侧与下拉菜单**：`LumenSection` 将排序按钮从分类横滑栏末尾移出，左侧分类胶囊在 `weight(1f)` 区域独立横滑、右侧排序按钮始终可见；交互同步改为复用 `AnchoredActionMenu`（宽度 `192.dp`），支持直选 `最新入库 / 评分优先 / 年份优先`。
- **验证**：新增 `ExtCatalogStillsTest`（6 项）；本地 7 个测试套件 / 29 项用例全通过、`lintVitalRelease` 通过，Release 构建通过；Android 模拟器实测通过剧照预取与横滑切图/无剧照回退长封面、制作商页下拉排序重排、以及光影阁分类横滑到底时右侧排序按钮固定可见与评分/年份重排。

## v1.2.48 (2026-12-28)

补齐扩展片库独立演员主页、制作商/导演/系列/发行商/类别实体列表页（支持右上角随时切换双联宽卡与三列海报网格），以及「AI 优先 + 免费公开接口兜底」的外文标题翻译功能（一并包含 `v1.2.47` 因 CI 临时断网未发出的上游 `v1.1.38` 合入及复制体验优化）。

### 扩展片库功能完善

- **独立演员主页（直连 `/actors/<id>`）**：`ExtCatalogService` 新增 `ExtCatalogActorPage`、`buildActorUrl`、`fetchActorPage` 与 `parseActorPageHtml`（提取头像、别名、影片数、主流社交主页链接并排除分享/意图链接、作品列表、`nextPageUrl` 与繁简翻页，缺失主页地址时回退姓名搜索）；新增 `ExtCatalogActorScreen`，支持顶栏爱心关注（本地持久化）、双联/三列海报网格切换（共享持久化偏好）、社交外链按钮、`TA的作品` 分区、`全部 / 含字幕` 筛选、滑动自动翻页与 16 条内存缓存。`ExtCatalogDetailScreen` 的演员头像卡与元信息栏「演員：」文字链接均直达演员主页。
- **制作商 / 导演 / 系列 / 发行商 / 类别实体列表页**：`ExtCatalogDetail` 提取并保留 `metaLinks` 与 `tagLinks` 真实链接；新增 `ExtCatalogCollectionScreen`，支持爱心关注（本地持久化）、右上角按钮在**单列双联预览卡**与**三列竖版海报网格**间即时切换、`影片 | 单体作品 | 可下载 | 字幕` 二级 Tab、`译 / 原` 胶囊及 `发布日期倒序 / 评分最高 / 默认顺序` 排序。`ResourceLibraryScreen` 将详情路由升级为 `extOverlayStack` 堆栈，支持「详情 ↔ 演员主页 / 实体列表 ↔ 作品详情」双向推拉转场与逐级返回。
- **外文标题翻译与本地缓存**：新增 `ExtTitleTranslator`，优先复用「AI 字幕」已配置的 OpenAI 兼容接口（含本地 Ollama），未配置或请求失败时自动回退免费公开接口（`translate.googleapis.com` GTX → `api.mymemory.translated.net`），自动保留番号前缀、跳过纯中文标题并持久化 LRU 缓存（最多 `600` 条）；「站源设置 → 扩展片库」新增 `自动翻译外文标题` 开关（默认关闭），列表页、演员主页与详情页均提供轻量 `译 / 原` 替换切换。
- **验证**：新增 `ExtCatalogActorTest`、`ExtCatalogCollectionTest` 与 `ExtTitleTranslatorTest`；5 个测试套件 / 14 项用例全通过（0 失败 / 0 错误 / 0 跳过）；最终 Release 构建通过（`63,688,869` 字节、`lintVitalRelease` 通过）；Android 模拟器实测通过演员主页直连 `/actors/<id>` 与元信息双入口、制作商页直连 `/makers/...` 与双联/三列切换、无 API Key 下日文标题实时翻译及详情页缓存秒切、`站源设置` 自动翻译开关。

## v1.2.47 (2026-12-28)

同步合入上游 `ssabv/cloud123-android` `v1.1.38` 无冲突兼容更新，重做资源库复制反馈胶囊并统一文案为「已复制」，并将扩展片库磁力列表的复制按钮升级为与整体风格一致的浅蓝胶囊。

### 上游同步与资源库体验优化

- **合入上游 `v1.1.38` 兼容改动**：合入 `d3717b4` 与 `0d39322` 中无冲突且兼容多网盘架构的 `41` 个文件（涉及 `OrganizeHistoryStore`、`AudioTagRepository`、`BoundedInput`、`MusicScanner`、`PageMessage`、`UserMessage`、`Theme` 及整理规则/收藏/保险箱/归档/备份/预览/回收站等界面与回归测试 `FrontendRegressionTest`），跳过已分叉的 CI 工作流、多盘冲突文件与会破坏现有签名/本地 LAN TMDB 的改动。
- **紧凑型复制提示胶囊**：`ResourceLibraryScreen` 新增 `CompactToastPill`（居中深色半透明圆角胶囊，`bottomClearance + 14.dp` 避开悬浮底栏不遮挡，时长缩短为 `1100ms` 并附平滑淡入淡出），`ResourceSourcesScreen` 同步接入。
- **单条复制文案统一为「已复制」**：精简 `ExtCatalogDetailScreen`、`HgemeDetailScreen`、`LumenSection`、`MikanSection`、`ResourceLibraryScreen` 与 `SaveMagnetSheet` 的单条复制反馈为「已复制」，批量复制仍保留「已复制 N 条磁力链接」。
- **扩展片库磁力卡片与浅蓝「复制」胶囊**：`ExtCatalogDetailScreen`「全部磁力」行改为外层 `Row` 布局，左侧磁力卡片略微收窄（`weight(1f)`，避免与按钮嵌套误触），右侧独立放置垂直居中、放大至 `horizontal = 16.dp / vertical = 10.dp`（`13.sp`）的无图标浅蓝圆角胶囊（浅色 `primary` `12%` 底 / 深色 `20%` 底），与 `SaveMagnetSheet` 及上方筛选胶囊保持一致；补充 `sizeText` / `dateText` 单行省略保护。
- **验证**：合入上游后全量单测 `137` 套件 / `893` 用例全通过（0 失败 / 0 错误 / 0 跳过）；最终 Release 构建通过（`63,590,557` 字节、`lintVitalRelease` 通过）；Android 模拟器实测通过「已复制」紧凑胶囊定位、新版磁力卡片宽度与浅蓝「复制」按钮排版及剪贴板写入。

## v1.2.46 (2026-12-28)

优化资源库顶栏布局与详情页视觉转场体验，修复进入详情页图片闪烁问题，并将扩展片库评论与全部磁力改为单页连续滚动展示，补齐底边快捷跳转白条、新版复制胶囊按钮与评论长按复制。

### 资源库与详情页体验优化

- **资源库单行紧凑顶栏**：`ResourceLibraryScreen` 移除冗余标题空白顶栏（`showTitle = false`），将板块切换器与站源设置按钮合并到同一行，设置按钮缩小为 `36dp` 点击区 / `19dp` 图标并与下方操作图标右缘对齐，显著释放顶部可视空间。
- **详情页不透明丝滑转场与主色缓存**：`ResourceLibraryScreen` 为 4 个资源详情页、站源设置及相关推荐切换接入类 iOS/MIUI 缓动曲线（`CubicBezierEasing(0.32f, 0.72f, 0f, 1f)`，进场 `420ms` / 退场 `360ms`）的不透明水平推入动画，配合底层列表 `-22%` 视差、`0.985f` 微缩放、`0.24f` 暗遮罩与 `18dp` 柔和左边缘阴影，彻底消除半透明文字重影；`ExtCatalogDetailScreen` 将默认底色从红棕色调整为中性深岩灰（`#2F3540`），新增 64 条 `LruCache` 配色缓存并优先从 Coil 内存缓存采样，避免首帧底色跳变。
- **详情页图片防闪烁**：`ExtCatalogDetailScreen` 新增 `resolveDetailImageReferer` 对列表已展示图片固定沿用初始来源，`extractBackdropColor` 取色请求禁用内存缓存写入（`CachePolicy.DISABLED`）防止小图覆盖高清缓存，并统一通过 `buildDetailImageRequest` 复用 `memoryCacheKey` + `placeholderMemoryCacheKey`、关闭 `crossfade` 及为剧照列表补稳定 `key`；`HgemeDetailScreen`、`MikanDetailScreen` 与 `LumenDetailScreen` 同步加固缓存键与请求复用。
- **页内连续滚动评论与全部磁力**：`ExtCatalogDetailScreen` 移除浮层遮挡抽屉，将「`评论 (N)` | `全部磁力 (M)`」分区直接并入主 `LazyColumn`，随页面自然下滑出现不遮挡上方剧照与下载链接；恢复底边轻巧圆角白条快捷入口（按扣除 `bottomClearance + 28.dp` 后的可视底边判定可见性，轻点平滑滚动跳至评论区，滚入视野后自动滑出隐去）；封面播放按钮与下载链接展开按钮平滑跳转至页内「全部磁力」标签。
- **复制按钮与长按复制评论**：磁力「复制」按钮由裸粉文字升级为极简圆角胶囊按钮（`MiuixSymbols.copy` 图标 +「复制」）；`ExtCommentCard` 接入 `combinedClickable` 与触感反馈，长按评论即可复制正文并提示「已复制评论」。
- **验证**：新增 `ExtCatalogDetailImageTest` 与 `ExtCatalogDetailAutoCommentsTest`；Android 36 模拟器实测通过详情防闪图连续帧、紧凑单行顶栏、无重影进出场转场、页内评论连续滚动、底边白条一键跳评论、长按复制系统剪贴板校验及新版磁力复制按钮。

## v1.2.45 (2026-12-28)

修复夸克网盘扫码登录后「未能获取夸克账号 UID」报错及 Cookie 滚动续期导致的空白页卡死问题，并完善夸克分享记录字段映射。

### 夸克网盘真实账号实测修复

- **UID 解析与 Cookie 兜底**：`QuarkConfig` 新增 `cookieValue` 与 `stableFallbackUid`（优先读取真实 `__uid` Cookie；缺失时对 `__kps / __pus / __puus` 做 SHA-256 摘要加 `qk_` 前缀，确保多号隔离且不把令牌原文写入本地分区键）；`QuarkMappers.toUserProfile` 补充顶层 `id`、`__uid` Cookie 及已登录态哈希兜底（避免误命中嵌套 `config.id`），并支持从 `member` 回填昵称；`QuarkUserBackend` 与 `QuarkAuthRepository` 同步接入新规则，不再截取原始令牌前缀作为 `cachedUserId`。
- **Cookie 续期防白屏卡死**：`QuarkAuthRepository` 新增 `activeSessionToken` 记录登录/恢复瞬间的稳定会话标识；服务端通过 `Set-Cookie` 滚动续期 `__puus / ctoken` 时立即更新请求凭据与持久化，但保持 `activeSessionToken` 不变，避免 `AccountDataGate.checkSession()` 误判会话变更及 `invalidate` 失配停留在空白页；旧 Cookie 的 `401` 也不会误踢已续期的新会话。
- **分享记录字段映射修正**：`QuarkMappers.toShareRecord` 改为正确读取 `download_pv`、跳过 `click_pv=-1` 回退 `visit_user_count`，并改由 `first_file.dir` 精确判定文件夹图标。
- **验证**：135 套件 / 890 项 Android 单测全通过（0 失败 / 0 错误 / 0 跳过）；Android 36 模拟器完成真实夸克账号扫码登录直连（文件列表、昵称/SVIP/容量、`100+` 分享管理及 `32.49GB` 原盘硬解起播与跳转 `38:39`）。

## v1.2.44 (2026-12-28)

补齐扩展片库详情页演员头像规则推导与回退链路，并为磁力保存弹窗的预览截图放大窗口增加左右滑动轮播切换。

### 扩展片库与磁力预览体验优化

- **演员头像推导与回退**：`ExtCatalogService` 新增 `originOf`、`extractActorId`、`deriveAvatarUrl` 与 `alternateAvatarUrl`，当详情页演员行未附带图片时按 `{封面 origin}/avatars/{actorId 前 2 位小写}/{actorId}.{jpg|jpeg}` 自动推导（标题/导演/片商/发行/系列或演员名含日文假名优先 `.jpg`，否则 `.jpeg`，零硬编码域名）；同时支持提取 `span.avatar / .avatar / .actor-avatar` 的 `style="background-image: url(...)"` 与 `data-bg` 等属性。`ExtCatalogDetailScreen` 的 `ExtActorCard` 增加 `onError` 处理，加载失败时先尝试 `.jpg ↔ .jpeg` 互换重试一次，仍失败再回退首字占位。
- **预览截图放大左右滑动**：`SaveMagnetSheet` 将放大弹窗从单张 `zoomedShotUrl` 升级为基于 `HorizontalPager` 的多图轮播（固定 `260.dp` 高度避免切换跳动，标题显示 `预览截图 X / N`，多图底部附居中圆点指示器，预览列表变更自动重置越界索引）。
- **验证**：135 套件 / 889 项 Android 单测全通过（0 失败 / 0 错误 / 0 跳过）；Android 36 模拟器实测通过 `WhatsLink` 放大预览 `2 / 5 ↔ 3 / 5` 双向滑动与演员头像直接命中、`.jpg → .jpeg` 互换重试及双 `404` 首字占位回退。

## v1.2.43 (2026-12-28)

接入夸克网盘（完成六大网盘并行独立会话聚合），修复专项审查发现的 10 项稳定性与安全性问题，并修复扩展片库详情页演员/分类误抓导航栏等 6 处解析问题。

### 夸克网盘接入

- **独立会话与多方式登录**：新增 `QuarkConfig`、`QuarkHttpClient`、`QuarkSessionStore` 与 `QuarkAuthRepository`（支持夸克 App 扫码登录、内置 `WebView` 网页登录自动读取 Cookie 以及手动粘贴 `__pus / __puus` Cookie 导入）；补齐紫色品牌图标 `ic_brand_quark.xml` 与多账号存储隔离。
- **核心网盘能力**：新增 `QuarkFileBackend`、`QuarkUserBackend`、`QuarkShareBackend`、`QuarkSharedLinkBackend` 与 `QuarkMappers`，支持浏览、搜索、回收站、增删改查、下载、在线播放（大文件或 `23018` 直链受限自动回退 HLS 转码流）、我的分享管理及 `pan.quark.cn/s/...` 分享链接识别与转存；`QuarkOfflineBackend` 按夸克公开网页协议真实能力如实提示不支持磁力离线。
- **6 网盘 UI 精修**：新增紧凑型 `CompactProviderTabBar`，修复登录页与登录凭证管理页原有分段栏裁切 `123` 的问题；修正 `ProviderSettingsScreen` 各云盘独立协议说明文案（不再误显示光鸭说明），并优化设置页「已支持」为 `6 个网盘` 展示全名。

### 稳定性修复与扩展片库详情页解析修正

- **夸克 10 项审查修复**：移除固定 `"quark-user"` 兜底避免多账号串号；`onCookiesRefreshed` 校验 `expectedCookie` 防切号竞态覆盖；`MediaMetaRepository` 对非夸克域名剥离 Cookie；`MediaSourceRepository` 大视频补充 HLS 候选且不吞真实报错；`QuarkSharedLinkBackend` 修正非密码错误与错误提取码透传、在 `DONE / FAILED` 时清理 `pendingSaves`、与 `videoStreamingFallbackUrls` 遇 `401 / 31001 / 31002` 均触发 `notifySessionExpired`；`TokenManager` 回填夸克 `cachedUserId / cachedName`；`mergeSetCookies` 识别 `Max-Age<=0` 与空值删 Cookie；`QuarkShareBackend.listAll` 与 `loginWithCookie` 兜底校验均透传取消与真实错误；修正 `CompactProviderTabBar` 的 `ModifierParameter` 警告。
- **扩展片库详情页修复**：`ExtCatalogService` 全面排除导航栏/页头/菜单容器及分类索引词，优先从 `.actor-list` 与元数据 `演員/類別` 行提取真实演员与相关分类（清理 `♀/♂`）；合并繁简同义元数据键并去重编号/评分行；过滤推广噪声行；`RATING_REGEX` 兼容两位小数，`RATING_COUNT_REGEX` 仅从评分元素与评分行提取人数并排除 `評分` 字样误匹配日期；`ExtCatalogDetailScreen` 多值行不再整串拼下划线跳转搜索。
- **验证**：135 套件 / 888 项 Android 单测全通过（0 失败 / 0 错误 / 0 跳过）；Android 36 模拟器实测通过顶栏 6 网盘下拉、夸克登录扫码/网页/Cookie、设置页、夸克协议说明、凭证管理及 `WhatsLink` 公网磁力预览（含 1.77GB 真实横滑缩略图与点击放大弹窗）。

## v1.2.42 (2026-12-27)

全面精修扩展片库移动端视觉与详情页沉浸式体验：首页升级为 `3×2` 分页竖版海报网格与通透无灰盒双联卡片，详情页重做为封面主色渐变背景、燕尾金色评分丝带与可展开评论/全部磁力抽屉。

### 扩展片库首页与详情页精修

- **首页 `3×2` 分页海报与通透双联卡片**：`ExtCatalogSection` 快捷入口改用浅/深色自适应微描边圆角卡片；「近期更新」升级为 `HorizontalPager` `3×2` 分页竖版海报网格（每页 6 张，含标题、玫粉番号 + 橙色 `字幕` 或绿色 `有资源`、日期与居中胶囊分页点）；「我的关注」与推荐流统一采用去外层灰盒的通透双联预览卡片（左竖封面 + 右横 5 点轮播 + 爱心收藏 + 五星评分人数 + 彩色三段元数据）。
- **封面主色沉浸式详情页**：`ExtCatalogDetailScreen` 纯 `Bitmap` 降采样提取封面平均色并柔和压暗作为渐变背景，滚动时平滑切换吸顶迷你封面顶栏；Hero 封面下方为半透明元数据卡与 `Canvas` 绘制的燕尾金色评分丝带，`编号 / 导演 / 制作商 / 系列` 支持点击跳回搜索。
- **分类、演员、剧照、相关推荐与展开抽屉**：新增「相关分类」横滑胶囊、「演员」白底卡片、「剧照」横滑画廊（点击全屏 `HorizontalPager` 轮播）、「下载链接」半透明卡片（优化绿框 `高清` / 橙框 `字幕` 标签内边距至 `5dp × 2dp`）与「你可能也喜欢」竖版海报行；底部常驻圆角抽屉把手，轻点或上滑展开 **`评论` | `全部磁力`** 双 Tab，返回键先收起抽屉再退出详情。
- **解析与联动**：`ExtCatalogService` 新增 `ExtCatalogActor`、`ExtCatalogComment` 及详情页评分、人数、演员、相关推荐与评论解析；`ResourceLibraryScreen` 打通 `onOpenRelated` 与 `onSearchKeyword`；`ExtCatalogServiceTest` 补齐详情页新增字段单测。
- **验证**：134 套件 / 876 项 Android 单测全通过（0 失败 / 0 错误 / 0 跳过）；Android 36 模拟器完成 `3×2` 分页首页、无边框双联卡片、沉浸式详情页顶部/中部、描边标签修复及展开态评论抽屉实机截图核验。

## v1.2.41 (2026-12-27)

资源库接入 `WhatsLink` 磁力内容预览与可选 `BTDigg` 磁力站源，并新增默认关闭、用户自填站源的「扩展片库」板块（五层主页面结构、双联预览卡片、本地足迹与关注持久化、详情画廊与磁力一键存盘）。

### 磁力预览与可选站源增强

- **保存前实时内容预览**：新增 `WhatsLinkService`（支持 1 MiB 响应上限与 60 条 LRU 内存缓存，站源设置可自定义接口地址），并在 `SaveMagnetSheet` 集成可折叠预览卡片，转存离线前可查看文件数、总体积与预览缩略图。
- **可选 `BTDigg` 磁力源**：`ResourceSourcePrefs` 与 `ResourceSearchService` 新增 `BTDIGG_HTML` 解析器（`.one_result` 结构与翻页）及 `429` 限流提示；因公共节点较易触发限流，默认关闭，可在「站源设置」中按需启用。

### 扩展片库（默认关闭 · 自填站源）

- **五层主页面结构与双联预览卡片**：不内置任何第三方站点域名或私有签名常量，仅在「站源设置」开启并填写地址后于资源库顶栏显示；包含紧凑顶栏（站点名 + 搜索/刷新/网页验证图标）、二级下划线 Tab（`足迹 | 推荐 | 排行榜`）、4 格快捷入口（`全部 / 分类 / 磁力 / 收藏`）、「近期更新」横滑竖版海报区（含分类胶囊、评分角标与居中分页指示点）、「我的关注」区及无广告流设计。
- **双联卡片与主题自适应**：单列宽版卡片采用左竖版封面 + 右横向预览图 `HorizontalPager` 轮播（左下角 5 点指示器、轻点切帧、右上角爱心关注开关），下部展示 2 行标题、五星评分人数与彩色三段元数据（编号 `/` 日期 `/` 字幕或徽标）；深色模式采用 `#1C1C21` 深炭黑底与玫粉 `#EC6F8C` / 暖橙 `#F6A241`，浅色模式采用 `#F4F5F7` 柔和卡片底自适应切换。
- **本地持久化与详情转存**：新增 `ExtCatalogItemCodec` 与 `ExtCatalogStore`（`SharedPreferences` 持久化足迹上限 80 条、关注上限 120 条，详情页与卡片双向同步）；详情页支持滑动图集放大、标签元数据、高清/含字幕筛选与按大小排序，点击磁力直接拉起 `SaveMagnetSheet` 预览并提交离线；遇人机验证自动引导至可见 `WebView` 完成并复用会话。
- **验证**：补齐 `WhatsLinkServiceTest`、`ExtCatalogServiceTest` 与 `ResourceSearchServiceTest` 用例，134 套件 / 876 项 Android 单测全通过（0 失败 / 0 错误 / 0 跳过）；Android 36 模拟器完成深浅双色首页、双联预览轮播切换、关注持久化、排行榜与 `WhatsLink` 预览实机核验。

## v1.2.40 (2026-12-27)

修复百度网盘「分享管理」名称全显示 `0`、无法取消分享以及永久有效状态误判 3 处问题，并在 Android 36 模拟器实测核验通过。

### 百度网盘分享管理修复

- **真实名称与提取码哨兵值清洗**：针对百度 `share/record` 常返回 `name/title = 0`（或 `"0"`）的问题，`BaiduMappers.toShareRecord` 过滤 `"0"` / `"null"` 哨兵值并优先回退提取 `typicalPath` 的文件/目录名；同步清洗 `passwd = "0"`。
- **取消分享协议修正**：`BaiduShareBackend.cancel`（`buildCancelForm`）将表单字段由误写的 `filelist` 修正为百度 `share/cancel` 要求的 **`shareid_list`**（`shareid_list=[<id>]`），并补齐 `channel=chunlei` 查询参数。
- **有效状态与过期时间判定**：修正百度 `share/record` 中 `status=0` 且 `expiredType=1` 表示**永久有效**（原误判为 1 天过期），补充 `lastExpireTime` / `expiredTime` / `expiredType == -1` 及底层文件已删除（`分享的文件已被删除` / `分享已过期`）的失效判定。
- **验证**：`BaiduBackendTest` 新增哨兵值、永久有效、已删除分享与 `shareid_list` 取消表单用例，132 套件 / 864 项单测全通过（0 失败 / 0 错误 / 0 跳过）；Android 36 模拟器实测分享管理页正确显示 `分享数 20（有效 1）` 与真实名称。

## v1.2.39 (2026-12-27)

修复百度网盘大视频直链 `HTTP 403` 无法起播问题，补齐杜比视界 Profile 5 无原生解码器时的 GPU 色彩校正与软解硬解保护，并完成 GitHub 仓库更名（`yunhe-android`）与发行包命名升级（`yunhe-<ver>.apk`）。

### 百度网盘视频播放修复

- **直链与多路回退重构**：`BaiduConfig` 将 `DOWNLOAD_USER_AGENT` 升级为完整 `NetdiskUA` 并新增 `PAN_USER_AGENT` / `DLINK_REFERER` / `API_WEB_FILEMETAS`；`BaiduFileBackend.directDownloadUrls` 调整为 `/api/filemetas` `dlink` → `xpan/multimedia` `dlink` → 去重 `locatedownload` 备用节点 → `PCS_DOWNLOAD` 兜底，并对查询路径空格统一编码为 `%20`。
- **首路直连与自动切换**：`MediaSourceRepository.buildPlaybackAttempts` 针对百度 `d.pcs.baidu.com` 直链优先尝试 `pan.baidu.com` UA，随后依次回退 `NetdiskUA`、浏览器 UA、去重 CDN 节点及 HLS `M3U8_AUTO_1080/720/480`（跳过 `SimpleCache` 且不带 `customCacheKey`）；`PlayerScreen` 在就绪（`STATE_READY`）时自动清除「当前线路不可用 / 原画线路不可用」提示，诊断日志记录 HTTP 状态码并脱敏 Cookie 与签名。
- **验证**：Android 36 模拟器实测 `23.29 GB` 与 `4.34 MB` 百度视频均首路起播成功（约 2.1–2.4 秒），全程零 `HTTP 403` 与重试提示。

### 杜比视界 Profile 5 播放修复

- **软解保护与容器缺失推断**：新增 `DolbyVisionSupport`——在软解模式下仍保留硬件 `video/dolby-vision` 解码器（当不存在任何软解 DV 解码器时）避免误退化偏色；除标准 `dvhe/dvh1/dav1/dva1.05` 外，补充 `inferProfile` 针对缺失 `dvcC`/`codecs`（例如改扩展名为 `.mp4` 的 `video/x-matroska` 文件）且文件名带 DV 标记、非 PQ/HLG 时自动识别为 Profile 5。
- **IPTPQc2 → BT.709 GPU 色彩校正**：新增 `DolbyVisionProfile5Effect`（基于 Media3 `BaseGlShaderProgram`），仅在 Profile 5 且无原生 DV 解码器时动态挂载（支持硬件 DV 的真机保持 `SurfaceView` 直通），反解误按 YCbCr 展开的像素并经 `libplacebo` `pl_ipt_ipt2lms` → ST 2084 PQ EOTF → `pl_ipt_lms2rgb(BT.2020)` → BT.709 亮度保留 Reinhard 色调映射 → sRGB 输出，消除经典偏绿/偏紫。
- **极简控制提示条**：仅在 Profile 5 且无原生 DV 解码器时随控制栏显示/隐藏 `杜比 P5 色彩校正已开 · 关闭 · 切转码`（软解时另显示 `切硬解`），播放中可实时切换对比；模拟器实测 `4KHQ_DV_DTS&DDP&AAC.mp4` A/B 开关色彩恢复自然且零 GL 报错。

### 品牌、仓库与发行包迁移

- **仓库与包名**：GitHub 仓库已更名为 `20172280m/yunhe-android`（4 个加速镜像对旧 `cloud123-android` URL 的 301 重定向均已实测返回 `200` `update.json`）；CI 工作流发行包更名为 `yunhe-<ver>.apk`，Release 标题改为 `云合 v<ver>`，并同步更新 `README.md`、`PRIVACY.md`、`privacy_policy_zh.txt`、`UpdateRepository.kt`、`SettingsScreen.kt` 与 `UpdateRepositoryTest.kt`。
- **兼容承诺**：应用包名保持 `com.cloud123.app` 与统一签名不变，可直接覆盖升级保留数据；Emby 回退 `deviceId` 与上游开源署名保持不变。
- **单测**：132 套件 / 863 项 Android 单元测试全通过（0 失败 / 0 错误 / 0 跳过）。

## v1.2.38 (2026-12-27)

放大竖屏播放页 UI 尺寸并改善触控体验，全面升级资源库磁力搜索（修复真实翻页、接入可见网页人机验证引导与多关键词并发批量搜索、新增黑马磁力及统一排序/时间/大小筛选）。

### 竖屏播放页 UI 放大优化

- **参考光鸭 App 体量整体放大**：仅调整竖屏布局（横屏保持不变）——顶栏图标 `22–24dp → 27–29dp`（热区 `52dp`）、标题 `17sp → 20.5sp` 粗体、状态行 `11.5sp → 13sp`；右下操作列图标 `22–23dp → 28–29dp`（热区 `52dp`、间距 `12dp`）；时间戳 `13.5sp → 15.5sp`、进度条轨道 `4dp → 5.5dp`、滑块半径 `7.5dp → 9.5dp`（拖动 `12.5dp`）、触控高 `46dp`；底部播放/暂停 `32dp`、下一集/选集 `28dp`、文字按钮 `17.5sp` 半粗（行高 `54dp`），并上调提示气泡与浮层避让偏移。

### 资源库磁力搜索增强

- **6 站实测体检与真实翻页修复**：动漫花园（`share.dmhy.org`）与 Nyaa（`nyaa.si`）改为 HTML 优先解析并保留真实翻页与做种/下载数据（RSS 仅作兜底）；磁力猫（`clmclm.com`）切换现行 `/search-{q}-0-0-{page}.html` 路由并剥离分类角标；萌番组（`bangumi.moe`）保持 API v2 真翻页。
- **人机验证引导与会话复用**：扩展 Cloudflare / `429` / hCaptcha / reCAPTCHA / BtSow `200` JS 跳转壳页识别，不做绕过；新增可见内置 `WebView` 验证页（`ResourceVerifyWebViewOverlay`），由用户亲自完成验证后自动保存对应域名 `Cookie + User-Agent` 供后续重试复用，并在站源设置支持查看与清除。
- **全部站点并发与多关键词批量搜索**：下拉菜单新增「全部站点」，工具栏新增「批量」多关键词输入（支持换行/中英文逗号/分号拆分去重，上限 20 个）、各站独立勾选、并发检索（上限 3）、按 infohash 去重合并及「复制全部」；各站状态标签支持点击「需验证 ›」直达验证并单站重试，搜索/翻页自动收起软键盘。
- **新增黑马磁力与统一排序/筛选栏**：接入第 7 个内置站点「黑马磁力」（`https://heimacili.org`，当前带 Cloudflare 验证已接入验证引导）及 `parseHeimaciliHtml`；新增客户端统一排序（默认排序 / 文件大小 / 文件数量 / 收录时间 / 做种数量）、时间筛选（不限 / 近 1 天 / 近 7 天 / 近 30 天 / 近 1 年）与大小筛选（不限 / `< 500 MB` / `< 1 GB` / `≥ 500 MB` ~ `≥ 20 GB`），覆盖单站、跨站并发与批量去重结果，`复制全部` 仅复制当前筛选后结果。
- **验证**：补齐 `ResourceSearchServiceTest`（10 项全通过），131 套件 / 857 项 Android 单测全通过（0 失败 / 0 错误 / 0 跳过）；同签名 Release 包在 Android 36 模拟器完成竖屏播放页与磁力搜索实机截图核验。

## v1.2.37 (2026-12-27)

将 PikPak 官方云端字幕（`/oracle/subtitle`）适配扩展至 **光鸭云盘**（本机已登录 PikPak 时可用），123 / 115 / 百度保持不启用，并同步更新隐私说明。

### 光鸭复用 PikPak 官方云端字幕

- **跨盘 GCID 校验与查询**：在 `PikPakFileBackend` 新增 `normalizeGcid`（严格校验并规范化 40 位十六进制 GCID）、`canQueryCloudSubtitles`（仅对 PikPak 及已登录 PikPak 的光鸭开放，123 / 115 / 百度一律关闭）及 `cloudSubtitlesByGcid`（专供光鸭等跨盘按 GCID 直查 `/oracle/subtitle`，绝不拿光鸭 `file.id` 回查 PikPak `getFile()`）。
- **播放器实时联动与兜底**：`PlayerScreen` 实时观察 `AppGraph.pikpakAuth.state`；光鸭视频优先使用 `file.etag` 中的 40 位 GCID，缺失或为 MD5 时在搜索时懒加载 `guangyaFiles.info(file.id)` 读取详情 GCID。光鸭或 PikPak 异常均收敛为非阻塞警告条，不影响迅雷 / SubHD / 伪射手结果及光鸭播放；空关键词同样可直接拉取云端字幕。
- **验证与文档**：补充 `PikPakBackendTest` 单测（131 套件 / 851 项 Android 单测全通过，0 失败 / 0 错误 / 0 跳过）；`PlayerRuntime` 方法参数峰值维持 52（全包峰值 79），无 ART `VerifyError` 回退；同步更新 `privacy_policy_zh.txt` 与 `PRIVACY.md` 说明。

## v1.2.36 (2026-12-27)

修复点击视频进入播放页时触发 **ART `VerifyError` 启动闪退** 的根因（已在 Android 36 模拟器登录 PikPak 实测播放通过），并同步更新设置内「隐私说明」与「第三方许可」。

### 播放器闪退修复

- **根因**：`PlayerScreenKt.PlayerRuntime` 的 `BoxWithConstraints` 闭包捕获了 **122 个参数**（`$$ExternalSyntheticLambda116.<init>` 119 个参数），触发 Android ART 字节码校验器拒绝加载（`java.lang.VerifyError: Verifier rejected class com.cloud123.app.ui.player.PlayerScreenKt`），导致点击视频即闪退（不仅影响 PikPak）。
- **修复**：引入 `@Stable` 的 `PlayerSessionState`（42 项会话级状态）与 `PlayerFileState`（34 项文件级状态），将 76 个局部 `remember` 状态分组收拢，保留原有 `remember` 与 `remember(fileIdentity)` 生命周期语义；`PlayerRuntime` 闭包参数峰值由 **122 降至 52**（全包峰值降至 79）。
- **验证**：131 套件 / 850 项 Android 单测全通过（0 失败 / 0 错误 / 0 跳过）；同签名 Release 包覆盖安装至 Android 36 模拟器实测 PikPak 视频正常起播（5.70MB/s），无 `VerifyError`、`crash.txt` 与 `pikpak_play_error.txt`。

### 文档与合规披露更新

- 同步更新 `隐私说明`（`privacy_policy_zh.txt` / `PRIVACY.md`）与 `第三方许可`（`third_party_notices_zh.txt` / `THIRD_PARTY_NOTICES.md`）至云合当前状态：补齐五大网盘、加密与非加密本机存储边界、60KB Range CID 跨网盘秒传、SubHD / 迅雷 / 伪射手 / PikPak 云端字幕、BYOK AI 翻译、TMDB / Bangumi / IntroDB / TheIntroDB、Emby / 资源库 / 镜像检查更新、`crash.txt` 与 `pikpak_play_error.txt` 诊断日志说明，以及 `pikpak-kotlin`、`ktor`、`commons-compress`、`xz`、`junrar`、`nextlib-media3ext`/FFmpeg 等组件许可信息。

## v1.2.35 (2026-12-27)

全面修复 **PikPak、百度网盘与跨网盘共享层** 的 P0/P1 稳定性与安全缺陷，并加固 PikPak 多连接并发播放异常隔离与直链自动回退（131 套件 / 850 项 Android 单测全通过）。

### PikPak 稳定性与播放加固

- **消除主线程 `close()` ANR / 死锁**：重构 `PikPakSdkPlaybackSession` 初始化流程，改为在 `ioScope` 异步建立连接并由轻量状态锁保护，`close()` 立即取消任务并返回，不再阻塞在网络请求上。
- **多连接播放异常隔离与直链回退**：为后台协程补齐 `SupervisorJob` + `CoroutineExceptionHandler`，异常时自动透明回退直链播放并记录 `pikpak_play_error.txt` 诊断日志（含 `fcd8748`）。
- **认证与缓存隔离修复**：统一 `clientLock` 并回收 `sessionCollectorJob`，杜绝旧客户端回调误清/复活会话；串行化 `refreshSessionNow()`，避免轮换后回滚覆盖新 token 或复活已注销会话；`importTokenCredentials()` 持久化最新会话并在切号且无标签时清空旧账号标签；文件列表与分页缓存按会话及代数隔离，修复目录选择器 `firstId`/`lastId` 重复分页误判；跨网盘 CID 采样排除转码流，分享转存按 `parentAncestors` 分组提交，修复分享链接提取码边界与 `shareId` 误匹配。
- **跨网盘切号规范化**：`PikPakToGuangyaSheet`「去登录光鸭」改为走 `AppGraph.switchProvider`，退出会话时统一清理百度与 PikPak 会话缓存。

### 百度网盘安全性与正确性修复

- **域名与会话防误伤**：`isBaiduUrl` 改为解析真实 host 精确/子域匹配，重定向校验 `https` 与 `*.baidu.com`；仅 `errno=-6` 判定会话失效（`110`/`111` 保留为业务错误），`onSessionExpired` 仅在非覆盖凭据且匹配请求 Cookie 时触发，认证态变更统一落锁持久化。
- **目录统计、下载缓存与操作结果校验**：`folderStats` 改为 BFS 递归统计并在触及上限时抛错防缓存半截大小；`downloadCache` 按账号摘要隔离、清理过期项且不缓存单独兜底链接；`formatIdListJson` 改用 `buildJsonArray` 防注入；`fileManager`/回收站/分享转存逐项检查 `info[].errno`，异步 `task_id` 记录待核对状态并原子合并分享上下文；取消与登录过期异常不再被静默吞掉。

### 跨网盘共享功能边界与播放兼容

- **能力边界守卫**：秒传生成/导入仅限 `CLOUD123`/`GUANGYA`，上传仅限支持网盘，动态照片配对仅限 `CLOUD123`，云解压入口仅限 `CLOUD123`/`PIKPAK`；传输页按网盘动态显示上传/离线页签与菜单，并补回 `+` 菜单选择照片/文件入口。
- **搜索分享链接、HLS 与缓存隔离**：修复搜索页五网盘分享链接拼装与批量操作守卫；分享页切网盘时重置目录选择与待核对状态；补齐 `media3-exoplayer-hls` 支持百度 `/api/streaming` M3U8 回退播放并动态携带请求头；播放缓存键与在线字幕 CID 探测按账号命名空间及百度请求头隔离。

## v1.2.34 (2026-12-27)

在线字幕系统新增 **SubHD**（含三域名网络测速与验证后自动保存），并补齐 **RAR / 7Z** 字幕压缩包本地解压支持。

### SubHD 在线字幕接入与网络诊断

- **多域名搜索与切换**：接入 `subhd.me` / `subhdtw.com` / `subhd.one` 三域名公开搜索页 HTML 解析（兼容简/繁体站卡片、格式与语言标签、下载量及发布人信息），作为独立 `SubHD` 来源融入播放器「在线搜索字幕」浮窗并支持筛选。
- **一键「测试 SubHD 网络」**：并发探测三个域名连通性、延迟与限流/验证状态（`HTTP 429` / `403` / `503` / 挑战页 / 超时），明确区分「全部可用 / 部分可用 / 全部连不上」，并给出换域名（可一键切换）与「将 SubHD 纳入直连」建议。
- **验证后自动保存（尊重人机验证）**：点击 SubHD 结果打开内置可见 `WebView` 页面，由用户亲自完成页面验证/登录或点击下载后自动接管字幕文件并挂载；当前域名验证会话自动保存至本机独立存储（不随常规备份导出）。

### RAR / 7Z 字幕压缩包本地解压

- **纯 Java 全格式解压**：引入 `commons-compress:1.28.0` + `xz:1.13`（7Z）与 `junrar:8.1.2`（RAR4/5/7），与现有 ZIP 共享同一条安全解包与编码转 UTF-8 管道（最多扫描 60 条、单字幕 ≤ 4MB、总解压 ≤ 16MB）；单字幕直接挂载，多字幕弹出列表供选择，加密压缩包给出明确提示。

## v1.2.33 (2026-12-26)

为 **PikPak** 接入官方云端字幕查询并新增「PikPak 秒传到光鸭云盘」，同时修复在线字幕中文排序漏判繁体的问题（832 项 Android 单测全通过）。

### PikPak 官方云端字幕查询

- **播放器免配置接入**：基于 `pikpak-kotlin` 封装的官方 `GET https://api-drive.mypikpak.com/oracle/subtitle` 接口，按视频 GCID（缺失时回查 `getFile(fileId).hash`）查询云端字幕，并作为独立 `PikPak` 来源融入「在线搜索字幕」浮窗，与迅雷/伪射手并行检索（关键词留空同样可拉取，单源失败不遮蔽其他源）；仅在 PikPak 模式下展示 `PikPak` 筛选标签与青绿徽标，不增加额外设置项。
- **格式过滤、编码校验与排序修复**：过滤非 HTTP(S) 链接与位图格式（如 `sup`），按 URL 去重、归一化语言标签并标明来源（`用户上传` / `视频提取` / `语音识别`），全部标为 `精确匹配`；下载复用直链有界读取 + UTF-8/UTF-16/GB18030 自动转 UTF-8 校验与本地缓存。顺手修复了在线字幕排序未把 `繁体` / `繁中` 排在英文之前的遗漏。

### PikPak 秒传到光鸭云盘

- **跨盘秒传与仅导出 JSON**：参照「光鸭秒传到 123」新增 `PikPakToGuangyaTransfer` 与 `PikPakToGuangyaSheet`，支持递归展开目录（去重、防循环、32 层/1000 项上限）、复用 PikPak 自带 40 位 GCID、默认通过 HTTP Range **仅采样头/中/尾各 20KB**（共 60KB）补算光鸭 CID（支持多直链回退，采样失败或无 Range 时自动退回纯 GCID，0 字节文件取空 SHA-1），写入阶段直接复用光鸭 `GCID(+CID)` 双通道、自动建目录、跳过重名或 `code=166` 改名保留两者与失败退配额机制；同时支持不登录光鸭直接「仅导出秒传 JSON」。
- **入口全覆盖**：在 PikPak 模式下的文件菜单、详情页、批量栏、搜索页、秒传弹窗及查重详情页均新增「秒传到光鸭」入口；其他网盘界面保持不变。

## v1.2.32 (2026-12-26)

正式接入 **PikPak** 作为第 5 个网盘（复用 MIT 协议 `io.github.nihildigit:pikpak-kotlin:3.2.0`），补齐核心全功能、多连接并发播放加速、磁力免离线秒转选文件、云端压缩包免解压浏览、分享有效期选择、分享子目录递归搜索与离线任务重试（826 项 Android 单测全通过）。

### PikPak 第五网盘接入

- **多通道登录与会话隔离**：新增 PikPak 专属矢量品牌图标与独立本地会话空间；支持邮箱/手机号密码登录（密码用后即弃不落盘）、RFC 8628 浏览器 / Google 设备授权扫码登录（超时重试框补齐浅灰圆角边框）、Token / `token.json` 快速导入及手动刷新续期，SDK 内置 `access_token` 自动续期与验证码重试。
- **核心全功能覆盖**：支持目录浏览、本地关键字/类型筛选与排序、新建/复制/移动/重命名/回收站全套操作、配额与会员状态读取、我的分享与 `mypikpak.com`/`.net`/`pikpak.io` 分享链接自动识别转存、磁力/直链离线下载（已加入资源库 2×2 目标盘），以及 GCID 秒传 + 阿里云 OSS 分片直传上传。
- **分享与离线增强**：PikPak 新建分享新增有效期选择（`永久 / 1 天 / 7 天 / 14 天 / 30 天`，永久时复用已有单文件分享，有限天数创建新链接）；分享内搜索升级为带防循环与上限控制（200 目录 / 500 结果）的 BFS 子目录递归搜索并追踪 `ancestorIds` 支持直接转存；离线任务重试通过 `getTasks` 原始 `params` 与本地提交缓存提取链接重新提交，成功后才清理旧失败记录。

### 播放加速、磁力秒转与云端压缩包

- **多连接并发播放加速**：基于 `PikPakFileHandle` + `PikPakFileCache` + `ReadTicket` 实现零本地端口的 ExoPlayer `DataSource`（内部协议 `pikpak-stream://`，保留容器扩展名提示），支持多连接并发 Range 拉取 256 KiB 分块、8~48 MB 自适应预读缓存、拥堵 CDN 规避、过期直链续签与 Seek 分块复用，实时网速指示器正常统计多连接吞吐；外挂字幕、非 PikPak 网盘与 DLNA 投屏维持原链路。
- **磁力免离线秒转（`instantCreate`）**：资源库「保存磁力到云盘」选 PikPak 时新增「解析秒转（免离线选文件）」，调用 `resolveMagnet` 毫秒级查询索引并展示可勾选文件树，自动过滤非法路径并按相对目录建层，未收录或不可秒转项支持一键「改走离线」。
- **云端压缩包免解压浏览**：复用现有「云解压」入口与 `ArchiveScreen` 界面接入 `listArchive` / `decompressArchive` / `getDecompressProgress`，支持从未解压过的 zip / 7z / rar 与加密包逐层懒加载浏览、密码重试及选择性/全部解压至指定目录。

## v1.2.31 (2026-12-26)

正式启用全新产品名称「云合」与多层交叠云桌面图标，完整接入百度网盘 Cookie 协议核心全功能，支持四网盘切换时同步切换专属品牌图标，并修复分享页带点号文件夹名误显示文件图标问题（817 项 Android 单测全通过）。

### 品牌升级与四网盘视觉统一

- **产品正式更名为「云合」**：桌面名称、系统分享上传与磁力菜单及「关于」页统一焕新为「云合 · 多网盘聚合客户端」；保持原有包名 `com.cloud123.app` 与签名不变，老版本可直接覆盖安装保留全部数据与登录态。
- **全新桌面图标与四网盘专属品牌图标**：启用蓝青渐变底 + 纯白多层交叠云自适应桌面图标（含 Android 13+ 主题单色层与全分辨率传统位图）及匹配的状态栏通知图标；新增光鸭、115、百度三套高清矢量品牌图标，在登录页（带 `Crossfade` 过渡）、顶栏网盘切换胶囊、下拉菜单与登录凭证管理页随网盘实时切换。

### 百度网盘接入（Cookie 协议）

- **扫码与 Cookie 双通道登录**：支持百度 App 扫码登录（`getqrcode` → 长轮询 → `qrbdusslogin` 自动补换 `STOKEN`）与手动粘贴 Cookie / 裸 `BDUSS` 导入，自动缓存 `bdstoken`；同步接入「登录凭证管理」多账号保存与切换，与 123 / 光鸭 / 115 凭据完全隔离。
- **核心全功能覆盖**：支持全盘目录浏览、排序、分类筛选、递归搜索、新建/重命名/移动/复制/删除与回收站管理；下载优先走 PCS `locatedownload` 多节点直链并回退 `filemetas` / `d.pcs.baidu.com`，视频播放额外挂载 `api/streaming` M3U8 回退流并统一注入百度 Cookie/UA 请求头。
- **分享管理与转存（明确不含离线）**：支持我的分享列表、创建与取消分享，自动识别 `pan.baidu.com/s/...`、`yun.baidu.com/s/...` 与 `wap/init?surl=...` 链接及提取码并支持选目录转存；按产品策略在百度模式下隐藏离线下载入口且磁力保存弹窗不展示百度网盘。

### 分享页图标修复

- **修复带点号目录名误判为文件图标**：为 `ShareRecord` 新增 `isFolder` 字段，优先采用后端真实目录标识（123 批量 `/file/info`、光鸭 `resType/isDir`、115 `file_num/is_dir`、百度 `typicalCategory`），并在首帧结合已知扩展名表与影视压制目录特征（如 `.2Audio` / `.H265` / `.DV`）消歧，避免带点号文件夹显示通用文件图标。

## v1.2.30 (2026-12-25)

新增光影阁多目录同时转存（支持在右上角设置 1~5 个默认保存文件夹），将光影阁与观影的账号/测速设置统一收敛到右上角「站源设置」并统一资源库紧凑单行顶栏，同时修复 115 登录凭证页误显示 123 文案及有效期异常（807 项 Android 单测全通过）。

### 光影阁多目录同时转存与站源设置收敛

- **多目录同时转存与默认数量配置（1~5 个）**：光影阁详情页支持「单目录 / 多目录」快速切换，按序防锁冲突向多个 123 云盘目录同时转存，部分目录失败支持保留成功项并一键断点补存；右上角「站源设置」可直接配置默认同时转存文件夹数量（1~5 个）及对应目录，并实时同步至详情页。
- **光影阁与观影账号/测速收敛至右上角**：将光影阁「账号与站点」（登录/更新口令/站点地址/退出）与观影「节点测速与镜像」「账号密码」统一收纳进「站源设置」，精简观影与光影阁主栏按钮。
- **资源库与站源设置统一紧凑顶栏**：资源库四个板块（蜜柑计划、观影、光影阁、磁力搜索）及「站源设置」统一采用单行紧凑标题栏，消除切换板块时的顶栏跳动、顶部空白过大与设置图标偏位问题。

### 115 登录凭证页修复

- **修复 115 凭证页误显示 123 文案与超大有效期**：115 网盘分支独立展示「Cookie 凭证」与「导入 / 更新 Cookie」，过滤哨兵过期时间戳（解决原显示「约剩 53375974771 天」问题），登录后明确提示「以服务端会话为准（无固定过期时间）」；同步补齐 `pan115Auth` 状态订阅、115 Cookie/JSON 自动识别导入与切换账号缓存清理。

## v1.2.29 (2026-12-25)

优化 115「老乡」本地群发防风控机制：改为默认 5~7 秒随机抖动发送、支持按组自选间隔、一次性预解析文件 `pickCode`，并新增风控自动中止与实时倒计时进度条（804 项 Android 单测全通过）。

### 115「老乡」本地群发防风控优化

- **默认 5 秒起随机抖动 + 多档位自选间隔**：将群发成员间隔由原先 `250ms` 提升为默认 `5~7秒` 随机抖动，支持在群发组编辑页或顶部防风控条随时切换 `2秒 / 3秒 / 5秒·推荐 / 10秒`（自动叠加正向随机抖动），多文件超 10 项分批发送同步提升至 `1.2~2.0秒` 随机延时。
- **一次性预解析 `pickCode`**：群发多个文件或文件夹前仅解析一次 `pickCode` 并写回群发记录，发给后续成员及失败重试时直接复用，避免重复查文件详情放大风控风险。
- **实时倒计时与风控自动熔断**：发送过程中顶部实时展示下一位倒计时与进度条，支持随时中止并保留已成功成员；一旦命中 115 频繁/风控/403/429/失效等限制，自动中止剩余成员并标记原因，冷却后可一键「重试失败项」补发未送达成员。

## v1.2.28 (2026-12-25)

新增光鸭云盘官方「TOKEN管理」与「多号秒传」（支持一键获取当前 VIP 开发者凭证、双通道防串号校验、20 项分批自动预审与可选预审临时改名恢复），修复 115「老乡」发送文件夹参数错误，并支持 115/123/光鸭文件与文件夹 ID 一键点击复制（802 项 Android 单测全通过）。

### 光鸭云盘 TOKEN管理 与多号秒传

- **新增官方「TOKEN管理」页**：对接光鸭 `/developer/v1/upload_token/{list,create,delete}` 与 `/developer/v1/developer/creds/{list,create}`，支持查看写入授权 TOKEN 及授权目录、一键复制、新建（含官方安全提醒确认）、右上角管理删除以及 VIP 账号「成为开发者」查看/生成 API 凭证；原多网盘登录凭据页更名为「登录凭证管理」，彻底消除概念混淆。
- **新增「多号秒传」配置与后台任务引擎**：对接光鸭开放网关 `dapi.guangyapan.com`（严格实现 `SHA-512(MD5_raw_bytes(...))` 签名与 180xx 全量中文错误码），支持一键获取当前 VIP 账号 `client_id` / `client_secret`（也保留手动填写覆盖）与 C 端 + 开发者双通道防串号所有权校验，管理多个小号接收 TOKEN 并按光鸭账号分区隔离持久化。
- **直传、20 项分批预审与可选临时改名恢复**：文件页菜单、详情页与批量更多均新增「秒传到小号」入口（单次最多 20 项）；遇 `18014` 自动跳过，遇 `18011` 自动递归展开目录按每批 20 项提交预审并轮询通过后再秒传，支持重启断点续跑；高级选项默认关闭、按需开启「预审期间临时改名并自动恢复」，改名前先落盘原名并在任务结束、失败、取消或重开时自动还原。

### 115「老乡」与文件详情增强

- **修复 115「老乡」发送文件夹报错 `参数错误: file.0.sha1`**：对齐 115 网页端聊天发送载荷规范，文件夹条目省略 `sha1` 字段、传入 `t = "folder"`、`pid = file.id` 与 `video = -1`，修复群发与单聊发文件夹失败的问题。
- **三网盘文件与文件夹 ID 一键复制**：文件详情页统一展示 115（`cid`/`fid`）、123（`fileId`）与光鸭（`fileId`）目录/文件 ID，点击即可自动复制至剪贴板并弹出反馈提示。

## v1.2.27 (2026-12-25)

新增单服务器 Emby 媒体库查重与在库版本规格对比，支持「仅索引指定媒体库」筛选以加速同步与精简缓存，并完成 Emby `4.10.x` 实库兼容性适配（793 项 Android 单测全通过）。

### Emby 媒体库查重与版本规格对比

- **单服务器加密接入与双入口配置**：新增「Emby 媒体库」设置页（支持 `API 密钥` 与 `账号密码` 两种认证方式，凭据经 AndroidKeyStore AES-GCM-256 加密保存，不落盘明文密码），并在「设置 → 通用设置 → Emby 媒体库」及「资源库 → 站源设置 → Emby 片库查重」提供入口。
- **海报墙「在库」角标与详情页版本对比**：同步本地轻量索引后，光影阁与观影海报墙左下角即时显示「在库」角标（未配置 Emby 时完全隐藏、零打扰）；详情页在光影阁、观影、蜜柑计划统一实时查重（优先 TMDB/IMDb 精确匹配，回退标题+年份），展示多版本电影规格（分辨率/片源、杜比视界与 HDR/HDR10 双识别、视频编码、音轨声道、制作组、体积/码率）及剧集已收季数/集数，转存前一眼判断是否已有或需要洗版。
- **仅索引指定媒体库筛选**：新增「索引范围」选择器（读取 `/Users/{id}/Views` 并回退 `/Library/VirtualFolders`，自动过滤非影视库），支持勾选部分媒体库并按库 `ParentId` 分页去重同步以加快大库索引与减小缓存；切换服务器自动清空旧库选择，详情页仍实时查全库防止漏判。

### 实库兼容性与稳定性修复

- **突破 50,000 条索引上限并提速同步**：分页大小提升至 `5000`、索引上限提升至 `200,000`（5 万+ 规模实库同步耗时显著缩短），缓存落盘改为临时文件原子替换。
- **适配 Emby `4.10.x` 媒体流字段与制作组识别**：补读 `ExtendedVideoType` / `ExtendedVideoSubType` 并兼容 `VideoRange="HDR 10"` 空格格式；对 `TrueHD`/`EAC3`/`DDP`/`DTS` 回退检测文件名中的 `Atmos` / `DTS:X`，规范化 `stereo`/`mono`/`8 channels ` 声道布局并补齐 `LPCM`/`MP2`/`MP3`；制作组提取剔除 `{...}` 与 `.strm` 后缀，超过 200 集的长篇剧集改拉 `/Shows/{id}/Seasons` 获取精确季集统计。

## v1.2.26 (2026-12-25)

重构应用内更新弹窗进度展示与断点换源续传稳定性，接入光影阁 123 云盘双通道秒级转存确认，并全面打磨光影阁详情页头图评分条、DV+HDR 双识别图标徽章与字幕逐条排版（784 项 Android 单测全通过）。

### 应用内更新体验与稳定性修复

- **固定更新下载进度条与错误提示**：重构更新弹窗布局，仅保留「更新内容」独立可滚动（超长内容自动叠加底边柔和渐隐）；下载进度条（含高亮百分比、实时速率、已下载/总大小与剩余时间、断点暂停态）与错误提示固定在操作按钮正上方，无需下滑即可直观看见。
- **修复「换源续传」完成后又重头下载**：在仓库层引入 `.part` 互斥锁并改用 `RandomAccessFile` 精确截断定位直写（同时校验 `Content-Range` 总长），界面层换源前严格 `cancel + join` 等待旧下载关闭流并基于当前实际镜像递增跳源，根治并发写入导致的接缝字节重复与 SHA-256 校验重下问题。

### 光影阁（LUMEN）转存确认与界面美化

- **任务轮询 + 目标目录双通道秒级确认**：提速 123 分享转存轮询并容忍并发瞬时限流抖动；发起转存时并行拍摄目标目录快照，同步核验新增文件落地（兼容重名去重后缀、文件夹二次抽检非空），并对转入 `Pending` 的任务保持后台持续自动跟进，彻底消除「网盘已转存好但界面延迟或一直卡在转存中」的问题。
- **头图横向三平台评分条与图标化规格微标签**：片名与英文原名同行混排，新增等宽横向豆瓣/IMDb/TMDB 评分条（配星标）；独立支持双层片源同时识别 `杜比视界` 与 `HDR`/`HDR10`/`HDR10+`/`HLG`，并按清晰度、杜比视界、HDR、全景声/DTS-HD MA、制作组以分色矢量小图标微标签呈现，底行补齐体积/文件数/总码率且避免数值与单位断行。
- **MediaInfo 字幕与多轨音频逐条对齐排版**：将斜杠拼接的长串字幕拆分为左列精简轨道名 + 右列「默认/默认强制 · 格式」对齐展示，自动清理冗长英文语言前缀并保留 `ASS/SRT` 组合格式，超过 8 条字幕默认收起可一键展开；多轨音频同步按分号逐行分行展示。

## v1.2.25 (2026-12-25)

打磨光影阁（LUMEN）详情页核心阅读与转存交互细节（779 项 Android 单测全通过）。

### 光影阁（LUMEN）详情页优化

- **MediaInfo 参数默认展开**：首次进入光影阁影片详情页即默认展开「MediaInfo 参数（代表文件实测）」，免去二次点击，仍保留右上角「收起 / 展开」切换。
- **转存后次要操作胶囊按钮组**：将点击转存后的「复制链接 / 手动转存 / 浏览器」裸文本重构为与上方主按钮左右齐平的三等宽柔和胶囊轻按钮并配齐线框图标（含新增 `openExternal` 外链图标）；后台转存失败时自动柔和高亮「手动转存」兜底，同步精简转存中提示文案消除末尾单字折行。
- **顶部规格栏新增制作组识别**：从代表文件名末尾横杠后（缺省时回退 MediaInfo `Complete name`）自动识别制作组并在清晰度/介质旁加粗展示（如 `2160p BluRay Remux · CHD · 60.90 GiB · 1文件`），兼容 `-CHD`、`-UBWEB`、`-7³ACG@OurBits`、`-M-Team`、`-D-Z0N3` 等真实命名并过滤 `WEB-DL`、`Blu-Ray`、`DTS-HD`、`10-bit`、`S01E01-E02` 等技术后缀。

## v1.2.24 (2026-12-24)

新增「光影阁（LUMEN）」私人影库与 123 云盘后台自动转存，增强 115「老乡」文件夹/多选分批发送与本地群发组，并选择性合入原仓库 `v1.1.35`–`v1.1.37` 的回收站、设置/账号表单与臻影新版界面（778 项 Android 单测全通过）。

### 光影阁（LUMEN）适配与后台自动转存

- **资源库新增「光影阁」板块**：支持访问口令 AES-GCM-256 本机加密存储、自动续登、按 `/api/version` 做本机片库缓存（离线自动回退）、三列海报墙、即时本地搜索（片名/拼音/演员/导演/类型/年份）、分类筛选与排序切换；海报优先走 `img.wg4k.com` 并自动回退 TMDB。
- **一屏免下滑详情页**：改为紧凑头图（左 `104×156dp` 封面 + 右片名/原名/年份地区/评分/规格），紧跟默认保存目录切换与「一键转存到 123 云盘」主按钮；简介默认 4 行可点展开、`MediaInfo 参数` 默认折叠，无需下滑即可完成查看与转存。
- **后台自动转存与状态角标**：新增应用级 `LumenTransferManager`，固定直连 123 云盘后端（即使当前停留在 115/光鸭账号下，只要 123 已登录也可直接后台转存）；点击后可立即返回继续浏览，海报右上角实时显示转存进度/`已存`/`待处理`角标，完成后自动弹出提示；支持跨网盘选择并记忆默认 123 目标目录，并保留「复制链接 / 手动转存页 / 浏览器」兜底入口。

### 115「老乡」增强

- **支持发送文件夹与多项目分批**：文件选择支持勾选文件夹及多选条目并按批发送，补齐 `pickCode` 解析。
- **新增本地群发组与失败重试**：支持通过右上角 `+` 创建/编辑本地群发组，一次发送给多个联系人/会话并支持对失败项单独重试。

### 合入上游界面改进（`ssabv/cloud123-android` `v1.1.35`–`v1.1.37`）

- **回收站**：去掉双层嵌套卡片改用 `FileListRow`（补齐 `endAction` 并保留本地紧凑行距 `Space.xs`）+ 细分割线，空态图标改为 `MiuixSymbols.delete`，完整保留光鸭云盘屏蔽「彻底删除」的判断。
- **设置 / 账号安全 / 密码 / 换绑手机**：替换「关于」组 5 个线性图标（保留全部三网盘及播放器/AI 字幕自定义设置），更换头像与实名认证图标，统一 48dp/44dp 输入与按钮尺寸及蓝色换绑提示条。
- **臻影新版**：合入 `ZyScreen` / `ZySettingsPage` / `CloudFolderPickerSheet` 与 `CloudSearch` 新交互（保留 `overlay = zyReturn`、`UNKNOWN_SAVE_TASK` 防重保护及原有 `SharedLinkScreen` 多网盘逻辑）；补齐 `Tokens.kt` 字号常量与 `MiuixSymbols` 线性图标（`minus`/`profileOutline`/`community`/`moon`/线框 `phone`）。

## v1.2.23 (2026-12-24)

精简 115 扫码登录卡片，修复 115「老乡」文件选择弹窗搜索/滑动与聊天记录搜索接口，并按需合入原仓库 `v1.1.35`–`v1.1.37` 功能修复与真实 UI 缺陷修复（772 项 Android 单测全通过）。

### 115「老乡」修复与优化

- **发送文件弹窗新增搜索并保留跨目录勾选**：复用紧凑胶囊搜索栏（支持停顿自动搜索、回车即搜与一键清除），「转存到…」文件夹选择器同步支持搜索；已选项改为 `Map<String, PanFile>` 保存，切换目录/搜索不丢失已勾选文件，并移除 `take(60)` 截断、补齐「加载更多」。
- **修复文件选择弹窗无法上下滑动**：关闭外层 `AppSheet(scrollable = true)`，将不可滚动的 `Column(heightIn(max = 360.dp))` 替换为独立 `LazyColumn` 承接上下滑动。
- **修复聊天记录搜索并优化顶栏交互**：对照 `115.com/chat` 公开前端修正 `message_history/search` 参数（`keyword` → `key`，补充 `order=0` 与 `cursor` 游标分页，解析 `next_cursor` / `has_more` / `left`）；点击右上角放大镜时原地切换极简内联搜索栏（自动聚焦、防抖搜、内联错误可重试、返回优先退出搜索）；同步修复 3 处「重试」按钮缺失主色背景导致文字看不清的问题。

### 115 扫码登录精简

- 移除扫码卡片上的「网页端 / 支付宝 / 安卓TV」快捷按钮行，全部 20 个官方可用端统一收进单行「全部 20 端 ›」弹窗。

### 合入原仓库功能与缺陷修复（`ssabv/cloud123-android` `v1.1.35`–`v1.1.37`）

- **PDF 预览**：将硬编码 `padding(top = 32.dp)` 改为动态 `statusBarsPadding()`，并补齐失败「重试」与顶栏「下载」按钮。
- **全面屏底部安全区与软键盘遮挡**：为登录设备、个人信息、换绑手机号、设置密码页补齐 `navigationBarsPadding()`；在 `PageScaffold` 视口统一增加 `.imePadding()`。
- **多行输入与长文件名修复**：新增 `TextAreaField` 修复笔记与识别词页面多行文本框文字悬浮居中问题；为社区投稿、秒传与分享弹窗补齐长文件名单行省略。
- **臻影防重复转存保护**：解锁后转存异常或 `clearSavePending` 失败时标记为「结果不明」，避免重复提交误扣积分（保留原有界面不变）。

## v1.2.22 (2026-12-24)

修复 115 与光鸭二维码无法识别 / 扫码不跳转登录页的问题，统一使用 `yun.115.com` 官方扫码域名，并补齐 115 官方现行全部 **20 个** 可用扫码登录端（771 项 Android 单测全通过）。

### 扫码识别修复

- **修复 ISO/IEC 18004 格式信息位序与暗模块覆盖**：修正 `QrCodeEncoder` 此前按 LSB→MSB 反序写入 15 位格式位并覆盖左下角固定暗模块 `(size - 8, 8)` 的问题（同时影响 115 与光鸭扫码），并修复 Version 7+ 边缘对齐图形被时序线误跳过的问题。
- **补齐 4 模块白色静区与像素对齐渲染**：`QrMatrixCanvas` 内置 4 模块白边并用整数像素边界绘制模块，消除白缝，提升深/浅色模式与真机摄像头识别率；二维码容器放大至 `212dp`（紧凑屏 `180dp`）。
- **统一官方扫码域名**：将 115 扫码地址归一化并回退为 `https://yun.115.com/scan/dg-<uid>`（HTTP 200 直达，与官方二维码 PNG 一致，避免 `115.com/scan/` 302 跳转至 `m.115.com`）。

### 115 全登录端支持

- **完整接入 20 个官方可用端**（口径同 `p115client` `AVAILABLE_APPS`，按 5 组展示）：
  - 网页与小程序：`web`、`alipaymini`、`wechatmini`
  - 电视大屏：`tv`、`apple_tv`
  - 115 管理（独立通道）：`qandroid`、`qios`、`qipad`、`qharmony`
  - 手机与平板：`android`、`115android`、`ios`、`115ios`、`ipad`、`115ipad`、`harmony`
  - 桌面客户端：`os_windows`、`os_mac`、`os_linux`、`os_harmony`
- **登录端请求与回退修复**：`startQrLogin(app)` 改为按所选端动态请求 `/api/1.0/{app}/1.0/token`，对不返回 `qrcode` 字段的端（`tv`/`apple_tv`/`ipad`/`115ipad`/`qipad`/`os_*`）自动由 `uid` 拼接。
- **多端选择交互**：卡片顶部保留「网页端 / 支付宝 / 安卓TV」3 个高频快捷按钮，下方展示当前登录端并支持弹出分组底栏选择全部 20 个端，选中即刻刷新二维码。

## v1.2.21 (2026-12-23)

接入第三个网盘 **115 网盘**，并新增 115 网页端「老乡」原生界面与 115 在线流式 ED2K 生成器（769 项 Android 单测全通过）。

### 115 网盘接入

- **登录与多网盘隔离**：支持扫码登录（`web / tv / wechatmini` 端可选，40s 长轮询兼容）与 Cookie 导入（`ct=guide&ac=status` 无踢出校验），独立隔离 DataStore 与缓存命名空间。
- **核心功能打通**：支持文件浏览/搜索/新建/复制/移动/重命名/回收站、纯 JVM `m115` 加密直链解析与在线播放/下载（含 MKV 内封音轨与字幕 Range 探测）、离线下载（支持 `wp_path_id` 指定目录）、我的分享管理与外链转存。
- **实测修复**：修复单页/空目录返回 `nextPage = 0` 触发缓存校验崩溃的问题；新增 `category/get` 带单位大小字符串解析（如 `2.28TB` / `38.40GB`），字段缺失时显示 `—` 而非假 `0B`；修复图片 EXIF 探测未携带 115 请求头及离线失败原因兜底。

### 115「老乡」原生界面

- **入口**：仅 115 账号在「我的」页独立卡片与「分享」页右上角展示入口，不挤占底栏标签。
- **功能**：原生实现 `会话 / 老乡 / 通知` 三段切换、新老乡申请处理与搜索加好友、群聊/私聊消息历史与记录搜索、收发文字与 115 网盘文件、聊天内文件卡片一键「转存到网盘」、长按复制/撤回/删除。

### 115 在线流式 ED2K 生成器

- **零落盘流式计算**：新增纯 Kotlin RFC 1320 MD4 实现与标准 `9,728,000B` 分块（含整块边界追加空块 MD4 规范），仅对 115 文件开放入口（详情「更多」/ 单文件菜单 / 多选更多菜单）。
- **流量确认与联动**：先提示预计读取流量，确认后展示实时进度、速率与取消按钮；完成后支持单条/批量复制及一键发送到 115「老乡」。

## v1.2.20 (2026-12-23)

重构播放器顶栏与底栏布局比例，默认隐藏画面中央按钮，并将播放/暂停、下一集与选集调整至更顺手的底栏位置（757 项 Android 单测全通过）。

### 播放器控制栏优化

- **顶栏上下颠倒与状态合并靠右**：控制栏置顶展示关闭、投屏/比例/旋转、标题与画中画/片头片尾/设置/信息，网速、时间与电量合并移至其下方右侧（网速置于时间左侧避免跳动），回调顶底栏高度至适中比例（顶栏按钮 `38dp`、底栏进度条 `28dp` 与胶囊 `38dp`），移除底栏重复标题。
- **底栏按钮重构**：移除底栏「简介」（仍可通过顶栏 `ⓘ` 查看），左下角改为「播放/暂停 | 下一集」圆角玻璃胶囊（最后一集自动置灰），右下角胶囊新增「选集」入口。
- **画面中央保持纯净**：移除画面中央播放/暂停按钮；中央快退/快进按钮默认关闭，可在「播放设置 → 播放控制」及播放器快捷设置浮窗中随时开关。

## v1.2.19 (2026-12-23)

新增 MKV 轻量 Range 头部解析器，修复文件详情页获取不到内封音轨与内封字幕的问题，并确保仅在点开单个文件详情时按需加载（757 项 Android 单测全通过）。

### 媒体详情与内封轨道解析

- **MKV/WebM 轻量 EBML 头部解析**：新增 `MkvHeaderProbe`，通过 HTTP `Range` 仅拉取文件头 `256KB`（必要时按 `SeekHead` 最多 1–2 次定向 Range 跳转）即可完整提取时长、分辨率、编码、帧率、HDR/杜比视界与全部内封音轨（`TrueHD / Atmos / DTS / DTS-HD MA / AC-3 / E-AC-3 / AAC / FLAC / Opus / PCM` 等）和内封字幕（`PGS / ASS / SSA / SRT / VobSub / WebVTT / DVB` 等），突破系统 `MediaExtractor` 丢弃蓝光 Remux 音轨/字幕的限制。
- **按需解析与网盘降负**：仅在打开具体文件详情页时触发探测，文件列表与目录刷新绝不预拉；新增会话缓存 `peekCached`、优先复用已有 `downloadUrl` 并按域名匹配请求头（修复光鸭 CDN 携带错误 Referer 问题），重复查看零请求，探测失败支持点击重试。
- **轨道语言与卡片优化**：补全更多语言代码映射，统一轨道卡片圆角边框样式，单一语言时自动隐藏冗余筛选胶囊。

## v1.2.18 (2026-12-23)

优化文件页顶部留白、右下角悬空新建按钮、多选常用底边栏、详细信息页一屏横排布局与磁力搜索紧凑搜索栏（754 项 Android 单测全通过）。

### 文件与详情页交互

- **详细信息页一屏横排布局与查重置顶**：将「文件查重」卡片上移至资料卡正下方（无需下滑即可点）；「文件信息」重构为两列横排紧凑网格（「类型 / 大小」「创建时间 / 修改时间」「收藏 / 直链」与媒体信息双列并排，「包含」「位置」「文件ID」单行横排），「标签 / 备注」并排展示并平衡行距与留白，首屏即可完整浏览全部信息。
- **多选底边栏调整**：文件页与搜索页多选底边栏统一改为「分享 / 移动 / 复制 / 重命名 / 更多」四个常用操作，「整理」与「秒传」完整保留在「更多」操作面板中。
- **文件页顶部压缩与右下角悬空加号**：将排序与筛选工具栏整合进顶栏图标区，压缩顶部空白，根目录压为单行顶栏、子目录为「顶栏 + 面包屑」；移除顶栏 `+` 按钮，改为右下角 `54dp` 蓝色圆形悬空悬浮加号按钮（多选时自动隐藏）。

### 资源库（磁力搜索）

- **36dp 紧凑胶囊搜索栏**：移除磁力搜索外层厚重白底卡片，复用 `HgemeCompactSearchInput`，将站源下拉胶囊、输入框与搜索按钮统一为 `36dp` 高度单行胶囊样式，与「观影」板块保持一致。

## v1.2.17 (2026-12-23)

参考 115 升级文件查重与存储清理体验，支持点击条目直达对应目录与点击 `ⓘ` 查看完整文件属性（754 项 Android 单测全通过）。

### 文件查重与存储清理

- **115 风格「重复文件」整页视图**：单文件查重由窄弹窗升级为整页列表，展示当前文件与所有重复副本的缩略图、匹配标签、红字高亮重复文件名及完整蓝色目录路径（`位置:/... >`），点击任意条目直接进入对应目录。
- **点击 `ⓘ` 查看文件属性**：每条重复文件右侧新增 `ⓘ` 按钮，点击直接打开独立「详细信息」属性页，支持查看蓝色可点完整路径「位置」、重命名、移动、复制、分享、下载、移入回收站、秒传与收藏/标签/备注，修改后实时同步查重列表。
- **全盘查重与跨目录直达**：全盘「存储清理」的重复文件与空文件夹同步支持点击直达目录与 `ⓘ` 查看详情；新增完整祖先目录回溯与光鸭深层 `parentId` 兼容，从文件页、搜索页或存储清理跳转任意深层目录均自动恢复完整面包屑。

## v1.2.16 (2026-12-22)

优化播放器锁屏与音量/亮度 HUD 交互，修复观影板块底部留白并统一改名为「观影」（753 项 Android 单测全通过）。

### 播放器

- **锁屏 UI 自动隐藏**：锁定态隐藏顶栏、仅保留左侧解锁按钮并在 `2.5s` 后自动收起为纯净全屏；轻点屏幕可短暂唤醒或收起解锁键。
- **音量 / 亮度顶部居中胶囊**：改为黑半透圆角玻璃胶囊 + 细白描边 + 图标 + 细进度条 + 百分比，固定顶部居中，避免与画面中央按钮重叠。
- **调节时不调出其他 UI**：上下滑动调整亮度/音量时保持控制层隐藏，不弹出顶栏、底栏或系统面板，画面仅显示当前胶囊 HUD。

### 资源库（观影）

- **浮空底边栏滚动**：将 `bottomClearance` 从外层 `Column` 移入 `LazyColumn` 的 `contentPadding`，海报墙与列表滚动延伸至浮空底边栏下方，消除底部大片空白；详情页同步适配。
- **板块更名**：将资源库中所有用户可见的「挂了 / hgeme」文案统一改名为「观影」，内部标识与缓存键保持不变，覆盖安装无损保留登录态与配置。

## v1.2.15 (2026-12-22)

优化应用内更新下载速度与稳定性（753 项 Android 单测全通过）。

### 应用内更新

- **512 KiB 真实吞吐测速**：将更新源探测样本从 `64 KiB` 提升到 `512 KiB`，扣除首包建连时间计算真实下载速率；默认候选顺序前置实测更快的 `edgeone.gh-proxy.com` 与 `gh-proxy.com`。
- **HTTP Range 断点续传与低速自动换源**：所有镜像共用 `.part` 文件，支持取消/失败/换源后从断点继续；持续 `5s` 低于 `40 KB/s` 自动切换下一个镜像续传（全部源均慢时自动降级完成下载），完成后统一校验整包 SHA-256。
- **缓冲写入与进度节流**：使用 `256 KiB` `BufferedOutputStream` 写盘，进度回调按 `180ms` 节流并计算 1.5s 滑动窗口速度。
- **更新弹窗增强**：下载中展示当前镜像、实时速度与预计剩余时间，新增「取消下载」（保留断点下次显示「继续下载」）与「换源续传」按钮。

## v1.2.14 (2026-12-22)

优化启动默认目录、双网盘切换体验与文件夹大小持久化缓存（750 项 Android 单测全通过）。

### 文件与双网盘体验

- **启动默认打开根目录**：打开网盘统一进入「文件」根目录，不再恢复上次退出的深层子目录；显示模式（列表/网格）与逐目录排序偏好保留不变。
- **切换网盘停留当前页面**：将底栏当前 `tabId` 上提到 `AccountDataGate` 之外，在「媒体库 / 传输 / 分享 / 我的 / 文件」切换 123 / 光鸭云盘时保持当前页面（数据仍严格隔离），不再跳回「文件」页；仅退出登录时重置回「文件」页。
- **文件夹大小长期持久化**：移除 `FolderSizeStore` 的 1 小时过期机制，容量扩至 `2000` 个目录并按写入时间淘汰最旧记录；命中缓存直接展示、不再重复请求或覆盖光鸭接口自带的文件夹大小；手动下拉刷新与目录写操作仅失效当前目录的可见子文件夹与祖先路径，降低网盘接口负担。

## v1.2.13 (2026-12-22)

补齐挂了站点（hgeme）服务端排序筛选与翻页跳页，并优化搜索框尺寸与顶部间距（750 项 Android 单测全通过）。

### 挂了站点（hgeme）

- **服务端排序与筛选**：分类页对齐 `/{mv|tv|ac}?sort=...&res=...&quality=...&page=...`，支持排序（默认 / 更新时间 / 上映时间 / 评分最高 / 评分人数 / 评分总人数 / 综合评分 / 磁力最多 / 网盘最多 / 随机）、资源（全部 / 磁力 / 网盘）、画质（4K / 1080P / 720P / 8K / 3D / BD / HDR / DV / 原盘）下拉筛选与一键重置（不包含在线项）。
- **翻页与跳页**：新增顶底双翻页栏（`‹ 上一页 | 页码 | 下一页 ›`），点击页码可弹窗输入页码或快捷跳首页/中间页/末页；切换页码自动回顶并保留当前筛选条件，且随板块缓存记住；首页栏目右侧新增可点击「更多 ›」直达分类；搜索结果新增默认/评分最高/年份最新排序。
- **搜索框与顶部留白优化**：改为固定 `36dp` 高度单行胶囊搜索框（短占位符 + 放大镜 + 一键清除），移除搜索区外层白底 `Card` 并收紧分段栏与节点栏间距；固定顶栏胶囊为 `30dp` 高度，修复「测速 / 账号 / 网页」点击区溢出重叠搜索框的问题。

## v1.2.12 (2026-12-22)

修复挂了站点（hgeme）登录后无法进入原生界面的问题，并优化蜜柑剧集标题显示与标签识别（749 项 Android 单测全通过）。

### 挂了站点（hgeme）

- **直读词法作用域 `_obj`**：兼容站点以 `let`/`const _obj` 声明的全局数据，点击「进入原生」优先直读内存快照再回退 `window._obj`，修复之前读到 `obj=none` 导致切不进原生界面的问题。
- **放宽首页/列表/搜索/详情 `header.u` 非空校验**：保留对浏览器安全验证页、`/user/login`、HTTP `401` 与接口登录错误的严格拦截；只要页面已实际返回轮播/片单/列表/搜索/详情数据即直接渲染原生 Miuix 界面。
- **提示与诊断完善**：首页已就绪时提示「点上方『进入原生』即可切换原生界面」，避免验证页误判并保留非敏感诊断链；已在模拟器真实挂了站点端到端验证首页、分类、搜索与详情（磁力 / 网盘）。

### 蜜柑计划

- 剧集列表完整显示长标题（不再截断），直接看到集数与规格信息。
- 新增发布标签自动识别（清晰度、片源、字幕/配音、编码/位深/HDR/杜比视界、容器格式），以流式标签胶囊展示在标题下方。

## v1.2.11 (2026-12-21)

优化资源库切板块保活、记忆保存目录、节点测速体验与蜜柑可用域名记忆（747 项 Android 单测全通过）。

### 资源库与保存体验

- **切板块保活与缓存**：首次打开 `hgeme` 后固定槽位保活，切换蜜柑/磁力搜索或打开站源设置不再销毁 WebView 登录会话；新增 `MikanTabCache` 与 `HgemeTabCache`，切走再回直接复用海报墙、分类、搜索结果与测速记录。
- **记忆保存目标与目录**：保存磁力面板持久化上次选择的网盘及按 `provider + accountNamespace` 隔离的保存目录，连续追番无需重复选目录，切换账号不串目录。

### 测速、蜜柑与细节修正

- **hgeme 节点测速优化**：过滤导航页、并发流式刷新（重测自动取消旧任务）、按延迟升序排列并标记「最快」，底部新增「切到最快 / 已最快」按钮；登录提示与首页报错新增当前通道诊断小字（WebView 会话 / OkHttp 兜底）。
- **蜜柑记住可用域名**：内存记录本次启动已连通的官方域名，后续请求直接优先试通的那条（手动改站源自动清空记忆）。
- 站源设置 `hgeme` 说明更新为「海报墙 / 磁力 / 网盘」，CI 自动生成 Release 说明的上游基线更新为 `v1.1.34`。

## v1.2.10 (2026-12-21)

修复蜜柑计划国内网络超时与挂了站点登录后无法进入原生页面的问题（746 项 Android 单测全通过）。

### 蜜柑计划

- 默认域名切换为官方国内直连域名 `https://mikanime.tv`，并在快捷镜像中置顶。
- 新增 `mikanime.tv ↔ mikanani.me` 连接/超时/DNS 异常自动回退（主请求连接超时缩短为 8 秒），按最终响应域名解析封面与详情链接，超时/网络错误改为中文提示。

### 挂了站点（hgeme）

- 切回原生界面时改为保留同一槽位的 WebView 实例，后续列表、搜索、详情、磁力与网盘请求优先通过同源 `fetch()` 复用浏览器自身已登录/已验证会话（共享 `HttpOnly` Cookie、真实 User-Agent、Client Hints 与协议栈）；后台不加载或执行任何安全验证脚本。
- 在已登录首页点击「进入原生」时先直读当前页面 DOM 快照，减少二次请求闪回。
- 修复保存账号密码后 `authRequired` 反复自动跳回登录页的死循环：仅在切换节点或刚保存凭据时自动打开一次登录页。
- OkHttp 兜底前先 `flush()` Cookie 并使用设备真实 WebView UA；收紧 `ensureNotChallenge` 匹配条件避免误判正常页面，同时支持在非 2xx 响应中识别验证页与 401；详情页遇到会话失效时主按钮改为「网页登录」并直达登录页。

## v1.2.9 (2026-12-21)

「资源库」升级为三板块，并将挂了站点完整原生移植，新增节点测速与账号密码自动填入（744 项 Android 单测全通过）。

### 资源库改版

- 底栏「资源」改名「资源库」，顶部横向板块切换：**蜜柑计划 | hgeme | 磁力搜索**；保留原 6 站 + 自定义磁力搜索与跨盘保存。
- 新增 **蜜柑计划** 独立板块：3 列番剧封面海报墙（季度/星期筛选）、含封面搜索 + RSS 兜底、番剧详情与字幕组筛选、磁力一键保存；详情页返回不重载海报墙。
- 新增 **hgeme（挂了）** 独立板块：原生海报墙首页（轮播 + 最近更新电影/剧集/动漫）、分类列表分页、搜索、影视详情（评分/演职员/简介），以及 **磁力资源 / 网盘资源** 两栏；磁力支持清晰度与关键词筛选并直达 123 / 光鸭云盘保存，网盘支持复制提取码与外部打开。
- 修正挂了镜像节点域名（教父.com、星际穿越.com、盗梦空间.com、黑客帝国.com、肖申克的救赎.com）。
- 挂了登录与浏览器安全验证仍由应用内 WebView 完成，原生接口复用其 Cookie 会话，不绕过验证。

### 挂了站点增强

- **站点测速**：顶栏「测速」并发请求各节点 `/ping/` 显示毫秒延迟并按快慢着色，弹窗内可直接切换节点。
- **账号密码保存与自动填入**：顶栏「账号」保存用户名/密码，密码使用 AndroidKeyStore AES-GCM 本机加密存储；切换节点或会话失效时自动打开登录页并填入账号密码，仍需手动点击登录/完成验证。

## v1.2.8 (2026-12-21)

同步上游 `ssabv/cloud123-android` 至 `v1.1.34` / `main` / `beta`（`56b95af`），并完成全模块审查修复与双网盘深度适配（728 项 Android 单测与 13 项 Cloudflare Worker 单测全通过）。

### 上游同步（`v1.1.34` + `main` + `beta`）

- **社区搜索、自动投稿与失效标记**：新增社区搜索与设置页、全屏双工具栏社区登录（含 `androidx.webkit:webkit:1.14.0` 与同源重定向守卫）、文件夹菜单/分享页自动投稿到社区，以及 Cloudflare Worker 失效/可用上报。
- **媒体整理重写**：精确标题匹配、字幕组方括号集号与中文季目录识别、手动季号/起始集重读、正则修复与大批量预览保护。
- **分享解析与界面统一**：接入 `share-parser` 解析规则，全局多选统一为右侧圆形 `SelectionCheck`，取消分享按钮统一 `44dp`，抽取公共 `LogoutDialog`；CI 接入 Worker 测试与 `testDebugUnitTest`。

### 安全、双网盘与稳定性修复

- **离线下载与光鸭核心**
  - 修复「同时删除云盘文件」在 `fileInfo` 异常/已删时回退同名搜索误删的风险，补齐 `!file.trashed` 校验、文件夹大小校验、跨目录限制、截断分页判定与 50 条分批回收站删除；「清空记录」新增二次确认，错误提示支持多行展开，`.torrent` 限制 10MB 读取。
  - 修复光鸭状态码 `5`（部分完成）被误归为已完成、`refreshAccessToken` 漏更新 `exposedToken` 及瞬断踢人、并发 401 重复刷新、上传 `145/146/155/163` 白等 60 秒、CID 采样 OOM、空 UID 造假常量与 `SessionStore` 残留旧账号信息。
  - 修复光鸭分享列表首页无匹配卡死与 CSV 提前截断、转存超时补齐 `SaveResultPending` 防重、123 离线分页按实际页长判断及上传 `MERGING`/卡顿速度不清零。
- **分享解析、社区与双网盘隔离**
  - 按文本先后顺序判定 123/光鸭链接，修复光鸭与 123 裸码互相偷提取码与 URL 括号截断；社区/臻影统一限定 `parseSharedLinkForProvider(..., CLOUD123)`。
  - 补齐 `ShareSheet`、`CommunitySubmission` 与 `SearchScreen` 的 `CLOUD123` 守卫（光鸭态隐藏臻影/社区入口，分享页脚网盘名自适应）；消除切盘打开分享链的 `SharedLinkInbox` 竞态；修复 `ShareListScreen` 全选/复制忽略筛选条件与详情弹窗不可滚动、`SharedLinkScreen` 搜索/取消按钮逻辑及底栏显隐、`LogoutDialog` 恢复红色危险确认按钮。
  - 修复社区登录页初次加载旧 Cookie 秒关、`www.` 子域一致性、`openPost` 过早上报 `/v1/alive`、发帖冷却回滚、`businessCode == 0` 优先级、Worker 索引与过期清理节流。
- **资源库、存储清理、媒体整理与播放器**
  - 站源设置页与存储清理页支持滚动（清理页改 `LazyColumn`），清理筛选变更自动裁剪隐藏勾选集防误删、部分失败保留失败项、修复编辑自定义站源清空 `{query}` 与 `SaveMagnetSheet` 提交期间切盘/跨盘命名空间回退；旧版 `Cleanup` 排除系统目录、切 `Dispatchers.IO` 并加环路保护。
  - 媒体整理回退拆分改为递归保留子目录剧集，补齐异步回写代际保护、多季保留与电影清分集、电影文件夹冲突预留、`tmdbBaseUrl` 可修改/清空、`[S02]`/`(Season 2)` 季目录识别。
  - DLNA 投屏增加 `GetTransportInfo` 轮询、私网 LAN 校验、1MB 有界读取与切集生命周期隔离；AI 实时翻译改为 `Channel` 队列 + 退避重试 + 防抖写盘并补齐 UTF-16 BOM；独立 `SubtitleView` 移出双指缩放层；窗口状态绑定 `activity` 消除切集闪断；360dp 窄屏播放底栏自适应；在线字幕并行跑迅雷与 CID、修复格式误判与 Assrt 去重；`PlaybackStore` 区分瞬时 I/O 异常与损坏并按 `etag` 去重。

## v1.2.7 (2026-12-21)

修复播放器全屏比例切回问题并新增 7 种比例模式、手动双指缩放、左上角顶栏重构与局域网 DLNA 投屏；同步修复光鸭离线任务状态与分页 Bug，接通光鸭删除/重试/暂停接口，并精简多选删除确认弹窗。

### 新增功能

- **播放器画面比例扩展与顶栏重构**
  - 顶栏左侧集中放置 **关闭 / 投屏 / 画面比例 / 旋转屏幕**，右侧保留 **画中画 / 片头片尾 / 播放设置 / 播放信息**；竖屏自动紧凑排布并将标题移至第二行。
  - 画面比例菜单锚定左上角按钮下方，新增 **手动缩放 `[禁用/启用]`**（开启后支持双指 1×–4× 缩放与拖动平移，关闭/切集/切模式自动复位）以及 **适应屏幕、裁剪全屏、拉伸全屏、4:3、5:4、16:9、16:10** 完整预设。
- **局域网 DLNA 投屏**
  - 新增纯 Kotlin 实现的 SSDP 发现与 UPnP AVTransport 控制（无 Play 服务依赖），支持投屏到同一 Wi-Fi 下的电视/盒子、进度轮询、播放/暂停、±15s 跳转与退出投屏回接本地进度。
  - 同时提供「系统无线投屏（Miracast）」与「外部播放器打开」兜底入口；新增 `ACCESS_WIFI_STATE`、`CHANGE_WIFI_MULTICAST_STATE` 权限并启用 `usesCleartextTraffic` 以兼容局域网明文 HTTP 投屏设备。
- **光鸭离线任务管理打通**
  - 接入 `POST /cloudcollection/v2/delete_task`（404/405 自动回退 `/nd.bizcloudcollection.s/v2/delete_task`）、`v2/retry_task` 与 `v2/pause_task`（遇 410/128 给出友好提示）；勾选「同时删除云盘文件」时统一走光鸭回收站接口 `/nd.bizuserres.s/v1/file/delete_file`。
  - 放开光鸭云盘视图的左滑删除、失败「重试」、头部「清空记录」与批量删除。

### 修复与体验优化

- **修复切到铺满全屏后切不回原比例**：保存片源 `pixelWidthHeightRatio` 与旋转角度，切回适应/裁剪/拉伸模式时始终恢复真实宽高比（不再传 `0f` 清空 `AspectRatioFrameLayout`），并改用 `exo_content_frame` 精准定位强制重排。
- **修复光鸭 `list_task` 3 个 Bug**：`status` 查询补全 `[0,1,2,3,4,5]`（含已完成 `2` 与部分完成 `5`）；修正状态码映射（`0=等待`、`1=下载中`、`2/5=已完成`、`3=失败`、`4=已取消`）；改为 `cursor` 游标分页，避免超过 50 条任务漏拉。
- **精简离线多选删除交互**：底部悬浮工具栏精简为 **「搬运 | 删除」**，点击「删除」弹出光鸭同款统一确认弹窗并内置 **「同时删除云盘文件」** 复选框（默认不勾选，勾选后变红并提示移入回收站安全策略）；单行左滑仍保留双按钮。

## v1.2.6 (2026-12-21)

优化离线下载列表的防误触左滑删除、长按多选搬运与卡片宽度稳定性，并修复在线字幕自动加载、播放器实时网速与长按 2x 快进遮挡问题。

### 新增与交互优化

- **离线下载列表改造**
  - 移除进行中行常驻 `×` 与已完成行常驻 `删除` 按钮，避免误触（下载失败行保留轻量「重试」按钮，已完成分组头部保留「清空记录」）。
  - 新增单行左滑操作：上方（进行中 / 失败）显示「删除任务」与「删除任务及文件」，下方（已完成）显示「删除任务记录」与「删除任务记录及文件」；拖动新行或滚动列表自动收起旧行，含文件删除均弹出二次确认。
  - 上下两个分区均支持长按任意条目进入多选模式（带勾选框、全选 / 取消与系统返回键退出），底部悬浮栏支持批量「搬运」至指定目录、删除任务/记录及含文件删除；优先使用服务端 `fileId`，未返回时仅在目录内唯一精确匹配才移入回收站或搬运，不猜删同名文件。光鸭云盘视图自动隐藏暂不支持的任务删除，保留多选搬运已完成文件。
  - 锁定列表与卡片容器全宽（`fillMaxWidth()`），元数据改为单行省略并启用等宽数字（`tnum`），消除下载速度变化引起的宽度与换行抖动。

### 修复与体验优化

- **在线字幕自动加载**：下载或选取压缩包内在线字幕（及本地外挂字幕）后清理旧字幕轨道覆盖，通过 `defaultSubtitleId` 与精确/前缀/标签匹配自动选中挂载，重开视频优先恢复最近下载的在线字幕。
- **播放器实时网速**：移除会卡在旧估算值的 `onBandwidthEstimate` 覆盖，改为上游 `OkHttpDataSource` `TransferListener` + 每秒采样的 `RealtimeSpeedMeter`，暂停或停止拉流时准确归零，切集自动重置。
- **长按 2x 快进极简提示**：长按加速时自动隐藏播放控制菜单并去除「长按加速中」文字，仅在顶部居中显示轻量半透明 `▷▷ 2x` 小胶囊，减少观影遮挡。

## v1.2.5 (2026-12-20)

修复资源搜索列表滚动问题，为文件详情页新增快捷查重入口，优化横屏在线字幕浮窗比例，并补全 MKV / Remux 播放信息的帧率与码率兜底。

### 新增功能

- **文件详情页新增「文件查重」**
  - 在「详细信息」中新增「文件查重」卡片与「更多 → 文件查重」入口（保险箱详情页自动隐藏）。
  - 单文件点击即自动检索同目录兄弟文件与云盘全局关键词搜索结果（按 123 MD5 / 光鸭 GCID 区分精确重复与同名同大小疑似重复），支持将副本确认移入回收站，并可一键跳转「扫描所在目录」或「全盘查重」；查看文件夹时直接扫描该目录重复文件与空文件夹。

### 修复与优化

- **修复「资源搜索」无法向下滑动**：改为 `LazyColumn` 虚拟化列表（含圆角分段卡片、顶栏折叠联动与底部悬浮栏留白），可流畅浏览 500 条检索结果。
- **在线字幕浮窗去黄框与尺寸调整**：「全部」模式下迅雷正常可用时不再弹出伪射手未配置 Token 的黄色提示框；收紧头部与搜索栏间距，横屏浮窗宽度收窄为屏幕 42%（`320–410dp`），避免遮挡标题的同时保留 3 条完整字幕结果展示空间。
- **「播放信息」帧率与码率多级兜底**：针对 MKV / BluRay Remux 缺失轨道元数据导致显示「未知」的问题，补齐 `onVideoInputFormatChanged` 与 `setVideoFrameMetadataListener`（优先读取 `MediaFormat.KEY_FRAME_RATE`，仍缺失时按连续渲染帧 PTS 中位数估算并对齐常见影视帧率），码率依次取 `averageBitrate / bitrate / peakBitrate`，缺失时按文件体积与时长估算总平均码率并标注 `（平均）`；同时补全切集时的 `PlayerUi.reset()` 字段重置。

## v1.2.4 (2026-12-20)

新增**在线资源库**（多站磁力搜索与跨网盘离线保存）以及**存储清理**（盘内查重与空文件夹清理）。

### 新增功能

- **在线资源库（底栏一级入口「资源」）**
  - 新增底栏「资源」标签（可在「设置 → 底栏显示」中开关），提供站源下拉菜单、关键词搜索及快捷工具栏（上一页 / 下一页 / 刷新 / 复制链接 / 浏览器）。
  - 内置 6 个常规/动漫磁力站点（`BtSow`、`动漫花园`、`萌番组`、`Nyaa`、`磁力猫`、`种子搜`），未内置成人索引站；右上角「站源设置」支持启停站点、修改镜像域名、恢复默认域名及增删自定义 RSS / HTML 站源。
  - 支持 RSS / Bangumi.moe JSON / HTML 解析与详情页自动提取磁力；遇到 Cloudflare / 人机验证时明确提示切换镜像或使用浏览器打开，不绕过验证。
- **跨网盘磁力离线保存与目录选择**
  - 点击搜索结果即可弹出「保存磁力到云盘」，无需切换全局当前网盘，可直接在 **123 云盘 / 光鸭云盘**（显示实时登录状态）间切换，并通过文件夹选择器指定保存目录后提交离线下载。
- **存储清理（我的 → 整理与备份 → 存储清理）**
  - 支持在当前网盘（123 云盘 / 光鸭云盘）递归扫描盘内重复文件（优先按精确哈希匹配）及空文件夹（含仅包含空子目录的嵌套空目录）。
  - 提供按文件大小过滤与智能勾选保留策略（保留最早创建 / 保留最新修改 / 保留路径最短），清理时分批移入网盘回收站，降低误删风险。

### 界面与稳定性优化

- 优化「资源搜索」工具栏按钮文案与胶囊对比度，确保手机竖屏 6 个底栏标签与 5 个工具栏按钮均完整展示、无截断。

## v1.2.3 (2026-12-20)

新增参考 [91270/MeiamSubtitles](https://github.com/91270/MeiamSubtitles) 的在线字幕搜索功能，打通「在线找字幕 → 本机缓存复用 → AI 字幕翻译与清洗」完整链路。

### 新增功能

- **在线字幕搜索（迅雷 + 伪射手双源并行）**
  - 在播放器字幕浮窗「导入本地字幕」下方新增 **「在线搜索字幕」** 入口，支持按关键词搜索与按来源（全部 / 迅雷 / 伪射手）筛选；单源异常或未填 Token 时展示提示，不影响另一源返回结果。
  - **迅雷（Thunder，免 Token 开箱即用）**：复用现有 60KB HTTP Range CID 采样算法（支持云盘直链与本地文件，无需下载整部视频），命中时展示绿色 **「精确匹配」** 角标并置顶排序。
  - **伪射手（Assrt.net，自备 API Token）**：在「播放设置 → 在线字幕搜索」新增双源开关、Token 配置（独立存储，不随常规备份 JSON 导出）与连通性测试；下载时自动携带 `Referer: https://assrt.net/` 手动跟踪重定向，并内置 JDK 原生 `ZipInputStream` 零依赖解压 `.zip`（包内多条字幕时支持列表选择，`.rar`/`.7z` 给出明确提示）。上游已失效的老射手（Shooter）未接入。
- **字幕内容严格校验与本机缓存自动复用**
  - 对齐 `MeiamSubtitles/Shared/SubtitleContentValidator.cs`：过滤空内容、压缩包头及 HTML/JSON 错误文档，按 BOM → 严格 UTF-8 / UTF-16LE / UTF-16BE / GB18030 自动解码并验证字幕特征后统一转为 UTF-8。
  - 下载的字幕按视频标识（`etag` / `fileId`）隔离缓存在本机 `cacheDir/online_subtitles/` 并立即重载挂载播放（不改动网盘文件），下次播放同一视频自动恢复，且可直接配合 **AI 字幕翻译 / 去语气词与听障词** 使用。

### 界面优化

- 播放器「在线搜索字幕」与 ZIP 多字幕选择浮窗改为不透明浅色圆角卡片，避开顶部网速与电量栏并精简重复角标文案。
- 修正播放器内切换首选字幕语言 / 重新启用字幕时未携带本地与在线字幕列表的问题。

## v1.2.2 (2026-12-20)

本版本围绕视频音频解码兼容性、播放浮窗操作体验、AI 字幕翻译与清洗、光鸭秒传与双网盘 Token 管理进行集中升级。

### 新增功能

- **AI 字幕翻译与语气词 / 听障词清洗（BYOK）**
  - 新增「AI 字幕翻译」设置页与播放器字幕浮窗快捷入口，支持自定义 OpenAI 兼容接口并内置 **DeepSeek / 硅基流动 / OpenAI / 本地 Ollama** 预设（本地 Ollama 可不填 API Key；API Key 独立存储，不随常规备份 JSON 导出）。
  - 支持 **双语对照（译文在上、原文在下）**（默认）与 **仅译文** 模式及目标语言切换，覆盖内封 / 外挂 / 本地文本字幕（`.srt` / `.vtt` / `.ass` / `.ssa`，自动尝试 UTF-8 与 GB18030 解码），支持外挂/本地字幕批量预翻译、中断取消与磁盘缓存；PGS / VobSub 位图字幕保留原生渲染并给出提示。
  - 新增独立的 **「去除语气词」**（过滤 `uh / um / er / hmm / well, / 呃 / 嗯 / 啊` 等口头填充词）和 **「去除听障词（SDH）」**（过滤 `♪...♪`、`[...]`、`【...】`、`(...)`、`（...）`、`>>` 及说话人前缀）双层规则 + 提示词清洗开关，未配置 API 时仍可执行本地规则清洗，并在设置页提供实时清洗规则预览。
- **光鸭秒传（GCID / CID）工具与分享页自适应**
  - 分享页顶部火箭图标与面板标题改为按当前所选网盘自适应显示「123 分享与秒传 / 光鸭分享与秒传」。
  - 新增完整光鸭秒传面板：支持从本地文件或光鸭目录生成秒传 JSON（可选导出时计算 CID）、导入 `.json` 秒传文件、自动创建目录、跳过同名文件、并发数调整与导入目录选择。
- **双网盘 Token 管理与多账号凭证切换**
  - 新增独立「Token 管理」页面，入口覆盖登录页「通过 Token 登录 / 已存凭证」、侧栏「我的 → Token 管理」与「设置 → Token 管理」。
  - 支持 123 云盘与光鸭云盘 Access / Refresh Token 查看、有效性校验、导入 / 更新、复制 JSON、多组已保存凭证备注管理与一键快速切换登录。

### 播放器解码与界面优化

- **集成 NextLib FFmpeg 音视频软解与多声道下混（解决高码率视频无声）**
  - 引入 `io.github.anilbeesetti:nextlib-media3ext:1.8.0-0.9.0`（GPL-3.0，已同步更新 `THIRD_PARTY_NOTICES.md`），默认开启 **「FFmpeg 音频软解优先」** 与 **「多声道下混为立体声 PCM」**（可在播放设置中随时切换），改善 Dolby TrueHD / Atmos / E-AC-3 / AC-3 / DTS 等高码率或 5.1/7.1 音轨无声、直通失败的问题。
- **播放页布局、锚定浮窗与系统画中画升级**
  - 重构音轨、字幕（含「导入本地字幕」「字幕控制」「AI 字幕翻译」「AI 字幕设置」多级跳转）与倍速浮窗为大字号浅色圆角锚定卡片，提升横屏单手点击与阅读舒适度。
  - 新增右侧深色圆角 **「播放信息」** 抽屉（集中展示容器、码率、帧率、HDR / Dolby Vision、基本与视频/音频轨道信息）以及系统 **画中画（PiP）** 支持。
  - 修正「AI 字幕翻译」设置页 Miuix 输入框标题重叠问题，并在「AI 字幕设置」浮窗中将「去除语气词」「去除听障词（SDH）」置顶展示。

### 问题修复

- 修复光鸭秒传目录创建接口路径并区分目录准备失败与秒传未命中状态，增强 `GuangyaHashes` 与 `GuangyaHttpClient` 稳定性。

## v1.2.1 (2026-12-20)

围绕视频播放体验、高刷流畅度与光鸭账号登录稳定性进行重点重构与修复。

### 新增功能

- **通用设置新增「强制高刷」**
  - 在「设置 → 通用设置」中新增「强制高刷」开关，开启后在保持当前物理分辨率下锁定设备支持的最高刷新率（如 120Hz），并在切回应用或恢复窗口焦点时自动维持；关闭则恢复系统自适应刷新率，设置项同步纳入配置备份与还原校验。

### 界面与体验优化

- **视频播放页全新极简布局改版**
  - **顶部信息与快捷栏**：左上新增实时系统时间与网盘/媒体库来源徽章，右上显示实时网速、设备电量百分比与电池状态，并集中提供「选集（多集时显示）/ 片头片尾⚡ / 铺满全屏⤢ / 播放设置⚙」无框快捷入口。
  - **极简双侧悬浮图标**：左右边缘「锁定/解锁」与「旋转屏幕」均改为无底框极简白色图标，其中旋转屏幕位于屏幕最右边中间；当右侧任意浮窗卡片展开时自动避让隐藏，防止透底重叠。
  - **左下角媒体参数与精简播控栏**：从 ExoPlayer 轨道实时提取视频编码、封装格式、码率与帧率，在进度条左上方紧凑展示片名与技术参数摘要（如 `EXO  MKV  36.1 Mbps  24 fps`）；进度条改为细白条与实心白点并保留片头/片尾高亮段；底栏左侧配置「播放/暂停 + 下一集」，右侧配置无背景白框的「倍速 / 音轨 / 字幕」快捷按钮。
  - **统一深色大圆角右侧浮窗**：内封/外挂字幕（含关闭、记住首选语言及内联字幕设置）、音轨、倍速（含自定义微调）、选集、顶部闪电「跳过片头/片尾 · 标记片头 · 标记片尾」快捷卡，以及顶部齿轮「播放设置」全套子菜单（解码方式、画面缩放、播放模式、定时关闭、片头片尾详情、媒体信息）全部收进 `22.dp` 深色半透明圆角卡片并支持卡片内多级返回，不遮挡视频主体内容。

### 问题修复

- **修复光鸭云盘短信验证码登录安全验证报错**
  - 统一将中国大陆 11 位手机号规范化为 `+86 <11位手机号>`，解决 `/v1/shield/captcha/init` 与 `/v1/auth/signin` 校验时触发 `meta.username expect ..., but got map[phone_number:+86 ...]` 的参数不一致错误。
  - 修复登录阶段验证码或人机令牌过期时未自动重初始化 `signin` captcha、遗漏 `is_user` 字段以及滑块验证 URL 未弹出引导页的问题。

## v1.2.0 (2026-12-19)

基于 [ssabv/cloud123-android](https://github.com/ssabv/cloud123-android)（`v1.1.33`）进行功能扩展与深度优化，新增双网盘支持、光鸭秒传到 123、批量重命名升级、分享管理与自定义底栏等能力。

### 新增功能

- **光鸭云盘完整双网盘支持**（参考 [ngfchl/guangya_flutter](https://github.com/ngfchl/guangya_flutter)）
  - 登录页及首页顶栏支持在「123 云盘 / 光鸭云盘」之间随时切换数据源，双方登录态与本地存储分区完全隔离，互不覆盖退出。
  - 支持光鸭扫码登录（内置二维码渲染与浏览器跳转授权）和手机号短信验证码登录。
  - 支持光鸭文件浏览、搜索、新建目录、复制/移动/重命名、回收站还原与清空、直链下载、音视频播放、GCID/CID 秒传与 OSS 分片上传、离线下载（含磁力 / HTTP / `.torrent` 种子）及分享创建与转存。
- **光鸭秒传文件到 123 云盘**
  - 在光鸭文件行三点菜单、文件详情页、批量「更多操作」及光鸭「秒传」弹窗中均可直接发起「秒传到 123」。
  - 自动按「元数据显式 MD5 → HTTP `HEAD`/`GET` `Content-MD5` 及强单分片 `ETag` → 可选内存流式计算 MD5」解析 32 位 MD5（自动过滤 40 位 GCID 与分片 ETag）。
  - 自动展开多级目录并在 123 云盘选定目标路径重建文件夹；支持跳过重名 / 保留两者、123 未命中时可选从光鸭直链流式分片补传，以及未登录 123 时先导出标准 `123FLCPV2$` 口令与 JSON。
- **批量重命名升级与媒体元数据提取**
  - 扩展至 17 类可叠加命名规则，新增「提取媒体信息」（读取视频/音频/图像分辨率标签、编码、HDR、帧率、声道等）、「添加图像参数」（分辨率、拍摄日期/时间、相机/镜头/ISO 等 EXIF 信息）、「添加音频参数」（歌手、歌名、专辑、音轨号等标签）以及「基于 CSV 文件重命名」。
  - 新增「重命名常用组合」预设管理与官方推荐模板，预设库在 123 云盘与光鸭云盘之间共用。
- **通用设置与分盘单独设置 + 自定义底栏**
  - 重构设置页为「通用设置」（主题、底栏显示、播放、整理规则、重命名常用组合、备份与还原、清理缓存）和「各云盘单独设置」（123 云盘与光鸭云盘独立管理账号、媒体库/下载目录及专属功能开关）。
  - 新增「底栏显示」页面与实时预览条，支持自由勾选底部导航栏入口（至少保留 2 项且固定保留「我的」）及快捷组合切换。
- **分享管理页面**
  - 新增独立「分享管理」视图（支持底栏直达或「我的 → 分享」进入），支持状态筛选（全部 / 有效 / 已失效）、多维排序（最新创建 / 转存最多 / 下载最多）、关键字检索、批量取消/导出及详情统计展示，并兼容光鸭分享转存统计字段解析。
- **系统磁力链接关联**
  - 注册 `magnet:` `ACTION_VIEW` 系统关联，在浏览器点击磁力链接时可直接选择本客户端发起离线下载。

### 优化与修复

- 优化文件列表顶部留白与面包屑栏高度，提升单屏可展示的文件行数。
- 优化「设置 → 底栏显示」入口联动、目录选择弹窗与操作栏按钮对齐体验。
- 修复大量离线任务场景下触发「离线任务分页参数或长度异常」的问题，增强 `task_list` / `tasks` 兼容解析与分页去重上限（扩展至 20,000 项）。
- 更新应用内「检查更新」与仓库链接至 `20172280m/cloud123-android`，并同步更新 [PRIVACY.md](PRIVACY.md) 隐私说明。

---

## v1.1.33 及更早版本

继承自上游 [ssabv/cloud123-android](https://github.com/ssabv/cloud123-android/releases) 的全部历史功能与修复。
