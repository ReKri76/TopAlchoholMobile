package io.rekri.topalchoholmobile

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import androidx.compose.ui.res.painterResource

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import kotlin.math.roundToLong
import kotlin.random.Random

private val Context.resultsDataStore by preferencesDataStore(name = "race_results")
private val bestTimesKey = stringPreferencesKey("best_times")

private val gson = Gson()


private enum class RacePhase { Idle, Countdown, Ready, Racing, FalseStart }


@Composable
fun MainWidget(
    dragster: Dragster,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by dragster.uiState.collectAsState()
    val settings by dragster.settings.collectAsState()
    var shiftJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val preferences by context.resultsDataStore.data.collectAsState(initial = emptyPreferences())

    var showBestTimes by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(RacePhase.Idle) }
    var lightStep by remember { mutableStateOf(0) }

    LaunchedEffect(phase) {
        if (phase == RacePhase.Countdown) {
            for (step in 1..3) {
                delay(Random.nextLong(500, 1_001))
                lightStep = step
            }
            delay(Random.nextLong(500, 1_001))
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

    LaunchedEffect(state.finished) {
        if (!state.finished) return@LaunchedEffect

        context.resultsDataStore.edit { preferences ->
            val savedTimes = runCatching {
                gson.fromJson(preferences[bestTimesKey], Array<Double>::class.java)?.toList() ?: emptyList()
            }.getOrDefault(emptyList())

            val roundedSavedTimes = savedTimes.map { time ->
                val milliseconds = (time * 1_000).roundToLong()
                milliseconds / 1_000.0
            }
            val raceTimeMilliseconds = (state.elapsedTime * 1_000).roundToLong()
            val raceTimeSeconds = raceTimeMilliseconds / 1_000.0

            val allTimes = roundedSavedTimes + raceTimeSeconds
            val uniqueTimes = allTimes.distinct()
            val fastestFirst = uniqueTimes.sorted()
            val bestTenTimes = fastestFirst.take(10)

            val resultsJson = gson.toJson(bestTenTimes)
            preferences[bestTimesKey] = resultsJson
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
            onViewBestResults = { showBestTimes = true },
            settings = settings,
            onSaveSettings = { updatedSettings ->
                shiftJob?.cancel()
                phase = RacePhase.Idle
                lightStep = 0
                dragster.wheelRadius = updatedSettings.wheelRadius
                dragster.finalDrive = updatedSettings.finalDrive
                dragster.gearRatios = updatedSettings.gearRatios
            },
        )
        if (phase != RacePhase.Racing) {
            StartLights(
                phase = phase,
                lightStep = lightStep,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Buttons(
            launchButton = RegularButton(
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
            shiftButton = SwitchGearButton(
                func = { shiftJob = scope.launch { dragster.upGear() } },
                label = "Shift gear",
                enabled = phase == RacePhase.Racing && !state.finished,
                hasMoreGearRatios = state.switchingEnabled
            ),
            restartButton = RegularButton(
                func = {
                    dragster.reset()
                    phase = RacePhase.Idle
                    lightStep = 0

                },
                label = "Restart",
                enabled = state.finished || phase == RacePhase.FalseStart,
            ),
            resultsButton = RegularButton(
                func = { showBestTimes = true },
                label = "Best times",
                enabled = phase == RacePhase.Idle || phase == RacePhase.FalseStart || state.finished,
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    if (showBestTimes) {
        BestTimesDialog(
            results = runCatching {
                gson.fromJson(preferences[bestTimesKey], Array<Double>::class.java)?.toList() ?: emptyList()
            }.getOrDefault(emptyList()),
            onDismiss = { showBestTimes = false },
        )
    }
}

@Composable
private fun MenuButton(
    onViewBestResults: () -> Unit,
    settings: CarSettings,
    onSaveSettings: (CarSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMenu by remember { mutableStateOf(false) }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp

    Box(
        modifier = modifier
            .size(screenWidth * 0.13f)
            .background(Color(0xFF161B2D))
            .clickable(role = Role.Button) { showMenu = true }
            .semantics { contentDescription = "Menu" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize(0.48f)) {
            for (y in listOf(0.2f, 0.5f, 0.8f)) {
                drawRect(
                    color = Color(0xFFFFD166),
                    topLeft = Offset(0f, size.height * (y - 0.06f)),
                    size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.12f),
                )
            }
        }
    }
    if (showMenu) {
        AlertDialog(
            onDismissRequest = { showMenu = false },
            modifier = Modifier.border(2.dp, Color(0xFFFFD166)),
            shape = RectangleShape,
            containerColor = Color(0xFF161B2D),
            titleContentColor = Color(0xFFFFD166),
            title = {
                Text("MENU", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(LocalConfiguration.current.screenHeightDp.dp * 0.015f),
                ) {
                    Button(
                        onClick = {
                            showMenu = false
                            onViewBestResults()
                        },
                        modifier = Modifier.fillMaxWidth()
                            .border(2.dp, Color(0xFFFFD166), RectangleShape),
                        shape = RectangleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF161B2D),
                            contentColor = Color(0xFFFFD166),
                        ),
                    ) {
                        Text("VIEW BEST RESULTS", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                    CarSettingsForm(
                        settings = settings,
                        onSave = { updatedSettings ->
                            onSaveSettings(updatedSettings)
                            showMenu = false
                        },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showMenu = false },
                    shape = RectangleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF394B70)),
                ) {
                    Text("CLOSE", fontFamily = FontFamily.Monospace)
                }
            },
        )
    }
}

@Composable
private fun CarSettingsForm(
    settings: CarSettings,
    onSave: (CarSettings) -> Unit,
) {
    var wheelRadius by remember { mutableStateOf(settings.wheelRadius) }
    var finalDrive by remember { mutableStateOf(settings.finalDrive) }
    var gearRatios by remember { mutableStateOf(settings.gearRatios.toList()) }

    Column(
        verticalArrangement = Arrangement.spacedBy(LocalConfiguration.current.screenHeightDp.dp * 0.012f),
    ) {
        Text(
            "CAR SETTINGS",
            color = Color(0xFFFFD166),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
        )
        CarSettingsSlider(
            label = "WHEEL RADIUS",
            value = wheelRadius,
            valueLabel = "${"%.4f".format(wheelRadius)} m",
            valueRange = minOf(0.2, settings.wheelRadius)..maxOf(0.8, settings.wheelRadius),
            onValueChange = { wheelRadius = it },
        )
        CarSettingsSlider(
            label = "FINAL DRIVE",
            value = finalDrive,
            valueLabel = "%.2f".format(finalDrive),
            valueRange = minOf(1.0, settings.finalDrive)..maxOf(8.0, settings.finalDrive),
            onValueChange = { finalDrive = it },
        )
        gearRatios.forEachIndexed { index, ratio ->
            val savedRatio = settings.gearRatios.getOrNull(index) ?: ratio
            CarSettingsSlider(
                label = "GEAR ${index + 1}",
                value = ratio,
                valueLabel = "%.2f".format(ratio),
                valueRange = minOf(0.5, savedRatio)..maxOf(5.0, savedRatio),
                onValueChange = { updatedRatio ->
                    gearRatios = gearRatios.toMutableList().also { it[index] = updatedRatio }
                },
            )
        }
        Button(
            onClick = {
                val defaults = CarSettings()
                wheelRadius = defaults.wheelRadius
                finalDrive = defaults.finalDrive
                gearRatios = defaults.gearRatios
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RectangleShape,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF394B70)),
        ) {
            Text("TO DEFAULT", fontFamily = FontFamily.Monospace)
        }
        Text(
            "Saving resets the race.",
            color = Color(0xFFADB5CE),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
        )
        Button(
            onClick = {
                val updatedSettings = CarSettings(
                    wheelRadius = wheelRadius,
                    finalDrive = finalDrive,
                    gearRatios = gearRatios,
                )
                onSave(updatedSettings)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RectangleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFFFD166),
                contentColor = Color(0xFF161B2D),
            ),
        ) {
            Text("SAVE SETTINGS", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CarSettingsSlider(
    label: String,
    value: Double,
    valueLabel: String,
    valueRange: ClosedFloatingPointRange<Double>,
    onValueChange: (Double) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = Color(0xFFADB5CE), fontFamily = FontFamily.Monospace)
            Text(valueLabel, color = Color.White, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toDouble()) },
            valueRange = valueRange.start.toFloat()..valueRange.endInclusive.toFloat(),
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = Color(0xFFFFD166),
                activeTrackColor = Color(0xFFFFD166),
                inactiveTrackColor = Color(0xFF394B70),
            ),
        )
    }
}

@Composable
private fun BestTimesDialog(
    results: List<Double>,
    onDismiss: () -> Unit,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.border(2.dp, Color(0xFFFFD166)),
        shape = RectangleShape,
        containerColor = Color(0xFF161B2D),
        titleContentColor = Color(0xFFFFD166),
        textContentColor = Color.White,
        title = {
            Text(
                "BEST TIMES",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
            )
        },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = screenHeight * 0.01f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("RANK", color = Color(0xFFFFD166), fontFamily = FontFamily.Monospace)
                    Text("TIME", color = Color(0xFFFFD166), fontFamily = FontFamily.Monospace)
                }
                if (results.isEmpty()) {
                    Text(
                        "NO FINISHED RUNS",
                        modifier = Modifier.padding(vertical = screenHeight * 0.02f),
                        color = Color(0xFFADB5CE),
                        fontFamily = FontFamily.Monospace,
                    )
                } else {
                    results.forEachIndexed { index, result ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .background(if (index % 2 == 0) Color(0xFF34384A) else Color(0xFF252B40))
                                .padding(horizontal = screenWidth * 0.03f, vertical = screenHeight * 0.008f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val color = if (index == 0) Color(0xFFFFD166) else Color.White
                            Text(
                                text = "${index + 1}".padStart(2, '0'),
                                color = color,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${"%.3f".format(result)} s",
                                color = color,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF394B70),
                    contentColor = Color.White,
                ),
            ) {
                Text("CLOSE", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun StartLights(
    phase: RacePhase,
    lightStep: Int,
    modifier: Modifier = Modifier,
) {
    val drawable = when (phase) {
        RacePhase.FalseStart -> R.drawable.false_start_lights
        RacePhase.Ready, RacePhase.Racing -> R.drawable.green_green_green
        else -> when (lightStep) {
            1 -> R.drawable.one_line_lights
            2 -> R.drawable.two_line_lights
            3 -> R.drawable.three_line_lights
            else -> R.drawable.stock_lights
        }
    }
    if (phase != RacePhase.Idle)
        Image(
            painter = painterResource(drawable),
            contentDescription = when (phase) {
                RacePhase.FalseStart -> "False start: you lose"
                RacePhase.Ready, RacePhase.Racing -> "Green light: start"
                else -> "$lightStep light rows lit: wait for green"
            },
            contentScale = ContentScale.Fit,
            modifier = modifier.fillMaxWidth(0.30f).fillMaxHeight(0.28f),
        )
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
    onViewBestResults: () -> Unit,
    settings: CarSettings,
    onSaveSettings: (CarSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    Row(
        modifier = modifier.padding(horizontal = screenWidth * 0.03f, vertical = screenHeight * 0.015f)
            .fillMaxWidth()
            .border(2.dp, Color(0xFFFFD166))
            .background(Color(0xF2161B2D))
            .padding(horizontal = screenWidth * 0.025f, vertical = screenHeight * 0.01f),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatCell("DISTANCE", "${"%.1f".format(distanceTraveled)} m")
        StatCell("TIME", "${"%.3f".format(elapsedTime)} s")
        StatCell("SPEED", "${"%.0f".format(speed * 3.6)} km/h")
        MenuButton(
            onViewBestResults = onViewBestResults,
            settings = settings,
            onSaveSettings = onSaveSettings,
        )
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
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val carSize = maxWidth * 0.09f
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

interface ButtonData {
    val func: () -> Unit
    val label: String
    val enabled: Boolean
}

data class RegularButton(
    override val func: () -> Unit,
    override val label: String,
    override val enabled: Boolean
) : ButtonData

data class SwitchGearButton(
    val hasMoreGearRatios: Boolean,
    override val func: () -> Unit,
    override val label: String,
    override val enabled: Boolean
) : ButtonData

@Composable
fun Buttons(
    launchButton: ButtonData,
    shiftButton: SwitchGearButton,
    restartButton: ButtonData,
    resultsButton: ButtonData,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val contentPadding = PaddingValues(
        horizontal = screenWidth * 0.02f,
        vertical = screenHeight * 0.015f,
    )
    Row(
        modifier = modifier.padding(bottom = screenHeight * 0.02f)
            .border(2.dp, Color(0xFFFFD166))
            .background(Color(0xFF161B2D))
            .padding(screenWidth * 0.015f),
        horizontalArrangement = Arrangement.spacedBy(screenWidth * 0.02f),
    ) {
        if (launchButton.enabled)
            Button(
                onClick = launchButton.func,
                contentPadding = contentPadding,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB8362E)),
            ) {
                Text(launchButton.label)
            }
        if (shiftButton.enabled)
            Button(
                onClick = shiftButton.func,
                contentPadding = contentPadding,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC98722)),
                enabled = shiftButton.hasMoreGearRatios
            ) {
                Text(shiftButton.label)
            }
        if (restartButton.enabled)
            Button(
                onClick = restartButton.func,
                contentPadding = contentPadding,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF476B50)),
            ) {
                Text(restartButton.label)
            }
    }
}
