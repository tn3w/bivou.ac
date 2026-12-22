package ac.bivou

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun NavigationPanel(
    navigation: Navigation,
    onRecenter: () -> Unit,
    onVoice: () -> Unit,
    onEnd: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize()) {
        Banner(navigation)
        Column(
            Modifier.align(Alignment.BottomCenter),
            horizontalAlignment = Alignment.End,
        ) {
            FloatingActionButton(
                onRecenter,
                Modifier.padding(16.dp),
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                Icon(Icons.Rounded.Navigation, stringResource(R.string.follow))
            }
            Remaining(navigation, onVoice, onEnd)
        }
    }
}

@Composable
private fun Banner(navigation: Navigation) {
    val step = navigation.route.steps[navigation.progress.step]
    Surface(
        Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primary,
        shadowElevation = 8.dp,
    ) {
        when {
            navigation.arrived -> Notice(Icons.Rounded.Flag, step.instruction)

            navigation.rerouting ->
                Notice(Icons.Rounded.Sync, stringResource(R.string.rerouting))

            else -> Notice(
                step.icon,
                step.instruction,
                formatDistance(navigation.progress.metersToStep),
            )
        }
    }
}

@Composable
private fun Notice(icon: ImageVector, text: String, distance: String? = null) {
    Row(
        Modifier.padding(20.dp),
        Arrangement.spacedBy(20.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(56.dp))
        Column {
            distance?.let {
                Text(
                    it,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.headlineLarge,
                )
            }
            Text(text, maxLines = 3, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Remaining(navigation: Navigation, onVoice: () -> Unit, onEnd: () -> Unit) {
    val progress = navigation.progress
    val muted = navigation.muted
    val arrival = stringResource(R.string.arrival, arrivalTime(progress.secondsLeft))
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        shadowElevation = 12.dp,
    ) {
        Row(
            Modifier.navigationBarsPadding().padding(16.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    formatDuration(progress.secondsLeft),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    "${formatDistance(progress.metersLeft)} · $arrival",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onVoice) {
                Icon(
                    if (muted) {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    stringResource(if (muted) R.string.unmute else R.string.mute),
                )
            }
            Button(
                onEnd,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.end))
            }
        }
    }
}
