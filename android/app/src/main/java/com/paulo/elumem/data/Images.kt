package com.paulo.elumem.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Copies shared/picked images into app storage in a form the server accepts (png, jpeg, gif, webp). */
internal object Images {
    private const val MAX_SIDE = 2048
    private const val RAW_PNG_MAX = 2L * 1024 * 1024

    /** The most bytes copied from one shared image before it is given up (a phone photo is far less). */
    private const val RAW_MAX = 64L * 1024 * 1024

    /** Copies at most [max] bytes; false (and the rest unread) if the input is longer. */
    private fun copyAtMost(input: InputStream, out: OutputStream, max: Long): Boolean {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return true
            total += n
            if (total > max) return false
            out.write(buf, 0, n)
        }
    }

    enum class Kind(val ext: String) { PNG("png"), JPEG("jpg"), GIF("gif"), WEBP("webp") }

    /** The kind by magic bytes, as the server detects it; null for anything else (HEIC, AVIF, BMP...). */
    fun sniff(head: ByteArray): Kind? = when {
        head.size >= 4 && head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() && head[3] == 'G'.code.toByte() -> Kind.PNG
        head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> Kind.JPEG
        head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "GIF8" -> Kind.GIF
        head.size >= 12 && String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> Kind.WEBP
        else -> null
    }

    /**
     * Copies [uri] to [dir]/[n].<ext>. GIFs and small PNGs (screenshots) go as they are; everything else is
     * decoded (EXIF orientation applied), downscaled to 2048 px and re-encoded as JPEG (which also drops EXIF
     * location), or PNG when it has transparency. Null if the image can't be read.
     */
    fun copy(ctx: Context, uri: Uri, dir: File, n: Int): File? = try {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        dir.mkdirs()
        val raw = File(dir, "$n.in")
        val whole = ctx.contentResolver.openInputStream(uri)?.use { input -> raw.outputStream().use { copyAtMost(input, it, RAW_MAX) } } ?: return null
        if (!whole) {
            raw.delete()
            return null
        }
        normalize(raw, dir, n).also { if (it != raw) raw.delete() }
    } catch (e: Exception) {
        Log.w("Elumem", "image not copied: $uri", e)
        null
    }

    private fun normalize(raw: File, dir: File, n: Int): File? {
        val head = ByteArray(12).also { b -> raw.inputStream().use { it.read(b) } }
        val kind = sniff(head)
        if (kind == Kind.GIF || (kind == Kind.PNG && raw.length() <= RAW_PNG_MAX && fits(raw))) {
            return File(dir, "$n.${kind.ext}").also { raw.renameTo(it) }
        }
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(raw)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = max(info.size.width, info.size.height)
            if (big > MAX_SIDE) {
                val k = MAX_SIDE.toFloat() / big
                decoder.setTargetSize((info.size.width * k).roundToInt().coerceAtLeast(1), (info.size.height * k).roundToInt().coerceAtLeast(1))
            }
        }
        val png = bitmap.hasAlpha()
        val out = File(dir, "$n.${if (png) "png" else "jpg"}")
        out.outputStream().use { bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        return out
    }

    private fun fits(png: File): Boolean = runCatching {
        // IHDR: width and height are big-endian ints at bytes 16..23
        val b = ByteArray(24)
        png.inputStream().use { it.read(b) }
        fun int(at: Int) = (b[at].toInt() and 0xFF shl 24) or (b[at + 1].toInt() and 0xFF shl 16) or (b[at + 2].toInt() and 0xFF shl 8) or (b[at + 3].toInt() and 0xFF)
        max(int(16), int(20)) <= MAX_SIDE
    }.getOrDefault(false)
}
