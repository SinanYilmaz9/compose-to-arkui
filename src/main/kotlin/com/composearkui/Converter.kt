package com.composearkui

import com.composearkui.generator.ArkUIGenerator
import com.composearkui.ir.ComponentType
import com.composearkui.ir.IRFile
import com.composearkui.mappings.MappingRegistry
import com.composearkui.parser.ComposeParser
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Orchestrates the Compose → ArkUI conversion pipeline.
 * No external API dependencies — fully offline.
 *
 * Pipeline:
 *   1. Recursive descent parse → IR
 *   2. YAML mapping lookup + heuristic fallback → ArkUI code
 *   3. Unknown components → TODO comments with original source
 */
class Converter {

    private val registry = MappingRegistry()
    private val parser = ComposeParser()
    private val generator = ArkUIGenerator(registry)
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun convert(source: String, fileName: String): ConversionResult {
        val irFile = try {
            parser.parse(source, fileName)
        } catch (e: Exception) {
            return ConversionResult.Error("Parse failed: ${e.message}")
        }

        val code = try {
            generator.generate(irFile)
        } catch (e: Exception) {
            return ConversionResult.Error("Code generation failed: ${e.message}")
        }

        val unknownCount = countUnknown(irFile)
        val heuristicCount = countHeuristic(irFile)

        val warnings = buildList {
            if (unknownCount > 0)
                add("$unknownCount component(s) could not be converted — marked with TODO comments")
            if (heuristicCount > 0)
                add("$heuristicCount component(s) converted via heuristic rules — review output")
        }

        return ConversionResult.Success(
            code = code,
            irJson = json.encodeToString(irFile),
            warnings = warnings,
            stats = ConversionStats(
                totalComponents = countAll(irFile),
                mappedComponents = countAll(irFile) - unknownCount,
                heuristicComponents = heuristicCount,
                unknownComponents = unknownCount,
                stateVars = irFile.stateDeclarations.size,
                navRoutes = irFile.navigationRoutes.size
            )
        )
    }

    private fun countAll(ir: IRFile): Int = count(ir.rootComponent) { true }
    private fun countUnknown(ir: IRFile): Int = count(ir.rootComponent) {
        it.type == ComponentType.UNKNOWN && registry.findComponent(it.customName ?: "") == null
    }
    private fun countHeuristic(ir: IRFile): Int = count(ir.rootComponent) {
        it.type == ComponentType.UNKNOWN && it.customName != null &&
            registry.findComponent(it.customName) != null
    }

    private fun count(
        c: com.composearkui.ir.IRComponent,
        predicate: (com.composearkui.ir.IRComponent) -> Boolean
    ): Int = (if (predicate(c)) 1 else 0) + c.children.sumOf { count(it, predicate) }
}

sealed class ConversionResult {
    data class Success(
        val code: String,
        val irJson: String = "",
        val warnings: List<String> = emptyList(),
        val stats: ConversionStats = ConversionStats()
    ) : ConversionResult()

    data class Error(val message: String) : ConversionResult()
}

data class ConversionStats(
    val totalComponents: Int = 0,
    val mappedComponents: Int = 0,
    val heuristicComponents: Int = 0,
    val unknownComponents: Int = 0,
    val stateVars: Int = 0,
    val navRoutes: Int = 0
) {
    val coveragePercent: Int
        get() = if (totalComponents == 0) 100
                else ((mappedComponents.toFloat() / totalComponents) * 100).toInt()
}
