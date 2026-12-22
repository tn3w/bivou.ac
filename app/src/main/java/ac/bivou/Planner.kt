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
    private var current: Pair<Region, Router>? = null

    suspend fun route(trip: Trip): Route = withContext(Dispatchers.Default) {
        mutex.withLock {
            val region = regions.installed()
                .find { it.contains(trip.start) && it.contains(trip.goal) }
                ?: throw RouteProblem(R.string.no_region)
            try {
                routerFor(region).route(trip, Locale.getDefault().toLanguageTag())
            } catch (_: ValhallaException) {
                throw RouteProblem(R.string.no_route)
            }
        }
    }

    suspend fun release() = mutex.withLock {
        current?.second?.close()
        current = null
    }

    private fun routerFor(region: Region): Router {
        current?.let { (known, router) -> if (known == region) return router }
        current?.second?.close()
        val router = Router(context, File(regions.folder(region), "roads.tar"))
        current = region to router
        return router
    }
}
