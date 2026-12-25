package com.privatno.trezor.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object MediaTypes {
    const val IMAGE = "IMAGE"
    const val GIF = "GIF"
    const val VIDEO = "VIDEO"
    const val AUDIO = "AUDIO"
}

object StorageLocations {
    const val INTERNAL = "INTERNAL"
    const val EXTERNAL_SAF = "EXTERNAL_SAF"
}

object SextingCategories {
    const val TEMPLATE = "TEMPLATE"
    const val FANTASY = "FANTASY"
    const val NOTE = "NOTE"
}

object KinkStatuses {
    const val YES = "YES"
    const val MAYBE = "MAYBE"
    const val NO = "NO"
}

object KinkOwners {
    const val SELF = "SELF"
}

@Entity(tableName = "albums")
data class AlbumEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long
)

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["contentHash"]),
        Index(value = ["type"]),
        Index(value = ["albumId"])
    ]
)
data class MediaItemEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val contentHash: String = "",
    val lastPositionMs: Long = 0L,
    val playCount: Int = 0,
    val albumId: String? = null,
    val isFavorite: Boolean = false,
    val tagsCsv: String = "",
    val encryptedFileName: String,
    val encryptedThumbName: String? = null,
    val createdAt: Long,
    val notes: String = "",
    // v3.0 polja (#4 ocjene, #49 SD/USB-C vanjska pohrana)
    val rating: Int = 0,
    val storageLocation: String = StorageLocations.INTERNAL,
    val externalDocUri: String? = null
) {
    fun tagList(): List<String> = tagsCsv
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    fun isExternal(): Boolean = storageLocation == StorageLocations.EXTERNAL_SAF && !externalDocUri.isNullOrBlank()
}

@Entity(
    tableName = "video_bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["mediaItemId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["mediaItemId"])]
)
data class VideoBookmarkEntity(
    @PrimaryKey val id: String,
    val mediaItemId: String,
    val positionMs: Long,
    val label: String,
    val createdAt: Long
)

@Entity(tableName = "sexting_notes")
data class SextingNoteEntity(
    @PrimaryKey val id: String,
    val category: String,
    val title: String,
    val content: String,
    val tagsCsv: String = "",
    val isFavorite: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "partners")
data class PartnerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val platform: String = "",
    val preferences: String = "",
    val boundaries: String = "",
    val notes: String = "",
    val createdAt: Long,
    // v3.0 (#35) kratki micro-ID kod za diskretne vodene žigove (npr. P01)
    val microCode: String = ""
)

@Entity(
    tableName = "share_logs",
    foreignKeys = [
        ForeignKey(
            entity = PartnerEntity::class,
            parentColumns = ["id"],
            childColumns = ["partnerId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["mediaItemId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["partnerId"]),
        Index(value = ["mediaItemId"])
    ]
)
data class ShareLogEntity(
    @PrimaryKey val id: String,
    val partnerId: String,
    val mediaItemId: String,
    val watermarkText: String = "",
    val note: String = "",
    val sharedAt: Long
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val category: String = "Općenito",
    val tagsCsv: String = "",
    val notes: String = "",
    val isFavorite: Boolean = false,
    val createdAt: Long
)

@Entity(tableName = "intruder_logs")
data class IntruderLogEntity(
    @PrimaryKey val id: String,
    val attemptedPin: String,
    val timestamp: Long,
    val encryptedPhotoFileName: String? = null,
    val acknowledged: Boolean = false
)

// --- v2.0 Entiteti ---

@Entity(tableName = "sexting_sets")
data class SextingSetEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val createdAt: Long
)

@Entity(
    tableName = "sexting_set_steps",
    foreignKeys = [
        ForeignKey(
            entity = SextingSetEntity::class,
            parentColumns = ["id"],
            childColumns = ["setId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["setId"])]
)
data class SextingSetStepEntity(
    @PrimaryKey val id: String,
    val setId: String,
    val orderIndex: Int,
    val mediaItemId: String? = null,
    val caption: String = ""
)

@Entity(
    tableName = "sexting_set_send_logs",
    foreignKeys = [
        ForeignKey(
            entity = SextingSetEntity::class,
            parentColumns = ["id"],
            childColumns = ["setId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = PartnerEntity::class,
            parentColumns = ["id"],
            childColumns = ["partnerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["setId"]),
        Index(value = ["partnerId"])
    ]
)
data class SextingSetSendLogEntity(
    @PrimaryKey val id: String,
    val setId: String,
    val partnerId: String,
    val note: String = "",
    val sentAt: Long
)

@Entity(
    tableName = "kink_entries",
    indices = [Index(value = ["ownerId"])]
)
data class KinkEntryEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val kinkName: String,
    val category: String = "Općenito",
    val status: String = KinkStatuses.MAYBE,
    val notes: String = "",
    val updatedAt: Long
)

@Entity(tableName = "custom_prompts")
data class CustomPromptEntity(
    @PrimaryKey val id: String,
    val intensity: String,
    val type: String,
    val text: String,
    val createdAt: Long
)

// --- v3.0 Entiteti: Smart Playlists (#24) & Enkriptirani 18+ Alt-Računi (#47) ---

@Entity(tableName = "smart_playlists")
data class SmartPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val mediaTypeFilter: String = "ALL", // ALL, IMAGE, GIF, VIDEO
    val requiredTag: String = "",
    val minDurationMin: Int = 0,
    val minRating: Int = 0,
    val onlyUnwatched: Boolean = false,
    val onlyNeverShared: Boolean = false,
    val onlyFavorites: Boolean = false,
    val createdAt: Long
)

@Entity(tableName = "adult_accounts")
data class AdultAccountEntity(
    @PrimaryKey val id: String,
    val serviceName: String,
    val username: String,
    val email: String = "",
    val password: String,
    val url: String = "",
    val recoveryCodes: String = "",
    val notes: String = "",
    val isFavorite: Boolean = false,
    val updatedAt: Long
)
