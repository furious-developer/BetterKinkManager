package com.privatno.trezor.data

import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-Kotlin v3 pomoćnici za Smart Playlists (#24), Micro-ID pečate (#35),
 * Karticu pravila/granica (#38) i Generator jakih lozinki (#47).
 */
object VaultV3Helpers {

    private val random = SecureRandom()

    fun matchesSmartPlaylist(
        item: MediaItemEntity,
        playlist: SmartPlaylistEntity,
        sharedIds: Set<String>
    ): Boolean {
        if (playlist.mediaTypeFilter != "ALL" && item.type != playlist.mediaTypeFilter) return false
        if (playlist.requiredTag.isNotBlank()) {
            val req = playlist.requiredTag.trim().removePrefix("#").lowercase()
            val hasTag = item.tagList().any { it.lowercase() == req } ||
                item.title.lowercase().contains(req)
            if (!hasTag) return false
        }
        if (playlist.minDurationMin > 0 && item.durationMs < playlist.minDurationMin * 60_000L) return false
        if (playlist.minRating > 0 && item.rating < playlist.minRating) return false
        if (playlist.onlyUnwatched && item.playCount > 0) return false
        if (playlist.onlyNeverShared && item.id in sharedIds) return false
        if (playlist.onlyFavorites && !item.isFavorite) return false
        return true
    }

    /**
     * Generira kratki diskretni micro-ID kod za vodeni žig (#35), npr. `#P04-2512` ili `#AN-2512`.
     */
    fun buildMicroWatermarkStamp(partner: PartnerEntity, timestampMs: Long = System.currentTimeMillis()): String {
        val code = partner.microCode.trim().takeIf { it.isNotEmpty() }
            ?: partner.name.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }.take(3).ifEmpty { "P" }
        val datePart = SimpleDateFormat("ddMM", Locale.US).format(Date(timestampMs))
        return "#${code}-${datePart}"
    }

    /**
     * Generira urednu tekstualnu karticu pravila i granica iz Kink matrice (#38).
     */
    fun generateBoundaryCard(
        entries: List<KinkEntryEntity>,
        includeMaybe: Boolean = true,
        introHeader: String = "Moje preferencije i granice:"
    ): String {
        val yesList = entries.filter { it.status == KinkStatuses.YES }.map { it.kinkName }
        val maybeList = entries.filter { it.status == KinkStatuses.MAYBE }.map { it.kinkName }
        val noList = entries.filter { it.status == KinkStatuses.NO }.map { it.kinkName }

        return buildString {
            appendLine(introHeader)
            if (yesList.isNotEmpty()) {
                appendLine()
                appendLine("✓ Volim / DA:")
                yesList.forEach { appendLine("• $it") }
            }
            if (includeMaybe && maybeList.isNotEmpty()) {
                appendLine()
                appendLine("? Otvoren/a za dogovor / MOŽDA:")
                maybeList.forEach { appendLine("• $it") }
            }
            if (noList.isNotEmpty()) {
                appendLine()
                appendLine("✕ Granice / NE:")
                noList.forEach { appendLine("• $it") }
            }
        }.trim()
    }

    /**
     * Generator jakih kriptografskih lozinki za 18+ alt-račune (#47).
     */
    fun generateStrongPassword(length: Int = 18): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#\$%&*-_+"
        return buildString(length) {
            repeat(length) {
                append(chars[random.nextInt(chars.length)])
            }
        }
    }
}
