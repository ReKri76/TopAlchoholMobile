package io.rekri.topalchoholmobile

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Stack
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.seconds

class Dragster(
    wheelRadius: Double = 0.4572,
    finalDrive: Double = 4.1,
    gearRatios: List<Double> = listOf(2.48, 1.48, 1.0),
) : ViewModel() {

    private val _settings = MutableStateFlow(CarSettings(wheelRadius, finalDrive, gearRatios.toList()))
    val settings: StateFlow<CarSettings> = _settings.asStateFlow()

    var wheelRadius: Double
        get() = _settings.value.wheelRadius
        set(value) {
            _settings.value = _settings.value.copy(wheelRadius = value)
            reset()
        }

    var finalDrive: Double
        get() = _settings.value.finalDrive
        set(value) {
            _settings.value = _settings.value.copy(finalDrive = value)
            reset()
        }

    var gearRatios: List<Double>
        get() = _settings.value.gearRatios.toList()
        set(value) {
            _settings.value = _settings.value.copy(gearRatios = value.toList())
            reset()
        }

    // rpm to torque [N*m]
    private val torqueCurve = listOf(
        3_000 to 760.0,
        3_500 to 841.0,
        4_000 to 908.0,
        4_500 to 949.0,
        5_000 to 976.0,
        5_500 to 991.0,
        6_000 to 994.0,
        6_500 to 1003.0,
        6_900 to 995.0,
        7_200 to 949.0,
        7_400 to 882.0,
    )

    private val remainingGearRatios = Stack<Double>()

    private companion object {
        const val G = 9.80665                   // [m/s^2]
        const val QUARTER_MILE = 402.336        // [m]
        const val AIR_DENSITY = 1.225           // [kg/m^3]
        const val MASS = 990.0                  // [kg]
        const val REAR_WEIGHT_SHARE = 0.55      // [0..1]
        const val CG_HEIGHT = 0.55              // [m]
        const val WHEELBASE = 3.2               // [m]

        const val TRACTION_COEF = 4.0           // dimensionless
        const val ROLLING_COEF = 0.015          // dimensionless

        const val DRIVETRAIN_EFFICIENCY = 0.95  // [0..1]
        const val GRADE_ANGLE = 0.0             // [rad]
        const val FRONTAL_AREA = 2.5            // [m^2]
        const val CD = 0.35                     // dimensionless
        const val DOWNFORCE_CL_A = 0.5          // Cl*A [m^2]
        const val DOWNFORCE_REAR_SHARE = 0.55   // [0..1]

        const val LIMITER_HYSTERESIS = 150      // [rpm]
        const val ENGINE_BRAKING_TORQUE = -60.0 // [N*m]
    }

    @Volatile
    private var shifting = false

    @Volatile
    private var limiterCut = false

    init {
        resetGears()
    }

    data class UiState(
        val speed: Double,              // [m/s]
        val rpm: Int,                   // [rpm]
        val acceleration: Double,       // [m/s^2]
        val distanceTraveled: Double,   // [m]
        val elapsedTime: Double = 0.0,  // [s]
        val finished: Boolean = false,
        val switchingEnabled: Boolean = true
    )

    private fun initialState() = UiState(
        speed = 0.0,
        rpm = torqueCurve.first().first,
        acceleration = 0.0,
        distanceTraveled = 0.0,
        elapsedTime = 0.0,
        finished = false,
        switchingEnabled = remainingGearRatios.size != 1
    )

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private fun resetGears() {
        remainingGearRatios.clear()
        remainingGearRatios.addAll(_settings.value.gearRatios.reversed())
    }

    // [rpm per m/s]
    private fun rpmPerSpeed(gear: Double) =
        60.0 * gear * finalDrive / (2 * Math.PI * wheelRadius)

    // speed [m/s] -> [rpm]
    private fun rawRpm(speed: Double, gear: Double): Int =
        (speed * rpmPerSpeed(gear)).toInt()

    private fun rpmFor(speed: Double, gear: Double): Int =
        rawRpm(speed, gear).coerceIn(torqueCurve.first().first, torqueCurve.last().first)

    // returns torque [N*m]
    private fun torqueFor(rpm: Int): Double {
        if (rpm <= torqueCurve.first().first) return torqueCurve.first().second
        if (rpm >= torqueCurve.last().first) return torqueCurve.last().second

        val upperIndex = torqueCurve.indexOfFirst { it.first >= rpm }
        val (lowerRpm, lowerTorque) = torqueCurve[upperIndex - 1]
        val (upperRpm, upperTorque) = torqueCurve[upperIndex]

        val progress = (rpm - lowerRpm).toDouble() / (upperRpm - lowerRpm)
        return lowerTorque + (upperTorque - lowerTorque) * progress
    }

    // returns acceleration [m/s^2]; rpm [rpm], speed [m/s]
    private fun accelerationFor(
        rpm: Int,
        gear: Double,
        speed: Double,
        limiterCut: Boolean = false
    ): Double {
        val torque = if (limiterCut) ENGINE_BRAKING_TORQUE else torqueFor(rpm)                     // [N*m]
        val driveForce = torque * gear * finalDrive * DRIVETRAIN_EFFICIENCY / wheelRadius        // [N]
        val q = 0.5 * AIR_DENSITY * speed * speed                                                  // [Pa]
        val drag = q * CD * FRONTAL_AREA                                                           // [N]
        val downforce = q * DOWNFORCE_CL_A                                                         // [N]
        val weight = MASS * G                                                                      // [N]
        val rolling = ROLLING_COEF * (weight * cos(GRADE_ANGLE) + downforce)                       // [N]
        val slope = weight * sin(GRADE_ANGLE)                                                      // [N]
        val resistance = drag + rolling + slope                                                    // [N]

        val engineAcc = (driveForce - resistance) / MASS                                           // [m/s^2]
        if (driveForce <= 0) return engineAcc
        val staticRearLoad = weight * cos(GRADE_ANGLE) * REAR_WEIGHT_SHARE +
                downforce * DOWNFORCE_REAR_SHARE                                                   // [N]
        val transfer = TRACTION_COEF * CG_HEIGHT / WHEELBASE                                       // dimensionless
        val denominator = (MASS * (1 - transfer)).coerceAtLeast(MASS * 0.05)                       // [kg]
        val tractionAcc = (TRACTION_COEF * staticRearLoad - resistance) / denominator              // [m/s^2]

        return minOf(engineAcc, tractionAcc)
    }

    fun start() {
        _uiState.update { state ->
            val gear = remainingGearRatios.peek()
            val rpm = torqueCurve.first().first
            state.copy(
                rpm = rpm,
                acceleration = accelerationFor(rpm, gear, 0.0)
            )
        }
    }

    fun reset() {
        shifting = false
        resetGears()
        _uiState.value = initialState()
    }

    // Advance the race clock after the green light, before the driver's reaction.
    fun waitForStart(timeDelta: Double) {
        _uiState.update { state ->
            if (state.finished) state else state.copy(elapsedTime = state.elapsedTime + timeDelta)
        }
    }

    // timeDelta [s]
    fun move(timeDelta: Double) {
        _uiState.update { state ->
            if (state.finished) return@update state

            val next = if (shifting) {
                state.copy(
                    distanceTraveled = state.distanceTraveled + state.speed * timeDelta,   // [m]
                    elapsedTime = state.elapsedTime + timeDelta                            // [s]
                )
            } else {
                val gear = remainingGearRatios.peek()
                val limiterRpm = torqueCurve.last().first                                  // [rpm]

                val speed = (state.speed + state.acceleration * timeDelta).coerceAtLeast(0.0)  // [m/s]
                val distanceTraveled =
                    state.distanceTraveled + (state.speed + speed) / 2 * timeDelta             // [m]

                val raw = rawRpm(speed, gear)                                              // [rpm]
                val cut = when {
                    raw >= limiterRpm -> true
                    raw <= limiterRpm - LIMITER_HYSTERESIS -> false
                    else -> limiterCut
                }
                val rpm = rpmFor(speed, gear)                                              // [rpm]

                state.copy(
                    speed = speed,
                    rpm = rpm,
                    acceleration = accelerationFor(rpm, gear, speed, cut),
                    distanceTraveled = distanceTraveled,
                    elapsedTime = state.elapsedTime + timeDelta
                )
            }

            finishIfCrossed(state, next)
        }
    }

    private fun finishIfCrossed(prev: UiState, next: UiState): UiState {
        if (next.distanceTraveled < QUARTER_MILE) return next

        val travelled = next.distanceTraveled - prev.distanceTraveled                      // [m]
        val fraction = if (travelled > 0) {
            (QUARTER_MILE - prev.distanceTraveled) / travelled                             // [0..1]
        } else {
            1.0
        }

        return next.copy(
            speed = prev.speed + (next.speed - prev.speed) * fraction,                     // [m/s]
            acceleration = 0.0,
            distanceTraveled = QUARTER_MILE,
            elapsedTime = prev.elapsedTime + (next.elapsedTime - prev.elapsedTime) * fraction, // [s]
            finished = true
        )
    }

    suspend fun upGear() {
        if (remainingGearRatios.size <= 1 || shifting || _uiState.value.finished) return
        shifting = true

        _uiState.update { it.copy(acceleration = 0.0) }

        remainingGearRatios.pop()
        val newRatio = remainingGearRatios.peek()

        delay(0.1.seconds)

        _uiState.update { state ->
            if (state.finished) return@update state

            val rpm = rpmFor(state.speed, newRatio)
            state.copy(
                rpm = rpm,
                acceleration = accelerationFor(rpm, newRatio, state.speed),
                switchingEnabled = remainingGearRatios.size != 1
            )
        }
        shifting = false
    }
}

//я нихуя не понимаю, никогда больше не буду пытаться симулировать физику
