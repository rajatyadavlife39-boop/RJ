package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.core.configureAppCheck
import com.example.device.WakeWordEventBus
import com.example.device.WakeWordService
import com.example.ui.AppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        handleWakeIntent(intent)
        setContent {
            AppRoot()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    private fun handleWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(WakeWordService.EXTRA_WAKE_TRIGGERED, false) == true) {
            val command = intent.getStringExtra(WakeWordService.EXTRA_WAKE_COMMAND)
            intent.removeExtra(WakeWordService.EXTRA_WAKE_TRIGGERED)
            intent.removeExtra(WakeWordService.EXTRA_WAKE_COMMAND)
            WakeWordEventBus.emitWake(command)
        }
    }
}
