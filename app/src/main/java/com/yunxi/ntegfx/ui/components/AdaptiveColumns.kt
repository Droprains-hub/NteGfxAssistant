package com.yunxi.ntegfx.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp

internal val LocalTabletLayout = staticCompositionLocalOf { false }

/** Keep both groups composed when the window switches between stacked and side-by-side. */
@Composable
internal fun AdaptiveColumns(
    leading: @Composable ColumnScope.() -> Unit,
    trailing: @Composable ColumnScope.() -> Unit,
) {
    val tablet = LocalTabletLayout.current
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Column(content = leading)
            Column(content = trailing)
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val columnGap = 20.dp.roundToPx()
        val minColumnWidth = 316.dp.roundToPx() * fontScale.coerceIn(1f, 1.35f)
        val sideBySide = tablet && width >= 2 * minColumnWidth + columnGap
        val firstWidth = if (sideBySide) (width - columnGap) / 2 else width
        val secondWidth = if (sideBySide) width - columnGap - firstWidth else width
        val first = measurables[0].measure(constraints.copy(minWidth = firstWidth, maxWidth = firstWidth, minHeight = 0))
        val second = measurables[1].measure(constraints.copy(minWidth = secondWidth, maxWidth = secondWidth, minHeight = 0))
        val height = if (sideBySide) maxOf(first.height, second.height) else first.height + columnGap + second.height

        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            first.placeRelative(0, 0)
            if (sideBySide) {
                second.placeRelative(firstWidth + columnGap, 0)
            } else {
                second.placeRelative(0, first.height + columnGap)
            }
        }
    }
}
