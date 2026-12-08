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
**响应结构示意（`[实测]` 2026-12-07）**：`no_hint=1`（关闭）与 `no_hint=0`（开启）均返回 `data[0]="操作成功"`（script 包裹），与 Kotlin `NgaResponse<List<String>>`（`NoticeApi.kt:91`）吻合。无独立查询接口，无法读回状态——服务端是否持久化 toggle 结果未验证。JS 未读取具体字段，仅处理错误。
**错误**：`error` / 无 `data` 按 `lib.js:367-399`；JS `setNoti` 调用点无自定义错误展示（`notification.js:134-141`）。

---

## 待确认项

1. ~~`__act=if` 仅见 Kotlin，官方 JS 未发现；`status` 接口真实性、字段名与 `__output=8` 均待确认。~~ **`[静态确认]`（9.16 节，2026-12-08）**：官方 JS `notice` 模块**零调用**（实际在用的是 `noti` 模块），且 Kotlin `status()` 标注 `@Deprecated("不推荐使用, 直接使用list查询")`——官方 JS 零证据 + Kotlin 自身已废弃，**静态结项不测**。
2. ~~`time_limit` 的单位与取值范围：JS 使用 `1` / `'lastgettime'`，Kotlin 使用 `Long` 且默认 `0`；二者是否兼容待确认。~~ **`[静态确认]`（9.16 节）**：Kotlin 中 `time_limit` 是 **`list` 的 offset 偏移量参数**（`list(@Query("time_limit") offset: Long = 0)`，翻页偏移语义），非 `status` 专属——`noti list` 的 `time_limit=0` 取最新，正值向后偏移。
3. `raw=3` 与 `__output=3/8` 的服务端解析差异；本文不把 `raw=3` 等价为 `__output=11`。
4. ~~`clear`、`enable` 两个写操作未执行实测，成功响应与业务错误码未验证。~~ `[实测]`（9.8 节）`enable`（`set_post_tag` + `no_hint` toggle）已闭环成功；`clear` 维持 **P3 不测**（不可逆清空全部提醒）。
5. Kotlin `NoticeApi.kt:57` 标记 `status` 为 `@Deprecated`，但官方 JS 无对应实现；废弃状态是否源自服务端变化待确认。
