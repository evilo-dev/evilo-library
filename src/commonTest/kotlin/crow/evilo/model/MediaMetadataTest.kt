package crow.evilo.model

import crow.evilo.plugin.api.PluginJson
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.time.Instant

class MediaMetadataTest {
    private val id = MediaId("example", MediaKind.MANGA, "work")
    private val item = MediaItem(id, "Main title", "https://example.invalid/work")
    private val chapter = MediaChapter(id, "chapter", "Chapter", "https://example.invalid/chapter")

    @Test
    fun oldPayloadsDecodeAndAbsentMetadataIsNotEncoded() {
        val legacyItem = PluginJson.decodeFromString<MediaItem>(
            """{"id":{"pluginId":"example","kind":"manga","value":"work"},"title":"Main title","url":"https://example.invalid/work"}"""
        )
        val legacyChapter = PluginJson.decodeFromString<MediaChapter>(
            """{"itemId":{"pluginId":"example","kind":"manga","value":"work"},"id":"chapter","title":"Chapter","url":"https://example.invalid/chapter"}"""
        )
        assertEquals(item, legacyItem)
        assertEquals(chapter, legacyChapter)
        val newItemKeys = setOf("aliases", "status", "region", "updatedAt", "popularity", "category", "accessLabel",
            "latestChapterTitle", "customMetadata")
        val itemKeys = PluginJson.parseToJsonElement(PluginJson.encodeToString(legacyItem)).jsonObject.keys
        val chapterKeys = PluginJson.parseToJsonElement(PluginJson.encodeToString(legacyChapter)).jsonObject.keys
        assertEquals(emptySet(), newItemKeys.intersect(itemKeys))
        assertFalse("group" in chapterKeys)
    }

    @Test
    fun typedMetadataRoundTripsWithoutDependingOnExtensionValues() {
        val details = item.copy(
            aliases = listOf("Alternate, Part One"), status = "Ongoing", region = "Japan",
            updatedAt = Instant.parse("2026-11-25T12:34:56Z"), popularity = 0, category = "Manga",
            accessLabel = "Free", latestChapterTitle = "Chapter 12", customMetadata = listOf(MediaDetailEntry("Edition", "Print")),
            extensions = mapOf("copymanga.status" to "1"),
        )
        val grouped = chapter.copy(group = MediaChapterGroup("color", "Full color"),
            extensions = mapOf("chapter.group.id" to "\n"))
        validateMediaItemMetadata(details)
        validateMediaChapterGroup(grouped)
        val encodedDetails = PluginJson.encodeToString(details)
        assertEquals("2026-11-25T12:34:56Z",
            PluginJson.parseToJsonElement(encodedDetails).jsonObject.getValue("updatedAt").jsonPrimitive.content)
        assertEquals(details, PluginJson.decodeFromString<MediaItem>(encodedDetails))
        assertEquals(grouped, PluginJson.decodeFromString<MediaChapter>(PluginJson.encodeToString(grouped)))
    }

    @Test
    fun itemMetadataRejectsExcessCountsAndMalformedDisplayValues() {
        val entry = MediaDetailEntry("L".repeat(MediaMetadataLimits.CUSTOM_LABEL_LENGTH),
            "V".repeat(MediaMetadataLimits.CUSTOM_VALUE_LENGTH))
        validateMediaItemMetadata(item.copy(
            aliases = List(MediaMetadataLimits.ALIAS_COUNT) { "Alias $it" },
            customMetadata = List(MediaMetadataLimits.CUSTOM_ENTRY_COUNT) { entry },
        ))
        for (invalid in listOf(
            item.copy(aliases = List(MediaMetadataLimits.ALIAS_COUNT + 1) { "Alias $it" }),
            item.copy(aliases = listOf(" ")),
            item.copy(status = "x".repeat(MediaMetadataLimits.TEXT_LENGTH + 1)),
            item.copy(region = "Two${0x2028.toChar()}Lines"),
            item.copy(popularity = -1),
            item.copy(customMetadata = List(MediaMetadataLimits.CUSTOM_ENTRY_COUNT + 1) { entry }),
            item.copy(customMetadata = listOf(entry.copy(label = entry.label + "L"))),
            item.copy(customMetadata = listOf(entry.copy(value = entry.value + "V"))),
        )) {
            assertFailsWith<IllegalArgumentException> { validateMediaItemMetadata(invalid) }
        }
    }

    @Test
    fun chapterGroupRequiresABoundedIdAndAnOptionalSingleLineName() {
        validateMediaChapterGroup(chapter)
        validateMediaChapterGroup(chapter.copy(group = MediaChapterGroup("edition-1")))
        for (invalid in listOf(
            MediaChapterGroup(" "),
            MediaChapterGroup("x".repeat(MediaMetadataLimits.TEXT_LENGTH + 1)),
            MediaChapterGroup("edition-1", "Two\nLines"),
        )) {
            assertFailsWith<IllegalArgumentException> { validateMediaChapterGroup(chapter.copy(group = invalid)) }
        }
    }
}
