package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val SQUIRCLE_PATH =
    "M277 50H742C858 50 942 134 942 250V712C942 828 858 912 742 912H277C161 912 77 828 77 712V250C77 134 161 50 277 50Z"

private const val RIBBON_MID_PATH =
    "M408 387C470 408 540 420 600 435C650 449 691 467 691 497C691 535 650 560 588 572C560 553 500 543 420 525C370 513 338 499 321 480Q315 474 315 463C316 430 355 403 408 387Z"

private const val RIBBON_TOP_PATH =
    "M643 210Q651 210 651 219V288C651 318 633 337 605 343C540 357 470 370 408 387C355 403 316 430 315 463Q315 474 321 480C292 459 273 430 273 397C273 325 360 262 470 238C530 225 590 216 643 210Z"

private const val RIBBON_BOT_PATH =
    "M683 476C710 500 729 530 729 562C729 640 660 700 565 720C480 737 380 754 286 772Q272 774 272 760V695C272 655 300 628 345 620C420 604 510 588 588 572C650 560 691 535 691 497Q691 485 683 476Z"

private const val WORDMARK_SERVY_PATH =
    "M438.784 154.426Q438.784 173.591 423.098 184.516Q407.412 195.441 379.702 195.441Q352.48 195.441 338.015 186.835Q323.55 178.229 318.789 160.041L348.94 155.524Q351.504 164.924 357.791 168.83Q364.077 172.736 379.702 172.736Q394.106 172.736 400.698 169.074Q407.29 165.412 407.29 157.6Q407.29 151.252 401.98 147.529Q396.67 143.806 383.975 141.242Q354.922 135.505 344.79 130.561Q334.658 125.617 329.348 117.744Q324.038 109.87 324.038 98.396Q324.038 79.475 338.625 68.916Q353.213 58.356 379.946 58.356Q403.506 58.356 417.849 67.512Q432.192 76.667 435.732 94.001L405.337 97.175Q403.872 89.118 398.135 85.151Q392.397 81.184 379.946 81.184Q367.739 81.184 361.636 84.296Q355.532 87.409 355.532 94.733Q355.532 100.471 360.232 103.828Q364.932 107.185 376.04 109.382Q391.543 112.556 403.567 115.913Q415.591 119.27 422.854 123.908Q430.117 128.547 434.451 135.81Q438.784 143.073 438.784 154.426Z" +
        "M512.571 195.441Q482.786 195.441 466.795 177.802Q450.804 160.163 450.804 126.35Q450.804 93.635 467.039 76.057Q483.274 58.479 513.06 58.479Q541.502 58.479 556.517 77.338Q571.531 96.198 571.531 132.575V133.552H486.814Q486.814 152.839 493.956 162.666Q501.097 172.492 514.28 172.492Q532.469 172.492 537.229 156.745L569.578 159.553Q555.54 195.441 512.571 195.441Z" +
        "M512.571 80.085Q500.486 80.085 493.956 88.508Q487.425 96.931 487.059 112.067H538.328Q537.352 96.076 530.638 88.081Q523.924 80.085 512.571 80.085Z" +
        "M589.532 193.0V91.926Q589.532 81.062 589.227 73.798Q588.922 66.535 588.556 60.92H621.271Q621.637 63.117 622.247 74.287Q622.857 85.456 622.857 89.118H623.346Q628.351 75.202 632.257 69.526Q636.163 63.85 641.534 61.103Q646.905 58.356 654.962 58.356Q661.554 58.356 665.582 60.188V88.874Q657.281 87.043 650.934 87.043Q638.116 87.043 630.975 97.419Q623.834 107.795 623.834 128.181V193.0Z" +
        "M750.6 193.0H709.584L662.343 60.92H698.598L721.669 134.772Q723.5 140.876 730.336 165.29Q731.557 160.285 735.341 147.712Q739.125 135.139 763.417 60.92H799.306Z" +
        "M826.95 244.88Q814.621 244.88 805.344 243.293V218.879Q811.813 219.855 817.185 219.855Q824.509 219.855 829.331 217.536Q834.152 215.217 837.998 209.846Q841.843 204.475 846.604 191.657L794.357 60.92H830.612L851.364 122.81Q856.247 136.115 863.693 163.581L866.745 151.984L874.68 123.298L894.211 60.92H930.1L877.854 199.958Q867.355 225.349 856.064 235.114Q844.772 244.88 826.95 244.88Z"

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
fun ServyMarkLogo(
    isDark: Boolean,
    size: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    val mid = remember { parseSvgPath(RIBBON_MID_PATH) }
    val top = remember { parseSvgPath(RIBBON_TOP_PATH) }
    val bot = remember { parseSvgPath(RIBBON_BOT_PATH) }

    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 528f
        val sy = this.size.height / 598f
        val s = minOf(sx, sy)
        val dx = (this.size.width - 528f * s) / 2f
        val dy = (this.size.height - 598f * s) / 2f
        withTransform({
            translate(dx, dy)
            scale(s, s, pivot = Offset.Zero)
            translate(left = -256f, top = -191f)
        }) {
            if (isDark) {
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
            } else {
                drawPath(
                    path = mid,
                    brush = Brush.linearGradient(
                        0f to Color(0xFF6C757D),
                        0.3f to Color(0xFFADB5BD),
                        0.7f to Color(0xFFCED4DA),
                        1f to Color(0xFF868E96),
                        start = Offset(330f, 420f),
                        end = Offset(690f, 540f),
                    ),
                )
                drawPath(
                    path = top,
                    brush = Brush.linearGradient(
                        0f to Color(0xFF212529),
                        0.28f to Color(0xFF343A40),
                        0.62f to Color(0xFF495057),
                        1f to Color(0xFF6C757D),
                        start = Offset(273f, 420f),
                        end = Offset(651f, 260f),
                    ),
                )
                drawPath(
                    path = bot,
                    brush = Brush.linearGradient(
                        0f to Color(0xFF6C757D),
                        0.35f to Color(0xFF495057),
                        0.75f to Color(0xFF343A40),
                        1f to Color(0xFF212529),
                        start = Offset(272f, 720f),
                        end = Offset(729f, 550f),
                    ),
                )
            }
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
    isDark: Boolean,
    height: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    val wordPath = remember { parseSvgPath(WORDMARK_SERVY_PATH) }
    val wordWidth = height * (680f / 206f)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ServyAppIcon(size = height + 4.dp)
        Canvas(
            modifier = Modifier
                .height(height)
                .width(wordWidth),
        ) {
            val s = this.size.height / 206f
            withTransform({
                scale(s, s, pivot = Offset.Zero)
                translate(left = -316f, top = -48f)
            }) {
                drawPath(
                    path = wordPath,
                    color = if (isDark) Color(0xFFF8F9FA) else Color(0xFF212529),
                )
                drawCircle(
                    color = Color(0xFFFCA311),
                    radius = 18f,
                    center = Offset(970f, 175f),
                )
            }
        }
    }
}
