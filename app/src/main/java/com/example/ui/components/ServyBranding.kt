package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.PlayfairDisplayFamily

private const val SQUIRCLE_PATH =
    "M277 50H742C858 50 942 134 942 250V712C942 828 858 912 742 912H277C161 912 77 828 77 712V250C77 134 161 50 277 50Z"

private const val RIBBON_MID_PATH =
    "M408 387C470 408 540 420 600 435C650 449 691 467 691 497C691 535 650 560 588 572C560 553 500 543 420 525C370 513 338 499 321 480Q315 474 315 463C316 430 355 403 408 387Z"

private const val RIBBON_TOP_PATH =
    "M643 210Q651 210 651 219V288C651 318 633 337 605 343C540 357 470 370 408 387C355 403 316 430 315 463Q315 474 321 480C292 459 273 430 273 397C273 325 360 262 470 238C530 225 590 216 643 210Z"

private const val RIBBON_BOT_PATH =
    "M683 476C710 500 729 530 729 562C729 640 660 700 565 720C480 737 380 754 286 772Q272 774 272 760V695C272 655 300 628 345 620C420 604 510 588 588 572C650 560 691 535 691 497Q691 485 683 476Z"

private fun parseSvgPath(data: String): Path = PathParser().parsePathString(data).toPath()

@Composable
fun ServyAppIcon(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val squircle = remember { parseSvgPath(SQUIRCLE_PATH) }
    val mid = remember { parseSvgPath(RIBBON_MID_PATH) }
    val top = remember { parseSvgPath(RIBBON_TOP_PATH) }
    val bot = remember { parseSvgPath(RIBBON_BOT_PATH) }

    Canvas(modifier = modifier.size(size)) {
        val sx = (this.size.width / 512f) * 0.59122f
        val sy = (this.size.height / 512f) * 0.59122f
        withTransform({
            scale(sx, sy, pivot = Offset.Zero)
            translate(left = -76.5f, top = -48f)
        }) {
            drawPath(
                path = squircle,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF495057), Color(0xFF343A40), Color(0xFF212529)),
                    start = Offset(150f, 60f),
                    end = Offset(700f, 900f),
                ),
            )
            drawPath(
                path = squircle,
                color = Color(0x4DADB5BD),
                style = Stroke(width = 7f),
            )
            drawPath(
                path = mid,
                brush = Brush.linearGradient(
                    0f to Color(0xFFC3CCEC),
                    0.3f to Color(0xFF8E99C0),
                    0.7f to Color(0xFF656F99),
                    1f to Color(0xFFB4BDE0),
                    start = Offset(330f, 420f),
                    end = Offset(690f, 540f),
                ),
            )
            drawPath(
                path = top,
                brush = Brush.linearGradient(
                    0f to Color(0xFFFFFFFF),
                    0.28f to Color(0xFFFAFBFE),
                    0.62f to Color(0xFFD5DCF5),
                    1f to Color(0xFFA9B3DA),
                    start = Offset(273f, 420f),
                    end = Offset(651f, 260f),
                ),
            )
            drawPath(
                path = bot,
                brush = Brush.linearGradient(
                    0f to Color(0xFF9FACD2),
                    0.35f to Color(0xFFCDD6F1),
                    0.75f to Color(0xFFFAFBFF),
                    1f to Color(0xFFFFFFFF),
                    start = Offset(272f, 720f),
                    end = Offset(729f, 550f),
                ),
            )
            val stroke = Stroke(width = 1.5f)
            drawPath(top, color = Color(0x8CFFFFFF), style = stroke)
            drawPath(mid, color = Color(0x8CFFFFFF), style = stroke)
            drawPath(bot, color = Color(0x8CFFFFFF), style = stroke)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFD21A), Color(0xFFFA9000)),
                    start = Offset(695f, 215f),
                    end = Offset(745f, 300f),
                ),
                radius = 48.5f,
                center = Offset(719.5f, 256f),
            )
        }
    }
}

@Composable
fun ServyWordmarkLogo(
    height: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    val wordSize = (height.value * 0.92f).sp

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ServyAppIcon(size = height + 4.dp)
        Text(
            text = stringResource(R.string.app_name),
            fontFamily = PlayfairDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = wordSize,
            lineHeight = (height.value * 1.1f).sp,
            letterSpacing = (-0.2).sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
