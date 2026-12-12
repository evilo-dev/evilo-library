package crow.evilo.plugin.api

import crow.evilo.model.MediaId
import kotlinx.serialization.Serializable

const val HOST_INTERACTION_CAPABILITY = "interaction.pages.v1"

@Serializable
enum class PluginInteractionLocation { CATALOG, SEARCH, WORK_DETAILS, ACCESS }

/** A signed declaration. ACCESS entries are shown only when a provider reports a matching requirement. */
@Serializable
data class PluginInteractionEntry(val id: String, val label: PluginLabel, val locations: Set<PluginInteractionLocation>)

@Serializable
data class PluginInteractionRequest(
    val entryId: String,
    val location: PluginInteractionLocation,
    val requirementId: String? = null,
    val submission: PluginInteractionSubmission? = null,
    val workId: MediaId? = null,
    val chapterId: String? = null,
)

@Serializable
data class PluginInteractionSubmission(
    val pageId: String,
    val actionId: String,
    val values: Map<String, PluginFormValue> = emptyMap(),
    val pageContext: String = "",
)

/** Plain, non-secret inputs. No password, token, HTML, URL action, or file picker control exists. */
@Serializable
enum class PluginFormControl { CHOICE, TEXT, TOGGLE }

@Serializable
data class PluginFormValue(
    val choiceIds: List<String> = emptyList(),
    val text: String? = null,
    val toggle: Boolean? = null,
)

@Serializable
data class PluginFormField(
    val id: String,
    val label: PluginLabel,
    val control: PluginFormControl,
    val help: PluginLabel? = null,
    val options: List<PluginFilterOption> = emptyList(),
    val initialValue: PluginFormValue? = null,
    val required: Boolean = false,
    val multiple: Boolean = false,
    val maxLength: Int = 256,
)

/** Use submitsValues=false for buttons that don't depend on the form, e.g. Back. */
@Serializable
data class PluginFormAction(val id: String, val label: PluginLabel, val submitsValues: Boolean = true)

@Serializable
data class PluginInteractionPage(
    val id: String,
    val title: PluginLabel,
    val description: PluginLabel? = null,
    val fields: List<PluginFormField> = emptyList(),
    val actions: List<PluginFormAction> = emptyList(),
    val fieldErrors: Map<String, PluginLabel> = emptyMap(),
    val message: PluginLabel? = null,
    /** Opaque, non-secret business context, returned only to this same plugin on submit. */
    val context: String = "",
)

@Serializable
enum class PluginInteractionEffect { NONE, REFRESH_LIST, RETRY_ORIGIN }

@Serializable
data class PluginInteractionCompletion(
    val effect: PluginInteractionEffect = PluginInteractionEffect.NONE,
    val message: PluginLabel? = null,
)

/** Exactly one page or completion. Closing a page locally does not submit it. */
@Serializable
data class PluginInteractionResult(
    val page: PluginInteractionPage? = null,
    val completion: PluginInteractionCompletion? = null,
)

internal fun validatePluginInteractionEntries(entries: List<PluginInteractionEntry>) {
    require(entries.size <= 12 && entries.distinctBy { it.id }.size == entries.size) { "Invalid plugin interaction entry count or IDs." }
    entries.forEach {
        require(isPluginConfigurationId(it.id) && it.locations.isNotEmpty()) { "Invalid plugin interaction entry." }
        validatePluginLabel(it.label)
    }
}

fun validatePluginInteractionRequest(configuration: PluginConfiguration, request: PluginInteractionRequest) {
    require(configuration.entries.any { it.id == request.entryId && request.location in it.locations }) { "Undeclared plugin interaction entry." }
    val requirementId = request.requirementId
    require(if (request.location == PluginInteractionLocation.ACCESS) configuration.access.any {
        it.id == requirementId && it.interactionEntryId == request.entryId
    } else requirementId == null) { "Invalid interaction access requirement." }
    require(when (request.location) {
        PluginInteractionLocation.CATALOG, PluginInteractionLocation.SEARCH -> request.workId == null && request.chapterId == null
        PluginInteractionLocation.WORK_DETAILS -> request.workId != null && request.chapterId == null
        PluginInteractionLocation.ACCESS -> request.chapterId == null || request.workId != null
    } && (request.chapterId?.let { it.isNotBlank() && it.length <= 512 } != false)) { "Invalid interaction origin." }
    request.submission?.let { submission ->
        require(isPluginConfigurationId(submission.pageId) && isPluginConfigurationId(submission.actionId) &&
            submission.pageContext.encodeToByteArray().size <= 4096) { "Invalid plugin interaction submission." }
        require(submission.values.size <= 16 && submission.values.keys.all(::isPluginInputId) &&
            PluginJson.encodeToString(submission.values).encodeToByteArray().size <= 8 * 1024) { "Invalid plugin form inputs." }
        submission.values.values.forEach(::validateFormValueShape)
    }
}

fun validatePluginInteractionResult(result: PluginInteractionResult) {
    require((result.page == null) != (result.completion == null)) { "Expected one plugin interaction page or completion." }
    result.completion?.message?.let(::validatePluginLabel)
    result.page?.let { page ->
        require(isPluginConfigurationId(page.id) && page.context.encodeToByteArray().size <= 4096 &&
            PluginJson.encodeToString(page).encodeToByteArray().size <= 32 * 1024) { "Invalid plugin interaction page." }
        validatePluginLabel(page.title)
        page.description?.let(::validatePluginLabel)
        page.message?.let(::validatePluginLabel)
        require(page.fields.size <= 16 && page.fields.distinctBy { it.id }.size == page.fields.size &&
            page.actions.size <= 8 && page.actions.distinctBy { it.id }.size == page.actions.size) { "Invalid plugin interaction control count or IDs." }
        page.fields.forEach { field ->
            require(isPluginInputId(field.id) && field.maxLength in 1..1024 &&
                (field.control == PluginFormControl.CHOICE || field.options.isEmpty() && !field.multiple)) { "Invalid plugin form field." }
            validatePluginLabel(field.label)
            field.help?.let(::validatePluginLabel)
            validatePluginFilterOptions(field.options)
            field.initialValue?.let { validateFormValue(field.copy(required = false), it) }
        }
        page.actions.forEach { action ->
            require(isPluginConfigurationId(action.id)) { "Invalid plugin form action ID." }
            validatePluginLabel(action.label)
        }
        require(page.fieldErrors.keys.all { id -> page.fields.any { it.id == id } }) { "Unknown plugin field error ID." }
        page.fieldErrors.values.forEach(::validatePluginLabel)
    }
}

/** Validate against the page actually displayed before sending a button event to the guest. */
fun validatePluginFormSubmission(page: PluginInteractionPage, actionId: String, values: Map<String, PluginFormValue>) {
    val action = requireNotNull(page.actions.singleOrNull { it.id == actionId }) { "Unknown plugin form action." }
    require(values.size <= 16 && PluginJson.encodeToString(values).encodeToByteArray().size <= 8 * 1024) { "Plugin form inputs exceed their limits." }
    if (!action.submitsValues) {
        require(values.isEmpty()) { "This plugin action does not take form values." }
        return
    }
    require(values.keys.all { id -> page.fields.any { it.id == id } }) { "Unknown plugin form field." }
    page.fields.forEach { field ->
        val input = values[field.id]
        if (input == null) require(!field.required) { "Missing required plugin form field." }
        else validateFormValue(field, input)
    }
}

private fun validateFormValueShape(value: PluginFormValue) {
    require(value.choiceIds.size <= 64 && value.choiceIds.distinct().size == value.choiceIds.size &&
        value.choiceIds.all(::isPluginConfigurationId) &&
        (value.text?.let { it.length <= 1024 && it.none { c -> c < ' ' || c == '\u007f' } } != false) &&
        listOf(value.choiceIds.isNotEmpty(), value.toggle != null, value.text != null).count { it } <= 1) { "Invalid plugin form value." }
}

private fun validateFormValue(field: PluginFormField, value: PluginFormValue) {
    validateFormValueShape(value)
    val valid = when (field.control) {
        PluginFormControl.CHOICE -> value.text == null && value.toggle == null && (field.multiple || value.choiceIds.size <= 1) &&
            (!field.required || value.choiceIds.isNotEmpty()) && value.choiceIds.all { id -> field.options.any { it.id == id } }
        PluginFormControl.TEXT -> value.text != null && value.text.length <= field.maxLength && (!field.required || value.text.isNotBlank())
        PluginFormControl.TOGGLE -> value.toggle != null
    }
    require(valid) { "Invalid value for the displayed plugin form field." }
}
