package io.github.justsomecmd.savedvideos.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.library.Library
import io.github.justsomecmd.savedvideos.library.Video
import io.github.justsomecmd.savedvideos.library.Watched

@Composable
fun Glyph(@DrawableRes icon: Int, description: String?, modifier: Modifier = Modifier) {
    Icon(painterResource(icon), contentDescription = description, modifier = modifier)
}

@Composable
fun Picture(library: Library, path: String?, modifier: Modifier = Modifier) {
    AsyncImage(
        model = library.uri(path),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

/** A video's picture with how long it is, and how far it was watched. */
@Composable
fun VideoPicture(
    library: Library,
    video: Video,
    watched: Watched?,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium)) {
        Picture(library, video.picture, Modifier.matchParentSize())
        if (video.seconds > 0) {
            Text(
                text = clock(video.seconds),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier =
                    Modifier.align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (watched?.seen == true) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier =
                    Modifier.align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(start = 5.dp, end = 7.dp, top = 2.dp, bottom = 2.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.watched),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                )
            }
        }
        if (watched?.underway == true) {
            Box(
                Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(Color.Black.copy(alpha = 0.5f))
            ) {
                Box(
                    Modifier.fillMaxWidth(watched.fraction)
                        .fillMaxHeight()
                        .background(ProgressRed)
                )
            }
        }
    }
}

/** Opens the dialog to put a video in playlists. */
val LocalSave = staticCompositionLocalOf<(Video) -> Unit> { {} }

/** Opens the one with everything there is to do with a video. */
val LocalHold = staticCompositionLocalOf<(Video) -> Unit> { {} }

/** A tap opens the video, and holding it offers what else there is to do with it. */
@Composable
fun Modifier.opens(video: Video, onClick: () -> Unit): Modifier {
    val hold = LocalHold.current
    val haptic = LocalHapticFeedback.current
    return combinedClickable(
        onClick = onClick,
        onLongClickLabel = stringResource(R.string.options),
        onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            hold(video)
        },
    )
}

val ProgressRed = Color(0xFFE5402B)

/** A video in a list: its picture, and its title under it. */
@Composable
fun VideoCard(
    library: Library,
    video: Video,
    watched: Watched?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showChannel: Boolean = false,
) {
    Column(modifier = modifier.clip(MaterialTheme.shapes.medium).opens(video, onClick)) {
        VideoPicture(library, video, watched)
        Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Quiet(if (showChannel) video.channelName else aboutVideo(video), maxLines = 1)
        }
    }
}

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    if (text.isEmpty()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back))
            }
        },
        actions = { actions() },
    )
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(contentAlignment = Alignment.Center, modifier = modifier) { CircularProgressIndicator() }
}

@Composable
fun RoundPicture(library: Library, path: String?, name: String, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier.size(76.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
    ) {
        if (path != null) {
            Picture(library, path, Modifier.matchParentSize())
        } else {
            // A channel whose picture wasn't saved
            Text(
                text = name.take(1).uppercase(),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}
