/**
 * 账号状态位（`__U[uid].bit` / `bit_data`）
 *
 * 语义来源：ts-nga-local `network/types/AccountStatus.ts`（位定义 + 官方文案），
 * 位含义本身来自官方 `common.js` 的 userInfo 位标志。本文件只做一件事：把
 * 「位组合」翻译成楼层上要标的三种状态 —— 已注销 / 锁定(注|广|安) / NUKED。
 *
 * ⚠️ 判定顺序与参考实现（以及本项目 `api/user.ts: accountStatusOf`）保持**完全一致**，
 * 避免「楼层徽章」与「用户中心状态」互相打脸：
 *   1. 位 24（已注销）优先——注销账号可能残留其它位；
 *   2. 再看 0xE00000 这个「锁定字段」（位 21/22/23）的**精确组合**：
 *      仅 22 → NUKED；(22|23) → 锁定(注)；(21|23) → 锁定(广)；仅 23 → 锁定(安)；
 *      (21|22) → 锁定(安)；其它零散组合不标记（与 user.ts 返回空串一致）。
 *
 * 参考实现 `buildAccountStatus` 用 `find((it & bitData) === it)` 按枚举顺序取第一个命中，
 * 而 `NUKE(1<<22)` 排在 `LOCK((1<<22)|(1<<23))` 之前，会把「锁定(注)」误判成 NUKED；
 * 这里改用精确组合匹配，已登记到 NGA-WEB-API/documents/implementation-differences.md。
 */

/** 已注销位 */
const DISCARD = 1 << 24
/** 锁定位字段：位 21 / 22 / 23 的组合 */
const LOCK_FIELD = (1 << 21) | (1 << 22) | (1 << 23)

const NUKE = 1 << 22
const LOCKED = 1 << 23
const LOCK_BIT = 1 << 21

/** 楼层上需要标记的账号状态 */
export type AccountStatusCode = 'discard' | 'lock' | 'nuke'

export interface AccountStatus {
  code: AccountStatusCode
  /** 展示文案（与官方一致：已注销 / 锁定(注) / 锁定(广) / 锁定(安) / NUKED） */
  label: string
  /** 悬停说明 */
  title: string
}

const DISCARD_STATUS: AccountStatus = {
  code: 'discard',
  label: '已注销',
  title: '此账号已注销',
}

/** 锁定字段组合 → 状态（键为 `bit & LOCK_FIELD` 的精确值） */
const LOCK_STATUS: Record<number, AccountStatus> = {
  // 仅 NUKED 位：因违反版规被禁用
  [NUKE]: {
    code: 'nuke',
    label: 'NUKED',
    title: '因违反版规而被禁用（必须使用激活码解除）',
  },
  // 违规注册 / 违规广告：不能解锁
  [NUKE | LOCKED]: {
    code: 'lock',
    label: '锁定(注)',
    title: '因违规注册或发布违规广告等情况而被禁用（不能解锁）',
  },
  // 账号被盗 / 违规广告：只能人工解锁
  [LOCK_BIT | LOCKED]: {
    code: 'lock',
    label: '锁定(广)',
    title: '因账号被盗或发布违规广告等情况被禁用（只能人工解锁）',
  },
  // 账号安全问题：邮箱重置密码解锁
  [LOCKED]: {
    code: 'lock',
    label: '锁定(安)',
    title: '因账号安全问题被禁用（邮箱重置密码解锁）',
  },
  // 账号安全问题：修改密码解锁
  [LOCK_BIT | NUKE]: {
    code: 'lock',
    label: '锁定(安)',
    title: '因账号安全问题被禁用（修改密码解锁）',
  },
}

/**
 * 解析账号状态位；正常账号（已激活 / 关联 / 未激活 / 无位数据）返回 undefined。
 *
 * 位 20（已激活）、位 29（关联）与 `bitData = -1`（未激活）都不在本次标记范围内。
 */
export function accountStatusOf(bitData?: number | string | null): AccountStatus | undefined {
  const bits = Number(bitData)
  if (!Number.isFinite(bits) || bits <= 0) return undefined
  if (bits & DISCARD) return DISCARD_STATUS
  return LOCK_STATUS[bits & LOCK_FIELD]
}
