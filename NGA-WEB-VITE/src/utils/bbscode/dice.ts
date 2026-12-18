/**
 * 骰子 `[dice]` 求值（与共享库 `NGA-BBSCODE-TO-JSON` 的 `BbsCodeDice`、
 * 官方 `bbscode.js` 的 `sRand` / 旧 App `DiceUtils` 口径一致）。
 *
 * 规则：
 * - 初始种子 = authorId + topicId + postId（三者按数字相加）；
 * - 每掷一颗骰推进一次 LCG：`seed = (seed × 9301 + 49297) mod 233280`；
 * - 单颗骰结果：`floor(seed / 233280 × 面数) + 1`，落在 [1, 面数]；
 * - 表达式格式：`+固定值+NdM+固定值...`（如 `2d6+3`、`1d100+2d50`），`N` 可省略默认 1，
 *   `d` 大小写均可；骰子个数上限 10、面数上限 100000（对齐官方 `bbscode.js`）；
 * - 非法 / 空表达式优雅降级：`valid = false`、`total = null`，不抛异常；
 * - 展示文案与官方一致：合法 `ROLL : 表达式=明细=总和`，明细无前导 `+`
 *   （如 `d6(4)+d6(2)+3`）；非法 `[骰子: 表达式]`。
 *
 * 纯 TS、无 DOM / Vue 依赖。
 */

const MOD = 233280
const MULT = 9301
const INC = 49297

/** 官方上限：骰子个数 > 10 或面数 > 100000 视为非法。 */
const MAX_DICE = 10
const MAX_FACES = 100_000

/** `NdM`：N 可省略（默认 1），M 为面数；大小写 d 都吃。 */
const DICE_RE = /^(\d{0,10})[dD](\d{1,10})$/
/** 固定值：可带正负号的十进制整数（对齐 Kotlin `toIntOrNull`）。 */
const INT_RE = /^[+-]?\d+$/

export interface DiceResult {
  /** 原始表达式（已 trim） */
  expression: string
  /** 表达式是否可解析；false 时 total 为 null，展示降级为 `[骰子: 表达式]` */
  valid: boolean
  /** 所有骰子结果与固定值之和；非法为 null */
  total: number | null
  /** 明细（无前导 `+`，如 `d6(4)+d6(2)+3`） */
  breakdown: string
}

/** 按作者 / 主题 / 楼层 ID 组合种子求值（与 Android 引擎同参同结果）。 */
export function evaluateDice(
  expr: string,
  authorId = 0,
  topicId = 0,
  postId = 0,
): DiceResult {
  return evaluateDiceWithSeed(expr, (Number(authorId) || 0) + (Number(topicId) || 0) + (Number(postId) || 0))
}

/** 直接给定初始种子求值（测试可复现用）。 */
export function evaluateDiceWithSeed(expr: string, seed: number): DiceResult {
  const raw = (expr ?? '').trim()
  if (!raw) return invalid(raw)

  const tokens = raw
    .split('+')
    .map((t) => t.trim())
    .filter((t) => t.length > 0)
  if (!tokens.length) return invalid(raw)

  let current = seed
  let total = 0
  let breakdown = ''

  for (const token of tokens) {
    const diceMatch = DICE_RE.exec(token)
    if (diceMatch) {
      const count = diceMatch[1] === '' ? 1 : intOrNull(diceMatch[1])
      const faces = intOrNull(diceMatch[2])
      if (count === null || faces === null) return invalid(raw)
      if (count < 1 || count > MAX_DICE || faces < 1 || faces > MAX_FACES) return invalid(raw)

      for (let i = 0; i < count; i++) {
        // 对齐 Kotlin Long 取模：保证落在 [0, MOD)
        current = (((current * MULT + INC) % MOD) + MOD) % MOD
        const value = Math.floor((current * faces) / MOD) + 1
        if (breakdown) breakdown += '+'
        breakdown += `d${faces}(${value})`
        total += value
      }
    } else {
      const fixed = intOrNull(token)
      if (fixed === null) return invalid(raw)
      total += fixed
      if (fixed >= 0 && breakdown) breakdown += '+'
      breakdown += String(fixed)
    }
  }

  return { expression: raw, valid: true, total, breakdown }
}

/** 双引擎统一展示文案：合法 `ROLL : 表达式=明细=总和`；非法 `[骰子: 表达式]`。 */
export function diceDisplayText(result: DiceResult): string {
  return result.valid && result.total !== null
    ? `ROLL : ${result.expression}=${result.breakdown}=${result.total}`
    : `[骰子: ${result.expression}]`
}

/** Kotlin `toIntOrNull` 同口径：纯整数且落在 Int 范围内，否则 null。 */
function intOrNull(token: string): number | null {
  if (!INT_RE.test(token)) return null
  const value = Number(token)
  if (!Number.isFinite(value) || value < -2147483648 || value > 2147483647) return null
  return value
}

function invalid(raw: string): DiceResult {
  return { expression: raw, valid: false, total: null, breakdown: '' }
}