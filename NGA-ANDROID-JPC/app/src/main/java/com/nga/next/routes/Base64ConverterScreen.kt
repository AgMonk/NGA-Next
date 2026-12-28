package com.nga.next.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nga.next.ui.bbcode.base64Bbcode
import com.nga.next.ui.bbcode.encodeBase64
import com.nga.next.ui.common.NgaSectionTopBar
import com.nga.next.ui.common.ShareLinks
import java.util.Base64

/**
 * Base64 转换器独立路由页（2026-12-28 用户口径：从通用菜单弹窗改为独立路由）。
 *
 * 分上下两半多行输入框：上半输入原文 / 密文，下半结果；
 * 「编码并复制」编码后写剪贴板；「编码并复制为BBCode」编码后套
 * `[quote][collapse=Base64]密文[/collapse][/quote]` 并复制；「解码」保持旧弹窗语义
 * （trim 后标准 Base64 解码，失败提示「不是合法的 Base64 文本」）。
 */
@Composable
fun Base64ConverterScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    var output by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun encodeAndCopy(asBbcode: Boolean) {
        if (input.isEmpty()) {
            error = "请输入原文"
            output = ""
            return
        }
        val cipher = encodeBase64(input)
        val result = if (asBbcode) base64Bbcode(cipher) else cipher
        output = result
        error = null
        ShareLinks.copy(
            context,
            result,
            if (asBbcode) "已编码并复制为BBCode" else "已编码并复制",
        )
    }

    fun decode() {
        if (input.isBlank()) {
            error = "请输入密文"
            output = ""
            return
        }
        val decoded = runCatching { String(Base64.getDecoder().decode(input.trim())) }
        decoded.onSuccess {
            output = it
            error = null
        }.onFailure {
            output = ""
            error = "不是合法的 Base64 文本"
        }
    }

    Scaffold(
        topBar = {
            NgaSectionTopBar(title = "Base64 转换器", onBack = onBack, actions = {})
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("原文 / 密文") },
                singleLine = false,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { encodeAndCopy(asBbcode = false) }) {
                    Text("编码并复制")
                }
                OutlinedButton(onClick = { encodeAndCopy(asBbcode = true) }) {
                    Text("编码并复制为BBCode")
                }
                OutlinedButton(onClick = { decode() }) {
                    Text("解码")
                }
            }
            error?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedTextField(
                value = output,
                onValueChange = { output = it },
                label = { Text("结果") },
                singleLine = false,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}