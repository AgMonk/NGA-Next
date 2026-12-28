/*
 * 匿名作者名换算（`#anony_<hex>` → 中文匿名名）。
 *
 * 移植 web-vite `src/utils/anonymous.ts`（与 `read.php` 的 `__U`/`__R`、
 * `thread.php` 的 `__T.author` 共用同一算法）：同一 hex 在任意接口里
 * 得到同一个名字，列表与详情才会显示一致。
 *
 * 实测背景（`TopicListApi.md` §补充）：列表匿名行的 `author`/`authorid`
 * 都是 `#anony_<hex>` 字符串（`authorid` 并非恒为数字），解析不能按 Long 强转。
 */

package com.nga.webapi.model

/** `#anony_<hex>` 前缀；作者名/作者 id 都可能是这个形态。 */
const val ANONYMOUS_PREFIX = "#anony_"

private const val ANONY_T1 = "甲乙丙丁戊己庚辛壬癸子丑寅卯辰巳午未申酉戌亥"

private const val ANONY_T2 =
    "王李张刘陈杨黄吴赵周徐孙马朱胡林郭何高罗郑梁谢宋唐许邓冯韩曹曾彭萧蔡潘田董袁于余叶蒋杜苏魏程吕丁沈任姚卢傅钟姜崔谭廖范汪陆金石戴贾韦夏邱方侯邹熊孟秦白江阎薛尹段雷黎史龙陶贺顾毛郝龚邵万钱严赖覃洪武莫孔汤向常温康施文牛樊葛邢安齐易乔伍庞颜倪庄聂章鲁岳翟殷詹申欧耿关兰焦俞左柳甘祝包宁尚符舒阮柯纪梅童凌毕单季裴霍涂成苗谷盛曲翁冉骆蓝路游辛靳管柴蒙鲍华喻祁蒲房滕屈饶解牟艾尤阳时穆农司卓古吉缪简车项连芦麦褚娄窦戚岑景党宫费卜冷晏席卫米柏宗瞿桂全佟应臧闵苟邬边卞姬师和仇栾隋商刁沙荣巫寇桑郎甄丛仲虞敖巩明佘池查麻苑迟邝"

/** `#anony_<hex>` → 中文匿名名；非匿名串原样返回。 */
fun anonymousNameOf(username: String?): String? {
    if (username.isNullOrEmpty() || !username.startsWith(ANONYMOUS_PREFIX)) return username
    // 6 位换算最远取到下标 17（前缀 7 + 11 个 hex 字符），过短直接判失败，避免 substring 越界。
    if (username.length < ANONYMOUS_PREFIX.length + 11) return null
    val out = StringBuilder()
    // 每轮前进 2 位：第 1、4 位只取 1 个 hex 位查天干地支表，其余取 2 个 hex 位查姓氏表
    var i = ANONYMOUS_PREFIX.length - 1
    for (j in 0..5) {
        val t1 = j == 0 || j == 3
        val hex = if (t1) username.substring(i + 1, i + 2) else username.substring(i, i + 2)
        val idx = hex.toIntOrNull(16)
        val table = if (t1) ANONY_T1 else ANONY_T2
        val ch = idx?.takeIf { it in table.indices }?.let { table[it] }
        if (ch != null) out.append(ch)
        i += 2
    }
    return out.toString().ifEmpty { null }
}

/** 是否匿名作者：作者 id 以 `#anony_` 起头（authorid 字段存的就是 hex 串）。 */
fun isAnonymousAuthorId(id: String): Boolean = id.startsWith(ANONYMOUS_PREFIX)

/**
 * 作者展示名：匿名作者换成中文匿名名（换算失败给「匿名」），普通作者原样。
 */
fun authorDisplayName(authorRaw: String, authorIdRaw: String): String {
    val name = authorRaw.trim()
    if (!isAnonymousAuthorId(authorIdRaw) && !name.startsWith(ANONYMOUS_PREFIX)) return name
    return anonymousNameOf(name)?.takeIf { it != name } ?: "匿名"
}
