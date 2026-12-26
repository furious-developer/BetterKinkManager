package com.privatno.trezor.data

import com.privatno.trezor.security.ChunkedAesGcmFile
import com.privatno.trezor.security.VaultCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object BackupCryptoCodec {
    private val MAGIC = byteArrayOf('M'.code.toByte(), 'V'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte())
    private const val VERSION: Byte = 1
    private const val FRAME_CHUNK_SIZE = 65_536
    private const val GCM_TAG_BYTES = 16

    data class ArchiveEntry(
        val name: String,
        val size: Long,
        val openStream: () -> InputStream
    )

    fun writeEncryptedBackup(
        password: CharArray,
        entries: List<ArchiveEntry>,
        output: OutputStream,
        iterations: Int = VaultCrypto.PBKDF2_ITERATIONS
    ) {
        val salt = VaultCrypto.generateRandomBytes(VaultCrypto.SALT_SIZE_BYTES)
        val baseNonce = VaultCrypto.generateRandomBytes(8)
        val key = VaultCrypto.deriveKekFromPin(password, salt, iterations)

        try {
            val dos = DataOutputStream(BufferedOutputStream(output))
            dos.write(MAGIC)
            dos.writeByte(VERSION.toInt())
            dos.writeInt(iterations)
            dos.write(salt)
            dos.write(baseNonce)

            val frameWriter = EncryptedFrameOutputStream(dos, key, baseNonce)
            val archiveOut = DataOutputStream(frameWriter)
            val copyBuf = ByteArray(32_768)

            for (entry in entries) {
                val nameBytes = entry.name.toByteArray(Charsets.UTF_8)
                archiveOut.writeInt(nameBytes.size)
                archiveOut.write(nameBytes)
                archiveOut.writeLong(entry.size)
                var written = 0L
                entry.openStream().use { ins ->
                    while (true) {
                        val r = ins.read(copyBuf)
                        if (r == -1) break
                        archiveOut.write(copyBuf, 0, r)
                        written += r
                    }
                }
                require(written == entry.size) { "Veličina zapisa ${entry.name} se ne podudara" }
            }
            archiveOut.writeInt(0)
            archiveOut.flush()
            frameWriter.finish()
            dos.flush()
        } finally {
            VaultCrypto.wipe(key)
        }
    }

    fun readEncryptedBackup(
        password: CharArray,
        input: InputStream,
        onEntry: (name: String, size: Long, stream: InputStream) -> Unit
    ) {
        val dis = DataInputStream(BufferedInputStream(input))
        val magic = ByteArray(4).also { dis.readFully(it) }
        require(magic.contentEquals(MAGIC)) { "Datoteka nije valjani .mvault backup" }
        val version = dis.readByte()
        require(version == VERSION) { "Nepodržana verzija backupa: $version" }
        val iterations = dis.readInt()
        require(iterations in 10_000..1_000_000) { "Neispravan broj iteracija" }
        val salt = ByteArray(VaultCrypto.SALT_SIZE_BYTES).also { dis.readFully(it) }
        val baseNonce = ByteArray(8).also { dis.readFully(it) }
        val key = VaultCrypto.deriveKekFromPin(password, salt, iterations)

        try {
            val frameReader = EncryptedFrameInputStream(dis, key, baseNonce)
            val archiveIn = DataInputStream(frameReader)
            while (true) {
                val nameLen = archiveIn.readInt()
                if (nameLen == 0) break
                require(nameLen in 1..4096) { "Neispravno ime zapisa u backupu" }
                val nameBytes = ByteArray(nameLen).also { archiveIn.readFully(it) }
                val name = String(nameBytes, Charsets.UTF_8)
                val size = archiveIn.readLong()
                require(size >= 0) { "Neispravna veličina zapisa" }

                val limited = BoundedInputStream(archiveIn, size)
                onEntry(name, size, limited)
                limited.drainRemaining()
            }
            frameReader.verifyEof()
        } finally {
            VaultCrypto.wipe(key)
        }
    }

    /**
     * #13 Provjera integriteta i lozinke .mvault backup arhive bez mijenjanja baze trezora.
     */
    fun verifyEncryptedBackup(
        password: CharArray,
        input: InputStream
    ): BackupVerifySummary {
        var manifestVersion = 0
        var mediaCount = 0
        var fileEntryCount = 0
        var totalPlainBytes = 0L
        val discardBuf = ByteArray(16_384)

        readEncryptedBackup(password, input) { name, size, stream ->
            totalPlainBytes += size
            if (name == "manifest.json") {
                val json = JSONObject(stream.readBytes().toString(Charsets.UTF_8))
                manifestVersion = json.optInt("version", 1)
                mediaCount = json.optJSONArray("media")?.length() ?: 0
            } else if (name.startsWith("file/")) {
                fileEntryCount++
                while (stream.read(discardBuf) != -1) { /* verify GCM frame tags */ }
            }
        }
        require(manifestVersion > 0) { "Backup ne sadrži valjani manifest.json" }
        return BackupVerifySummary(manifestVersion, mediaCount, fileEntryCount, totalPlainBytes)
    }

    private class EncryptedFrameOutputStream(
        private val out: DataOutputStream,
        key: ByteArray,
        private val baseNonce: ByteArray
    ) : OutputStream() {
        private val keySpec = SecretKeySpec(key, "AES")
        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        private val buffer = ByteArray(FRAME_CHUNK_SIZE)
        private var count = 0
        private var seq = 0

        override fun write(b: Int) {
            buffer[count++] = b.toByte()
            if (count == buffer.size) flushChunk(isFinal = false)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var offset = off
            var remaining = len
            while (remaining > 0) {
                val space = buffer.size - count
                val toCopy = minOf(space, remaining)
                System.arraycopy(b, offset, buffer, count, toCopy)
                count += toCopy
                offset += toCopy
                remaining -= toCopy
                if (count == buffer.size) flushChunk(isFinal = false)
            }
        }

        fun finish() {
            if (count > 0) flushChunk(isFinal = false)
            val nonce = frameNonce(baseNonce, seq)
            val aad = frameAad(seq, 0, true)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BYTES * 8, nonce))
            cipher.updateAAD(aad)
            val finalTag = cipher.doFinal(ByteArray(0))
            out.writeInt(0)
            out.write(finalTag)
            seq++
        }

        private fun flushChunk(isFinal: Boolean) {
            val nonce = frameNonce(baseNonce, seq)
            val aad = frameAad(seq, count, isFinal)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BYTES * 8, nonce))
            cipher.updateAAD(aad)
            val enc = cipher.doFinal(buffer, 0, count)
            out.writeInt(count)
            out.write(enc)
            count = 0
            seq++
        }
    }

    private class EncryptedFrameInputStream(
        private val ins: DataInputStream,
        key: ByteArray,
        private val baseNonce: ByteArray
    ) : InputStream() {
        private val keySpec = SecretKeySpec(key, "AES")
        private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        private var currentPlain: ByteArray = ByteArray(0)
        private var pos = 0
        private var seq = 0
        private var eofReached = false

        override fun read(): Int {
            if (!ensureData()) return -1
            return currentPlain[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!ensureData()) return -1
            val avail = currentPlain.size - pos
            val toCopy = minOf(avail, len)
            System.arraycopy(currentPlain, pos, b, off, toCopy)
            pos += toCopy
            return toCopy
        }

        fun verifyEof() {
            while (!eofReached) {
                if (ensureData()) pos = currentPlain.size
            }
        }

        private fun ensureData(): Boolean {
            if (pos < currentPlain.size) return true
            if (eofReached) return false
            val plainLen = try {
                ins.readInt()
            } catch (e: EOFException) {
                throw IllegalArgumentException("Neočekivan kraj backup datoteke", e)
            }
            if (plainLen == 0) {
                val tag = ByteArray(GCM_TAG_BYTES).also { ins.readFully(it) }
                val nonce = frameNonce(baseNonce, seq)
                val aad = frameAad(seq, 0, true)
                cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BYTES * 8, nonce))
                cipher.updateAAD(aad)
                cipher.doFinal(tag)
                seq++
                eofReached = true
                return false
            }
            require(plainLen in 1..FRAME_CHUNK_SIZE) { "Neispravna veličina bloka u backupu" }
            val enc = ByteArray(plainLen + GCM_TAG_BYTES).also { ins.readFully(it) }
            val nonce = frameNonce(baseNonce, seq)
            val aad = frameAad(seq, plainLen, false)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BYTES * 8, nonce))
            cipher.updateAAD(aad)
            currentPlain = cipher.doFinal(enc)
            pos = 0
            seq++
            return true
        }
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private var remaining: Long
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val v = delegate.read()
            if (v >= 0) remaining--
            return v
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val r = delegate.read(b, off, toRead)
            if (r > 0) remaining -= r
            return r
        }

        fun drainRemaining() {
            val buf = ByteArray(8192)
            while (remaining > 0) {
                val r = read(buf, 0, buf.size)
                if (r <= 0) break
            }
        }
    }

    private fun frameNonce(baseNonce: ByteArray, seq: Int): ByteArray =
        ByteBuffer.allocate(12).put(baseNonce).putInt(seq).array()

    private fun frameAad(seq: Int, plainLen: Int, isFinal: Boolean): ByteArray =
        ByteBuffer.allocate(4 + 1 + 4 + 4 + 1)
            .put(MAGIC)
            .put(VERSION)
            .putInt(seq)
            .putInt(plainLen)
            .put(if (isFinal) 1.toByte() else 0.toByte())
            .array()
}

object VaultBackupSerializer {
    fun buildManifestJson(
        albums: List<AlbumEntity>,
        media: List<MediaItemEntity>,
        videoBookmarks: List<VideoBookmarkEntity>,
        sextingNotes: List<SextingNoteEntity>,
        partners: List<PartnerEntity>,
        shareLogs: List<ShareLogEntity>,
        bookmarks: List<BookmarkEntity>,
        sextingSets: List<SextingSetEntity> = emptyList(),
        sextingSetSteps: List<SextingSetStepEntity> = emptyList(),
        sextingSetSendLogs: List<SextingSetSendLogEntity> = emptyList(),
        kinkEntries: List<KinkEntryEntity> = emptyList(),
        customPrompts: List<CustomPromptEntity> = emptyList(),
        smartPlaylists: List<SmartPlaylistEntity> = emptyList(),
        adultAccounts: List<AdultAccountEntity> = emptyList(),
        sessionLogs: List<SessionLogEntity> = emptyList(),
        wishlistItems: List<WishlistItemEntity> = emptyList(),
        chatArchives: List<ChatArchiveEntity> = emptyList()
    ): String {
        val root = JSONObject()
        root.put("version", 5)
        root.put("exportedAt", System.currentTimeMillis())

        root.put("albums", JSONArray().apply {
            albums.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id); put("name", a.name); put("createdAt", a.createdAt)
                    put("isLocked", a.isLocked); put("isHidden", a.isHidden)
                    put("coverMediaId", a.coverMediaId ?: JSONObject.NULL)
                })
            }
        })

        root.put("media", JSONArray().apply {
            media.forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id); put("type", m.type); put("title", m.title); put("mimeType", m.mimeType)
                    put("sizeBytes", m.sizeBytes); put("durationMs", m.durationMs); put("width", m.width)
                    put("height", m.height); put("contentHash", m.contentHash); put("lastPositionMs", m.lastPositionMs)
                    put("playCount", m.playCount); put("albumId", m.albumId ?: JSONObject.NULL)
                    put("isFavorite", m.isFavorite); put("tagsCsv", m.tagsCsv)
                    put("encryptedFileName", m.encryptedFileName)
                    put("encryptedThumbName", m.encryptedThumbName ?: JSONObject.NULL)
                    put("createdAt", m.createdAt); put("notes", m.notes)
                    put("rating", m.rating); put("dHash", m.dHash)
                })
            }
        })

        root.put("videoBookmarks", JSONArray().apply {
            videoBookmarks.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id); put("mediaItemId", b.mediaItemId); put("positionMs", b.positionMs)
                    put("label", b.label); put("createdAt", b.createdAt)
                })
            }
        })

        root.put("sextingNotes", JSONArray().apply {
            sextingNotes.forEach { n ->
                put(JSONObject().apply {
                    put("id", n.id); put("category", n.category); put("title", n.title); put("content", n.content)
                    put("tagsCsv", n.tagsCsv); put("isFavorite", n.isFavorite)
                    put("createdAt", n.createdAt); put("updatedAt", n.updatedAt)
                    put("attachedMediaIdsCsv", n.attachedMediaIdsCsv)
                })
            }
        })

        root.put("partners", JSONArray().apply {
            partners.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id); put("name", p.name); put("platform", p.platform)
                    put("preferences", p.preferences); put("boundaries", p.boundaries)
                    put("notes", p.notes); put("createdAt", p.createdAt)
                    put("microCode", p.microCode)
                })
            }
        })

        root.put("shareLogs", JSONArray().apply {
            shareLogs.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id); put("partnerId", s.partnerId); put("mediaItemId", s.mediaItemId)
                    put("watermarkText", s.watermarkText); put("note", s.note); put("sharedAt", s.sharedAt)
                })
            }
        })

        root.put("bookmarks", JSONArray().apply {
            bookmarks.forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id); put("title", b.title); put("url", b.url); put("category", b.category)
                    put("tagsCsv", b.tagsCsv); put("notes", b.notes); put("isFavorite", b.isFavorite)
                    put("createdAt", b.createdAt)
                })
            }
        })

        root.put("sextingSets", JSONArray().apply {
            sextingSets.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id); put("title", s.title); put("description", s.description); put("createdAt", s.createdAt)
                })
            }
        })

        root.put("sextingSetSteps", JSONArray().apply {
            sextingSetSteps.forEach { st ->
                put(JSONObject().apply {
                    put("id", st.id); put("setId", st.setId); put("orderIndex", st.orderIndex)
                    put("mediaItemId", st.mediaItemId ?: JSONObject.NULL); put("caption", st.caption)
                })
            }
        })

        root.put("sextingSetSendLogs", JSONArray().apply {
            sextingSetSendLogs.forEach { l ->
                put(JSONObject().apply {
                    put("id", l.id); put("setId", l.setId); put("partnerId", l.partnerId)
                    put("note", l.note); put("sentAt", l.sentAt)
                })
            }
        })

        root.put("kinkEntries", JSONArray().apply {
            kinkEntries.forEach { k ->
                put(JSONObject().apply {
                    put("id", k.id); put("ownerId", k.ownerId); put("kinkName", k.kinkName)
                    put("category", k.category); put("status", k.status); put("notes", k.notes)
                    put("updatedAt", k.updatedAt)
                })
            }
        })

        root.put("customPrompts", JSONArray().apply {
            customPrompts.forEach { c ->
                put(JSONObject().apply {
                    put("id", c.id); put("intensity", c.intensity); put("type", c.type)
                    put("text", c.text); put("createdAt", c.createdAt)
                })
            }
        })

        root.put("smartPlaylists", JSONArray().apply {
            smartPlaylists.forEach { sp ->
                put(JSONObject().apply {
                    put("id", sp.id); put("name", sp.name); put("mediaTypeFilter", sp.mediaTypeFilter)
                    put("requiredTag", sp.requiredTag); put("minDurationMin", sp.minDurationMin)
                    put("minRating", sp.minRating); put("onlyUnwatched", sp.onlyUnwatched)
                    put("onlyNeverShared", sp.onlyNeverShared); put("onlyFavorites", sp.onlyFavorites)
                    put("createdAt", sp.createdAt)
                })
            }
        })

        root.put("adultAccounts", JSONArray().apply {
            adultAccounts.forEach { acc ->
                put(JSONObject().apply {
                    put("id", acc.id); put("serviceName", acc.serviceName); put("username", acc.username)
                    put("email", acc.email); put("password", acc.password); put("url", acc.url)
                    put("recoveryCodes", acc.recoveryCodes); put("notes", acc.notes)
                    put("isFavorite", acc.isFavorite); put("updatedAt", acc.updatedAt)
                })
            }
        })

        root.put("sessionLogs", JSONArray().apply {
            sessionLogs.forEach { sl ->
                put(JSONObject().apply {
                    put("id", sl.id); put("partnerId", sl.partnerId ?: JSONObject.NULL)
                    put("title", sl.title); put("dateMs", sl.dateMs); put("rating", sl.rating)
                    put("notes", sl.notes); put("linkedMediaIdsCsv", sl.linkedMediaIdsCsv)
                    put("createdAt", sl.createdAt)
                })
            }
        })

        root.put("wishlistItems", JSONArray().apply {
            wishlistItems.forEach { w ->
                put(JSONObject().apply {
                    put("id", w.id); put("title", w.title); put("category", w.category)
                    put("price", w.price); put("sizeInfo", w.sizeInfo); put("url", w.url)
                    put("partnerName", w.partnerName); put("purchased", w.purchased)
                    put("notes", w.notes); put("createdAt", w.createdAt)
                })
            }
        })

        root.put("chatArchives", JSONArray().apply {
            chatArchives.forEach { ca ->
                put(JSONObject().apply {
                    put("id", ca.id); put("partnerId", ca.partnerId); put("title", ca.title)
                    put("messagesJson", ca.messagesJson); put("messageCount", ca.messageCount)
                    put("importedAt", ca.importedAt)
                })
            }
        })

        return root.toString()
    }

    fun openDecryptedInputStream(encryptedFile: File, fileKey: ByteArray): InputStream {
        val reader = ChunkedAesGcmFile.openRandomAccessReader(encryptedFile, fileKey)
        return object : InputStream() {
            private var pos = 0L
            private val oneByte = ByteArray(1)

            override fun read(): Int {
                val r = read(oneByte, 0, 1)
                return if (r == -1) -1 else oneByte[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= reader.plaintextLength) return -1
                val r = reader.read(pos, b, off, len)
                if (r > 0) pos += r
                return r
            }

            override fun close() {
                reader.close()
            }
        }
    }
}
