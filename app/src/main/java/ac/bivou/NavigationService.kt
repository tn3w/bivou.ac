package ac.bivou

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.core.location.LocationListenerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import org.maplibre.android.geometry.LatLng

class NavigationService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main)
    private val navigator get() = (application as BivouacApp).navigator
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private val listener = LocationListenerCompat { navigator.update(it.toFix()) }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onCreate() {
        super.onCreate()
        val name = getString(R.string.navigation)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_LOW),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(NOTIFICATION, notification(name, ""), type)
        } else {
            startForeground(NOTIFICATION, notification(name, ""))
        }

        val manager = getSystemService(LocationManager::class.java)
        val provider = LocationManager.GPS_PROVIDER.takeIf { it in manager.allProviders }
        manager.requestLocationUpdates(
            provider ?: LocationManager.NETWORK_PROVIDER,
            1000,
            0f,
            listener,
            Looper.getMainLooper(),
        )
        navigator.state.filterNotNull()
            .map { formatDistance(it.progress.metersToStep) to it.instruction() }
            .distinctUntilChanged()
            .onEach { (distance, instruction) ->
                notifications.notify(NOTIFICATION, notification(distance, instruction))
            }
            .launchIn(scope)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) navigator.stop()
        if (navigator.state.value == null) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(listener)
        scope.cancel()
        super.onDestroy()
    }

    private fun Navigation.instruction() = route.steps[progress.step].instruction

    private fun notification(title: String, text: String): Notification {
        val open = Intent(this, MainActivity::class.java)
        val stop = Intent(this, NavigationService::class.java).setAction(STOP)
        val immutable = PendingIntent.FLAG_IMMUTABLE
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tent)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, immutable))
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.end),
                    PendingIntent.getService(this, 0, stop, immutable),
                ).build(),
            )
            .build()
    }

    private companion object {
        const val CHANNEL = "navigation"
        const val NOTIFICATION = 1
        const val STOP = "stop"
    }
}

private fun Location.toFix() = Fix(
    position = LatLng(latitude, longitude),
    accuracy = accuracy.toDouble(),
    speed = speed.toDouble(),
    heading = bearing.takeIf { hasBearing() && speed > 1 },
)
