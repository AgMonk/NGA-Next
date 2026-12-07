# NGA-WEB-API 接口文档

> 状态：索引初稿（当前仅创建 README，接口分篇尚未写入）
> 文档版本：v0.1-README-only
> 快照日期：2026-12-07
> 代码基线：`NGA-Next` main @ `e496bba`

## 1. 目标与范围

本文档用于沉淀 NGA Web 端 PHP 接口的调用契约，覆盖请求路径、参数、鉴权、响应结构、错误码和调用示例。

文档只描述**可观察接口行为**，不修改任何服务端实现。无法从来源确认的字段、枚举或错误码会显式标记为「待确认」，不填写推测默认值。

## 2. 来源优先级

1. **权威参考**：`../NGA-OFFICIAL-JS/data/*.js` 及 `../NGA-OFFICIAL-JS/scripts.json`
   - 以官方前端脚本中的实际请求路径、参数拼接和响应处理为准。
2. **次要参考**：`D:/work/source/kotlin/nga-web-api`
   - 用于补全字段类型、响应模型、枚举语义和接口分组；与官方 JS 冲突时，不作为最终依据。
3. **只读实测**：可在本地使用 Cookie 发起只读请求，用于核对静态推导结果。

来源冲突不擅自择一，统一登记到 `implementation-differences.md`（待创建）。

## 3. 计划文件结构

| 文件 | 内容 | 状态 |
|---|---|---|
| `README.md` | 本文档：范围、来源、索引、约定 | 已创建 |
| `00-conventions.md` | Host、Cookie、公共参数、分页、错误码、响应形态 | 已创建 |
| `AccountApi.md` | 账号相关接口 | 待编写 |
| `FavorApi.md` | 收藏相关接口 | 待编写 |
| `FollowApi.md` | 关注相关接口 | 待编写 |
| `ForumApi.md` | 版面相关接口 | 待编写 |
| `ItemApi.md` | 道具/物品相关接口 | 待编写 |
| `MessageApi.md` | 短消息相关接口 | 待编写 |
| `MissionApi.md` | 任务相关接口 | 待编写 |
| `NoticeApi.md` | 通知相关接口 | 待编写 |
| `PostApi.md` | 发帖/回复相关接口 | 待编写 |
| `ResourceApi.md` | 静态资源/表情/BBCode 资源接口 | 待编写 |
| `TopicListApi.md` | 主题列表接口 | 待编写 |
| `TopicReadApi.md` | 主题阅读/回复列表接口 | 待编写 |
| `UserApi.md` | 用户信息相关接口 | 待编写 |
| `implementation-differences.md` | 官方 JS 与 Kotlin 实现的差异清单 | 待编写 |
| `openapi.yaml` | 聚合可机读契约 | 待编写 |

文件分组沿用 Kotlin 实现的 13 个 `*Api.kt`，便于逐文件追溯。Kotlin 侧共观察到 80 个 `@GET/@POST` 方法，最终文档中的接口数量以官方 JS 可确认范围为准。

## 4. 全局约定（将在 `00-conventions.md` 展开）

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

Cookie 来源：主仓库根目录下的 `cookies.txt`（从本 worktree 看为 `../NGA-Next/cookies.txt`）。

> `cookies.txt` 仅用于本地只读测试，已通过本地 Git exclude 排除，不纳入版本控制；禁止将其中内容复制到任何文档、示例、提交或日志中。

## 6. 当前未验证项

- 本次仅完成 worktree 创建和 README 写入，**尚未执行任何线上请求**。
- 接口分篇、`openapi.yaml`、差异清单均待后续编写。
- 所有字段类型/枚举/错误码在对应接口文档中注明来源与验证状态。
