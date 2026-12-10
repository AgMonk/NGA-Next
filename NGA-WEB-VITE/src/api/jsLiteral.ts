/**
 * `__output=1` 响应的宽松解析
 *
 * attach.php（头像 / 附件上传）返回的**不是 JSON**，而是裸的 JS 对象字面量，
 * 且常被包在 `window.script_muti_get_var_store=` / `<script>` 里（`[实测]` 2026-12-10，
 * 经中转端点 `/upload` 得到：
 * `window.script_muti_get_var_store={data:{attachments:'',attachments_check:'',url:'|.a/63137267_0.jpg?n',isImg:'jpg',thumb:'',isVideo:'0'}}`）。
 *
 * 形态特征：键**没有引号**、字符串用**单引号**、对象里夹杂 `true/false/数字`。
 * 因此不能直接 `JSON.parse`，先做一次「JS 字面量 → JSON」的窄转换：
 * 1. 截取首个 `{` 到最后一个 `}`（去掉 `window.…=` 前缀与 `</script>` 尾巴）；
 * 2. 单引号字符串换双引号（按字符扫描，跳过双引号字符串内部）；
 * 3. 未加引号的键补引号（`{data:` / `,isImg:`）；
 * 4. `JSON.parse`，失败则抛错交给调用方给出原始片段。
 */
export function parseJsLiteral<T = unknown>(text: string): T {
  const trimmed = text.trim()
  try {
    return JSON.parse(trimmed) as T
  } catch {
    /* 继续按 JS 字面量处理 */
  }

  const start = trimmed.indexOf('{')
  const end = trimmed.lastIndexOf('}')
  if (start < 0 || end <= start) throw new Error('响应中没有对象字面量')
  const body = trimmed.slice(start + 1, end)

  let out = ''
  let quote: '"' | "'" | null = null
  for (let i = 0; i < body.length; i++) {
    const ch = body[i]
    if (quote) {
      if (ch === '\\') {
        out += ch + (body[i + 1] ?? '')
        i++
        continue
      }
      if (ch === quote) {
        out += '"'
        quote = null
        continue
      }
      // 单引号字符串里的双引号需要转义，反之不用
      out += quote === "'" && ch === '"' ? '\\"' : ch
      continue
    }
    if (ch === '"' || ch === "'") {
      out += '"'
      quote = ch
      continue
    }
    out += ch
  }

  // 未加引号的键：`{ key:` / `, key:`（值里不会再出现这种形态）。
  // 注意 `out` 是从第一个 `{` 之后、到最后一个 `}` 之前的内容，两头要补回花括号。
  const quoted = `{${out}}`.replace(/([{,]\s*)([A-Za-z_$][\w$]*)\s*:/g, '$1"$2":')
  return JSON.parse(quoted) as T
}
