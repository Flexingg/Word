package app.word.core.modules.sword

import app.word.core.modules.ImportException

/** A parsed a `mods.d/` `.conf` file: the first section's keys (names case-insensitive; repeated keys keep every value). */
class SwordConf(val moduleName: String, private val values: Map<String, List<String>>) {
    fun get(key: String): String? = values[key.lowercase()]?.firstOrNull()
    fun has(key: String): Boolean = values.containsKey(key.lowercase())

    val driver: String get() = get("ModDrv").orEmpty()
    val dataPath: String get() = get("DataPath").orEmpty()
    val compressType: String get() = get("CompressType").orEmpty().uppercase()
    val blockType: String get() = get("BlockType").orEmpty().uppercase()
    val versification: String get() = get("Versification") ?: "KJV"
    val sourceType: String get() = get("SourceType").orEmpty().uppercase()
    val description: String get() = get("Description").orEmpty()
    val lang: String get() = get("Lang").orEmpty()
    val encoding: String get() = get("Encoding").orEmpty()

    /** True for modules that need an unlock key (a `CipherKey` entry, filled in or not). */
    val isEncrypted: Boolean get() = has("CipherKey")

    /** About, license and copyright lines in readable form. */
    fun aboutText(): String {
        val parts = ArrayList<String>()
        get("About")?.let { parts += rtfToText(it) }
        get("DistributionLicense")?.let { parts += "License: $it" }
        get("Copyright")?.let { parts += "Copyright: $it" }
        get("ShortCopyright")?.takeIf { get("Copyright") == null }?.let { parts += "Copyright: $it" }
        get("CopyrightHolder")?.let { parts += "Holder: $it" }
        get("DistributionNotes")?.let { parts += rtfToText(it) }
        return parts.joinToString("\n\n").trim()
    }

    companion object {
        fun parse(text: String): SwordConf {
            var name: String? = null
            val values = LinkedHashMap<String, MutableList<String>>()
            val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            var i = 0
            while (i < lines.size) {
                var line = lines[i++]
                if (line.startsWith("﻿")) line = line.substring(1)
                val t = line.trim()
                if (t.isEmpty() || t.startsWith("#")) continue
                if (t.startsWith("[") && t.endsWith("]")) {
                    if (name != null) break // only the first module of a file
                    name = t.substring(1, t.length - 1)
                    continue
                }
                val eq = t.indexOf('=')
                if (eq <= 0 || name == null) continue
                val key = t.substring(0, eq).trim().lowercase()
                val value = StringBuilder(t.substring(eq + 1).trim())
                // A trailing backslash continues the value on the next line (kept as a newline).
                while (value.endsWith("\\") && i < lines.size) {
                    value.setLength(value.length - 1)
                    value.append('\n').append(lines[i++].trim())
                }
                values.getOrPut(key) { ArrayList() }.add(value.toString())
            }
            return SwordConf(name ?: throw ImportException("This module's .conf file has no [name] section."), values)
        }

        /** Decodes the RTF-like escapes SWORD About texts use (\par, 舒?, \qc and friends). */
        fun rtfToText(s: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c != '\\') { sb.append(c); i++; continue }
                val rest = s.substring(i + 1)
                val word = Regex("^[a-zA-Z]+").find(rest)?.value
                when {
                    rest.startsWith("\\") -> { sb.append('\\'); i += 2 }
                    word == "par" || word == "pard" -> { sb.append('\n'); i += 1 + word.length; if (s.getOrNull(i) == ' ') i++ }
                    word == "u" -> {
                        val m = Regex("^u(-?\\d+)\\??").find(rest)
                        if (m != null) {
                            val code = m.groupValues[1].toInt().let { if (it < 0) it + 65536 else it }
                            sb.append(code.toChar())
                            i += 1 + m.value.length
                        } else i += 2
                    }
                    word != null -> { i += 1 + word.length; if (s.getOrNull(i) == ' ') i++ }
                    rest.startsWith("\n") -> { sb.append('\n'); i += 2 }
                    else -> i++
                }
            }
            return sb.toString().lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
        }
    }
}
