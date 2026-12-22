package ac.bivou

import android.content.Context
import androidx.annotation.StringRes
import com.valhalla.valhalla.ValhallaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

class RouteProblem(@param:StringRes val text: Int) : Exception()

class Planner(private val context: Context, private val regions: Regions) {
    private val mutex = Mutex()
    private val routers = mutableMapOf<String, Router>()

    suspend fun route(trip: Trip): Route = withContext(Dispatchers.Default) {
        mutex.withLock {
            val installed = regions.installed()
            if (!installed.cover(trip)) throw RouteProblem(R.string.no_region)
            val networks = installed.groupBy {
                it.network
            }.filterValues { it.cover(trip) }
            if (networks.isEmpty()) throw RouteProblem(R.string.outdated_region)

            networks.keys.firstNotNullOfOrNull { route(trip, it) }
                ?: throw RouteProblem(R.string.no_route)
        }
    }

    suspend fun release() = mutex.withLock {
        routers.values.forEach { it.close() }
        routers.clear()
    }

    private fun route(trip: Trip, network: String): Route? {
        val router = routers.getOrPut(network) { Router(context, regions.roads(network)) }
        return try {
            router.route(trip, Locale.getDefault().toLanguageTag())
        } catch (_: ValhallaException) {
            null
        }
    }
}

fun List<Region>.cover(trip: Trip) =
    any { it.contains(trip.start) } && any { it.contains(trip.goal) }
