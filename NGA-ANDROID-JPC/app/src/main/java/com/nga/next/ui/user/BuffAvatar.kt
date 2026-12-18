package com.nga.next.ui.user

import com.nga.next.ui.image.NgaImageUrl
import com.nga.webapi.model.parseBuffs
import kotlinx.serialization.json.JsonElement

/**
 * 道具 buff 头像（变羊 / 变 POI 等「换脸」）解析，移植 web-vite `utils/buffAvatar.ts`。
 *
 * 契约来自官方 `commonui.selectUserPortrait` / `userInfo.setAll`：
 *
 * 1. **两种数据形态**（form A / form B，下标见 `model/UserBuff.kt` 的 [parseBuffs]），
 *    另有「按 bid 分组」与「扁平行表」两种容器形态，两两正交，归一全部下沉到 model 层。
 * 2. **同 bid 多条记录保留**（按 `id` 降序），头像/明细取 `firstOrNull()`（id 最大 = 最新）。
 * 3. **bid=131 换脸**：`v0` 是官方 `__AVATAR_LIST` 的键，命中则头像换成
 *    `img4.nga.cn/ngabbs/face/<file>`；未收录的 `v0` 不替换。
 * 4. **bid=111 隐藏头像**：优先级高于 131（隐藏时不显示头像）。
 * 5. **bid=120 头像特效**（火焰/老电视…）不还原动效，按静态图处理。
 */
object BuffAvatar {

    const val BID_HIDE_PORTRAIT = 111
    const val BID_FACE = 131

    /** 面部头像图床根（官方 `__IMGPATH` 的等价域）。 */
    private const val FACE_BASE = "https://img4.nga.cn/ngabbs/face/"

    /** 归一类型统一到 model 层（两形态容器/记录归一都在 `parseBuffs`）。 */
    typealias BuffMap = com.nga.webapi.model.BuffMap

    /** 展示结果。 */
    data class Portrait(
        /** 头像地址；null 表示此刻不显示头像（111 隐藏，或本来就没设）。 */
        val url: String?,
        /** 是否被 131 换成了道具脸部图。 */
        val faceBuffed: Boolean,
        /** 是否被 111 隐藏。 */
        val hidden: Boolean,
        /** 正文末尾的小尾巴（如「咩」「poi」）；官方与头像隐藏无关，照样追加。 */
        val append: String?,
    )

    /**
     * buff 原始数据 → `bid → 生效记录列表`（归一委托 [parseBuffs]）。
     *
     * @param nowSec 用于丢弃过期记录，默认取当前时间
     */
    fun normalize(raw: JsonElement?, nowSec: Long = System.currentTimeMillis() / 1000): BuffMap =
        parseBuffs(raw, nowSec)

    /**
     * 原始头像 + buff → 实际展示头像。顺序与官方一致：原头像 → 131 换脸 → 111 隐藏。
     *
     * @param pickOriginal 原头像有**多张**（`a|b|c`）时的选择策略。官方 `commonui.selectAvatar`
     *   是 `Math.floor(Math.random()*a.l)` 随机取一张，所以主题楼层传入随机策略；用户中心等
     *   单头像展示入口保持默认「取第一张」，行为不变。
     */
    fun resolvePortrait(
        rawAvatar: String?,
        attachBase: String?,
        buffs: BuffMap,
        pickOriginal: (List<String>) -> String? = { it.firstOrNull() },
    ): Portrait {
        val originals = NgaImageUrl.avatarUrls(rawAvatar, attachBase)
        val original = pickOriginal(originals) ?: originals.firstOrNull()
        val faceBuff = buffs[BID_FACE]?.firstOrNull()
        val faceFile = faceBuff?.let { FACE_AVATARS[it.v0] }
        val face = faceFile?.let { FACE_BASE + it }
        val append = faceBuff?.let { FACE_APPENDS[it.v0] }
        if (buffs.containsKey(BID_HIDE_PORTRAIT)) {
            return Portrait(url = null, faceBuffed = false, hidden = true, append = append)
        }
        return Portrait(
            url = face ?: original,
            faceBuffed = face != null,
            hidden = false,
            append = append,
        )
    }

    /** bid=131 的 `v0` → 面部头像文件名（官方 `__AVATAR_LIST`）。未收录 = 不换脸。 */
    fun faceNameOf(v0: Int): String? = FACE_AVATARS[v0]

    private val FACE_AVATARS: Map<Int, String> = mapOf(
        1 to "a_sheep.png", 4 to "a_sheep_b.png", 7 to "a_sheep_c.png", 11 to "a_sheep_d.png",
        12 to "bronya1.png", 15 to "a_sheep_e.png", 17 to "a_doc.png", 19 to "croco.png",
        20 to "a_paimon.png", 21 to "a_uncle.png", 22 to "a_bro.png", 23 to "a_uu.png",
        24 to "a_vo.png", 25 to "a_2226.png", 26 to "a_mlz.png", 27 to "a_rosa.png",
        28 to "a_qv.png", 29 to "a_millet.png", 30 to "a_lzy.png", 31 to "a_sherry.png",
        32 to "a_kaka.png", 33 to "a_pen1.png", 34 to "a_pen2.png", 35 to "a_w.png",
        36 to "a_luu.png", 37 to "a_seer.png", 38 to "a_pepe.png", 39 to "a_lap.png",
        40 to "a_aobot.png", 41 to "a_tsunami.png", 42 to "a_awak1.webp", 43 to "a_yuu.png",
        44 to "a_neng.png", 45 to "a_hosgm.png", 46 to "a_silv.png", 47 to "a_perlica.webp",
        48 to "a_pens.webp", 49 to "a_king.webp", 50 to "a_wang.webp", 51 to "a_zhuang.webp",
        52 to "a_kalsit.webp", 53 to "a_hiu.webp", 54 to "a_arcane.webp", 55 to "a_liino.webp",
        56 to "a_ang.webp", 57 to "a_si.webp", 58 to "a_talu.webp",
    )

    /** 换脸道具的小尾巴文案（官方 `__AVATAR_LIST[*].append`，只有 4 项带）。 */
    private val FACE_APPENDS: Map<Int, String> = mapOf(
        1 to "咩",
        4 to "咕",
        7 to "poi",
        12 to "待机中",
    )
}
