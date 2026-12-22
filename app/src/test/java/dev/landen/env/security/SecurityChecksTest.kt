package dev.landen.env.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * M12 security checks that run in CI on every build:
 *  - only Home, the share target and system-bound services are reachable from other apps;
 *  - no log line can carry message text.
 */
class SecurityChecksTest {
    private fun file(rel: String) = listOf(rel, "app/$rel").map(::File).first { it.exists() }

    @Test
    fun onlyHomeTheShareTargetAndPermissionGuardedServicesAreExported() {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(file("src/main/AndroidManifest.xml"))
        val ns = "http://schemas.android.com/apk/res/android"
        val open = setOf(".MainActivity", ".share.ShareActivity")
        val problems = ArrayList<String>()
        for (tag in listOf("activity", "service", "receiver", "provider")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as org.w3c.dom.Element
                val name = e.getAttributeNS(ns, "name")
                val exported = e.getAttributeNS(ns, "exported") == "true"
                val permission = e.getAttributeNS(ns, "permission")
                if (exported && name !in open && permission.isBlank()) problems += "$tag $name is exported without a permission"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun noLogLineIncludesMessageText() {
        val risky = Regex("(?i)\\b(text|body|preview|message|messages|title|snippet|content|prompt|output|json|subject|sender|line|query|words|what|where|bring|input|reply)\\b")
        val logCall = Regex("Log\\.[vdiwe]\\(")
        val template = Regex("\\$\\{([^}]*)}|\\$([A-Za-z_][A-Za-z0-9_.]*)")
        val problems = ArrayList<String>()
        file("src/main/java").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                if (!logCall.containsMatchIn(line)) return@forEachIndexed
                template.findAll(line).forEach { m ->
                    val expr = m.groupValues[1].ifEmpty { m.groupValues[2] }
                    val cleaned = expr.replace("javaClass.simpleName", "").replace("packageName", "")
                    if (risky.containsMatchIn(cleaned)) problems += "${f.name}:${i + 1} logs \"$expr\""
                }
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** M14: the only Google access Phone Env asks for is read-only Gmail and Google Tasks, always over HTTPS, and tokens are never logged. */
    @Test
    fun googleAccessStaysNarrow() {
        val scope = Regex("https://www\\.googleapis\\.com/auth/[a-z.]+")
        val found = HashSet<String>()
        val problems = ArrayList<String>()
        file("src/main/java").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                scope.findAll(line).forEach { found += it.value }
                if (Regex("Log\\.[vdiwe]\\(").containsMatchIn(line) && line.contains("token", ignoreCase = true)) problems += "${f.name}:${i + 1} logs a token"
                if (line.contains("\"http://")) problems += "${f.name}:${i + 1} uses plain http"
            }
        }
        assertEquals(setOf("https://www.googleapis.com/auth/gmail.readonly", "https://www.googleapis.com/auth/tasks"), found)
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** M14: Undo can only delete an event that's on one of the five calendars and carries Phone Env's mark. */
    @Test
    fun undoOnlyDeletesPhoneEnvEvents() {
        val src = file("src/main/java/dev/landen/env/ideas/CalendarWriter.kt").readText()
        val delete = src.substringAfter("override fun delete(").substringBefore("private companion object")
        assertTrue(delete.contains("contains(MARK)"))
        assertTrue(delete.contains("CalendarRules.canWrite("))
    }
}
