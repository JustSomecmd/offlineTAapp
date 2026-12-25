package io.github.justsomecmd.savedvideos.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.tv.TvConnection
import io.github.justsomecmd.savedvideos.tv.Tvs
import kotlinx.coroutines.delay

/** The TVs to pick from. It closes by itself once one is connected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSheet(tvs: Tvs, onDone: () -> Unit) {
    val context = LocalContext.current
    val all by tvs.all.collectAsStateWithLifecycle()
    val connection by tvs.connection.collectAsStateWithLifecycle()
    var wifi by remember { mutableStateOf(tvs.onHomeNetwork()) }

    LifecycleStartEffect(tvs) {
        tvs.startLooking()
        onStopOrDispose { tvs.stopLooking() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            wifi = tvs.onHomeNetwork()
            delay(1_000)
        }
    }
    LaunchedEffect(connection) { if (connection is TvConnection.Connected) onDone() }

    ModalBottomSheet(
        onDismissRequest = {
            // Changed their mind while it was connecting
            if (connection is TvConnection.Connecting) tvs.disconnect()
            onDone()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier =
                Modifier.verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        ) {
            Text(
                text = stringResource(R.string.play_on_tv),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            when (val now = connection) {
                is TvConnection.Connecting -> {
                    Busy(stringResource(R.string.connecting_to, now.tv.name))
                    return@Column
                }
                is TvConnection.Failed ->
                    Text(
                        text = stringResource(R.string.cant_connect, now.tv.name),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                else -> Unit
            }
            if (!wifi && all.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_wifi),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                BigButton(stringResource(R.string.wifi_settings)) {
                    try {
                        context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    } catch (_: ActivityNotFoundException) {
                        // A phone without the page: Wi-Fi is in its quick settings too
                    }
                }
                return@Column
            }
            all.forEach { tv ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier =
                        Modifier.fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { tvs.connect(tv) }
                            .heightIn(min = 64.dp)
                            .padding(horizontal = 8.dp),
                ) {
                    Glyph(R.drawable.ic_tv, null, Modifier.size(30.dp))
                    Text(text = tv.name, style = MaterialTheme.typography.titleLarge)
                }
            }
            if (all.isEmpty()) Busy(stringResource(R.string.looking_for_tvs))
            Quiet(stringResource(R.string.tv_hint), Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun Busy(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.heightIn(min = 64.dp).padding(horizontal = 8.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}
