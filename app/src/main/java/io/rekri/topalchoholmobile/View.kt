package io.rekri.topalchoholmobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun MainWidget(
    modifier: Modifier = Modifier,
    dragster: Dragster
) {
    val state by dragster.uiState.collectAsState()
    var started by remember { mutableStateOf(false) }
    var shiftJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(started) {
        if (!started) return@LaunchedEffect

        dragster.start()
        var lastNanos = withFrameNanos { it }

        while (!dragster.uiState.value.finished) {
            val now = withFrameNanos { it }
            val delta = (now - lastNanos) / 1_000_000_000.0
            lastNanos = now
            dragster.move(delta)

        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!started) {
                Button(onClick = { started = true }) {
                    Text("Старт")
                }
            } else {
                Button(
                    enabled = !state.finished,
                    onClick = { shiftJob = scope.launch { dragster.upGear() } }
                ) {
                    Text("Смена передачи")
                }
                Button(onClick = {
                    started = false
                    shiftJob?.cancel()
                    dragster.reset()
                }) {
                    Text("Начать сначала")
                }
            }
        }

        if (state.finished) {
            Text("Финиш!")
        }

        Field("Время, с", "%.2f".format(state.elapsedTime))
        Field("Скорость, м/с", "%.2f".format(state.speed))
        Field("Скорость, км/ч", "%.1f".format(state.speed * 3.6))
        Field("Обороты", state.rpm.toString())
        Field("Ускорение, м/с²", "%.2f".format(state.acceleration))
        Field("Дистанция, м", "%.2f".format(state.distanceTraveled))
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label)
        Text(value)
    }
}