package ac.bivou

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapLibreMap

@Composable
fun MapScreen(model: MapViewModel = viewModel()) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val state by model.state.collectAsStateWithLifecycle()
    val navigation by model.navigator.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var located by remember { mutableStateOf(context.isLocationAllowed()) }
    var managing by rememberSaveable { mutableStateOf(state.installed.isEmpty()) }
    val permission = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        located = context.isLocationAllowed()
        model.retry()
    }
    val folders = remember(state.installed) {
        state.installed.associate { it.id to model.regions.folder(it).absolutePath }
    }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(resources.getString(message))
        model.messageShown()
    }
    LaunchedEffect(map, state.installed) {
        val region = state.installed.firstOrNull() ?: return@LaunchedEffect
        val camera = map?.cameraPosition?.target ?: return@LaunchedEffect
        if (state.installed.any { it.contains(camera) }) return@LaunchedEffect
        val start = context.lastPosition()
            ?.takeIf { position -> state.installed.any { it.contains(position) } }
        val target = start ?: region.center
        map?.moveCamera(CameraUpdateFactory.newLatLngZoom(target, 13.0))
    }
    LaunchedEffect(state.goal, state.start) {
        val needsLocation = state.goal != null && state.start == null
        if (needsLocation && !located) permission.launch(locationPermissions)
    }

    fun locate() {
        if (located) map?.followLocation() else permission.launch(locationPermissions)
    }

    BackHandler(state.goal != null && navigation == null, model::close)
    BackHandler(state.picking != null, model::stopPicking)

    Box(Modifier.fillMaxSize()) {
        MapCanvas(
            state = state,
            navigation = navigation,
            folders = folders,
            located = located,
            onMap = { map = it },
            onChoose = { if (navigation == null) model.choose(it) },
            onTap = { if (state.picking != null) model.choose(Spot(it)) },
            modifier = Modifier.fillMaxSize(),
        )

        val current = navigation
        when {
            current != null -> NavigationPanel(
                navigation = current,
                onRecenter = { map?.followRoute() },
                onVoice = model.navigator::toggleVoice,
                onEnd = {
                    model.navigator.stop()
                    if (current.arrived) model.close() else model.retry()
                },
            )

            state.picking != null -> PickBanner(model::stopPicking)

            state.goal != null -> RoutePanel(state, model)

            else -> Home(
                state = state,
                onSearch = { model.openSearch(End.Goal) },
                onClear = { model.showOnMap(null) },
                onRegions = { managing = true },
                onLocate = ::locate,
            )
        }
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }

    state.searching?.let { end ->
        SearchScreen(
            end = end,
            state = state,
            model = model,
            near = map?.location() ?: map?.cameraPosition?.target,
        )
    }
    if (managing) RegionSheet(state, model) { managing = false }
}

@Composable
private fun Home(
    state: MapState,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onRegions: () -> Unit,
    onLocate: () -> Unit,
) {
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            SearchBar(onSearch, onRegions)
            state.category?.let { CategoryChip(it, onClear) }
        }
        FloatingActionButton(
            onLocate,
            Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            Icon(Icons.Rounded.MyLocation, stringResource(R.string.my_location))
        }
    }
}

@Composable
private fun SearchBar(onSearch: () -> Unit, onRegions: () -> Unit) {
    Surface(
        onSearch,
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.where_to),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onRegions) {
                Icon(Icons.Rounded.Layers, stringResource(R.string.regions))
            }
        }
    }
}

@Composable
private fun CategoryChip(category: Category, onClear: () -> Unit) {
    val size = Modifier.padding(2.dp)
    InputChip(
        selected = true,
        onClick = onClear,
        label = { Text(stringResource(category.label)) },
        leadingIcon = { Icon(category.icon(), null, size) },
        trailingIcon = {
            Icon(Icons.Rounded.Close, stringResource(R.string.close), size)
        },
        elevation = InputChipDefaults.inputChipElevation(elevation = 4.dp),
    )
}

@Composable
private fun PickBanner(onCancel: () -> Unit) {
    Surface(
        Modifier.statusBarsPadding().padding(16.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.tap_map), Modifier.weight(1f))
            IconButton(onCancel) {
                Icon(Icons.Rounded.Close, stringResource(R.string.close))
            }
        }
    }
}
