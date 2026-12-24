package com.nexora.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Glowing green and purple waves behind every screen. */
@Composable
fun WaveBackground() {
    Canvas(Modifier.fillMaxSize()) {
        fun wave(y: Float, color: Color) {
            val path = Path().apply {
                moveTo(0f, size.height * y)
                cubicTo(
                    size.width * 0.35f, size.height * (y - 0.1f),
                    size.width * 0.65f, size.height * (y + 0.1f),
                    size.width, size.height * (y - 0.04f)
                )
            }
            listOf(48.dp to 0.05f, 20.dp to 0.1f, 2.dp to 0.7f).forEach { (width, alpha) ->
                drawPath(path, color.copy(alpha = alpha), style = Stroke(width.toPx()))
            }
        }
        wave(0.22f, Color(0xFF12B981))
        wave(0.74f, Color(0xFF2EF2A6))
        wave(0.83f, Color(0xFF7C3AED))
    }
}

@Composable
fun BrandHeader() {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("N", color = MaterialTheme.colorScheme.primary, fontSize = 42.sp, fontWeight = FontWeight.Black)
        Text(
            "NEXSOREX",
            Modifier.padding(start = 12.dp),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
    }
}
