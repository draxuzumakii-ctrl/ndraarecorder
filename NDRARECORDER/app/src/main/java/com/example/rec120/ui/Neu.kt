package com.example.rec120.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.rec120.ui.theme.NdraColors

fun Modifier.neuRaised(
    cornerRadius: Dp = 18.dp,
    borderColor: Color = NdraColors.BorderHairline
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .drawBehind {
            drawIntoCanvas { canvas ->
                val paint = Paint()
                val frameworkPaint = paint.asFrameworkPaint()
                frameworkPaint.isAntiAlias = true
                frameworkPaint.color = Color.Transparent.toArgb()

                frameworkPaint.setShadowLayer(
                    16f,
                    6f,
                    6f,
                    NdraColors.ShadowDark.toArgb()
                )
                canvas.drawRoundRect(
                    0f,
                    0f,
                    size.width,
                    size.height,
                    cornerRadius.toPx(),
                    cornerRadius.toPx(),
                    paint
                )

                frameworkPaint.setShadowLayer(
                    12f,
                    -4f,
                    -4f,
                    NdraColors.HighlightLight.toArgb()
                )
                canvas.drawRoundRect(
                    0f,
                    0f,
                    size.width,
                    size.height,
                    cornerRadius.toPx(),
                    cornerRadius.toPx(),
                    paint
                )
            }
        }
        .clip(shape)
        .background(
            Brush.linearGradient(
                colors = listOf(Color(0xFF2B3036), Color(0xFF24282D))
            )
        )
        .border(1.dp, borderColor, shape)
}

fun Modifier.neuInset(
    cornerRadius: Dp = 14.dp,
    borderColor: Color = Color(0x0AFFFFFF)
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(NdraColors.SurfaceInset)
        .border(1.dp, borderColor, shape)
}
