package io.github.justsomecmd.savedvideos.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import io.github.justsomecmd.savedvideos.Playback
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.library.Library
import io.github.justsomecmd.savedvideos.library.PlaylistKey
import io.github.justsomecmd.savedvideos.library.Video
import io.github.justsomecmd.savedvideos.library.WatchHistory
import io.github.justsomecmd.savedvideos.tv.PlayStatus
import io.github.justsomecmd.savedvideos.tv.Tvs
import kotlinx.coroutines.delay

/** The video that plays, on the phone or on the TV, and what comes after it. */
@Composable
fun WatchPage(
    playback: Playback,
    tvs: Tvs,
    library: Library,
    history: WatchHistory,
    onPlay: (List<Video>, PlaylistKey?) -> Unit,
    onBack: () -> Unit,
) {
    val video = playback.video ?: return
    val status by playback.status.collectAsStateWithLifecycle()
    val onTv = playback.tv != null
    val activity = LocalActivity.current
    val screen = LocalConfiguration.current
    // A phone on its side has no room for more than the video
    val sideways =
        screen.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            screen.smallestScreenWidthDp < 600
    var asked by remember { mutableStateOf(false) }
    val full = !onTv && (asked || sideways)

    fun fullscreen(on: Boolean) {
        asked = on
        activity?.requestedOrientation =
            when {
                !on -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
                playback.upright -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
    }
    LaunchedEffect(onTv) { if (onTv && (asked || sideways)) fullscreen(false) }
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    SystemBars(activity, hidden = full)
    BackHandler(enabled = full) { fullscreen(false) }

    val stage: @Composable (Modifier) -> Unit = { modifier ->
        Stage(
            playback = playback,
            library = library,
            video = video,
            status = status,
            full = full,
            onFullscreen = { fullscreen(!full) },
            onBack = { if (full) fullscreen(false) else onBack() },
            onNext = { onPlay(playback.next, playback.playlist) },
            modifier = modifier,
        )
    }
    if (full) {
        stage(Modifier.fillMaxSize())
        return
    }
    Column {
        // Black behind the clock too, as the video starts right under it
        Box(Modifier.background(Color.Black).statusBarsPadding()) {
            stage(
                Modifier.fillMaxWidth()
                    .heightIn(max = (screen.screenHeightDp * 0.6f).dp)
                    .aspectRatio(16f / 9f)
            )
        }
        About(playback, tvs, library, history, video, onPlay)
    }
}

@Composable
private fun SystemBars(activity: Activity?, hidden: Boolean) {
    val window = activity?.window ?: return
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    DisposableEffect(window, hidden) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        // White on the black behind the clock
        bars.isAppearanceLightStatusBars = false
        if (hidden) {
            bars.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            bars.isAppearanceLightStatusBars = !dark
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** Where the video shows, with its controls over it. */
@Composable
private fun Stage(
    playback: Playback,
    library: Library,
    video: Video,
    status: PlayStatus,
    full: Boolean,
    onFullscreen: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier,
) {
    val tv = playback.tv
    var touched by remember { mutableStateOf(0L) }
    var shown by remember { mutableStateOf(true) }
    var moving by remember { mutableStateOf(false) }
    // Out of the way after a few seconds, while there's something to see
    LaunchedEffect(shown, touched, status.playing, moving) {
        if (shown && status.playing && !moving) {
            delay(4_000)
            shown = false
        }
    }
    val controls = shown || tv != null || !status.playing

    Box(
        modifier =
            modifier
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { shown = !shown },
                )
    ) {
        if (tv == null) {
            AndroidView(
                factory = { context ->
                    (LayoutInflater.from(context).inflate(R.layout.player, null) as PlayerView)
                        .apply {
                            player = playback.player
                            subtitleView?.setFractionalTextSize(
                                SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.3f
                            )
                        }
                },
                update = { it.keepScreenOn = status.playing },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Picture(library, video.picture, Modifier.fillMaxSize())
        }
        CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides Color.White
        ) {
            AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut()) {
                Controls(
                    playback = playback,
                    video = video,
                    status = status,
                    full = full,
                    onFullscreen = onFullscreen,
                    onBack = onBack,
                    onNext = onNext,
                    onTouch = { touched++ },
                    onMoving = { moving = it },
                )
            }
        }
        if (status.waiting && !controls) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun Centred(content: @Composable BoxScope.() -> Unit) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize(), content = content)
}

@Composable
private fun Controls(
    playback: Playback,
    video: Video,
    status: PlayStatus,
    full: Boolean,
    onFullscreen: () -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onTouch: () -> Unit,
    onMoving: (Boolean) -> Unit,
) {
    val tv = playback.tv
    val big = if (full) 84.dp else 72.dp
    var choosing by remember { mutableStateOf(false) }
    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = if (tv != null) 0.7f else 0.5f))
                .then(if (full) Modifier.displayCutoutPadding() else Modifier)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(4.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(52.dp)) {
                Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back), Modifier.size(28.dp))
            }
            Text(
                text =
                    if (tv != null) stringResource(R.string.playing_on, tv.name)
                    else if (full) video.title else "",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp, end = 12.dp),
            )
        }
        Centred {
            when {
                status.failed ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    ) {
                        Text(
                            text =
                                if (tv != null) stringResource(R.string.cant_play_tv, tv.name)
                                else stringResource(R.string.cant_play),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = playback::playOrPause) {
                            Text(stringResource(R.string.try_again), color = Color.White)
                        }
                    }
                status.ended ->
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        FilledTonalButton(onClick = playback::playOrPause) {
                            Text(stringResource(R.string.watch_again))
                        }
                        if (playback.next.isNotEmpty()) {
                            Button(onClick = onNext) { Text(stringResource(R.string.next_video)) }
                        }
                    }
                else ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (full) 44.dp else 26.dp),
                    ) {
                        Skip(R.drawable.ic_back_10, R.string.back_10) {
                            onTouch()
                            playback.skip(-Playback.SKIP_MS)
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier.size(big)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .clickable {
                                        onTouch()
                                        playback.playOrPause()
                                    },
                        ) {
                            when {
                                status.waiting -> CircularProgressIndicator(color = Color.White)
                                status.playing ->
                                    Glyph(
                                        R.drawable.ic_pause_filled,
                                        stringResource(R.string.pause),
                                        Modifier.size(big / 2),
                                    )
                                else ->
                                    Glyph(
                                        R.drawable.ic_play_filled,
                                        stringResource(R.string.play),
                                        Modifier.size(big / 2),
                                    )
                            }
                        }
                        Skip(R.drawable.ic_forward_10, R.string.forward_10) {
                            onTouch()
                            playback.skip(Playback.SKIP_MS)
                        }
                    }
            }
        }
        Timeline(
            status = status,
            onSeek = playback::seek,
            onMoving = onMoving,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (video.subtitles.isNotEmpty()) {
                IconButton(
                    onClick = {
                        onTouch()
                        choosing = true
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.ui.res.painterResource(R.drawable.ic_closed_caption),
                        contentDescription = stringResource(R.string.subtitles),
                        tint =
                            if (playback.subtitle != null) Color.White
                            else Color.White.copy(alpha = 0.6f),
                    )
                }
            }
            if (tv == null) {
                IconButton(onClick = onFullscreen, modifier = Modifier.size(48.dp)) {
                    if (full) {
                        Glyph(
                            R.drawable.ic_fullscreen_exit,
                            stringResource(R.string.fullscreen_exit),
                        )
                    } else Glyph(R.drawable.ic_fullscreen, stringResource(R.string.fullscreen))
                }
            }
        }
    }
    if (choosing) SubtitlesDialog(playback, video, onDone = { choosing = false })
}

@Composable
private fun Skip(icon: Int, label: Int, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        IconButton(onClick = onClick, modifier = Modifier.size(60.dp)) {
            Glyph(icon, stringResource(label), Modifier.size(40.dp))
        }
        Text(
            text = "10",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** The bar to go anywhere in the video, with the time on both sides of it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Timeline(
    status: PlayStatus,
    onSeek: (Long) -> Unit,
    onMoving: (Boolean) -> Unit,
    modifier: Modifier,
    buttons: @Composable () -> Unit,
) {
    var held by remember { mutableStateOf(false) }
    var at by remember { mutableFloatStateOf(0f) }
    val length = status.durationMs.coerceAtLeast(1L).toFloat()
    val shownMs = if (held) at.toLong() else status.positionMs
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, bottom = 2.dp),
    ) {
        Text(clock(shownMs / 1000), style = MaterialTheme.typography.labelMedium)
        Slider(
            value = shownMs.toFloat().coerceIn(0f, length),
            valueRange = 0f..length,
            onValueChange = {
                if (!held) onMoving(true)
                held = true
                at = it
            },
            onValueChangeFinished = {
                onSeek(at.toLong())
                held = false
                onMoving(false)
            },
            thumb = { Box(Modifier.size(20.dp).background(Color.White, CircleShape)) },
            track = { slider ->
                SliderDefaults.Track(
                    sliderState = slider,
                    colors =
                        SliderDefaults.colors(
                            activeTrackColor = ProgressRed,
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                        ),
                    drawStopIndicator = null,
                    thumbTrackGapSize = 0.dp,
                    modifier = Modifier.height(5.dp),
                )
            },
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
        Text(clock(status.durationMs / 1000), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.width(4.dp))
        buttons()
    }
}

@Composable
private fun SubtitlesDialog(playback: Playback, video: Video, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.subtitles)) },
        text = {
            LazyColumn {
                items(listOf(null) + video.subtitles) { subtitle ->
                    val pick = {
                        playback.choose(subtitle)
                        onDone()
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier.fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .clickable(onClick = pick),
                    ) {
                        RadioButton(selected = subtitle == playback.subtitle, onClick = pick)
                        Text(
                            text = subtitle?.let(::nameOf) ?: stringResource(R.string.subtitles_off),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDone) { Text(stringResource(R.string.close)) }
        },
    )
}

/** Under the video: what it is, the TV button, and what comes next. */
@Composable
private fun About(
    playback: Playback,
    tvs: Tvs,
    library: Library,
    history: WatchHistory,
    video: Video,
    onPlay: (List<Video>, PlaylistKey?) -> Unit,
) {
    val description by
        produceState<String?>(null, video.id) {
            value = null
            value = library.description(video)
        }
    var whole by remember(video.id) { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val watched = watchedById(history)
    val save = LocalSave.current
    val list = rememberLazyListState()
    LaunchedEffect(video.id) { list.scrollToItem(0) }

    LazyColumn(
        state = list,
        contentPadding =
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 16.dp,
                bottom =
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
            ),
    ) {
        item(key = "about") {
            Column {
                Text(text = video.title, style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = video.channelName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Quiet(aboutVideoFully(video))
                Spacer(Modifier.height(16.dp))
                if (playback.tv == null) {
                    Button(
                        onClick = { picking = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    ) {
                        Glyph(R.drawable.ic_tv, null, Modifier.padding(end = 12.dp))
                        Text(stringResource(R.string.play_on_tv))
                    }
                } else {
                    FilledTonalButton(
                        onClick = tvs::disconnect,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                    ) {
                        Glyph(R.drawable.ic_tv, null, Modifier.padding(end = 12.dp))
                        Text(stringResource(R.string.stop_on_tv))
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { save(video) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Glyph(R.drawable.ic_list_plus, null, Modifier.padding(end = 12.dp))
                    Text(stringResource(R.string.save_to_playlist))
                }
                Spacer(Modifier.height(10.dp))
                val seen = watched[video.id]?.seen == true
                OutlinedButton(
                    onClick = { playback.mark(video, !seen) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Glyph(
                        if (seen) R.drawable.ic_eye_off else R.drawable.ic_eye,
                        null,
                        Modifier.padding(end = 12.dp),
                    )
                    Text(stringResource(if (seen) R.string.mark_unwatched else R.string.mark_watched))
                }
                description?.let { text ->
                    Column(
                        modifier =
                            Modifier.fillMaxWidth()
                                .padding(top = 16.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { whole = !whole }
                                .padding(14.dp)
                    ) {
                        Text(
                            // Without its empty lines while there's only room for a few
                            text = if (whole) text else text.replace(Regex("\\s*\n\\s*"), "\n"),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (whole) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (whole || text.length > 140 || text.count { it == '\n' } > 2) {
                            Text(
                                text = stringResource(if (whole) R.string.less else R.string.more),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        if (playback.next.isNotEmpty()) {
            item(key = "next") {
                Text(
                    text = stringResource(R.string.up_next),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 24.dp, bottom = 10.dp),
                )
            }
            itemsIndexed(playback.next.take(30)) { index, next ->
                VideoRow(library, next, watched[next.id]) {
                    onPlay(playback.next.drop(index), playback.playlist)
                }
            }
        }
    }
    if (picking) TvSheet(tvs, onDone = { picking = false })
}
