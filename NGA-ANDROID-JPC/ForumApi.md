
---

## 10. 2026-12-14 实测补充（Android 客户端直连，`key=少前` / 收藏列表）

1. **版面搜索**：`GET /forum.php?key=<关键词>&__output=11&__inchst=UTF8` 返回 `text/json; charset=UTF-8`，`data` 是**数组**（实测 100 项上限）。字段：`fid / stid / name / index / relevance / descrip / url / parent / topic_misc_var`。
2. **`relevance` 是 double**（`9.63817691802979`），不是整数；排序前不要 `toInt()`。
3. **`index` 是十六进制 GBK 关键词串，但整串不全是十六进制**：实测 `bac3d3d1 d3d1d5d0 d5d0c4bc c9d9c7b0 … FID 60157311 STID28803353`——需要**按空格逐 token** 解，偶数长度且纯十六进制的按 GB18030 还原，`FID`/`STID`/纯数字原样保留。整体当一个 hex 串解会失败（含 `I`、`S` 等非法 hex 字符）。
4. **合集也出现在搜索结果里**：`stid != 0` 的条目是合集（实测 `fid=-60157311, stid=28803353, name=好友招募`），`fid` 是它所属版面；UI 要标注或归组，跳转走 `stid=`。
5. **收藏列表**：`GET /nuke.php?__lib=forum_favor2&__act=forum_favor&action=get&__output=11&__inchst=UTF8` 返回 `application/json; charset=UTF-8`，`data` 是**数组的数组**（分组 → 版面），条目字段只有 `id / fid / name / info`，`info` 实测为 `null`。单组实测 8 项。
6. **合集列表（补充 §4.1）**：`GET /thread.php?stid=<stid>&page=&__output=11` 有效（实测 `stid=47206901` 37 项，`__F.name=杂谈`）；合集**不能**用 `fid=t<stid>` 或 `fid=<stid>` 定位（见 `00-conventions.md` §9.23.1）。