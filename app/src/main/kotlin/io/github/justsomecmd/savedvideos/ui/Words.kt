package io.github.justsomecmd.savedvideos.ui

import android.icu.text.CompactDecimalFormat
import android.icu.text.NumberFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.library.Subtitle
import io.github.justsomecmd.savedvideos.library.Video
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The app is in Dutch, so its dates and numbers are too, whatever the phone's language is. */
val Dutch: Locale = Locale.forLanguageTag("nl-NL")

private val ShortDate = DateTimeFormatter.ofPattern("d MMM yyyy", Dutch)
private val LongDate = DateTimeFormatter.ofPattern("d MMMM yyyy", Dutch)

@Composable
fun videoCount(count: Int): String =
    pluralStringResource(
        R.plurals.video_count,
        count,
        NumberFormat.getIntegerInstance(Dutch).format(count),
    )

/** Its views and the day it was uploaded: "1,2 mln. weergaven · 3 mrt. 2021". */
@Composable
fun aboutVideo(video: Video): String =
    listOfNotNull(video.views?.let { views(it) }, video.date?.format(ShortDate))
        .joinToString(" · ")

/** The same with the date in full, and said to be the day of the upload. */
@Composable
fun aboutVideoFully(video: Video): String =
    listOfNotNull(
            video.views?.let { views(it) },
            video.date?.let { stringResource(R.string.uploaded, it.format(LongDate)) },
        )
        .joinToString(" · ")

@Composable
private fun views(count: Long): String =
    pluralStringResource(
        R.plurals.views,
        count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        CompactDecimalFormat.getInstance(Dutch, CompactDecimalFormat.CompactStyle.SHORT)
            .format(count),
    )

/** What the language of the subtitles is called in Dutch, as they come with their English name. */
fun nameOf(subtitle: Subtitle): String {
    val name = Locale.forLanguageTag(subtitle.language).getDisplayName(Dutch)
    return if (name.isEmpty() || name == subtitle.language) subtitle.name
    else name.replaceFirstChar { it.titlecase(Dutch) }
}

/** Such as 4:05 or 1:02:03. */
fun clock(seconds: Long): String = DateUtils.formatElapsedTime(seconds).removePrefix("0")
