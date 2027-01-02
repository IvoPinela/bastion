package dev.bastion.app

import dev.bastion.app.data.demoText
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class DemoTextTest {
    private val portugal = Locale.forLanguageTag("pt-PT")

    // Same in both languages.
    private val same = setOf("Router")

    @Test
    fun everyDemoWordHasPortuguese() {
        val used = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { Regex("""demoText\("([^"]+)"\)""").findAll(it.readText()) }
            .map { it.groupValues[1] }.toSet()
        val missing = used.filter { demoText(it, portugal) == it && it !in same }
        assertEquals(emptyList<String>(), missing)
        assertEquals("Cozinha", demoText("Kitchen", portugal))
        assertEquals("Kitchen", demoText("Kitchen", Locale.UK))
    }
}
