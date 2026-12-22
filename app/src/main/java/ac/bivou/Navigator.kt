package ac.bivou

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class Navigation(
    val trip: Trip,
    val route: Route,
    val progress: Progress,
    val rerouting: Boolean = false,
    val arrived: Boolean = false,
    val muted: Boolean = false,
)

class Navigator(private val context: Context, private val planner: Planner) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutableState = MutableStateFlow<Navigation?>(null)
    val state = mutableState.asStateFlow()

    private var voice: Voice? = null
    private var detector = OffRouteDetector(Mode.Walk)
    private var prompter: Prompter? = null
    private var reroute: Job? = null

    fun start(trip: Trip, route: Route) {
        val start = follow(route, Fix(route.points.first(), 0.0, 0.0), 0.0)
        mutableState.value = Navigation(trip, route, start)
        detector = OffRouteDetector(trip.mode)
        prompter = Prompter(route)
        voice = voice ?: Voice(context)
        say(route.steps.first().run { command ?: instruction })
        context.startForegroundService(Intent(context, NavigationService::class.java))
    }

    fun stop() {
        reroute?.cancel()
        voice?.close()
        voice = null
        mutableState.value = null
        context.stopService(Intent(context, NavigationService::class.java))
    }

    fun toggleVoice() {
        mutableState.update { it?.copy(muted = !it.muted) }
        if (state.value?.muted == true) voice?.silence()
    }

    fun update(fix: Fix) {
        val current = state.value ?: return
        if (current.arrived || fix.accuracy > WORST_ACCURACY) return

        val progress = follow(current.route, fix, current.progress.along)
        val lost = detector.isLost(progress, fix)
        val arrived =
            !lost && progress.metersLeft < ARRIVAL && progress.offset < ARRIVAL * 2
        mutableState.update { it?.copy(progress = progress, arrived = arrived) }

        if (arrived) return say(current.route.steps.last().instruction)
        if (lost) return findNewRoute(fix, progress)
        prompter?.next(progress, fix.speed)?.let { say(spoken(it)) }
    }

    private fun findNewRoute(fix: Fix, progress: Progress) {
        if (reroute?.isActive == true) return
        val current = state.value ?: return
        mutableState.update { it?.copy(rerouting = true) }

        reroute = scope.launch {
            val trip = current.trip.copy(start = fix.position, heading = fix.heading)
            try {
                val route = planner.route(trip)
                val start = follow(route, fix, 0.0)
                prompter = Prompter(route)
                mutableState.update {
                    it?.copy(
                        trip = trip,
                        route = route,
                        progress = start,
                        rerouting = false,
                    )
                }
                say(route.steps.first().run { command ?: instruction })
            } catch (_: RouteProblem) {
                mutableState.update { it?.copy(progress = progress, rerouting = false) }
            }
            detector.reset()
        }
    }

    private fun spoken(prompt: Prompt): String {
        val meters = prompt.meters ?: return prompt.text
        return context.getString(R.string.in_meters, roundedMeters(meters), prompt.text)
    }

    private fun say(text: String) {
        if (state.value?.muted == false) voice?.say(text)
    }

    private companion object {
        const val WORST_ACCURACY = 100.0
        const val ARRIVAL = 15.0
    }
}
