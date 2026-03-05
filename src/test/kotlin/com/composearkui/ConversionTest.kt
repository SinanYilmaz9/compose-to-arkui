package com.composearkui

import com.composearkui.mappings.MappingRegistry
import com.composearkui.parser.ComposeParser
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConversionTest {

    private val registry = MappingRegistry()
    private val parser = ComposeParser()
    private val converter = Converter()

    private val counterScreen = """
        @Composable
        fun CounterScreen() {
            var count by remember { mutableStateOf(0) }
            Column(modifier = Modifier.fillMaxSize()) {
                Text(text = count.toString(), fontSize = 48.sp)
                Row {
                    Button(onClick = { count-- }) { Text("-") }
                    Button(onClick = { count++ }) { Text("+") }
                }
            }
        }
    """.trimIndent()

    private val loginScreen = """
        @Composable
        fun LoginScreen(navController: NavController) {
            var username by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Text(text = "Login", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = username, onValueChange = { username = it })
                Button(onClick = { navController.navigate("home") }) { Text("Login") }
            }
        }
    """.trimIndent()

    private val settingsScreen = """
        @Composable
        fun SettingsScreen() {
            var darkMode by remember { mutableStateOf(false) }
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Text(text = "Settings", fontSize = 20.sp)
                Switch(checked = darkMode, onCheckedChange = { darkMode = it })
            }
        }
    """.trimIndent()

    // ─── Registry tests ───────────────────────────────────────────────────────

    @Test fun `registry loads Column mapping`() {
        val m = registry.findComponent("Column")
        assertTrue(m != null)
        assertEquals("Column", m!!.arkuiName)
        assertTrue(m.wrapChildren)
    }

    @Test fun `registry loads padding modifier`() {
        assertTrue(registry.findModifier("padding") != null)
    }

    @Test fun `heuristic matches CustomCard to Card`() {
        val m = registry.findComponent("CustomCard")
        assertTrue(m != null)
        assertTrue(m!!.notes?.contains("Heuristic") == true)
    }

    @Test fun `heuristic matches ProfileButton to Button`() {
        assertEquals("Button", registry.findComponent("ProfileButton")!!.arkuiName)
    }

    @Test fun `truly unknown returns null`() {
        assertTrue(registry.findComponent("Xyz123Blorp") == null)
    }

    // ─── Parser tests ─────────────────────────────────────────────────────────

    @Test fun `parser finds count state`() {
        val ir = parser.parse(counterScreen, "Counter.kt")
        assertTrue(ir.stateDeclarations.any { it.name == "count" })
    }

    @Test fun `parser finds multiple state vars`() {
        val ir = parser.parse(loginScreen, "Login.kt")
        assertTrue(ir.stateDeclarations.any { it.name == "username" })
        assertTrue(ir.stateDeclarations.any { it.name == "password" })
    }

    // ─── Conversion tests ─────────────────────────────────────────────────────

    @Test fun `counter screen converts successfully`() {
        val result = converter.convert(counterScreen, "CounterScreen.kt")
        assertTrue(result is ConversionResult.Success)
        val code = (result as ConversionResult.Success).code
        assertContains(code, "@State count")
        assertContains(code, "struct CounterScreen")
        assertContains(code, "build()")
        println("✅ Counter:\n$code")
    }

    @Test fun `login screen has state and struct`() {
        val result = converter.convert(loginScreen, "LoginScreen.kt") as ConversionResult.Success
        assertContains(result.code, "struct LoginScreen")
        assertContains(result.code, "@State username")
        println("✅ Login:\n${result.code}")
    }

    @Test fun `settings screen has switch state`() {
        val result = converter.convert(settingsScreen, "SettingsScreen.kt") as ConversionResult.Success
        assertContains(result.code, "@State darkMode")
        println("✅ Settings:\n${result.code}")
    }

    @Test fun `stats are populated`() {
        val result = converter.convert(counterScreen, "CounterScreen.kt") as ConversionResult.Success
        assertTrue(result.stats.stateVars > 0)
        println("✅ Stats: ${result.stats}")
    }

    @Test fun `all screens produce non-empty output`() {
        listOf("Counter.kt" to counterScreen, "Login.kt" to loginScreen, "Settings.kt" to settingsScreen)
            .forEach { (name, src) ->
                val r = converter.convert(src, name) as ConversionResult.Success
                assertTrue(r.code.lines().size > 5)
                println("✅ $name → ${r.code.lines().size} lines (${r.stats.coveragePercent}% coverage)")
            }
    }
}
