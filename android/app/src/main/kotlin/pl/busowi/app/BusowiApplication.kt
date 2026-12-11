package pl.busowi.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.maplibre.android.MapLibre
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.OfflineMaps
import pl.busowi.app.data.TimetableHolder
import pl.busowi.app.data.VehicleFeed
import pl.busowi.core.realtime.RealtimeClient
import pl.busowi.core.realtime.VehicleClient

class BusowiApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob())
    lateinit var timetable: TimetableHolder
        private set
    lateinit var liveFeed: LiveFeed
        private set
    lateinit var vehicleFeed: VehicleFeed
        private set
    lateinit var favourites: Favourites
        private set
    lateinit var offlineMaps: OfflineMaps
        private set

    override fun onCreate() {
        super.onCreate()
        timetable = TimetableHolder(this, applicationScope)
        liveFeed = LiveFeed(RealtimeClient())
        vehicleFeed = VehicleFeed(VehicleClient())
        favourites = Favourites(this)
        offlineMaps = OfflineMaps(this, applicationScope)
        runCatching { MapLibre.getInstance(this) }
        timetable.start()
    }
}
