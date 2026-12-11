package pl.busowi.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import pl.busowi.core.data.PackageInfo
import pl.busowi.core.data.SUPPORTED_SCHEMA_VERSION
import pl.busowi.core.data.StopLines
import pl.busowi.core.data.TimetableRepository
import pl.busowi.core.routing.JourneyPlanner
import pl.busowi.core.search.RouteCatalog
import pl.busowi.core.search.StopSearch
import pl.busowi.core.update.InstallResult
import pl.busowi.core.update.PackageInstaller
import java.io.File
import java.time.Duration
import java.time.Instant

class Timetable(private val database: pl.busowi.core.data.SqlDatabase, private val onClose: () -> Unit = {}) {
    val repository = TimetableRepository(database)
    val info: PackageInfo = repository.packageInfo()
    val search = StopSearch(repository.stops())
    val lines = RouteCatalog(repository.routes())
    val stopLines = StopLines(repository)
    val planner = JourneyPlanner(repository, search.groups.flatMap { it.stops })

    fun close() = onClose()
}

sealed interface DataState {
    data object Loading : DataState
    data object Downloading : DataState
    data class Failed(val message: String) : DataState
    data class Ready(val timetable: Timetable, val appUpdateRequired: Boolean = false) : DataState
}

class TimetableHolder(context: Context, private val scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("timetable", Context.MODE_PRIVATE)
    private val installer = PackageInstaller(File(context.filesDir, "packages"), isUsable = ::isUsable)
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow<DataState>(DataState.Loading)
    val state: StateFlow<DataState> = mutableState

    fun start() {
        scope.launch(Dispatchers.IO) {
            mutex.withLock { openInstalled() }
            refresh(force = false)
        }
    }

    fun refreshNow() {
        scope.launch(Dispatchers.IO) { refresh(force = true) }
    }

    private suspend fun refresh(force: Boolean) = mutex.withLock {
        val lastCheck = Instant.ofEpochMilli(preferences.getLong(LAST_CHECK, 0))
        val ready = mutableState.value as? DataState.Ready
        if (!force && ready != null && Duration.between(lastCheck, Instant.now()) < CHECK_INTERVAL) return@withLock
        if (ready == null) mutableState.value = DataState.Downloading
        try {
            when (installer.update()) {
                is InstallResult.Installed -> openInstalled()
                is InstallResult.AlreadyCurrent -> if (ready == null) openInstalled()
                is InstallResult.AppUpdateRequired -> mutableState.value =
                    ready?.copy(appUpdateRequired = true) ?: DataState.Failed("app update required")
            }
            preferences.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
        } catch (error: Exception) {
            if (ready == null) mutableState.value = DataState.Failed(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun openInstalled() {
        val previous = (mutableState.value as? DataState.Ready)?.timetable
        val opened = openFile(installer.currentPackage())
            ?: installer.fallBackToPrevious()?.let(::openFile)
            ?: return
        mutableState.value = DataState.Ready(opened)
        previous?.let { old ->
            scope.launch {
                delay(OLD_PACKAGE_GRACE.toMillis())
                old.close()
            }
        }
    }

    private fun openFile(file: File?): Timetable? = file?.let {
        runCatching { AndroidSqlDatabase.openReadOnly(it).let { database -> Timetable(database, database::close) } }.getOrNull()
    }

    private fun isUsable(file: File): Boolean = runCatching {
        AndroidSqlDatabase.openReadOnly(file).use { database ->
            val repository = TimetableRepository(database)
            repository.packageInfo().schemaVersion <= SUPPORTED_SCHEMA_VERSION && repository.stops().isNotEmpty()
        }
    }.getOrDefault(false)

    private companion object {
        const val LAST_CHECK = "last_check_millis"
        val CHECK_INTERVAL: Duration = Duration.ofHours(6)
        val OLD_PACKAGE_GRACE: Duration = Duration.ofSeconds(30)
    }
}
