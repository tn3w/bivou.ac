package ac.bivou

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.io.IOException

enum class End { Start, Goal }

data class MapState(
    val installed: List<Region> = emptyList(),
    val available: List<Region> = emptyList(),
    val downloads: Map<String, Float> = emptyMap(),
    val category: Category? = null,
    val start: Spot? = null,
    val goal: Spot? = null,
    val searching: End? = null,
    val picking: End? = null,
    val results: List<Spot> = emptyList(),
    val mode: Mode = Mode.Car,
    val styles: Map<Mode, Style> = emptyMap(),
    val origin: LatLng? = null,
    val routes: Map<Mode, Route> = emptyMap(),
    val problems: Map<Mode, Int> = emptyMap(),
    @param:StringRes val message: Int? = null,
) {
    val style get() = styleOf(mode)
    val route get() = routes[mode]
    val problem get() = problems[mode]
    val isPlanning get() = goal != null && route == null && problem == null

    fun styleOf(mode: Mode) = styles[mode] ?: Style.Fast

    fun withoutRoutes() = copy(origin = null, routes = emptyMap(), problems = emptyMap())
}

class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BivouacApp
    val regions = app.regions
    val navigator = app.navigator
    private val mutableState = MutableStateFlow(MapState(installed = regions.installed()))
    val state = mutableState.asStateFlow()

    private var planJob: Job? = null
    private var searchJob: Job? = null

    fun loadRegions() {
        viewModelScope.launch {
            try {
                val available = regions.available()
                mutableState.update { it.copy(available = available) }
            } catch (_: IOException) {
                show(R.string.no_connection)
            } catch (_: SerializationException) {
                show(R.string.no_connection)
            }
        }
    }

    fun download(region: Region) {
        if (region.id in state.value.downloads) return

        viewModelScope.launch {
            progress(region, 0f)
            try {
                regions.install(region) { progress(region, it) }
                app.planner.release()
            } catch (_: IOException) {
                show(R.string.download_failed)
            }
            mutableState.update {
                it.copy(
                    installed = regions.installed(),
                    downloads = it.downloads - region.id,
                )
            }
        }
    }

    fun delete(region: Region) {
        viewModelScope.launch {
            app.planner.release()
            withContext(Dispatchers.IO) { regions.delete(region) }
            mutableState.update { it.copy(installed = regions.installed()) }
        }
    }

    fun showOnMap(category: Category?) =
        mutableState.update { it.copy(category = category, searching = null) }

    fun openSearch(end: End) =
        mutableState.update { it.copy(searching = end, results = emptyList()) }

    fun closeSearch() = mutableState.update { it.copy(searching = null) }

    fun search(text: String, near: LatLng?) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(150)
            val files = state.value.installed.map {
                File(regions.folder(it), "search.db")
            }
            val results = search(files, text, near)
            mutableState.update { it.copy(results = results) }
        }
    }

    fun pickOnMap() =
        mutableState.update { it.copy(picking = it.searching, searching = null) }

    fun stopPicking() = mutableState.update { it.copy(picking = null) }

    fun choose(spot: Spot?, end: End = state.value.picking ?: End.Goal) {
        mutableState.update {
            val chosen =
                if (end == End.Start) it.copy(start = spot) else it.copy(goal = spot)
            chosen.copy(searching = null, picking = null).withoutRoutes()
        }
        plan()
    }

    fun swap() {
        mutableState.update {
            val start = it.start ?: it.origin?.let { origin -> Spot(origin) }
            if (start == null) return@update it
            it.copy(start = it.goal, goal = start).withoutRoutes()
        }
        plan()
    }

    fun travelBy(mode: Mode) {
        mutableState.update { it.copy(mode = mode) }
        plan()
    }

    fun prefer(style: Style) {
        mutableState.update {
            it.copy(
                styles = it.styles + (it.mode to style),
                routes = it.routes - it.mode,
                problems = it.problems - it.mode,
            )
        }
        plan()
    }

    fun retry() {
        mutableState.update { it.withoutRoutes() }
        plan()
    }

    fun close() {
        planJob?.cancel()
        mutableState.update { it.copy(start = null, goal = null).withoutRoutes() }
    }

    fun navigate() {
        val current = state.value
        val route = current.route ?: return
        val start = current.origin ?: return
        val goal = current.goal ?: return
        navigator.start(Trip(start, goal.position, current.mode, current.style), route)
    }

    fun messageShown() = mutableState.update { it.copy(message = null) }

    private fun plan() {
        planJob?.cancel()
        planJob = viewModelScope.launch {
            val current = state.value
            val goal = current.goal ?: return@launch
            val origin =
                current.start?.position ?: current.origin ?: app.currentPosition()
            if (origin == null) {
                val problems = Mode.entries.associateWith { R.string.no_location }
                mutableState.update { it.copy(problems = problems) }
                return@launch
            }

            mutableState.update { it.copy(origin = origin) }
            (listOf(current.mode) + Mode.entries).distinct()
                .filter { it !in current.routes && it !in current.problems }
                .forEach { mode ->
                    val style = current.styleOf(mode)
                    calculate(Trip(origin, goal.position, mode, style))
                }
        }
    }

    private suspend fun calculate(trip: Trip) {
        try {
            val route = app.planner.route(trip)
            mutableState.update { it.copy(routes = it.routes + (trip.mode to route)) }
        } catch (problem: RouteProblem) {
            mutableState.update {
                it.copy(problems = it.problems + (trip.mode to problem.text))
            }
        }
    }

    private fun progress(region: Region, progress: Float) = mutableState.update {
        it.copy(downloads = it.downloads + (region.id to progress))
    }

    private fun show(@StringRes message: Int) =
        mutableState.update { it.copy(message = message) }
}
