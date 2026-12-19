package app.songhome.launcher.safety

import android.content.Context
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Written by two processes (UI records CRASH, :guard records FREEZE). Writers are serialized
 * in-process by [processLock] and across processes by an exclusive FileChannel lock on `<name>.lock`.
 */
open class SafetyLog(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SafetyEvent.serializer())

    /** Never throws: it may run inside a dying process. */
    open fun record(e: SafetyEvent) {
        try {
            locked { write((events() + e).takeLast(MAX_EVENTS)) }
        } catch (t: Throwable) {
            // ignore
        }
    }

    /** Never throws: any read problem gives an empty list. */
    fun events(): List<SafetyEvent> = try {
        if (file.isFile) json.decodeFromString(serializer, file.readText()) else emptyList()
    } catch (t: Throwable) {
        emptyList()
    }

    fun clear() {
        try {
            locked { file.delete() }
        } catch (t: Throwable) {
            // ignore
        }
    }

    private fun <T> locked(block: () -> T): T = synchronized(processLock) {
        var raf: RandomAccessFile? = null
        var lock: java.nio.channels.FileLock? = null
        try {
            file.absoluteFile.parentFile?.mkdirs()
            raf = RandomAccessFile(File(file.absoluteFile.parentFile, file.name + ".lock"), "rw")
            lock = raf.channel.lock()
        } catch (t: Throwable) {
            // could not lock: proceed unlocked rather than lose the event
        }
        try {
            block()
        } finally {
            try { lock?.release() } catch (t: Throwable) { }
            try { raf?.close() } catch (t: Throwable) { }
        }
    }

    private fun write(list: List<SafetyEvent>) {
        val dir = file.absoluteFile.parentFile ?: return
        dir.mkdirs()
        val tmp = File.createTempFile(file.name + ".", ".tmp", dir)
        try {
            FileOutputStream(tmp).use {
                it.write(json.encodeToString(serializer, list).toByteArray())
                it.fd.sync()
            }
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            tmp.delete() // no-op if the move succeeded
        }
    }

    companion object {
        const val MAX_EVENTS = 20
        const val FILE_NAME = "safety.json"

        /**
         * The one log file shared by the UI and :guard processes. `filesDir` may touch the disk:
         * call off the main thread (or from a dying process).
         */
        fun forContext(ctx: Context): SafetyLog = SafetyLog(File(ctx.filesDir, FILE_NAME))
        private val processLock = Any()
    }
}
