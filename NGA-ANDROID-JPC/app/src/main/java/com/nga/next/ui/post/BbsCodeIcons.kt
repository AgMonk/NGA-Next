package com.nga.next.ui.post

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * BBS 代码面板条目图标（旧 App `PostBbsCodeModel.icon` 的 `drawableTop` 矢量）：
 * `ic_color_lens_24` / `ic_size_24` / `ic_quote_24` / `ic_collapse` / `ic_add_link_24` /
 * `ic_delete_line_24` / `ic_bold_24` / `ic_underlined_24` / `ic_italic_24` / `ic_header` /
 * `ic_list` / `ic_dice` 原样搬路径数据（1024 视口的保持 1024）。
 *
 * 本端额外的「对齐 / 代码 / 图片」三条旧 App 没有对应按钮，用同风格 24dp 路径补齐。
 */
private fun svgVector(name: String, viewport: Float, vararg paths: String): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = viewport,
        viewportHeight = viewport,
    )
    paths.forEach { d ->
        builder.addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.Black),
        )
    }
    return builder.build()
}

private val BbsIconColor: ImageVector by lazy {
    svgVector(
        "BbsColor", 24f,
        "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9c0.83,0 1.5,-0.67 1.5,-1.5 0,-0.39 -0.15,-0.74 -0.39,-1.01 " +
            "-0.23,-0.26 -0.38,-0.61 -0.38,-0.99 0,-0.83 0.67,-1.5 1.5,-1.5L16,16c2.76,0 5,-2.24 5,-5 " +
            "0,-4.42 -4.03,-8 -9,-8zM6.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,9 6.5,9 8,9.67 8,10.5 7.33,12 6.5,12z" +
            "M9.5,8C8.67,8 8,7.33 8,6.5S8.67,5 9.5,5s1.5,0.67 1.5,1.5S10.33,8 9.5,8zM14.5,8c-0.83,0 -1.5,-0.67 " +
            "-1.5,-1.5S13.67,5 14.5,5s1.5,0.67 1.5,1.5S15.33,8 14.5,8zM17.5,12c-0.83,0 -1.5,-0.67 -1.5,-1.5" +
            "S16.67,9 17.5,9s1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z",
    )
}

private val BbsIconSize: ImageVector by lazy {
    svgVector(
        "BbsSize", 24f,
        "M9,4v3h5v12h3L17,7h5L22,4L9,4zM3,12h3v7h3v-7h3L12,9L3,9v3z",
    )
}

private val BbsIconQuote: ImageVector by lazy {
    svgVector(
        "BbsQuote", 24f,
        "M6,17h3l2,-4L11,7L5,7v6h3zM14,17h3l2,-4L19,7h-6v6h3z",
    )
}

private val BbsIconCollapse: ImageVector by lazy {
    svgVector(
        "BbsCollapse", 1024f,
        "M768,128 L192,128C121.6,128 64,185.6 64,256l0,576c0,70.4 57.6,128 128,128l576,0c70.4,0 128,-57.6 " +
            "128,-128L896,256C896,185.6 838.4,128 768,128zM832,832c0,38.4 -25.6,64 -64,64L192,896c-38.4,0 " +
            "-64,-25.6 -64,-64L128,256c0,-38.4 25.6,-64 64,-64l576,0c38.4,0 64,25.6 64,64L832,832z",
        "M672,512 L512,512 512,352C512,332.8 499.2,320 480,320 460.8,320 448,332.8 448,352L448,512 " +
            "288,512C268.8,512 256,524.8 256,544 256,563.2 268.8,576 288,576L448,576l0,160C448,755.2 " +
            "460.8,768 480,768 499.2,768 512,755.2 512,736L512,576l160,0C691.2,576 704,563.2 704,544 " +
            "704,524.8 691.2,512 672,512z",
    )
}

private val BbsIconLink: ImageVector by lazy {
    svgVector(
        "BbsLink", 24f,
        "M8,11h8v2L8,13zM20.1,12L22,12c0,-2.76 -2.24,-5 -5,-5h-4v1.9h4c1.71,0 3.1,1.39 3.1,3.1z" +
            "M3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4L11,7L7,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5h4v-1.9L7,15.1" +
            "c-1.71,0 -3.1,-1.39 -3.1,-3.1zM19,12h-2v3h-3v2h3v3h2v-3h3v-2h-3z",
    )
}

private val BbsIconStrike: ImageVector by lazy {
    svgVector(
        "BbsStrike", 24f,
        "M10,19h4v-3h-4v3zM5,4v3h5v3h4V7h5V4H5zM3,14h18v-2H3v2z",
    )
}

private val BbsIconBold: ImageVector by lazy {
    svgVector(
        "BbsBold", 24f,
        "M15.6,10.79c0.97,-0.67 1.65,-1.77 1.65,-2.79 0,-2.26 -1.75,-4 -4,-4L7,4v14h7.04c2.09,0 " +
            "3.71,-1.7 3.71,-3.79 0,-1.52 -0.86,-2.82 -2.15,-3.42zM10,6.5h3c0.83,0 1.5,0.67 1.5,1.5" +
            "s-0.67,1.5 -1.5,1.5h-3v-3zM13.5,15.5L10,15.5v-3h3.5c0.83,0 1.5,0.67 1.5,1.5s-0.67,1.5 -1.5,1.5z",
    )
}

private val BbsIconUnderline: ImageVector by lazy {
    svgVector(
        "BbsUnderline", 24f,
        "M12,17c3.31,0 6,-2.69 6,-6L18,3h-2.5v8c0,1.93 -1.57,3.5 -3.5,3.5S8.5,12.93 8.5,11L8.5,3L6,3v8" +
            "c0,3.31 2.69,6 6,6zM5,19v2h14v-2L5,19z",
    )
}

private val BbsIconItalic: ImageVector by lazy {
    svgVector(
        "BbsItalic", 24f,
        "M10,4v3h2.21l-3.42,8H6v3h8v-3h-2.21l3.42,-8H18V4z",
    )
}

private val BbsIconHeader: ImageVector by lazy {
    svgVector(
        "BbsHeader", 1024f,
        "M961.2,950.9q-25.2,0 -75.7,-2t-76.3,-2q-25.2,0 -75.4,2t-75.4,2q-13.7,0 -21.1,-11.7t-7.5,-26" +
            "q0,-17.7 9.7,-26.3t22.3,-9.7 29.1,-4 25.7,-8.6q18.9,-12 18.9,-80l-0.6,-223.5q0,-12 -0.6,-17.7 " +
            "-7.5,-2.3 -28.6,-2.3l-385.7,0q-21.7,0 -29.1,2.3 -0.6,5.7 -0.6,17.7l-0.6,212q0,81.1 21.1,93.7 " +
            "9.1,5.7 27.4,7.5t32.5,2 25.7,8.6 11.4,26q0,14.8 -7.2,27.4t-20.8,12.6q-26.8,0 -79.7,-2t-79.1,-2" +
            "q-24.6,0 -73.1,2t-72.6,2q-13.2,0 -20.3,-12t-7.2,-25.7q0,-17.1 8.9,-25.7t20.6,-10 27.1,-4.3 " +
            "24,-8.6q18.9,-13.2 18.9,-81.7l-0.6,-32.5 0,-464.6q0,-1.7 0.3,-14.8t0,-20.8 -0.9,-22 -2,-24 " +
            "-3.7,-20.8 -6.3,-18 -9.1,-10.3q-8.6,-5.7 -25.7,-6.9t-30.3,-1.2 -23.4,-8 -10.3,-25.7q0,-14.8 " +
            "6.9,-27.4t20.6,-12.6q26.3,0 79.1,2t79.1,2q24,0 72.3,-2t72.3,-2q14.3,0 21.4,12.6t7.2,27.4" +
            "q0,17.1 -9.7,24.9t-22,8.3 -28.3,2.3 -24.6,7.5q-20,12 -20,91.4l0.6,182.9q0,12 0.6,18.3 " +
            "7.5,1.7 22.3,1.7l399.4,0q14.3,0 21.7,-1.7 0.6,-6.3 0.6,-18.3l0.6,-182.9q0,-79.4 -20,-91.4 " +
            "-10.3,-6.3 -33.4,-7.2t-37.7,-7.5 -14.6,-28.3q0,-14.8 7.2,-27.4t21.4,-12.6q25.2,0 75.4,2t75.4,2" +
            "q24.6,0 73.7,-2t73.7,-2q14.3,0 21.4,12.6t7.2,27.4q0,17.1 -10,25.2t-22.8,8.3 -29.4,1.7 -25.2,7.2" +
            "q-20,13.2 -20,92l0.6,538.8q0,68 19.5,80 9.1,5.7 26.3,7.7t30.6,2.6 23.7,8.9 10.3,25.5" +
            "q0,14.8 -6.9,27.4t-20.6,12.6z",
    )
}

private val BbsIconList: ImageVector by lazy {
    svgVector(
        "BbsList", 24f,
        "M4,10.5c-0.83,0 -1.5,0.67 -1.5,1.5s0.67,1.5 1.5,1.5 1.5,-0.67 1.5,-1.5 -0.67,-1.5 -1.5,-1.5z" +
            "M4,4.5c-0.83,0 -1.5,0.67 -1.5,1.5S3.17,7.5 4,7.5 5.5,6.83 5.5,6 4.83,4.5 4,4.5z" +
            "M4,16.5c-0.83,0 -1.5,0.68 -1.5,1.5s0.68,1.5 1.5,1.5 1.5,-0.68 1.5,-1.5 -0.67,-1.5 -1.5,-1.5z" +
            "M7,19h14v-2L7,17v2zM7,13h14v-2L7,11v2zM7,5v2h14L21,5L7,5z",
    )
}

private val BbsIconDice: ImageVector by lazy {
    svgVector(
        "BbsDice", 1024f,
        "M832,64L192,64C121.3,64 64,121.3 64,192v640c0,70.7 57.3,128 128,128h640c70.7,0 128,-57.3 " +
            "128,-128L960,192c0,-70.7 -57.3,-128 -128,-128zM320,768c-35.3,0 -64,-28.7 -64,-64s28.7,-64 " +
            "64,-64 64,28.7 64,64 -28.7,64 -64,64zM320,576c-35.3,0 -64,-28.7 -64,-64s28.7,-64 64,-64 " +
            "64,28.7 64,64 -28.7,64 -64,64zM320,384c-35.3,0 -64,-28.7 -64,-64s28.7,-64 64,-64 64,28.7 " +
            "64,64 -28.7,64 -64,64zM704,768c-35.3,0 -64,-28.7 -64,-64s28.7,-64 64,-64 64,28.7 64,64 " +
            "-28.7,64 -64,64zM704,576c-35.3,0 -64,-28.7 -64,-64s28.7,-64 64,-64 64,28.7 64,64 -28.7,64 " +
            "-64,64zM704,384c-35.3,0 -64,-28.7 -64,-64s28.7,-64 64,-64 64,28.7 64,64 -28.7,64 -64,64z",
    )
}

private val BbsIconAlign: ImageVector by lazy {
    svgVector(
        "BbsAlign", 24f,
        "M3,5h18v2H3zM3,9h12v2H3zM3,13h18v2H3zM3,17h8v2H3z",
    )
}

private val BbsIconCode: ImageVector by lazy {
    svgVector(
        "BbsCode", 24f,
        "M9.4,16.6L4.8,12l4.6,-4.6L8,6l-6,6 6,6 1.4,-1.4zM14.6,16.6l4.6,-4.6 -4.6,-4.6L16,6l6,6 " +
            "-6,6 -1.4,-1.4z",
    )
}

private val BbsIconImage: ImageVector by lazy {
    svgVector(
        "BbsImage", 24f,
        "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2z" +
            "M8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z",
    )
}

/** 条目图标解析（纯映射；`Icon` 的 tint 覆盖填充色）。 */
fun bbsCodeIcon(icon: BbCodeIcon): ImageVector = when (icon) {
    BbCodeIcon.Color -> BbsIconColor
    BbCodeIcon.Size -> BbsIconSize
    BbCodeIcon.Quote -> BbsIconQuote
    BbCodeIcon.Collapse -> BbsIconCollapse
    BbCodeIcon.Link -> BbsIconLink
    BbCodeIcon.Strike -> BbsIconStrike
    BbCodeIcon.Bold -> BbsIconBold
    BbCodeIcon.Underline -> BbsIconUnderline
    BbCodeIcon.Italic -> BbsIconItalic
    BbCodeIcon.Header -> BbsIconHeader
    BbCodeIcon.List -> BbsIconList
    BbCodeIcon.Dice -> BbsIconDice
    BbCodeIcon.Align -> BbsIconAlign
    BbCodeIcon.Code -> BbsIconCode
    BbCodeIcon.Image -> BbsIconImage
}