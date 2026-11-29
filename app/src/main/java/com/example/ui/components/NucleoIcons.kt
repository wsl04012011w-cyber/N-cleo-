package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object NucleoIcons {
    private val black = SolidColor(Color.Black)

    val ArrowUpward: ImageVector by lazy {
        materialIcon("ArrowUpward") {
            path(fill = black) {
                moveTo(4f, 12f); lineTo(5.41f, 13.41f); lineTo(11f, 7.83f); verticalLineTo(20f)
                horizontalLineTo(13f); verticalLineTo(7.83f); lineTo(18.58f, 13.42f)
                lineTo(20f, 12f); lineTo(12f, 4f); close()
            }
        }
    }

    val AutoAwesome: ImageVector by lazy {
        materialIcon("AutoAwesome") {
            path(fill = black) {
                moveTo(19f, 9f); lineTo(20.25f, 6.25f); lineTo(23f, 5f); lineTo(20.25f, 3.75f)
                lineTo(19f, 1f); lineTo(17.75f, 3.75f); lineTo(15f, 5f); lineTo(17.75f, 6.25f); close()
                moveTo(11.5f, 9.5f); lineTo(9f, 4f); lineTo(6.5f, 9.5f); lineTo(1f, 12f)
                lineTo(6.5f, 14.5f); lineTo(9f, 20f); lineTo(11.5f, 14.5f); lineTo(17f, 12f); close()
                moveTo(19f, 15f); lineTo(17.75f, 17.75f); lineTo(15f, 19f); lineTo(17.75f, 20.25f)
                lineTo(19f, 23f); lineTo(20.25f, 20.25f); lineTo(23f, 19f); lineTo(20.25f, 17.75f); close()
            }
        }
    }

    val Bolt: ImageVector by lazy {
        materialIcon("Bolt") {
            path(fill = black) {
                moveTo(11f, 21f); lineTo(10f, 21f); lineTo(11f, 14f); horizontalLineTo(7.5f)
                curveTo(6.92f, 14f, 6.93f, 13.68f, 7.12f, 13.34f); lineTo(13f, 3f); horizontalLineTo(14f)
                lineTo(13f, 10f); horizontalLineTo(16.5f); curveTo(17f, 10f, 17.06f, 10.33f, 16.92f, 10.6f)
                lineTo(11f, 21f); close()
            }
        }
    }

    val ChatBubble: ImageVector by lazy {
        materialIcon("ChatBubble") {
            path(fill = black) {
                moveTo(20f, 2f); horizontalLineTo(4f); curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
                verticalLineTo(22f); lineTo(6f, 18f); horizontalLineTo(20f)
                curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); verticalLineTo(4f)
                curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); close()
            }
        }
    }

    val ChatBubbleOutline: ImageVector by lazy {
        materialIcon("ChatBubbleOutline") {
            path(fill = black) {
                moveTo(20f, 2f); horizontalLineTo(4f); curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f)
                verticalLineTo(22f); lineTo(6f, 18f); horizontalLineTo(20f)
                curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); verticalLineTo(4f)
                curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); close()
                moveTo(20f, 16f); horizontalLineTo(6f); lineTo(4f, 18f); verticalLineTo(4f)
                horizontalLineTo(20f); verticalLineTo(16f); close()
            }
        }
    }

    val CheckCircle: ImageVector by lazy {
        materialIcon("CheckCircle") {
            path(fill = black) {
                moveTo(12f, 2f); curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
                curveTo(2f, 17.52f, 6.48f, 22f, 12f, 22f); curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
                curveTo(22f, 6.48f, 17.52f, 2f, 12f, 2f); close()
                moveTo(10f, 17f); lineTo(5f, 12f); lineTo(6.41f, 10.59f)
                lineTo(10f, 14.17f); lineTo(17.59f, 6.58f); lineTo(19f, 8f); lineTo(10f, 17f); close()
            }
        }
    }

    val Cloud: ImageVector by lazy {
        materialIcon("Cloud") {
            path(fill = black) {
                moveTo(19.35f, 10.04f); curveTo(18.67f, 6.59f, 15.64f, 4f, 12f, 4f)
                curveTo(9.11f, 4f, 6.6f, 5.64f, 5.35f, 8.04f)
                curveTo(2.34f, 8.36f, 0f, 10.91f, 0f, 14f)
                curveTo(0f, 17.31f, 2.69f, 20f, 6f, 20f); horizontalLineTo(19f)
                curveTo(21.76f, 20f, 24f, 17.76f, 24f, 15f)
                curveTo(24f, 12.36f, 21.95f, 10.22f, 19.35f, 10.04f); close()
                moveTo(19f, 18f); horizontalLineTo(6f); curveTo(3.79f, 18f, 2f, 16.21f, 2f, 14f)
                curveTo(2f, 11.95f, 3.53f, 10.24f, 5.56f, 10.03f); lineTo(6.63f, 9.92f)
                lineTo(7.13f, 8.97f); curveTo(8.08f, 7.14f, 9.94f, 6f, 12f, 6f)
                curveTo(14.62f, 6f, 16.88f, 7.86f, 17.39f, 10.43f); lineTo(17.69f, 11.93f)
                lineTo(19.22f, 12.04f); curveTo(20.78f, 12.14f, 22f, 13.45f, 22f, 15f)
                curveTo(22f, 16.65f, 20.65f, 18f, 19f, 18f); close()
            }
        }
    }

    val CloudDownload: ImageVector by lazy {
        materialIcon("CloudDownload") {
            path(fill = black) {
                moveTo(19.35f, 10.04f); curveTo(18.67f, 6.59f, 15.64f, 4f, 12f, 4f)
                curveTo(9.11f, 4f, 6.6f, 5.64f, 5.35f, 8.04f)
                curveTo(2.34f, 8.36f, 0f, 10.91f, 0f, 14f)
                curveTo(0f, 17.31f, 2.69f, 20f, 6f, 20f); horizontalLineTo(19f)
                curveTo(21.76f, 20f, 24f, 17.76f, 24f, 15f)
                curveTo(24f, 12.36f, 21.95f, 10.22f, 19.35f, 10.04f); close()
                moveTo(19f, 18f); horizontalLineTo(6f); curveTo(3.79f, 18f, 2f, 16.21f, 2f, 14f)
                curveTo(2f, 11.95f, 3.53f, 10.24f, 5.56f, 10.03f); lineTo(6.63f, 9.92f)
                lineTo(7.13f, 8.97f); curveTo(8.08f, 7.14f, 9.94f, 6f, 12f, 6f)
                curveTo(14.62f, 6f, 16.88f, 7.86f, 17.39f, 10.43f); lineTo(17.69f, 11.93f)
                lineTo(19.22f, 12.04f); curveTo(20.78f, 12.14f, 22f, 13.45f, 22f, 15f)
                curveTo(22f, 16.65f, 20.65f, 18f, 19f, 18f); close()
                moveTo(13.45f, 10f); horizontalLineTo(10.55f); verticalLineTo(13f)
                horizontalLineTo(8f); lineTo(12f, 17f); lineTo(16f, 13f); horizontalLineTo(13.45f); close()
            }
        }
    }

    val Code: ImageVector by lazy {
        materialIcon("Code") {
            path(fill = black) {
                moveTo(9.4f, 16.6f); lineTo(4.8f, 12f); lineTo(9.4f, 7.4f); lineTo(8f, 6f)
                lineTo(2f, 12f); lineTo(8f, 18f); close()
                moveTo(14.6f, 16.6f); lineTo(19.2f, 12f); lineTo(14.6f, 7.4f); lineTo(16f, 6f)
                lineTo(22f, 12f); lineTo(16f, 18f); close()
            }
        }
    }

    val ContentCopy: ImageVector by lazy {
        materialIcon("ContentCopy") {
            path(fill = black) {
                moveTo(16f, 1f); horizontalLineTo(4f); curveTo(2.9f, 1f, 2f, 1.9f, 2f, 3f)
                verticalLineTo(17f); horizontalLineTo(4f); verticalLineTo(3f); horizontalLineTo(16f); verticalLineTo(1f); close()
                moveTo(19f, 5f); horizontalLineTo(8f); curveTo(6.9f, 5f, 6f, 5.9f, 6f, 7f)
                verticalLineTo(21f); curveTo(6f, 22.1f, 6.9f, 23f, 8f, 23f); horizontalLineTo(19f)
                curveTo(20.1f, 23f, 21f, 22.1f, 21f, 21f); verticalLineTo(7f)
                curveTo(21f, 5.9f, 20.1f, 5f, 19f, 5f); close()
                moveTo(19f, 21f); horizontalLineTo(8f); verticalLineTo(7f); horizontalLineTo(19f); verticalLineTo(21f); close()
            }
        }
    }

    val DeleteOutline: ImageVector by lazy {
        materialIcon("DeleteOutline") {
            path(fill = black) {
                moveTo(6f, 19f); curveTo(6f, 20.1f, 6.9f, 21f, 8f, 21f); horizontalLineTo(16f)
                curveTo(17.1f, 21f, 18f, 20.1f, 18f, 19f); verticalLineTo(7f); horizontalLineTo(6f); verticalLineTo(19f); close()
                moveTo(8f, 9f); horizontalLineTo(16f); verticalLineTo(19f); horizontalLineTo(8f); verticalLineTo(9f); close()
                moveTo(15.5f, 4f); lineTo(14.5f, 3f); horizontalLineTo(9.5f); lineTo(8.5f, 4f)
                horizontalLineTo(5f); verticalLineTo(6f); horizontalLineTo(19f); verticalLineTo(4f); horizontalLineTo(15.5f); close()
            }
        }
    }

    val DeleteSweep: ImageVector by lazy {
        materialIcon("DeleteSweep") {
            path(fill = black) {
                moveTo(15f, 16f); horizontalLineTo(19f); verticalLineTo(18f); horizontalLineTo(15f); close()
                moveTo(15f, 8f); horizontalLineTo(22f); verticalLineTo(10f); horizontalLineTo(15f); close()
                moveTo(15f, 12f); horizontalLineTo(21f); verticalLineTo(14f); horizontalLineTo(15f); close()
                moveTo(3f, 18f); curveTo(3f, 19.1f, 3.9f, 20f, 5f, 20f); horizontalLineTo(11f)
                curveTo(12.1f, 20f, 13f, 19.1f, 13f, 18f); verticalLineTo(8f); horizontalLineTo(3f); verticalLineTo(18f); close()
                moveTo(14f, 5f); horizontalLineTo(11f); lineTo(10f, 4f); horizontalLineTo(6f)
                lineTo(5f, 5f); horizontalLineTo(2f); verticalLineTo(7f); horizontalLineTo(14f); verticalLineTo(5f); close()
            }
        }
    }

    val Description: ImageVector by lazy {
        materialIcon("Description") {
            path(fill = black) {
                moveTo(8f, 16f); horizontalLineTo(16f); verticalLineTo(18f); horizontalLineTo(8f); close()
                moveTo(8f, 12f); horizontalLineTo(16f); verticalLineTo(14f); horizontalLineTo(8f); close()
                moveTo(14f, 2f); horizontalLineTo(6f); curveTo(4.9f, 2f, 4f, 2.9f, 4f, 4f)
                verticalLineTo(20f); curveTo(4f, 21.1f, 4.89f, 22f, 5.99f, 22f); horizontalLineTo(18f)
                curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f); verticalLineTo(8f); lineTo(14f, 2f); close()
                moveTo(18f, 20f); horizontalLineTo(6f); verticalLineTo(4f); horizontalLineTo(13f)
                verticalLineTo(9f); horizontalLineTo(18f); verticalLineTo(20f); close()
            }
        }
    }

    val Download: ImageVector by lazy {
        materialIcon("Download") {
            path(fill = black) {
                moveTo(19f, 9f); horizontalLineTo(15f); verticalLineTo(3f); horizontalLineTo(9f)
                verticalLineTo(9f); horizontalLineTo(5f); lineTo(12f, 16f); lineTo(19f, 9f); close()
                moveTo(5f, 18f); verticalLineTo(20f); horizontalLineTo(19f); verticalLineTo(18f); horizontalLineTo(5f); close()
            }
        }
    }

    val EditNote: ImageVector by lazy {
        materialIcon("EditNote") {
            path(fill = black) {
                moveTo(3f, 10f); horizontalLineTo(14f); verticalLineTo(12f); horizontalLineTo(3f); close()
                moveTo(3f, 6f); horizontalLineTo(14f); verticalLineTo(8f); horizontalLineTo(3f); close()
                moveTo(3f, 14f); horizontalLineTo(10f); verticalLineTo(16f); horizontalLineTo(3f); close()
                moveTo(20.56f, 12.1f); lineTo(19.44f, 10.98f)
                curveTo(19.24f, 10.78f, 18.92f, 10.78f, 18.72f, 10.98f)
                lineTo(18f, 11.7f); lineTo(19.84f, 13.54f); lineTo(20.56f, 12.82f)
                curveTo(20.76f, 12.62f, 20.76f, 12.3f, 20.56f, 12.1f); close()
                moveTo(12f, 17.7f); verticalLineTo(19.54f); horizontalLineTo(13.84f)
                lineTo(19.3f, 14.08f); lineTo(17.46f, 12.24f); lineTo(12f, 17.7f); close()
            }
        }
    }

    val ExpandLess: ImageVector by lazy {
        materialIcon("ExpandLess") {
            path(fill = black) {
                moveTo(12f, 8f); lineTo(6f, 14f); lineTo(7.41f, 15.41f)
                lineTo(12f, 10.83f); lineTo(16.59f, 15.41f); lineTo(18f, 14f); close()
            }
        }
    }

    val ExpandMore: ImageVector by lazy {
        materialIcon("ExpandMore") {
            path(fill = black) {
                moveTo(16.59f, 8.59f); lineTo(12f, 13.17f); lineTo(7.41f, 8.59f)
                lineTo(6f, 10f); lineTo(12f, 16f); lineTo(18f, 10f); close()
            }
        }
    }

    val FolderOpen: ImageVector by lazy {
        materialIcon("FolderOpen") {
            path(fill = black) {
                moveTo(20f, 6f); horizontalLineTo(12f); lineTo(10f, 4f); horizontalLineTo(4f)
                curveTo(2.9f, 4f, 2.01f, 4.9f, 2.01f, 6f); lineTo(2f, 18f)
                curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f); horizontalLineTo(20f)
                curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f); verticalLineTo(8f)
                curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f); close()
                moveTo(20f, 18f); horizontalLineTo(4f); verticalLineTo(8f); horizontalLineTo(20f); verticalLineTo(18f); close()
            }
        }
    }

    val Image: ImageVector by lazy {
        materialIcon("Image") {
            path(fill = black) {
                moveTo(19f, 5f); verticalLineTo(19f); horizontalLineTo(5f); verticalLineTo(5f); horizontalLineTo(19f)
                moveTo(19f, 3f); horizontalLineTo(5f); curveTo(3.9f, 3f, 3f, 3.9f, 3f, 5f)
                verticalLineTo(19f); curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f); horizontalLineTo(19f)
                curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f); verticalLineTo(5f)
                curveTo(21f, 3.9f, 20.1f, 3f, 19f, 3f); close()
                moveTo(14.14f, 11.86f); lineTo(11.14f, 15.73f); lineTo(9f, 13.14f)
                lineTo(6f, 17f); horizontalLineTo(18f); lineTo(14.14f, 11.86f); close()
            }
        }
    }

    val Lightbulb: ImageVector by lazy {
        materialIcon("Lightbulb") {
            path(fill = black) {
                moveTo(9f, 21f); curveTo(9f, 21.5f, 9.4f, 22f, 10f, 22f); horizontalLineTo(14f)
                curveTo(14.6f, 22f, 15f, 21.5f, 15f, 21f); verticalLineTo(20f); horizontalLineTo(9f); verticalLineTo(21f); close()
                moveTo(12f, 2f); curveTo(8.1f, 2f, 5f, 5.1f, 5f, 9f)
                curveTo(5f, 11.4f, 6.2f, 13.5f, 8f, 14.7f); verticalLineTo(17f)
                curveTo(8f, 17.5f, 8.4f, 18f, 9f, 18f); horizontalLineTo(15f)
                curveTo(15.6f, 18f, 16f, 17.5f, 16f, 17f); verticalLineTo(14.7f)
                curveTo(17.8f, 13.4f, 19f, 11.3f, 19f, 9f)
                curveTo(19f, 5.1f, 15.9f, 2f, 12f, 2f); close()
            }
        }
    }

    val LightbulbOutlined: ImageVector by lazy {
        materialIcon("LightbulbOutlined") {
            path(fill = black) {
                moveTo(9f, 21f); curveTo(9f, 21.55f, 9.45f, 22f, 10f, 22f); horizontalLineTo(14f)
                curveTo(14.55f, 22f, 15f, 21.55f, 15f, 21f); verticalLineTo(20f); horizontalLineTo(9f); verticalLineTo(21f); close()
                moveTo(12f, 2f); curveTo(8.14f, 2f, 5f, 5.14f, 5f, 9f)
                curveTo(5f, 11.38f, 6.19f, 13.47f, 8f, 14.74f); verticalLineTo(17f)
                curveTo(8f, 17.55f, 8.45f, 18f, 9f, 18f); horizontalLineTo(15f)
                curveTo(15.55f, 18f, 16f, 17.55f, 16f, 17f); verticalLineTo(14.74f)
                curveTo(17.81f, 13.47f, 19f, 11.38f, 19f, 9f)
                curveTo(19f, 5.14f, 15.86f, 2f, 12f, 2f); close()
                moveTo(14.85f, 13.1f); lineTo(14f, 13.7f); verticalLineTo(16f); horizontalLineTo(10f)
                verticalLineTo(13.7f); lineTo(9.15f, 13.1f)
                curveTo(7.8f, 12.16f, 7f, 10.63f, 7f, 9f)
                curveTo(7f, 6.24f, 9.24f, 4f, 12f, 4f)
                curveTo(14.76f, 4f, 17f, 6.24f, 17f, 9f)
                curveTo(17f, 10.63f, 16.2f, 12.16f, 14.85f, 13.1f); close()
            }
        }
    }

    val Link: ImageVector by lazy {
        materialIcon("Link") {
            path(fill = black) {
                moveTo(3.9f, 12f); curveTo(3.9f, 10.29f, 5.29f, 8.9f, 7f, 8.9f); horizontalLineTo(11f)
                verticalLineTo(7f); horizontalLineTo(7f); curveTo(4.24f, 7f, 2f, 9.24f, 2f, 12f)
                curveTo(2f, 14.76f, 4.24f, 17f, 7f, 17f); horizontalLineTo(11f); verticalLineTo(15.1f)
                horizontalLineTo(7f); curveTo(5.29f, 15.1f, 3.9f, 13.71f, 3.9f, 12f); close()
                moveTo(8f, 13f); horizontalLineTo(16f); verticalLineTo(11f); horizontalLineTo(8f); verticalLineTo(13f); close()
                moveTo(17f, 7f); horizontalLineTo(13f); verticalLineTo(8.9f); horizontalLineTo(17f)
                curveTo(18.71f, 8.9f, 20.1f, 10.29f, 20.1f, 12f)
                curveTo(20.1f, 13.71f, 18.71f, 15.1f, 17f, 15.1f); horizontalLineTo(13f)
                verticalLineTo(17f); horizontalLineTo(17f); curveTo(19.76f, 17f, 22f, 14.76f, 22f, 12f)
                curveTo(22f, 9.24f, 19.76f, 7f, 17f, 7f); close()
            }
        }
    }

    val Memory: ImageVector by lazy {
        materialIcon("Memory") {
            path(fill = black) {
                moveTo(15f, 9f); horizontalLineTo(9f); verticalLineTo(15f); horizontalLineTo(15f); verticalLineTo(9f); close()
                moveTo(13f, 13f); horizontalLineTo(11f); verticalLineTo(11f); horizontalLineTo(13f); verticalLineTo(13f); close()
                moveTo(21f, 11f); verticalLineTo(9f); horizontalLineTo(19f); verticalLineTo(7f)
                curveTo(19f, 5.9f, 18.1f, 5f, 17f, 5f); horizontalLineTo(15f); verticalLineTo(3f)
                horizontalLineTo(13f); verticalLineTo(5f); horizontalLineTo(11f); verticalLineTo(3f)
                horizontalLineTo(9f); verticalLineTo(5f); horizontalLineTo(7f)
                curveTo(5.9f, 5f, 5f, 5.9f, 5f, 7f); verticalLineTo(9f); horizontalLineTo(3f)
                verticalLineTo(11f); horizontalLineTo(5f); verticalLineTo(13f); horizontalLineTo(3f)
                verticalLineTo(15f); horizontalLineTo(5f); verticalLineTo(17f)
                curveTo(5f, 18.1f, 5.9f, 19f, 7f, 19f); horizontalLineTo(9f); verticalLineTo(21f)
                horizontalLineTo(11f); verticalLineTo(19f); horizontalLineTo(13f); verticalLineTo(21f)
                horizontalLineTo(15f); verticalLineTo(19f); horizontalLineTo(17f)
                curveTo(18.1f, 19f, 19f, 18.1f, 19f, 17f); verticalLineTo(15f); horizontalLineTo(21f)
                verticalLineTo(13f); horizontalLineTo(19f); verticalLineTo(11f); horizontalLineTo(21f); close()
                moveTo(17f, 17f); horizontalLineTo(7f); verticalLineTo(7f); horizontalLineTo(17f); verticalLineTo(17f); close()
            }
        }
    }

    val MemoryOutlined: ImageVector get() = Memory

    val MoreHoriz: ImageVector by lazy {
        materialIcon("MoreHoriz") {
            path(fill = black) {
                moveTo(6f, 10f); curveTo(4.9f, 10f, 4f, 10.9f, 4f, 12f); curveTo(4f, 13.1f, 4.9f, 14f, 6f, 14f)
                curveTo(7.1f, 14f, 8f, 13.1f, 8f, 12f); curveTo(8f, 10.9f, 7.1f, 10f, 6f, 10f); close()
                moveTo(18f, 10f); curveTo(16.9f, 10f, 16f, 10.9f, 16f, 12f); curveTo(16f, 13.1f, 16.9f, 14f, 18f, 14f)
                curveTo(19.1f, 14f, 20f, 13.1f, 20f, 12f); curveTo(20f, 10.9f, 19.1f, 10f, 18f, 10f); close()
                moveTo(12f, 10f); curveTo(10.9f, 10f, 10f, 10.9f, 10f, 12f); curveTo(10f, 13.1f, 10.9f, 14f, 12f, 14f)
                curveTo(13.1f, 14f, 14f, 13.1f, 14f, 12f); curveTo(14f, 10.9f, 13.1f, 10f, 12f, 10f); close()
            }
        }
    }

    val OpenInNew: ImageVector by lazy {
        materialIcon("OpenInNew", autoMirror = true) {
            path(fill = black) {
                moveTo(19f, 19f); horizontalLineTo(5f); verticalLineTo(5f); horizontalLineTo(12f)
                verticalLineTo(3f); horizontalLineTo(5f); curveTo(3.89f, 3f, 3f, 3.9f, 3f, 5f)
                verticalLineTo(19f); curveTo(3f, 20.1f, 3.89f, 21f, 5f, 21f); horizontalLineTo(19f)
                curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f); verticalLineTo(12f); horizontalLineTo(19f)
                verticalLineTo(19f); close()
                moveTo(14f, 3f); verticalLineTo(5f); horizontalLineTo(17.59f); lineTo(7.76f, 14.83f)
                lineTo(9.17f, 16.24f); lineTo(19f, 6.41f); verticalLineTo(10f); horizontalLineTo(21f)
                verticalLineTo(3f); horizontalLineTo(14f); close()
            }
        }
    }

    val Psychology: ImageVector by lazy {
        materialIcon("Psychology") {
            path(fill = black) {
                moveTo(13f, 8.57f); curveTo(13.79f, 8.57f, 14.43f, 9.21f, 14.43f, 10f)
                curveTo(14.43f, 10.79f, 13.79f, 11.43f, 13f, 11.43f)
                curveTo(12.21f, 11.43f, 11.57f, 10.79f, 11.57f, 10f)
                curveTo(11.57f, 9.21f, 12.21f, 8.57f, 13f, 8.57f); close()
                moveTo(13f, 3f); curveTo(9.25f, 3f, 6.2f, 5.94f, 6.02f, 9.64f)
                lineTo(4.1f, 12.2f); curveTo(3.85f, 12.53f, 4.09f, 13f, 4.5f, 13f)
                horizontalLineTo(6f); verticalLineTo(16f); curveTo(6f, 17.1f, 6.9f, 18f, 8f, 18f)
                horizontalLineTo(9f); verticalLineTo(21f); horizontalLineTo(16f); verticalLineTo(16.32f)
                curveTo(18.42f, 15.17f, 20f, 12.79f, 20f, 10f)
                curveTo(20f, 6.13f, 16.87f, 3f, 13f, 3f); close()
                moveTo(16f, 10.57f); lineTo(15.27f, 10.67f); lineTo(14.88f, 11.3f)
                lineTo(15.29f, 11.9f); lineTo(14.49f, 12.7f); lineTo(13.89f, 12.29f)
                lineTo(13.27f, 12.68f); lineTo(13.17f, 13.41f); horizontalLineTo(12.04f)
                lineTo(11.94f, 12.68f); lineTo(11.31f, 12.29f); lineTo(10.71f, 12.7f)
                lineTo(9.91f, 11.9f); lineTo(10.32f, 11.3f); lineTo(9.93f, 10.67f)
                lineTo(9.2f, 10.57f); verticalLineTo(9.43f); lineTo(9.93f, 9.33f)
                lineTo(10.32f, 8.7f); lineTo(9.91f, 8.1f); lineTo(10.71f, 7.3f)
                lineTo(11.31f, 7.71f); lineTo(11.94f, 7.32f); lineTo(12.04f, 6.59f)
                horizontalLineTo(13.17f); lineTo(13.27f, 7.32f); lineTo(13.89f, 7.71f)
                lineTo(14.49f, 7.3f); lineTo(15.29f, 8.1f); lineTo(14.88f, 8.7f)
                lineTo(15.27f, 9.33f); lineTo(16f, 9.43f); verticalLineTo(10.57f); close()
            }
        }
    }

    val PsychologyOutlined: ImageVector get() = Psychology

    val School: ImageVector by lazy {
        materialIcon("School") {
            path(fill = black) {
                moveTo(5f, 13.18f); verticalLineTo(17.18f); lineTo(12f, 21f)
                lineTo(19f, 17.18f); verticalLineTo(13.18f); lineTo(12f, 17f); lineTo(5f, 13.18f); close()
                moveTo(12f, 3f); lineTo(1f, 9f); lineTo(12f, 15f); lineTo(21f, 10.09f)
                verticalLineTo(17f); horizontalLineTo(23f); verticalLineTo(9f); lineTo(12f, 3f); close()
            }
        }
    }

    val SettingsOutlined: ImageVector by lazy {
        materialIcon("SettingsOutlined") {
            path(fill = black) {
                moveTo(19.43f, 12.98f); curveTo(19.47f, 12.66f, 19.5f, 12.34f, 19.5f, 12f)
                curveTo(19.5f, 11.66f, 19.47f, 11.34f, 19.43f, 11.02f); lineTo(21.54f, 9.37f)
                curveTo(21.73f, 9.22f, 21.78f, 8.95f, 21.66f, 8.73f); lineTo(19.66f, 5.27f)
                curveTo(19.54f, 5.05f, 19.27f, 4.97f, 19.05f, 5.05f); lineTo(16.56f, 6.05f)
                curveTo(16.04f, 5.65f, 15.48f, 5.32f, 14.87f, 5.07f); lineTo(14.49f, 2.42f)
                curveTo(14.46f, 2.18f, 14.25f, 2f, 14f, 2f); horizontalLineTo(10f)
                curveTo(9.75f, 2f, 9.54f, 2.18f, 9.51f, 2.42f); lineTo(9.13f, 5.07f)
                curveTo(8.52f, 5.32f, 7.96f, 5.66f, 7.44f, 6.05f); lineTo(4.95f, 5.05f)
                curveTo(4.72f, 4.96f, 4.46f, 5.05f, 4.34f, 5.27f); lineTo(2.34f, 8.73f)
                curveTo(2.21f, 8.95f, 2.27f, 9.22f, 2.46f, 9.37f); lineTo(4.57f, 11.02f)
                curveTo(4.53f, 11.34f, 4.5f, 11.67f, 4.5f, 12f)
                curveTo(4.5f, 12.33f, 4.53f, 12.66f, 4.57f, 12.98f); lineTo(2.46f, 14.63f)
                curveTo(2.27f, 14.78f, 2.22f, 15.05f, 2.34f, 15.27f); lineTo(4.34f, 18.73f)
                curveTo(4.46f, 18.95f, 4.73f, 19.03f, 4.95f, 18.95f); lineTo(7.44f, 17.95f)
                curveTo(7.96f, 18.35f, 8.52f, 18.68f, 9.13f, 18.93f); lineTo(9.51f, 21.58f)
                curveTo(9.54f, 21.82f, 9.75f, 22f, 10f, 22f); horizontalLineTo(14f)
                curveTo(14.25f, 22f, 14.46f, 21.82f, 14.49f, 21.58f); lineTo(14.87f, 18.93f)
                curveTo(15.48f, 18.68f, 16.04f, 18.34f, 16.56f, 17.95f); lineTo(19.05f, 18.95f)
                curveTo(19.28f, 19.04f, 19.54f, 18.95f, 19.66f, 18.73f); lineTo(21.66f, 15.27f)
                curveTo(21.78f, 15.05f, 21.73f, 14.78f, 21.54f, 14.63f); lineTo(19.43f, 12.98f); close()
                moveTo(12f, 15.5f); curveTo(10.07f, 15.5f, 8.5f, 13.93f, 8.5f, 12f)
                curveTo(8.5f, 10.07f, 10.07f, 8.5f, 12f, 8.5f)
                curveTo(13.93f, 8.5f, 15.5f, 10.07f, 15.5f, 12f)
                curveTo(15.5f, 13.93f, 13.93f, 15.5f, 12f, 15.5f); close()
            }
        }
    }

    val StarBorder: ImageVector by lazy {
        materialIcon("StarBorder") {
            path(fill = black) {
                moveTo(22f, 9.24f); lineTo(14.81f, 8.62f); lineTo(12f, 2f); lineTo(9.19f, 8.63f)
                lineTo(2f, 9.24f); lineTo(7.46f, 13.97f); lineTo(5.82f, 21f); lineTo(12f, 17.27f)
                lineTo(18.18f, 21f); lineTo(16.55f, 13.97f); lineTo(22f, 9.24f); close()
                moveTo(12f, 15.4f); lineTo(8.24f, 17.67f); lineTo(9.24f, 13.39f)
                lineTo(5.92f, 10.51f); lineTo(10.3f, 10.13f); lineTo(12f, 6.1f)
                lineTo(13.71f, 10.14f); lineTo(18.09f, 10.52f); lineTo(14.77f, 13.4f)
                lineTo(15.77f, 17.68f); lineTo(12f, 15.4f); close()
            }
        }
    }

    val Stop: ImageVector by lazy {
        materialIcon("Stop") {
            path(fill = black) {
                moveTo(6f, 6f); horizontalLineTo(18f); verticalLineTo(18f); horizontalLineTo(6f); close()
            }
        }
    }

    val Tune: ImageVector by lazy {
        materialIcon("Tune") {
            path(fill = black) {
                moveTo(3f, 17f); verticalLineTo(19f); horizontalLineTo(9f); verticalLineTo(17f); horizontalLineTo(3f); close()
                moveTo(3f, 5f); verticalLineTo(7f); horizontalLineTo(13f); verticalLineTo(5f); horizontalLineTo(3f); close()
                moveTo(13f, 21f); verticalLineTo(19f); horizontalLineTo(21f); verticalLineTo(17f); horizontalLineTo(13f); verticalLineTo(15f)
                horizontalLineTo(11f); verticalLineTo(21f); horizontalLineTo(13f); close()
                moveTo(7f, 9f); verticalLineTo(11f); horizontalLineTo(3f); verticalLineTo(13f); horizontalLineTo(7f); verticalLineTo(15f)
                horizontalLineTo(9f); verticalLineTo(9f); horizontalLineTo(7f); close()
                moveTo(21f, 13f); verticalLineTo(11f); horizontalLineTo(11f); verticalLineTo(13f); horizontalLineTo(21f); close()
                moveTo(15f, 9f); horizontalLineTo(17f); verticalLineTo(7f); horizontalLineTo(21f); verticalLineTo(5f); horizontalLineTo(17f)
                verticalLineTo(3f); horizontalLineTo(15f); verticalLineTo(9f); close()
            }
        }
    }

    val UploadFile: ImageVector by lazy {
        materialIcon("UploadFile") {
            path(fill = black) {
                moveTo(14f, 2f); horizontalLineTo(6f); curveTo(4.9f, 2f, 4.01f, 2.9f, 4.01f, 4f)
                lineTo(4f, 20f); curveTo(4f, 21.1f, 4.89f, 22f, 5.99f, 22f); horizontalLineTo(18f)
                curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f); verticalLineTo(8f); lineTo(14f, 2f); close()
                moveTo(18f, 20f); horizontalLineTo(6f); verticalLineTo(4f); horizontalLineTo(13f)
                verticalLineTo(9f); horizontalLineTo(18f); verticalLineTo(20f); close()
                moveTo(8f, 15.01f); lineTo(9.41f, 16.42f); lineTo(11f, 14.84f); verticalLineTo(19f)
                horizontalLineTo(13f); verticalLineTo(14.84f); lineTo(14.59f, 16.43f); lineTo(16f, 15.01f)
                lineTo(12.01f, 11f); lineTo(8f, 15.01f); close()
            }
        }
    }

    private inline fun materialIcon(
        name: String,
        autoMirror: Boolean = false,
        block: ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror
    ).apply(block).build()
}
