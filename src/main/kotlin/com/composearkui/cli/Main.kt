package com.composearkui.cli

import com.composearkui.Converter
import com.composearkui.ConversionResult
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.*
import com.github.ajalt.clikt.parameters.types.file
import kotlinx.coroutines.*
import java.io.File

fun main(args: Array<String>) = ComposeArkUICli()
    .subcommands(ConvertCommand(), ConvertDirCommand())
    .main(args)

class ComposeArkUICli : CliktCommand(
    name = "compose-arkui",
    help = """
    ╔══════════════════════════════════════════╗
    ║   compose-to-arkui  v0.2.0               ║
    ║   Jetpack Compose → HarmonyOS ArkUI      ║
    ║   No API keys. Fully offline.            ║
    ╚══════════════════════════════════════════╝

    Convert Jetpack Compose .kt files to HarmonyOS Next ArkUI (.ets).
    Uses recursive descent parsing + YAML mappings + heuristic fallback.
    """.trimIndent()
) {
    override fun run() = Unit
}

class ConvertCommand : CliktCommand(
    name = "convert",
    help = "Convert a single Compose .kt file to ArkUI .ets"
) {
    private val input by argument(help = "Input .kt Compose file")
        .file(mustExist = true, canBeDir = false)

    private val output by option("-o", "--output", help = "Output .ets file path")
        .file()

    private val showIr by option("--show-ir", help = "Print IR JSON to stderr for debugging")
        .flag()

    private val quiet by option("-q", "--quiet", help = "Only print errors")
        .flag()

    override fun run() {
        if (!quiet) echo("⚙️  Parsing  ${input.name} ...")

        val converter = Converter()
        val source = input.readText()

        when (val result = converter.convert(source, input.nameWithoutExtension)) {
            is ConversionResult.Success -> {
                val outFile = output ?: File(input.parent, "${input.nameWithoutExtension}.ets")
                outFile.parentFile?.mkdirs()  // create output dir if not exists
                outFile.writeText(result.code)

                if (!quiet) {
                    val s = result.stats
                    echo("✅ Done → ${outFile.absolutePath}")
                    echo("")
                    echo("   📊 Components : ${s.mappedComponents}/${s.totalComponents} mapped (${s.coveragePercent}% coverage)")
                    if (s.heuristicComponents > 0)
                        echo("   🔮 Heuristic  : ${s.heuristicComponents} component(s) via name-matching")
                    if (s.unknownComponents > 0)
                        echo("   ⚠️  Unknown    : ${s.unknownComponents} component(s) → TODO comments in output")
                    if (s.stateVars > 0)
                        echo("   💾 State vars : ${s.stateVars}")
                    if (s.navRoutes > 0)
                        echo("   🗺️  Nav routes : ${s.navRoutes}")
                }

                result.warnings.forEach { echo("   ⚠️  $it") }

                if (showIr) {
                    System.err.println("\n--- IR (Intermediate Representation) ---")
                    System.err.println(result.irJson)
                }
            }

            is ConversionResult.Error -> {
                echo("❌ ${result.message}", err = true)
            }
        }
    }
}

class ConvertDirCommand : CliktCommand(
    name = "convert-dir",
    help = "Convert all Compose .kt files in a directory"
) {
    private val inputDir by argument(help = "Directory with .kt Compose files")
        .file(mustExist = true, canBeDir = true)

    private val outputDir by option("-o", "--output", help = "Output directory (default: <input>/arkui_out)")
        .file()

    private val recursive by option("-r", "--recursive", help = "Recurse into subdirectories")
        .flag()

    private val parallel by option("-p", "--parallel", help = "Convert files in parallel")
        .flag()

    override fun run() = runBlocking {
        val outDir = (outputDir ?: File(inputDir, "arkui_out")).also { it.mkdirs() }

        val ktFiles = if (recursive)
            inputDir.walkTopDown().filter { it.extension == "kt" }.toList()
        else
            inputDir.listFiles { f -> f.extension == "kt" }?.toList() ?: emptyList()

        if (ktFiles.isEmpty()) {
            echo("No .kt files found in ${inputDir.absolutePath}")
            return@runBlocking
        }

        echo("🔍 Found ${ktFiles.size} file(s) | output → ${outDir.absolutePath}")
        echo("")

        val converter = Converter()
        var success = 0; var failed = 0
        var totalMapped = 0; var totalComponents = 0

        val work: suspend (File) -> Unit = { file ->
            val result = converter.convert(file.readText(), file.nameWithoutExtension)
            when (result) {
                is ConversionResult.Success -> {
                    val outFile = File(outDir, "${file.nameWithoutExtension}.ets")
                    outFile.writeText(result.code)
                    val s = result.stats
                    echo("  ✅ ${file.name} → ${outFile.name}  [${s.coveragePercent}% coverage]")
                    result.warnings.forEach { echo("     ⚠️  $it") }
                    synchronized(converter) {
                        success++
                        totalMapped += s.mappedComponents
                        totalComponents += s.totalComponents
                    }
                }
                is ConversionResult.Error -> {
                    echo("  ❌ ${file.name}: ${result.message}", err = true)
                    synchronized(converter) { failed++ }
                }
            }
        }

        if (parallel) {
            ktFiles.map { file -> async { work(file) } }.awaitAll()
        } else {
            ktFiles.forEach { work(it) }
        }

        val overallCoverage = if (totalComponents > 0)
            ((totalMapped.toFloat() / totalComponents) * 100).toInt() else 100

        echo("")
        echo("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━")
        echo("✅ $success converted   ❌ $failed failed")
        echo("📊 Overall coverage: $overallCoverage%")
        echo("📁 Output: ${outDir.absolutePath}")
    }
}