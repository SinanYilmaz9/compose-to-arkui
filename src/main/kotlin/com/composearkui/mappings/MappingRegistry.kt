package com.composearkui.mappings

import org.yaml.snakeyaml.Yaml
import java.io.InputStream

/**
 * Loads and provides access to the YAML mapping tables at runtime.
 * Falls back to heuristic rules when a component isn't in the YAML.
 */
class MappingRegistry {

    private val yaml = Yaml()

    @Suppress("UNCHECKED_CAST")
    val components: Map<String, ComponentMapping> by lazy {
        val stream = loadResource("mappings/components.yaml")
        val raw = yaml.load<Map<String, Any>>(stream)
        raw.mapValues { (name, value) ->
            parseComponentMapping(name, value as Map<String, Any>)
        }
    }

    @Suppress("UNCHECKED_CAST")
    val modifiers: Map<String, ModifierMapping> by lazy {
        val stream = loadResource("mappings/modifiers.yaml")
        val raw = yaml.load<Map<String, Any>>(stream)
        raw
            .filterValues { it is Map<*, *> }
            .mapValues { (name, value) ->
                parseModifierMapping(name, value as Map<String, Any>)
            }
    }

    // ─── Lookup ──────────────────────────────────────────────────────────────

    fun findComponent(composeName: String): ComponentMapping? =
        components[composeName] ?: heuristicComponent(composeName)

    fun findModifier(modifierName: String): ModifierMapping? =
        modifiers[modifierName] ?: heuristicModifier(modifierName)

    // ─── Heuristic fallbacks ─────────────────────────────────────────────────

    /**
     * If a component isn't in the YAML, guess based on name similarity.
     * e.g. "CustomCard" → treat like Card; "MyButton" → treat like Button
     */
    private fun heuristicComponent(name: String): ComponentMapping? {
        val lower = name.lowercase()
        return when {
            lower.contains("column") || lower.contains("vertical") ->
                components["Column"]?.copy(notes = "Heuristic: treated as Column")
            lower.contains("row") || lower.contains("horizontal") ->
                components["Row"]?.copy(notes = "Heuristic: treated as Row")
            lower.contains("button") ->
                components["Button"]?.copy(notes = "Heuristic: treated as Button")
            lower.contains("text") && !lower.contains("field") ->
                components["Text"]?.copy(notes = "Heuristic: treated as Text")
            lower.contains("field") || lower.contains("input") ->
                components["TextField"]?.copy(notes = "Heuristic: treated as TextField")
            lower.contains("image") || lower.contains("icon") || lower.contains("avatar") ->
                components["Image"]?.copy(notes = "Heuristic: treated as Image")
            lower.contains("card") ->
                components["Card"]?.copy(notes = "Heuristic: treated as Card")
            lower.contains("dialog") || lower.contains("modal") || lower.contains("popup") ->
                components["AlertDialog"]?.copy(notes = "Heuristic: treated as AlertDialog")
            lower.contains("list") || lower.contains("scroll") || lower.contains("feed") ->
                components["LazyColumn"]?.copy(notes = "Heuristic: treated as LazyColumn")
            lower.contains("scaffold") || lower.contains("screen") || lower.contains("page") ->
                components["Scaffold"]?.copy(notes = "Heuristic: treated as Scaffold")
            lower.contains("switch") || lower.contains("toggle") ->
                components["Switch"]?.copy(notes = "Heuristic: treated as Switch")
            lower.contains("check") ->
                components["Checkbox"]?.copy(notes = "Heuristic: treated as Checkbox")
            lower.contains("slider") || lower.contains("seekbar") ->
                components["Slider"]?.copy(notes = "Heuristic: treated as Slider")
            lower.contains("divider") || lower.contains("separator") ->
                components["Divider"]?.copy(notes = "Heuristic: treated as Divider")
            lower.contains("box") || lower.contains("container") || lower.contains("frame") ->
                components["Box"]?.copy(notes = "Heuristic: treated as Box")
            lower.contains("progress") || lower.contains("loading") ->
                components["CircularProgressIndicator"]?.copy(notes = "Heuristic: treated as LoadingProgress")
            else -> null  // truly unknown → generate TODO comment
        }
    }

    private fun heuristicModifier(name: String): ModifierMapping? {
        val lower = name.lowercase()
        return when {
            lower.contains("padding") -> modifiers["padding"]
            lower.contains("margin") -> modifiers["padding"]
            lower.contains("width") -> modifiers["width"]
            lower.contains("height") -> modifiers["height"]
            lower.contains("background") || lower.contains("color") -> modifiers["background"]
            lower.contains("click") -> modifiers["clickable"]
            lower.contains("border") -> modifiers["border"]
            lower.contains("radius") || lower.contains("clip") || lower.contains("round") -> modifiers["clip"]
            lower.contains("alpha") || lower.contains("opacity") -> modifiers["alpha"]
            lower.contains("weight") -> modifiers["weight"]
            lower.contains("scroll") -> modifiers["scrollable"]
            else -> null
        }
    }

    // ─── Parsers ─────────────────────────────────────────────────────────────

    @Suppress("UNCHECKED_CAST")
    private fun parseComponentMapping(name: String, raw: Map<String, Any>): ComponentMapping {
        return ComponentMapping(
            composeName = name,
            arkuiName = raw["arkui"]?.toString() ?: name,
            wrapChildren = raw["wrapChildren"] as? Boolean ?: false,
            propMap = (raw["props"] as? Map<String, String>) ?: emptyMap(),
            events = (raw["events"] as? Map<String, String>) ?: emptyMap(),
            extraModifiers = (raw["extraModifiers"] as? List<String>) ?: emptyList(),
            constructorArgs = raw["constructorArgs"]?.toString(),
            style = raw["style"]?.toString(),
            wrapperTag = raw["wrapperTag"]?.toString(),
            requiresPageStack = raw["requiresPageStack"] as? Boolean ?: false,
            extractLabel = raw["extractLabel"] as? Boolean ?: false,
            arrangementMap = (raw["arrangementMap"] as? Map<String, String>) ?: emptyMap(),
            alignmentMap = (raw["alignmentMap"] as? Map<String, String>) ?: emptyMap(),
            fontWeightMap = (raw["fontWeightMap"] as? Map<String, String>) ?: emptyMap(),
            contentScaleMap = (raw["contentScaleMap"] as? Map<String, String>) ?: emptyMap(),
            notes = raw["notes"]?.toString()
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseModifierMapping(name: String, raw: Map<String, Any>): ModifierMapping {
        val templates = raw["templates"] as? Map<String, String>
        return ModifierMapping(
            composeName = name,
            arkuiMethod = raw["arkui"]?.toString(),
            argTransform = raw["argTransform"]?.toString() ?: "passthrough",
            template = raw["template"]?.toString(),
            templateAll = templates?.get("all"),
            templateHorizontal = templates?.get("horizontal"),
            templateVertical = templates?.get("vertical"),
            templateFull = templates?.get("full")
        )
    }

    private fun loadResource(path: String): InputStream =
        javaClass.classLoader?.getResourceAsStream(path)
            ?: error("Resource not found: $path")
}

data class ComponentMapping(
    val composeName: String,
    val arkuiName: String,
    val wrapChildren: Boolean = false,
    val propMap: Map<String, String> = emptyMap(),
    val events: Map<String, String> = emptyMap(),
    val extraModifiers: List<String> = emptyList(),
    val constructorArgs: String? = null,
    val style: String? = null,
    val wrapperTag: String? = null,
    val requiresPageStack: Boolean = false,
    val extractLabel: Boolean = false,
    val arrangementMap: Map<String, String> = emptyMap(),
    val alignmentMap: Map<String, String> = emptyMap(),
    val fontWeightMap: Map<String, String> = emptyMap(),
    val contentScaleMap: Map<String, String> = emptyMap(),
    val notes: String? = null
)

data class ModifierMapping(
    val composeName: String,
    val arkuiMethod: String? = null,
    val argTransform: String = "passthrough",
    val template: String? = null,
    val templateAll: String? = null,
    val templateHorizontal: String? = null,
    val templateVertical: String? = null,
    val templateFull: String? = null
)
