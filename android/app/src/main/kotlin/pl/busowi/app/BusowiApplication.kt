package pl.busowi.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.TimetableHolder
import pl.busowi.core.realtime.RealtimeClient

class BusowiApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob())
    lateinit var timetable: TimetableHolder
        private set
    lateinit var liveFeed: LiveFeed
        private set
    lateinit var favourites: Favourites
        private set

    override fun onCreate() {
        super.onCreate()
        timetable = TimetableHolder(this, applicationScope)
        liveFeed = LiveFeed(RealtimeClient())
        favourites = Favourites(this)
        timetable.start()
    }
}
