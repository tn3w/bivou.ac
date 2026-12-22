package ac.bivou

import android.content.Context
import androidx.annotation.StringRes
import com.valhalla.valhalla.ValhallaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class RouteProblem(@param:StringRes val text: Int) : Exception()

class Planner(private val context: Context, private val regions: Regions) {
    private val mutex = Mutex()
    private val routers = mutableMapOf<Region, Router>()

    suspend fun route(trip: Trip): Route = withContext(Dispatchers.Default) {
        mutex.withLock {
            val suitable = regions.installed()
                .filter { it.contains(trip.start) && it.contains(trip.goal) }
            if (suitable.isEmpty()) throw RouteProblem(R.string.no_region)
            suitable.mapNotNull { route(trip, it) }
                .minByOrNull { it.metersFrom(trip.start) + it.metersShortOf(trip.goal) }
                ?: throw RouteProblem(R.string.no_route)
        }
    }

    suspend fun release() = mutex.withLock {
        routers.values.forEach { it.close() }
        routers.clear()
    }

    private fun route(trip: Trip, region: Region): Route? {
        val router = routers.getOrPut(region) {
            Router(context, File(regions.folder(region), "roads.tar"))
        }
        return try {
            router.route(trip, Locale.getDefault().toLanguageTag())
        } catch (_: ValhallaException) {
            null
        }
    }
}
