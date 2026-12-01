package io.rekri.topalchoholmobile

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class RacePhase { Idle, Countdown, Ready, Racing, FalseStart }

@Composable
fun MainWidget(
    dragster: Dragster,
    modifier: Modifier = Modifier,
) {
    val state by dragster.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(RacePhase.Idle) }
    var countdown by remember { mutableStateOf(3) }

    LaunchedEffect(phase) {
        if (phase == RacePhase.Countdown) {
            for (number in 3 downTo 1) {
                countdown = number
                delay(1_000)
            }
            countdown = 0
            phase = RacePhase.Ready
        }
    }

    LaunchedEffect(phase) {
        if (phase != RacePhase.Ready && phase != RacePhase.Racing) return@LaunchedEffect

        var previousFrameNanos = withFrameNanos { it }
        while (!dragster.uiState.value.finished) {
            val frameNanos = withFrameNanos { it }
            val delta = (frameNanos - previousFrameNanos) / 500_000_000.0
            if (phase == RacePhase.Ready) dragster.waitForStart(delta)
            else dragster.move(delta)
            previousFrameNanos = frameNanos
        }
    }

    RpmVibration(
        rpm = state.rpm,
        running = phase == RacePhase.Racing && !state.finished,
    )

    Box(modifier = modifier.fillMaxSize()) {
        Field()
        RaceCar(distanceTraveled = state.distanceTraveled)
        RaceStats(
            distanceTraveled = state.distanceTraveled,
            elapsedTime = state.elapsedTime,
            speed = state.speed,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        if (phase == RacePhase.Countdown || phase == RacePhase.Ready || phase == RacePhase.FalseStart) {
            Text(
                text = if (phase == RacePhase.FalseStart) "FALSE START\nYOU LOSE" else countdown.toString(),
                color = if (phase == RacePhase.FalseStart) Color(0xFFFF6868) else Color(0xFFFFD166),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 36.sp,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Buttons(
            launchButton = ButtonData(
                func = {
                    when (phase) {
                        RacePhase.Idle -> phase = RacePhase.Countdown
                        RacePhase.Countdown -> phase = RacePhase.FalseStart
                        RacePhase.Ready -> {
                            dragster.start()
                            phase = RacePhase.Racing
                        }

                        else -> Unit
                    }
                },
                label = if (phase == RacePhase.Idle) "Launch" else "Start",
                enabled = phase == RacePhase.Idle || phase == RacePhase.Countdown || phase == RacePhase.Ready,
            ),
            shiftButton = ButtonData(
                func = { scope.launch { dragster.upGear() } },
                label = "Shift gear",
                enabled = phase == RacePhase.Racing && !state.finished,
            ),
            restartButton = ButtonData(
                func = {
                    dragster.reset()
                    phase = RacePhase.Idle
                    countdown = 3
                },
                label = "Restart",
                enabled = state.finished || phase == RacePhase.FalseStart,
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun RpmVibration(
    rpm: Int,
    running: Boolean,
) {
    val currentRpm by rememberUpdatedState(rpm)
    val vibrator = LocalContext.current.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    LaunchedEffect(running) {
        while (running) {
            val rpm = currentRpm.coerceAtLeast(0)
            if (rpm == 0) {
                delay(50)
                continue
            }

            val amplitude = (40 + rpm / 35).coerceAtMost(255)
            val intervalMillis = (180 - rpm / 50).toLong().coerceAtLeast(35)
            vibrator.vibrate(VibrationEffect.createOneShot(25, amplitude))
            delay(intervalMillis)
        }
        vibrator.cancel()
    }
}

@Composable
private fun RaceStats(
    distanceTraveled: Double,
    elapsedTime: Double,
    speed: Double,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .border(2.dp, Color(0xFFFFD166))
            .background(Color(0xF2161B2D))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        StatCell("DISTANCE", "${"%.1f".format(distanceTraveled)} m")
        StatCell("TIME", "${"%.3f".format(elapsedTime)} s")
        StatCell("SPEED", "${"%.0f".format(speed * 3.6)} km/h")
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            color = Color(0xFFFFD166),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            value,
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun RaceCar(
    distanceTraveled: Double,
    modifier: Modifier = Modifier,
) {
    val progress = (distanceTraveled / 402.336).coerceIn(0.0, 1.0).toFloat()
    val carSize = 36.dp

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val carX = (maxWidth - carSize) / 2
        val carY = (maxHeight - carSize) * (0.82f - 0.72f * progress)
        Image(
            painter = painterResource(R.drawable.car),
            contentDescription = "Dragster",
            contentScale = ContentScale.Fit,
            modifier = Modifier.offset(x = carX, y = carY).size(carSize),
        )
    }
}

@Composable
fun Field(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(Color(0xFF253D36))
            drawRect(
                color = Color(0xFF34384A),
                topLeft = Offset(size.width * 0.2f, 0f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.6f, size.height),
            )
            val stripeHeight = size.height / 24
            for (i in 0 until 24) {
                if (i % 2 == 0) {
                    drawRect(
                        color = Color(0xFF3D4254),
                        topLeft = Offset(size.width * 0.2f, i * stripeHeight),
                        size = androidx.compose.ui.geometry.Size(size.width * 0.6f, stripeHeight),
                    )
                }
            }
            for (x in listOf(0.2f, 0.8f)) {
                drawLine(
                    Color(0xFFFFD166),
                    Offset(size.width * x, 0f),
                    Offset(size.width * x, size.height),
                    strokeWidth = 3.dp.toPx()
                )
            }
        }
    }
}

@Composable
fun FieldLine(partOfWindow: Int, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(LocalWindowInfo.current.containerSize.height.dp / partOfWindow)
            .background(color)
    )
}

@Composable
fun Barrier(x: Float, modifier: Modifier = Modifier) {

    val width = LocalWindowInfo.current.containerSize.width

    Canvas(
        modifier = modifier
            .fillMaxHeight()
            .width(width.dp / 900)
    ) {
        drawLine(
            color = Color.Black,
            start = Offset(width * x, 0f),
            end = Offset(width * x, size.height),
            strokeWidth = size.width,
            cap = StrokeCap.Butt,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
        )
    }
}

data class ButtonData(
    val func: () -> Unit,
    val label: String,
    val enabled: Boolean,
)

@Composable
fun Buttons(
    launchButton: ButtonData,
    shiftButton: ButtonData,
    restartButton: ButtonData,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(bottom = 16.dp)
            .border(2.dp, Color(0xFFFFD166))
            .background(Color(0xFF161B2D))
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (launchButton.enabled)
            Button(
                onClick = launchButton.func,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB8362E)),
            ) {
                Text(launchButton.label)
            }
        if (shiftButton.enabled)
            Button(
                onClick = shiftButton.func,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC98722)),
            ) {
                Text(shiftButton.label)
            }
        if (restartButton.enabled)
            Button(
                onClick = restartButton.func,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF476B50)),
            ) {
                Text(restartButton.label)
            }
    }
}
