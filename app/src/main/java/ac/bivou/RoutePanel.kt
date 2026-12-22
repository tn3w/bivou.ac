package ac.bivou

import android.Manifest.permission.POST_NOTIFICATIONS
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val ACCEPTED_GAP = 50

@Composable
fun RoutePanel(state: MapState, model: MapViewModel) {
    Box(Modifier.fillMaxSize()) {
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.statusBarsPadding()) {
                Ends(state, model)
                Modes(state, model::travelBy)
            }
        }
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            shadowElevation = 12.dp,
        ) {
            Column(
                Modifier.navigationBarsPadding().padding(16.dp),
                Arrangement.spacedBy(8.dp),
            ) {
                Styles(state, model::prefer)
                Outcome(state, model)
            }
        }
    }
}

@Composable
private fun Ends(state: MapState, model: MapViewModel) {
    val myLocation = stringResource(R.string.my_location)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(model::close) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
        }
        Surface(
            Modifier.weight(1f).padding(vertical = 8.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column {
                EndRow(state.start?.name() ?: myLocation) { model.openSearch(End.Start) }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                EndRow(state.goal?.name().orEmpty()) { model.openSearch(End.Goal) }
            }
        }
        IconButton(model::swap) {
            Icon(Icons.Rounded.SwapVert, stringResource(R.string.swap))
        }
    }
}

@Composable
private fun EndRow(name: String, onClick: () -> Unit) {
    Text(
        name,
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Modes(state: MapState, onSelect: (Mode) -> Unit) {
    PrimaryTabRow(
        selectedTabIndex = state.mode.ordinal,
        containerColor = Color.Transparent,
        divider = {},
    ) {
        Mode.entries.forEach { mode ->
            val route = state.routes[mode]
            Tab(
                selected = mode == state.mode,
                onClick = { onSelect(mode) },
                text = {
                    Text(
                        route?.let { formatDuration(it.seconds) } ?: "–",
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                icon = { Icon(mode.icon, stringResource(mode.label)) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Styles(state: MapState, onSelect: (Style) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.mode.styles.forEach { style ->
            FilterChip(
                selected = style == state.style,
                onClick = { onSelect(style) },
                label = { Text(stringResource(style.label), maxLines = 1) },
            )
        }
    }
}

@Composable
private fun Outcome(state: MapState, model: MapViewModel) {
    val goal = state.goal ?: return
    goal.place?.let { PlaceDetails(it) }
    state.problem?.let {
        Text(stringResource(it), color = MaterialTheme.colorScheme.error)
        OutlinedButton(model::retry) { Text(stringResource(R.string.retry)) }
    }
    if (state.isPlanning) LinearProgressIndicator(Modifier.fillMaxWidth())

    val route = state.route ?: return
    Summary(route)
    Warnings(route, route.metersShortOf(goal.position))
    Actions(route, state.start == null, model::navigate)
}

@Composable
private fun PlaceDetails(place: Place) {
    Text(place.description(), style = MaterialTheme.typography.bodyMedium)
    place.sources?.let {
        Text(
            stringResource(R.string.sources, it),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Summary(route: Route) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        Text(
            formatDuration(route.seconds),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            stringResource(R.string.arrival, arrivalTime(route.seconds)),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    val ascent = stringResource(R.string.ascent, route.ascent)
    Text(
        "${formatDistance(route.meters)} · $ascent",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    route.savedAscent?.let {
        val text = if (it > 0) {
            stringResource(R.string.less_climbing, it)
        } else {
            stringResource(R.string.least_climbing)
        }
        Text(text, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun Warnings(route: Route, gap: Int) {
    val warnings = buildList {
        if (gap > ACCEPTED_GAP) add(stringResource(R.string.gap_warning, gap))
        if (route.hasFerry) add(stringResource(R.string.ferry_warning))
    }
    warnings.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun Actions(route: Route, fromHere: Boolean, onStart: () -> Unit) {
    val context = LocalContext.current
    var listed by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        refused = !context.isPreciseLocationAllowed()
        if (!refused) onStart()
    }

    if (listed) Directions(route)
    if (!fromHere) Text(stringResource(R.string.start_elsewhere))
    if (refused) {
        Text(
            stringResource(R.string.precise_needed),
            color = MaterialTheme.colorScheme.error,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            { permission.launch(locationPermissions + POST_NOTIFICATIONS) },
            Modifier.weight(1f),
            enabled = fromHere,
        ) {
            Icon(Icons.Rounded.Navigation, null)
            Text(stringResource(R.string.start), Modifier.padding(start = 8.dp))
        }
        OutlinedButton({ listed = !listed }) { Text(stringResource(R.string.steps)) }
    }
}

@Composable
private fun Directions(route: Route) {
    LazyColumn(Modifier.heightIn(max = 260.dp)) {
        items(route.steps) { step ->
            Row(
                Modifier.padding(vertical = 8.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                Icon(step.icon, null, tint = MaterialTheme.colorScheme.primary)
                Text(step.instruction, Modifier.weight(1f))
                if (step.meters > 0) Text(formatDistance(step.meters))
            }
        }
    }
}
