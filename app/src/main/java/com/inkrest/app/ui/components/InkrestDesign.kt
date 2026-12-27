package com.inkrest.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkrest.app.ui.theme.InkBlueDeep
import com.inkrest.app.ui.theme.InkBlueLight
import com.inkrest.app.ui.theme.InkBlueMid
import com.inkrest.app.ui.theme.InkGoldDeep
import com.inkrest.app.ui.theme.InkGoldLight
import com.inkrest.app.ui.theme.InkGoldMid

enum class BottomTab {
    HOME,
    LIBRARY,
    SETTINGS,
}

@Composable
fun InkrestBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val background = MaterialTheme.colorScheme.background
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        background,
                        surfaceVariant.copy(alpha = if (isDark) 0.55f else 0.6f),
                        background,
                    ),
                ),
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = if (isDark) 0.16f else 0.18f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.12f, h * 0.08f),
                    radius = w * 0.9f,
                ),
                radius = w * 0.9f,
                center = Offset(w * 0.12f, h * 0.08f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = if (isDark) 0.12f else 0.12f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.9f, h * 0.72f),
                    radius = w * 0.85f,
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.9f, h * 0.72f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isDark) 0.04f else 0.55f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.45f),
                    radius = w * 0.7f,
                ),
                radius = w * 0.7f,
                center = Offset(w * 0.5f, h * 0.45f),
            )
        }
        content()
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    color: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
    borderColor: Color = Color.White.copy(alpha = 0.75f),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interactionModifier = if (onClick != null) {
        Modifier
            .clip(shape)
            .clickable(onClick = onClick)
    } else {
        Modifier
    }
    Surface(
        modifier = modifier
            .then(interactionModifier),
        shape = shape,
        color = color,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 3.dp,
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

@Composable
fun CircleGlassButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val shape = CircleShape
    val background = if (primary) {
        Modifier.background(
            Brush.linearGradient(listOf(InkBlueLight, InkBlueMid, InkBlueDeep)),
            shape,
        )
    } else {
        Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), shape)
    }
    Surface(
        modifier = modifier.size(44.dp),
        shape = shape,
        color = Color.Transparent,
        border = if (primary) null else BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
        ),
        shadowElevation = 2.dp,
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .fillMaxSize()
                .then(background),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (primary) Color.White else MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

@Composable
fun InkrestGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    trailingArrow: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Color.White.copy(alpha = 0.8f),
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .height(54.dp)
            .background(
                brush = Brush.horizontalGradient(
                    colors = if (enabled) {
                        listOf(InkBlueLight, InkBlueMid, InkBlueDeep)
                    } else {
                        listOf(Color(0xFF9CC3F5), Color(0xFF8AAFDF), Color(0xFF7095C6))
                    },
                ),
                shape = shape,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                ),
            )
            if (trailingArrow) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "→",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    ),
                )
            }
        }
    }
}

@Composable
fun InkrestGoldButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(50)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color(0xFF3A2808),
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Color(0xFF3A2808).copy(alpha = 0.6f),
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .height(54.dp)
            .background(
                brush = Brush.horizontalGradient(listOf(InkGoldLight, InkGoldMid, InkGoldDeep)),
                shape = shape,
            ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            ),
        )
    }
}

@Composable
fun PillSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        contentPadding = PaddingValues(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .then(
                            if (selected) {
                                Modifier.background(
                                    Brush.horizontalGradient(
                                        listOf(InkBlueLight, InkBlueMid, InkBlueDeep),
                                    ),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onSelect(index) }
                        .semantics {
                            role = Role.Tab
                            this.selected = selected
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        ),
                        color = if (selected) {
                            Color.White
                        } else {
                            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun InkrestBottomBar(
    selected: BottomTab,
    onHome: () -> Unit,
    onLibrary: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BottomBarItem(
                label = "Home",
                icon = Icons.Filled.Home,
                selected = selected == BottomTab.HOME,
                onClick = onHome,
            )
            BottomBarItem(
                label = "Library",
                icon = Icons.Filled.AutoStories,
                selected = selected == BottomTab.LIBRARY,
                onClick = onLibrary,
            )
            BottomBarItem(
                label = "Settings",
                icon = Icons.Filled.Settings,
                selected = selected == BottomTab.SETTINGS,
                onClick = onSettings,
            )
        }
    }
}

@Composable
private fun BottomBarItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .clip(shape)
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.verticalGradient(listOf(InkBlueLight, InkBlueMid, InkBlueDeep)),
                    )
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (selected) 22.dp else 18.dp, vertical = 8.dp)
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun InkrestAppIcon(
    modifier: Modifier = Modifier,
    size: Dp = 92.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.27f))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF7CC0FF), InkBlueMid, InkBlueDeep),
                ),
            )
            .border(
                width = 1.5.dp,
                color = Color.White.copy(alpha = 0.65f),
                shape = RoundedCornerShape(size * 0.27f),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(size * 0.13f)) {
            val w = this.size.width
            val h = this.size.height
            rotate(degrees = -38f) {
                val feather = Path().apply {
                    moveTo(w * 0.5f, h * 0.92f)
                    cubicTo(w * 0.2f, h * 0.7f, w * 0.25f, h * 0.25f, w * 0.72f, h * 0.08f)
                    cubicTo(w * 0.82f, h * 0.42f, w * 0.72f, h * 0.7f, w * 0.5f, h * 0.92f)
                    close()
                }
                drawPath(feather, color = Color.White.copy(alpha = 0.95f))
                drawLine(
                    color = Color.White,
                    start = Offset(w * 0.38f, h * 0.98f),
                    end = Offset(w * 0.62f, h * 0.44f),
                    strokeWidth = w * 0.055f,
                    cap = StrokeCap.Round,
                )
                val ribColor = Color(0xFF4D95EC).copy(alpha = 0.55f)
                drawLine(
                    color = ribColor,
                    start = Offset(w * 0.5f, h * 0.66f),
                    end = Offset(w * 0.42f, h * 0.56f),
                    strokeWidth = w * 0.035f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = ribColor,
                    start = Offset(w * 0.55f, h * 0.54f),
                    end = Offset(w * 0.46f, h * 0.42f),
                    strokeWidth = w * 0.035f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = ribColor,
                    start = Offset(w * 0.6f, h * 0.42f),
                    end = Offset(w * 0.53f, h * 0.31f),
                    strokeWidth = w * 0.035f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
fun OptionRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showDivider: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            )
        }
    }
}

@Composable
fun PaperLinesDecoration(
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val rows = 6
        repeat(rows) { index ->
            val y = size.height * (index + 1) / (rows + 1)
            drawLine(
                color = Color(0xFF9EB7DA).copy(alpha = 0.25f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
        }
    }
}

@Composable
fun TinySparkle(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension / 2f
        drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), 1.5f)
        drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 1.5f)
        drawCircle(color.copy(alpha = 0.35f), radius = radius * 0.28f, center = center)
    }
}

@Composable
fun CircleIconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.82f))
            .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(size * 0.48f),
        )
    }
}

@Composable
fun ScreenTitle(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 28.sp,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = trailing,
        )
    }
}

@Composable
fun GlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(InkBlueLight, InkBlueMid, InkBlueDeep))
                } else {
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        ),
                    )
                },
            )
            .border(
                width = 1.dp,
                color = if (selected) Color.Transparent else Color.White.copy(alpha = 0.85f),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            ),
            color = if (selected) Color.White else MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
fun DecorativePaperLines(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val count = 8
        repeat(count) { index ->
            val y = size.height * (index + 0.6f) / count
            val endX = size.width * (0.55f + 0.35f * ((index * 37) % 5) / 5f)
            drawLine(
                color = Color(0xFF6F87A8).copy(alpha = 0.28f),
                start = Offset(size.width * 0.12f, y),
                end = Offset(endX, y),
                strokeWidth = 2.2f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Suppress("unused")
private val unusedSize = Size(1f, 1f)
