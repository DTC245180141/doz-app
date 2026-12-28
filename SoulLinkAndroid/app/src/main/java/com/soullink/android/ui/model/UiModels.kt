package com.soullink.android.ui.model

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import uniffi.soullink_core.AnniversaryRecord
import uniffi.soullink_core.ArchivedConversationRecord
import uniffi.soullink_core.ArchivedMessageSearchHitRecord
import uniffi.soullink_core.ChatMessageItem
import uniffi.soullink_core.AttachedProductSummaryRecord
import uniffi.soullink_core.CoupleDashboardRecord
import uniffi.soullink_core.CoupleMilestoneRecord
import uniffi.soullink_core.FeedPostRecord
import uniffi.soullink_core.FriendLocationInfo
import uniffi.soullink_core.FriendMoodStatusRecord
import uniffi.soullink_core.GroupFeedEntryRecord
import uniffi.soullink_core.GroupMemberRecord
import uniffi.soullink_core.GroupSummaryRecord
import uniffi.soullink_core.NotificationRecord
import uniffi.soullink_core.JournalMemoryRecord
import uniffi.soullink_core.MessageRecord
import uniffi.soullink_core.MoodRecord
import uniffi.soullink_core.PendingFriendRequestRecord
import uniffi.soullink_core.PostCommentRecord
import uniffi.soullink_core.PublicUserProfileRecord
import uniffi.soullink_core.UserLocationRecord
import uniffi.soullink_core.UserProfileRecord
import uniffi.soullink_core.UserSearchRecord
import uniffi.soullink_core.formatChatTimeHhMmShared
import uniffi.soullink_core.formatRelativeTimeViShared
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime

fun parseIsoTimestampMillisShared(raw: String?): Long {
    val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return 0L
    return runCatching { OffsetDateTime.parse(clean).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(clean).toEpochMilli() }.getOrNull()
        ?: 0L
}

/**
 * UI models mapped from UniFFI Rust Core records.
 * Every model is explicitly marked @Immutable and wraps any collection in
 * kotlinx.collections.immutable.ImmutableList so Compose skips unchanged subtrees at 120Hz.
 */
@Immutable
data class UserProfileUiModel(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val coverUrl: String?,
    val bio: String,
    val phoneNumber: String = "",
    val email: String = "",
    val moodStatus: String,
    val nicknameForPartner: String,
    val birthday: String?,
    val gender: String,
    val profileTheme: String,
    val isOnline: Boolean,
    val isVerifiedRealUser: Boolean = false,
    val isPrivate: Boolean = false,
    val lastSeenAt: String,
    val createdAt: String,
)

@Immutable
data class ChatPartnerUiModel(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val isOnline: Boolean = false,
    val isVerifiedRealUser: Boolean = false,
    val relationType: String = "friend",
    val moodSummary: String = "",
    val sellerTier: String = "personal",
    val lastMessagePreview: String? = null,
    val lastMessageAt: String? = null,
    val lastMessageAtMs: Long = 0L,
    val unreadCount: Int = 0,
)

@Immutable
enum class ChatMessageType {
    TEXT,
    IMAGE_GROUP,
    VIDEO,
    MEMORY_CARD,
    SYSTEM_NOTICE,
    CALL_LOG,
    LOCATION,
    PRODUCT_INQUIRY,
    VOICE_OPUS,
    ;

    companion object {
        fun fromWire(raw: String): ChatMessageType = when (raw.uppercase()) {
            "IMAGE_GROUP" -> IMAGE_GROUP
            "VIDEO" -> VIDEO
            "MEMORY_CARD" -> MEMORY_CARD
            "SYSTEM_NOTICE" -> SYSTEM_NOTICE
            "CALL_LOG" -> CALL_LOG
            "LOCATION" -> LOCATION
            "PRODUCT_INQUIRY" -> PRODUCT_INQUIRY
            "VOICE_OPUS", "VOICE", "AUDIO" -> VOICE_OPUS
            else -> TEXT
        }
    }
}

@Immutable
enum class MessageDeliveryStatus(val labelVi: String) {
    SENDING("Đang gửi"),
    SENT("Đã gửi"),
    DELIVERED("Đã gửi"),
    READ("Đã xem"),
    ;

    companion object {
        fun fromWire(raw: String?): MessageDeliveryStatus = when (raw?.trim()?.uppercase()) {
            "SENDING", "PENDING" -> SENDING
            "DELIVERED" -> DELIVERED
            "READ", "SEEN" -> READ
            else -> SENT
        }
    }
}

@Immutable
data class StoryReplyQuoteUiModel(
    val storyId: String,
    val mediaUrl: String,
    val mediaType: String,
    val caption: String,
    val thumbnailUrl: String? = null,
    val expiresAtMs: Long = 0L,
) {
    val isVideo: Boolean
        get() = mediaType.equals("VIDEO", ignoreCase = true)
}

fun parseStoryReplyQuote(rawJson: String?): StoryReplyQuoteUiModel? {
    val clean = rawJson?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        val obj = JSONObject(clean)
        val storyId = obj.optString("reply_to_story_id", "").trim()
        val mediaUrl = obj.optString("reply_to_story_media_url", "").trim()
        if (storyId.isEmpty() && mediaUrl.isEmpty()) return null
        StoryReplyQuoteUiModel(
            storyId = storyId,
            mediaUrl = mediaUrl,
            mediaType = obj.optString("reply_to_story_media_type", "PHOTO").trim().ifBlank { "PHOTO" },
            caption = obj.optString("reply_to_story_caption", "").trim(),
            thumbnailUrl = obj.optString("reply_to_story_thumbnail_url", "").trim().takeIf { it.isNotEmpty() },
            expiresAtMs = obj.optLong("reply_to_story_expires_at_ms", 0L).coerceAtLeast(0L),
        )
    }.getOrNull()
}

data class MessageUiModel(
    val id: String,
    val type: ChatMessageType,
    val senderId: String,
    val senderName: String,
    val content: String,
    val replyToId: String?,
    val replyPreview: String?,
    val replyToStory: StoryReplyQuoteUiModel? = null,
    val imageMediaIds: ImmutableList<String>,
    val videoUrl: String? = null,
    val videoThumbnailMediaId: String? = null,
    val videoAspectRatio: Float = 16f / 9f,
    val videoDurationMs: Long = 0L,
    val memoryTitle: String?,
    val memoryDate: String?,
    val isMine: Boolean,
    val isLiked: Boolean,
    val reactionEmoji: String? = null,
    val isRecalled: Boolean = false,
    val deliveryStatus: MessageDeliveryStatus = MessageDeliveryStatus.SENT,
    val sentAt: String,
    val isEncrypted: Boolean,
    val decryptError: String? = null,
)

@Immutable
data class ArchivedConversationUiModel(
    val conversationType: String, // "DIRECT" | "GROUP"
    val targetId: String,
    val title: String,
    val subtitle: String,
    val avatarUrl: String?,
    val lastMessagePreview: String?,
    val archivedAt: String,
) {
    val isDirect: Boolean get() = conversationType.equals("DIRECT", ignoreCase = true)
    val key: String get() = "${conversationType.uppercase()}:$targetId"
}

@Immutable
data class ArchivedMessageSearchHitUiModel(
    val messageId: String,
    val conversationType: String,
    val targetId: String,
    val conversationTitle: String,
    val avatarUrl: String?,
    val senderId: String,
    val senderName: String,
    val content: String,
    val messageType: String,
    val sentAt: String,
    val createdAtIso: String,
)

fun ArchivedConversationRecord.toUiModel(): ArchivedConversationUiModel = ArchivedConversationUiModel(
    conversationType = conversationType,
    targetId = targetId,
    title = title,
    subtitle = subtitle,
    avatarUrl = avatarUrl,
    lastMessagePreview = lastMessagePreview,
    archivedAt = archivedAt,
)

fun ChatMessageItem.toUiModel(): MessageUiModel = MessageUiModel(
    id = id,
    type = ChatMessageType.fromWire(messageType),
    senderId = senderId,
    senderName = senderName,
    content = content,
    replyToId = replyToId,
    replyPreview = replyPreview,
    replyToStory = parseStoryReplyQuote(replyToStoryJson),
    imageMediaIds = imageMediaIds.toImmutableList(),
    videoUrl = videoUrl,
    videoThumbnailMediaId = videoThumbnailMediaId,
    memoryTitle = memoryTitle,
    memoryDate = memoryDate,
    isMine = isMine,
    isLiked = isLiked,
    reactionEmoji = if (isLiked) "❤️" else null,
    isRecalled = isRecalled,
    deliveryStatus = if (isOptimistic || id.startsWith("local-")) {
        MessageDeliveryStatus.SENDING
    } else {
        MessageDeliveryStatus.fromWire(deliveryStatus)
    },
    sentAt = formatChatTimeHhMmShared(sentAt),
    isEncrypted = isEncrypted,
    decryptError = decryptError,
)

fun ArchivedMessageSearchHitRecord.toUiModel(): ArchivedMessageSearchHitUiModel =
    ArchivedMessageSearchHitUiModel(
        messageId = messageId,
        conversationType = conversationType,
        targetId = targetId,
        conversationTitle = conversationTitle,
        avatarUrl = avatarUrl,
        senderId = senderId,
        senderName = senderName,
        content = content,
        messageType = messageType,
        sentAt = sentAt,
        createdAtIso = createdAtIso,
    )

@Immutable
enum class HomeFeedMode(val apiValue: String, val label: String) {
    RECOMMENDED("recommended", "Đề xuất"),
    NEARBY("nearby", "Khu vực"),
}

@Immutable
data class AttachedProductSummaryUiModel(
    val id: String,
    val title: String,
    val price: Long,
    val thumbnailUrl: String? = null,
)

data class FeedPostUiModel(
    val id: String,
    val authorId: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorAvatarUrl: String?,
    val authorIsVerifiedRealUser: Boolean = false,
    val content: String,
    val imageUrls: ImmutableList<String> = persistentListOf(),
    val videoUrl: String?,
    val videoThumbnailUrl: String?,
    val videoThumbnailMediaId: String?,
    val mediaType: String = "text",
    val postKind: String = "post",
    val visibility: String = "PUBLIC",
    val likesCount: Long,
    val commentsCount: Long,
    val viewsCount: Long = 0L,
    val isLiked: Boolean,
    val isBookmarked: Boolean = false,
    val isMine: Boolean = false,
    val createdAt: String,
    val province: String? = null,
    val distanceKm: Double? = null,
    val userReaction: String? = null,
    val reactionsCount: Map<String, Long> = emptyMap(),
    val allowDownload: Boolean = true,
    val musicId: String? = null,
    val hasMusic: Boolean = false,
    val attachedProductId: String? = null,
    val attachedProduct: AttachedProductSummaryUiModel? = null,
    val tags: ImmutableList<String> = persistentListOf(),
)

fun AttachedProductSummaryRecord.toUiModel(): AttachedProductSummaryUiModel = AttachedProductSummaryUiModel(
    id = id,
    title = title,
    price = price,
    thumbnailUrl = thumbnailUrl,
)

fun FeedPostRecord.toUiModel(): FeedPostUiModel = FeedPostUiModel(
    id = id,
    authorId = authorId,
    authorUsername = authorUsername,
    authorDisplayName = authorDisplayName,
    authorAvatarUrl = authorAvatarUrl,
    authorIsVerifiedRealUser = authorIsVerifiedRealUser,
    content = content,
    imageUrls = imageUrls.toImmutableList(),
    videoUrl = videoUrl,
    videoThumbnailUrl = videoThumbnailUrl ?: thumbnailUrl,
    videoThumbnailMediaId = videoThumbnailMediaId,
    mediaType = mediaType,
    postKind = postKind,
    visibility = visibility,
    likesCount = likesCount,
    commentsCount = commentsCount,
    isLiked = isLiked,
    isBookmarked = isBookmarked,
    createdAt = createdAt,
    allowDownload = allowDownload,
    musicId = musicId,
    hasMusic = hasMusic,
    attachedProductId = attachedProductId,
    attachedProduct = attachedProduct?.toUiModel(),
)

@Immutable
data class PostCommentUiModel(
    val id: String,
    val postId: String,
    val authorId: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorAvatarUrl: String?,
    val authorIsVerifiedRealUser: Boolean = false,
    val content: String,
    val createdAt: String,
    val relativeTimeLabel: String = "",
    val parentId: String? = null,
    val likesCount: Long = 0L,
    val isLiked: Boolean = false,
    val userReaction: String? = null,
    val reactionsCount: Map<String, Long> = emptyMap(),
)

fun PostCommentRecord.toUiModel(): PostCommentUiModel = PostCommentUiModel(
    id = id,
    postId = postId,
    authorId = authorId,
    authorUsername = authorUsername,
    authorDisplayName = authorDisplayName,
    authorAvatarUrl = authorAvatarUrl,
    authorIsVerifiedRealUser = authorIsVerifiedRealUser,
    content = content,
    createdAt = createdAt,
    relativeTimeLabel = formatRelativeTimeViShared(createdAt),
)

@Immutable
data class AnniversaryUiModel(
    val id: String,
    val coupleId: String,
    val title: String,
    val eventDate: String,
    val isRecurring: Boolean,
    val icon: String,
    val daysRemaining: Long,
)

@Immutable
data class MoodUiModel(
    val userId: String,
    val emoji: String,
    val statusText: String,
    val updatedAt: String,
)

@Immutable
data class FriendMoodStatusUiModel(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val emoji: String = "",
    val statusText: String = "",
    val updatedAt: String? = null,
    val isCouple: Boolean = false,
    val isOnline: Boolean = false,
)

fun FriendMoodStatusRecord.toUiModel(): FriendMoodStatusUiModel = FriendMoodStatusUiModel(
    userId = userId,
    username = username,
    displayName = displayName,
    avatarUrl = avatarUrl,
    emoji = emoji,
    statusText = statusText,
    updatedAt = updatedAt,
    isCouple = isCouple,
    isOnline = isOnline,
)

@Immutable
data class MoodPresetUiModel(
    val id: String,
    val emoji: String,
    val label: String,
)

@Immutable
data class CoupleMilestoneUiModel(
    val milestoneDays: Long,
    val iconKey: String,
    val title: String,
    val emoji: String,
    val unlocked: Boolean,
    val unlockedAt: String? = null,
)

fun CoupleMilestoneRecord.toUiModel(): CoupleMilestoneUiModel = CoupleMilestoneUiModel(
    milestoneDays = milestoneDays,
    iconKey = iconKey,
    title = title,
    emoji = emoji,
    unlocked = unlocked,
    unlockedAt = unlockedAt,
)

@Immutable
data class CoupleDashboardUiState(
    val isPaired: Boolean = false,
    val coupleStatus: String = "NONE",
    val loveDaysCount: Int = 0,
    val partnerId: String? = null,
    val partnerName: String? = null,
    val partnerUsername: String? = null,
    val partnerAvatarUrl: String? = null,
    val partnerIsVerified: Boolean = false,
    val inviteCode: String? = null,
    val marriedAt: String? = null,
    val frozenDays: Int? = null,
    val marriageConfirmedBy: ImmutableList<String> = persistentListOf(),
    val breakupRequestedAt: String? = null,
    val breakupRequestedBy: String? = null,
    val scheduledDeleteAt: String? = null,
    val reunionConfirmedBy: ImmutableList<String> = persistentListOf(),
    val nextMilestoneDays: Long? = null,
    val latestUnlockedMilestoneDays: Long? = null,
    val anniversaryYears: Int? = null,
    val milestones: ImmutableList<CoupleMilestoneUiModel> = persistentListOf(),
    val statusMessage: String? = null,
    val currentMood: MoodUiModel? = null,
    val moodPresets: ImmutableList<MoodPresetUiModel> = DefaultMoodPresets,
    val anniversaries: ImmutableList<AnniversaryUiModel> = persistentListOf(),
)

fun CoupleDashboardRecord.toUiState(): CoupleDashboardUiState = CoupleDashboardUiState(
    isPaired = isPaired,
    coupleStatus = coupleStatus,
    loveDaysCount = loveDaysCount.toInt().coerceAtLeast(0),
    partnerId = partnerId,
    partnerName = partnerName,
    partnerUsername = partnerUsername,
    partnerAvatarUrl = partnerAvatarUrl,
    partnerIsVerified = partnerIsVerified,
    inviteCode = inviteCode,
    marriedAt = marriedAt,
    frozenDays = frozenDays?.toInt()?.coerceAtLeast(0),
    marriageConfirmedBy = marriageConfirmedBy.toImmutableList(),
    breakupRequestedAt = breakupRequestedAt,
    breakupRequestedBy = breakupRequestedBy,
    scheduledDeleteAt = scheduledDeleteAt,
    reunionConfirmedBy = reunionConfirmedBy.toImmutableList(),
    nextMilestoneDays = nextMilestoneDays,
    latestUnlockedMilestoneDays = latestUnlockedMilestoneDays,
    anniversaryYears = anniversaryYears,
    milestones = milestones.map { it.toUiModel() }.toImmutableList(),
    statusMessage = statusMessage,
    currentMood = currentMood?.toUiModel(),
    anniversaries = anniversaries.map { it.toUiModel() }.toImmutableList(),
)

@Immutable
data class JournalMemoryUiModel(
    val id: String,
    val title: String,
    val note: String,
    val memoryDate: String,
    val mediaId: String,
    val aspectRatio: Float,
    val location: String,
    val isFavorite: Boolean,
)

fun JournalMemoryRecord.toUiModel(): JournalMemoryUiModel = JournalMemoryUiModel(
    id = id,
    title = title,
    note = note,
    memoryDate = memoryDate,
    mediaId = mediaId,
    aspectRatio = aspectRatio,
    location = location,
    isFavorite = isFavorite,
)

val DefaultMoodPresets: ImmutableList<MoodPresetUiModel> = persistentListOf(
    MoodPresetUiModel(id = "love", emoji = "🥰", label = "Đang nhớ bạn"),
    MoodPresetUiModel(id = "happy", emoji = "✨", label = "Vui vẻ"),
    MoodPresetUiModel(id = "cozy", emoji = "☕", label = "Thư giãn"),
    MoodPresetUiModel(id = "sleepy", emoji = "😴", label = "Buồn ngủ"),
    MoodPresetUiModel(id = "busy", emoji = "💻", label = "Đang bận"),
    MoodPresetUiModel(id = "miss", emoji = "🥺", label = "Cần ôm cái"),
)

fun UserProfileRecord.toUiModel(): UserProfileUiModel = UserProfileUiModel(
    id = id,
    username = username,
    displayName = displayName,
    avatarUrl = avatarUrl,
    coverUrl = coverUrl,
    bio = bio,
    moodStatus = moodStatus,
    nicknameForPartner = nicknameForPartner,
    birthday = birthday,
    gender = gender,
    profileTheme = profileTheme,
    isOnline = isOnline,
    isVerifiedRealUser = isVerifiedRealUser,
    isPrivate = isPrivate,
    phoneNumber = phoneNumber.orEmpty(),
    email = email.orEmpty(),
    lastSeenAt = lastSeenAt,
    createdAt = createdAt,
)

fun MessageRecord.toUiModel(): MessageUiModel = MessageUiModel(
    id = id,
    type = ChatMessageType.fromWire(messageType),
    senderId = senderId,
    senderName = senderName,
    content = content,
    replyToId = replyToId,
    replyPreview = replyPreview,
    replyToStory = parseStoryReplyQuote(replyToStoryJson),
    imageMediaIds = imageMediaIds.toImmutableList(),
    videoUrl = videoUrl,
    videoThumbnailMediaId = videoThumbnailMediaId,
    memoryTitle = memoryTitle,
    memoryDate = memoryDate,
    isMine = isMine,
    isLiked = isLiked,
    reactionEmoji = if (isLiked) "❤️" else null,
    isRecalled = isRecalled,
    deliveryStatus = if (id.startsWith("local-")) {
        MessageDeliveryStatus.SENDING
    } else {
        MessageDeliveryStatus.fromWire(deliveryStatus)
    },
    sentAt = formatChatTimeHhMmShared(sentAt),
    isEncrypted = isEncrypted,
    decryptError = decryptError,
)

fun AnniversaryRecord.toUiModel(): AnniversaryUiModel = AnniversaryUiModel(
    id = id,
    coupleId = coupleId,
    title = title,
    eventDate = eventDate,
    isRecurring = isRecurring,
    icon = icon,
    daysRemaining = daysRemaining,
)

fun MoodRecord.toUiModel(): MoodUiModel = MoodUiModel(
    userId = userId,
    emoji = emoji,
    statusText = statusText,
    updatedAt = updatedAt,
)

@Immutable
data class FriendLocationUiModel(
    val userId: String,
    val friendshipId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val relationType: String,
    val isOnline: Boolean,
    val isVerifiedRealUser: Boolean = false,
    val moodEmoji: String,
    val moodText: String,
    val latitude: Double,
    val longitude: Double,
    val cityDistrict: String,
    val distanceKm: Double?,
    val isSharingEnabled: Boolean,
    val updatedAt: String,
)

@Immutable
data class PendingFriendRequestUiModel(
    val id: String,
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val isOnline: Boolean,
    val isVerifiedRealUser: Boolean = false,
    val relationType: String,
    val bio: String,
    val moodEmoji: String,
    val moodText: String,
    val createdAt: String,
)

@Immutable
data class UserSearchUiModel(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val bio: String,
    val isOnline: Boolean,
    val isVerifiedRealUser: Boolean = false,
    val isPrivate: Boolean = false,
    val relationStatus: String,
    val relationType: String?,
    val moodEmoji: String,
    val moodText: String,
    val friendshipId: String?,
)

    @Immutable
data class MyLocationUiModel(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val cityDistrict: String = "",
    val isSharingEnabled: Boolean = true,
    val updatedAt: String = "",
)

fun FriendLocationInfo.toUiModel(): FriendLocationUiModel = FriendLocationUiModel(
    userId = userId,
    friendshipId = friendshipId,
    username = username,
    displayName = displayName,
    avatarUrl = avatarUrl,
    relationType = relationType,
    isOnline = isOnline,
    isVerifiedRealUser = isVerifiedRealUser,
    moodEmoji = moodEmoji,
    moodText = moodText,
    latitude = latitude,
    longitude = longitude,
    cityDistrict = cityDistrict,
    distanceKm = distanceKm,
    isSharingEnabled = isSharingEnabled,
    updatedAt = updatedAt,
)

fun PendingFriendRequestRecord.toUiModel(): PendingFriendRequestUiModel =
    PendingFriendRequestUiModel(
        id = id,
        userId = userId,
        username = username,
        displayName = displayName,
        avatarUrl = avatarUrl,
        isOnline = isOnline,
        isVerifiedRealUser = isVerifiedRealUser,
        relationType = relationType,
        bio = bio,
        moodEmoji = moodEmoji,
        moodText = moodText,
        createdAt = createdAt,
    )

fun UserSearchRecord.toUiModel(): UserSearchUiModel = UserSearchUiModel(
    id = id,
    username = username,
    displayName = displayName,
    avatarUrl = avatarUrl,
    bio = bio,
    isOnline = isOnline,
    isVerifiedRealUser = isVerifiedRealUser,
    isPrivate = isPrivate,
    relationStatus = relationStatus,
    relationType = relationType,
    moodEmoji = moodEmoji,
    moodText = moodText,
    friendshipId = friendshipId,
)

fun UserLocationRecord.toUiModel(): MyLocationUiModel = MyLocationUiModel(
    latitude = latitude,
    longitude = longitude,
    cityDistrict = cityDistrict,
    isSharingEnabled = isSharingEnabled,
    updatedAt = updatedAt,
)

@Immutable
enum class ConversationFilter(val label: String) {
    ALL("Tất cả"),
    DIRECT("Cá nhân"),
    GROUP("Nhóm"),
}

@Immutable
sealed interface ActiveConversationTarget {
    @Immutable
    data class Direct(val partner: ChatPartnerUiModel) : ActiveConversationTarget

    @Immutable
    data class Group(val group: GroupSummaryUiModel) : ActiveConversationTarget
}

@Immutable
data class GroupSummaryUiModel(
    val id: String,
    val name: String,
    val description: String,
    val avatarUrl: String?,
    val groupType: String, // "COMMUNITY" | "PRIVATE" | "CHAT"
    val inviteCode: String,
    val ownerId: String,
    val membersCount: Long,
    val myRole: String?,
    val isMember: Boolean,
    val lastMessagePreview: String? = null,
    val lastMessageAt: String? = null,
    val lastMessageAtMs: Long = 0L,
    val unreadCount: Int = 0,
    val createdAt: String,
) {
    val isPrivateGroup: Boolean get() = groupType.equals("PRIVATE", ignoreCase = true)
    val isChatGroup: Boolean get() = groupType.equals("CHAT", ignoreCase = true)
}

@Immutable
data class GroupMemberUiModel(
    val userId: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val isVerifiedRealUser: Boolean = false,
    val isOnline: Boolean = false,
    val role: String,
    val joinedAt: String,
)

data class GroupFeedEntryUiModel(
    val id: String,
    val groupId: String,
    val authorId: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorAvatarUrl: String?,
    val authorIsVerifiedRealUser: Boolean = false,
    val entryKind: String, // "POST" | "CHAT"
    val content: String,
    val imageUrls: ImmutableList<String> = persistentListOf(),
    val videoUrl: String?,
    val videoThumbnailUrl: String?,
    val videoThumbnailMediaId: String?,
    val replyToId: String? = null,
    val replyPreview: String? = null,
    val isRecalled: Boolean = false,
    val commentsCount: Long,
    val createdAt: String,
) {
    fun toFeedPostUiModel(): FeedPostUiModel = FeedPostUiModel(
        id = id,
        authorId = authorId,
        authorUsername = authorUsername,
        authorDisplayName = authorDisplayName,
        authorAvatarUrl = authorAvatarUrl,
        authorIsVerifiedRealUser = authorIsVerifiedRealUser,
        content = content,
        imageUrls = imageUrls,
        videoUrl = videoUrl,
        videoThumbnailUrl = videoThumbnailUrl,
        videoThumbnailMediaId = videoThumbnailMediaId,
        likesCount = 0L,
        commentsCount = commentsCount,
        isLiked = false,
        createdAt = createdAt,
    )

    fun toChatMessageUiModel(currentUserId: String): MessageUiModel {
        if (isRecalled) {
            return MessageUiModel(
                id = id,
                type = ChatMessageType.TEXT,
                senderId = authorId,
                senderName = authorDisplayName.ifBlank { authorUsername },
                content = "Tin nhắn đã bị thu hồi",
                replyToId = null,
                replyPreview = null,
                imageMediaIds = persistentListOf(),
                videoUrl = null,
                videoThumbnailMediaId = null,
                memoryTitle = null,
                memoryDate = null,
                isMine = authorId.equals(currentUserId, ignoreCase = true),
                isLiked = false,
                isRecalled = true,
                sentAt = formatChatTimeHhMmShared(createdAt),
                isEncrypted = false,
            )
        }
        val msgType = when {
            !videoUrl.isNullOrBlank() -> ChatMessageType.VIDEO
            imageUrls.isNotEmpty() -> ChatMessageType.IMAGE_GROUP
            else -> ChatMessageType.TEXT
        }
        return MessageUiModel(
            id = id,
            type = msgType,
            senderId = authorId,
            senderName = authorDisplayName.ifBlank { authorUsername },
            content = content,
            replyToId = replyToId,
            replyPreview = replyPreview,
            imageMediaIds = imageUrls,
            videoUrl = videoUrl,
            videoThumbnailMediaId = videoThumbnailMediaId,
            memoryTitle = null,
            memoryDate = null,
            isMine = authorId.equals(currentUserId, ignoreCase = true),
            isLiked = false,
            isRecalled = false,
            sentAt = formatChatTimeHhMmShared(createdAt),
            isEncrypted = false,
        )
    }
}

fun GroupSummaryRecord.toUiModel(): GroupSummaryUiModel = GroupSummaryUiModel(
    id = id,
    name = name,
    description = description,
    avatarUrl = avatarUrl,
    groupType = groupType,
    inviteCode = inviteCode,
    ownerId = ownerId,
    membersCount = membersCount,
    myRole = myRole,
    isMember = isMember,
    lastMessagePreview = lastMessagePreview,
    lastMessageAt = lastMessageAt,
    lastMessageAtMs = parseIsoTimestampMillisShared(lastMessageAt ?: createdAt),
    createdAt = createdAt,
)

fun GroupMemberRecord.toUiModel(): GroupMemberUiModel = GroupMemberUiModel(
    userId = userId,
    username = username,
    displayName = displayName,
    avatarUrl = avatarUrl,
    isVerifiedRealUser = isVerifiedRealUser,
    isOnline = isOnline,
    role = role,
    joinedAt = joinedAt,
)

fun GroupFeedEntryRecord.toUiModel(): GroupFeedEntryUiModel = GroupFeedEntryUiModel(
    id = id,
    groupId = groupId,
    authorId = authorId,
    authorUsername = authorUsername,
    authorDisplayName = authorDisplayName,
    authorAvatarUrl = authorAvatarUrl,
    authorIsVerifiedRealUser = authorIsVerifiedRealUser,
    entryKind = entryKind,
    content = content,
    imageUrls = imageUrls.toImmutableList(),
    videoUrl = videoUrl,
    videoThumbnailUrl = videoThumbnailUrl,
    videoThumbnailMediaId = videoThumbnailMediaId,
    replyToId = replyToId,
    replyPreview = replyPreview,
    isRecalled = isRecalled,
    commentsCount = commentsCount,
    createdAt = createdAt,
)

private val AllowedNotificationTypes: Set<String> = setOf(
    "POST_LIKE",
    "POST_REACTION",
    "POST_COMMENT",
    "COMMENT_REPLY",
    "MENTION",
    "POST_MENTION",
    "FRIEND_REQUEST",
    "COUPLE_REQUEST",
    "POST_MODERATION",
    "ACCOUNT_MODERATION",
    "SYSTEM_NOTICE",
    "APP_UPDATE",
    "SECURITY_ALERT",
)

private val InteractionNotificationTypes: Set<String> = setOf(
    "POST_LIKE",
    "POST_REACTION",
    "POST_COMMENT",
    "COMMENT_REPLY",
    "MENTION",
    "POST_MENTION",
)

private val SystemNotificationTypes: Set<String> = setOf(
    "POST_MODERATION",
    "ACCOUNT_MODERATION",
    "SYSTEM_NOTICE",
    "APP_UPDATE",
    "SECURITY_ALERT",
)

fun isAllowedNotificationType(rawType: String): Boolean =
    rawType.trim().uppercase() in AllowedNotificationTypes

fun isInteractionNotificationType(rawType: String): Boolean =
    rawType.trim().uppercase() in InteractionNotificationTypes

fun isSystemNotificationType(rawType: String): Boolean =
    rawType.trim().uppercase() in SystemNotificationTypes

const val NOTIFICATION_RETENTION_DAYS: Long = 30L
private const val NOTIFICATION_MAX_AGE_MS: Long = NOTIFICATION_RETENTION_DAYS * 24L * 60L * 60L * 1000L

/**
 * Returns true if the notification timestamp is within the 30-day display retention window.
 * If the timestamp cannot be parsed, keep the item to avoid accidentally hiding valid entries.
 */
fun isWithinNotificationRetention(
    createdAtIso: String?,
    nowMs: Long = System.currentTimeMillis(),
): Boolean {
    val tsMs = parseIsoTimestampMillisShared(createdAtIso)
    if (tsMs <= 0L) return true
    return (nowMs - tsMs) <= NOTIFICATION_MAX_AGE_MS
}

@Immutable
data class NotificationUiModel(
    val id: String,
    val notificationType: String, // POST_LIKE | POST_COMMENT | FRIEND_REQUEST | COUPLE_REQUEST
    val actorId: String,
    val actorUsername: String,
    val actorDisplayName: String,
    val actorAvatarUrl: String?,
    val actorIsVerifiedRealUser: Boolean,
    val postId: String?,
    val commentId: String?,
    val referenceId: String?,
    val previewText: String,
    val isRead: Boolean,
    val createdAt: String,
    val relativeTimeLabel: String = "",
)

fun NotificationRecord.toUiModel(): NotificationUiModel = NotificationUiModel(
    id = id,
    notificationType = notificationType,
    actorId = actorId,
    actorUsername = actorUsername,
    actorDisplayName = actorDisplayName,
    actorAvatarUrl = actorAvatarUrl,
    actorIsVerifiedRealUser = actorIsVerifiedRealUser,
    postId = postId,
    commentId = commentId,
    referenceId = referenceId,
    previewText = previewText,
    isRead = isRead,
    createdAt = createdAt,
    relativeTimeLabel = formatRelativeTimeViShared(createdAt),
)

data class PublicUserProfileUiModel(
    val id: String,
    val displayName: String,
    val username: String,
    val avatarUrl: String?,
    val coverUrl: String?,
    val bio: String,
    val isVerified: Boolean,
    val isPrivate: Boolean,
    val isOnline: Boolean,
    val relationStatus: String, // "SELF" | "FRIEND" | "PARTNER" | "PENDING" | "NONE"
    val pendingDirection: String?, // "PENDING_SENT" | "PENDING_RECEIVED"
    val friendshipId: String?,
    val posts: ImmutableList<FeedPostUiModel>,
)

fun PublicUserProfileRecord.toUiModel(): PublicUserProfileUiModel = PublicUserProfileUiModel(
    id = id,
    displayName = displayName,
    username = username,
    avatarUrl = avatarUrl,
    coverUrl = coverUrl,
    bio = bio,
    isVerified = isVerified,
    isPrivate = isPrivate,
    isOnline = isOnline,
    relationStatus = relationStatus.trim().uppercase(),
    pendingDirection = pendingDirection?.trim()?.uppercase(),
    friendshipId = friendshipId,
    posts = posts.map { it.toUiModel() }.toImmutableList(),
)

@Immutable
data class MarketSellerUiModel(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val isVerified: Boolean,
    val sellerTier: String = "personal",
    val shopName: String? = null,
    val sellerRatingAvg: Double = 0.0,
    val sellerRatingCount: Int = 0,
)

@Immutable
data class MarketItemUiModel(
    val id: String,
    val sellerId: String,
    val title: String,
    val description: String,
    val price: Long,
    val category: String,
    val conditionStatus: String,
    val locationText: String?,
    val mediaUrls: List<String>,
    val status: String,
    val createdAt: String,
    val updatedAt: String,
    val seller: MarketSellerUiModel,
    val isMine: Boolean,
)

@Immutable
data class SellerReviewUiModel(
    val id: String,
    val sellerId: String,
    val reviewerId: String,
    val reviewerUsername: String,
    val reviewerDisplayName: String,
    val reviewerAvatarUrl: String?,
    val reviewerIsVerified: Boolean,
    val itemId: String?,
    val rating: Int,
    val comment: String?,
    val createdAt: String,
)

@Immutable
data class SellerReviewsSummaryUiModel(
    val sellerId: String,
    val sellerRatingAvg: Double,
    val sellerRatingCount: Int,
    val reviews: ImmutableList<SellerReviewUiModel> = persistentListOf(),
)

@Immutable
data class ProSellerStatusUiModel(
    val sellerTier: String = "personal",
    val shopName: String? = null,
    val shopCategory: String? = null,
    val shopDescription: String? = null,
    val isVerified: Boolean = false,
    val sellerRatingAvg: Double = 0.0,
    val sellerRatingCount: Int = 0,
    val latestApplicationStatus: String? = null,
    val adminNote: String? = null,
)

@Immutable
data class SystemNotificationUiModel(
    val id: String,
    val userId: String,
    val category: String,
    val title: String,
    val body: String,
    val metadataJson: String,
    val isRead: Boolean,
    val createdAt: String,
)

fun uniffi.soullink_core.SystemNotificationRecord.toUiModel(): SystemNotificationUiModel =
    SystemNotificationUiModel(
        id = id,
        userId = userId,
        category = category,
        title = title,
        body = body,
        metadataJson = metadataJson,
        isRead = isRead,
        createdAt = createdAt,
    )

@Immutable
data class LiveRoomUiModel(
    val id: String,
    val hostUserId: String,
    val hostUsername: String,
    val hostDisplayName: String,
    val hostAvatarUrl: String?,
    val hostIsVerifiedRealUser: Boolean,
    val title: String,
    val viewerCount: Int,
    val likeCount: Long,
    val startedAt: String,
    val isActive: Boolean,
)

private val liveChatMessageIdSeq = java.util.concurrent.atomic.AtomicLong(0L)

@Immutable
data class LiveChatMessageUiModel(
    val id: String = "live_msg_${liveChatMessageIdSeq.incrementAndGet()}",
    val roomId: String,
    val senderId: String,
    val senderName: String,
    val senderAvatar: String?,
    val text: String,
    val createdAt: String,
)

fun uniffi.soullink_core.LiveRoomRecord.toUiModel(): LiveRoomUiModel =
    LiveRoomUiModel(
        id = id,
        hostUserId = hostUserId,
        hostUsername = hostUsername,
        hostDisplayName = hostDisplayName,
        hostAvatarUrl = hostAvatarUrl,
        hostIsVerifiedRealUser = hostIsVerifiedRealUser,
        title = title,
        viewerCount = viewerCount,
        likeCount = likeCount,
        startedAt = startedAt,
        isActive = isActive,
    )

fun uniffi.soullink_core.LiveChatMessageRecord.toUiModel(): LiveChatMessageUiModel =
    LiveChatMessageUiModel(
        roomId = roomId,
        senderId = senderId,
        senderName = senderName,
        senderAvatar = senderAvatar,
        text = text,
        createdAt = createdAt,
    )
