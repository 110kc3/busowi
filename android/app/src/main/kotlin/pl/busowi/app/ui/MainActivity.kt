package pl.busowi.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.busowi.app.BusowiApplication

const val EXTRA_STOP_NAME = "pl.busowi.app.STOP_NAME"

data class StopRequest(val name: String, val requestedAt: Long = System.nanoTime())

class MainActivity : ComponentActivity() {
    private var requestedStop by mutableStateOf<StopRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) requestedStop = intent?.getStringExtra(EXTRA_STOP_NAME)?.let(::StopRequest)
        val application = application as BusowiApplication
        setContent {
            BusowiTheme {
                BusowiApp(application, requestedStop)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedStop = intent.getStringExtra(EXTRA_STOP_NAME)?.let(::StopRequest)
    }
}
