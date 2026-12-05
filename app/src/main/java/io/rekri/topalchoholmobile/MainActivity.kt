package io.rekri.topalchoholmobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lifecycleScope.launch {
            val settingsStore = CarSettingsStore(applicationContext)
            val savedSettings = settingsStore.load()
            val factory = viewModelFactory {
                initializer {
                    Dragster(
                        wheelRadius = savedSettings.wheelRadius,
                        finalDrive = savedSettings.finalDrive,
                        gearRatios = savedSettings.gearRatios,
                    )
                }
            }
            val dragster = ViewModelProvider(this@MainActivity, factory)[Dragster::class.java]

            launch {
                dragster.settings.collect { settings ->
                    settingsStore.save(settings)
                }
            }

            setContent {
                MaterialTheme {
                    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                        MainWidget(
                            modifier = Modifier.padding(innerPadding),
                            dragster = dragster,
                        )
                    }
                }
            }
        }
    }
}
