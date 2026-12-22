package ac.bivou

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cabin
import androidx.compose.material.icons.rounded.Deck
import androidx.compose.material.icons.rounded.DirectionsBoat
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Elevator
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Shower
import androidx.compose.material.icons.rounded.Stairs
import androidx.compose.material.icons.rounded.Straight
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

val Category.label
    get() = when (this) {
        Category.Shelter -> R.string.shelter
        Category.Camping -> R.string.camping
        Category.Water -> R.string.water
        Category.Toilet -> R.string.toilet
        Category.Shower -> R.string.shower
        Category.Food -> R.string.food
        Category.Fruit -> R.string.fruit
        Category.Power -> R.string.power
        Category.Wifi -> R.string.wifi
        Category.Picnic -> R.string.picnic
        Category.Parking -> R.string.parking
    }

@Composable
fun Category.icon(): ImageVector = when (this) {
    Category.Shelter -> Icons.Rounded.Cabin
    Category.Camping -> ImageVector.vectorResource(R.drawable.ic_camping)
    Category.Water -> Icons.Rounded.WaterDrop
    Category.Toilet -> Icons.Rounded.Wc
    Category.Shower -> Icons.Rounded.Shower
    Category.Food -> Icons.Rounded.Restaurant
    Category.Fruit -> Icons.Rounded.Park
    Category.Power -> Icons.Rounded.Bolt
    Category.Wifi -> Icons.Rounded.Wifi
    Category.Picnic -> Icons.Rounded.Deck
    Category.Parking -> Icons.Rounded.LocalParking
}

val Mode.label
    get() = when (this) {
        Mode.Car -> R.string.car
        Mode.Motorcycle -> R.string.motorcycle
        Mode.Bike -> R.string.bike
        Mode.Walk -> R.string.walk
    }

val Mode.icon
    get() = when (this) {
        Mode.Car -> Icons.Rounded.DirectionsCar
        Mode.Motorcycle -> Icons.Rounded.TwoWheeler
        Mode.Bike -> Icons.AutoMirrored.Rounded.DirectionsBike
        Mode.Walk -> Icons.AutoMirrored.Rounded.DirectionsWalk
    }

val Style.label
    get() = when (this) {
        Style.Fast -> R.string.fast
        Style.Scenic -> R.string.scenic
        Style.Flat -> R.string.flat
        Style.Short -> R.string.short_route
    }

val Spot.icon
    get() = when (kind) {
        "town" -> Icons.Rounded.LocationCity
        "station" -> Icons.Rounded.Train
        "peak" -> Icons.Rounded.Terrain
        "street" -> Icons.Rounded.Route
        "address" -> Icons.Rounded.Home
        else -> Icons.Rounded.Place
    }

val Step.icon
    get() = when (type) {
        4, 5, 6 -> Icons.Rounded.Flag
        9, 18, 20, 23 -> Icons.Rounded.TurnSlightRight
        10 -> Icons.Rounded.TurnRight
        11 -> Icons.Rounded.TurnSharpRight
        12 -> Icons.Rounded.UTurnRight
        13 -> Icons.Rounded.UTurnLeft
        14 -> Icons.Rounded.TurnSharpLeft
        15 -> Icons.Rounded.TurnLeft
        16, 19, 21, 24 -> Icons.Rounded.TurnSlightLeft
        25, 37, 38 -> Icons.Rounded.Merge
        26, 27 -> Icons.Rounded.RoundaboutRight
        28, 29 -> Icons.Rounded.DirectionsBoat
        39 -> Icons.Rounded.Elevator
        40, 41 -> Icons.Rounded.Stairs
        else -> Icons.Rounded.Straight
    }

@Composable
fun Spot.name(): String {
    val category = place?.categories?.firstOrNull()
    return title ?: stringResource(category?.label ?: R.string.point_on_map)
}

@Composable
fun Place.description(): String = buildList {
    addAll(categories.map { stringResource(it.label) })
    if (Category.Water in categories) add(stringResource(waterLabel()))
    if (Category.Shelter in categories) add(stringResource(shelterLabel()))
    free?.let { add(stringResource(if (it) R.string.free else R.string.paid)) }
}.joinToString(" · ")

private fun Place.waterLabel() = when (water) {
    "drinkable" -> R.string.water_drinkable
    "treat" -> R.string.water_treat
    "undrinkable" -> R.string.water_undrinkable
    else -> R.string.water_unknown
}

private fun Place.shelterLabel() = when (shelter) {
    "hut" -> R.string.shelter_hut
    "staffed" -> R.string.shelter_staffed
    "lean-to" -> R.string.shelter_lean_to
    "roof" -> R.string.shelter_roof
    "natural" -> R.string.shelter_natural
    "hide" -> R.string.shelter_hide
    "stop" -> R.string.shelter_stop
    else -> R.string.shelter_unknown
}

fun formatDistance(meters: Double): String = when {
    meters < 1000 -> "${roundedMeters(meters)} m"
    meters < 100_000 -> "%.1f km".format(meters / 1000)
    else -> "%.0f km".format(meters / 1000)
}

@Composable
fun formatDuration(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
    if (minutes < 60) return stringResource(R.string.minutes, minutes)
    return stringResource(R.string.hours, minutes / 60, minutes % 60)
}

fun arrivalTime(seconds: Double): String = LocalTime.now().plusSeconds(seconds.toLong())
    .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
