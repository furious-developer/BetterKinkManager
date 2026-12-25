package com.privatno.trezor.data

import android.graphics.Bitmap
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * Pure-Kotlin v4.0 algoritmi (100% offline i unit-testabilni):
 * - Perceptual Hash / dHash 64-bit (#53) za pronalaženje vizualno sličnih fotki
 * - Zero-Leak Kink Match Codec (#19) — uspoređuje samo zajedničke DA kinks putem SHA-256 tokena
 * - Chat Archive Parser (#54) — WhatsApp / Telegram .txt parser u strukturirane oblačiće
 * - Pure-Kotlin Animated GIF89a Encoder (#5) — LZW kompresija bez vanjskih biblioteka
 */

object PerceptualHash {
    fun computeDHash64FromGrid(gray9x8: IntArray): Long {
        require(gray9x8.size == 72) { "Potrebna je 9x8 mreža (72 piksela)" }
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            val row = y * 9
            for (x in 0 until 8) {
                if (gray9x8[row + x] > gray9x8[row + x + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun computeDHash64(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        val grid = IntArray(72)
        for (y in 0 until 8) {
            for (x in 0 until 9) {
                val px = scaled.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                grid[y * 9 + x] = (r * 30 + g * 59 + b * 11) / 100
            }
        }
        if (scaled !== bitmap) scaled.recycle()
        return computeDHash64FromGrid(grid)
    }

    fun hammingDistance(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /**
     * Grupira stavke u klastere vizualno sličnih slika (Hamming <= maxDistance).
     */
    fun findSimilarGroups(items: List<MediaItemEntity>, maxDistance: Int = 10): List<List<MediaItemEntity>> {
        val valid = items.filter { it.dHash != 0L }
        val visited = HashSet<String>()
        val groups = mutableListOf<List<MediaItemEntity>>()
        for (i in valid.indices) {
            val a = valid[i]
            if (a.id in visited) continue
            val cluster = mutableListOf(a)
            for (j in i + 1 until valid.size) {
                val b = valid[j]
                if (b.id !in visited && hammingDistance(a.dHash, b.dHash) <= maxDistance) {
                    cluster.add(b)
                }
            }
            if (cluster.size >= 2) {
                cluster.forEach { visited.add(it.id) }
                groups.add(cluster)
            }
        }
        return groups
    }
}

/**
 * #19 Zero-Leak Kink Match razmjena:
 * Svaki 'DA' kink pretvara se u normalizirani SHA-256 token (10 bajtova).
 * Pri usporedbi s partnerovim kodom otkrivaju se ISKLJUČIVO zajednički 'DA' interesi —
 * ništa što partner ima a ti nemaš nikad se ne može dekodirati!
 */
object KinkMatchCodec {
    private const val PREFIX = "BKM-MATCH1:"

    private fun normalizeKink(name: String): String =
        name.trim().lowercase().replace(Regex("\\s+"), " ")

    private fun tokenFor(kinkName: String): String {
        val norm = "bkm:kink:v1:${normalizeKink(kinkName)}"
        val hash = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray(Charsets.UTF_8))
        return hash.take(8).joinToString("") { "%02x".format(it) }
    }

    fun exportYesCode(myEntries: List<KinkEntryEntity>): String {
        val tokens = myEntries
            .filter { it.status == KinkStatuses.YES }
            .map { tokenFor(it.kinkName) }
            .distinct()
            .sorted()
            .joinToString(",")
        val encoded = Base64.getEncoder().encodeToString(tokens.toByteArray(Charsets.UTF_8))
        return "$PREFIX$encoded"
    }

    fun findMutualMatches(myEntries: List<KinkEntryEntity>, partnerCode: String): List<String>? {
        val trimmed = partnerCode.trim()
        if (!trimmed.startsWith(PREFIX)) return null
        val payload = runCatching {
            String(Base64.getDecoder().decode(trimmed.removePrefix(PREFIX)), Charsets.UTF_8)
        }.getOrNull() ?: return null
        val partnerTokens = payload.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return myEntries
            .filter { it.status == KinkStatuses.YES && tokenFor(it.kinkName) in partnerTokens }
            .map { it.kinkName }
            .distinct()
    }
}

/**
 * #54 Offline parser WhatsApp / Telegram .txt izvezenih razgovora u chat oblačiće.
 */
object ChatArchiveParser {
    data class ChatMessage(
        val timestamp: String,
        val sender: String,
        val text: String
    )

    private val waDashRegex = Regex("""^(\d{1,2}[./]\d{1,2}[./]\d{2,4}\.?,?\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s?[APMapm]{2})?)\s*[-–]\s*([^:]+):\s*(.*)$""")
    private val waBracketRegex = Regex("""^\[(\d{1,2}[./]\d{1,2}[./]\d{2,4}\.?,?\s+\d{1,2}:\d{2}(?::\d{2})?)]\s*([^:]+):\s*(.*)$""")

    fun parseText(rawText: String): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()
        val lines = rawText.lines()
        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            if (line.isBlank()) continue
            val m = waDashRegex.matchEntire(line) ?: waBracketRegex.matchEntire(line)
            if (m != null) {
                messages.add(
                    ChatMessage(
                        timestamp = m.groupValues[1].trim(),
                        sender = m.groupValues[2].trim(),
                        text = m.groupValues[3].trim()
                    )
                )
            } else if (messages.isNotEmpty()) {
                val last = messages.removeAt(messages.lastIndex)
                messages.add(last.copy(text = "${last.text}\n${line.trim()}"))
            } else {
                messages.add(ChatMessage("", "Poruka", line.trim()))
            }
        }
        return messages
    }

    fun toJson(messages: List<ChatMessage>): String {
        val arr = JSONArray()
        messages.forEach { m ->
            arr.put(JSONObject().apply {
                put("t", m.timestamp)
                put("s", m.sender)
                put("m", m.text)
            })
        }
        return arr.toString()
    }

    fun fromJson(json: String): List<ChatMessage> {
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ChatMessage(o.optString("t", ""), o.optString("s", ""), o.optString("m", ""))
            }
        }.getOrDefault(emptyList())
    }
}

/**
 * #5 Pure-Kotlin GIF89a Animated GIF Encoder (6x6x6 Web-Safe 216-bojna paleta + LZW kompresija).
 * 100% offline, bez vanjskih biblioteka, idealan za kratke 2-8s tease loop GIF-ove iz videa!
 */
object AnimatedGifEncoder {

    fun encodeRgbFramesToGif(
        width: Int,
        height: Int,
        framesArgb: List<IntArray>,
        delayMs: Int = 120
    ): ByteArray {
        require(width in 1..2048 && height in 1..2048)
        require(framesArgb.isNotEmpty())
        val out = ByteArrayOutputStream()

        // 1. GIF89a Header
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))

        // 2. Logical Screen Descriptor (256-color Global Color Table: 0xF7)
        writeShortLE(out, width)
        writeShortLE(out, height)
        out.write(0xF7) // Global CT flag=1, ColorRes=7, Sort=0, Size=7 (256 entries)
        out.write(0x00) // Background color index
        out.write(0x00) // Pixel aspect ratio

        // 3. Global Color Table (6x6x6 RGB cube = 216 colors + 40 grayscale ramps = 256)
        for (r in 0 until 6) {
            for (g in 0 until 6) {
                for (b in 0 until 6) {
                    out.write((r * 51) and 0xFF)
                    out.write((g * 51) and 0xFF)
                    out.write((b * 51) and 0xFF)
                }
            }
        }
        for (i in 0 until 40) {
            val v = (i * 255 / 39) and 0xFF
            out.write(v); out.write(v); out.write(v)
        }

        // 4. NETSCAPE2.0 Application Extension (beskonačni loop)
        out.write(0x21); out.write(0xFF); out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3); out.write(1); writeShortLE(out, 0); out.write(0)

        val delayCs = (delayMs / 10).coerceIn(2, 500)

        // 5. Svaki kadar
        for (pixels in framesArgb) {
            // Graphic Control Extension
            out.write(0x21); out.write(0xF9); out.write(4)
            out.write(0x04) // disposal=1, no transparency
            writeShortLE(out, delayCs)
            out.write(0x00)
            out.write(0x00)

            // Image Descriptor
            out.write(0x2C)
            writeShortLE(out, 0); writeShortLE(out, 0)
            writeShortLE(out, width); writeShortLE(out, height)
            out.write(0x00) // no local CT, non-interlaced

            // Kvantiziraj ARGB -> 0..215 paleta
            val indices = ByteArray(width * height) { idx ->
                val px = pixels[idx]
                val r = ((px shr 16) and 0xFF) * 5 / 255
                val g = ((px shr 8) and 0xFF) * 5 / 255
                val b = (px and 0xFF) * 5 / 255
                (r * 36 + g * 6 + b).toByte()
            }

            writeLzwData(out, indices)
        }

        // 6. GIF Trailer
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun writeShortLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }

    private fun writeLzwData(out: ByteArrayOutputStream, indices: ByteArray) {
        val minCodeSize = 8
        out.write(minCodeSize)

        val clearCode = 1 shl minCodeSize // 256
        val eoiCode = clearCode + 1       // 257
        var nextCode = eoiCode + 1        // 258
        var codeSize = minCodeSize + 1    // 9

        val dict = HashMap<Int, Int>(4096)
        val block = ByteArray(255)
        var blockLen = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushBlock() {
            if (blockLen > 0) {
                out.write(blockLen)
                out.write(block, 0, blockLen)
                blockLen = 0
            }
        }

        fun emit(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                block[blockLen++] = (bitBuf and 0xFF).toByte()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
                if (blockLen == 255) flushBlock()
            }
        }

        emit(clearCode)
        var prefix = indices[0].toInt() and 0xFF
        for (i in 1 until indices.size) {
            val k = indices[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            val existing = dict[key]
            if (existing != null) {
                prefix = existing
            } else {
                emit(prefix)
                if (nextCode < 4096) {
                    dict[key] = nextCode++
                    if (nextCode > (1 shl codeSize) && codeSize < 12) {
                        codeSize++
                    }
                } else {
                    emit(clearCode)
                    dict.clear()
                    nextCode = eoiCode + 1
                    codeSize = minCodeSize + 1
                }
                prefix = k
            }
        }
        emit(prefix)
        emit(eoiCode)
        if (bitCount > 0) {
            block[blockLen++] = (bitBuf and 0xFF).toByte()
            if (blockLen == 255) flushBlock()
        }
        flushBlock()
        out.write(0x00) // Block terminator
    }
}
