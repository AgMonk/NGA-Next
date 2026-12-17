package com.nga.next.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nga.webapi.api.ItemApi
import com.nga.webapi.model.ItemType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 表单字段标识（逐字段校验错误定位用）。 */
enum class ItemCreateField { TYPE, SUB_TYPE, UID, COUNT, PRICE }

/** 校验结果：通过时携带解析后的草稿；不通过时携带逐字段错误与汇总文案。 */
sealed interface ItemCreateValidation {

    data class Valid(
        val type: Int,
        val subType: Int,
        val uid: Long,
        val count: Int,
        val price: Int,
    ) : ItemCreateValidation

    data class Invalid(
        val fieldErrors: Map<ItemCreateField, String>,
        val message: String,
    ) : ItemCreateValidation
}

/**
 * 创建道具表单状态（ItemApi.md §7：`func=item&act=new&raw=3`，表单 `type/sub_type/uid/count/price`）。
 *
 * 字段以字符串持有（与输入框双向绑定），提交前由 [ItemCreateViewModel.validate] 解析；
 * `price` 留空按 0 补，`count` 至少 1。本 VM **只做创建**，不包含购买 / 使用 / 赠送逻辑。
 */
data class ItemCreateState(
    val type: String = "",
    val subType: String = "",
    val uid: String = "",
    val count: String = "1",
    val price: String = "0",
    val submitting: Boolean = false,
    val error: String? = null,
    val fieldErrors: Map<ItemCreateField, String> = emptyMap(),
    val receipt: String? = null,
)

/**
 * 创建道具 VM（§7，`ItemApi.create`）。
 *
 * 依赖用 lambda 注入（`ItemApi` 是 final 契约类、单测不便替身）；写操作全程 `runCatching` 兜底，
 * 不让页面崩。提交中再次点击直接忽略（防重复提交）；失败保留已输入内容，成功后重置表单
 * （归属 uid 回填当前登录账号）并出一次性回执。
 *
 * 构造参数：
 * - [selfUid] 当前登录 uid 提供者；返回 null / <=0 时归属 uid 留空，由用户手填；
 * - [create] 提交动作，签名对齐 `ItemApi.create(type, subType, uid, count, price)`。
 */
class ItemCreateViewModel(
    private val selfUid: () -> Long?,
    private val create: suspend (type: Int, subType: Int, uid: Long, count: Int, price: Int) -> String,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ItemCreateState(uid = selfUid()?.takeIf { it > 0L }?.toString().orEmpty()),
    )
    val state: StateFlow<ItemCreateState> = _state.asStateFlow()

    /** 写操作连点闸门：提交中再次点击直接忽略。 */
    private var busy = false

    fun updateType(value: String) {
        _state.update { it.copy(type = value, error = null, fieldErrors = it.fieldErrors - ItemCreateField.TYPE) }
    }

    fun updateSubType(value: String) {
        _state.update { it.copy(subType = value, error = null, fieldErrors = it.fieldErrors - ItemCreateField.SUB_TYPE) }
    }

    fun updateUid(value: String) {
        _state.update { it.copy(uid = value, error = null, fieldErrors = it.fieldErrors - ItemCreateField.UID) }
    }

    fun updateCount(value: String) {
        _state.update { it.copy(count = value, error = null, fieldErrors = it.fieldErrors - ItemCreateField.COUNT) }
    }

    fun updatePrice(value: String) {
        _state.update { it.copy(price = value, error = null, fieldErrors = it.fieldErrors - ItemCreateField.PRICE) }
    }

    /**
     * 提交创建。
     *
     * 校验不通过：填逐字段错误与汇总文案，不发请求；校验通过：`submitting=true` 调 [create]，
     * 成功出回执并重置表单，失败透出可读错误文案并保留输入。
     */
    fun submit() {
        if (busy) return
        val cur = _state.value
        when (val validation = validate(cur.type, cur.subType, cur.uid, cur.count, cur.price)) {
            is ItemCreateValidation.Invalid -> {
                _state.update { it.copy(submitting = false, error = validation.message, fieldErrors = validation.fieldErrors) }
            }

            is ItemCreateValidation.Valid -> {
                busy = true
                _state.update { it.copy(submitting = true, error = null, fieldErrors = emptyMap()) }
                viewModelScope.launch {
                    runCatching {
                        create(
                            validation.type,
                            validation.subType,
                            validation.uid,
                            validation.count,
                            validation.price,
                        )
                    }
                        .onSuccess { serverMessage ->
                            _state.update {
                                it.copy(
                                    submitting = false,
                                    receipt = serverMessage.ifBlank { "创建成功" },
                                    type = "",
                                    subType = "",
                                    uid = selfUid()?.takeIf { u -> u > 0L }?.toString().orEmpty(),
                                    count = "1",
                                    price = "0",
                                    error = null,
                                    fieldErrors = emptyMap(),
                                )
                            }
                        }
                        .onFailure { e ->
                            _state.update { it.copy(submitting = false, error = e.userMessage("创建失败")) }
                        }
                    busy = false
                }
            }
        }
    }

    /** 消费一次性回执（弹窗关闭 / 提示条展示后调用）。 */
    fun consumeReceipt() {
        _state.update { it.copy(receipt = null) }
    }

    companion object {

        /**
         * 工厂：把 [ItemApi.create] 接成注入 lambda。
         *
         * 接线示例（与 `MeBlockViewModel` 同口径，AppContainer 无需新增 itemApi 属性）：
         * ```
         * val itemCreateVm: ItemCreateViewModel = viewModel(key = "me-item-create") {
         *     ItemCreateViewModel.factory(
         *         itemApi = ItemApi(container.ngaClient),
         *         selfUid = { container.accountRepository.cachedUid },
         *     )
         * }
         * ```
         */
        fun factory(itemApi: ItemApi, selfUid: () -> Long?): ItemCreateViewModel =
            ItemCreateViewModel(
                selfUid = selfUid,
                create = { type, subType, uid, count, price ->
                    itemApi.create(type, subType, uid, count, price)
                },
            )

        /**
         * 纯函数校验（可脱离 VM 单测）：
         * - `type` 必须为 >0 的整数（取值见 [ItemType]：1 激活码 / 2 徽章 / 3 对人 / 4 其他 / 5 对贴）；
         * - `subType` 必须为 >0 的整数；
         * - `uid` 必须为 >0 的整数；
         * - `count` 必须为 >=1 的整数；
         * - `price` 留空补 0，必须为 >=0 的整数。
         */
        fun validate(
            type: String,
            subType: String,
            uid: String,
            count: String,
            price: String,
        ): ItemCreateValidation {
            val errors = mutableMapOf<ItemCreateField, String>()

            val typeInt = type.trim().toIntOrNull()
            when {
                typeInt == null -> errors[ItemCreateField.TYPE] = "请选择有效的道具大类"
                typeInt <= 0 -> errors[ItemCreateField.TYPE] = "道具大类必须大于 0"
            }

            val subTypeInt = subType.trim().toIntOrNull()
            when {
                subTypeInt == null -> errors[ItemCreateField.SUB_TYPE] = "请输入有效的子类型"
                subTypeInt <= 0 -> errors[ItemCreateField.SUB_TYPE] = "子类型必须大于 0"
            }

            val uidLong = uid.trim().toLongOrNull()
            when {
                uidLong == null -> errors[ItemCreateField.UID] = "请输入有效的归属用户 ID"
                uidLong <= 0L -> errors[ItemCreateField.UID] = "归属用户 ID 必须大于 0"
            }

            val countInt = count.trim().toIntOrNull()
            when {
                countInt == null -> errors[ItemCreateField.COUNT] = "请输入有效的数量"
                countInt < 1 -> errors[ItemCreateField.COUNT] = "数量至少为 1"
            }

            val priceTrimmed = price.trim()
            val priceInt = if (priceTrimmed.isEmpty()) 0 else priceTrimmed.toIntOrNull()
            when {
                priceInt == null -> errors[ItemCreateField.PRICE] = "请输入有效的价格"
                priceInt < 0 -> errors[ItemCreateField.PRICE] = "价格不能为负数"
            }

            if (errors.isNotEmpty()) {
                return ItemCreateValidation.Invalid(fieldErrors = errors, message = errors.values.first())
            }

            return ItemCreateValidation.Valid(
                type = typeInt!!,
                subType = subTypeInt!!,
                uid = uidLong!!,
                count = countInt!!,
                price = priceInt ?: 0,
            )
        }
    }
}
