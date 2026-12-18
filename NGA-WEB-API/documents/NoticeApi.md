# NoticeApi（提醒消息）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/NoticeApi.kt`（`NoticeApi.kt:26-92`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/common.js:275-276`、`notification.js:134-141,154-189,293-310`；`scripts.json` 中 `notification` 脚本入口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测（UA=`NGA_WP_JW`）**：只读 #1/#2（9.7 节）；#1 有提醒数据形态、#4 enable toggle（9.8 节）；#3 clear 未实测。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 查询提醒消息 `list` | GET | `/nuke.php` | `[权威]` + `[次要]` | 路径/参数已确认；输出模式两来源不同 |
| 2 | 提醒状态 `status` | GET | `/nuke.php` | `[次要]`（JS 未确认） | 待确认 |
| 3 | 清空提醒消息 `clear` | POST | `/nuke.php` | `[权威]` + `[次要]` | 未执行实测 |
| 4 | 设置单条回复提醒 `enable` | POST | `/nuke.php` | `[权威]` + `[次要]` | `no_hint=1/0` 已实测（9.8 节） |

公共鉴权：占位 Cookie 见 `00-conventions.md:31-44,173-176`。
错误形态：`__NUKE.doRequestIfErr` 先取 `error[1]` 再取 `error[0]`，无 `data` 时返回 `no data`（`lib.js:367-399`）；`notification.js:161-169,301-304` 均先调用该检查。

---

## 1. 查询提醒消息 `list` `[权威]` `[次要]`

**来源**：`[权威]` `notification.js:154-189`（`/nuke.php?__lib=noti&raw=3`，`__act=get_all`，`time_limit` 为 `'lastgettime'` 或 `1`）、`common.js:275-276`（`__lib=noti&__act=get_all`）；`[次要]` `NoticeApi.kt:33-43`。
**请求**：`GET /nuke.php?__lib=noti&__act=get_all`。
**`__output`**：`[权威]` JS 传 `raw=3`，未传 `__output`；`[次要]` Kotlin 显式 `__output=8`（`NoticeApi.kt:36`）。两者不同，官方契约值待确认；不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `noti` | — | 模块分发 | `[权威]` `notification.js:156`；`[次要]` `NoticeApi.kt:37` | 静态推导 |
| `__act` | string | 是 | query | `get_all` | — | 动作名 | `[权威]` `notification.js:157`；`[次要]` `NoticeApi.kt:38` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `notification.js:156` | 静态推导 |
| `time_limit` | long/string | 否 | query | `1`、`'lastgettime'`（JS）；Kotlin 默认 `0` | `[待确认]` | JS：主动打开传 `1`，自动弹出传 `'lastgettime'`；Kotlin 注释为“仅返回大于该时间戳的提醒” | `[权威]` `notification.js:158`；`[次要]` `NoticeApi.kt:42,30` | 静态推导；单位待确认 |
| `__output` | string/int | 否 | query | `8`（仅 Kotlin） | — | 官方 JS 未传 | `[次要]` `NoticeApi.kt:36` | 待确认 |

**请求示例（静态推导）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=noti&raw=3' \
  --get --data-urlencode '__act=get_all' --data-urlencode 'time_limit=1'
```
**响应结构示意（`[实测]` 2026-12-07：需带 `__output=8`）**：裸 GET（无 `__output`）返回**站点首页 HTML**；加 `__output=8` 后请求可达。空提醒时返回 `{ "data": { "0": "" }, "time": <ts> }`；有提醒时（9.8 节）**响应为裸 JS 对象字面量（键名无引号，非标准 JSON，`JSON.parse` 会失败）**：

```text
{"data":{"0":{"0":[{ 9: 1796632090, 0:1, 1:【已抹除】, 3:39841854, 6:【已抹除】, 7:【已抹除】, 10:1, 12:0, 2:"【已抹除】", 4:"UID:39841854", 5:"<主题标题>"}],"unread":1,"lasttime":1796632087}},"time":1796632093}
```

条目字段：`9` 时间戳、`0` 类型、`1` fid、`3` 被提醒人 uid、`6` tid、`7` pid、`2` 触发者用户名、`4` "UID:<uid>"、`5` 主题标题。**`get_all` 拉取后 `unread` 1→0、`lasttime` 更新**（已读确认；即 `time_limit='lastgettime'` 的服务端机制）。**第二类条目 `0:11` 系统消息**（9.9 节，道具使用触发）：`{"9":时间戳,"0":11,"1":0,"2":"#SYSTEM#","6":<数值>}`——无 fid/uid/标题字段，收件双方（被使用者与使用者）都收到；`unread` 观察到 256 值，非简单未读计数，语义待确认。

**分组结构（`[实测]` 2026-12-09，四账号）**：`data["0"]` 内的**数字键是分组位**，对应官方 JS `notification.js` 顶部的 `KEY`（`_BIT_REPLY=0` / `_BIT_MSG=1` / `_BIT_SYS=2`）：

| 分组键 | 语义 | 官方 JS 分组 |
|---|---|---|
| `"0"` | 回复 / 评论 / 提及 / 道具评价 | `TPL[_BIT_REPLY]` |
| `"1"` | 私信会话 | `TPL[_BIT_MSG]` |
| `"2"` | 系统（关键词监视 / IP 变化 / 点赞） | `TPL[_BIT_SYS]` |

每组值为条目数组；同一层还有 `unread`（数字）与 `lasttime`（数字）两个**非分组键**（客户端遍历时须按「值为数组」过滤，不能把这两个当分组）。实测 main 账号 `data["0"]` = `{"0":[3 条], "1":[15 条], "2":[1 条], "unread":0, "lasttime":...}`。**注意官方 JS 的分栏逻辑**（`notification.js:238`）：`tab = (k==1 && (x[0]==10||x[0]==11||x[0]==12)) ? 0 : k`——即**私信组（1）中的 10/11/12 三类会并入 tab 0 显示**，客户端若要还原官方三栏需照此规则。

**条目类型枚举（`[权威]` 官方 JS `notification.js:8-24` 的 `_TYPE_*`，本轮按实测条目逐条核对）**：

| 类型 | 含义 | 关键字段（实测） | 官方模板文案 |
|---|---|---|---|
| `1` | 回复主题 | `6`=tid、`7`=pid、`10`=楼层/页号、`5`=标题 | `X 回复了你的主题` |
| `2` | 回复楼层 | `6`=tid、`7`=pid、`8`=另一 pid、`10`=楼层 | `X 回复了你在…中的…` |
| `3` | 评论主题 | `6`=tid、`5`=标题 | `X 评论了你的主题` |
| `4` | 评论楼层 | `8`=被评论 pid | `X 评论了你在…中的…` |
| `5` / `6` | 关键词监视（主题/回复） | `5`=标题 | `…触发了关键词监视` |
| `7` / `8` | 提及（主题/回复） | `5`=标题 | `X 在主题…中提到了你` |
| `9` | IP 变化 | 无 | `你的帐号可能记录到新的 IP` |
| `10` | 新私信 | `1`=发起者 uid、`2`=发起者名、`6`=会话 id | `X 发起了新的 私信` |
| `11` | 私信回复 | 同上 | `X 回复了 私信` |
| `12` | 邀请入会话 | 同上 | `X 邀请了新用户加入 私信` |
| `13` / `14` | 举报（主题/回复） | `11`=原因文本、`13`=分类 | `X 举报了…` |
| `15` | **道具评价 / 帖子礼物** | `1`=赠送者 uid、`2`=赠送者名、`5`=标题、`6`=tid、`7`=**我的**楼层 pid | `X 评价了你在…中的…并使用了道具` |
| `16` | 关键词监视（fid 级） | `6`=fid | `FID:…中的发帖触发了关键词监视` |
| `17` | 点赞 / 支持反对 | `5`=标题、`6`=tid、`7`=**我的**楼层 pid | `你的主题…获得了支持或反对` |

**私信条目可直接用字段 6 当会话 id 跳转（`[权威]` + `[实测]` 2026-12-11）**：官方私信模板 `_M:'<a class="b" href="/nuke.php?func=message#mid={_ABOUT_ID}">对话</a>'`（`notification.js:90`）就是拿 `_ABOUT_ID` 拼 `#mid=`，而 `_ABOUT_ID:6`（同文件 `:32`），与上表 `10/11/12` 的「`6`=会话 id」完全一致。故客户端**无需额外请求**即可用 `mid = 字段 6` 直达会话页（本项目 `/messages?mid=`）。注意字段 6 在回复类/系统类里是 tid——**语义按分组位区分**，私信组（`"1"`）才当 mid 用。

**`#SYSTEM#` 系统私信同样直接用字段 6 当会话 id（`[实测]` 2026-12-18 真机）**：`2="#SYSTEM#"` 的私信类提醒（典型为 type `11`）字段 6 并非 0，而是系统会话的真实 `mid`——真机抓包样本 `{"0":11,"2":"#SYSTEM#","6":1231981,...}`，用 `mid=1231981` 可直接打开 `#SYSTEM#` 系统会话（会话列表 `from <= 0`，`mid=1231981`）。客户端按 `mid = 字段 6` 直达即可，无需先拉会话列表定位；`mid=0` 仍按缺省退回私信列表。

**type 17 的真实语义 = 「累积又获得了 10 个赞」（`[实测]` 2026-12-09，写操作闭环）**

官方文案「获得了支持或反对」**具有误导性**：服务端**每累计满 10 个赞**才推一条 type 17 通知，而非每次点赞都推。实测（`__lib=topic_recommend&__act=add&value=1`，见 `TopicReadApi.md` 点赞接口）：

| 楼层 | 点赞前赞数 `score` | 点赞后赞数 | 是否新增 type 17 通知 |
|---|---|---|---|
| `pid=884136912` | 9 | 10 | ✅ **新增 1 条** |
| `pid=890303056` | 11 | 12 | ❌ 不新增（仍为 2 条） |

响应形态：`{"data":{"0":"你对这个帖子表示支持","1":1,"2":4},"time":<ts>}`——`data[1]` 是赞数增量（`±1`），`data[2]` 是位标志（`4`=支持、`8`=反对；`1|2`=清除本地记录）。**客户端应把 type 17 呈现为「（累积又）获得了 10 个赞」，而非「获得了支持或反对」**——一条通知 = 10 个赞的累积量。

**type 17 不与踩合并计数（`[实测]` 2026-12-10，时间戳归属法复核）**：官方文案「支持或反对」暗示踩也参与触发，实验证伪合并计数。对同一作者的 9 赞楼层（`pid=876876507`，历史 type 17 为 0 条）：

| 时刻（东八区） | 操作 | 观察 |
|---|---|---|
| 2026-12-10 16:45:45 | 账号 C 点踩（`value=-1`） | score 9→8 |
| 2026-12-10 16:45:52 / 16:50:55 | 两次读通知（间隔 5 分钟） | **均无 type 17** |
| 2026-12-10 16:50:58 | 账号 B 点赞（`value=1`） | score 8→9（净） |
| 2026-12-10 16:51:15 | 第三次读通知（赞后约 10 秒） | **出现 type 17**：`field9=1796892658`（= 2026-12-10 16:50:58 东八区）、`field7=876876507` |

新增条目 `field9`（2026-12-10 16:50:58）距踩 313s、距赞约 1s → **时间戳唯一归属到赞**。踩存在 5 分钟且撤销前两次读取均无通知 → **踩不与赞合并计数**（9 赞 + 1 踩 = 合计 10 个「支持或反对」操作未触发），「或反对」文案的合并语义被证伪。

> **结论边界**：本实验仅证伪「合并计数」。「踩独立计数器累计满 10 是否触发」未能验证——每账号对同一楼层只能贡献 1 个踩（toggle），3 个账号上限 3 踩，阈值 10 不可达；间接途径（找 `score ≤ -10` 即约 0 赞 10 踩的现成楼层核对其作者通知）样本不可得，留待后续。

**附带发现（`[实测]` 2026-12-10）**：

1. **type 17 条目位于 `get_all` 响应的分组 `"2"`**（系统类：关键词监视 / IP 变化 / 点赞），不在分组 `"0"`——客户端解析必须覆盖全分组。
2. **分组值双形态**：`"2":[{条目…}]`（直接数组）与 `"0":{"0":{条目}}`（数字键包裹）并存，解析需兼容。
3. **`field10=0` 与「楼层所在页码」推测不符**：本次两楼分别在 1185/1253 页，`field10` 均为 0；2026-12-09 样本却有 `11301`——该字段语义存疑，不能当页码用。
4. **推送节流（旁证）**：另一 9 赞楼（`pid=863725097`）独立完成 9→10 赞后未产生第二条 type 17（距第一条触发约 2 分钟）——疑似作者/主题级节流（短时间内不重复推），节流参数未测。
5. 已发通知不随取消赞回滚：楼 X 赞/踩均 toggle 复原后，type 17 条目仍在通知列表。

**type 17 的主楼 / 楼层判据 = field 7（`_ABOUT_ID_2`）是否存在**（`[权威]` 官方 JS `notification.js:67-74` 的 `_TYPE_UPVOTE` 模板）：

```js
T[_TYPE_UPVOTE] = function(x){
    if(x[_ABOUT_ID_2]){                 // field 7 = pid 存在 → 被赞的是楼层
        x[_ABOUT_ID_3] = x[_ABOUT_ID_2]
        return '你在主题 {_R2} 中的 {_R} 获得了支持或反对 {_RNO}<br/>'
    }
    else
        return '你的主题 {_T} 获得了支持或反对 {_TNO}<br/>'   // field 7 缺失 → 被赞的是主楼
}
```

| 场景 | field 7 | field 10（页码） | 语义 | 客户端文案 |
|---|---|---|---|---|
| **楼层**被赞 | 有（该楼层 pid） | 该楼层所在页码 | 我在某主题里的**这个楼层**被赞 | 「你在主题《X》中的发言累积又获得了 10 个赞」 |
| **主楼**被赞 | 缺失 | `0` | 我发的**主题本身**被赞 | 「你的主题《X》累积又获得了 10 个赞」 |

实测佐证：main 的两条 type 17 均为楼层场景（`field7=890303056/field10=11301`、`field7=884136912/field10=0`）——注意**两条的 field7 都存在**，field10 的差异只反映楼层所在页码（该主题有 226012 楼）。主楼在 `read.php` 中 `pid=0`（实测 `tid=47928797` 首页首条 `pid=0 lou=0`），与楼层 pid 形态不同。

**⚠️ 主题未必是当前账号发的**：main 的两条 type 17 都指向 `tid=37938704`（作者 61051965 HetmesAskalana），main 只是该主题里的**回复者**。因此楼层场景**不能说「你的主题」**——官方文案「你在主题 X 中的 Y」正确地表达了「主题是别人的、被赞的是我的发言」这一关系。

**回复类条目的 pid 归属（`[实测]` 2026-12-09，用 `read.php?pid=<pid>` 逐个核对作者）**：

| 类型 | `7`（`_ABOUT_ID_2`） | `8`（`_ABOUT_ID_3`） |
|---|---|---|
| `1` 回复主题 | **对方**的回复楼层 pid | — |
| `2` 回复楼层 | **对方**的回复楼层 pid | **我**的被回复楼层 pid |
| `15` / `17` | **我**被评价/被赞的楼层 pid（`15` 恒有；`17` 缺失即主楼） | — |

实测样本：type 2 条目 `{"0":2,"1":67285828,"2":"虚_幻","3":39841854,"6":48061168,"7":890243880,"8":890234408}` → `pid=890243880` 作者为 **672828 虚_幻（对方）**，`pid=890234408` 作者为 **39841854 左牵黄右擒苍（我）**。因此客户端可据此给出「查看对方回复」（`7`）与「查看我的回复」（`8`）两个跳转目标。

**帖子礼物实测闭环（`[实测]` 2026-12-09）**：用**赠送方**账号向 `pid=890303056`（tid=37938704，作者为收礼方）赠送帖子礼物后，**收礼方**账号的 `get_all` 分组 `"0"` 中立即出现一条 `0:15` 条目，字段为 `{"9":<ts>,"0":15,"1":25020670,"2":"银之石","3":39841854,"5":"<主题标题>","6":37938704,"7":890303056,"10":11301}`——即 `1`/`2` 为**赠送者** uid/名，`3` 为**收礼方** uid，`6`/`7` 为被赠帖的 tid/pid。**因此 `0:15` 同时是「帖子礼物」与「道具评价」的载体类型**，客户端可据此把该类条目呈现为「XX 送了你一个道具（帖子礼物）」。赠送请求契约见 `ItemApi.md` §15。

**`time_limit` 不产生增量过滤（`[实测]` 2026-12-09）**：`time_limit=lastgettime` 与 `time_limit=1` **返回完全相同的条目集合**（各账号实测均为 `0:3 + 1:15 + 2:1`），且 `lasttime` 每次都被刷新为当前时间戳——**服务端并未按 `lastgettime` 过滤**（该参数在官方 JS 中用于「自动弹窗」场景，但服务端行为是全量返回 + 刷新时间戳）。**因此客户端不能用 `time_limit=lastgettime` 做增量拉取，「未读」判定必须由客户端本地承担**（服务端 `unread` 拉取即归零）。

**错误**：`error` 或无 `data` 时 `doRequestIfErr` 返回提示；JS 在主动打开且无数据时 `alert('收件箱中没有信息')`（`notification.js:166-169`）。

---

## 2. 提醒状态 `status` `[次要]` `[待确认]`

**来源**：`[次要]` `NoticeApi.kt:49-58`（`__lib=noti&__act=if&__output=8`）。在 `NGA-OFFICIAL-JS/data/*.js` 中未发现 `__act=if` 调用；该接口不可写成已确认官方契约。
**请求**：`GET /nuke.php?__lib=noti&__act=if&__output=8`（Kotlin 形态）。
**`__output`**：`[次要]` Kotlin 显式 `8`；官方 JS 未确认，待确认。不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `noti` | — | 模块分发 | `[次要]` `NoticeApi.kt:53` | 待确认 |
| `__act` | string | 是 | query | `if` | — | Kotlin 注释为“当前登录用户提醒信息状态”，JS 未确认 | `[次要]` `NoticeApi.kt:54,46` | 待确认 |
| `__output` | string/int | 是 | query | `8` | — | Kotlin 显式指定 | `[次要]` `NoticeApi.kt:52` | 待确认 |

**请求示例（Kotlin 形态，静态推导，未执行实测）**：
```bash
curl -sS \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=noti&__act=if&__output=8'
```
**响应结构示意（`[实测]` 2026-12-07：成功，但语义存疑）**：`__output=8` 返回 `{ "data": { "0": { "0": 0, "1": 0, "2": 0, "3": 0, "4": 0 } }, "time": <ts> }`——数字键 `0`–`4` 五个计数器，与 Kotlin `NoticeStatus.kt:7-38` 的数字键解析吻合。**注意（9.8 节）：五计数器全 0 与 get_all `unread:1` 并存**——if 的计数语义与未读提醒数不同（可能为延迟同步或其他分类计数），不能作为未读数依据。
**错误**：Kotlin 使用通用 `NgaResponse`；官方 JS 无对应处理分支，错误形态待确认。

---

## 3. 清空提醒消息 `clear` `[权威]` `[次要]`

**来源**：`[权威]` `notification.js:293-310`（`/nuke.php?__lib=noti&raw=3`，`__act=del`）；`[次要]` `NoticeApi.kt:64-71`。
**请求**：`POST /nuke.php?__lib=noti&__act=del`（JS 将 `__act` 放 POST 表单；Kotlin 用 `@StaticQuery` 放 query）。
**`__output`**：JS 未传（URL 含 `raw=3`）；Kotlin 拦截器补 `11`。官方契约值待确认；不默认 11。**未执行实测**。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `noti` | — | 模块分发 | `[权威]` `notification.js:298`；`[次要]` `NoticeApi.kt:67` | 静态推导 |
| `__act` | string | 是 | body（JS）/query（Kotlin） | `del` | — | 动作名 | `[权威]` `notification.js:299`；`[次要]` `NoticeApi.kt:68` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | JS 旧式输出参数 | `[权威]` `notification.js:298` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=noti&raw=3' \
  --data-urlencode '__act=del'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 只在 `doRequestIfErr` 通过时返回 `true`；Kotlin 声明 `NgaResponse<List<String>>`（`NoticeApi.kt:71`）。
**错误**：`error` / 无 `data` 按 `lib.js:367-399` 处理；JS 在错误时直接 `return`，不执行 `closeBox()`（`notification.js:301-305`）。

**客户端使用形态（2026-12-09，`00-conventions.md` 9.24 节）**：NGA-WEB-VITE 的「设置 → 行为 → 清空提醒消息方式」提供两个取值——
- **只清本地**（默认）：**不调用**本接口；客户端记录"当前已有消息的最大时间戳"（field `9`）作为水位，后续拉取到的消息按 `time > 水位` 过滤
  （服务端 `get_all` 恒返回全量，无服务端增量/删除能力，故过滤只能在客户端做）；
- **清空远程**：在本地清空之上**调用**本接口（`__lib=noti&__act=del`，客户端走 `__output=8`），**不可逆**。

因本接口的成功响应形态与副作用**仍未实测（P3）**，客户端只按"发请求 + 报错透传"处理，不以响应内容判定服务端是否真的清空。

---

## 4. 设置单条回复提醒 `enable` `[权威]` `[次要]`

**来源**：`[权威]` `notification.js:134-141`（`__lib=noti&__act=set_post_tag&__output=3`）；`[次要]` `NoticeApi.kt:80-91`。
**请求**：`POST /nuke.php?__lib=noti&__act=set_post_tag&__output=3`；JS 参数走 POST 表单，Kotlin `@Query` 放 query。
**`__output`**：`[权威]` JS 显式 `3`；Kotlin 拦截器补 `11`。官方契约值 `3`（JS 调用点）已确认；`[实测]` `__output=3` 有效（9.8 节）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `__lib` | string | 是 | query | `noti` | — | 模块分发 | `[权威]` `notification.js:136`；`[次要]` `NoticeApi.kt:83` | 静态推导 |
| `__act` | string | 是 | query | `set_post_tag` | — | 动作名 | `[权威]` `notification.js:136`；`[次要]` `NoticeApi.kt:84` | 静态推导 |
| `__output` | string/int | 否 | query | `3` | — | JS 显式指定；Kotlin 未指定 | `[权威]` `notification.js:136` | 静态推导 |
| `no_hint` | int | 是 | body（JS）/query（Kotlin） | `0` 开启提醒，`1` 关闭提醒 | — | Kotlin 注释与 `ReplyStatus.NO_HINT`（bit 6）对应 | `[权威]` `notification.js:137`；`[次要]` `NoticeApi.kt:88,75`、`ReplyStatus.kt:49` | 静态推导 |
| `tid` | long | 是 | body（JS）/query（Kotlin） | 主题 ID | — | JS 使用 `tid|0` | `[权威]` `notification.js:138`；`[次要]` `NoticeApi.kt:89` | 静态推导 |
| `pid` | long | 否 | body（JS）/query（Kotlin） | 回复 ID；主楼留空或 `0` | — | JS 使用 `pid|0` | `[权威]` `notification.js:139`；`[次要]` `NoticeApi.kt:90,77` | 静态推导 |

**请求示例（JS 形态；`[实测]` 2026-12-07 toggle 成功）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?__lib=noti&__act=set_post_tag&__output=3' \
  --data-urlencode 'no_hint=1' \
  --data-urlencode 'tid=<TID>' \
  --data-urlencode 'pid=<PID>'
```
**响应结构示意（`[实测]` 2026-12-07）**：`no_hint=1`（关闭）与 `no_hint=0`（开启）均返回 `data[0]="操作成功"`（script 包裹），与 Kotlin `NgaResponse<List<String>>`（`NoticeApi.kt:91`）吻合。JS 未读取具体字段，仅处理错误。

**状态回读（`[实测]` 2026-12-10，补充）**：**没有 `get_post_tag` 这个动作**——`__lib=noti&__act=get_post_tag` 直接返回 `{"error":{"0":"ACTION NOT FOUND __act_get_post_tag lib_noti"}}`。当前状态从**帖子自身的 `type` 位 6**（官方 `postfunc.postBit._POST_IF_NO_HINT = 64`）读：对同一楼 `pid=890499861` 实测

| 操作 | `read.php?pid=890499861&__output=8` 的 `__R[0].type` | 位 6 |
|---|---|---|
| 初始（提醒开） | `8192`（=bit13 有附件） | 0 |
| `set_post_tag no_hint=1` 后 1.5s | `8256`（8192+64） | 1 |
| `set_post_tag no_hint=0` 后 1.5s | `8192` | 0 |

即 toggle 结果**服务端持久化且可从 `type` 位 6 读回**，客户端不必再靠本地记忆判断当前是「关闭提醒」还是「开启提醒」。注意 `type` 是多种状态位的组合值（同一楼还有 bit5 被举报、bit13 有附件等），判断时必须按位与 `64`，不能比较等值。
**错误**：`error` / 无 `data` 按 `lib.js:367-399`；JS `setNoti` 调用点无自定义错误展示（`notification.js:134-141`）。

---

## 待确认项

1. ~~`__act=if` 仅见 Kotlin，官方 JS 未发现；`status` 接口真实性、字段名与 `__output=8` 均待确认。~~ **`[静态确认]`（9.16 节，2026-12-08）**：官方 JS `notice` 模块**零调用**（实际在用的是 `noti` 模块），且 Kotlin `status()` 标注 `@Deprecated("不推荐使用, 直接使用list查询")`——官方 JS 零证据 + Kotlin 自身已废弃，**静态结项不测**。
2. ~~`time_limit` 的单位与取值范围：JS 使用 `1` / `'lastgettime'`，Kotlin 使用 `Long` 且默认 `0`；二者是否兼容待确认。~~ **`[静态确认]`（9.16 节）**：Kotlin 中 `time_limit` 是 **`list` 的 offset 偏移量参数**（`list(@Query("time_limit") offset: Long = 0)`，翻页偏移语义），非 `status` 专属——`noti list` 的 `time_limit=0` 取最新，正值向后偏移。
3. `raw=3` 与 `__output=3/8` 的服务端解析差异；本文不把 `raw=3` 等价为 `__output=11`。
4. ~~`clear`、`enable` 两个写操作未执行实测，成功响应与业务错误码未验证。~~ `[实测]`（9.8 节）`enable`（`set_post_tag` + `no_hint` toggle）已闭环成功；`clear` 维持 **P3 不测**（不可逆清空全部提醒）——客户端默认「只清本地」，仅在用户显式选「清空远程」时才调用（见 §3 客户端使用形态、`00-conventions.md` 9.24 节）。
5. Kotlin `NoticeApi.kt:57` 标记 `status` 为 `@Deprecated`，但官方 JS 无对应实现；废弃状态是否源自服务端变化待确认。
