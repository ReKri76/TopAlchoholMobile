package io.rekri.topalchoholmobile

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MainWidget(
    dragster: Dragster,
    modifier: Modifier = Modifier,
) {
    val state by dragster.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    var launched by remember { mutableStateOf(false) }

    LaunchedEffect(launched) {
        if (!launched) return@LaunchedEffect

        var previousFrameNanos = withFrameNanos { it }
        while (!dragster.uiState.value.finished) {
            val frameNanos = withFrameNanos { it }
            dragster.move((frameNanos - previousFrameNanos) / 500_000_000.0)
            previousFrameNanos = frameNanos
        }
    }

    RpmVibration(
        rpm = state.rpm,
        running = launched && !state.finished,
    )

    Box(modifier = modifier.fillMaxSize()) {
        Field()
        RaceCar(distanceTraveled = state.distanceTraveled)
        RaceStats(
            distanceTraveled = state.distanceTraveled,
            elapsedTime = state.elapsedTime,
            modifier = Modifier.align(Alignment.TopCenter),
        )
        Buttons(
            launchButton = ButtonData(
                func = {
                    dragster.start()
                    launched = true
                },
                label = "Launch",
                enabled = !launched,
            ),
            shiftButton = ButtonData(
                func = { scope.launch { dragster.upGear() } },
                label = "Shift gear",
                enabled = launched && !state.finished,
            ),
            restartButton = ButtonData(
                func = {
                    dragster.reset()
                    launched = false
                },
                label = "Restart",
                enabled = state.finished,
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
    modifier: Modifier = Modifier,
) {
    Text(
        text = "${"%.1f".format(distanceTraveled)} m   ${"%.3f".format(elapsedTime)} s",
        modifier = modifier,
    )
}

@Composable
private fun RaceCar(
    distanceTraveled: Double,
    modifier: Modifier = Modifier,
) {
    val progress = (distanceTraveled / 402.336).coerceIn(0.0, 1.0).toFloat()
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val carSize = 36.dp
    val carHeightPx = with(density) { carSize.toPx() }
    val carY = windowSize.height * (0.82f - 0.72f * progress) - carHeightPx / 2

    Image(
        painter = painterResource(R.drawable.car),
        contentDescription = "Dragster",
        contentScale = ContentScale.Fit,
        modifier = modifier
            .size(carSize)
            .offset(
                x = with(density) { (windowSize.width / 2f - carHeightPx / 2).toDp() },
                y = with(density) { carY.toDp() },
            ),
    )
}

@Composable
fun Field(
    modifier: Modifier = Modifier
) {
    val countOfLinesInField = 32

    Box(
        modifier = modifier
            .fillMaxSize()
    ) {
        Column(modifier = modifier) {
            for (i in 0..countOfLinesInField) {
                val color = if (i % 2 == 0) Color(0xFF2E7D32) else Color(0xFF81C784)
                FieldLine(countOfLinesInField, color)
            }
        }
        Row(modifier = modifier) {
            Barrier(0.20f)
            Barrier(0.80f)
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
    Row(modifier = modifier) {
        if (launchButton.enabled)
            Button(
                onClick = launchButton.func,
            ) {
                Text(launchButton.label)
            }
        if (shiftButton.enabled)
            Button(
                onClick = shiftButton.func,
            ) {
                Text(shiftButton.label)
            }
        if (restartButton.enabled)
            Button(
                onClick = restartButton.func,
            ) {
                Text(restartButton.label)
            }
    }
}
