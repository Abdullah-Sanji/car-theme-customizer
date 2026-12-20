package app.songhome.launcher

import java.io.ByteArrayOutputStream

/** Byte fixtures for ISO-BMFF files: top-level boxes only, no real media. */
object Mp4Fixtures {
    fun u32(v: Long): ByteArray = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    fun u64(v: Long): ByteArray = u32(v shr 32) + u32(v and 0xFFFFFFFFL)

    /** A box with a 32-bit size covering header + [payload]. */
    fun box(type: String, payload: ByteArray = ByteArray(0)): ByteArray =
        u32(8L + payload.size) + type.toByteArray(Charsets.ISO_8859_1) + payload

    fun ftyp(): ByteArray = box("ftyp", "isom".toByteArray() + ByteArray(12))

    fun cat(vararg parts: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        parts.forEach { o.write(it) }
        return o.toByteArray()
    }

    /** A structurally complete file (ftyp, moov, mdat holding [payload]) that the box walk accepts. */
    fun intact(payload: ByteArray = "body".toByteArray()): ByteArray =
        cat(ftyp(), box("moov", ByteArray(4)), box("mdat", payload))
}
