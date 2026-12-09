/**
 * `from_client` 可读化（对齐 Kotlin `enums/FromClient.kt` + `OperatingSystem.kt`）
 *
 * 服务端原值为字符串：首段数字 = 客户端 type，后跟设备/版本等参数。实测样本：
 * `"101 /"`（web 端，Kotlin 亦未映射）、`"8 小米 90964"`（安卓）、`"7 iPhone 15.3"`（iOS）等。
 *
 * Kotlin 解析规则：
 * - type → 操作系统：0=PC、8=安卓、7=苹果、31=鸿蒙、100=特殊，其余 UNKNOWN；
 * - 安卓 `^8 (.+) (\d+)$`：设备名（含空格取首段为品牌）+ 版本数字串（每 2 位一段，
 *   `90964` → `9.9.64`，对齐 Kotlin `.toInt()` 去前导零的行为）；
 * - iOS `^7 (.+) ([0-9.]+)$`：品牌（逗号前）+ 版本；
 * - 鸿蒙：`31` 后的版本号；
 * - 特殊（100）：第二段含空格时取首段为品牌；
 * - **UNKNOWN 输出空串**（即未映射的 type 不展示，比原样 `"101 /"` 更可读）。
 */
const OS_NAMES: Record<number, string> = {
  0: 'PC',
  8: '安卓',
  7: '苹果',
  31: '鸿蒙',
  100: '特殊',
}

/** 版本数字串 → 点分版本（对齐 Kotlin：两位一段、toInt 去前导零） */
function versionFromDigits(digits: string): string {
  if (!/^\d+$/.test(digits)) return ''
  const parts: string[] = []
  for (let i = 0; i < digits.length; i++) {
    const index = digits.length - i
    if (i % 2 === 0) {
      const seg = digits.slice(Math.max(0, index - 2), index)
      parts.unshift(String(Number.parseInt(seg, 10)))
    }
  }
  return parts.join('.')
}

/** `from_client` 原始串 → 可读文案；无法映射（空/未知 type）返回空串 */
export function formatFromClient(tag: string | undefined | null): string {
  const tt = tag?.trim() ?? ''
  if (!tt) return ''
  const space = tt.indexOf(' ')
  const type = Number(space > 0 ? tt.slice(0, space) : tt)
  if (!Number.isFinite(type)) return ''

  switch (type) {
    case 0:
      return 'PC'
    case 8: {
      const m = /^8 (.+) (\d+)$/.exec(tt)
      if (!m) return OS_NAMES[8]
      const brand = m[1].includes(' ') ? m[1].split(' ')[0] : undefined
      const version = versionFromDigits(m[2])
      return `安卓${brand ? `(${brand})` : ''}${version ? `v${version}` : ''}`
    }
    case 7: {
      const m = /^7 (.+) ([0-9.]+)$/.exec(tt)
      if (!m) return OS_NAMES[7]
      const brand = m[1].includes(',') ? m[1].split(',')[0] : undefined
      return `苹果${brand ? `(${brand})` : ''}v${m[2]}`
    }
    case 31: {
      // Kotlin 侧正则 `^31 \s+ ([0-9.]+)$` 意图为「31 + 空白 + 版本」，此处宽松匹配
      const m = /^31\s+([0-9.]+)$/.exec(tt)
      return `鸿蒙${m ? `v${m[1]}` : ''}`
    }
    case 100: {
      const text = tt.slice(tt.indexOf(' ') + 1).trim()
      const brand = text && text.includes(' ') ? text.slice(0, text.indexOf(' ')) : undefined
      return `特殊${brand ? `(${brand})` : ''}`
    }
    default:
      return ''
  }
}
