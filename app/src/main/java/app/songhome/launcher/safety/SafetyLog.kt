package app.songhome.launcher.safety

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class SafetyLog(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SafetyEvent.serializer())

    /** Never throws: it may run inside a dying process. */
    fun record(e: SafetyEvent) {
        try {
            write((events() + e).takeLast(MAX_EVENTS))
        } catch (t: Throwable) {
            // ignore
        }
    }

    /** Never throws: any read problem gives an empty list. */
    fun events(): List<SafetyEvent> = try {
        if (file.isFile) json.decodeFromString(serializer, file.readText()) else emptyList()
    } catch (t: Exception) {
        emptyList()
    }

    fun clear() {
        try {
            file.delete()
        } catch (t: Exception) {
            // ignore
        }
    }

    private fun write(list: List<SafetyEvent>) {
        val dir = file.absoluteFile.parentFile ?: return
        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        FileOutputStream(tmp).use {
            it.write(json.encodeToString(serializer, list).toByteArray())
            it.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val MAX_EVENTS = 20
    }
}
