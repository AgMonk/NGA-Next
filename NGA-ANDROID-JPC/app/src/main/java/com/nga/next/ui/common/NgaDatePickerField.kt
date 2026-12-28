package com.nga.next.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 统一日期输入控件：只读输入框 + Material3 日期选择弹窗。
 *
 * 值格式固定为 `YYYY-MM-DD`，空串表示未选择（`allowClear` 时提供「清除」）。
 * 不再接受手动输入日期文本。
 */
@Composable
fun NgaDatePickerField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "选择日期",
    allowClear: Boolean = false,
) {
    var showPicker by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            modifier = Modifier.fillMaxWidth(),
        )
        // 只读 TextField 自身会消费点击，用覆盖层统一打开日期选择器。
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable { showPicker = true },
        )
    }

    if (showPicker) {
        NgaDatePickerDialog(
            value = value,
            allowClear = allowClear,
            onValueChange = onValueChange,
            onDismiss = { showPicker = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NgaDatePickerDialog(
    value: String,
    allowClear: Boolean,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialMillis = remember(value) {
        parseDateValue(value)?.let(::dateToPickerMillis)
            ?: dateToPickerMillis(LocalDate.now())
    }
    val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onValueChange(pickerMillisToDate(millis).toString())
                    }
                    onDismiss()
                },
            ) { Text("确定") }
        },
        dismissButton = {
            Row {
                if (allowClear && value.isNotBlank()) {
                    TextButton(
                        onClick = {
                            onValueChange("")
                            onDismiss()
                        },
                    ) { Text("清除") }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    ) {
        DatePicker(state = state)
    }
}

internal fun parseDateValue(value: String): LocalDate? =
    runCatching { LocalDate.parse(value.trim()) }.getOrNull()

/** Material3 DatePicker 以 UTC 零点毫秒表示日期。 */
internal fun dateToPickerMillis(date: LocalDate): Long =
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun pickerMillisToDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()