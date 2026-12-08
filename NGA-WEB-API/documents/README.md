# NGA-WEB-API 接口文档

> 状态：初版完成（13 份接口分篇 + 全局约定 + 差异清单 + OpenAPI 契约 + 写操作补测计划）；**只读接口全覆盖，写操作 P0/P1（批次 A·B）闭环实测完成，批次 C（vote/report 成功形态 + 权限边界）与批次 K（Kotlin 80 方法对账 + 形态对照：prepare 4 动作全覆盖/topicKey/__output=11 支持集合/`/*$js$*/` 新形态）实测完成**（2026-12-07/08，见 `00-conventions.md` 9.1-9.15 节；**纪律：发帖类操作仅限版主自建版面 fid=-993945**）
> 文档版本：v2.0
> 快照日期：2026-12-08
> 代码基线：`NGA-Next` main @ `add70ad`

## 1. 目标与范围

本文档用于沉淀 NGA Web 端 PHP 接口的调用契约，覆盖请求路径、参数、鉴权、响应结构、错误码和调用示例。

文档只描述**可观察接口行为**，不修改任何服务端实现。无法从来源确认的字段、枚举或错误码会显式标记为「待确认」，不填写推测默认值。

## 2. 来源优先级

1. **权威参考**：`../../NGA-OFFICIAL-JS/data/*.js` 及 `../../NGA-OFFICIAL-JS/scripts.json`
   - 以官方前端脚本中的实际请求路径、参数拼接和响应处理为准。
2. **次要参考**：`D:/work/source/kotlin/nga-web-api`
   - 用于补全字段类型、响应模型、枚举语义和接口分组；与官方 JS 冲突时，不作为最终依据。
3. **只读实测**：可在本地使用 Cookie 发起只读请求，用于核对静态推导结果。

来源冲突不擅自择一，统一登记到 `implementation-differences.md`。

## 3. 计划文件结构

| 文件 | 内容 | 状态 |
|---|---|---|
| `README.md` | 本文档：范围、来源、索引、约定 | 已创建 |
| `00-conventions.md` | Host、Cookie、公共参数、分页、错误码、响应形态 | 已创建 |
| `AccountApi.md` | 账号相关接口 | 已创建 |
| `FavorApi.md` | 收藏相关接口 | 已创建 |
| `FollowApi.md` | 关注相关接口 | 已创建 |
| `ForumApi.md` | 版面相关接口 | 已创建 |
| `ItemApi.md` | 道具/物品相关接口 | 已创建 |
| `MessageApi.md` | 短消息相关接口 | 已创建 |
| `MissionApi.md` | 任务相关接口 | 已创建 |
| `NoticeApi.md` | 通知相关接口 | 已创建 |
| `PostApi.md` | 发帖/回复相关接口 | 已创建 |
| `ResourceApi.md` | 静态资源/表情/BBCode 资源接口 | 已创建 |
| `TopicListApi.md` | 主题列表接口 | 已创建 |
| `TopicReadApi.md` | 主题阅读/回复列表接口 | 已创建 |
| `UserApi.md` | 用户信息相关接口 | 已创建 |
| `implementation-differences.md` | 官方 JS 与 Kotlin 实现的差异清单 | 已创建 |
| `write-ops-test-plan.md` | 写操作补测计划（P0–P3 优先级 + 基线修正） | P0 ✅ 已完成，P1/P2 待执行 |
| `openapi.yaml` | 聚合可机读契约 | 已创建；**已实测 YAML 解析器（修复 22 处 flow 内未加引号方括号语法错误后通过）** |

文件分组沿用 Kotlin 实现的 13 个 `*Api.kt`，便于逐文件追溯。Kotlin 侧共观察到 80 个 `@GET/@POST` 方法；结合官方 JS 独有接口后，13 份分篇共记录 130 个接口变体。OpenAPI 按 `(method, path)` 合并为 16 个 operation，变体清单保留在 `x-variants`。**口径差说明**：130 − 126 = 4 条差额源于分篇里以"变体"计但未单独进 x-variants 的子条目（如 `topic_favor_v2` add/del/folderModify/del_folder 各带 `action`、`folder`、`opt` 多组取值，合并后不拆；`sendPost` reply/modify 与 `prepare` reply/modify 已按 endpoint 合并为同一变体；`attachUpload`/`attachDel` 两种形态同 endpoint 已合并；`vote` 与 `voteSettle` 因同 endpoint 合并为同一变体组）。两个数字均正确，仅是统计粒度不同。

## 4. 全局约定（详见 `00-conventions.md`）

- 请求方法、路径和参数名以官方 JS 实际拼接结果为准。
- 鉴权信息通过 Cookie 传递；文档中只使用占位符，不记录真实 Cookie 值。
- 响应形态按接口实际返回描述，不强行统一为单一 envelope。
- 示例分为「静态推导示例」和「只读实测示例」两类；未实测的示例不得标为已验证。
- 错误码优先从官方 JS 的错误处理分支提取，Kotlin 模型仅作辅助说明。

## 5. 本地只读测试样本

以下 ID 仅用于本地只读核对，不写入公开请求示例，也不代表生产数据：

| 用途 | ID |
|---|---|
| 版面 ID | `-547859` |
| 合集 ID | `29076636` |
| 主题 ID | `37938704` |
| 回复 ID | 从主题 `37938704` 的响应中选择，不预先固定 |

Cookie 来源：仓库根目录下的 `cookies.txt`（从本文件看为 `../../cookies.txt`）。

> `cookies.txt` 仅用于本地只读测试，已在仓库根目录 `.gitignore` 加 `**/*cookie*` 与 `**/.uploads/` 规则排除，不纳入版本控制；禁止将其中内容复制到任何文档、示例、提交或日志中。

## 6. 当前未验证项

- 13 份接口分篇、差异清单与 OpenAPI 以**静态源码证据**为主；**全部 13 个分篇均已实测覆盖**：`TopicListApi`/`TopicReadApi`/`ForumApi`/`FavorApi`/`PostApi`/`UserApi` + `AccountApi`/`FollowApi`/`ItemApi`/`MessageApi`/`MissionApi`/`NoticeApi`/`ResourceApi` 只读接口（2026-12-07，十二轮约 190 个请求，第七轮起统一 UA=`NGA_WP_JW`）；写操作按授权范围实测（详见下）。
- 已执行的只读验证：`00-conventions.md` 第 9 节（`__output` 1–14 穷举）、9.1 节（P0 三模块只读）、9.2 节（编辑链路 + 授权写操作）、9.3 节（版主账号 getModifyInfo）、9.4 节（可逆写操作闭环）、9.5 节（赞踩 toggle + 附件上传）、9.6 节（附件登记删除闭环 + 截断穷举 + 字段语义修正）、9.7 节（剩余 7 分篇只读接口，UA=`NGA_WP_JW`）、9.8 节（P0 写操作闭环：关注/收藏夹/提醒/签到/黑名单）、9.9 节（复核修正：`folder=-1` 可用、opt=2 移默认标记、道具 use + 系统提醒 + 只买不用禁令）、9.10 节（多变头像 buff 取证：多条 buff 并存时页面显示记录 id 数值最大的那条）、9.11 节（P1 补测：stack 合并/拆分闭环、setSign 短文本闭环、userImage 上传参数形态、Referer 对 `func=item` 硬性前置、buy_and_use 售罄形态）、9.12 节（批次 A 复测与补全：blockConfigSet/setUcpBg 闭环 PASS、setCount 权限边界、buy_and_use 成功形态、setSign 复杂签名审核空窗）、9.13 节（批次 B：私信 `reply` 成功闭环、`new`/`add` 每日 1 新对话配额、`del_topic` 权限受限、`give` "不可赠与用户"三组合、remark 权限高于 Old God 组）、9.14 节（批次 C：`vote` 成功形态、`voteSettle` 双门槛受限、`report` 成功、`recommend` 版面级权限、`sendPost new` 形态（error.__MESSAGE + tid[2]）、发帖频率 39:/214s、错误 51 审核期、投注发帖权限受限）、9.15 节（批次 K：参考 Kotlin 80 方法对账——prepare 4 动作全覆盖、`topicKey` 有效契约、`__output=11` 支持集合（⚠️ FollowApi `list` 的 11 无效）、`/*$js$*/` 新响应形态、`types @Join` 确认）、9.16 节（批次 D 静态确认：`favorSync`/`blockSubForumList`/Notice `status` 三项官方 JS 零证据静态封存、`time_limit`=list 的 offset 参数、Mission `list` 实测参数指引 SIGN_IN+COUNTER）、9.17 节（批次 K 写操作：`signatureSet` Kotlin 形态 PASS、`agree`/`disagree`/`report` 的 `@Query`+raw 有效、通用规律「无 raw/__output 的 nuke.php 写请求返回 HTML 但可能已执行」、hidden 帖禁赞踩、改票禁止 `"你已经投过了"`）。
- 写操作实测范围（用户授权内）：`sendPost` reply/modify、`forum_favor2` add/del、`topic_favor_v2` add/del、`blockSubForum` add/del、`agree`/`disagree` toggle 闭环、`attachUpload`（含 attachDel 两种错误形态）、`follow`/`unfollow`（type=1/8 闭环）、`folderModify`（opt=2 移默认标记闭环；`folder=-1` 新建收藏夹可用，新夹直接成为默认夹）、`del_folder`（清理残留夹成功形态，9.9）、`noti set_post_tag` toggle、`checkInPost`（已签到错误形态，成功形态次日补测）、`blockAdd`/`blockDel` 黑名单闭环、`item use`（对人道具 arg=uid，成功 + 系统 0:11 提醒）、`item buy`（对 type=3 报"只能购买时当场使用"——只买不用禁令，证实需 `buy_and_use`）（全部可逆或已恢复原状态）。**P1 已完成**：`setSign`（9.11.2/9.12，复杂签名疑似审核空窗待网页复核）、`blockConfigSet`（9.12 闭环 PASS）、`setUcpBg`（9.12 闭环 PASS）、`stack` 合并/拆分（9.11.1/9.12）、`buy_and_use`（9.12 成功形态）、`setCount`（9.12 普通账号权限受限，接口不可用）。**P1 剩余**（待执行）：`userImage` upload/删除分支（需槽位空账号 + `img8.nga.cn` 网络可达）、checkInPost 成功形态（次日）、`vote` 改票语义（间隔过快频率限制待重试）。**P2 已实测（受限/错误形态，9.13/9.14）**：私信 `new`/`add`（每日 1 新对话配额，成功形态次日补测）、`del_topic`（普通账号权限不够）、`give`（"不可赠与用户"，bot/版主均为目标受限）、`remark`（Old God 组仍权限不够，疑似超管专属）、`leave_topic`（宽松语义）、`voteSettle`（需管理认证 admincheck + 投票截止，双门槛）、`recommend`（版面级权限，Old God 在 fid=650 仍被拒）、投注帖创建（Old God 无权 `"你没有权限发布投注"`）。**P2 已成功**：`report`（9.14 主账号举报 hidden 帖"操作成功"，工单产生）。**P2 剩余候选**（需额外授权）：旧版收藏接口。**P3 暂缓**：`NoticeApi.clear`、`MissionApi.check`、`ItemApi` create/code/storeSell/sell/unlock、`ForumApi.favorSync`（详见 `write-ops-test-plan.md` P3 节）。
- ~~环境无 YAML 解析器，`openapi.yaml` 未实测 `yaml.safe_load`~~。**已实测**：Node `yaml` v2.9.1 解析通过；修复了 22 处 flow mapping 内 `description` 值含未加引号 `[...]` 导致的解析错误（原静态检查遗漏）。16 个 operation、126 个 `x-variants` 无重复、全部 `$ref` 可解析。
- 各接口字段类型/枚举/错误码在对应接口文档中注明来源与验证状态；经实测确认的项已升级为 `[实测]`。
