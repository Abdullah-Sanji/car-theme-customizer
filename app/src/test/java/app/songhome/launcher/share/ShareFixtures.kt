package app.songhome.launcher.share

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Builds theme and backup zips for the import tests (any names, no allowlist). */
object ShareFixtures {
    fun manifest(format: String = ShareManifest.FORMAT_THEME, version: Int? = 1, name: String = "Test"): ByteArray =
        (
            "{\"format\":\"$format\"" + (if (version != null) ",\"formatVersion\":$version" else "") +
                ",\"appVersion\":\"0.8.1\",\"appVersionCode\":10,\"created\":\"2026-12-21T08:05:00Z\",\"name\":\"$name\"}"
            ).toByteArray()

    fun zip(out: File, entries: List<Pair<String, ByteArray>>): File {
        out.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(out)).use { z ->
            for ((n, b) in entries) {
                z.putNextEntry(ZipEntry(n))
                z.write(b)
                z.closeEntry()
            }
        }
        return out
    }

    /** One entry of [size] zero bytes, streamed (never held in memory), deflated as hard as it goes. */
    fun zipWithZeros(out: File, before: List<Pair<String, ByteArray>>, name: String, size: Long): File {
        ZipOutputStream(FileOutputStream(out).buffered(1 shl 16)).use { z ->
            for ((n, b) in before) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
            z.setLevel(Deflater.BEST_SPEED)
            z.putNextEntry(ZipEntry(name))
            val buf = ByteArray(1 shl 20)
            var left = size
            while (left > 0) {
                val n = minOf(left, buf.size.toLong()).toInt()
                z.write(buf, 0, n)
                left -= n
            }
            z.closeEntry()
        }
        return out
    }

    /** Writes the zip by hand so one name can appear twice (ZipOutputStream refuses duplicates). Stored entries. */
    fun zipRaw(out: File, entries: List<Pair<String, ByteArray>>): File {
        val body = ByteArrayOutputStream()
        val cen = ByteArrayOutputStream()
        fun le16(o: ByteArrayOutputStream, v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF) }
        fun le32(o: ByteArrayOutputStream, v: Long) { for (i in 0 until 4) o.write(((v shr (8 * i)) and 0xFF).toInt()) }
        for ((n, b) in entries) {
            val crc = java.util.zip.CRC32().apply { update(b) }.value
            val name = n.toByteArray()
            val offset = body.size().toLong()
            le32(body, 0x04034b50); le16(body, 10); le16(body, 0); le16(body, 0); le16(body, 0); le16(body, 0)
            le32(body, crc); le32(body, b.size.toLong()); le32(body, b.size.toLong()); le16(body, name.size); le16(body, 0)
            body.write(name); body.write(b)
            le32(cen, 0x02014b50); le16(cen, 20); le16(cen, 10); le16(cen, 0); le16(cen, 0); le16(cen, 0); le16(cen, 0)
            le32(cen, crc); le32(cen, b.size.toLong()); le32(cen, b.size.toLong()); le16(cen, name.size); le16(cen, 0); le16(cen, 0)
            le16(cen, 0); le16(cen, 0); le32(cen, 0); le32(cen, offset)
            cen.write(name)
        }
        val all = ByteArrayOutputStream()
        all.write(body.toByteArray())
        val cenOffset = body.size().toLong()
        all.write(cen.toByteArray())
        le32(all, 0x06054b50); le16(all, 0); le16(all, 0); le16(all, entries.size); le16(all, entries.size)
        le32(all, cen.size().toLong()); le32(all, cenOffset); le16(all, 0)
        out.writeBytes(all.toByteArray())
        return out
    }

    /** Overwrites the uncompressed size of every central-directory record with [declared]. */
    fun lieAboutSizes(f: File, declared: Long) {
        val b = f.readBytes()
        var i = 0
        while (i < b.size - 4) {
            if (b[i] == 0x50.toByte() && b[i + 1] == 0x4b.toByte() && b[i + 2] == 0x01.toByte() && b[i + 3] == 0x02.toByte()) {
                for (k in 0 until 4) b[i + 24 + k] = ((declared shr (8 * k)) and 0xFF).toByte()
            }
            i++
        }
        f.writeBytes(b)
    }

    const val PAGE1_LANDSCAPE = """{"cards":[{"id":"c1","type":"CLOCK","col":0,"row":0,"w":2,"h":2}],"dock":["a.b/.C"]}"""
    const val PAGE1_PORTRAIT = """{"cards":[{"id":"c1","type":"CLOCK","col":0,"row":0,"w":2,"h":2}],"dock":["a.b/.C"]}"""
}
