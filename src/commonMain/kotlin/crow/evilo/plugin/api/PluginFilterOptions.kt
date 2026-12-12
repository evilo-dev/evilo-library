package crow.evilo.plugin.api

import kotlinx.serialization.Serializable

const val HOST_SCOPED_FILTER_CAPABILITY = "configuration.scoped-filters.v1"

@Serializable
enum class PluginFilterSurface { CATALOG, SEARCH }

/** Separately encoded from legacy groups so an old host does not render controls it cannot load. */
@Serializable
data class PluginScopedFilterGroup(val group: PluginFilterGroup, val surfaces: Set<PluginFilterSurface>)

@Serializable
data class PluginFilterOptionQuery(val fieldId: String, val term: String = "")

/** Include each still-valid selected choice, even when it does not match the search term. */
@Serializable
data class PluginFilterOptions(
    val fieldId: String,
    val options: List<PluginFilterOption> = emptyList(),
    val unavailableChoiceIds: Set<String> = emptySet(),
)

/** Pass null for legacy media operations and when scoped filters were not negotiated. */
fun PluginConfiguration.forFilterSurface(surface: PluginFilterSurface?): PluginConfiguration =
    copy(groups = groups + scopedGroups.filter { surface != null && surface in it.surfaces }.map { it.group }, scopedGroups = emptyList())

/** Only these earlier field values may change the available choices. */
fun PluginFilterField.optionDependencyIds(): Set<String> = optionDependencies + dependencies.map { it.fieldId }

/** Resolves only the target and its dependencies from a configuration projected with [forFilterSurface]. */
fun resolvePluginFilterOptionDraft(configuration: PluginConfiguration, query: PluginFilterOptionQuery,
    values: Map<String, PluginFilterValue>): Map<String, PluginFilterValue> {
    require(query.term.length <= 120 && query.term.none { it < ' ' || it == '\u007f' }) { "Invalid filter option search term." }
    val field = requireNotNull(configuration.groups.flatMap { it.fields }.singleOrNull {
        it.id == query.fieldId && it.dynamicOptions
    }) { "Unknown dynamic filter field." }
    val relevant = mutableSetOf(field.id)
    configuration.groups.flatMap { it.fields }.asReversed().forEach {
        if (it.id in relevant) relevant += it.optionDependencyIds()
    }
    val queryConfiguration = configuration.copy(groups = configuration.groups.mapNotNull { group ->
        val fields = group.fields.filter { it.id in relevant }
        group.copy(fields = fields).takeIf { fields.isNotEmpty() }
    }, scopedGroups = emptyList())
    val resolved = resolvePluginFilterValues(queryConfiguration, values.filterKeys { it in relevant },
        PluginFilterScope.PROVIDER, requireComplete = false)
    require(isPluginFilterEnabled(field, resolved)) { "This dynamic filter is disabled." }
    return resolved
}

internal fun validatePluginFilterOptions(options: List<PluginFilterOption>) {
    require(options.size <= 64 && options.distinctBy { it.id }.size == options.size) { "Invalid filter option count or IDs." }
    options.forEach {
        require(isPluginConfigurationId(it.id)) { "Invalid filter option ID." }
        validatePluginLabel(it.label)
    }
}

fun validatePluginFilterOptionsResult(query: PluginFilterOptionQuery, selected: List<String>, result: PluginFilterOptions) {
    require(result.fieldId == query.fieldId && PluginJson.encodeToString(result).encodeToByteArray().size <= 32 * 1024) {
        "Unexpected or oversized filter options result."
    }
    validatePluginFilterOptions(result.options)
    val ids = result.options.map { it.id }.toSet()
    require(result.unavailableChoiceIds.all { it in selected && it !in ids } &&
        selected.all { it in ids || it in result.unavailableChoiceIds }) { "Filter options must account for current selections." }
}
