package com.inkrest.app.ui.about

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inkrest.app.ui.components.GlassCard
import com.inkrest.app.ui.components.InkrestAppIcon
import com.inkrest.app.ui.components.InkrestBackground
import com.inkrest.app.ui.components.OptionRow

private enum class AboutDialog {
    PRIVACY,
    TERMS,
    LICENSES,
}

private data class AboutRow(
    val label: String,
    val icon: ImageVector,
    val action: () -> Unit,
)

@Composable
fun AboutScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<AboutDialog?>(null) }

    InkrestBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = "About",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            InkrestAppIcon(size = 76.dp)
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "INKREST",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    letterSpacing = 1.2.sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "Version 1.0.0",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Recover. Read. Remember.",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "An intelligent document recovery\nand readability application.",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(22.dp))

            val rows = listOf(
                AboutRow("Privacy Policy", Icons.Filled.Lock) { dialog = AboutDialog.PRIVACY },
                AboutRow("Terms of Service", Icons.Filled.Gavel) { dialog = AboutDialog.TERMS },
                AboutRow("Open Source Licenses", Icons.Filled.MenuBook) {
                    dialog = AboutDialog.LICENSES
                },
                AboutRow("Send Feedback", Icons.Filled.Email) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "INKREST feedback (v1.0.0)")
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Feedback for INKREST:\n\n",
                        )
                    }
                    context.startActivity(Intent.createChooser(intent, "Send feedback"))
                },
            )
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp),
                shape = RoundedCornerShape(22.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    rows.forEachIndexed { index, row ->
                        OptionRow(
                            label = row.label,
                            value = "",
                            icon = row.icon,
                            onClick = row.action,
                            showDivider = index < rows.lastIndex,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(26.dp))
            AboutFooter(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp),
            )
        }
    }

    dialog?.let { current ->
        val (title, body) = when (current) {
            AboutDialog.PRIVACY -> "Privacy Policy" to
                "INKREST processes your documents on your device. Originals, recovered images, " +
                "transcriptions and settings stay in app storage. The only network request is the " +
                "optional DocShadow model download that you start yourself; documents are never uploaded."
            AboutDialog.TERMS -> "Terms of Service" to
                "INKREST is provided as-is for document recovery and readability. You are responsible " +
                "for the documents you process and for reviewing recovered or recognized text before " +
                "relying on it. The optional restoration model is distributed under its own MIT license."
            AboutDialog.LICENSES -> "Open Source Licenses" to
                "OpenCV — Apache License 2.0\n\n" +
                "ML Kit Text Recognition v2 — Google ML Kit terms\n\n" +
                "ONNX Runtime — MIT License\n\n" +
                "DocShadow SD7K — MIT License (model downloaded separately)\n\n" +
                "Jetpack Compose, Room, WorkManager, CameraX, Coil, DataStore — Apache License 2.0"
        }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(title, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                )
            },
            confirmButton = {
                TextButton(onClick = { dialog = null }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun AboutFooter(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0x113A76C9), Color(0x554B83CE)),
                ),
            )
            val back = Path().apply {
                moveTo(0f, h)
                lineTo(0f, h * 0.72f)
                lineTo(w * 0.2f, h * 0.44f)
                lineTo(w * 0.38f, h * 0.68f)
                lineTo(w * 0.56f, h * 0.34f)
                lineTo(w * 0.78f, h * 0.66f)
                lineTo(w, h * 0.42f)
                lineTo(w, h)
                close()
            }
            drawPath(
                path = back,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF6B9BDB), Color(0xFF2B5EAA)),
                    startY = h * 0.3f,
                    endY = h,
                ),
            )
            val front = Path().apply {
                moveTo(0f, h)
                lineTo(w * 0.1f, h * 0.78f)
                lineTo(w * 0.3f, h * 0.9f)
                lineTo(w * 0.5f, h * 0.68f)
                lineTo(w * 0.72f, h * 0.9f)
                lineTo(w * 0.9f, h * 0.76f)
                lineTo(w, h * 0.86f)
                lineTo(w, h)
                close()
            }
            drawPath(
                path = front,
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF27579E), Color(0xFF123568)),
                    startY = h * 0.6f,
                    endY = h,
                ),
            )
        }
        Text(
            text = "Made with ❤️ for a smarter tomorrow",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            ),
            color = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.padding(bottom = 22.dp),
        )
    }
}
