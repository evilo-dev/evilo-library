@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package crow.evilo.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
enum class MediaKind {
    @SerialName("manga") MANGA,
    @SerialName("novel") NOVEL,
    @SerialName("anime") ANIME,
    @SerialName("film") FILM,
}

@Serializable
data class MediaId(val pluginId: String, val kind: MediaKind, val value: String) {
    init {
        require(pluginId.isNotBlank() && value.isNotBlank()) { "Media IDs must be plugin-qualified and non-empty." }
    }
}

/**
 * [status], [region], [category], [accessLabel] and [latestChapterTitle] are source-supplied display text.
 * [accessLabel] does not change [accessRequirements]. [updatedAt] is an ISO-8601 instant on the wire;
 * omit it if only a date or a local time without a known offset is available.
 */
@Serializable
data class MediaItem(
    val id: MediaId,
    val title: String,
    val url: String,
    val coverUrl: String? = null,
    val description: String? = null,
    val authors: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val extensions: Map<String, String> = emptyMap(),
    val accessRequirements: Set<String> = emptySet(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val aliases: List<String> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val status: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val region: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val updatedAt: Instant? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val popularity: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val category: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val accessLabel: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val latestChapterTitle: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val customMetadata: List<MediaDetailEntry> = emptyList(),
)

/** Plain text for display, with no action attached. Do not include URLs or credentials. */
@Serializable
data class MediaDetailEntry(val label: String, val value: String)

@Serializable
data class MediaChapter(
    val itemId: MediaId,
    val id: String,
    val title: String,
    val url: String,
    val number: Double? = null,
    val extensions: Map<String, String> = emptyMap(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val group: MediaChapterGroup? = null,
)

/** A stable group ID within one work. If no display name is known, the host may show [id]. */
@Serializable
data class MediaChapterGroup(val id: String, val name: String? = null)

/** Lengths count UTF-16 code units, as in [String.length]. */
object MediaMetadataLimits {
    const val TEXT_LENGTH = 512
    const val ALIAS_COUNT = 32
    const val CUSTOM_ENTRY_COUNT = 16
    const val CUSTOM_LABEL_LENGTH = 64
    const val CUSTOM_VALUE_LENGTH = 256
}

/** Checks the size and single-line shape of display text, not its truth or confidentiality. */
fun isMediaMetadataText(value: String, maxLength: Int = MediaMetadataLimits.TEXT_LENGTH): Boolean =
    value.length in 1..maxLength && value.isNotBlank() && value.none {
        it.code in 0..31 || it.code in 127..159 || it.code in 0x2028..0x2029
    }

/** Rejects malformed typed metadata without inspecting extensions or other pre-existing fields. */
fun validateMediaItemMetadata(item: MediaItem) {
    require(item.aliases.size <= MediaMetadataLimits.ALIAS_COUNT && item.aliases.all { isMediaMetadataText(it) }) {
        "Invalid media aliases."
    }
    require(listOfNotNull(item.status, item.region, item.category, item.accessLabel, item.latestChapterTitle)
        .all { isMediaMetadataText(it) } && (item.popularity ?: 0L) >= 0) { "Invalid media metadata." }
    require(item.customMetadata.size <= MediaMetadataLimits.CUSTOM_ENTRY_COUNT && item.customMetadata.all {
        isMediaMetadataText(it.label, MediaMetadataLimits.CUSTOM_LABEL_LENGTH) &&
            isMediaMetadataText(it.value, MediaMetadataLimits.CUSTOM_VALUE_LENGTH)
    }) { "Invalid custom media metadata." }
}

/** Rejects malformed typed groups without inspecting chapter extensions. */
fun validateMediaChapterGroup(chapter: MediaChapter) {
    val group = chapter.group ?: return
    require(isMediaMetadataText(group.id) && (group.name == null || isMediaMetadataText(group.name))) {
        "Invalid chapter group."
    }
}

@Serializable
data class MediaStream(
    val title: String,
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class MediaContent(
    val images: List<Page> = emptyList(),
    val text: String? = null,
    val streams: List<MediaStream> = emptyList(),
    val extensions: Map<String, String> = emptyMap(),
)
