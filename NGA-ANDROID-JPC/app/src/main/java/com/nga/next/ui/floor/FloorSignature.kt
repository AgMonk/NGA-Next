package com.nga.next.ui.floor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.BbCodeLite

/**
 * 作者签名（7.9）。
 *
 * 官方把签名放在楼层正文下方、**虚线分隔**，默认折叠（点「点击显示签名」才展开，
 * `read.js:1001-1060`，并有 600px 高度上限）；web-vite 改成「设置开关 + 直接展开」。
 * 本端按 web-vite：设置开关控制（默认关，见 `SettingsStore.showSignature`）。
 *
 * 签名是 **BBCode 原文**（`__U[uid].signature`），用轻量渲染器 [BbCodeLite]
 * （行内样式足够；图片/表情出占位，不走正文那套图片管线）。
 */
@Composable
fun FloorSignature(signature: String, modifier: Modifier = Modifier) {
    if (signature.isBlank()) return
    Column(modifier = modifier.fillMaxWidth()) {
        DashedSeparator(modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
        Text(
            text = BbCodeLite.render(signature),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 虚线分隔（对齐 web-vite 的 `.sig-sep`）。 */
@Composable
private fun DashedSeparator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    Canvas(modifier = modifier.fillMaxWidth().height(1.dp)) {
        val path = Path().apply {
            moveTo(0f, size.height / 2f)
            lineTo(size.width, size.height / 2f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))),
        )
    }
}
