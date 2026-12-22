package ac.bivou

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.location.Location
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.gson.JsonObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.OnLocationCameraTransitionListener
import org.maplibre.android.location.engine.LocationEngineDefault
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property.NONE
import org.maplibre.android.style.layers.Property.VISIBLE
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val UNDRINKABLE = "undrinkable"
private const val TREAT = "treat"

private val categoryColors = mapOf(
    Category.Shelter to Color(0xFF2F6B4F),
    Category.Camping to Color(0xFF2F6B4F),
    Category.Water to Color(0xFF1769C2),
    Category.Food to Color(0xFFB4501E),
    Category.Fruit to Color(0xFF5B7F1C),
)

@Composable
fun MapCanvas(
    state: MapState,
    navigation: Navigation?,
    folders: Map<String, String>,
    located: Boolean,
    onMap: (MapLibreMap) -> Unit,
    onChoose: (Spot) -> Unit,
    onTap: (LatLng) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val images = placeImages()
    val choose by rememberUpdatedState(onChoose)
    val tap by rememberUpdatedState(onTap)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val view = rememberMapView { ready ->
        ready.uiSettings.isLogoEnabled = false
        ready.uiSettings.isCompassEnabled = false
        val margin = with(density) { 16.dp.roundToPx() }
        ready.uiSettings.setAttributionMargins(margin, 0, 0, margin * 2)
        ready.addOnMapLongClickListener { point ->
            choose(Spot(point))
            true
        }
        ready.addOnMapClickListener { point ->
            ready.spotAt(point)?.let(choose) ?: tap(point)
            true
        }
        map = ready
        onMap(ready)
    }

    val dark = isSystemInDarkTheme()
    LaunchedEffect(map, folders, dark) {
        val current = map ?: return@LaunchedEffect
        val template = context.assets.open("style.json").use {
            it.readBytes().decodeToString()
        }
        style = null
        current.setStyle(Style.Builder().fromJson(buildStyle(template, folders, dark))) {
            images.forEach { (name, image) -> it.addImage(name, image) }
            style = it
        }
    }

    val route = navigation?.route ?: state.route
    LaunchedEffect(style, state.category) { style?.showCategory(state.category) }
    LaunchedEffect(style, route, state.origin, state.goal) {
        style?.showRoute(route, state.origin, state.goal?.position)
    }
    LaunchedEffect(style, located) {
        val loaded = style ?: return@LaunchedEffect
        if (located) map?.showLocation(context, loaded)
    }
    LaunchedEffect(style, located, navigation != null) {
        if (style == null || !located) return@LaunchedEffect
        if (navigation != null) map?.startGuiding() else map?.stopGuiding(context)
    }
    LaunchedEffect(map, state.route, navigation == null) {
        val points = state.route?.points ?: return@LaunchedEffect
        if (navigation != null || points.distinct().size < 2) return@LaunchedEffect
        val bounds = LatLngBounds.Builder().includes(points).build()
        val side = with(density) { 48.dp.roundToPx() }
        val panel = with(density) { 300.dp.roundToPx() }
        val camera = CameraUpdateFactory
            .newLatLngBounds(bounds, 0.0, 0.0, side, panel, side, panel)
        map?.animateCamera(camera)
    }
    LaunchedEffect(style, located, navigation?.progress) {
        if (style != null && located) navigation?.let { map?.showProgress(it.progress) }
    }

    AndroidView(factory = { view }, modifier = modifier)
}

@Composable
private fun rememberMapView(onReady: (MapLibreMap) -> Unit): MapView {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember {
        MapLibre.getInstance(context)
        MapView(context).apply {
            onCreate(null)
            getMapAsync(onReady)
        }
    }

    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.onStop()
            view.onDestroy()
        }
    }
    return view
}

@SuppressLint("MissingPermission")
private fun MapLibreMap.showLocation(context: Context, style: Style) {
    val options = LocationComponentActivationOptions.builder(context, style).build()
    locationComponent.activateLocationComponent(options)
    locationComponent.isLocationComponentEnabled = true
}

@SuppressLint("MissingPermission")
fun MapLibreMap.followLocation() {
    if (!locationComponent.isLocationComponentActivated) return
    locationComponent.setCameraMode(CameraMode.TRACKING, 750L, 15.0, null, null, null)
}

@SuppressLint("MissingPermission")
fun MapLibreMap.followRoute() {
    if (!locationComponent.isLocationComponentActivated) return
    val top = height * 0.4
    val lowerPuck = object : OnLocationCameraTransitionListener {
        override fun onLocationCameraTransitionFinished(mode: Int) =
            locationComponent.paddingWhileTracking(doubleArrayOf(0.0, top, 0.0, 0.0))

        override fun onLocationCameraTransitionCanceled(mode: Int) = Unit
    }
    val mode = CameraMode.TRACKING_GPS
    locationComponent.setCameraMode(mode, 750L, 17.0, null, 45.0, lowerPuck)
}

@SuppressLint("MissingPermission")
private fun MapLibreMap.startGuiding() {
    if (!locationComponent.isLocationComponentActivated) return
    locationComponent.locationEngine = null
    locationComponent.renderMode = RenderMode.GPS
    followRoute()
}

@SuppressLint("MissingPermission")
private fun MapLibreMap.stopGuiding(context: Context) {
    if (!locationComponent.isLocationComponentActivated) return
    if (locationComponent.renderMode != RenderMode.GPS) return
    locationComponent.renderMode = RenderMode.NORMAL
    locationComponent.cameraMode = CameraMode.NONE
    val flat = CameraPosition.Builder(cameraPosition).bearing(0.0).tilt(0.0)
        .padding(0.0, 0.0, 0.0, 0.0).build()
    moveCamera(CameraUpdateFactory.newCameraPosition(flat))
    locationComponent.locationEngine =
        LocationEngineDefault.getDefaultLocationEngine(context)
}

private fun MapLibreMap.showProgress(progress: Progress) {
    if (!locationComponent.isLocationComponentActivated) return
    val location = Location("route").apply {
        latitude = progress.position.latitude
        longitude = progress.position.longitude
        bearing = progress.bearing.toFloat()
        time = System.currentTimeMillis()
    }
    locationComponent.forceLocationUpdate(location)
}

@SuppressLint("MissingPermission")
fun MapLibreMap.location(): LatLng? {
    if (!locationComponent.isLocationComponentActivated) return null
    return locationComponent.lastKnownLocation?.let { LatLng(it.latitude, it.longitude) }
}

private fun MapLibreMap.spotAt(point: LatLng): Spot? {
    val target = projection.toScreenLocation(point)
    val reach = 24f
    val area =
        RectF(target.x - reach, target.y - reach, target.x + reach, target.y + reach)
    val layers = style?.layers.orEmpty().map { it.id }.filter { it.startsWith("places-") }
    val feature = queryRenderedFeatures(area, *layers.toTypedArray()).firstOrNull()
    return feature?.toSpot()
}

private fun Feature.toSpot(): Spot? {
    val point = geometry() as? Point ?: return null
    fun text(key: String) =
        if (hasNonNullValueForProperty(key)) getStringProperty(key) else null
    fun flag(key: String) =
        if (hasNonNullValueForProperty(key)) getBooleanProperty(key) else null
    val categories = text("categories").orEmpty().split(",")
    val place = Place(
        categories = Category.entries.filter { it.id in categories },
        water = text("water"),
        shelter = text("shelter"),
        free = flag("free"),
        sources = text("sources"),
    )
    val position = LatLng(point.latitude(), point.longitude())
    return Spot(position, text("name"), place = place)
}

private fun Style.showCategory(category: Category?) {
    val pins = layers.filterIsInstance<SymbolLayer>().filter {
        it.id.startsWith("places-")
    }
    if (category == null) return pins.forEach { it.setProperties(visibility(NONE)) }

    val icon = when (category) {
        Category.Water -> Expression.match(
            Expression.get("water"),
            Expression.literal(category.id),
            Expression.stop(TREAT, TREAT),
            Expression.stop(UNDRINKABLE, UNDRINKABLE),
        )

        else -> Expression.literal(category.id)
    }
    val listed =
        Expression.`in`(Expression.literal(category.id), Expression.get("categories"))
    pins.forEach {
        it.setProperties(iconImage(icon), visibility(VISIBLE))
        it.setFilter(listed)
    }
}

private fun Style.showRoute(route: Route?, start: LatLng?, goal: LatLng?) {
    val line = route?.points.orEmpty().map { Point.fromLngLat(it.longitude, it.latitude) }
    getSourceAs<GeoJsonSource>("route")?.setGeoJson(LineString.fromLngLats(line))

    val features = listOf("start" to start, "end" to goal).mapNotNull { (end, position) ->
        val properties = JsonObject().apply { addProperty("end", end) }
        position?.let {
            Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude), properties)
        }
    }
    val collection = FeatureCollection.fromFeatures(features)
    getSourceAs<GeoJsonSource>("ends")?.setGeoJson(collection)
}

@Composable
private fun placeImages(): Map<String, Bitmap> {
    val density = LocalDensity.current
    val images = Category.entries.associate { category ->
        val color = categoryColors[category] ?: Color(0xFF55605A)
        category.id to (rememberVectorPainter(category.icon()) to color)
    }
    val water = rememberVectorPainter(Icons.Rounded.WaterDrop)
    val crossed = rememberVectorPainter(Icons.Rounded.FormatColorReset)
    val special = mapOf(
        TREAT to (water to Color(0xFFB86E00)),
        UNDRINKABLE to (crossed to Color(0xFFC62828)),
    )
    return remember(density) {
        (images + special).mapValues { (_, image) ->
            pin(image.first, image.second, density)
        }
    }
}

private fun pin(icon: Painter, color: Color, density: Density): Bitmap {
    val side = with(density) { 30.dp.roundToPx() }
    val image = ImageBitmap(side, side)
    val size = Size(side.toFloat(), side.toFloat())
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), size) {
        drawCircle(Color.White)
        drawCircle(color, radius = size.minDimension / 2 - 1.5.dp.toPx())
        inset(6.dp.toPx()) {
            with(icon) {
                draw(this@inset.size, colorFilter = ColorFilter.tint(Color.White))
            }
        }
    }
    return image.asAndroidBitmap()
}
