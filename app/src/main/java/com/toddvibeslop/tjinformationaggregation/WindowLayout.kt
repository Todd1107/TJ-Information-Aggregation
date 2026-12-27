package com.toddvibeslop.tjinformationaggregation

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

internal enum class WindowLayout {
    Compact, Medium, Expanded;

    val rail get() = this == Expanded
    val tablet get() = this != Compact

    companion object {
        fun from(width: Float, height: Float) = when {
            width >= 960 && height >= 480 -> Expanded
            width >= 680 && height >= 480 -> Medium
            else -> Compact
        }
    }
}

internal fun pinnedSourceOffset(expandedHeight: Int, scroll: Int) =
    (expandedHeight - scroll).coerceIn(0, expandedHeight)

internal val windowLayout: WindowLayout
    @Composable get() {
        val size = LocalWindowInfo.current.containerSize
        val density = LocalDensity.current.density
        return WindowLayout.from(size.width / density, size.height / density)
    }
