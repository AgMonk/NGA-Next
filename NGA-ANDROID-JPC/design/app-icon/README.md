# 应用图标源文件

图标本体：深森林绿底（`#17382E`）+ 斜体粗体 N（浅米白 `#F2F5EF`）+ 右上琥珀四角星（`#E0A24B`）。
含义：N = NGA；星芒 = 新帖/提醒；斜体 = 向前（Next）。

| 文件 | 说明 |
|---|---|
| `master.png` | 1536×1536 母版（整幅作品，含底色） |
| `make_icons.py` | 从母版生成 Android 资源（前景 5 档密度、单色层、debug 角标版、`preview.png`） |
| `preview.png` | 三种遮罩 + 实际显示尺寸 + 单色层 + debug 版预览 |

重新生成：

```powershell
python design/app-icon/make_icons.py
```

脚本输出到 `design/app-icon/out/{main,debug}/mipmap-*/`，再覆盖到：

- `app/src/main/res/` ← `out/main/`
- `app/src/debug/res/` ← `out/debug/`（debug 版只多一枚底部琥珀点，用于和正式包区分）

## 图层结构

Android 自适应图标 = 108dp 画布、中心 72dp 视窗、关键内容须落在直径 66dp 的安全圆内。

- 背景：`@color/ic_launcher_background`（纯色 `#17382E`），不占体积。
- 前景：`ic_launcher_foreground.png`，透明底，只含 N + 星芒，按「图形包围盒最大半径 = 画布 0.288」缩放（安全上限 0.306），水平左移 1.2% 做视觉居中补偿。
- 单色层：`ic_launcher_monochrome.png`，由前景亮度阈值提 alpha 得到，供 Android 13+ 主题图标使用（系统会自己上色）。
- `<monochrome>` 写在 `mipmap-anydpi-v26` 的 XML 里，API 33 以下忽略该元素，不必单独放 `v33` 目录。

## 注意

- 母版的 N 带极轻的墨色边缘（AI 生成残留），48dp 下不可见，未做清理。
- 改母版后必须重跑脚本，并复核 `max radius`（脚本不打印该值，可用 `preview.png` 看圆形遮罩有没有切到星芒）。