package ac.bivou

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.maplibre.android.geometry.LatLng

@Composable
fun SearchScreen(end: End, state: MapState, model: MapViewModel, near: LatLng?) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val hint = if (end == End.Start) R.string.where_from else R.string.where_to
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text) { model.search(text, near) }
    BackHandler(onBack = model::closeSearch)

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().imePadding()) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus),
                placeholder = { Text(stringResource(hint)) },
                leadingIcon = {
                    IconButton(model::closeSearch) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            stringResource(R.string.back),
                        )
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions {
                    state.results.firstOrNull()?.let { model.choose(it, end) }
                },
            )
            if (text.isBlank()) Suggestions(end, model) else Results(end, state, model)
        }
    }
}

@Composable
private fun Suggestions(end: End, model: MapViewModel) {
    if (end == End.Start) {
        Suggestion(Icons.Rounded.MyLocation, stringResource(R.string.my_location)) {
            model.choose(null, end)
        }
    }
    Suggestion(
        Icons.Rounded.Map,
        stringResource(R.string.choose_on_map),
        onClick = model::pickOnMap,
    )
    if (end == End.Goal) Categories(model)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Categories(model: MapViewModel) {
    Column(Modifier.padding(16.dp)) {
        Text(
            stringResource(R.string.show_on_map),
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Category.entries.forEach { category ->
                AssistChip(
                    onClick = { model.showOnMap(category) },
                    label = { Text(stringResource(category.label)) },
                    leadingIcon = { Icon(category.icon(), null) },
                )
            }
        }
    }
}

@Composable
private fun Results(end: End, state: MapState, model: MapViewModel) {
    if (state.results.isEmpty()) {
        Text(stringResource(R.string.no_results), Modifier.padding(16.dp))
        return
    }
    LazyColumn {
        items(state.results) { spot ->
            val title = spot.title ?: "%.5f, %.5f".format(
                spot.position.latitude,
                spot.position.longitude,
            )
            Suggestion(spot.icon, title, spot.detail) { model.choose(spot, end) }
        }
    }
}

@Composable
private fun Suggestion(
    icon: ImageVector,
    title: String,
    detail: String = "",
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        modifier = Modifier.clickable(onClick = onClick),
        supportingContent = if (detail.isEmpty()) null else ({ Text(detail) }),
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
    )
}
