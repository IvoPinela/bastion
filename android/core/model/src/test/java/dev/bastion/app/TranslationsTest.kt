package dev.bastion.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Fails when a new text of any module has no Portuguese. */
class TranslationsTest {
    // Unit tests run in the module's folder: core/model.
    private val root = File("../..").canonicalFile
    private val modules = root.walkTopDown()
        .onEnter { it.name != "build" && !it.name.startsWith(".") }
        .filter { it.isDirectory && it.name == "main" && it.parentFile.name == "src" }
        .toList()

    /** Names, brands and words that Portuguese writes the same way. */
    private val same = setOf(
        "share_label", "finance_bill_spotify", "finance_bill_netflix", "finance_word_euribor",
        "finance_total", "login_email", "property_spread", "property_base",
        "property_capital_short", "security_diagram_internet", "security_word_telnet",
        "security_scanners", "detail_email", "works_kind_material", "works_material",
        "works_total", "works_total_value",
    )

    private val placeholder = Regex("""%(\d\$)?[-+#0,.]*\d*[a-zA-Z]""")

    /** Name (and quantity, for plurals) to text. */
    private fun texts(folder: File): Map<String, String> {
        val found = mutableMapOf<String, String>()
        folder.listFiles().orEmpty().filter { it.extension == "xml" }.forEach { file ->
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val entries = document.documentElement.childNodes
            for (i in 0 until entries.length) {
                val entry = entries.item(i) as? Element ?: continue
                if (entry.tagName !in setOf("string", "plurals", "string-array")) continue
                if (entry.getAttribute("translatable") == "false") continue
                val name = entry.getAttribute("name")
                if (entry.tagName == "string") {
                    found[name] = entry.textContent
                } else {
                    val items = entry.getElementsByTagName("item")
                    for (n in 0 until items.length) {
                        val item = items.item(n) as Element
                        val key = item.getAttribute("quantity").ifEmpty { "$n" }
                        found["$name/$key"] = item.textContent
                    }
                }
            }
        }
        return found
    }

    @Test
    fun everyStringHasPortuguese() {
        assertTrue("no modules found under $root", modules.size > 10)
        val problems = mutableListOf<String>()
        for (main in modules) {
            val english = texts(File(main, "res/values"))
            val portuguese = texts(File(main, "res/values-pt"))
            val where = main.parentFile.parentFile.name
            for ((name, text) in english) {
                val translated = portuguese[name]
                when {
                    translated == null -> problems += "$where: $name is missing"
                    placeholder.findAll(text).map { it.value }.sorted().toList() !=
                        placeholder.findAll(translated).map { it.value }.sorted().toList() ->
                        problems += "$where: $name has other placeholders"
                    translated == text && name !in same && Regex("[A-Za-z]{4}") in text ->
                        problems += "$where: $name is still in English"
                }
            }
        }
        assertEquals(emptyList<String>(), problems)
    }

    /** Words passed straight to the screen instead of coming from the resources. */
    @Test
    fun noWordsAreWrittenIntoTheScreens() {
        val call = Regex("""(?:\bText\(\s*|\btext = |contentDescription = )"((?:[^"\\]|\\.)*)"""")
        // Values put into the text, escaped characters, and lines of a settings file.
        val filled = Regex("""\$\{[^}]*(\}|$)|\$\w+|\\u[0-9A-Fa-f]{4}|[A-Z]+_[A-Z_]+=\S*?(\\n|$)""")
        val allowed = setOf("Bastion", "Euribor", "IP", "MAC")
        val problems = modules.flatMap { main ->
            main.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
                call.findAll(file.readText())
                    .map { it.groupValues[1].replace(filled, "").trim() }
                    .filter { Regex("[A-Za-z]{2}") in it && it !in allowed }
                    .map { "${file.name}: $it" }
            }.toList()
        }
        assertEquals(emptyList<String>(), problems)
    }
}
