package com.inkrest.app.ui.premium

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkrest.app.ui.components.InkrestGoldButton
import com.inkrest.app.ui.theme.InkGoldDeep
import com.inkrest.app.ui.theme.InkGoldLight
import com.inkrest.app.ui.theme.InkGoldMid
import com.inkrest.app.ui.theme.PremiumBlue
import com.inkrest.app.ui.theme.PremiumGlow
import com.inkrest.app.ui.theme.PremiumNavy
import kotlin.math.min

@Composable
fun PremiumScreen(
    onBack: () -> Unit,
) {
    var showPurchaseDialog by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        PremiumNavy,
                        Color(0xFF0A2147),
                        PremiumBlue,
                        Color(0xFF2A65B0),
                    ),
                ),
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(PremiumGlow.copy(alpha = 0.5f), Color.Transparent),
                    center = Offset(w * 0.72f, h * 0.12f),
                    radius = w * 0.75f,
                ),
                radius = w * 0.75f,
                center = Offset(w * 0.72f, h * 0.12f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(InkGoldMid.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(w * 0.28f, h * 0.25f),
                    radius = w * 0.6f,
                ),
                radius = w * 0.6f,
                center = Offset(w * 0.28f, h * 0.25f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(w * 0.86f, h * 0.96f),
                    radius = w * 0.5f,
                ),
                radius = w * 0.5f,
                center = Offset(w * 0.86f, h * 0.96f),
            )
            val sparkleColor = Color.White.copy(alpha = 0.35f)
            repeat(12) { index ->
                val x = w * ((index * 73) % 100) / 100f
                val y = h * (0.08f + ((index * 41) % 70) / 100f)
                val r = if (index % 3 == 0) 2.2f else 1.2f
                drawCircle(sparkleColor, radius = r, center = Offset(x, y))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(58.dp))
            Surface(
                modifier = Modifier.size(106.dp),
                shape = RoundedCornerShape(26.dp),
                color = Color.White.copy(alpha = 0.09f),
                border = androidx.compose.foundation.BorderStroke(
                    1.5.dp,
                    InkGoldMid.copy(alpha = 0.6f),
                ),
                shadowElevation = 10.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    CrownIcon(modifier = Modifier.size(62.dp))
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "INKREST Premium",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 25.sp,
                    letterSpacing = 0.2.sp,
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Unlock Advanced Features",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                ),
                color = Color.White.copy(alpha = 0.82f),
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(30.dp))

            val features = listOf(
                "Advanced Document Restoration",
                "Handwriting Recognition",
                "Batch Processing",
                "Export to PDF",
                "Ad-Free Experience",
            )
            Column(
                modifier = Modifier.widthIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                features.forEach { feature ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(InkGoldLight, InkGoldMid, InkGoldDeep),
                                    ),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = Color(0xFF3A2704),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = feature,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                            ),
                            color = Color.White.copy(alpha = 0.94f),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(40.dp))
            InkrestGoldButton(
                text = "Go Premium",
                onClick = { showPurchaseDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 330.dp),
            )
            Spacer(modifier = Modifier.height(14.dp))
            TextButton(onClick = onBack) {
                Text(
                    text = "Maybe Later",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
            Spacer(modifier = Modifier.height(26.dp))
        }
    }

    if (showPurchaseDialog) {
        AlertDialog(
            onDismissRequest = { showPurchaseDialog = false },
            title = { Text("INKREST Premium", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Premium checkout is not configured in this build. Every recovery feature — " +
                        "Advanced Enhancement, PDF export, batch processing and text recognition — " +
                        "is currently available without a purchase.",
                )
            },
            confirmButton = {
                TextButton(onClick = { showPurchaseDialog = false }) {
                    Text("OK")
                }
            },
        )
    }
}

@Composable
private fun CrownIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val crown = Path().apply {
            moveTo(w * 0.12f, h * 0.74f)
            lineTo(w * 0.06f, h * 0.30f)
            lineTo(w * 0.32f, h * 0.52f)
            lineTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.68f, h * 0.52f)
            lineTo(w * 0.94f, h * 0.30f)
            lineTo(w * 0.88f, h * 0.74f)
            close()
        }
        drawPath(
            path = crown,
            brush = Brush.verticalGradient(
                colors = listOf(InkGoldLight, InkGoldMid, InkGoldDeep),
                startY = h * 0.12f,
                endY = h * 0.8f,
            ),
        )
        drawRoundRect(
            color = InkGoldMid,
            topLeft = Offset(w * 0.15f, h * 0.78f),
            size = Size(w * 0.70f, h * 0.12f),
            cornerRadius = CornerRadius(w * 0.05f, h * 0.05f),
        )
        drawCircle(InkGoldLight, radius = w * 0.05f, center = Offset(w * 0.06f, h * 0.28f))
        drawCircle(InkGoldLight, radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.12f))
        drawCircle(InkGoldLight, radius = w * 0.05f, center = Offset(w * 0.94f, h * 0.28f))
    }
}

@Suppress("unused")
private val minimumTouch = min(1f, 2f)
