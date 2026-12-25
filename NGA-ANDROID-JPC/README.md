# NGA-ANDROID-JPC

NGA 第三方 Android 客户端，应用名 **NGA-Next**，applicationId **com.nga.next**，Kotlin + Jetpack Compose。

- 功能基准：`../NGA-WEB-VITE`（`../功能点实现情况追踪表.md`，178 项）
- 接口契约：`../NGA-WEB-API/documents/*`（唯一事实源，客户端实测结论必须回灌）
- 技术栈参考：`E:\source_code\android\GF2-exilium-bbs`
- 功能落地参考：`E:\source_code\android\No-Gay-Alliance-Kotlin`
- 构建基线：AGP 9.5.3 / Gradle 9.9.4 / Kotlin 2.5.0，minSdk 26 / targetSdk 36 / **compileSdk 37.1**

## 当前状态（2026-12-14，M0 骨架 + M1 账号链路 + 版面索引/列表/正文）

| 模块 | 状态 |
|---|---|
| `NGA-ANDROID-JPC/app` | Gradle 骨架 + Compose 五屏（首页 / 账号 / 设置 / 版面列表 / 主题正文）+ Room（`cache_entry` / `topic_read_cache` / `account`，schema v2）+ StateFlow ViewModel + 设置页（缓存占用 / 清单 / 二次确认清空）；JVM 单测 21 条（图片地址归一 11 + 表情查表 3 + 道具 buff 头像 7）+ androidTest 10 条，`assembleDebug` 通过 |
| `../NGA-WEB-API/kotlin` | `NgaClient`（GET/POST、UA/Referer/Cookie/三档解码）、`NgaCharset`、`LooseJson`（字符串内/外分状态扫描）、`Envelope`、`NgaApiException`、`AccountApi`、`TopicListApi`、`TopicReadApi`（含 `TopicHtmlParser` 截断降级）、`ForumApi`、`ForumIndexApi`，`gradlew test` **82 条全绿**（含真实响应、GBK 响应体、无 `error` 信封回归、截断重试与 HTML 降级） |
| 网络底座（大写 SNI / IP 池 DNS / 302 拦截 / 四档超时） | 已在 `network/` 落地；负向 SNI 结论需真机 |
| 账号链路 | Cookie 三元组解析/落库/注入、WebView 网页登录、Cookie 粘贴导入、账号切换与退出，均已设备实测 |
| 版面主题列表 | **旧 APP 式显式翻页**（一页一取、整页替换，页脚「上一页 / 第 N 页 / 下一页」，不做自动续页）+ 三态排序 + 手动刷新 + 错误/未登录态；`fid=7`、`fid=-7`、合集 `stid=47206901` 三种入口均实测 |
| 主题正文 | 楼层渲染 + 页码跳转/跳楼 + 刷新 + **`topic_read_cache`（键含 view_mode/anon_key/uid，TTL 2 分钟，flags 还原回复/锁帖态）**；androidTest 10 条全绿。正文走 **AST 渲染**（`ui/bbcode/BbCodeContent`，引用卡/折叠/列表/代码/表格/处罚块），图片经 `ui/image`（基址拼接 + 图床候选重试（178 全系与 img9 已失效，实际只剩 `img.nga.cn` 一个节点）+ Coil），表情 265 条本地表行内出图 |
| 首页版面索引 | D21 `nuke.php?__lib=nga_index&__act=get_all_forums&__output=1`（**GBK** + `script_muti_get_var_store` 包裹）：三层分类/子组/chip、合集按 `stid` 判定、`cache_entry` 12h + 手动刷新；调试入口按钮已全部删除 |
| 主题内翻页 | 顶栏 `N/M` 页码 chip + 页脚「第 N / M 页」点开跳页对话框（首页/尾页/输入页码）；页脚「跳楼（共 N 层）」按楼层号跳页并定位；不做自动续页 |
| 楼层卡片布局 | 对齐旧 App `item_reply.xml`：62dp 圆形头像 + 用户名/账号状态/客户端/楼层号同排 + 组名/威望/声望/发帖 + 徽章图标 + 标题 + 全宽正文 + 换脸小尾巴 + 修改记录/时间 + 赞踩；头像支持道具 buff（131 换脸 / 111 隐藏）；楼中楼 / 热评折叠展开（`comment` 数字键对象，`TopicPostListSerializer`） |
| 应用图标 | 自适应图标：深绿 `#17382E` + 斜体 N + 琥珀四角星；前景/背景/单色层三层（Android 13 主题图标可用），debug 源集多一枚琥珀点做区分；设计源文件在 `design/app-icon/` |
| 设置页 | 缓存占用四块统计（通用缓存 / 正文缓存 / 图片目录 / 数据库文件）+ 每块条数与 TTL 口径 + 「清空缓存」二次确认（只清三类缓存，登录账号不动）；首页顶栏「设置」进入，设备实测 |
| 其余功能面（178 项 + A01–A28） | 未开工，进度见 `功能追踪表.md` |

> 本模块**开发期暂不提交 commit**（决策 D25），目录目前是工作区未跟踪状态。

## 文档

| 文件 | 内容 |
|---|---|
| `开发计划.md` | 技术栈、模块划分、API 层设计、BBCode 双引擎、六阶段功能路线、回灌流程、里程碑与风险；决策 D1–D25 |
| `功能追踪表.md` | 184 行（上游 178 项逐条对账）+ 17 章 Android 专属 A01–A28 + 18 章平台差异 + 19 章对账规则 |

## 构建与运行

```bash
cd NGA-ANDROID-JPC
./gradlew :app:assembleDebug          # 产物 app/build/outputs/apk/debug/NGA-Next-debug-<时间>.apk

cd ../NGA-WEB-API/kotlin
./gradlew test                        # API 模块解析/编码单测
```

- 环境：JDK 21 跑 Gradle（`JAVA_HOME`），Kotlin/JVM target 17；SDK 路径写在 `local.properties` 的 `sdk.dir`，不在 PATH 的 `adb` 用绝对路径 `E:\repository\android-sdk\platform-tools\adb.exe`。
- Gradle wrapper 使用 Tencent 镜像 `gradle-9.9.4-bin.zip`（带 sha256），仓库走 aliyun 镜像组；版本矩阵与首日实测补记见 `开发计划.md` §3.2 / §3.3。
- 装机验证（1440p 主用 AVD `Pixel_6_Pro_16`）：

```bash
adb -s emulator-5554 install -r -t app/build/outputs/apk/debug/NGA-Next-debug-*.apk
adb -s emulator-5554 shell am start -n com.nga.next.debug/com.nga.next.app.MainActivity
```

- 状态管理统一 ViewModel + StateFlow（`UiState` 密封类 + `collectAsStateWithLifecycle`），约定见 §4.1。
- 签名配置读 `jks/props.properties`（本地）或环境变量（CI），`jks/` 与 `local.properties` 不入仓；文件缺失时 `assembleDebug` 仍可跑。
- Release 由 `.github/workflows/android-jpc-release.yml` 在 `android-jpc-v*` tag 触发，产物挂 GitHub Release。
- 开发版（Debug 包）本地发布：在仓库根执行 `pwsh NGA-ANDROID-JPC/tools/publish-dev.ps1`，先 `assembleDebug` 再创建时间戳 tag（`android-jpc-dev-yyyyMMdd-HHmmss`）的预发布 Release，资产固定为 `NGA-Next-dev.apk`，发布后只保留最新 5 个开发版；`-SkipBuild` 复用现有最新包只上传，`-DryRun` 只构建不写 GitHub。
- API 模块（`../NGA-WEB-API/kotlin`）不单独发布，debug/release 均通过 `includeBuild` 从源码构建。
- 本地缓存走 Room（`cache_entry` / `topic_read_cache`），旧的 JSON 文件缓存不再使用；NGA 直连所需的 SNI/DNS/超时/302 全在 `network/` 里实现。

## 约定

- 写操作实测仅限 `fid=-993945`（个人版面），公共版面只读。
- 提交前缀：`android-jpc:`（App）/ `web-api:`（API 模块与文档）/ `bbscode-to-json:`（解析库）。
- 临时文件放各自 `.tmp/`，不入仓；Cookie 不入仓、不入文档。
- 首页已是真实版面索引（D21），开发期那排「打开版面 7 / -7 / 合集 / 长贴」调试按钮已全部删除。
- `read.php?__output=8` 是 **GBK**（`__inchst=UTF8` 不生效），正文接口用「UTF-8 严格优先 → 回退 GB18030」；`thread.php` / `forum.php` 才是纯 UTF-8。别再按端点直觉统一解码。
