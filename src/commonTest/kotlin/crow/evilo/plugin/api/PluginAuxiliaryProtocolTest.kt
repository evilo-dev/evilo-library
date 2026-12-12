package crow.evilo.plugin.api

import crow.evilo.model.MediaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PluginAuxiliaryProtocolTest {
    @Test
    fun legacyOperationOmitsNewMembersAndAnOptionsRequestRoundTrips() {
        val legacy = PluginJson.decodeFromString<PluginOperation>("""{"operation":"search","kind":"manga"}""")
        val legacyJson = PluginJson.encodeToString(legacy)
        for (key in listOf("filterSurface", "filterOptionQuery", "interaction")) assertFalse("\"$key\"" in legacyJson)
        val options = legacy.copy(operation = PluginOperationKind.FILTER_OPTIONS,
            filterSurface = PluginFilterSurface.CATALOG, filterOptionQuery = PluginFilterOptionQuery("topic", "history"))
        assertEquals(options, PluginJson.decodeFromString<PluginOperation>(PluginJson.encodeToString(options)))
    }

    @Test
    fun optionsRequestUsesOnlyActiveTransitiveProviderDependencies() {
        val parentEnabled = PluginFilterValue(toggle = true)
        val region = PluginFilterField("region", PluginLabel("Region"), control = PluginFilterControl.TOGGLE, defaultValue = parentEnabled)
        val line = PluginFilterField("line", PluginLabel("Line"), control = PluginFilterControl.CHOICE,
            options = listOf(PluginFilterOption("archive", PluginLabel("Archive"))), defaultValue = PluginFilterValue(choiceIds = listOf("archive")),
            dependencies = listOf(PluginFilterDependency("region", parentEnabled)))
        val topic = PluginFilterField("topic", PluginLabel("Topic"), control = PluginFilterControl.CHOICE, dynamicOptions = true,
            dependencies = listOf(PluginFilterDependency("line", requireNotNull(line.defaultValue))))
        val shared = PluginFilterGroup("shared", PluginLabel("Shared"), listOf(region,
            PluginFilterField("title", PluginLabel("Title"), control = PluginFilterControl.TEXT, defaultValue = PluginFilterValue(text = ""))))
        val catalog = PluginFilterGroup("catalog", PluginLabel("Catalog"), listOf(line, topic))
        val configuration = PluginConfiguration(groups = listOf(shared), scopedGroups = listOf(PluginScopedFilterGroup(catalog, setOf(PluginFilterSurface.CATALOG))))
        val query = PluginFilterOptionQuery("topic", "story")
        val draft = mapOf("topic" to PluginFilterValue(choiceIds = listOf("history")), "title" to PluginFilterValue(text = "unrelated"))
        assertEquals(mapOf("region" to parentEnabled, "line" to line.defaultValue, "topic" to draft["topic"]),
            resolvePluginFilterOptionDraft(configuration.forFilterSurface(PluginFilterSurface.CATALOG), query, draft))
        assertFailsWith<IllegalArgumentException> {
            resolvePluginFilterOptionDraft(configuration.forFilterSurface(PluginFilterSurface.SEARCH), query, emptyMap())
        }
        assertFailsWith<IllegalArgumentException> {
            resolvePluginFilterOptionDraft(configuration.forFilterSurface(PluginFilterSurface.CATALOG), query,
                draft + ("region" to PluginFilterValue(toggle = false)))
        }
        assertFailsWith<IllegalArgumentException> {
            val search = PluginFilterGroup("search", PluginLabel("Search"), listOf(topic.copy(id = "search-topic")))
            validateConfiguration(configuration.copy(scopedGroups = configuration.scopedGroups +
                PluginScopedFilterGroup(search, setOf(PluginFilterSurface.SEARCH))))
        }
    }

    @Test
    fun eachSelectedIdMustBeReportedExactlyOnceAsAvailableOrUnavailable() {
        val query = PluginFilterOptionQuery("topic", "fiction")
        val selected = listOf("history", "poetry")
        val valid = PluginFilterOptions("topic", listOf(PluginFilterOption("history", PluginLabel("History"))), setOf("poetry"))
        validatePluginFilterOptionsResult(query, selected, valid)
        assertFailsWith<IllegalArgumentException> { validatePluginFilterOptionsResult(query, selected, valid.copy(unavailableChoiceIds = emptySet())) }
        assertFailsWith<IllegalArgumentException> { validatePluginFilterOptionsResult(query, selected, valid.copy(unavailableChoiceIds = setOf("history", "poetry"))) }
        assertFailsWith<IllegalArgumentException> { validatePluginFilterOptionsResult(query, selected, valid.copy(fieldId = "region")) }
    }

    @Test
    fun anInteractionMustBeDeclaredAndAccessSubmissionUsesItsBoundRequirement() {
        val configuration = PluginConfiguration(
            access = listOf(PluginAccessRequirement("preview", PluginLabel("Preview"), PluginAccessKind.CHALLENGE, interactionEntryId = "confirm"),
                PluginAccessRequirement("other", PluginLabel("Other"), PluginAccessKind.CHALLENGE)),
            entries = listOf(PluginInteractionEntry("confirm", PluginLabel("Confirm"), setOf(PluginInteractionLocation.ACCESS))),
        )
        val descriptor = PluginDescriptor("example", "Example", "1.0.0", 1, setOf(MediaKind.MANGA), listOf("en"), configuration = configuration)
        val legacy = HostDescriptor("old", 2, protocolMinor = 1, capabilities = setOf(HOST_MEDIA_CAPABILITY))
        assertFailsWith<IllegalArgumentException> { validatePluginDescriptorConfiguration(descriptor) }
        val optional = descriptor.protocol.copy(optionalCapabilities = setOf(HOST_INTERACTION_CAPABILITY))
        validatePluginDescriptorConfiguration(descriptor.copy(protocol = optional))
        assertNull(optional.incompatibility(legacy))
        assertNotNull(descriptor.protocol.copy(requiredCapabilities = setOf(HOST_MEDIA_CAPABILITY, HOST_INTERACTION_CAPABILITY)).incompatibility(legacy))
        val request = PluginInteractionRequest("confirm", PluginInteractionLocation.ACCESS, requirementId = "preview")
        validatePluginInteractionRequest(configuration, request)
        assertFailsWith<IllegalArgumentException> { validatePluginInteractionRequest(configuration, request.copy(requirementId = "other")) }
        assertFailsWith<IllegalArgumentException> { validatePluginInteractionRequest(configuration, request.copy(location = PluginInteractionLocation.CATALOG)) }
    }

    @Test
    fun aBackButtonDoesNotSubmitDraftAndSaveUsesOnlyTheDisplayedInputs() {
        val page = PluginInteractionPage("display", PluginLabel("Display"),
            fields = listOf(PluginFormField("name", PluginLabel("Display name"), PluginFormControl.TEXT, required = true, maxLength = 16)),
            actions = listOf(PluginFormAction("back", PluginLabel("Back"), submitsValues = false), PluginFormAction("save", PluginLabel("Save"))))
        val input = mapOf("name" to PluginFormValue(text = "New name"))
        validatePluginInteractionResult(PluginInteractionResult(page = page))
        validatePluginFormSubmission(page, "back", emptyMap())
        validatePluginFormSubmission(page, "save", input)
        assertFailsWith<IllegalArgumentException> { validatePluginFormSubmission(page, "back", input) }
        assertFailsWith<IllegalArgumentException> { validatePluginFormSubmission(page, "save", emptyMap()) }
        assertFailsWith<IllegalArgumentException> { validatePluginFormSubmission(page, "hidden", input) }
        assertFailsWith<IllegalArgumentException> { validatePluginInteractionResult(PluginInteractionResult(page = page, completion = PluginInteractionCompletion())) }
    }
}
