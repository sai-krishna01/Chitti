package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.data.ChittiActivity
import com.example.data.ChittiMood
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Animated Chitti robot face faithfully ported from:
 * - docs/design/face_static.html (helmet, swept teal hair, ear pods, antenna, visor, shoulders, star)
 * - firmware/main/face.c (13 glowing mood expressions, blink, gaze tracking, sound bars, sparkles, Zzz)
 */
@Composable
fun ChittiFace(
    mood: ChittiMood,
    activity: ChittiActivity,
    rmsLevel: Float = 0f,
    onPoke: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val glowColor by animateColorAsState(
        targetValue = mood.glowColor,
        animationSpec = tween(420),
        label = "chitti_glow_color"
    )

    val inf = rememberInfiniteTransition(label = "chitti_anim")
    val bobPhase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing)),
        label = "bob"
    )
    val fastPhase by inf.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "fast"
    )
    val pulse by inf.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    // Natural random blinking
    var isBlinking by remember { mutableStateOf(false) }
    LaunchedEffect(mood) {
        while (true) {
            delay(Random.nextLong(2600L, 5200L))
            if (mood != ChittiMood.SLEEPY && mood != ChittiMood.HAPPY && mood != ChittiMood.LAUGHING) {
                isBlinking = true
                delay(130L)
                isBlinking = false
            }
        }
    }

    // Touch gaze tracking
    var lookTargetX by remember { mutableFloatStateOf(0f) }
    var lookTargetY by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lookTargetX, lookTargetY) {
        if (lookTargetX != 0f || lookTargetY != 0f) {
            delay(1800L)
            lookTargetX = 0f
            lookTargetY = 0f
        }
    }

    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .fillMaxSize()
            .semantics { contentDescription = "Chitti animated robot face feeling ${mood.label}" }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    lookTargetX = ((offset.x - cx) / (size.width * 0.45f)).coerceIn(-1f, 1f) * 14f
                    lookTargetY = ((offset.y - cy) / (size.height * 0.45f)).coerceIn(-1f, 1f) * 10f
                    onPoke()
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val s = (minOf(w, h) / 466f) * 1.82f
        val headCenterX = w / 2f
        val bobY = if (mood == ChittiMood.DANCING) sin(fastPhase * 2f) * 9f
        else sin(bobPhase) * 4.5f
        val headCenterY = h * 0.50f + bobY * (minOf(w, h) / 466f)
        val tilt = if (mood == ChittiMood.DANCING) sin(fastPhase) * 5f
        else if (mood == ChittiMood.PLAYFUL) -3f
        else 0f

        // Ambient halo behind Chitti
        val haloStrength = when (activity) {
            ChittiActivity.LISTENING -> 0.34f + rmsLevel * 0.25f
            ChittiActivity.SPEAKING -> 0.28f * pulse
            ChittiActivity.THINKING -> 0.24f * pulse
            ChittiActivity.IDLE -> 0.16f
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(glowColor.copy(alpha = haloStrength), Color.Transparent),
                center = Offset(headCenterX, headCenterY),
                radius = minOf(w, h) * 0.52f
            ),
            radius = minOf(w, h) * 0.52f,
            center = Offset(headCenterX, headCenterY)
        )

        // Outer circular AMOLED ring
        drawCircle(
            color = Color(0xFF03080D),
            radius = minOf(w, h) * 0.47f,
            center = Offset(w / 2f, h / 2f)
        )
        drawCircle(
            color = glowColor.copy(alpha = if (activity != ChittiActivity.IDLE) 0.55f else 0.22f),
            radius = minOf(w, h) * 0.47f,
            center = Offset(w / 2f, h / 2f),
            style = Stroke(width = 3f)
        )

        val clipCircle = Path().apply {
            addOval(
                Rect(
                    center = Offset(w / 2f, h / 2f),
                    radius = minOf(w, h) * 0.468f
                )
            )
        }

        clipPath(clipCircle) {
            // Subtle deep sky radial backdrop inside the round AMOLED screen
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF0D2233), Color(0xFF03080D)),
                    center = Offset(w / 2f, h * 0.38f),
                    radius = minOf(w, h) * 0.55f
                )
            )

            translate(left = headCenterX, top = headCenterY) {
                scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                    rotate(degrees = tilt, pivot = Offset.Zero) {
                        val outline = Color(0xFF1F4250)
                        val teal1 = Color(0xFF4FDCD2)
                        val teal2 = Color(0xFF139091)

                        // 1. Body & shoulders peeking in at the bottom
                        drawRoundRect(
                            color = Color(0xFF24424E),
                            topLeft = Offset(-14f, 44f),
                            size = Size(28f, 16f),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White, Color(0xFFC3C9D3)),
                                center = Offset(-18f, 78f),
                                radius = 64f
                            ),
                            topLeft = Offset(-46f, 48f),
                            size = Size(92f, 108f)
                        )
                        drawOval(
                            color = outline,
                            topLeft = Offset(-46f, 48f),
                            size = Size(92f, 108f),
                            style = Stroke(width = 3f)
                        )
                        // Teal shoulder pads
                        for (side in listOf(-1f, 1f)) {
                            rotate(degrees = side * 28f, pivot = Offset(side * 38f, 68f)) {
                                drawOval(
                                    brush = Brush.radialGradient(
                                        colors = listOf(teal1, teal2),
                                        center = Offset(side * 34f, 62f),
                                        radius = 20f
                                    ),
                                    topLeft = Offset(side * 38f - 15f, 68f - 10f),
                                    size = Size(30f, 20f)
                                )
                                drawOval(
                                    color = outline,
                                    topLeft = Offset(side * 38f - 15f, 68f - 10f),
                                    size = Size(30f, 20f),
                                    style = Stroke(width = 2.2f)
                                )
                            }
                        }
                        // Signature yellow chest star
                        drawStar(Offset(-20f, 82f), 9f, Color(0xFFFFD23F), Color(0xFFB07B0B))

                        // 2. Antenna + glowing bulb
                        val antPath = Path().apply {
                            moveTo(30f, -60f)
                            quadraticTo(36f, -84f, 42f, -98f)
                        }
                        drawPath(
                            path = antPath,
                            color = Color(0xFF33505A),
                            style = Stroke(width = 4f, cap = StrokeCap.Round)
                        )
                        val antBase = Path().apply {
                            moveTo(24f, -58f)
                            lineTo(36f, -58f)
                            lineTo(33f, -70f)
                            lineTo(27f, -70f)
                            close()
                        }
                        drawPath(antBase, color = Color(0xFFD8DDE4))
                        drawPath(antBase, color = outline, style = Stroke(width = 1.6f))

                        val bulbGlow = when (activity) {
                            ChittiActivity.LISTENING -> 0.85f
                            ChittiActivity.THINKING -> 0.7f * pulse
                            ChittiActivity.SPEAKING -> 0.9f * pulse
                            ChittiActivity.IDLE -> 0.35f * pulse
                        }
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(glowColor.copy(alpha = bulbGlow), Color.Transparent),
                                center = Offset(43f, -103f),
                                radius = 26f
                            ),
                            radius = 26f,
                            center = Offset(43f, -103f)
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFF9CFBFF), glowColor, Color(0xFF0D6F80)),
                                center = Offset(40f, -106f),
                                radius = 12f
                            ),
                            radius = 8.5f,
                            center = Offset(43f, -103f)
                        )
                        drawCircle(
                            color = outline,
                            radius = 8.5f,
                            center = Offset(43f, -103f),
                            style = Stroke(width = 1.8f)
                        )

                        // 3. White rounded helmet
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(Color.White, Color(0xFFDCE3EA), Color(0xFFBFC8D4)),
                                center = Offset(-28f, -30f),
                                radius = 92f
                            ),
                            topLeft = Offset(-80f, -68f),
                            size = Size(160f, 136f)
                        )
                        drawOval(
                            color = outline,
                            topLeft = Offset(-80f, -68f),
                            size = Size(160f, 136f),
                            style = Stroke(width = 3f)
                        )

                        // 4. Teal ear pods with glowing rings
                        for (side in listOf(-1f, 1f)) {
                            val ex = side * 80f
                            val ey = 6f
                            if (activity == ChittiActivity.LISTENING || activity == ChittiActivity.SPEAKING) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(glowColor.copy(alpha = 0.5f * pulse), Color.Transparent),
                                        center = Offset(ex, ey),
                                        radius = 30f
                                    ),
                                    radius = 30f,
                                    center = Offset(ex, ey)
                                )
                            }
                            drawOval(
                                brush = Brush.radialGradient(
                                    colors = listOf(Color(0xFF7FE9E2), Color(0xFF0F7F86)),
                                    center = Offset(ex - 4f, ey - 8f),
                                    radius = 22f
                                ),
                                topLeft = Offset(ex - 15f, ey - 22f),
                                size = Size(30f, 44f)
                            )
                            drawOval(
                                color = outline,
                                topLeft = Offset(ex - 15f, ey - 22f),
                                size = Size(30f, 44f),
                                style = Stroke(width = 2.4f)
                            )
                            drawOval(
                                color = if (activity != ChittiActivity.IDLE) glowColor else Color(0xFF2BB7C4),
                                topLeft = Offset(side * 82f - 7f, ey - 12f),
                                size = Size(14f, 24f),
                                style = Stroke(width = 2.5f)
                            )
                        }

                        // 5. Dark navy glass visor
                        val visorPath = Path().apply {
                            addRoundRect(
                                RoundRect(
                                    left = -62f,
                                    top = -40f,
                                    right = 62f,
                                    bottom = 52f,
                                    topLeftCornerRadius = CornerRadius(40f, 40f),
                                    topRightCornerRadius = CornerRadius(40f, 40f),
                                    bottomLeftCornerRadius = CornerRadius(46f, 46f),
                                    bottomRightCornerRadius = CornerRadius(46f, 46f)
                                )
                            )
                        }
                        drawPath(
                            path = visorPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(Color(0xFF1B3850), Color(0xFF07131E)),
                                startY = -40f,
                                endY = 52f
                            )
                        )
                        // Subtle glass reflection
                        clipPath(visorPath) {
                            rotate(degrees = -8f, pivot = Offset(-24f, -30f)) {
                                drawOval(
                                    color = Color.White.copy(alpha = 0.07f),
                                    topLeft = Offset(-64f, -42f),
                                    size = Size(80f, 24f)
                                )
                            }

                            // 6. Glowing eyes, mouth & mood extras inside the visor!
                            val gx = (lookTargetX + when (mood) {
                                ChittiMood.THINKING -> -7f
                                ChittiMood.DRIVING -> 5f
                                else -> 0f
                            }) * 0.6f
                            val gy = (lookTargetY + when (mood) {
                                ChittiMood.THINKING -> -5f
                                ChittiMood.SAD -> 4f
                                else -> 0f
                            }) * 0.5f

                            drawFaceExpressions(
                                mood = mood,
                                activity = activity,
                                glowColor = glowColor,
                                gx = gx,
                                gy = gy,
                                isBlinking = isBlinking,
                                fastPhase = fastPhase,
                                rmsLevel = rmsLevel
                            )
                        }
                        drawPath(visorPath, color = outline, style = Stroke(width = 3f))

                        // 7. Iconic swept teal hair
                        val hairGrad = Brush.linearGradient(
                            colors = listOf(teal1, teal2),
                            start = Offset(-90f, -100f),
                            end = Offset(40f, -30f)
                        )
                        val sideTuft = Path().apply {
                            moveTo(-58f, -40f)
                            cubicTo(-98f, -54f, -112f, -30f, -114f, -14f)
                            cubicTo(-98f, -28f, -80f, -34f, -62f, -28f)
                            close()
                        }
                        drawPath(sideTuft, brush = hairGrad)
                        drawPath(sideTuft, color = outline, style = Stroke(width = 2.4f, join = StrokeJoin.Round))

                        val mainHair = Path().apply {
                            moveTo(-76f, -26f)
                            cubicTo(-90f, -64f, -52f, -100f, -6f, -92f)
                            cubicTo(22f, -88f, 44f, -74f, 52f, -56f)
                            cubicTo(34f, -66f, 16f, -64f, 6f, -60f)
                            cubicTo(20f, -52f, 24f, -42f, 20f, -34f)
                            cubicTo(6f, -48f, -16f, -54f, -32f, -50f)
                            cubicTo(-44f, -42f, -54f, -36f, -62f, -22f)
                            cubicTo(-66f, -28f, -70f, -28f, -76f, -26f)
                            close()
                        }
                        drawPath(mainHair, brush = hairGrad)
                        drawPath(mainHair, color = outline, style = Stroke(width = 2.4f, join = StrokeJoin.Round))

                        val sheen1 = Path().apply {
                            moveTo(-50f, -62f)
                            quadraticTo(-24f, -84f, 10f, -80f)
                            moveTo(-60f, -48f)
                            quadraticTo(-40f, -64f, -18f, -66f)
                        }
                        drawPath(
                            sheen1,
                            color = Color.White.copy(alpha = 0.55f),
                            style = Stroke(width = 2.5f, cap = StrokeCap.Round)
                        )
                        val shadeLine = Path().apply {
                            moveTo(-40f, -56f)
                            quadraticTo(-10f, -74f, 26f, -66f)
                        }
                        drawPath(
                            shadeLine,
                            color = Color(0xFF0A5054).copy(alpha = 0.55f),
                            style = Stroke(width = 2f, cap = StrokeCap.Round)
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawFaceExpressions(
    mood: ChittiMood,
    activity: ChittiActivity,
    glowColor: Color,
    gx: Float,
    gy: Float,
    isBlinking: Boolean,
    fastPhase: Float,
    rmsLevel: Float
) {
    val eyeDx = 26f
    val eyeY = -1f + gy
    val mouthY = 27f + gy

    // Soft cheek blush for warm/happy moods
    if (mood == ChittiMood.HAPPY || mood == ChittiMood.EXCITED || mood == ChittiMood.PLAYFUL || mood == ChittiMood.LAUGHING) {
        for (side in listOf(-1f, 1f)) {
            drawOval(
                color = Color(0xFFFF7EB6).copy(alpha = 0.25f),
                topLeft = Offset(gx + side * 40f - 8f, eyeY + 13f),
                size = Size(16f, 8f)
            )
        }
    }

    // Draw eyes
    for (side in listOf(-1f, 1f)) {
        val ex = gx + side * eyeDx
        if (isBlinking) {
            drawGlowLine(Offset(ex - 13f, eyeY), Offset(ex + 13f, eyeY), 5f, glowColor)
            continue
        }
        when (mood) {
            ChittiMood.HAPPY, ChittiMood.DANCING -> {
                val p = Path().apply {
                    moveTo(ex - 13f, eyeY + 4f)
                    quadraticTo(ex, eyeY - 17f, ex + 13f, eyeY + 4f)
                }
                drawGlowPath(p, 7.5f, glowColor)
            }
            ChittiMood.LAUGHING -> {
                val p = Path().apply {
                    if (side < 0) {
                        moveTo(ex - 12f, eyeY - 9f)
                        lineTo(ex + 9f, eyeY)
                        lineTo(ex - 12f, eyeY + 9f)
                    } else {
                        moveTo(ex + 12f, eyeY - 9f)
                        lineTo(ex - 9f, eyeY)
                        lineTo(ex + 12f, eyeY + 9f)
                    }
                }
                drawGlowPath(p, 6.5f, glowColor)
            }
            ChittiMood.SLEEPY -> {
                drawGlowLine(Offset(ex - 12f, eyeY + 2f), Offset(ex + 12f, eyeY + 2f), 5f, glowColor)
            }
            ChittiMood.PLAYFUL -> {
                if (side > 0) {
                    val wink = Path().apply {
                        moveTo(ex - 12f, eyeY + 3f)
                        quadraticTo(ex, eyeY - 12f, ex + 12f, eyeY + 3f)
                    }
                    drawGlowPath(wink, 6.5f, glowColor)
                } else {
                    drawGlowEyePill(ex, eyeY, 21f, 31f, glowColor)
                }
            }
            ChittiMood.ANGRY -> {
                drawGlowEyePill(ex, eyeY + 2f, 22f, 24f, glowColor)
                // Slanted angry brow cut
                val brow = Path().apply {
                    if (side < 0) {
                        moveTo(ex - 15f, eyeY - 12f)
                        lineTo(ex + 15f, eyeY - 2f)
                    } else {
                        moveTo(ex + 15f, eyeY - 12f)
                        lineTo(ex - 15f, eyeY - 2f)
                    }
                }
                drawPath(brow, color = Color(0xFF0E2233), style = Stroke(width = 10f, cap = StrokeCap.Round))
            }
            ChittiMood.SAD -> {
                drawGlowEyePill(ex, eyeY + 2f, 19f, 26f, glowColor)
                val brow = Path().apply {
                    if (side < 0) {
                        moveTo(ex - 14f, eyeY - 4f)
                        lineTo(ex + 14f, eyeY - 14f)
                    } else {
                        moveTo(ex + 14f, eyeY - 4f)
                        lineTo(ex - 14f, eyeY - 14f)
                    }
                }
                drawPath(brow, color = Color(0xFF0E2233), style = Stroke(width = 9f, cap = StrokeCap.Round))
            }
            ChittiMood.CALM -> {
                drawGlowEyePill(ex, eyeY + 2f, 22f, 18f, glowColor)
            }
            ChittiMood.EXCITED -> {
                drawGlowEyePill(ex, eyeY, 24f, 34f, glowColor)
            }
            ChittiMood.SURPRISED -> {
                drawGlowEyePill(ex, eyeY - 1f, 24f, 26f, glowColor)
            }
            ChittiMood.THINKING -> {
                drawGlowEyePill(ex, eyeY, 19f, 24f, glowColor)
            }
            ChittiMood.NEUTRAL, ChittiMood.DRIVING -> {
                drawGlowEyePill(ex, eyeY, 21f, 30f, glowColor)
            }
        }
    }

    // Draw mouth (switches to animated audio waveform bars when listening or lip-sync when speaking)
    if (activity == ChittiActivity.LISTENING) {
        val barHeights = List(5) { idx ->
            val wave = 0.45f + 0.55f * ((sin(fastPhase * 2.3f + idx * 1.1f) + 1f) * 0.5f)
            6f + (18f * (0.35f + rmsLevel * 0.65f) * wave)
        }
        barHeights.forEachIndexed { i, bh ->
            val bx = gx + (i - 2) * 9f
            drawGlowLine(Offset(bx, mouthY - bh / 2f), Offset(bx, mouthY + bh / 2f), 4f, glowColor)
        }
    } else if (activity == ChittiActivity.SPEAKING) {
        val openH = 6f + 12f * ((sin(fastPhase * 3.1f) + 1f) * 0.5f)
        drawRoundRect(
            color = glowColor.copy(alpha = 0.25f),
            topLeft = Offset(gx - 18f, mouthY - openH / 2f - 4f),
            size = Size(36f, openH + 8f),
            cornerRadius = CornerRadius(12f, 12f)
        )
        drawRoundRect(
            color = glowColor,
            topLeft = Offset(gx - 14f, mouthY - openH / 2f),
            size = Size(28f, openH),
            cornerRadius = CornerRadius(10f, 10f)
        )
    } else {
        when (mood) {
            ChittiMood.HAPPY, ChittiMood.EXCITED, ChittiMood.LAUGHING, ChittiMood.DANCING, ChittiMood.DRIVING -> {
                val smile = Path().apply {
                    moveTo(gx - 16f, mouthY - 4f)
                    quadraticTo(gx, mouthY + 13f, gx + 16f, mouthY - 4f)
                }
                drawGlowPath(smile, 4.5f, glowColor)
            }
            ChittiMood.SURPRISED, ChittiMood.SLEEPY -> {
                drawCircle(
                    color = glowColor.copy(alpha = 0.3f),
                    radius = 9f,
                    center = Offset(gx, mouthY + 1f)
                )
                drawCircle(
                    color = glowColor,
                    radius = 6f,
                    center = Offset(gx, mouthY + 1f),
                    style = Stroke(width = 3.2f)
                )
            }
            ChittiMood.SAD -> {
                val frown = Path().apply {
                    moveTo(gx - 14f, mouthY + 7f)
                    quadraticTo(gx, mouthY - 6f, gx + 14f, mouthY + 7f)
                }
                drawGlowPath(frown, 4.2f, glowColor)
            }
            ChittiMood.ANGRY -> {
                val grr = Path().apply {
                    moveTo(gx - 15f, mouthY + 3f)
                    lineTo(gx - 7f, mouthY - 2f)
                    lineTo(gx, mouthY + 3f)
                    lineTo(gx + 7f, mouthY - 2f)
                    lineTo(gx + 15f, mouthY + 3f)
                }
                drawGlowPath(grr, 4f, glowColor)
            }
            ChittiMood.PLAYFUL -> {
                val smirk = Path().apply {
                    moveTo(gx - 14f, mouthY - 2f)
                    quadraticTo(gx, mouthY + 9f, gx + 14f, mouthY - 2f)
                }
                drawGlowPath(smirk, 4f, glowColor)
                // Cute pink tongue peek
                drawOval(
                    color = Color(0xFFFF7EB6),
                    topLeft = Offset(gx + 1f, mouthY + 1f),
                    size = Size(9f, 10f)
                )
            }
            ChittiMood.THINKING -> {
                drawGlowLine(Offset(gx - 9f, mouthY + 2f), Offset(gx + 9f, mouthY + 2f), 4f, glowColor)
            }
            ChittiMood.NEUTRAL, ChittiMood.CALM -> {
                val gentle = Path().apply {
                    moveTo(gx - 12f, mouthY - 1f)
                    quadraticTo(gx, mouthY + 8f, gx + 12f, mouthY - 1f)
                }
                drawGlowPath(gentle, 4f, glowColor)
            }
        }
    }

    // Mood extras inside visor corners
    if (activity == ChittiActivity.THINKING || mood == ChittiMood.THINKING) {
        for (i in 0..2) {
            val a = 0.35f + 0.65f * ((sin(fastPhase * 2f - i * 0.9f) + 1f) * 0.5f)
            drawCircle(
                color = glowColor.copy(alpha = a),
                radius = 3f,
                center = Offset(34f + i * 9f, -24f)
            )
        }
    } else if (mood == ChittiMood.EXCITED || mood == ChittiMood.DANCING) {
        val sp = 4f + 2f * sin(fastPhase * 2f)
        drawSparkle(Offset(-44f, -24f), sp, glowColor)
        drawSparkle(Offset(44f, -22f), sp * 0.85f, glowColor)
    } else if (mood == ChittiMood.SLEEPY) {
        val lift = ((fastPhase / (2f * PI.toFloat())) * 10f)
        drawZee(Offset(32f, -18f - lift * 0.5f), 8f, glowColor.copy(alpha = 0.8f))
        drawZee(Offset(43f, -26f - lift), 6f, glowColor.copy(alpha = 0.55f))
    }
}

private fun DrawScope.drawGlowEyePill(cx: Float, cy: Float, w: Float, h: Float, color: Color) {
    // Outer soft halo
    drawRoundRect(
        color = color.copy(alpha = 0.22f),
        topLeft = Offset(cx - w / 2f - 5f, cy - h / 2f - 5f),
        size = Size(w + 10f, h + 10f),
        cornerRadius = CornerRadius((w + 10f) / 2f, (w + 10f) / 2f)
    )
    // Solid glowing pill
    drawRoundRect(
        color = color,
        topLeft = Offset(cx - w / 2f, cy - h / 2f),
        size = Size(w, h),
        cornerRadius = CornerRadius(w / 2f, w / 2f)
    )
    // Tiny cute specular shine dot
    drawCircle(
        color = Color.White.copy(alpha = 0.72f),
        radius = w * 0.16f,
        center = Offset(cx - w * 0.18f, cy - h * 0.22f)
    )
}

private fun DrawScope.drawGlowLine(start: Offset, end: Offset, strokeWidth: Float, color: Color) {
    drawLine(
        color = color.copy(alpha = 0.28f),
        start = start,
        end = end,
        strokeWidth = strokeWidth + 6f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawGlowPath(path: Path, strokeWidth: Float, color: Color) {
    drawPath(
        path = path,
        color = color.copy(alpha = 0.28f),
        style = Stroke(width = strokeWidth + 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawStar(center: Offset, radius: Float, fill: Color, stroke: Color) {
    val path = Path()
    for (i in 0 until 10) {
        val r = if (i % 2 == 1) radius * 0.45f else radius
        val angle = i * (PI / 5.0) - PI / 2.0
        val px = center.x + (cos(angle) * r).toFloat()
        val py = center.y + (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    drawPath(path, color = fill)
    drawPath(path, color = stroke, style = Stroke(width = 1.6f, join = StrokeJoin.Round))
}

private fun DrawScope.drawSparkle(center: Offset, s: Float, color: Color) {
    drawLine(color, Offset(center.x - s, center.y), Offset(center.x + s, center.y), 2.2f, StrokeCap.Round)
    drawLine(color, Offset(center.x, center.y - s), Offset(center.x, center.y + s), 2.2f, StrokeCap.Round)
}

private fun DrawScope.drawZee(origin: Offset, s: Float, color: Color) {
    val p = Path().apply {
        moveTo(origin.x, origin.y)
        lineTo(origin.x + s, origin.y)
        lineTo(origin.x, origin.y + s)
        lineTo(origin.x + s, origin.y + s)
    }
    drawPath(p, color = color, style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
