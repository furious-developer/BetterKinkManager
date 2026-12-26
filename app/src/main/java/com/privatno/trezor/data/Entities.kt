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
    val createdAt: Long,
    // v4.0: dodatno zaključani (#13) i skriveni u Travel Modeu (#59) albumi
    val isLocked: Boolean = false,
    val isHidden: Boolean = false,
    // v5.0: prilagođena naslovnica albuma (#6)
    val coverMediaId: String? = null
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
    val rating: Int = 0,
    val storageLocation: String = StorageLocations.INTERNAL,
    val externalDocUri: String? = null,
    // v4.0: 64-bit perceptual hash za pronalaženje vizualno sličnih slika (#53)
    val dHash: Long = 0L,
    // v5.0: Koš za smeće — soft-delete timestamp (null = aktivna datoteka, #3)
    val deletedAt: Long? = null
) {
    fun tagList(): List<String> = tagsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    fun isExternal(): Boolean = storageLocation == StorageLocations.EXTERNAL_SAF && !externalDocUri.isNullOrBlank()
    fun isTrashed(): Boolean = deletedAt != null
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
    val updatedAt: Long,
    // v4.0: ugrađene slike u ilustriranim pričama/scenarijima (#58)
    val attachedMediaIdsCsv: String = ""
) {
    fun attachedMediaIds(): List<String> =
        attachedMediaIdsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

@Entity(tableName = "partners")
data class PartnerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val platform: String = "",
    val preferences: String = "",
    val boundaries: String = "",
    val notes: String = "",
    val createdAt: Long,
    val microCode: String = ""
)

@Entity(
    tableName = "share_logs",
    foreignKeys = [
        ForeignKey(entity = PartnerEntity::class, parentColumns = ["id"], childColumns = ["partnerId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = MediaItemEntity::class, parentColumns = ["id"], childColumns = ["mediaItemId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["partnerId"]), Index(value = ["mediaItemId"])]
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

@Entity(tableName = "sexting_sets")
data class SextingSetEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val createdAt: Long
)

@Entity(
    tableName = "sexting_set_steps",
    foreignKeys = [ForeignKey(entity = SextingSetEntity::class, parentColumns = ["id"], childColumns = ["setId"], onDelete = ForeignKey.CASCADE)],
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
        ForeignKey(entity = SextingSetEntity::class, parentColumns = ["id"], childColumns = ["setId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = PartnerEntity::class, parentColumns = ["id"], childColumns = ["partnerId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["setId"]), Index(value = ["partnerId"])]
)
data class SextingSetSendLogEntity(
    @PrimaryKey val id: String,
    val setId: String,
    val partnerId: String,
    val note: String = "",
    val sentAt: Long
)

@Entity(tableName = "kink_entries", indices = [Index(value = ["ownerId"])])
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

@Entity(tableName = "smart_playlists")
data class SmartPlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val mediaTypeFilter: String = "ALL",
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

// --- v4.0 Entiteti: Dnevnik susreta (#16), Lista želja/opreme (#17), Arhiva razgovora (#54) ---

@Entity(tableName = "session_logs", indices = [Index(value = ["partnerId"])])
data class SessionLogEntity(
    @PrimaryKey val id: String,
    val partnerId: String? = null,
    val title: String,
    val dateMs: Long,
    val rating: Int = 5,
    val notes: String = "",
    val linkedMediaIdsCsv: String = "",
    val createdAt: Long
) {
    fun linkedMediaIds(): List<String> =
        linkedMediaIdsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

@Entity(tableName = "wishlist_items")
data class WishlistItemEntity(
    @PrimaryKey val id: String,
    val title: String,
    val category: String = "Igračke",
    val price: String = "",
    val sizeInfo: String = "",
    val url: String = "",
    val partnerName: String = "",
    val purchased: Boolean = false,
    val notes: String = "",
    val createdAt: Long
)

@Entity(
    tableName = "chat_archives",
    foreignKeys = [ForeignKey(entity = PartnerEntity::class, parentColumns = ["id"], childColumns = ["partnerId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["partnerId"])]
)
data class ChatArchiveEntity(
    @PrimaryKey val id: String,
    val partnerId: String,
    val title: String,
    val messagesJson: String,
    val messageCount: Int,
    val importedAt: Long
)
