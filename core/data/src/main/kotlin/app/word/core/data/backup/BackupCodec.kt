package app.word.core.data.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class BackupException(message: String) : Exception(message)

/** JSON (de)serialisation of [BackupFile] and DataStore values. Pure Kotlin. */
object BackupCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(file: BackupFile): String = json.encodeToString(BackupFile.serializer(), file)

    /** Parses a Word backup; throws [BackupException] for other formats or newer versions. */
    fun decode(text: String): BackupFile {
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw BackupException("This file is not valid JSON")
        }
        if (root["format"]?.toString()?.trim('"') != BackupFile.FORMAT) throw BackupException("This is not a Word backup file")
        val version = root["version"]?.toString()?.toIntOrNull() ?: throw BackupException("The backup has no version")
        if (version > BackupFile.CURRENT_VERSION) {
            throw BackupException("This backup was made by a newer version of Word (format $version)")
        }
        return try {
            json.decodeFromString(BackupFile.serializer(), text)
        } catch (e: Exception) {
            throw BackupException("The backup is damaged: ${e.message}")
        }
    }

    /** True if [text] looks like a WordWideWeb web-app backup (see [WebBackup]). */
    fun looksLikeWebBackup(text: String): Boolean = try {
        val root: JsonObject = json.parseToJsonElement(text).jsonObject
        root["format"] == null && root["data"] is JsonObject && (root["data"] as JsonObject).containsKey("highlights")
    } catch (e: Exception) {
        false
    }

    // ----- DataStore values ------------------------------------------------------------------------------------

    fun prefToDto(value: Any): PrefDto? = when (value) {
        is Boolean -> PrefDto("boolean", value.toString())
        is Int -> PrefDto("int", value.toString())
        is Long -> PrefDto("long", value.toString())
        is Float -> PrefDto("float", value.toString())
        is Double -> PrefDto("double", value.toString())
        is String -> PrefDto("string", value)
        is Set<*> -> PrefDto("stringSet", values = value.filterIsInstance<String>().sorted())
        else -> null
    }

    fun dtoToPref(dto: PrefDto): Any? = try {
        when (dto.type) {
            "boolean" -> dto.value.toBooleanStrict()
            "int" -> dto.value.toInt()
            "long" -> dto.value.toLong()
            "float" -> dto.value.toFloat()
            "double" -> dto.value.toDouble()
            "string" -> dto.value
            "stringSet" -> dto.values.toSet()
            else -> null
        }
    } catch (e: NumberFormatException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
