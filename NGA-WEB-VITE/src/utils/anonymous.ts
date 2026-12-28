/**
 * 匿名用户名换算（`#anony_<hex>` → 中文匿名名）
 *
 * 来源：参考项目 `ts-nga-local/src/utils/AnonymousUtils` 同名算法，NGA 匿名楼在
 * `__U`/`__T.author` 里给的是 `#anony_<16+ 位 hex>`，按 hex 位查两张汉字表拼出 6 个字
 * （第 1、4 位取天干地支表，其余取姓氏表），同一 hex 在任意接口里得到同一个名字。
 *
 * 主题详情（`read.php` 的 `__U` / `__R`）与列表（`thread.php` 的 `__T.author`）共用这一份实现，
 * 避免两处各写一遍导致同一个匿名用户在列表和详情里显示不同名字。
 */

const ANONYMOUS_PREFIX = '#anony_'
const ANONY_T1 = '甲乙丙丁戊己庚辛壬癸子丑寅卯辰巳午未申酉戌亥'
const ANONY_T2 =
  '王李张刘陈杨黄吴赵周徐孙马朱胡林郭何高罗郑梁谢宋唐许邓冯韩曹曾彭萧蔡潘田董袁于余叶蒋杜苏魏程吕丁沈任姚卢傅钟姜崔谭廖范汪陆金石戴贾韦夏邱方侯邹熊孟秦白江阎薛尹段雷黎史龙陶贺顾毛郝龚邵万钱严赖覃洪武莫孔汤向常温康施文牛樊葛邢安齐易乔伍庞颜倪庄聂章鲁岳翟殷詹申欧耿关兰焦俞左柳甘祝包宁尚符舒阮柯纪梅童凌毕单季裴霍涂成苗谷盛曲翁冉骆蓝路游辛靳管柴蒙鲍华喻祁蒲房滕屈饶解牟艾尤阳时穆农司卓古吉缪简车项连芦麦褚娄窦戚岑景党宫费卜冷晏席卫米柏宗瞿桂全佟应臧闵苟邬边卞姬师和仇栾隋商刁沙荣巫寇桑郎甄丛仲虞敖巩明佘池查麻苑迟邝'

/** `#anony_<hex>` → 中文匿名名；非匿名串原样返回 */
export function anonymousNameOf(username?: string): string | undefined {
  if (!username || !username.startsWith(ANONYMOUS_PREFIX)) return username
  const out: string[] = []
  // 起点是前缀末尾下标（`#anony_` 长度 7），每轮前进 2 位：
  // 第 1、4 位只取 1 个 hex 位查天干地支表，其余取 2 个 hex 位查姓氏表
  let i = ANONYMOUS_PREFIX.length - 1
  for (let j = 0; j <= 5; j++) {
    const t1 = j === 0 || j === 3
    const hex = t1 ? username.substring(i + 1, i + 2) : username.substring(i, i + 2)
    const idx = Number.parseInt(hex, 16)
    const table = t1 ? ANONY_T1 : ANONY_T2
    const ch = Number.isNaN(idx) ? undefined : table[idx]
    if (ch) out.push(ch)
    i += 2
  }
  return out.join('') || undefined
}

/**
 * 匿名占位名：`#ANONYMOUS#`。
 *
 * 提醒消息（`noti get_all`）里匿名者就是这么给的——`1`(from uid)=`0`、`2`(from uname)=`#ANONYMOUS#`，
 * 与系统消息同形（uid 0），只能靠这个名字区分（实测 2026-12-14，type 2 匿名回复）。
 * 它不带 hex，换不出中文匿名名，只能统一显示「匿名用户」。
 */
export const ANONYMOUS_PLACEHOLDER = '#ANONYMOUS#'

/** 是否匿名占位名 `#ANONYMOUS#`（大小写不敏感） */
export function isAnonymousPlaceholder(name?: string): boolean {
  return String(name ?? '').trim().toUpperCase() === ANONYMOUS_PLACEHOLDER
}

/**
 * 解析 `[uid]` 标签的匿名展示名；不是匿名 uid 返回 null。
 *
 * 线上三种匿名形态：
 * - `[uid]#anony_<hex>[/uid]`（无参数，hex 在标签内）→ 换算中文匿名名；
 * - `[uid=#anony_<hex>]…[/uid]` → 换算中文匿名名；
 * - `[uid=-1]子师蒙癸祝戚[/uid]`（引用模板常见，负 uid + 已换算好的中文名）→ 用标签内名字，
 *   **不能**把 `-1` 当用户名显示，也不能生成用户中心链接。
 */
export function anonymousUidDisplay(value?: string, innerText?: string): string | null {
  const raw = String(value ?? '').trim()
  const inner = String(innerText ?? '').trim()
  const isAnon = raw.startsWith(ANONYMOUS_PREFIX) || /^-\d+$/.test(raw) || inner.startsWith(ANONYMOUS_PREFIX)
  if (!isAnon) return null
  const hex = raw.startsWith(ANONYMOUS_PREFIX)
    ? raw
    : inner.startsWith(ANONYMOUS_PREFIX)
      ? inner
      : ''
  if (hex) {
    const converted = anonymousNameOf(hex)
    if (converted && converted !== hex) return converted
  }
  return inner && !inner.startsWith(ANONYMOUS_PREFIX) && !/^-\d+$/.test(inner) ? inner : '匿名'
}

/** 是否是匿名作者：`authorid < 0`（匿名桶）或用户名仍是 `#anony_<hex>` 原串 */
export function isAnonymousAuthor(row: { authorid?: number; author?: string }): boolean {
  if (typeof row.authorid === 'number' && row.authorid < 0) return true
  return ANONYMOUS_PREFIX === String(row.author ?? '').slice(0, ANONYMOUS_PREFIX.length)
}

/** 作者展示名：匿名作者换成中文匿名名，取不到时给「匿名」 */
export function authorDisplayName(row: { authorid?: number; author?: string }): string {
  const raw = String(row.author ?? '').trim()
  const name = anonymousNameOf(raw)
  if (!isAnonymousAuthor(row)) return name || raw
  return name && name !== raw ? name : '匿名'
}
