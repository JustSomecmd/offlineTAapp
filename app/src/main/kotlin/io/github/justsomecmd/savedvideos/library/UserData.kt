package io.github.justsomecmd.savedvideos.library

import java.time.Instant
import java.time.format.DateTimeParseException
import kotlin.math.roundToLong
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The file with someone's playlists and what they watched, in the export's folder next to its
 * index. It's there for other apps, so it's described in this app's README and changes with care.
 * Names are the ones TubeArchivist has for the same things.
 */
@Serializable
data class UserData(
    val format: String = FORMAT,
    val version: Int = 1,
    /** When it was written. Every version of the file has another. */
    val updated: String,
    val playlists: List<SharedPlaylist> = emptyList(),
    val videos: List<SharedVideo> = emptyList(),
) {
    @Serializable
    data class SharedPlaylist(
        @SerialName("playlist_id") val id: String,
        @SerialName("playlist_name") val name: String,
        @SerialName("watch_later") val watchLater: Boolean = false,
        val updated: String,
        @SerialName("playlist_entries") val entries: List<Entry> = emptyList(),
    )

    @Serializable
    data class Entry(
        @SerialName("youtube_id") val videoId: String,
        @SerialName("channel_id") val channelId: String,
    )

    @Serializable
    data class SharedVideo(
        @SerialName("youtube_id") val videoId: String,
        @SerialName("channel_id") val channelId: String,
        val watched: Boolean,
        /** Where to go on, in seconds. 0 for the start. */
        val position: Double,
        val duration: Double,
        val updated: String,
    )

    /** The channels that anything in it is from. */
    val channelIds: Set<String>
        get() =
            videos.map { it.channelId }.toSet() +
                playlists.flatMap { list -> list.entries.map { it.channelId } }

    fun history(known: Map<String, Video>): List<Watched> = videos.mapNotNull { shared ->
        Watched(
            video = known[shared.videoId] ?: return@mapNotNull null,
            positionMs = (shared.position * 1000).roundToLong(),
            durationMs = (shared.duration * 1000).roundToLong(),
            at = millis(shared.updated),
            watched = shared.watched,
        )
    }

    fun playlists(known: Map<String, Video>): List<MyPlaylist> = playlists.map { shared ->
        MyPlaylist(
            id = if (shared.watchLater) MyPlaylists.LATER else shared.id,
            name = if (shared.watchLater) null else shared.name,
            videos = shared.entries.mapNotNull { known[it.videoId] },
            changed = millis(shared.updated),
        )
    }

    companion object {
        const val FORMAT = "tubearchivist-channel-export-userdata"
        const val FILE = "userdata.json"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        /** Null when it's something else, or was cut off. */
        fun read(text: String): UserData? =
            try {
                json.decodeFromString(serializer(), text).takeIf { it.format == FORMAT }
            } catch (_: IllegalArgumentException) {
                null
            }

        fun write(data: UserData): String = json.encodeToString(serializer(), data)

        /** What there is to say about the channels [here], which are the ones in the folder. */
        fun of(
            playlists: List<MyPlaylist>,
            history: List<Watched>,
            here: Set<String>,
            laterName: String,
            now: Instant,
        ) =
            UserData(
                updated = now.toString(),
                playlists =
                    playlists.mapNotNull { playlist ->
                        val entries =
                            playlist.videos
                                .filter { it.channelId in here }
                                .map { Entry(it.id, it.channelId) }
                        // One of another folder's videos means nothing here
                        if (entries.isEmpty() && playlist.videos.isNotEmpty()) null
                        else
                            SharedPlaylist(
                                id = playlist.id,
                                name = playlist.name ?: laterName,
                                watchLater = playlist.isLater,
                                updated = Instant.ofEpochMilli(playlist.changed).toString(),
                                entries = entries,
                            )
                    },
                videos =
                    history
                        .filter { it.video.channelId in here }
                        .map {
                            SharedVideo(
                                videoId = it.video.id,
                                channelId = it.video.channelId,
                                watched = it.seen,
                                position = if (it.atEnd) 0.0 else it.positionMs / 1000.0,
                                duration = it.durationMs / 1000.0,
                                updated = Instant.ofEpochMilli(it.at).toString(),
                            )
                        },
            )

        private fun millis(time: String): Long =
            try {
                Instant.parse(time).toEpochMilli()
            } catch (_: DateTimeParseException) {
                0L
            }
    }
}

/** What was watched on two phones: for each video what happened last. */
fun mergeHistory(mine: List<Watched>, theirs: List<Watched>): List<Watched> =
    (mine + theirs)
        .groupBy { it.video.id }
        .map { (_, both) -> both.maxBy { it.at } }
        .sortedByDescending { it.at }

/**
 * The playlists of two phones. One that's on both has the name and order of the one changed last,
 * and every video that either of them has: rather one too many than one gone.
 */
fun mergePlaylists(mine: List<MyPlaylist>, theirs: List<MyPlaylist>): List<MyPlaylist> {
    val theirsById = theirs.associateBy { it.id }
    val merged = mine.map { own ->
        val other = theirsById[own.id] ?: return@map own
        val (last, first) = if (other.changed > own.changed) other to own else own to other
        last.copy(videos = (last.videos + first.videos).distinctBy { it.id })
    }
    val ids = mine.map { it.id }.toSet()
    return merged + theirs.filter { it.id !in ids }
}
