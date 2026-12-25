package io.github.justsomecmd.savedvideos.library

import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.encodeToStream

// Reads the folder that Tubedroid's channel export writes. The README in every export describes it;
// here is only what the app shows, so anything else in the files is passed over.

@Serializable
data class ExportIndex(
    val format: String = "",
    val channels: List<ExportedChannel> = emptyList(),
) {
    @Serializable
    data class ExportedChannel(
        @SerialName("channel_id") val id: String,
        @SerialName("channel_name") val name: String = "",
        val path: String,
        /** When it was exported, or null while that never finished. */
        val exported: String? = null,
        val videos: Int = 0,
    )
}

@Serializable
private data class ChannelFile(val export: Pictures = Pictures()) {
    @Serializable
    data class Pictures(
        val banner: String? = null,
        val thumb: String? = null,
        val tvart: String? = null,
    )
}

@Serializable
private data class VideoFile(
    @SerialName("youtube_id") val id: String,
    val title: String = "",
    val published: String? = null,
    @SerialName("vid_type") val type: String? = null,
    val stats: Stats = Stats(),
    val player: Player = Player(),
    val export: Files = Files(),
) {
    @Serializable data class Stats(@SerialName("view_count") val views: Long? = null)

    @Serializable data class Player(val duration: Double = 0.0)

    @Serializable
    data class Files(
        val media: String? = null,
        val thumbnail: String? = null,
        val subtitles: List<SubtitleFile> = emptyList(),
    )

    @Serializable
    data class SubtitleFile(
        val lang: String = "",
        val name: String? = null,
        val source: String? = null,
        val file: String? = null,
    )
}

@Serializable private data class DescriptionFile(val description: String? = null)

@Serializable
private data class PlaylistFile(
    @SerialName("playlist_id") val id: String,
    @SerialName("playlist_name") val name: String = "",
    @SerialName("playlist_entries") val entries: List<Entry> = emptyList(),
) {
    @Serializable data class Entry(@SerialName("youtube_id") val videoId: String)
}

/** A channel in the folder. Pictures are paths from the export's own folder. */
data class Channel(
    val id: String,
    val name: String,
    val path: String,
    val exported: String?,
    val videoCount: Int,
    val picture: String?,
    val banner: String?,
)

enum class VideoKind {
    VIDEO,
    SHORT,
    STREAM,
}

/** A video that's in the folder. [file], [picture] and subtitles are paths from the export's own. */
@Serializable
data class Video(
    val id: String,
    val channelId: String,
    val channelName: String,
    val title: String,
    /** The day it was uploaded, as days since 1970. */
    val day: Long?,
    val views: Long?,
    val seconds: Long,
    val kind: VideoKind,
    val file: String,
    val picture: String?,
    val subtitles: List<Subtitle>,
) {
    val date: LocalDate?
        get() = day?.let(LocalDate::ofEpochDay)
}

@Serializable data class Subtitle(val language: String, val name: String, val file: String)

data class Playlist(val id: String, val name: String, val videos: List<Video>)

/** Which playlist: one of the channel [channelId]'s, or without that one made in the app. */
@Serializable data class PlaylistKey(val id: String, val channelId: String? = null)

@OptIn(ExperimentalSerializationApi::class)
object ExportReader {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    const val FORMAT = "tubearchivist-channel-export"

    /** Throws an IOException or an IllegalArgumentException when it isn't an export's index. */
    fun index(input: InputStream): ExportIndex {
        val index = input.use { json.decodeFromStream(ExportIndex.serializer(), it) }
        require(index.format == FORMAT) { "Not a channel export: ${index.format}" }
        return index
    }

    fun channel(exported: ExportIndex.ExportedChannel, details: InputStream?): Channel {
        val pictures =
            details?.use { json.decodeFromStream(ChannelFile.serializer(), it) }?.export
                ?: ChannelFile.Pictures()
        fun path(file: String?) = file?.let { "${exported.path}/$it" }
        return Channel(
            id = exported.id,
            name = exported.name,
            path = exported.path,
            exported = exported.exported,
            videoCount = exported.videos,
            picture = path(pictures.thumb),
            banner = path(pictures.banner ?: pictures.tvart),
        )
    }

    /** The videos of a channel's videos.json that have their file, one read at a time. */
    fun videos(input: InputStream, channel: Channel): List<Video> = input.use { stream ->
        json
            .decodeToSequence(
                stream.buffered(),
                VideoFile.serializer(),
                DecodeSequenceMode.ARRAY_WRAPPED,
            )
            .mapNotNull { it.toVideo(channel) }
            .toList()
    }

    /** One video, from its own video.json. */
    fun video(input: InputStream, channel: Channel): Video? = input.use {
        json.decodeFromStream(VideoFile.serializer(), it).toVideo(channel)
    }

    fun description(input: InputStream): String? = input.use {
        json.decodeFromStream(DescriptionFile.serializer(), it).description?.trim()?.ifEmpty { null }
    }

    /** The playlists with videos that are here, in the order the playlist has them. */
    fun playlists(input: InputStream, videos: List<Video>): List<Playlist> {
        val byId = videos.associateBy { it.id }
        return input
            .use { json.decodeFromStream(ListSerializer(PlaylistFile.serializer()), it) }
            .map { file -> Playlist(file.id, file.name, file.entries.mapNotNull { byId[it.videoId] }) }
            .filter { it.name.isNotBlank() && it.videos.isNotEmpty() }
    }

    fun writeVideos(videos: List<Video>, output: OutputStream) = output.use {
        json.encodeToStream(ListSerializer(Video.serializer()), videos, it)
    }

    fun readVideos(input: InputStream): List<Video> = input.use {
        json.decodeFromStream(ListSerializer(Video.serializer()), it.buffered())
    }

    private fun VideoFile.toVideo(channel: Channel): Video? {
        val media = export.media ?: return null
        return Video(
            id = id,
            channelId = channel.id,
            channelName = channel.name,
            title = title.ifBlank { channel.name },
            day =
                published?.take(10)?.let {
                    runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull()
                },
            views = stats.views?.takeIf { it > 0 },
            seconds = player.duration.toLong(),
            kind =
                when (type) {
                    "shorts" -> VideoKind.SHORT
                    "streams" -> VideoKind.STREAM
                    else -> VideoKind.VIDEO
                },
            file = "${channel.path}/$media",
            picture = export.thumbnail?.let { "${channel.path}/$it" },
            subtitles =
                export.subtitles
                    .filter { it.file != null && it.lang.isNotEmpty() }
                    // Someone's own subtitles rather than the automatic ones of the same language
                    .sortedBy { if (it.source == "user") 0 else 1 }
                    .distinctBy { it.lang }
                    .map {
                        Subtitle(
                            language = it.lang,
                            name = it.name?.takeIf(String::isNotBlank) ?: it.lang,
                            file = "${channel.path}/${it.file}",
                        )
                    },
        )
    }
}
