package com.nga.next.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.unit.dp

/**
 * 本项目用到的那几个 Material 图标（`Outlined` 轮廓风格）。
 *
 * 为什么不直接依赖 `material-icons-extended`：那套库在 1.7.8 就停更了，Compose BOM 不再托管它的版本，
 * 而且它自己还钉着 `kotlin-stdlib-common`、`--offline` 构建起不来；为了十来个图标引一个 35 MB 的包也不划算。
 * 所以按官方 Apache-2.0 的矢量路径，把需要的图标就地落一份——路径数据与 `material-icons-extended:1.7.8`
 * 的 `androidx.compose.material.icons.outlined.*` 完全一致，只是去掉了那套 DSL 的中间层。
 *
 * 新增图标：从上面那个库里拷 `materialPath { … }` 的指令块，套进 [ngaPath] 即可。
 */
object NgaIcons {

    /** 通用构造函数：24dp 视口，纯色填充（`Icon` 的 `tint` 会把颜色覆盖掉）。 */
    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private inline fun ImageVector.Builder.ngaPath(crossinline pathBuilder: PathBuilder.() -> Unit) {
        addPath(
            pathData = PathData(pathBuilder),
            pathFillType = PathFillType.NonZero,
            fill = SolidColor(Color.Black),
        )
    }

    /** Outlined.Person（来自 material-icons 1.7.8 的矢量路径）。 */
    val Person: ImageVector = icon("Person") {
        ngaPath {
            moveTo(12.0f, 6.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, 0.9f, 2.0f, 2.0f)
            reflectiveCurveToRelative(-0.9f, 2.0f, -2.0f, 2.0f)
            reflectiveCurveToRelative(-2.0f, -0.9f, -2.0f, -2.0f)
            reflectiveCurveToRelative(0.9f, -2.0f, 2.0f, -2.0f)
            moveToRelative(0.0f, 10.0f)
            curveToRelative(2.7f, 0.0f, 5.8f, 1.29f, 6.0f, 2.0f)
            lineTo(6.0f, 18.0f)
            curveToRelative(0.23f, -0.72f, 3.31f, -2.0f, 6.0f, -2.0f)
            moveToRelative(0.0f, -12.0f)
            curveTo(9.79f, 4.0f, 8.0f, 5.79f, 8.0f, 8.0f)
            reflectiveCurveToRelative(1.79f, 4.0f, 4.0f, 4.0f)
            reflectiveCurveToRelative(4.0f, -1.79f, 4.0f, -4.0f)
            reflectiveCurveToRelative(-1.79f, -4.0f, -4.0f, -4.0f)
            close()
            moveTo(12.0f, 14.0f)
            curveToRelative(-2.67f, 0.0f, -8.0f, 1.34f, -8.0f, 4.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(16.0f)
            verticalLineToRelative(-2.0f)
            curveToRelative(0.0f, -2.66f, -5.33f, -4.0f, -8.0f, -4.0f)
            close()
        }
    }

    /** Outlined.Forum（来自 material-icons 1.7.8 的矢量路径）。 */
    val Forum: ImageVector = icon("Forum") {
        ngaPath {
            moveTo(15.0f, 4.0f)
            verticalLineToRelative(7.0f)
            lineTo(5.17f, 11.0f)
            lineTo(4.0f, 12.17f)
            lineTo(4.0f, 4.0f)
            horizontalLineToRelative(11.0f)
            moveToRelative(1.0f, -2.0f)
            lineTo(3.0f, 2.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            verticalLineToRelative(14.0f)
            lineToRelative(4.0f, -4.0f)
            horizontalLineToRelative(10.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            lineTo(17.0f, 3.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            close()
            moveTo(21.0f, 6.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(9.0f)
            lineTo(6.0f, 15.0f)
            verticalLineToRelative(2.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            horizontalLineToRelative(11.0f)
            lineToRelative(4.0f, 4.0f)
            lineTo(22.0f, 7.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            close()
        }
    }

    /** Outlined.Settings（来自 material-icons 1.7.8 的矢量路径）。 */
    val Settings: ImageVector = icon("Settings") {
        ngaPath {
            moveTo(19.43f, 12.98f)
            curveToRelative(0.04f, -0.32f, 0.07f, -0.64f, 0.07f, -0.98f)
            curveToRelative(0.0f, -0.34f, -0.03f, -0.66f, -0.07f, -0.98f)
            lineToRelative(2.11f, -1.65f)
            curveToRelative(0.19f, -0.15f, 0.24f, -0.42f, 0.12f, -0.64f)
            lineToRelative(-2.0f, -3.46f)
            curveToRelative(-0.09f, -0.16f, -0.26f, -0.25f, -0.44f, -0.25f)
            curveToRelative(-0.06f, 0.0f, -0.12f, 0.01f, -0.17f, 0.03f)
            lineToRelative(-2.49f, 1.0f)
            curveToRelative(-0.52f, -0.4f, -1.08f, -0.73f, -1.69f, -0.98f)
            lineToRelative(-0.38f, -2.65f)
            curveTo(14.46f, 2.18f, 14.25f, 2.0f, 14.0f, 2.0f)
            horizontalLineToRelative(-4.0f)
            curveToRelative(-0.25f, 0.0f, -0.46f, 0.18f, -0.49f, 0.42f)
            lineToRelative(-0.38f, 2.65f)
            curveToRelative(-0.61f, 0.25f, -1.17f, 0.59f, -1.69f, 0.98f)
            lineToRelative(-2.49f, -1.0f)
            curveToRelative(-0.06f, -0.02f, -0.12f, -0.03f, -0.18f, -0.03f)
            curveToRelative(-0.17f, 0.0f, -0.34f, 0.09f, -0.43f, 0.25f)
            lineToRelative(-2.0f, 3.46f)
            curveToRelative(-0.13f, 0.22f, -0.07f, 0.49f, 0.12f, 0.64f)
            lineToRelative(2.11f, 1.65f)
            curveToRelative(-0.04f, 0.32f, -0.07f, 0.65f, -0.07f, 0.98f)
            curveToRelative(0.0f, 0.33f, 0.03f, 0.66f, 0.07f, 0.98f)
            lineToRelative(-2.11f, 1.65f)
            curveToRelative(-0.19f, 0.15f, -0.24f, 0.42f, -0.12f, 0.64f)
            lineToRelative(2.0f, 3.46f)
            curveToRelative(0.09f, 0.16f, 0.26f, 0.25f, 0.44f, 0.25f)
            curveToRelative(0.06f, 0.0f, 0.12f, -0.01f, 0.17f, -0.03f)
            lineToRelative(2.49f, -1.0f)
            curveToRelative(0.52f, 0.4f, 1.08f, 0.73f, 1.69f, 0.98f)
            lineToRelative(0.38f, 2.65f)
            curveToRelative(0.03f, 0.24f, 0.24f, 0.42f, 0.49f, 0.42f)
            horizontalLineToRelative(4.0f)
            curveToRelative(0.25f, 0.0f, 0.46f, -0.18f, 0.49f, -0.42f)
            lineToRelative(0.38f, -2.65f)
            curveToRelative(0.61f, -0.25f, 1.17f, -0.59f, 1.69f, -0.98f)
            lineToRelative(2.49f, 1.0f)
            curveToRelative(0.06f, 0.02f, 0.12f, 0.03f, 0.18f, 0.03f)
            curveToRelative(0.17f, 0.0f, 0.34f, -0.09f, 0.43f, -0.25f)
            lineToRelative(2.0f, -3.46f)
            curveToRelative(0.12f, -0.22f, 0.07f, -0.49f, -0.12f, -0.64f)
            lineToRelative(-2.11f, -1.65f)
            close()
            moveTo(17.45f, 11.27f)
            curveToRelative(0.04f, 0.31f, 0.05f, 0.52f, 0.05f, 0.73f)
            curveToRelative(0.0f, 0.21f, -0.02f, 0.43f, -0.05f, 0.73f)
            lineToRelative(-0.14f, 1.13f)
            lineToRelative(0.89f, 0.7f)
            lineToRelative(1.08f, 0.84f)
            lineToRelative(-0.7f, 1.21f)
            lineToRelative(-1.27f, -0.51f)
            lineToRelative(-1.04f, -0.42f)
            lineToRelative(-0.9f, 0.68f)
            curveToRelative(-0.43f, 0.32f, -0.84f, 0.56f, -1.25f, 0.73f)
            lineToRelative(-1.06f, 0.43f)
            lineToRelative(-0.16f, 1.13f)
            lineToRelative(-0.2f, 1.35f)
            horizontalLineToRelative(-1.4f)
            lineToRelative(-0.19f, -1.35f)
            lineToRelative(-0.16f, -1.13f)
            lineToRelative(-1.06f, -0.43f)
            curveToRelative(-0.43f, -0.18f, -0.83f, -0.41f, -1.23f, -0.71f)
            lineToRelative(-0.91f, -0.7f)
            lineToRelative(-1.06f, 0.43f)
            lineToRelative(-1.27f, 0.51f)
            lineToRelative(-0.7f, -1.21f)
            lineToRelative(1.08f, -0.84f)
            lineToRelative(0.89f, -0.7f)
            lineToRelative(-0.14f, -1.13f)
            curveToRelative(-0.03f, -0.31f, -0.05f, -0.54f, -0.05f, -0.74f)
            reflectiveCurveToRelative(0.02f, -0.43f, 0.05f, -0.73f)
            lineToRelative(0.14f, -1.13f)
            lineToRelative(-0.89f, -0.7f)
            lineToRelative(-1.08f, -0.84f)
            lineToRelative(0.7f, -1.21f)
            lineToRelative(1.27f, 0.51f)
            lineToRelative(1.04f, 0.42f)
            lineToRelative(0.9f, -0.68f)
            curveToRelative(0.43f, -0.32f, 0.84f, -0.56f, 1.25f, -0.73f)
            lineToRelative(1.06f, -0.43f)
            lineToRelative(0.16f, -1.13f)
            lineToRelative(0.2f, -1.35f)
            horizontalLineToRelative(1.39f)
            lineToRelative(0.19f, 1.35f)
            lineToRelative(0.16f, 1.13f)
            lineToRelative(1.06f, 0.43f)
            curveToRelative(0.43f, 0.18f, 0.83f, 0.41f, 1.23f, 0.71f)
            lineToRelative(0.91f, 0.7f)
            lineToRelative(1.06f, -0.43f)
            lineToRelative(1.27f, -0.51f)
            lineToRelative(0.7f, 1.21f)
            lineToRelative(-1.07f, 0.85f)
            lineToRelative(-0.89f, 0.7f)
            lineToRelative(0.14f, 1.13f)
            close()
            moveTo(12.0f, 8.0f)
            curveToRelative(-2.21f, 0.0f, -4.0f, 1.79f, -4.0f, 4.0f)
            reflectiveCurveToRelative(1.79f, 4.0f, 4.0f, 4.0f)
            reflectiveCurveToRelative(4.0f, -1.79f, 4.0f, -4.0f)
            reflectiveCurveToRelative(-1.79f, -4.0f, -4.0f, -4.0f)
            close()
            moveTo(12.0f, 14.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
            reflectiveCurveToRelative(0.9f, -2.0f, 2.0f, -2.0f)
            reflectiveCurveToRelative(2.0f, 0.9f, 2.0f, 2.0f)
            reflectiveCurveToRelative(-0.9f, 2.0f, -2.0f, 2.0f)
            close()
        }
    }

    /** Outlined.Link（来自 material-icons 1.7.8 的矢量路径）：社区页顶栏「粘贴官方链接打开」。 */
    val Link: ImageVector = icon("Link") {
        ngaPath {
            moveTo(3.9f, 12.0f)
            curveToRelative(0.0f, -1.71f, 1.39f, -3.1f, 3.1f, -3.1f)
            horizontalLineToRelative(4.0f)
            verticalLineTo(7.0f)
            horizontalLineTo(7.0f)
            curveToRelative(-2.76f, 0.0f, -5.0f, 2.24f, -5.0f, 5.0f)
            reflectiveCurveToRelative(2.24f, 5.0f, 5.0f, 5.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(-1.9f)
            horizontalLineTo(7.0f)
            curveToRelative(-1.71f, 0.0f, -3.1f, -1.39f, -3.1f, -3.1f)
            close()
            moveTo(8.0f, 13.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(8.0f)
            verticalLineToRelative(2.0f)
            close()
            moveTo(17.0f, 7.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineToRelative(1.9f)
            horizontalLineToRelative(4.0f)
            curveToRelative(1.71f, 0.0f, 3.1f, 1.39f, 3.1f, 3.1f)
            reflectiveCurveToRelative(-1.39f, 3.1f, -3.1f, 3.1f)
            horizontalLineToRelative(-4.0f)
            verticalLineTo(17.0f)
            horizontalLineToRelative(4.0f)
            curveToRelative(2.76f, 0.0f, 5.0f, -2.24f, 5.0f, -5.0f)
            reflectiveCurveToRelative(-2.24f, -5.0f, -5.0f, -5.0f)
            close()
        }
    }

    /** Outlined.Search（来自 material-icons 1.7.8 的矢量路径）。 */
    val Search: ImageVector = icon("Search") {
        ngaPath {
            moveTo(15.5f, 14.0f)
            horizontalLineToRelative(-0.79f)
            lineToRelative(-0.28f, -0.27f)
            curveTo(15.41f, 12.59f, 16.0f, 11.11f, 16.0f, 9.5f)
            curveTo(16.0f, 5.91f, 13.09f, 3.0f, 9.5f, 3.0f)
            reflectiveCurveTo(3.0f, 5.91f, 3.0f, 9.5f)
            reflectiveCurveTo(5.91f, 16.0f, 9.5f, 16.0f)
            curveToRelative(1.61f, 0.0f, 3.09f, -0.59f, 4.23f, -1.57f)
            lineToRelative(0.27f, 0.28f)
            verticalLineToRelative(0.79f)
            lineToRelative(5.0f, 4.99f)
            lineTo(20.49f, 19.0f)
            lineToRelative(-4.99f, -5.0f)
            close()
            moveTo(9.5f, 14.0f)
            curveTo(7.01f, 14.0f, 5.0f, 11.99f, 5.0f, 9.5f)
            reflectiveCurveTo(7.01f, 5.0f, 9.5f, 5.0f)
            reflectiveCurveTo(14.0f, 7.01f, 14.0f, 9.5f)
            reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
            close()
        }
    }

    /** Outlined.FilterList（来自 material-icons 1.7.8 的矢量路径）：搜索页顶栏「过滤」开关。 */
    val FilterList: ImageVector = icon("FilterList") {
        ngaPath {
            moveTo(10.0f, 18.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineToRelative(2.0f)
            close()
            moveTo(3.0f, 6.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(18.0f)
            verticalLineTo(6.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(6.0f, 13.0f)
            horizontalLineToRelative(12.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(6.0f)
            verticalLineToRelative(2.0f)
            close()
        }
    }

    /** Outlined.Star（来自 material-icons 1.7.8 的矢量路径）。 */
    val Star: ImageVector = icon("Star") {
        ngaPath {
            moveTo(12.0f, 17.27f)
            lineTo(18.18f, 21.0f)
            lineToRelative(-1.64f, -7.03f)
            lineTo(22.0f, 9.24f)
            lineToRelative(-7.19f, -0.61f)
            lineTo(12.0f, 2.0f)
            lineTo(9.19f, 8.63f)
            lineTo(2.0f, 9.24f)
            lineToRelative(5.46f, 4.73f)
            lineTo(5.82f, 21.0f)
            lineTo(12.0f, 17.27f)
            close()
        }
    }

    /** Outlined.MoreVert（来自 material-icons 1.7.8 的矢量路径）。 */
    val MoreVert: ImageVector = icon("MoreVert") {
        ngaPath {
            moveTo(12.0f, 8.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            reflectiveCurveToRelative(-2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            close()
            moveTo(12.0f, 10.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(12.0f, 16.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
        }
    }

    /** Outlined.Refresh（来自 material-icons 1.7.8 的矢量路径）。 */
    val Refresh: ImageVector = icon("Refresh") {
        ngaPath {
            moveTo(17.65f, 6.35f)
            curveTo(16.2f, 4.9f, 14.21f, 4.0f, 12.0f, 4.0f)
            curveToRelative(-4.42f, 0.0f, -7.99f, 3.58f, -7.99f, 8.0f)
            reflectiveCurveToRelative(3.57f, 8.0f, 7.99f, 8.0f)
            curveToRelative(3.73f, 0.0f, 6.84f, -2.55f, 7.73f, -6.0f)
            horizontalLineToRelative(-2.08f)
            curveToRelative(-0.82f, 2.33f, -3.04f, 4.0f, -5.65f, 4.0f)
            curveToRelative(-3.31f, 0.0f, -6.0f, -2.69f, -6.0f, -6.0f)
            reflectiveCurveToRelative(2.69f, -6.0f, 6.0f, -6.0f)
            curveToRelative(1.66f, 0.0f, 3.14f, 0.69f, 4.22f, 1.78f)
            lineTo(13.0f, 11.0f)
            horizontalLineToRelative(7.0f)
            verticalLineTo(4.0f)
            lineToRelative(-2.35f, 2.35f)
            close()
        }
    }

    /** Outlined.Notifications（来自 material-icons 1.7.8 的矢量路径）。 */
    val Notifications: ImageVector = icon("Notifications") {
        ngaPath {
            moveTo(12.0f, 22.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            horizontalLineToRelative(-4.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            close()
            moveTo(18.0f, 16.0f)
            verticalLineToRelative(-5.0f)
            curveToRelative(0.0f, -3.07f, -1.63f, -5.64f, -4.5f, -6.32f)
            lineTo(13.5f, 4.0f)
            curveToRelative(0.0f, -0.83f, -0.67f, -1.5f, -1.5f, -1.5f)
            reflectiveCurveToRelative(-1.5f, 0.67f, -1.5f, 1.5f)
            verticalLineToRelative(0.68f)
            curveTo(7.64f, 5.36f, 6.0f, 7.92f, 6.0f, 11.0f)
            verticalLineToRelative(5.0f)
            lineToRelative(-2.0f, 2.0f)
            verticalLineToRelative(1.0f)
            horizontalLineToRelative(16.0f)
            verticalLineToRelative(-1.0f)
            lineToRelative(-2.0f, -2.0f)
            close()
            moveTo(16.0f, 17.0f)
            lineTo(8.0f, 17.0f)
            verticalLineToRelative(-6.0f)
            curveToRelative(0.0f, -2.48f, 1.51f, -4.5f, 4.0f, -4.5f)
            reflectiveCurveToRelative(4.0f, 2.02f, 4.0f, 4.5f)
            verticalLineToRelative(6.0f)
            close()
        }
    }

    /** Outlined.ArrowBack（来自 material-icons 1.7.8 的矢量路径）：顶栏返回键。 */
    val ArrowBack: ImageVector = icon("ArrowBack") {
        ngaPath {
            moveTo(20.0f, 11.0f)
            horizontalLineTo(7.83f)
            lineToRelative(5.59f, -5.59f)
            lineTo(12.0f, 4.0f)
            lineToRelative(-8.0f, 8.0f)
            lineToRelative(8.0f, 8.0f)
            lineToRelative(1.41f, -1.41f)
            lineTo(7.83f, 13.0f)
            horizontalLineTo(20.0f)
            verticalLineToRelative(-2.0f)
            close()
        }
    }

    /** Outlined.Mail（来自 material-icons 1.7.8 的矢量路径）。 */
    val Mail: ImageVector = icon("Mail") {
        ngaPath {
            moveTo(22.0f, 6.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(22.0f, 6.0f)
            close()
            moveTo(20.0f, 6.0f)
            lineToRelative(-8.0f, 4.99f)
            lineTo(4.0f, 6.0f)
            horizontalLineToRelative(16.0f)
            close()
            moveTo(20.0f, 18.0f)
            lineTo(4.0f, 18.0f)
            lineTo(4.0f, 8.0f)
            lineToRelative(8.0f, 5.0f)
            lineToRelative(8.0f, -5.0f)
            verticalLineToRelative(10.0f)
            close()
        }
    }

    /** Outlined.People（来自 material-icons 1.7.8 的矢量路径）。 */
    val People: ImageVector = icon("People") {
        ngaPath {
            moveTo(9.0f, 13.75f)
            curveToRelative(-2.34f, 0.0f, -7.0f, 1.17f, -7.0f, 3.5f)
            lineTo(2.0f, 19.0f)
            horizontalLineToRelative(14.0f)
            verticalLineToRelative(-1.75f)
            curveToRelative(0.0f, -2.33f, -4.66f, -3.5f, -7.0f, -3.5f)
            close()
            moveTo(4.34f, 17.0f)
            curveToRelative(0.84f, -0.58f, 2.87f, -1.25f, 4.66f, -1.25f)
            reflectiveCurveToRelative(3.82f, 0.67f, 4.66f, 1.25f)
            lineTo(4.34f, 17.0f)
            close()
            moveTo(9.0f, 12.0f)
            curveToRelative(1.93f, 0.0f, 3.5f, -1.57f, 3.5f, -3.5f)
            reflectiveCurveTo(10.93f, 5.0f, 9.0f, 5.0f)
            reflectiveCurveTo(5.5f, 6.57f, 5.5f, 8.5f)
            reflectiveCurveTo(7.07f, 12.0f, 9.0f, 12.0f)
            close()
            moveTo(9.0f, 7.0f)
            curveToRelative(0.83f, 0.0f, 1.5f, 0.67f, 1.5f, 1.5f)
            reflectiveCurveTo(9.83f, 10.0f, 9.0f, 10.0f)
            reflectiveCurveToRelative(-1.5f, -0.67f, -1.5f, -1.5f)
            reflectiveCurveTo(8.17f, 7.0f, 9.0f, 7.0f)
            close()
            moveTo(16.04f, 13.81f)
            curveToRelative(1.16f, 0.84f, 1.96f, 1.96f, 1.96f, 3.44f)
            lineTo(18.0f, 19.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(-1.75f)
            curveToRelative(0.0f, -2.02f, -3.5f, -3.17f, -5.96f, -3.44f)
            close()
            moveTo(15.0f, 12.0f)
            curveToRelative(1.93f, 0.0f, 3.5f, -1.57f, 3.5f, -3.5f)
            reflectiveCurveTo(16.93f, 5.0f, 15.0f, 5.0f)
            curveToRelative(-0.54f, 0.0f, -1.04f, 0.13f, -1.5f, 0.35f)
            curveToRelative(0.63f, 0.89f, 1.0f, 1.98f, 1.0f, 3.15f)
            reflectiveCurveToRelative(-0.37f, 2.26f, -1.0f, 3.15f)
            curveToRelative(0.46f, 0.22f, 0.96f, 0.35f, 1.5f, 0.35f)
            close()
        }
    }

    /** Outlined.BrokenImage（来自 material-icons 1.7.8 的矢量路径）：图片加载失败占位。 */
    val BrokenImage: ImageVector = icon("BrokenImage") {
        ngaPath {
            moveTo(21.0f, 5.0f)
            verticalLineToRelative(6.59f)
            lineToRelative(-3.0f, -3.01f)
            lineToRelative(-4.0f, 4.01f)
            lineToRelative(-4.0f, -4.0f)
            lineToRelative(-4.0f, 4.0f)
            lineToRelative(-3.0f, -3.01f)
            verticalLineTo(5.0f)
            curveToRelative(0.0f, -1.1f, 0.9f, -2.0f, 2.0f, -2.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, 0.9f, 2.0f, 2.0f)
            close()
            moveToRelative(-3.0f, 6.42f)
            lineToRelative(3.0f, 3.01f)
            verticalLineTo(19.0f)
            curveToRelative(0.0f, 1.1f, -0.9f, 2.0f, -2.0f, 2.0f)
            horizontalLineTo(5.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
            verticalLineToRelative(-6.58f)
            lineToRelative(3.0f, 2.99f)
            lineToRelative(4.0f, -4.0f)
            lineToRelative(4.0f, 4.0f)
            lineToRelative(4.0f, -3.99f)
            close()
        }
    }
}