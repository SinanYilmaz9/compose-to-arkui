package com.composearkui.parser

import com.composearkui.ir.*

/**
 * Hand-written recursive descent parser for Jetpack Compose source.
 * Handles real-world patterns without any external parser dependencies.
 */
class ComposeParser {

    fun parse(source: String, fileName: String): IRFile {
        val normalized = source
            .lines()
            .filterNot { it.trim().startsWith("//") }
            .joinToString("\n")

        return IRFile(
            fileName = fileName,
            imports = parseImports(normalized),
            stateDeclarations = parseStateDeclarations(normalized),
            rootComponent = parseRootComponent(normalized),
            navigationRoutes = parseNavRoutes(normalized)
        )
    }

    // ─── Imports ─────────────────────────────────────────────────────────────

    private fun parseImports(src: String): List<String> =
        Regex("""^import\s+(.+)$""", RegexOption.MULTILINE)
            .findAll(src)
            .map { it.groupValues[1].trim() }
            .toList()

    // ─── State declarations ───────────────────────────────────────────────────

    private fun parseStateDeclarations(src: String): List<IRStateBinding> {
        val result = mutableListOf<IRStateBinding>()

        // var x by remember { mutableStateOf(V) }
        Regex("""(?:var|val)\s+(\w+)(?:\s*:\s*\w+)?\s+by\s+remember\s*\{[^}]*mutableStateOf\(([^)]*)\)[^}]*\}""")
            .findAll(src).forEach { m ->
                val init = m.groupValues[2].trim()
                result += IRStateBinding(m.groupValues[1], inferType(init), init, StateKind.REMEMBER_MUTABLE)
            }

        // val x = remember { mutableStateOf(V) }
        Regex("""(?:var|val)\s+(\w+)(?:\s*:\s*\w+)?\s*=\s*remember\s*\{[^}]*mutableStateOf\(([^)]*)\)[^}]*\}""")
            .findAll(src).forEach { m ->
                val name = m.groupValues[1]
                if (result.none { it.name == name }) {
                    val init = m.groupValues[2].trim()
                    result += IRStateBinding(name, inferType(init), init, StateKind.REMEMBER_MUTABLE)
                }
            }

        // val x by viewModel.stateFlow.collectAsState()
        Regex("""(?:var|val)\s+(\w+)(?:\s*:\s*\w+)?\s+by\s+(\w+)\.(\w+)\.collectAsState""")
            .findAll(src).forEach { m ->
                result += IRStateBinding(m.groupValues[1], "Any", "null", StateKind.STATE_FLOW)
            }

        return result
    }

    private fun inferType(v: String): String = when {
        v.toIntOrNull() != null -> "Int"
        v.toDoubleOrNull() != null -> "Double"
        v.trim() == "true" || v.trim() == "false" -> "Boolean"
        v.trim().startsWith("\"") -> "String"
        v.trim().startsWith("listOf") || v.trim().startsWith("emptyList") -> "List"
        else -> "Any"
    }

    // ─── Navigation routes ────────────────────────────────────────────────────

    private fun parseNavRoutes(src: String): List<IRRoute> =
        Regex("""composable\s*\(\s*"([^"]+)"\s*\)""")
            .findAll(src)
            .map { m ->
                val route = m.groupValues[1]
                IRRoute(
                    route = route,
                    composableName = route.split("/", "?").first()
                        .replaceFirstChar { it.uppercase() }
                )
            }.toList()

    // ─── Root component ───────────────────────────────────────────────────────

    private fun parseRootComponent(src: String): IRComponent {
        val composableBody = extractComposableBody(src)
            ?: return IRComponent(ComponentType.UNKNOWN, rawCompose = src.take(200))

        val body = composableBody.trim()

        val layoutRoots = setOf("Box", "Column", "Row", "Scaffold", "Surface",
            "LazyColumn", "LazyRow", "ConstraintLayout", "NavHost")
        val segments = splitTopLevel(body)

        // First pass: prefer known layout roots
        for (segment in segments) {
            val t = segment.trim()
            val name = t.takeWhile { it.isLetterOrDigit() || it == '_' }
            if (name in layoutRoots) {
                val component = parseComponent(t)
                if (component != null) return component
            }
        }

        // Second pass: uppercase composable with a body (has '{')
        for (segment in segments) {
            val t = segment.trim()
            if (t.startsWith("val ") || t.startsWith("var ")) continue
            if (t.startsWith("if ") || t.startsWith("when ")) continue
            if (t.firstOrNull()?.isUpperCase() == true && t.contains('{')) {
                val component = parseComponent(t)
                if (component != null) return component
            }
        }

        // Fallback
        return parseComponent(body.trim())
            ?: IRComponent(ComponentType.UNKNOWN, rawCompose = body.take(200))
    }

    private fun extractComposableBody(src: String): String? {
        val annotIdx = src.indexOf("@Composable")
        if (annotIdx == -1) return src

        // Find the function after @Composable (skip any annotations between)
        val funIdx = src.indexOf("fun ", annotIdx)
        if (funIdx == -1) return null

        // Skip past the parameter list
        val parenOpen = src.indexOf('(', funIdx)
        if (parenOpen == -1) return null
        val parenClose = findMatchingParen(src, parenOpen) ?: return null

        // Find the function body brace (skip return type if present)
        val braceOpen = src.indexOf('{', parenClose)
        if (braceOpen == -1) return null

        val braceClose = findMatchingBrace(src, braceOpen) ?: return null
        return src.substring(braceOpen + 1, braceClose)
    }

    // ─── Component parser ─────────────────────────────────────────────────────

    fun parseComponent(src: String): IRComponent? {
        val trimmed = src.trim()
        if (trimmed.isEmpty()) return null

        // Must start with an uppercase letter (composable function call)
        if (!trimmed.first().isUpperCase()) return null

        val name = extractFunctionName(trimmed) ?: return null
        val type = nameToType(name)

        // Find argument list span
        val parenStart = trimmed.indexOf('(')
        val parenEnd = if (parenStart != -1) findMatchingParen(trimmed, parenStart) else null

        val argsStr = if (parenStart != -1 && parenEnd != null)
            trimmed.substring(parenStart + 1, parenEnd)
        else ""

        // Find trailing lambda span
        val lambdaStart = if (parenEnd != null) {
            val idx = trimmed.indexOf('{', parenEnd)
            if (idx != -1) idx else trimmed.indexOf('{')
        } else trimmed.indexOf('{')

        val lambdaEnd = if (lambdaStart != -1) findMatchingBrace(trimmed, lambdaStart) else null
        val lambdaBody = if (lambdaStart != -1 && lambdaEnd != null)
            trimmed.substring(lambdaStart + 1, lambdaEnd)
        else null

        val props = parseArgs(argsStr)
        val modifiers = parseModifiers(argsStr)
        val events = parseEvents(argsStr, lambdaBody)
        val children = if (lambdaBody != null) parseChildren(lambdaBody) else emptyList()

        return IRComponent(
            type = type,
            props = props,
            modifiers = modifiers,
            children = children,
            eventHandlers = events,
            rawCompose = if (type == ComponentType.UNKNOWN) trimmed.take(150) else null,
            customName = if (type == ComponentType.UNKNOWN) name else null
        )
    }

    private fun extractFunctionName(src: String): String? =
        Regex("""^([A-Z][a-zA-Z0-9]*)""").find(src)?.groupValues?.get(1)

    // ─── Args parser ─────────────────────────────────────────────────────────

    private fun parseArgs(argsStr: String): Map<String, IRValue> {
        val result = mutableMapOf<String, IRValue>()
        if (argsStr.isBlank()) return result

        val skip = setOf("modifier", "onClick", "onValueChange", "onCheckedChange",
            "onDismissRequest", "onConfirm", "onDismiss")

        // Extract label/placeholder from lambda args: label = { Text("Title") }
        Regex("""(\w+)\s*=\s*\{\s*Text\("([^"]+)"\)\s*\}""").findAll(argsStr).forEach { m ->
            result[m.groupValues[1]] = IRValue.StringVal(m.groupValues[2])
        }

        // Named args: key = value  (skip lambdas and modifier)
        Regex("""(\w+)\s*=\s*([^,{}
]+)""").findAll(argsStr).forEach { m ->
            val key = m.groupValues[1].trim()
            val raw = m.groupValues[2].trim().trimEnd(',')
            if (key !in skip && !raw.startsWith("{")) {
                result[key] = parseValue(raw)
            }
        }

        // Positional string arg: Text("Hello")
        if ("text" !in result) {
            Regex("""^\s*"([^"]+)"""").find(argsStr)?.let {
                result["text"] = IRValue.StringVal(it.groupValues[1])
            }
        }

        return result
    }

    private fun parseValue(raw: String): IRValue {
        val v = raw.trim().trimEnd(')', ',')
        if (v.startsWith("\"") && v.endsWith("\"")) return IRValue.StringVal(v.removeSurrounding("\""))
        v.toIntOrNull()?.let { return IRValue.IntVal(it) }
        if (v.endsWith(".dp")) v.removeSuffix(".dp").toFloatOrNull()?.let { return IRValue.DpVal(it) }
        if (v.endsWith(".sp")) v.removeSuffix(".sp").toFloatOrNull()?.let { return IRValue.DpVal(it) }
        v.toFloatOrNull()?.let { return IRValue.FloatVal(it) }
        if (v == "true") return IRValue.BoolVal(true)
        if (v == "false") return IRValue.BoolVal(false)
        return IRValue.ExprVal(v)
    }

    // ─── Modifiers ────────────────────────────────────────────────────────────

    private fun parseModifiers(argsStr: String): List<IRModifier> {
        val result = mutableListOf<IRModifier>()

        // Normalize multiline modifier chains: collapse newlines + whitespace between dots
        val normalized = argsStr.replace(Regex("""\s*\n\s*"""), " ")

        // Find modifier = Modifier.xxx().yyy()... chain
        val modSection = Regex("""modifier\s*=\s*Modifier((?:[\s\n]*\.\w+\([^)]*\))*)""")
            .find(normalized)?.groupValues?.get(1) ?: return result

        Regex("""\.(\w+)\(([^)]*)\)""").findAll(modSection).forEach { m ->
            result += IRModifier(name = m.groupValues[1], rawArgs = m.groupValues[2].trim())
        }
        return result
    }

    // ─── Events ───────────────────────────────────────────────────────────────

    private fun parseEvents(argsStr: String, lambdaBody: String?): List<IREventHandler> {
        val result = mutableListOf<IREventHandler>()

        fun extractLambdaBody(key: String, src: String): String? {
            val idx = src.indexOf("$key = {")
            if (idx == -1) return null
            val braceIdx = src.indexOf('{', idx)
            val endIdx = findMatchingBrace(src, braceIdx) ?: return null
            return src.substring(braceIdx + 1, endIdx).trim()
        }

        extractLambdaBody("onClick", argsStr)?.let {
            result += IREventHandler(EventType.ON_CLICK, it)
        }
        extractLambdaBody("onValueChange", argsStr)?.let {
            result += IREventHandler(EventType.ON_VALUE_CHANGE, it)
        }
        extractLambdaBody("onCheckedChange", argsStr)?.let {
            result += IREventHandler(EventType.ON_VALUE_CHANGE, it)
        }

        // onClick as trailing lambda when no named args: Button { ... }
        if (result.none { it.event == EventType.ON_CLICK } && lambdaBody != null) {
            val firstChildIsComposable = lambdaBody.trim().firstOrNull()?.isUpperCase() == true
            if (!firstChildIsComposable) {
                result += IREventHandler(EventType.ON_CLICK, lambdaBody.trim())
            }
        }

        return result
    }

    // ─── Children ─────────────────────────────────────────────────────────────

    private fun parseChildren(lambdaBody: String): List<IRComponent> {
        val children = mutableListOf<IRComponent>()
        val segments = splitTopLevel(lambdaBody)
        for (seg in segments) {
            val trimmed = seg.trim()
            when {
                trimmed.startsWith("if ") || trimmed.startsWith("if(") ->
                    parseIfBlock(trimmed)?.let { children += it }
                trimmed.startsWith("when ") || trimmed.startsWith("when(") ->
                    parseWhenBlock(trimmed)?.let { children += it }
                trimmed.firstOrNull()?.isUpperCase() == true ->
                    parseComponent(trimmed)?.let { children += it }
            }
        }
        return children
    }

    private fun parseIfBlock(src: String): IRComponent? {
        val condStart = src.indexOf('(')
        if (condStart == -1) return null
        val condEnd = findMatchingParen(src, condStart) ?: return null
        val condition = src.substring(condStart + 1, condEnd).trim()

        val thenBraceStart = src.indexOf('{', condEnd)
        val thenBraceEnd = if (thenBraceStart != -1) findMatchingBrace(src, thenBraceStart) else null
        val thenBody = if (thenBraceStart != -1 && thenBraceEnd != null)
            src.substring(thenBraceStart + 1, thenBraceEnd) else ""

        val elseIdx = if (thenBraceEnd != null) src.indexOf("else", thenBraceEnd) else -1
        val elseBraceStart = if (elseIdx != -1) src.indexOf('{', elseIdx) else -1
        val elseBraceEnd = if (elseBraceStart != -1) findMatchingBrace(src, elseBraceStart) else null
        val elseBody = if (elseBraceStart != -1 && elseBraceEnd != null)
            src.substring(elseBraceStart + 1, elseBraceEnd) else null

        val thenChildren = parseChildren(thenBody)
        val elseChildren = if (elseBody != null) parseChildren(elseBody) else emptyList()

        // Encode else branch as a special marker component at end of children list
        val allChildren = if (elseChildren.isNotEmpty()) {
            thenChildren + IRComponent(
                type = ComponentType.IF_BLOCK,
                props = mapOf("condition" to IRValue.ExprVal("__else__")),
                children = elseChildren,
                rawCompose = "else { ... }"
            )
        } else thenChildren

        return IRComponent(
            type = ComponentType.IF_BLOCK,
            props = mapOf("condition" to IRValue.ExprVal(condition)),
            children = allChildren,
            rawCompose = src
        )
    }

    private fun parseWhenBlock(src: String): IRComponent? {
        val exprStart = src.indexOf('(')
        val exprEnd = if (exprStart != -1) findMatchingParen(src, exprStart) else null
        val expr = if (exprStart != -1 && exprEnd != null)
            src.substring(exprStart + 1, exprEnd).trim() else ""

        val bodyStart = src.indexOf('{', (exprEnd ?: 0))
        val bodyEnd = if (bodyStart != -1) findMatchingBrace(src, bodyStart) else null
        val body = if (bodyStart != -1 && bodyEnd != null)
            src.substring(bodyStart + 1, bodyEnd) else return null

        val branches = mutableListOf<IRComponent>()
        val branchRegex = Regex("""([^
{]+?)\s*->\s*\{""")
        var searchFrom = 0
        while (searchFrom < body.length) {
            val arrowIdx = body.indexOf("->", searchFrom)
            if (arrowIdx == -1) break
            val pattern = body.substring(body.lastIndexOf('\n', arrowIdx).let { if (it == -1) 0 else it + 1 }, arrowIdx).trim()
            val branchBraceStart = body.indexOf('{', arrowIdx)
            val branchBraceEnd = if (branchBraceStart != -1) findMatchingBrace(body, branchBraceStart) else null
            if (branchBraceStart != -1 && branchBraceEnd != null) {
                val branchBody = body.substring(branchBraceStart + 1, branchBraceEnd)
                val branchChildren = parseChildren(branchBody)
                if (branchChildren.isNotEmpty()) {
                    branches += IRComponent(
                        type = ComponentType.IF_BLOCK,
                        props = mapOf("condition" to IRValue.ExprVal(pattern)),
                        children = branchChildren,
                        rawCompose = "$pattern -> { ... }"
                    )
                }
                searchFrom = branchBraceEnd + 1
            } else break
        }

        return IRComponent(
            type = ComponentType.WHEN_BLOCK,
            props = mapOf("expr" to IRValue.ExprVal(expr)),
            children = branches,
            rawCompose = src
        )
    }

    /**
     * Splits a lambda body into top-level composable call segments.
     * Keeps each complete call (with its args and trailing lambda) as one segment.
     * e.g. "Column(...) {\n  Text(...)\n}\nSpacer(...)" → ["Column(...){...}", "Spacer(...)"]
     */
    private fun splitTopLevel(src: String): List<String> {
        val result = mutableListOf<String>()
        var i = 0

        while (i < src.length) {
            while (i < src.length && src[i].isWhitespace()) i++
            if (i >= src.length) break

            val start = i
            val wordStart = i
            while (i < src.length && (src[i].isLetterOrDigit() || src[i] == '_')) i++
            val word = src.substring(wordStart, i)

            when {
                word == "if" -> {
                    while (i < src.length && src[i].isWhitespace()) i++
                    if (i < src.length && src[i] == '(') findMatchingParen(src, i)?.let { i = it + 1 }
                    while (i < src.length && src[i].isWhitespace()) i++
                    if (i < src.length && src[i] == '{') findMatchingBrace(src, i)?.let { i = it + 1 }
                    val afterThen = i
                    while (i < src.length && (src[i] == ' ' || src[i] == '\n' || src[i] == '\r' || src[i] == '\t')) i++
                    if (i + 4 <= src.length && src.substring(i, i + 4) == "else") {
                        i += 4
                        while (i < src.length && src[i].isWhitespace()) i++
                        if (i < src.length && src[i] == '{') findMatchingBrace(src, i)?.let { i = it + 1 }
                    } else { i = afterThen }
                    result += src.substring(start, i).trim()
                }
                word == "when" -> {
                    while (i < src.length && src[i].isWhitespace()) i++
                    if (i < src.length && src[i] == '(') findMatchingParen(src, i)?.let { i = it + 1 }
                    while (i < src.length && src[i].isWhitespace()) i++
                    if (i < src.length && src[i] == '{') findMatchingBrace(src, i)?.let { i = it + 1 }
                    result += src.substring(start, i).trim()
                }
                word.firstOrNull()?.isUpperCase() == true -> {
                    while (i < src.length && src[i] == ' ') i++
                    if (i < src.length && src[i] == '(') findMatchingParen(src, i)?.let { i = it + 1 }
                    while (i < src.length && (src[i] == ' ' || src[i] == '\n' || src[i] == '\r' || src[i] == '\t')) i++
                    if (i < src.length && src[i] == '{') findMatchingBrace(src, i)?.let { i = it + 1 }
                    result += src.substring(start, i).trim()
                }
                else -> { while (i < src.length && src[i] != '\n') i++ }
            }
        }

        return result.filter { it.isNotBlank() }
    }

    // ─── Brace/paren matching ─────────────────────────────────────────────────

    private fun findMatchingBrace(src: String, openIdx: Int): Int? {
        var depth = 0
        var inString = false
        for (i in openIdx until src.length) {
            val c = src[i]
            if (c == '"' && (i == 0 || src[i-1] != '\\')) inString = !inString
            if (inString) continue
            when (c) {
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i }
            }
        }
        return null
    }

    private fun findMatchingParen(src: String, openIdx: Int): Int? {
        var depth = 0
        var inString = false
        for (i in openIdx until src.length) {
            val c = src[i]
            if (c == '"' && (i == 0 || src[i-1] != '\\')) inString = !inString
            if (inString) continue
            when (c) {
                '(' -> depth++
                ')' -> { depth--; if (depth == 0) return i }
            }
        }
        return null
    }

    // ─── Type mapping ─────────────────────────────────────────────────────────

    private fun nameToType(name: String): ComponentType = when (name) {
        "Column" -> ComponentType.COLUMN
        "Row" -> ComponentType.ROW
        "Box" -> ComponentType.BOX
        "Spacer" -> ComponentType.SPACER
        "Scaffold" -> ComponentType.SCAFFOLD
        "Surface" -> ComponentType.SURFACE
        "Text" -> ComponentType.TEXT
        "Button", "TextButton", "IconButton",
        "OutlinedButton", "ElevatedButton",
        "FilledTonalButton", "FloatingActionButton",
        "ExtendedFloatingActionButton" -> ComponentType.BUTTON
        "Image" -> ComponentType.IMAGE
        "Icon" -> ComponentType.ICON
        "Divider", "HorizontalDivider", "VerticalDivider" -> ComponentType.DIVIDER
        "TextField", "BasicTextField" -> ComponentType.TEXT_FIELD
        "OutlinedTextField" -> ComponentType.OUTLINED_TEXT_FIELD
        "Checkbox" -> ComponentType.CHECKBOX
        "Switch" -> ComponentType.SWITCH
        "Slider" -> ComponentType.SLIDER
        "RadioButton" -> ComponentType.RADIO_BUTTON
        "NavHost" -> ComponentType.NAV_HOST
        "TopAppBar", "CenterAlignedTopAppBar",
        "MediumTopAppBar", "LargeTopAppBar" -> ComponentType.TOP_APP_BAR
        "NavigationBar", "BottomNavigation" -> ComponentType.BOTTOM_NAV_BAR
        "NavigationBarItem", "BottomNavigationItem" -> ComponentType.BOTTOM_NAV_ITEM
        "LazyColumn" -> ComponentType.LAZY_COLUMN
        "LazyRow" -> ComponentType.LAZY_ROW
        "LazyVerticalGrid" -> ComponentType.LAZY_VERTICAL_GRID
        "AlertDialog" -> ComponentType.ALERT_DIALOG
        "ModalBottomSheet" -> ComponentType.BOTTOM_SHEET
        "Card", "ElevatedCard", "OutlinedCard" -> ComponentType.CARD
        "CircularProgressIndicator" -> ComponentType.CIRCULAR_PROGRESS
        "LinearProgressIndicator" -> ComponentType.LINEAR_PROGRESS
        else -> ComponentType.UNKNOWN
    }
}