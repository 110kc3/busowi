package pl.busowi.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pl.busowi.app.BusowiApplication

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val application = application as BusowiApplication
        setContent {
            BusowiTheme {
                BusowiApp(application.timetable, application.liveFeed, application.favourites)
            }
        }
    }
}
