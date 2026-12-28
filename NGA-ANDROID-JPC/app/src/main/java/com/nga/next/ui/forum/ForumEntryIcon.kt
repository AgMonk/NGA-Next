package com.nga.next.ui.forum

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nga.next.ui.image.NgaImageUrl

/**
 * 版面图标默认尺寸（对齐 web-vite `ForumIcon.vue` 的 40px）。
 */
val ForumEntryIconSize: Dp = 40.dp

/** 图标圆角（对齐 `ForumIcon.vue` 的 4px）。 */
private val ForumEntryIconCorner = 4.dp

/**
 * 官方 f 表（逐字拷贝自 NGA-WEB-VITE `src/components/ForumIcon.vue` 第 18–29 行；
 * 契约来源 NGA-OFFICIAL-JS `commonSpec.js:1839-1869` 的 forumIcon + 内置 f 映射表）。
 *
 * 表为成对数组 `[fid, value?]`：`F.indexOf(fid)` 命中且后继是**字符串**时用该字符串，
 * 否则图标文件名取 fid 本身。注意表内既有数字 fid，也有字符串映射名。
 */
private val FORUM_F_TABLE: List<Any> = listOf(
    320L, 181L, 182L, 183L, 184L, 185L, 186L, 187L, 188L, 189L, 255L, "10", 306L, "10", 336L, "10", 190L, 213L, 218L,
    258L, 272L, 191L, 200L, 240L, 274L, 315L, 333L, 327L, 318L, 332L, 321L, 7L, -7L, "354", 354L, 310L, 323L, 264L, 10L,
    335L, 18L, 13L, 16L, 12L, 8L, 102L, 254L, 355L, 116L, 193L, 201L, 230L, 334L, 335L, 29L, 387L, 388L, 390L, 391L,
    -46468L, 393L, 394L, 395L, 396L, 397L, 398L, 399L, -152678L, 403L, -447601L, -2371813L, -65653L, 411L, 412L,
    414L, 311L, "414", 420L, 422L, -8725919L, 425L, 428L, 427L, -7861121L, -6194253L, -84L, 431L, 430L, 435L, 432L,
    442L, 444L, 445L, 426L, -362960L, 452L, -187579L, -47218L, -51095L, -452227L, -532408L, 459L, -7202235L, 464L,
    441L, -1437546L, 469L, 463L, 474L, 406L, 446L, -343809L, 476L, 477L, 486L, "s8702375", 492L, -149110L, 124L,
    494L, 490L, 501L, 482L, 480L, 497L, -5080470L, 465L, 526L, 489L, -81981L, 485L, 529L, -547859L, 537L, 538L, 540L,
    418L, 479L, "418", 545L, "418", 550L, 549L, 555L, 551L, 484L, -4567100L, "-4567100b", -353371L, -608808L,
    556L, 559L, -15219445L, 560L, 563L, -8180483L, 493L, "493_1", 564L, 568L, 0L,
)

/**
 * 官方 g 函数等价实现：查 f 表得图标文件名（不含扩展名）。
 * 命中且后继为字符串 → 用映射名；否则返回 fid 本身。
 */
private fun forumIconFile(fid: Long): String {
    val position = FORUM_F_TABLE.indexOf(fid)
    if (position < 0 || position + 1 >= FORUM_F_TABLE.size) return fid.toString()
    val next = FORUM_F_TABLE[position + 1]
    return if (next is String) next else fid.toString()
}

/**
 * 版面图标候选地址（首个优先），两级降级：
 * 1. `/static/res/ngabbs/nga_classic/f/app/<fid>.png`（app 版，直接用 fid，不经 f 表）；
 * 2. `/static/res/ngabbs/nga_classic/f/<映射名>.png`（官方 g 函数映射）。
 *
 * 地址归一统一走 [NgaImageUrl.direct]，由它把 `/static/res/` 前缀转到 `img4.nga.cn`，
 * 这里不自己拼 host。`fid` 为空（合集只有 `stid`）或为 0（收藏版面缺 fid）时返回空列表，
 * 直接留占位，不拿 `stid` 硬拼 URL。
 */
private fun forumIconCandidates(fid: Long?): List<String> {
    if (fid == null || fid == 0L) return emptyList()
    val levelApp = NgaImageUrl.direct("/static/res/ngabbs/nga_classic/f/app/$fid.png")
    val levelMapped = NgaImageUrl.direct("/static/res/ngabbs/nga_classic/f/${forumIconFile(fid)}.png")
    return listOfNotNull(levelApp, levelMapped).distinct()
}

/**
 * 版面/合集入口图标，`ForumGroupContent` 与 `FavorForumContent` 共用同一套加载逻辑。
 *
 * 加载写法对齐 `ui/user/UserAvatar.kt`：Coil3 `SubcomposeAsyncImage` + `ImageRequest`，
 * `crossfade(true)`，`loading`/`error` 给占位；某一级失败在 `error` 里 `LaunchedEffect`
 * 前进一格，两级都失败才留占位。占位取版面名首字（与楼层头像同一套「无图」观感），
 * 不再叠第二个图标。
 *
 * @param fid 版面 fid；`null`（合集只有 stid）或 0 时直接占位。
 * @param name 版面名，用于首字占位。
 * @param size 图标边长，默认 [ForumEntryIconSize]。
 */
@Composable
fun ForumEntryIcon(
    fid: Long?,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = ForumEntryIconSize,
) {
    val context = LocalContext.current
    val candidates = remember(fid) { forumIconCandidates(fid) }

    if (candidates.isEmpty()) {
        ForumIconPlaceholder(name = name, size = size, modifier = modifier)
        return
    }

    var index by remember(candidates) { mutableIntStateOf(0) }
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(candidates[index])
            .crossfade(true)
            .build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(ForumEntryIconCorner)),
        loading = { ForumIconPlaceholder(name = name, size = size) },
        error = {
            // 还有下一级就静默降级，两级都失败才留占位
            if (index < candidates.lastIndex) {
                LaunchedEffect(index) { index += 1 }
            }
            ForumIconPlaceholder(name = name, size = size)
        },
    )
}

/** 图标占位：圆角底 + 版面名首字；拿不到首字时落「?」。 */
@Composable
private fun ForumIconPlaceholder(
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(ForumEntryIconCorner))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().take(1).takeIf { it.isNotEmpty() } ?: "?",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
