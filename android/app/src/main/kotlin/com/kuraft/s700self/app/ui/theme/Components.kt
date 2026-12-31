package com.kuraft.s700self.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class PosButtonKind { Primary, Normal, Key, Cancel }

private class KindColors(val container: Color, val border: Color, val content: Color)

private fun PosButtonKind.colors() = when (this) {
    PosButtonKind.Primary -> KindColors(PosColors.Primary, PosColors.Primary, PosColors.Inverse)
    PosButtonKind.Normal -> KindColors(PosColors.Control, PosColors.ControlBorder, PosColors.Link)
    PosButtonKind.Key -> KindColors(PosColors.Control, PosColors.ControlBorder, PosColors.Foreground)
    PosButtonKind.Cancel -> KindColors(PosColors.DestructiveSubtle, PosColors.Destructive, PosColors.DestructiveOnSubtle)
}

@Composable
fun PosButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: PosButtonKind = PosButtonKind.Primary,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val colors = kind.colors()
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.container,
            contentColor = colors.content,
            disabledContainerColor = PosColors.Muted,
            disabledContentColor = PosColors.MutedForeground,
        ),
        border = BorderStroke(1.dp, if (enabled) colors.border else PosColors.Border),
        elevation = null,
        contentPadding = contentPadding,
        content = content,
    )
}

@Composable
fun PosButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: PosButtonKind = PosButtonKind.Primary,
    enabled: Boolean = true,
    big: Boolean = false,
) {
    PosButton(onClick, modifier, kind, enabled) {
        Text(text, style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun PosTile(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = PosColors.Control, contentColor = PosColors.Foreground),
        border = BorderStroke(1.dp, PosColors.ControlBorder),
        content = content,
    )
}

@Composable
fun PosPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = PosColors.Card, contentColor = PosColors.Foreground),
        border = BorderStroke(1.dp, PosColors.Border),
        content = content,
    )
}

@Composable
fun PosHeader(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .background(PosColors.Strong)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = PosColors.Inverse,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
fun Notice(text: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = content,
        modifier = modifier
            .fillMaxWidth()
            .background(container, MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/** A right-pointing chevron in the current content color, for rows that lead to another screen. */
@Composable
fun ChevronRight(modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val color = LocalContentColor.current
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val path = Path().apply {
            moveTo(w * 0.375f, w * 0.25f)
            lineTo(w * 0.625f, w * 0.5f)
            lineTo(w * 0.375f, w * 0.75f)
        }
        drawPath(path, color, style = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
