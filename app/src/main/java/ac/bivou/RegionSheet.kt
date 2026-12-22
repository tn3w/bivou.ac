package ac.bivou

import android.text.format.Formatter
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegionSheet(state: MapState, model: MapViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { model.loadRegions() }
    val regions = (state.available + state.installed)
        .distinctBy { it.id }
        .sortedBy { it.name }

    ModalBottomSheet(onDismiss) {
        Text(
            stringResource(R.string.regions),
            Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        if (state.installed.isEmpty()) {
            Text(stringResource(R.string.first_region), Modifier.padding(16.dp))
        }
        if (regions.isEmpty()) {
            state.message?.let {
                Text(stringResource(it), Modifier.padding(horizontal = 16.dp))
            }
            Button(model::loadRegions, Modifier.padding(16.dp)) {
                Text(stringResource(R.string.retry))
            }
        }
        LazyColumn(Modifier.navigationBarsPadding()) {
            items(regions, { it.id }) { RegionRow(it, state, model) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RegionRow(region: Region, state: MapState, model: MapViewModel) {
    val installed = state.installed.find { it.id == region.id }
    val progress = state.downloads[region.id]
    val size = Formatter.formatShortFileSize(LocalContext.current, region.bytes)

    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(region.name) },
        supportingContent = {
            when {
                progress == null ->
                    Text(stringResource(R.string.region_size, size, region.updated))

                progress < 1 ->
                    LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())

                else -> LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        trailingContent = {
            when {
                progress != null -> Unit

                installed?.sha256 == region.sha256 -> IconButton(
                    { model.delete(region) },
                ) {
                    Icon(Icons.Rounded.Delete, stringResource(R.string.delete))
                }

                else -> Button({ model.download(region) }) {
                    Text(stringResource(R.string.download))
                }
            }
        },
    )
}
