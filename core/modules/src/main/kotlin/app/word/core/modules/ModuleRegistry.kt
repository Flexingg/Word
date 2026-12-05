package app.word.core.modules

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private class RegistryFile(val modules: List<ModuleInfo> = emptyList())

/** The list of installed modules, kept as one small JSON file next to the module databases. */
class ModuleRegistry(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun load(): List<ModuleInfo> = runCatching {
        if (file.isFile) json.decodeFromString<RegistryFile>(file.readText()).modules else emptyList()
    }.getOrDefault(emptyList())

    /** Writes through a temporary file so a crash never leaves half a registry. */
    fun save(modules: List<ModuleInfo>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(RegistryFile(modules)))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
