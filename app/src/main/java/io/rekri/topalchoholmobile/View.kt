package io.rekri.topalchoholmobile

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

// --- стадии заезда ---
private enum class RacePhase { Idle, Countdown, Ready, Racing, Finished, Disqualified }

private const val COUNTDOWN_SECONDS = 3
private const val GO_VISIBLE_SECONDS = 0.7   // сколько после старта висит надпись "GO!"

// --- визуальная скорость ---
private const val PX_PER_METER = 24f
private const val MAX_DELTA = 0.05       // с, защита от скачка после долгого кадра
private const val FULL_SPEED_MS = 83f    // ~300 км/ч, для визуального буста скорости
private const val SPEED_BOOST = 0.8f     // на максимуме скорости смещение x1.8

// --- обороты -> интенсивность (0..1) ---
private const val RPM_MIN = 3000f
private const val RPM_LIMITER = 7400f
private const val IDLE_INTENSITY = 0.10f // вибрация есть всегда, даже на минимальных оборотах
private const val INTENSITY_CURVE = 1.3f // >1: на верхних оборотах нарастает быстрее
private const val SMOOTH_RATE = 10f      // чем больше, тем резче реакция (1/с)

// --- вибромотор телефона ---
private const val VIBRO_STEP_MS = 30L          // как часто обновляем амплитуду
private const val VIBRO_EFFECT_MS = 100L       // эффект длиннее шага: без пауз между обновлениями
private const val VIBRO_MIN_AMPLITUDE = 25     // совсем слабые уровни мотор может не передавать
private const val VIBRO_MAX_AMPLITUDE = 255

// --- визуальная тряска ---
private const val SHAKE_BASE_HZ = 8f
private const val SHAKE_EXTRA_HZ = 8f    // добавка частоты к максимуму оборотов
private val CAR_SHAKE_MAX = 6.dp
private val TRACK_SHAKE_MAX = 4.dp

private val GRASS_DARK = Color(0xFF2E7D32)
private val GRASS_LIGHT = Color(0xFF3F9A44)
private val COLOR_COUNTDOWN = Color(0xFFFFEB3B)
private val COLOR_FOUL = Color(0xFFFF5252)

private val CAR_ASCII = """
 /^\
[|||]
 |#|
[|||]
""".trimIndent()

private fun targetIntensity(rpm: Float): Float {
    val t = ((rpm - RPM_MIN) / (RPM_LIMITER - RPM_MIN)).coerceIn(0f, 1f)
    return IDLE_INTENSITY + (1f - IDLE_INTENSITY) * t.pow(INTENSITY_CURVE)
}

// Плавная несинхронная тряска из нескольких синусов с разными частотами: без рваного рандома.
private fun shakeOffset(phase: Float, intensity: Float, maxPx: Float): Offset {
    val amp = intensity * maxPx
    val x = sin(phase) + 0.5f * sin(phase * 1.7f + 1f)
    val y = sin(phase * 1.3f + 2f) + 0.5f * sin(phase * 2.1f + 4f)
    return Offset(x * amp / 1.5f, y * amp / 1.5f)
}

private fun Context.vibrator(): Vibrator =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

private fun Vibrator.rumble(intensity: Float) {
    if (!hasVibrator()) return
    if (hasAmplitudeControl()) {
        val amplitude = (VIBRO_MIN_AMPLITUDE + intensity * (VIBRO_MAX_AMPLITUDE - VIBRO_MIN_AMPLITUDE))
            .toInt()
            .coerceIn(1, 255)
        vibrate(VibrationEffect.createOneShot(VIBRO_EFFECT_MS, amplitude))
    } else {
        // мотор без регулировки амплитуды: интенсивность = доля шага, пока мотор включен
        val onMs = (VIBRO_STEP_MS * intensity).toLong().coerceAtLeast(5L)
        vibrate(VibrationEffect.createOneShot(onMs, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

@Composable
fun MainWidget(
    modifier: Modifier = Modifier,
    dragster: Dragster
) {
    val context = LocalContext.current
    val vibrator = remember(context) { context.vibrator() }

    var phase by remember { mutableStateOf(RacePhase.Idle) }
    var message by remember { mutableStateOf<String?>(null) }   // "3", "2", "1", "GO!", фальстарт
    var shiftJob by remember { mutableStateOf<Job?>(null) }
    var travelPx by remember { mutableFloatStateOf(0f) }
    var intensity by remember { mutableFloatStateOf(0f) }   // сглаженная, 0..1
    var shakePhase by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

    // обратный отсчет и сам заезд
    LaunchedEffect(phase) {
        when (phase) {
            RacePhase.Countdown -> {
                for (n in COUNTDOWN_SECONDS downTo 1) {
                    message = n.toString()
                    delay(1000)
                }
                // отсчет закончился: машина стоит и ждет, пока игрок сам нажмет кнопку
                message = "GO!"
                phase = RacePhase.Ready
            }

            RacePhase.Racing -> {
                dragster.start()
                var lastNanos = withFrameNanos { it }
                intensity = IDLE_INTENSITY

                while (!dragster.uiState.value.finished) {
                    val now = withFrameNanos { it }
                    val delta = ((now - lastNanos) / 1_000_000_000.0).coerceAtMost(MAX_DELTA).toFloat()
                    lastNanos = now
                    dragster.move(delta.toDouble())

                    val ui = dragster.uiState.value
                    val speed = ui.speed.toFloat()

                    if (message != null && ui.elapsedTime > GO_VISIBLE_SECONDS) message = null

                    // экспоненциальное сглаживание: не зависит от частоты кадров
                    val target = targetIntensity(ui.rpm.toFloat())
                    intensity += (target - intensity) * (1f - exp(-delta * SMOOTH_RATE))

                    // фаза тряски копится по времени, частота растет с интенсивностью: нет скачков при смене частоты
                    val hz = SHAKE_BASE_HZ + SHAKE_EXTRA_HZ * intensity
                    shakePhase = (shakePhase + delta * hz * 2f * PI.toFloat()) % (2f * PI.toFloat() * 100f)

                    val k = (speed / FULL_SPEED_MS).coerceIn(0f, 1.2f)
                    travelPx += speed * delta * PX_PER_METER * (1f + SPEED_BOOST * k)
                }

                message = null
                intensity = 0f
                phase = RacePhase.Finished
            }

            else -> Unit
        }
    }

    // вибромотор: работает весь заезд, амплитуда от оборотов; глушится при финише, сбросе и уходе с экрана
    LaunchedEffect(phase) {
        if (phase != RacePhase.Racing) return@LaunchedEffect
        try {
            while (true) {
                vibrator.rumble(intensity)
                delay(VIBRO_STEP_MS)
            }
        } finally {
            vibrator.cancel()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Track(
            travelProvider = { travelPx },
            intensityProvider = { intensity },
            phaseProvider = { shakePhase }
        )

        // машинка по центру, вид сверху
        Text(
            text = CAR_ASCII,
            color = Color.Yellow,
            fontFamily = FontFamily.Monospace,
            fontSize = 24.sp,
            lineHeight = 24.sp,
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    val o = shakeOffset(shakePhase, intensity, CAR_SHAKE_MAX.toPx())
                    translationX = o.x
                    translationY = o.y
                }
        )

        // крупная надпись над машинкой: отсчет, GO!, фальстарт
        message?.let { text ->
            Text(
                text = text,
                color = if (phase == RacePhase.Disqualified) COLOR_FOUL else COLOR_COUNTDOWN,
                fontSize = if (phase == RacePhase.Disqualified) 36.sp else 96.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = (-150).dp)
            )
        }

        ElapsedTime(
            dragster = dragster,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 32.dp)
        )

        // кнопка по центру: вся стартовая последовательность идет через нее
        if (phase != RacePhase.Racing) {
            Button(
                modifier = Modifier.align(Alignment.Center),
                onClick = {
                    when (phase) {
                        // первое нажатие: запускается отсчет
                        RacePhase.Idle -> phase = RacePhase.Countdown

                        // нажал до окончания отсчета: фальстарт, дисквалификация
                        RacePhase.Countdown -> {
                            message = "Фальстарт!\nДисквалификация"
                            phase = RacePhase.Disqualified
                        }

                        // нажал после отсчета: старт заезда
                        RacePhase.Ready -> phase = RacePhase.Racing

                        // после финиша или дисквалификации: сброс
                        RacePhase.Finished, RacePhase.Disqualified -> {
                            shiftJob?.cancel()
                            dragster.reset()
                            travelPx = 0f
                            intensity = 0f
                            shakePhase = 0f
                            message = null
                            phase = RacePhase.Idle
                        }

                        RacePhase.Racing -> Unit
                    }
                }
            ) {
                Text(
                    if (phase == RacePhase.Finished || phase == RacePhase.Disqualified) "Заново"
                    else "Старт"
                )
            }
        }

        // кнопка передачи внизу, рисуется только после нажатия на старт
        if (phase != RacePhase.Idle) {
            Button(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 32.dp),
                enabled = phase == RacePhase.Racing,
                onClick = { shiftJob = scope.launch { dragster.upGear() } }
            ) {
                Text("Смена передачи")
            }
        }
    }
}

@Composable
private fun ElapsedTime(dragster: Dragster, modifier: Modifier = Modifier) {
    val state by dragster.uiState.collectAsState()
    Text(
        text = "%.2f".format(state.elapsedTime),
        color = Color.White,
        fontSize = 24.sp,
        modifier = modifier
    )
}

@Composable
private fun Track(
    travelProvider: () -> Float,
    intensityProvider: () -> Float,
    phaseProvider: () -> Float,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val segmentPx = with(density) { 48.dp.toPx() }   // сегмент барьера
    val stripePx = with(density) { 140.dp.toPx() }   // полоса скошенной травы
    val bleedPx = with(density) { 8.dp.toPx() }      // запас по краям, чтобы тряска не оголяла фон

    val textMeasurer = rememberTextMeasurer()
    val glyph = remember {
        textMeasurer.measure(
            text = "#",
            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 32.sp)
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        // состояние читается только в фазе draw, MainWidget не перекомпонуется
        val travel = travelProvider()
        val shake = shakeOffset(phaseProvider(), intensityProvider(), TRACK_SHAKE_MAX.toPx())

        drawRect(GRASS_DARK)

        translate(left = shake.x, top = shake.y) {
            // полосы скошенной травы, едут вместе с барьерами
            val stripeOffset = travel % (stripePx * 2)
            val stripeCount = ceil(size.height / stripePx).toInt() + 4
            for (i in 0 until stripeCount) {
                if (i % 2 == 0) continue
                drawRect(
                    color = GRASS_LIGHT,
                    topLeft = Offset(-bleedPx, (i - 2) * stripePx + stripeOffset),
                    size = Size(size.width + bleedPx * 2, stripePx)
                )
            }

            // барьеры: период два сегмента (белый + красный), чтобы цвет не прыгал на стыке
            val offset = travel % (segmentPx * 2)
            val count = ceil(size.height / segmentPx).toInt() + 3
            for (xFraction in floatArrayOf(0.2f, 0.8f)) {
                val x = size.width * xFraction - glyph.size.width / 2f
                for (i in 0 until count) {
                    drawText(
                        textLayoutResult = glyph,
                        color = if (i % 2 == 0) Color.White else Color.Red,
                        topLeft = Offset(x, (i - 2) * segmentPx + offset)
                    )
                }
            }
        }
    }
}