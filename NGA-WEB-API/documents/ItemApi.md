# ItemApi（道具/物品）

> 对应 Kotlin 文件：`D:/work/source/kotlin/nga-web-api/src/main/kotlin/com/gin/nga/api/ItemApi.kt`（`ItemApi.kt:28-118`）
> 主要官方 JS 来源：`NGA-OFFICIAL-JS/data/userItem.js:751-798,803-932,960-978,1023-1110`；`NGA-OFFICIAL-JS/data/admin.js:540-558`；`NGA-OFFICIAL-JS/data/common.js:55-68,527`；`NGA-OFFICIAL-JS/data/lib.js:1182,1235-1251`；`NGA-OFFICIAL-JS/scripts.json:16,20`。已检查 `armory.js`、`aipi.js`、`bbscodeSpec.js`、`notification.js`、`ucp.js`，其中 `armory.js` 为外部游戏 API，`bbscodeSpec.js` 的游戏数据库物品链接不属于本组 NGA 道具接口。
> 来源标记：`[权威]` 官方 JS；`[次要]` Kotlin；`[实测]` 本地只读请求；`[待确认]` 证据不足。**2026-12-07 已实测只读接口（#1/#2/#3，UA=`NGA_WP_JW`）；#6/#10 实测报"权限不够"**（管理接口）；**#5 use 已实测**（9.9 节，对人道具 arg=uid 确认，成功后双方均收到 0:11 系统消息）；**#4 buy 对 type=3 报"只能购买时当场使用"**（9.9 节，只买不用禁令证实，须 `buy_and_use`）；**#15 buy_and_use 对在售低价值商品（price=10330）亦报"暂停销售 等待补货"**（9.11 节，server 端状态无法通过客户端 API 预判）；**#12 stack + split 闭环已实测**（9.11 节，`count=0` 合并同类、`count=k` 拆出 k 张 count=1，同类守恒）；其余写操作（#7/#8/#9/#11/#13/#14/#16）未执行实测。**重要：所有 `func=item` 接口必须带 `Referer: https://bbs.nga.cn/` 头**（9.11 发现，不带 Referer 全"请求错误"）。
> 所有 `func=item` 接口在官方 JS 中由 `userItem._get` 统一构造：`POST /nuke.php?func=item&act=<ACT>&raw=3`，业务参数放表单；Kotlin 多使用 `@POST(nuke.php)` 且把参数放 query（`ItemApi.kt:34-117`）。方法位置差异见各接口。

## 接口清单

| # | 接口 | 方法 | 路径 | 来源 | 契约状态 |
|---:|---|---|---|---|---|
| 1 | 道具类型信息 `info` | GET/POST | `/nuke.php` | `[权威]` + `[次要]` | `__output` 与 `types` 格式两来源不同 |
| 2 | 商店道具列表 `store` | POST | `/nuke.php` | `[权威]` + `[次要]` | `actDscp` 仅 JS 传入 |
| 3 | 库存道具列表 `inventory` | POST | `/nuke.php` | `[权威]` + `[次要]` | `actDscp` 仅 JS 传入 |
| 4 | 购买道具 `buy` | POST | `/nuke.php` | `[权威]` + `[次要]` | `[实测]`（9.9）对 type=3（对人）报"只能购买时当场使用"——只买不用禁令证实；对 type=1/2 等低价值道具 P1 小额补测 |
| 5 | 使用道具 `use` | POST | `/nuke.php` | `[权威]` + `[次要]` | `[实测]`（9.9）对人道具 arg=uid，成功后双方均收到 0:11 系统消息 |
| 6 | 商店列表（旧式）`storeList` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导 |
| 7 | 创建道具 `create` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖） | 写操作，未执行实测 |
| 8 | 兑换码操作 `code` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖） | 写操作，未执行实测 |
| 9 | 挂售道具 `storeSell` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖） | 写操作，未执行实测 |
| 10 | 道具类型列表 `listType` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 静态推导 |
| 11 | 设置堆叠数量 `setCount` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | 写操作，未执行实测 |
| 12 | 堆叠/拆分 `stack` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖） | 写操作，未执行实测 |
| 13 | 出售道具 `sell` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖） | 写操作，未执行实测 |
| 14 | 赠送道具 `give` | POST | `/nuke.php` | `[权威]`（Kotlin 未覆盖） | bot 库存为空，未发起 |
| 15 | 购买并使用 `buyAndUse` | POST | `/nuke.php` | `[权威]`（Kotlin 以 `use`+`type` 覆盖） | `[实测]`（9.10）对在售"变叔叔术"报"暂停销售 等待补货"；换在售商品可绕过只买不用禁令，P1 继续补测 |
| 16 | 解锁库存 `unlock` | POST | `/nuke.php` | `[权威]`（Kotlin 已覆盖：ItemApi.unlock） | 写操作，未执行实测 |

---

## 1. 道具类型信息 `info` `[权威]` `[次要]`

**来源**：`[权威]` `admin.js:549-556`（`{u:'/nuke.php?func=item&act=info&raw=3',a:{types:'<TYPE>,<SUB_TYPE>'}}`）、`userItem.js:965-977`（`_get('info',{type,sub_type})`）、`userItem.js:1091-1100`（`/nuke.php?func=item&raw=1&act=info&type=<TYPE>&sub_type=<SUB_TYPE>`）；`[次要]` `ItemApi.kt:34-42`（`@GET(nuke.php)`，`__output=8&func=item&act=info&types=<JOINED_LIST>`）。
**请求**：`[权威]` 两种形态并存：① `POST /nuke.php?func=item&act=info&raw=3`，表单 `types=<TYPE>,<SUB_TYPE>`；② `POST /nuke.php?func=item&act=info&raw=3`，表单 `type/sub_type`；另有 `raw=1` 的脚本加载形态。`[次要]` Kotlin 为 GET，参数 `types` 为 `@Join` 列表。
**`__output`**：JS 未传 `__output`（传 `raw=3` 或 `raw=1`）；Kotlin 固定 `8`。官方契约值待确认，不默认 11。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `admin.js:550`；`[次要]` `ItemApi.kt:38` | 静态推导 |
| `act` | string | 是 | query | `info` | — | 动作名 | `[权威]` `admin.js:550`；`[次要]` `ItemApi.kt:39` | 静态推导 |
| `raw` | int | 否 | query | `3`（请求）、`1`（脚本缓存加载） | — | 旧式输出参数 | `[权威]` `admin.js:550`、`userItem.js:1091` | 待确认 |
| `types` | string/list | 否（形态① / Kotlin） | body（JS）/query（Kotlin） | `<TYPE>,<SUB_TYPE>` 成对循环 | — | `@Join` 分隔符未在 Kotlin 依赖中确认；官方 JS 示例为逗号 | `[权威]` `admin.js:550`；`[次要]` `ItemApi.kt:42` | 分隔符待确认 |
| `type` | int | 否（形态②） | body | `ItemType.id`：`1` 激活码、`2` 徽章、`3` 对人、`4` 未知、`5` 对贴 | — | JS 的 `info(type,sub_type)` | `[权威]` `userItem.js:965,970-972`；`[次要]` `ItemType.kt:10-18` | 静态推导 |
| `sub_type` | int | 否（形态②） | body | 子类型 ID；JS 缺省补 `0` | — | 徽章子类型来自用户信息或主题响应 | `[权威]` `userItem.js:968,972`；`[次要]` `BaseUserInfo.kt:52-58` | 静态推导 |
| `__output` | string/int | 否（仅 Kotlin 显式） | query | `8` | — | 与 `raw` 关系待确认 | `[次要]` `ItemApi.kt:37` | 待确认 |

**请求示例（静态推导，未执行实测；官方 JS 形态①）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'types=<TYPE>,<SUB_TYPE>' \
  'https://bbs.nga.cn/nuke.php?func=item&act=info&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：`types=1,1` 返回 `{ "data": { "0": { "1_1": { "name": "激活码/推荐码", "icon": "1_1.gif", "dscp": "使用后账号可不受注册时间/发帖总数限制" } } }, "time": <ts> }`——键为 `<type>_<sub_type>` 格式，与 Kotlin `SingleData<LinkedHashMap<String, ItemTypeInfo>>`（`ItemApi.kt:42`）解析约定吻合；`ItemTypeInfo.kt:17-36` 别名为 `icon/0`、`name/1`、`dscp/2`、`permission_buy_store`。JS 读取 `r.data[0]` 或 `r.data`（`userItem.js:1099`），未逐字段校验。

**`types` 参数格式（`[实测]` 2026-12-09）**：必须**成对逗号分隔** `<type>,<sub_type>[,<type>,<sub_type>...]`。实测 `types=2,260,2,423` 返回 `{"2_260":{...},"2_423":{...}}` 两个条目；`types=2,260,423`（奇数个）报 `{"0":"参数错误"}`。即多个道具需重复 type，而非只列 sub_type。（`ItemApi.md` 此前记「Kotlin `@Join` 分隔符未确认」——**分隔符为逗号已确认**。）

**输出形态（`[实测]` 2026-12-09）**：`__output=8` 返回**纯 JSON**（`text/javascript; charset=GBK`），可直接 `JSON.parse`；`__output=11` 返回 `data` 为数组且元素带 `/*$js$*/` 前缀的字符串（**不可直接当 JSON 用**）；`raw=3` 返回 HTML 包裹 `window.script_muti_get_var_store=...`。客户端推荐 `__output=8`。

**徽章元信息（`[实测]` 2026-12-09）**：`types=2,<subType>` 取徽章（type=2）元信息，实测 `2_260` → `{name:"一周年", dscp:"徽章注释: 连续签到一年", icon:"260.gif", permission_buy_store:"用户组为\`Titan\`"}`。`dscp` 带「徽章注释: 」前缀（前端展示可剥离）；`icon` 为**文件名**（`260.gif`），实际路径为 `img4.nga.cn/ngabbs/medal/260.gif`（徽章在 `medal/` 目录，非徽章道具在 `nga_classic/items/`，与 `ts-nga-local/src/network/types/Item.ts` `buildItemTypeInfo` 的目录规则一致）。徽章 ID 来源见 `UserApi.md` §3 的 `medal` 字段。
**错误**：`userItem._get` 检查 `r.error`；带 `renewTime` 时按 `now` 延迟重试（`userItem.js:778-784`），否则展示错误（`lib.js:367-399`）。

---

## 2. 商店道具列表 `store` `[权威]` `[次要]`

**来源**：`[权威]` `userItem.js:926-933`（`store(page,type,sub_type)` → `_list('store',arg)`，`arg.actDscp='buy'`）、`userItem.js:751-768`（统一 `_get`）；`[次要]` `ItemApi.kt:50-62`（`@POST`，`__output=8&func=item&act=store`，`type/page/sub_type` query）。
**请求**：`POST /nuke.php?func=item&act=store&raw=3`，表单 `type/sub_type/page/actDscp=buy`（JS）；Kotlin 把 `type/page/sub_type` 放 query 且不传 `actDscp`。
**`__output`**：JS 未传；Kotlin 固定 `8`。官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768`；`[次要]` `ItemApi.kt:54` | 静态推导 |
| `act` | string | 是 | query | `store` | — | 动作名 | `[权威]` `userItem.js:932`；`[次要]` `ItemApi.kt:55` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `type` | int | 否 | body（JS）/query（Kotlin） | `ItemType.id`（见第 1 节） | — | JS 仅真值时加入 | `[权威]` `userItem.js:928`；`[次要]` `ItemApi.kt:59` | 静态推导 |
| `sub_type` | int/list | 否 | body（JS）/query（Kotlin） | 子类型 ID；Kotlin 为 `@Join` 列表 | — | JS 传单个值 | `[权威]` `userItem.js:929`；`[次要]` `ItemApi.kt:61` | 列表格式待确认 |
| `page` | int | 否 | body（JS）/query（Kotlin） | 正整数 | 页 | JS 仅真值时加入 | `[权威]` `userItem.js:930`；`[次要]` `ItemApi.kt:60` | 静态推导 |
| `actDscp` | string | 否（仅 JS） | body | `buy` | — | 语义待确认 | `[权威]` `userItem.js:931` | 待确认 |
| `__output` | string/int | 否（仅 Kotlin 显式） | query | `8` | — | 与 `raw` 关系待确认 | `[次要]` `ItemApi.kt:53` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'type=<ITEM_TYPE_ID>' \
  --data-urlencode 'sub_type=<SUB_TYPE_ID>' \
  --data-urlencode 'page=1' \
  --data-urlencode 'actDscp=buy' \
  'https://bbs.nga.cn/nuke.php?func=item&act=store&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：`page=1&actDscp=buy` 返回商店道具列表（`data["0"]` 数字键对象，每项实测字段 `id/t_index/uid/count/price/time/trade_bit/bit/type/sub_type`）。JS `_list` 读取 `itemInfo`、`currentPage`、`morePage`（`userItem.js:1037-1044,1052-1056`）；Kotlin `ItemDataDeserializer.kt:30-57` 映射为 `ItemData`，`price` 除以 1000 填充 `money`（第 45-48 行）。`ItemInfo.kt:20-74` 给出同名字段别名。

**帖子礼物（对贴道具 type=5）的商店查询（`[实测]` 2026-12-09）**：官方 JS `read.js` 的「送礼物」按钮走 `commonui.atItemBuyUse(e, tid, pid)` → `_ITEM.storeBuyAndUse(1, 5, subTypes, useArg, title)`（`userItem.js:936-946`），即在 `act=store` 请求中额外带 **`useArg`** 表单字段：

| 名称 | 类型 | 必填 | 位置 | 说明 | 验证状态 |
|---|---|---|---|---|---|
| `useArg` | string | 是（帖子礼物场景） | body | **`<tid>\t<pid>\t0`**（tab 分隔，末位为 recommend 值） | `[实测]` 2026-12-09 |
| `type` | int | 是 | body | `5`（对贴） | `[实测]` |
| `sub_type` | string | 是 | body | 礼物子类型集合，实测用 `9,10,11,12,13,14,15,16,17,18,19,20`（官方 JS `read.js` 的「礼物类」分组） | `[实测]` |
| `actDscp` | string | 否 | body | 实测 `buyanduse` 与中文标题均可（服务端不校验） | `[实测]` |

实测 `type=5&sub_type=9..20&useArg=37938704\t890303056\t0&actDscp=buyanduse` 返回 9 个可售礼物条目（`id/t_index/uid/count/price/time/trade_bit/bit/type/sub_type` + `itemInfo`）：

| 商店条目 id | type/sub_type | 名称 | `price`（1/1000 铜币） | 显示价 `floor(price/1000)` | `trade_bit` |
|---|---|---|---|---|---|
| 1352607 | 5/20 | 红包 | 10330 | 10 | 1 |
| 79513 | 5/17 | 祖传DNA | 10247 | 10 | 1 |
| 79512 | 5/16 | 祝福 | 10247 | 10 | 1 |
| 79511 | 5/15 | 张嘴吃药 | 10247 | 10 | 1 |
| 79510 | 5/14 | 求交往 | 10247 | 10 | 1 |
| 79509 | 5/13 | 给跪 | 10247 | 10 | 1 |
| 79508 | 5/12 | 肥皂 | 10247 | 10 | 1 |
| 79507 | 5/11 | 查水表 | 10247 | 10 | 1 |
| 79506 | 5/10 | 便当 | 10248 | 10 | 1 |

**价格单位**：`price` 为 1/1000 铜币（官方 `_get_price` = `floor(price/1000)`，`userItem.js:1085-1087`），显示 10 即 10 铜币。`trade_bit&1` 表示该商品以 **N 币**计价（`userItem.js:227-228`：`(d.trade_bit&1) ? price+'N' : price/10000+'G'`）——**与 `ucp userinfo` 的 `money` 字段（铜币）不是同一货币**，详见 `UserApi.md` §3。

**`[实测]` 2026-12-10（账号 uid=993945）**：全量 `page=1&actDscp=buy` 返回 **51 条**，`currentPage=1`、`morePage=1`（第 2 页同样 51 条且 `morePage=1`，第 3 页 44 条后 `morePage` 缺省）；每项字段与 2026-12-07 一致。**`type` 过滤服务端生效且单页即可拿全**：`type=1`（激活码）1 条、`type=2`（徽章）51 条（`morePage=1`）、`type=3`（对人）13 条、`type=5`（对贴）11 条，后三者均**无 `morePage`**；`type=4` 无用例、全量为 0 条。**商店条目的 `bit` 不含 `if_buy`**（徽章 `1543`、对人 `13447`、对贴 `9398`），不能拿来判断能否购买 —— 可买性由大类与 `if_buy_and_use_only` 决定（徽章/激活码 `buy`，对人/对贴 `buy_and_use`）。礼物类（5/10…5/20）**全部 `trade_bit=1`（N 币）**。
**返回的 `id` 是「商店条目 ID」**（≠ 道具类型 ID），必须原样作为 `buy_and_use` 的 `id` 入参。
**错误**：`userItem.js:778-784` 的 `renewTime` 重试与 `error` 展示；通用规则 `lib.js:367-399`。

**帖子已收礼物的展示字段（`[权威]` 官方 JS + Kotlin 模型，2026-12-10，未取到实测快照）**：主题详情要显示「某楼收到了哪些道具」，数据不在道具接口里，而在 `read.php` 的楼层对象上：

| 形态 | 字段 | 值 | 说明 |
|---|---|---|---|
| JSON（`__output=8`） | 回复对象根部 `"14"` | `{"<sub_type>": <数量>}`，也兼容 `[{"id","count"}]` | Kotlin `ReplyInfo` 的 `@JsonAlias("14")` + `GiftDeserializer` |
| JSON（主楼） | `__T.post_misc_var["14"]` | 同上 | Kotlin `PostMiscVar`（与 `"16"` 处罚用户列表同一层） |
| HTML 降级 | `commonui.postArg.proc(...)` 第 16 个字符串实参 `atItem` | `id,count,id,count…` | 官方 `atItems._CREATE` 的字符串分支；官方插在帖子信息（`pInfoC`）下方渲染 |

图标：`https://img4.nga.cn/ngabbs/nga_classic/items/5_<id>.png`（`1`/`2` 号为 `5_1.gif`/`5_2.gif`），走站内 `/static/res/` 代理；名称取官方 `read.js` `commonui.atItems._INFO`（便当/查水表/肥皂/给跪/求交往/张嘴吃药/祝福/祖传DNA/红包…）。
⚠️ 字段名来自 Kotlin 映射（`nga-web-api` 为本项目的语义事实源），本轮**没有取得含礼物的 `read.php` 快照**（本机无法连通 `bbs.nga.cn`），首次联网应补一次只读核对。详见 `00-conventions.md` §9.44。

---

## 3. 库存道具列表 `inventory` `[权威]` `[次要]`

**来源**：`[权威]` `userItem.js:1023-1031`（`list(page,type,sub_type,uid)` → `_list('list',arg)`，`arg.actDscp='list'`）；`[次要]` `ItemApi.kt:69-79`（`@POST`，`__output=8&func=item&act=list`，`page` query）。
**请求**：`POST /nuke.php?func=item&act=list&raw=3`，表单 `page/type/sub_type/uid/actDscp=list`（JS）；Kotlin 仅 `page` query。
**`__output`**：JS 未传；Kotlin 固定 `8`。官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768`；`[次要]` `ItemApi.kt:73` | 静态推导 |
| `act` | string | 是 | query | `list` | — | 动作名 | `[权威]` `userItem.js:1030`；`[次要]` `ItemApi.kt:74` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `page` | int | 否 | body（JS）/query（Kotlin） | 正整数 | 页 | JS 仅真值时加入 | `[权威]` `userItem.js:1028`；`[次要]` `ItemApi.kt:78` | 静态推导 |
| `type` | int | 否（仅 JS） | body | `ItemType.id` | — | JS 可筛选类型 | `[权威]` `userItem.js:1025` | 待确认 |
| `sub_type` | int | 否（仅 JS） | body | 子类型 ID | — | JS 可筛选子类型 | `[权威]` `userItem.js:1026` | 待确认 |
| `uid` | long | 否（仅 JS） | body | 用户 ID | — | JS 可查询他人库存（权限未知） | `[权威]` `userItem.js:1027` | 待确认 |
| `actDscp` | string | 否（仅 JS） | body | `list` | — | 语义待确认 | `[权威]` `userItem.js:1029` | 待确认 |
| `__output` | string/int | 否（仅 Kotlin 显式） | query | `8` | — | 与 `raw` 关系待确认 | `[次要]` `ItemApi.kt:72` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'page=1' \
  --data-urlencode 'actDscp=list' \
  'https://bbs.nga.cn/nuke.php?func=item&act=list&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：成功）**：`page=1&actDscp=list` 返回当前账号库存，形态与 #2 相同（`data["0"]` 数字键对象），每项实测字段 `id/type/sub_type/bit/count/uid/time/data`（`uid` 均为当前账号）——静态推导的库存字段得到确认（`userItem.js:116,984-992`；`ItemInfo.kt:20-74`）。
**分页（`[实测]` 2026-12-10）**：一页 **14 条**，`currentPage=1` 且**没有 `morePage` 字段**（缺省即无下一页）；与商店（#2）不同，库存的 `itemInfo` 已内联，无需再 `act=info` 补齐。
**错误**：同第 2 节。

---

## 4. 购买道具 `buy` `[权威]` `[次要]`

**来源**：`[权威]` `userItem.js:911-917`（`_get('buy',{id,count})`；`count` 缺省补 `1`）；`[次要]` `ItemApi.kt:87-97`（`@POST`，`func=item&act=buy`，`id/count` query）。
**请求**：`POST /nuke.php?func=item&act=buy&raw=3`，表单 `id/count`（JS）；Kotlin 放 query。
**`__output`**：JS 未传；Kotlin 未指定，拦截器补 `11` 仅为客户端行为。官方契约值待确认。
**未执行实测**：写操作，未发起请求；**`[实测]`（9.9 节）错误形态**：对 type=3（对人）道具 `buy` 报 `"只能购买时当场使用"`（裸 JSON error）——对此类道具须改用 `buy_and_use`（`#15`），Kotlin 注释（`ItemApi.kt:82`）得到证实；本次 buy 未扣费。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768`；`[次要]` `ItemApi.kt:90` | 静态推导 |
| `act` | string | 是 | query | `buy` | — | 动作名 | `[权威]` `userItem.js:913`；`[次要]` `ItemApi.kt:91` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body（JS）/query（Kotlin） | 商店道具 ID | — | — | `[权威]` `userItem.js:911,913`；`[次要]` `ItemApi.kt:95` | 静态推导 |
| `count` | int | 是（Kotlin）/ 否（JS 补 `1`） | body（JS）/query（Kotlin） | 正整数 | 个 | JS `if(!count)count=1` | `[权威]` `userItem.js:912,915`；`[次要]` `ItemApi.kt:96` | 静态推导 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11` 非服务端契约 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'count=1' \
  'https://bbs.nga.cn/nuke.php?func=item&act=buy&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：Kotlin 声明 `NgaResponse<List<String>>`（`ItemApi.kt:97`）；JS `_get` 回调未固定读取字段（`userItem.js:786-795`）。
**错误**：`userItem.js:778-784` 的 `renewTime`/`error` 分支；通用规则 `lib.js:367-399`。Kotlin 注释称对贴/对人道具购买时只能当场使用（`ItemApi.kt:82`），未实测。

---

## 5. 使用道具 `use` `[权威]` `[次要]`

**来源**：`[权威]` `userItem.js:879-882`（`use(id,arg,uid)` → `_get('use',{id,arg})`，`uid` 参数未被放进请求）、`userItem.js:919-924`（`buyAndUse`）；`[次要]` `ItemApi.kt:106-116`（`@POST`，`func=item`，`act=<ItemUseType>`、`id`、`arg` 均 query）。
**请求**：`POST /nuke.php?func=item&act=use|buy_and_use&raw=3`，表单 `id/arg`（JS）；Kotlin 把三者放 query 且无 `raw`。
**`act` 取值**：`[次要]` `ItemUseType.kt:12-24`：`use`=使用库存道具，`buy_and_use`=从商店购买并使用。
**`__output`**：JS 未传；Kotlin 未指定，拦截器补 `11` 仅为客户端行为。官方契约值待确认。
**`[实测]`（2026-12-07：对人道具使用成功）**：`act=use` + body `id=<库存道具ID>&arg=<目标UID>` 对 type=3 道具（3_7 变poi术）返回 `data[0]="操作成功 少前涩图bot 的头像被变成poi 持续三天"`（script 包裹）——**对用户道具 `arg`=uid 确认**；使用后道具从 `inventory`（#3）消失（消耗确认）；被使用者与使用者均收到 `noti` 系统消息（`0:11`，触发者 `#SYSTEM#`，见 9.9 节）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768`；`[次要]` `ItemApi.kt:109` | 静态推导 |
| `act` | string | 是 | query | `use` / `buy_and_use` | — | Kotlin 由 `ItemUseType` 转成字符串 | `[权威]` `userItem.js:881,920`；`[次要]` `ItemUseType.kt:16-21` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body（JS）/query（Kotlin） | 库存道具 ID（`act=use`）或商店道具 ID（`act=buy_and_use`） | — | Kotlin 注释见 `ItemApi.kt:101` | `[权威]` `userItem.js:879-881,919-921`；`[次要]` `ItemApi.kt:113` | 静态推导 |
| `arg` | string | 是 | body（JS）/query（Kotlin） | `ItemUseArg.getParameterValue()`：对用户道具为 `uid`；对贴为 `<tid>\t<pid>\t<recommend>` | — | `recommend`：`1` 支持、`-1` 反对、`0` 中立 | `[权威]` `userItem.js:881,920-922`；`[次要]` `ItemUseArg.kt:22-45` | 格式待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11` 非服务端契约 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'arg=<USE_ARG>' \
  'https://bbs.nga.cn/nuke.php?func=item&act=use&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：Kotlin 声明 `NgaResponse<List<String>>`（`ItemApi.kt:116`）；JS 未解析固定字段。
**`[实测]`（2026-12-10：库存 `act=use` 对人成功）**：库存 `id=1724461`（3/1 变羊术，`count=1`）+ `arg=63137267` → 成功，**该道具从库存消失**（14 → 13 条）。与 2026-12-07 的 3_7 一致：对人道具 `arg` 就是目标 uid，使用即消耗。

**错误**：`userItem.js:778-784`；通用规则 `lib.js:367-399`。

---

## 6. 商店列表（旧式）`storeList` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `userItem.js:849-854`（`_get('store_list',arg)`，`arg.page` 可选、`arg.actDscp='buy'`）。
**请求**：`POST /nuke.php?func=item&act=store_list&raw=3`，表单 `page/actDscp=buy`。
**`__output`**：未传；官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `store_list` | — | 动作名 | `[权威]` `userItem.js:853` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `page` | int | 否 | body | 正整数 | 页 | JS 仅真值时加入 | `[权威]` `userItem.js:851` | 静态推导 |
| `actDscp` | string | 否 | body | `buy` | — | 语义待确认 | `[权威]` `userItem.js:852` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'page=1' \
  --data-urlencode 'actDscp=buy' \
  'https://bbs.nga.cn/nuke.php?func=item&act=store_list&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：普通账号无权限）**：POST `act=store_list`（表单 `page=1`）返回 `{ "error": { "0": "权限不够" }, "time": <ts> }`——**旧式商店列表为管理/特殊权限接口**，普通账号不可用；静态推导的 `_list` 处理（`userItem.js:1033-1044`）无法在本账号验证。
**错误**：同第 2 节。

---

## 7. 创建道具 `create` `[权威]`（Kotlin 已覆盖：`ItemApi.create`）

**来源**：`[权威]` `userItem.js:803-815`（`_get('new',{type,sub_type,uid,count,price})`；`price` 缺省补 `0`）。
**请求**：`POST /nuke.php?func=item&act=new&raw=3`，表单字段同上。
**`__output`**：未传；官方契约值待确认。
**未执行实测**：写操作，未发起请求。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `new` | — | 动作名 | `[权威]` `userItem.js:806` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `type` | int | 是 | body | `ItemType.id`（见第 1 节） | — | — | `[权威]` `userItem.js:807`；`[次要]` `ItemType.kt:10-18` | 静态推导 |
| `sub_type` | int | 是 | body | 子类型 ID | — | — | `[权威]` `userItem.js:808` | 静态推导 |
| `uid` | long | 是 | body | 用户 ID | — | 归属用户 | `[权威]` `userItem.js:809` | 静态推导 |
| `count` | int | 是 | body | 数量 | 个 | — | `[权威]` `userItem.js:810` | 静态推导 |
| `price` | int | 否 | body | JS 缺省 `0` | — | 单位未确认 | `[权威]` `userItem.js:804-805,811` | 单位待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'type=<ITEM_TYPE_ID>' \
  --data-urlencode 'sub_type=<SUB_TYPE_ID>' \
  --data-urlencode 'uid=<UID>' \
  --data-urlencode 'count=1' \
  --data-urlencode 'price=0' \
  'https://bbs.nga.cn/nuke.php?func=item&act=new&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：JS 回调把返回值转为字符串输出（`userItem.js:812-814`），未解析固定字段。
**错误**：同第 2 节。

---

## 8. 兑换码操作 `code` `[权威]`（Kotlin 已覆盖：`ItemApi.codeUse` / `ItemApi.codeExchange`）

**来源**：`[权威]` `userItem.js:817-847`（`codeUse`：`code/use/arg`；`code`：`id[/multi/count]` 或 `code`）。
**请求**：`POST /nuke.php?func=item&act=code&raw=3`，表单字段按调用形态变化。
**`__output`**：未传；官方契约值待确认。
**未执行实测**：写操作，未发起请求。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `code` | — | 动作名 | `[权威]` `userItem.js:818,829,836,842` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `code` | string | 否 | body | 兑换码字符串 | — | `codeUse` 与长 ID 分支使用 | `[权威]` `userItem.js:819,842-844` | 静态推导 |
| `use` | int | 否 | body | `1` | — | 仅 `codeUse` 传 | `[权威]` `userItem.js:820` | 静态推导 |
| `arg` | string | 否 | body | 调用方传入 | — | 仅 `codeUse` 传；格式待确认 | `[权威]` `userItem.js:821` | 待确认 |
| `id` | string | 否 | body | 短数字 ID（长度 < 12） | — | 与 `code` 二选一 | `[权威]` `userItem.js:825-838` | 静态推导 |
| `multi` | int | 否 | body | 调用方传入 | — | 仅 `multi` 为真时传 | `[权威]` `userItem.js:828-833` | 待确认 |
| `count` | int | 否 | body | 数量 | 个 | 与 `multi` 一起传 | `[权威]` `userItem.js:832` | 静态推导 |

**请求示例（静态推导，未执行实测；使用 `codeUse` 形态）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'code=<CODE>' \
  --data-urlencode 'use=1' \
  --data-urlencode 'arg=<USE_ARG>' \
  'https://bbs.nga.cn/nuke.php?func=item&act=code&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段。
**错误**：同第 2 节。

---

## 9. 挂售道具 `storeSell` `[权威]`（Kotlin 已覆盖：`ItemApi.storeSell`）

**来源**：`[权威]` `userItem.js:856-863`（`_get('store_sell',{id,price,use_repu})`；`price` 缺省 `0`）。
**请求**：`POST /nuke.php?func=item&act=store_sell&raw=3`，表单 `id/price/use_repu`。
**`__output`**：未传；官方契约值待确认。
**未执行实测**：写操作，未发起请求。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `store_sell` | — | 动作名 | `[权威]` `userItem.js:858` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body | 库存道具 ID | — | — | `[权威]` `userItem.js:858,859` | 静态推导 |
| `price` | int | 否 | body | JS 缺省 `0` | — | 单位未确认 | `[权威]` `userItem.js:857,860` | 单位待确认 |
| `use_repu` | int/string | 否 | body | 真值传 `1`，否则 `''` | — | 语义待确认 | `[权威]` `userItem.js:861` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'price=0' \
  'https://bbs.nga.cn/nuke.php?func=item&act=store_sell&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段。
**错误**：同第 2 节。

---

## 10. 道具类型列表 `listType` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `userItem.js:865-867`（`_get('list_type',{'a':1},...)`）。
**请求**：`POST /nuke.php?func=item&act=list_type&raw=3`，表单 `a=1`。
**`__output`**：未传；官方契约值待确认。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `list_type` | — | 动作名 | `[权威]` `userItem.js:867` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `a` | int | 是 | body | `1` | — | JS 固定传 `1`，语义待确认 | `[权威]` `userItem.js:867` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'a=1' \
  'https://bbs.nga.cn/nuke.php?func=item&act=list_type&raw=3'
```
**响应结构示意（`[实测]` 2026-12-07：普通账号无权限）**：POST `act=list_type`（表单 `a=1`）同样返回 `{ "error": { "0": "权限不够" }, "time": <ts> }`——普通账号不可用；JS 把 `d` 逐字段格式化为文本（`userItem.js:867`）的逻辑无法在本账号验证；Kotlin `ItemType.kt:10-18` 的枚举不能视为服务端返回值。
**错误**：同第 2 节。

---

## 11. 设置堆叠数量 `setCount` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `userItem.js:870-877`（`_get('set_count',{id,count})`；`count<1` 时置 `1`）。
**请求**：`POST /nuke.php?func=item&act=set_count&raw=3`，表单 `id/count`。
**`__output`**：未传；官方契约值待确认。
**`[实测]`（2026-12-08，9.12 节）：普通账号报 `"权限不够"`**——对拆分产生的新独立 id 与合并持有者 id 两种形态设置相同值均被拒，接口对普通账号不可用（官方 JS `_get('set_count')` 调用方权限不明）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `set_count` | — | 动作名 | `[权威]` `userItem.js:873` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body | 道具 ID | — | — | `[权威]` `userItem.js:874` | 静态推导 |
| `count` | int | 是 | body | ≥1（JS 钳制） | 个 | `count|=0` 后小于 1 置 1 | `[权威]` `userItem.js:871-872,875` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'count=1' \
  'https://bbs.nga.cn/nuke.php?func=item&act=set_count&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段。
**错误**：同第 2 节。

---

## 12. 堆叠/拆分 `stack` `[权威]`（Kotlin 已覆盖：`ItemApi.stack` / `ItemApi.split`）

**来源**：`[权威]` `userItem.js:884-890`（`_get('stack',{id,count})`）、`userItem.js:1002-1016`（`count=0` 用于堆叠相同道具）。
**请求**：`POST /nuke.php?func=item&act=stack&raw=3`，表单 `id/count`。
**`__output`**：未传；官方契约值待确认。
**`[实测]`（2026-12-07/12-08，9.11.1/9.12 节）闭环 PASS**：`count=0` = **全库同类合并**——同 type+sub_type 的所有独立 id 合并为参数 `id` 指定的一张（count 累加），其余 id 从库存消失；`count=k>0` = 拆分——从该 id 拆出 k 张新独立 id（服务端分配，不可预测），原 id count 变 N−k；合并→拆分全程同类守恒，**原 id 不可复原**。不带 `id`/`count` 报"参数错误"（9.11.1）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `stack` | — | 动作名 | `[权威]` `userItem.js:886` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body | 道具 ID | — | — | `[权威]` `userItem.js:887` | 静态推导 |
| `count` | int | 否 | body | JS 缺省 `0`；`0` 用于堆叠 | 个 | `split(id,count)` 复用此接口 | `[权威]` `userItem.js:884-885,892-894,1007-1010` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'count=0' \
  'https://bbs.nga.cn/nuke.php?func=item&act=stack&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 回调仅推进队列（`userItem.js:1010-1015`），未解析字段。
**错误**：同第 2 节。

---

## 13. 出售道具 `sell` `[权威]`（Kotlin 已覆盖：`ItemApi.sell`）

**来源**：`[权威]` `userItem.js:896-902`（`_get('sell',{id,price})`；`price` 缺省 `0`）。
**请求**：`POST /nuke.php?func=item&act=sell&raw=3`，表单 `id/price`。
**`__output`**：未传；官方契约值待确认。
**未执行实测**：写操作，未发起请求。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `sell` | — | 动作名 | `[权威]` `userItem.js:898` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body | 道具 ID | — | — | `[权威]` `userItem.js:899` | 静态推导 |
| `price` | int | 否 | body | JS 缺省 `0` | — | 单位未确认 | `[权威]` `userItem.js:897,900` | 单位待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'price=0' \
  'https://bbs.nga.cn/nuke.php?func=item&act=sell&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段。
**错误**：同第 2 节。

---

## 14. 赠送道具 `give` `[权威]`（Kotlin 未覆盖）

**来源**：`[权威]` `userItem.js:904-909`（`_get('give',{id,uid})`）。
**请求**：`POST /nuke.php?func=item&act=give&raw=3`，表单 `id/uid`。
**`__output`**：未传；官方契约值待确认。
**实测受限（2026-12-08）**：bot（uid 63137267）道具库存为空——`func=item&act=list` 仅返回 `{currentPage:1}`，无可用道具。**9.13 节补充（2026-12-08）**：对**有库存账号**实测仍被拒——**主→bot、主→版主（993945）、版主→主 三个组合均返回 `"不可赠与用户"`**：目标用户受服务端限制（bot 系统账号与 Old God 组均不可作为目标）；双方库存确认无变化；成功响应与业务错误码仍需其他可赠目标验证。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `give` | — | 动作名 | `[权威]` `userItem.js:905` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body | 道具 ID | — | — | `[权威]` `userItem.js:906` | 静态推导 |
| `uid` | long | 是 | body | 接收用户 ID | — | — | `[权威]` `userItem.js:907` | 静态推导 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'uid=<TARGET_UID>' \
  'https://bbs.nga.cn/nuke.php?func=item&act=give&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段。
**`[实测]` 2026-12-10 补充（主账号 39841854，库存 7 件）**：

| 道具（id / 类型） | 目标 | 返回 |
|---|---|---|
| `2501724` 驱散/禁制（3/2） | bot 63137267 | `error[0]="不可赠与用户"` |
| `2501724` 驱散/禁制（3/2） | 普通用户 25020670（银之石） | `error[0]="不可赠与用户"` |
| `2760830` 一周年（2/260，徽章） | bot 63137267 | `error[0]="不可使用状态"` |

结论：`give` 对已知所有目标（系统账号 / Old God / 普通用户）与两类道具（法术、徽章）都拒绝，客户端不能把它当可用能力；`bit & 4`（`STORE`）只表示「可交易」，不代表「可赠与他人」。web-vite 保留入口，但把服务端文案原样提示，弹窗内注明该限制。
**错误**：同第 2 节。 `[权威]`（Kotlin 以 `use` + `type` 覆盖）

**来源**：`[权威]` `userItem.js:919-924`（`_get('buy_and_use',{id,arg})`）、`userItem.js:936-941`（`storeBuyAndUse` 仍以 `arg` 传入）；`[次要]` `ItemUseType.kt:21` 与 `ItemApi.kt:112-116` 通过 `act=buy_and_use` 表达同一动作。
**请求**：`POST /nuke.php?func=item&act=buy_and_use&raw=3`，表单 `id/arg`（JS）；Kotlin 为 query。
**`__output`**：JS 未传；Kotlin 未指定，拦截器补 `11` 仅为客户端行为。官方契约值待确认。
**`[实测]`（2026-12-08，9.12 节）成功形态 PASS**：`buy_and_use id=1794818(3_11 变咕哒术)&arg=<bot uid>` → `{"data":{"0":"操作成功 少前涩图bot 的头像被变成咕哒子 持续三天"}}`；**道具直接消耗不入库**（inventory 前后均无 3_11）——与 9.9 节 `buy` 报"只能购买时当场使用"对照，确认 `buy_and_use` 为 type=3 道具的唯一购买途径且绕过「只买不用」禁令；bot 侧 `noti` 出现 `"0":11,"2":"#SYSTEM#"` 系统消息。售罄形态见 9.10/9.11.4（`"暂停销售 等待补货"`）。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768`；`[次要]` `ItemApi.kt:109` | 静态推导 |
| `act` | string | 是 | query | `buy_and_use` | — | 动作名 | `[权威]` `userItem.js:920`；`[次要]` `ItemUseType.kt:21` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `id` | int | 是 | body（JS）/query（Kotlin） | 商店道具 ID | — | — | `[权威]` `userItem.js:921`；`[次要]` `ItemApi.kt:113` | 静态推导 |
| `arg` | string | 是 | body（JS）/query（Kotlin） | 同第 5 节 `ItemUseArg` | — | — | `[权威]` `userItem.js:922`；`[次要]` `ItemUseArg.kt:40-45` | 格式待确认 |
| `__output` | string/int | 否 | query | 未确认 | — | Kotlin 补 `11` 非服务端契约 | `[次要]` `QueryParameterInterceptor.kt:20-23` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=<ITEM_ID>' \
  --data-urlencode 'arg=<USE_ARG>' \
  'https://bbs.nga.cn/nuke.php?func=item&act=buy_and_use&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：Kotlin 声明 `NgaResponse<List<String>>`（`ItemApi.kt:116`）。

**帖子礼物赠送实测闭环（`[实测]` 2026-12-09，PASS）**：**赠送方**账号（uid 25020670）向 `pid=890303056`（tid=37938704，作者为收礼方 uid 39841854）赠送帖子礼物：

```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  --data-urlencode 'id=79513' \
  --data-urlencode $'arg=37938704\t890303056\t0' \
  'https://bbs.nga.cn/nuke.php?func=item&act=buy_and_use&raw=3&__output=8'
```

- **成功响应**：`{"data":{"0":"操作成功"},"time":<ts>}`（`__output=8` 纯 JSON；`__output=11` 为 `data:["操作成功"]`）。
- **`arg` 格式确认**：对贴道具为 **`<tid>\t<pid>\t<recommend>`**（tab 分隔；末位 `0` 中立，官方 `read.js` `atItemBuyUse` 拼装 `tid+'\t'+(pid?pid:0)+'\t0'`）。`id` 必须取 `act=store` 返回的**商店条目 ID**（本例 `79513` = 5/17 祖传DNA），不是道具类型 ID。
- **⚠️ 商店列表内条目并非全部可购**：同批 9 个条目中 `id=1352607`（5/20 红包）与 `id=79512`（5/16 祝福）实测报 `{"0":"暂停销售 等待补货"}`（两轮复核一致）——**服务端按条目维护在售/补货状态**，客户端不可假定列表内全部条目都能买，须逐条以服务端返回为准。
- **⚠️ 同一帖不可重复赠送**：首次赠送成功后，再次对**同一 tid/pid** 赠送（即便换 `id`）报 `{"0":"你不能对此贴使用更多道具了"}`（实测 `79513` 二次赠送即此错误）。因此「某条目报此错」应与「暂停销售」区分：前者是**该帖已收过道具**，后者是**该商品未在售**。
- **副作用闭环**：赠送成功后，**收礼方**账号的 `noti get_all` 分组 `"0"` 立即出现一条 `0:15`（道具评价/帖子礼物）条目，`1`/`2` 为赠送者 uid/名，`3` 为收礼方 uid，`6`/`7` 为被赠帖 tid/pid（详见 `NoticeApi.md` §1）。
- **扣费确认**：赠送前后赠送方 `ucp userinfo` 的 `money` 不变（`85778`），道具为「购买即使用」形态（不进库存），扣费体现在 N 币/铜币计价而非 `money` 字段——**`money` 是否扣减本轮未确认**。

**`[实测]` 2026-12-10：失败形态补全（账号 uid=993945，同一 `arg=47523310\t890141583\t0`）**

| 商店条目 | 类型/子类 | 价格 | 返回 |
|---|---|---|---|
| 1932466 | 5/26 播放视频/JS沙盒 | 100.14 铜币 | `版主才能购买` |
| 1352607 | 5/20 红包 | 10.33 N币 | `暂停销售 等待补货` |
| 79506 | 5/10 便当 | 10.25 N币 | `你的资金不足`（N币 余额 0） |
| 1385287 | 5/21 高亮主题(nouse) | 10000.28 铜币 | `三个月内必须有1威望或以上的加分` |

结论：`arg` 的 `tid\tpid\trecommend` 形态与 2026-12-09 一致（错误都发生在权限/资金/在售校验之后，说明参数已被接受）；礼物类（5/10…5/20）**全部 N 币计价**，N币 为 0 时一律 `你的资金不足`。

**`[实测]` 2026-12-10（同日补测，账号 uid=25020670「银之石」，N币 659）——对贴「购买并使用」成功形态**

- **按目标列商品**：`act=store&type=5&useArg=47523310\t890141583\t0&actDscp=buyanduse` 返回 11 条（5/26、5/21、5/20、5/17…5/10）；`type=3&useArg=<uid>&actDscp=buyanduse` 返回 13 条（对人）。客户端「楼层道具」弹窗把两类合并展示（共 24 条），每条按 `bit` 标注落点。
- **对主题（pid=0）**：`buy_and_use id=79506(5/10 便当)&arg=47523310\t0\t0` → `{"data":{"0":"操作成功"}}`，扣费 **10.25 N币**（`money_n` 659 → 649），商品不错库。
- **对回复（pid=890141583，1 楼）**：`buy_and_use id=79506&arg=47523310\t890141583\t0` → `操作成功`（再扣 10.25 N币）。说明同一 `tid` 在不同 `pid` 上可分别使用，`pid=0` 与具体楼层互不替代。
- **⚠️ `不能对自己使用`**：以楼作者本人账号（uid=39841854）对**自己的帖子**使用同一商品时返回该文案——自帖无法自用对贴道具，验证「对贴」必须换一个非作者账号。
- 对贴商品的 `bit`：`9398`（5/20、5/21、5/26）与 `9406`（5/10…5/17，多一个 `if_buy`）**都含 `16`（可对主题）与 `32`（可对回复）**，故这些商品在主题与回复两种目标下都可选。

**错误**：同第 2 节；另有 `{"0":"暂停销售 等待补货"}`（条目未在售）、`{"0":"你不能对此贴使用更多道具了"}`（该帖已收过道具）、`{"0":"版主才能购买"}`、`{"0":"你的资金不足"}`、`{"0":"三个月内必须有1威望或以上的加分"}`、`{"0":"不能对自己使用"}`。

---

## 16. 解锁库存 `unlock` `[权威]`（Kotlin 已覆盖：`ItemApi.unlock`）

**来源**：`[权威]` `userItem.js:960-962`（有 `uid` 传 `uid`，否则传空对象）。
**请求**：`POST /nuke.php?func=item&act=unlock&raw=3`，表单可含 `uid`。
**`__output`**：未传；官方契约值待确认。
**未执行实测**：写操作，未发起请求。

| 名称 | 类型 | 必填 | 位置 | 枚举/取值 | 单位 | 说明 | 来源 | 验证状态 |
|---|---|---|---|---|---|---|---|---|
| `func` | string | 是 | query | `item` | — | 功能分发 | `[权威]` `userItem.js:768` | 静态推导 |
| `act` | string | 是 | query | `unlock` | — | 动作名 | `[权威]` `userItem.js:960,962` | 静态推导 |
| `raw` | int | 否 | query | `3` | — | 旧式输出参数 | `[权威]` `userItem.js:768` | 待确认 |
| `uid` | long | 否 | body | 用户 ID；JS 无参数时不传 | — | 语义待确认 | `[权威]` `userItem.js:960-962` | 待确认 |

**请求示例（静态推导，未执行实测）**：
```bash
curl -sS -X POST \
  -H 'Cookie: ngaPassportUid=<UID>; ngaPassportUrlencodedUname=<URLENCODED_NAME>; ngaPassportCid=<CID>' \
  -H 'Referer: https://bbs.nga.cn' \
  'https://bbs.nga.cn/nuke.php?func=item&act=unlock&raw=3'
```
**响应结构示意（静态推导，未实测；不代表成功）**：官方 JS 未解析返回字段。
**错误**：同第 2 节。

---

## 待确认项

1. 官方 JS 统一使用 `raw=3`（或 `raw=1`）而非 `__output`；~~`raw` 与 `__output` 的对应关系未定义，本文未据此推导 `__output`~~。**`[实测]`（9.15 节，2026-12-08）**：Kotlin 默认形态 `__output=11` 对 `act=info` **有效**；且 `info` 响应为 **`/*$js$*/{…}` 前缀的 JS 对象字面量**（非 `script_muti_get_var_store` 包裹）——解析器需按 `/*$js$*/` 前缀识别（新形态类型）。
2. 官方 JS 的 `func=item` 请求由 `u` 字符串 + `a` 表单对象构造（`userItem.js:768`、`lib.js:1235-1251`），Kotlin 多把参数放 query；服务端是否接受两种位置待确认。
3. `info` 的 `types` 在官方 JS 中是逗号串、Kotlin 是 `@Join` 列表； `@Join` 的分隔符实现位于 Kotlin 依赖库，未在参考源码中确认。
4. `store`/`inventory`/`storeList` 中 `actDscp=buy|list` 仅官方 JS 传入，语义及是否必需待确认。
5. `ItemUseArg` 的制表符拼接格式来自 Kotlin（`ItemUseArg.kt:40-45`），官方 JS 直接传调用方 `arg`；格式是否一致待确认。
6. `price` 在商店/库存解析时由 Kotlin 除以 1000（`ItemDataDeserializer.kt:45-48`）；请求中的 `price` 单位未确认。
7. `code` 接口的 `multi/use/arg`、`storeSell` 的 `use_repu`、`listType` 的 `a=1`、`unlock` 的 `uid` 语义均未确认。
8. ~~所有写操作均未执行实测~~。`[实测]`：`use`（9.9，`arg`=uid）、`stack` 合并/拆分（9.11.1/9.12，同类守恒、原 id 不可复原）、`buy_and_use`（9.12 成功形态；9.10/9.11.4 售罄形态）已闭环；**`set_count` 普通账号报"权限不够"**（9.12，接口受限）；`buy` 对 type=3 报"只能购买时当场使用"（9.9，未扣费）；`give` 权限受限（2026-12-08，库存为空未发起）。仍未实测：`create`/`code`/`storeSell`/`sell`/`unlock`（P3 暂缓）。
9. `userItem.js` 中的 `_get_debug`、`renewTime` 重试（`userItem.js:773-782`）属于客户端行为；服务端错误码未确认。
