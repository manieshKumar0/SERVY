package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.security.QrMatrix
import com.example.ui.theme.PureWhite
import com.example.ui.theme.Steel900
import kotlin.math.min

@Composable
fun QrCodeView(
    matrix: QrMatrix,
    contentDescription: String,
    modifier: Modifier = Modifier,
    quietZoneModules: Int = 2,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = PureWhite,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(color = PureWhite)
                val sidePx = min(size.width, size.height)
                val totalModules = matrix.size + quietZoneModules * 2
                if (sidePx <= 0f || totalModules <= 0) return@Canvas
                val cell = sidePx / totalModules.toFloat()
                val originX = (size.width - sidePx) * 0.5f + quietZoneModules * cell
                val originY = (size.height - sidePx) * 0.5f + quietZoneModules * cell
                val moduleSize = Size(cell + 0.35f, cell + 0.35f)

                for (y in 0 until matrix.size) {
                    val top = originY + y * cell
                    for (x in 0 until matrix.size) {
                        if (matrix[x, y]) {
                            drawRect(
                                color = Steel900,
                                topLeft = Offset(originX + x * cell, top),
                                size = moduleSize,
                            )
                        }
                    }
                }
            }
        }
    }
}
