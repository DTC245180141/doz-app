package com.soullink.android.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import com.soullink.android.BuildConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.soullink.android.SoulLinkApplication
import com.soullink.android.location.LocationTracker
import com.soullink.android.service.SoulLinkEngineProvider
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.ui.components.MediaEditorResult
import com.soullink.android.ui.components.MediaFilterDraft
import com.soullink.android.ui.components.StoryItemUiModel
import com.soullink.android.ui.components.StoryMediaType
import com.soullink.android.ui.components.StoryUserBucketUiModel
import com.soullink.android.ui.components.toUiModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.isNetworkOrGatewayError
import com.soullink.android.ui.diagnostic.toAppDiagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.media.BackgroundMediaJobKind
import com.soullink.android.ui.media.BackgroundMediaUploadRequest
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.MediaDownloadManager
import com.soullink.android.ui.components.InAppBannerCategory
import com.soullink.android.ui.components.InAppBannerNotification
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.PhotoEditSpec
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.VideoEditSpec
import com.soullink.android.ui.media.VideoExportQuality
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.model.ActiveConversationTarget
import com.soullink.android.ui.model.AnniversaryUiModel
import com.soullink.android.ui.model.ArchivedConversationUiModel
import com.soullink.android.ui.model.ChatPartnerUiModel
import com.soullink.android.ui.model.CoupleDashboardUiState
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.FriendLocationUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.HomeFeedMode
import com.soullink.android.ui.model.JournalMemoryUiModel
import com.soullink.android.ui.model.AttachedProductSummaryUiModel
import com.soullink.android.ui.model.FriendMoodStatusUiModel
import com.soullink.android.ui.model.MarketItemUiModel
import com.soullink.android.ui.model.MarketSellerUiModel
import com.soullink.android.ui.model.MessageUiModel
import com.soullink.android.ui.model.MoodUiModel
import com.soullink.android.ui.model.MyLocationUiModel
import com.soullink.android.ui.model.NotificationUiModel
import com.soullink.android.ui.model.PendingFriendRequestUiModel
import com.soullink.android.ui.model.PostCommentUiModel
import com.soullink.android.ui.model.ProSellerStatusUiModel
import com.soullink.android.ui.model.SellerReviewUiModel
import com.soullink.android.ui.model.LiveChatMessageUiModel
import com.soullink.android.ui.model.LiveRoomUiModel
import com.soullink.android.ui.model.SellerReviewsSummaryUiModel
import com.soullink.android.ui.model.SystemNotificationUiModel
import com.soullink.android.ui.model.UserProfileUiModel
import com.soullink.android.ui.model.parseIsoTimestampMillisShared
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.model.toUiState
import com.soullink.android.ui.preferences.SoulLinkPreferences
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import org.json.JSONObject
import uniffi.soullink_core.ChatThreadState
import java.util.Locale
import uniffi.soullink_core.CoreDiagnosticError
import uniffi.soullink_core.CoreEvent
import uniffi.soullink_core.CoreEventListener
import uniffi.soullink_core.DiagnosticScope
import uniffi.soullink_core.FeedStateRecord
import uniffi.soullink_core.MilestoneCelebrationRecord
import uniffi.soullink_core.PinSecurityStateRecord
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.WsConnectionState

private val sessionTokenRefreshMutex = Mutex()

@Volatile
private var lastSessionTokenRefreshSuccessMs: Long = 0L
private const val SESSION_TOKEN_REFRESH_DEBOUNCE_MS = 2_000L

/**
 * Điều phối gọi `engine.refreshSessionToken()` qua Mutex chung để tránh nhiều request 401
 * đồng thời refresh trùng và ghi đè token vừa cấp mới.
 */
internal suspend fun refreshSessionTokenLocked(
    engine: SoulLinkEngine,
    requestStartedAtMs: Long,
): Result<Unit> = sessionTokenRefreshMutex.withLock {
    val now = System.currentTimeMillis()
    if (lastSessionTokenRefreshSuccessMs > requestStartedAtMs ||
        (lastSessionTokenRefreshSuccessMs > 0L && now - lastSessionTokenRefreshSuccessMs < SESSION_TOKEN_REFRESH_DEBOUNCE_MS)
    ) {
        return@withLock Result.success(Unit)
    }
    val result = withContext(Dispatchers.IO) {
        runCatching {
            engine.refreshSessionToken()
            Unit
        }
    }
    if (result.isSuccess) {
        lastSessionTokenRefreshSuccessMs = System.currentTimeMillis()
    }
    result
}

/**
 * ViewModel trung tâm kết hợp [SavedStateHandle] cho toàn bộ ứng dụng Soul-Link:
 *
 * 1. **Giữ trạng thái xuyên Configuration Change (xoay màn hình, đổi Sáng/Tối, gập/mở):**
 *    - Lưu `engine`, dữ liệu Feed, Story, Chat, Couple, Bạn bè, Hồ sơ trong RAM của ViewModel
 *      để chuyển tab hoặc thoát ra Home/Recents quay lại KHÔNG bao giờ phải tải lại từ đầu.
 *
 * 2. **Khôi phục trạng thái sau Process Death (hệ điều hành thu hồi tiến trình nền):**
 *    - Toàn bộ thông tin điều hướng nhẹ (`selectedTab`, `tabBackStack`, phòng chat đang mở
 *      `activeConversation`, nhóm đang xem `activeCommunityGroup`, `showAlbumOverlay`),
 *      vị trí cuộn (`LazyListState` index & offset) và nội dung đang nhập dở (`feedDraft`,
 *      `chatDrafts`) được ghi vào [SavedStateHandle] dưới dạng kiểu nguyên thủy / Bundle nhỏ gọn
 *      (< vài KB, tránh TransactionTooLargeException).
 */
class SoulLinkStateViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext

    val engine: SoulLinkEngine = SoulLinkEngineProvider.get(appContext)
    val feedTracker = com.soullink.android.ui.media.FeedTracker(engine, viewModelScope)

    // -------------------------------------------------------------------------
    // Trạng thái điều hướng (SavedStateHandle -> sống sót sau Process Death)
    // -------------------------------------------------------------------------

    var selectedTab by mutableIntStateOf(
        savedStateHandle.get<Int>(KEY_SELECTED_TAB) ?: 0
    )
        private set

    private var tabBackStack: List<Int> =
        savedStateHandle.get<ArrayList<Int>>(KEY_TAB_BACK_STACK)?.toList() ?: emptyList()

    var showAlbumOverlay by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_ALBUM_OVERLAY) ?: false
    )
        private set

    // Trạng thái mở màn hình con "Cài đặt & Bảo mật" từ góc trên phải tab Hồ sơ
    var showProfileSettings by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_PROFILE_SETTINGS) ?: false
    )
        private set

    // Trạng thái mở màn hình con "Kho lưu trữ Story" từ góc trên phải tab Hồ sơ
    var showStoryArchive by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_STORY_ARCHIVE) ?: false
    )
        private set

    // Trạng thái mở màn hình con "Nội dung đã lưu & đã thích" trong tab Hồ sơ
    var showSavedAndLiked by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_SAVED_AND_LIKED) ?: false
    )
        private set

    // Trạng thái mở màn hình con "Không gian Couple & Hẹn hò" trong tab Hồ sơ
    var showCoupleSubScreen by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_COUPLE_SUB_SCREEN) ?: false
    )
        private set

    var coupleSubScreenOriginTab by mutableStateOf<Int?>(null)

    var pendingOpenCccdVerification by mutableStateOf(false)

    // Trạng thái mở màn hình con "Kho lưu trữ tin nhắn" trong Tin nhắn
    var showMessageArchive by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_MESSAGE_ARCHIVE) ?: false
    )
        private set

    // Trạng thái mở màn hình Tin nhắn từ góc trên phải Trang chủ hoặc nút nhắn tin nhanh
    var showMessagesScreen by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_MESSAGES_SCREEN) ?: false
    )
        private set

    // Trạng thái mở màn hình con Bạn bè & Tìm kiếm (FriendsAreaScreen)
    var showFriendsScreen by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_FRIENDS_SCREEN) ?: false
    )
        private set

    // Trạng thái mở màn hình Trình phát nhạc (MusicScreen)
    var showMusicScreen by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHOW_MUSIC_SCREEN) ?: false
    )
        private set

    var pendingScrollToMessageId by mutableStateOf<String?>(null)

    var activeConversation by mutableStateOf(restoreActiveConversation())
        private set

    var activeCommunityGroup by mutableStateOf(restoreActiveCommunityGroup())
        private set

    // -------------------------------------------------------------------------
    // Trạng thái nhập dở & vị trí cuộn (SavedStateHandle -> sống sót Process Death)
    // -------------------------------------------------------------------------

    var feedDraftContent by mutableStateOf(
        savedStateHandle.get<String>(KEY_FEED_DRAFT).orEmpty()
    )
        private set

    // -------------------------------------------------------------------------
    // Trạng thái soạn bài & xử lý/nén video trên Trang chủ (sống xuyên xoay màn hình & chuyển tab)
    // -------------------------------------------------------------------------

    var feedRawPickedDraft by mutableStateOf<MediaFilterDraft?>(
        restoreMediaDraft(KEY_FEED_RAW_MEDIA_URI, KEY_FEED_RAW_MEDIA_IS_VIDEO)
    )
        private set

    var feedSelectedMedia by mutableStateOf<MediaFilterDraft?>(
        restoreMediaDraft(KEY_FEED_SELECTED_MEDIA_URI, KEY_FEED_SELECTED_MEDIA_IS_VIDEO)
    )
    var feedSelectedImages by mutableStateOf<List<MediaFilterDraft.Photo>>(emptyList())
    var feedDraftPostKind by mutableStateOf("post")
        private set

    var feedDraftVisibility by mutableStateOf(
        savedStateHandle.get<String>(KEY_FEED_DRAFT_VISIBILITY)?.takeIf { it.isNotBlank() } ?: "public"
    )
        private set

    var feedEditingMedia by mutableStateOf<MediaFilterDraft?>(
        restoreMediaDraft(KEY_FEED_EDITING_MEDIA_URI, KEY_FEED_EDITING_MEDIA_IS_VIDEO)
    )
        private set

    var feedSelectedMediaType by mutableStateOf<String?>(
        savedStateHandle.get<String>(KEY_FEED_SELECTED_MEDIA_TYPE)
    )
        private set

    var feedCachedMediaFilePath by mutableStateOf<String?>(
        savedStateHandle.get<String>(KEY_FEED_CACHED_MEDIA_PATH)
    )
        private set

    var feedIsMediaPreExported by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_FEED_IS_PRE_EXPORTED) ?: false
    )
        private set

    var feedSelectedFilter by mutableStateOf(
        SoulLinkFilterPreset.entries.firstOrNull {
            it.id == savedStateHandle.get<String>(KEY_FEED_FILTER_ID)
        } ?: SoulLinkFilterPreset.ORIGINAL
    )
        private set

    var feedSelectedMusicTrackId by mutableStateOf<String?>(
        savedStateHandle.get<String>(KEY_FEED_MUSIC_TRACK_ID)
    )
        private set

    var feedCachedVideoSizeBytes by mutableLongStateOf(
        savedStateHandle.get<Long>(KEY_FEED_VIDEO_SIZE_BYTES) ?: 0L
    )
        private set

    var feedCachedVideoDurationMs by mutableLongStateOf(
        savedStateHandle.get<Long>(KEY_FEED_VIDEO_DURATION_MS) ?: 0L
    )
        private set

    var feedCachedVideoWidth by mutableIntStateOf(
        savedStateHandle.get<Int>(KEY_FEED_VIDEO_WIDTH) ?: 0
    )
        private set

    var feedCachedVideoHeight by mutableIntStateOf(
        savedStateHandle.get<Int>(KEY_FEED_VIDEO_HEIGHT) ?: 0
    )
        private set

    var feedShowStoryCreator by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_FEED_SHOW_STORY_CREATOR) ?: false
    )
        private set

    var feedShowInAppCamera by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_FEED_SHOW_IN_APP_CAMERA) ?: false
    )
        private set

    var feedLastPhotoSpec by mutableStateOf<PhotoEditSpec?>(null)
        private set

    var feedLastVideoSpec by mutableStateOf<VideoEditSpec?>(null)
        private set

    var feedExportedVideoThumbBytes by mutableStateOf<ByteArray?>(null)
        private set

    var feedSelectedVideoQuality by mutableStateOf(
        VideoExportQuality.fromNameOrNull(savedStateHandle.get<String>(KEY_FEED_VIDEO_EXPORT_QUALITY))
            ?: NetworkStateMonitor.currentDefaultVideoExportQuality()
    )
        private set

    var feedHasManualVideoQualityOverride by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_FEED_VIDEO_QUALITY_MANUAL) ?: false
    )
        private set

    var isPublishingFeedPost by mutableStateOf(false)
        private set

    var feedPublishButtonLabel by mutableStateOf<String?>(null)
        private set

    var feedPublishProgress by mutableStateOf<Float?>(null)
        private set

    var feedPublishStatusMessage by mutableStateOf<String?>(null)

    val globalUploadState: StateFlow<GlobalVideoUploadState> = MediaTaskCoordinator.globalUploadState

    private val feedPublishMutex = Mutex()
    private val inFlightProductInquiries = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var activeFeedPublishKey: String? = null

    var feedScrollIndex: Int
        get() = savedStateHandle.get<Int>(KEY_FEED_SCROLL_INDEX) ?: 0
        private set(value) {
            savedStateHandle[KEY_FEED_SCROLL_INDEX] = value
        }

    var feedScrollOffset: Int
        get() = savedStateHandle.get<Int>(KEY_FEED_SCROLL_OFFSET) ?: 0
        private set(value) {
            savedStateHandle[KEY_FEED_SCROLL_OFFSET] = value
        }

    var pickerScrollIndex: Int
        get() = savedStateHandle.get<Int>(KEY_PICKER_SCROLL_INDEX) ?: 0
        private set(value) {
            savedStateHandle[KEY_PICKER_SCROLL_INDEX] = value
        }

    var pickerScrollOffset: Int
        get() = savedStateHandle.get<Int>(KEY_PICKER_SCROLL_OFFSET) ?: 0
        private set(value) {
            savedStateHandle[KEY_PICKER_SCROLL_OFFSET] = value
        }

    var coupleScrollIndex: Int
        get() = savedStateHandle.get<Int>(KEY_COUPLE_SCROLL_INDEX) ?: 0
        private set(value) {
            savedStateHandle[KEY_COUPLE_SCROLL_INDEX] = value
        }

    var coupleScrollOffset: Int
        get() = savedStateHandle.get<Int>(KEY_COUPLE_SCROLL_OFFSET) ?: 0
        private set(value) {
            savedStateHandle[KEY_COUPLE_SCROLL_OFFSET] = value
        }

    var friendsScrollIndex: Int
        get() = savedStateHandle.get<Int>(KEY_FRIENDS_SCROLL_INDEX) ?: 0
        private set(value) {
            savedStateHandle[KEY_FRIENDS_SCROLL_INDEX] = value
        }

    var friendsScrollOffset: Int
        get() = savedStateHandle.get<Int>(KEY_FRIENDS_SCROLL_OFFSET) ?: 0
        private set(value) {
            savedStateHandle[KEY_FRIENDS_SCROLL_OFFSET] = value
        }

    var profileScrollOffset: Int
        get() = savedStateHandle.get<Int>(KEY_PROFILE_SCROLL_OFFSET) ?: 0
        private set(value) {
            savedStateHandle[KEY_PROFILE_SCROLL_OFFSET] = value
        }

    // Lưu bản nháp tin nhắn theo từng phòng chat (key = "direct:<userId>" hoặc "group:<groupId>")
    private val chatDraftBundle: Bundle =
        savedStateHandle.get<Bundle>(KEY_CHAT_DRAFTS_BUNDLE)?.let { Bundle(it) } ?: Bundle()

    // Lưu vị trí cuộn tin nhắn theo từng phòng chat
    private val chatScrollBundle: Bundle =
        savedStateHandle.get<Bundle>(KEY_CHAT_SCROLL_BUNDLE)?.let { Bundle(it) } ?: Bundle()

    // -------------------------------------------------------------------------
    // Bộ nhớ đệm dữ liệu trong ViewModel (không tải lại khi chuyển tab / quay lại)
    // -------------------------------------------------------------------------

    var profile by mutableStateOf(emptyUserProfileSnapshot())
    var cachedFriends by mutableStateOf<ImmutableList<FriendLocationUiModel>>(persistentListOf())
    var chatGroups by mutableStateOf<ImmutableList<GroupSummaryUiModel>>(persistentListOf())
    var archivedConversations by mutableStateOf<ImmutableList<ArchivedConversationUiModel>>(persistentListOf())
    var directMessagesByPeer by mutableStateOf<Map<String, ImmutableList<MessageUiModel>>>(emptyMap())
    var groupMessagesById by mutableStateOf<Map<String, ImmutableList<MessageUiModel>>>(emptyMap())
    private val _directMessagesFlow = MutableStateFlow<Map<String, ImmutableList<MessageUiModel>>>(emptyMap())
    val directMessagesFlow: StateFlow<Map<String, ImmutableList<MessageUiModel>>> = _directMessagesFlow.asStateFlow()
    private val _groupMessagesFlow = MutableStateFlow<Map<String, ImmutableList<MessageUiModel>>>(emptyMap())
    val groupMessagesFlow: StateFlow<Map<String, ImmutableList<MessageUiModel>>> = _groupMessagesFlow.asStateFlow()
    var replyingTo by mutableStateOf<MessageUiModel?>(null)

    var coupleState by mutableStateOf(CoupleDashboardUiState())
    var albumMemories by mutableStateOf<ImmutableList<JournalMemoryUiModel>>(persistentListOf())
    var hasLoadedDashboardOnce by mutableStateOf(false)
    @Volatile
    var cachedPinSecurityState: PinSecurityStateRecord? = null

    var feedPosts by mutableStateOf<ImmutableList<FeedPostUiModel>>(persistentListOf())
    var clipPosts by mutableStateOf<ImmutableList<FeedPostUiModel>>(persistentListOf())
    var isLoadingClips by mutableStateOf(false)
    var hasLoadedClipsOnce by mutableStateOf(false)
    var savedPosts by mutableStateOf<ImmutableList<FeedPostUiModel>>(persistentListOf())
    var likedPosts by mutableStateOf<ImmutableList<FeedPostUiModel>>(persistentListOf())
    var storyBuckets by mutableStateOf<ImmutableList<StoryUserBucketUiModel>>(persistentListOf())
    var archivedStories by mutableStateOf<ImmutableList<StoryItemUiModel>>(persistentListOf())
    var notifications by mutableStateOf<ImmutableList<NotificationUiModel>>(persistentListOf())
    var unreadNotificationsCount by mutableIntStateOf(0)
    var systemNotifications by mutableStateOf<ImmutableList<SystemNotificationUiModel>>(persistentListOf())
    var unreadSystemNotificationsCount by mutableIntStateOf(0)

    var activeInAppBanner by mutableStateOf<InAppBannerNotification?>(null)
        private set

    fun showInAppBanner(banner: InAppBannerNotification) {
        activeInAppBanner = banner
    }

    fun dismissInAppBanner() {
        activeInAppBanner = null
    }
    var activeLiveRooms by mutableStateOf<ImmutableList<LiveRoomUiModel>>(persistentListOf())
    var activeLiveRoom by mutableStateOf<LiveRoomUiModel?>(null)
    var liveChatMessages by mutableStateOf<ImmutableList<LiveChatMessageUiModel>>(persistentListOf())
    var liveHeartBurstCount by mutableIntStateOf(0)
    val liveSignalEvents = kotlinx.coroutines.flow.MutableSharedFlow<CoreEvent>(extraBufferCapacity = 64)

    fun findActiveLiveRoomForUser(userId: String): LiveRoomUiModel? {
        val clean = userId.trim()
        if (clean.isEmpty()) return null
        return activeLiveRooms.firstOrNull { it.hostUserId.equals(clean, ignoreCase = true) && it.isActive }
    }

    fun openLiveRoom(room: LiveRoomUiModel) {
        liveChatMessages = persistentListOf()
        liveHeartBurstCount = 0
        activeLiveRoom = room
    }

    fun endLiveRoomAndClear(
        context: Context,
        engine: SoulLinkEngine,
        roomId: String,
        recordedVideoFile: File? = null,
        liveTitle: String = "",
    ) {
        val appContext = context.applicationContext
        viewModelScope.launch(Dispatchers.Main.immediate) {
            activeLiveRooms = activeLiveRooms
                .filterNot { it.id == roomId || !it.isActive }
                .toImmutableList()
            if (activeLiveRoom?.id == roomId) {
                activeLiveRoom = null
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { engine.endLiveRoom(roomId) }
            if (recordedVideoFile != null && recordedVideoFile.exists() && recordedVideoFile.length() > 10_240L) {
                try {
                    val (uploaded, _) = VideoProcessor.compressAndUploadVideo(
                        context = appContext,
                        engine = engine,
                        sourceUri = Uri.fromFile(recordedVideoFile),
                        videoFilter = SoulLinkFilterPreset.ORIGINAL,
                        preExportedFilePath = recordedVideoFile.absolutePath,
                    )
                    val cleanTitle = liveTitle.trim().ifBlank { "Phát trực tiếp trên Meyin" }
                    val created = engine.createFeedPost(
                        content = "[Đã phát trực tiếp] $cleanTitle",
                        imageUrls = emptyList(),
                        videoUrl = uploaded.videoUrl,
                        videoThumbnailUrl = uploaded.thumbnailUrl,
                        postKind = "post",
                    ).toUiModel().copy(
                        isMine = true,
                        province = homeLocationAreaLabel
                            ?: myLocationState.cityDistrict.takeIf { it.isNotBlank() },
                    )
                    withContext(Dispatchers.Main.immediate) {
                        if (feedPosts.none { it.id == created.id }) {
                            feedPosts = (listOf(created) + feedPosts).toImmutableList()
                        }
                    }
                } catch (e: Exception) {
                    Log.w("SoulLinkLive", "Auto-save live replay post failed: ${e.message}")
                } finally {
                    runCatching { recordedVideoFile.delete() }
                }
            } else {
                runCatching { recordedVideoFile?.delete() }
            }
        }
    }
    var unreadMessagesCount by mutableIntStateOf(0)
    var homeReselectTrigger by mutableIntStateOf(0)
        private set
    var videoReselectTrigger by mutableIntStateOf(0)
        private set
    private var lastVideoReselectAtMs: Long = 0L
    var homeFeedMode by mutableStateOf(HomeFeedMode.RECOMMENDED)
    var homeLocationCoords by mutableStateOf<Pair<Double, Double>?>(null)
    var homeLocationAreaLabel by mutableStateOf<String?>(null)
    var hasLoadedFeedOnce by mutableStateOf(false)
    var hasLoadedSavedAndLikedOnce by mutableStateOf(false)
    var hasLoadedArchiveOnce by mutableStateOf(false)

    var friendsAreaList by mutableStateOf<ImmutableList<FriendLocationUiModel>>(persistentListOf())
    var incomingFriendRequests by mutableStateOf<ImmutableList<PendingFriendRequestUiModel>>(persistentListOf())
    var myLocationState by mutableStateOf(MyLocationUiModel())
    var hasLoadedFriendsOnce by mutableStateOf(false)

    var marketItems by mutableStateOf<ImmutableList<MarketItemUiModel>>(persistentListOf())
    var myMarketItems by mutableStateOf<ImmutableList<MarketItemUiModel>>(persistentListOf())
    var selectedMarketItem by mutableStateOf<MarketItemUiModel?>(null)
    var friendsMoods by mutableStateOf<ImmutableList<FriendMoodStatusUiModel>>(persistentListOf())

    private val _feedState = MutableStateFlow(
        FeedStateRecord(
            feedPosts = emptyList(),
            bookmarkedPosts = emptyList(),
            likedPosts = emptyList(),
        ),
    )
    val feedState: StateFlow<FeedStateRecord> = _feedState.asStateFlow()

    private val _pendingCelebration = MutableStateFlow<MilestoneCelebrationRecord?>(null)
    val pendingCelebration: StateFlow<MilestoneCelebrationRecord?> = _pendingCelebration.asStateFlow()

    // Trạng thái WebSocket State Machine (Connecting / Connected / Reconnecting / Disconnected) từ Rust Core
    private val _wsState = MutableStateFlow<WsConnectionState>(
        runCatching { engine.getWsConnectionState() }
            .getOrElse { WsConnectionState.Disconnected(endpoint = "/api/v1/ws/chat", reason = "") },
    )
    val wsState: StateFlow<WsConnectionState> = _wsState.asStateFlow()

    // State từng phòng chat đã tính toán sẵn trong Rust (E2EE decrypt + SQLite WAL + archive + recall)
    private val _chatThreads = MutableStateFlow<Map<String, ChatThreadState>>(emptyMap())
    val chatThreads: StateFlow<Map<String, ChatThreadState>> = _chatThreads.asStateFlow()

    // Trạng thái "đang nhập..." theo khóa cuộc trò chuyện ("DIRECT:<id>" | "GROUP:<id>")
    private val _typingByConversation = MutableStateFlow<Map<String, String>>(emptyMap())
    val typingByConversation: StateFlow<Map<String, String>> = _typingByConversation.asStateFlow()
    private val typingTimeoutJobs = mutableMapOf<String, Job>()

    data class ConversationPreviewMeta(
        val lastMessagePreview: String = "",
        val lastMessageAt: String = "",
        val lastMessageAtMs: Long = 0L,
        val unreadCount: Int = 0,
    )

    // Metadata xem trước tin nhắn mới nhất + chưa đọc theo khóa ("DIRECT:<id>" | "GROUP:<id>")
    private val _conversationMeta = MutableStateFlow<Map<String, ConversationPreviewMeta>>(emptyMap())
    val conversationMeta: StateFlow<Map<String, ConversationPreviewMeta>> = _conversationMeta.asStateFlow()

    // Reaction 6 cảm xúc chuẩn Messenger theo messageId (lưu bền vào SQLite app_settings)
    private val _messageReactions = MutableStateFlow<Map<String, String>>(emptyMap())
    val messageReactions: StateFlow<Map<String, String>> = _messageReactions.asStateFlow()

    // Lỗi kỹ thuật chuẩn hóa (Inline Diagnostic Error) đẩy trực tiếp từ Rust Core qua CoreEventListener
    private val _diagnosticErrors = MutableStateFlow<Map<DiagnosticScope, CoreDiagnosticError>>(emptyMap())
    val diagnosticErrors: StateFlow<Map<DiagnosticScope, CoreDiagnosticError>> = _diagnosticErrors.asStateFlow()

    @Volatile
    private var coreEventListenerId: ULong? = null

    // Lỗi kỹ thuật chuẩn hóa (Inline Diagnostic Error) theo từng luồng nghiệp vụ (tương thích ngược tới Phase 4)
    var networkError by mutableStateOf<AppDiagnosticError?>(null)
    var feedDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)
    var savedAndLikedDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)
    var chatDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)
    var archiveDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)
    var coupleDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)
    var friendsDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)
    var notificationsDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)
    var profileDiagnosticError by mutableStateOf<AppDiagnosticError?>(null)

    fun clearNetworkError() {
        NetworkStateMonitor.markServerHealthy()
        if (networkError != null) {
            networkError = null
        }
        val staleNetworkScopes = _diagnosticErrors.value
            .filterValues { it.toAppDiagnosticError().isNetworkOrGatewayError() }
            .keys
            .toList()
        if (staleNetworkScopes.isNotEmpty()) {
            _diagnosticErrors.update { current -> current - staleNetworkScopes.toSet() }
            viewModelScope.launch(Dispatchers.IO) {
                for (scope in staleNetworkScopes) {
                    runCatching { engine.clearDiagnosticError(scope) }
                }
            }
        }
        if (feedDiagnosticError?.isNetworkOrGatewayError() == true) {
            feedDiagnosticError = null
        }
        if (chatDiagnosticError?.isNetworkOrGatewayError() == true) {
            chatDiagnosticError = null
        }
        if (friendsDiagnosticError?.isNetworkOrGatewayError() == true) {
            friendsDiagnosticError = null
        }
        if (coupleDiagnosticError?.isNetworkOrGatewayError() == true) {
            coupleDiagnosticError = null
        }
        if (notificationsDiagnosticError?.isNetworkOrGatewayError() == true) {
            notificationsDiagnosticError = null
        }
        if (savedAndLikedDiagnosticError?.isNetworkOrGatewayError() == true) {
            savedAndLikedDiagnosticError = null
        }
        if (archiveDiagnosticError?.isNetworkOrGatewayError() == true) {
            archiveDiagnosticError = null
        }
        if (profileDiagnosticError?.isNetworkOrGatewayError() == true) {
            profileDiagnosticError = null
        }
    }

    fun dismissMilestoneCelebration(milestoneDays: Long) {
        _pendingCelebration.value = null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { engine.markMilestoneCelebrated(milestoneDays) }
        }
    }

    fun clearDiagnosticError(scope: DiagnosticScope) {
        _diagnosticErrors.update { current -> current - scope }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { engine.clearDiagnosticError(scope) }
        }
    }

    fun resolveChatDiagnosticError(errors: Map<DiagnosticScope, CoreDiagnosticError>): AppDiagnosticError? {
        val coreErr = errors[DiagnosticScope.CHAT_DIRECT]
            ?: errors[DiagnosticScope.CHAT_GROUP]
            ?: errors[DiagnosticScope.WEB_SOCKET]
        return coreErr?.toAppDiagnosticError() ?: chatDiagnosticError
    }

    fun resolveArchiveDiagnosticError(errors: Map<DiagnosticScope, CoreDiagnosticError>): AppDiagnosticError? =
        errors[DiagnosticScope.CHAT_ARCHIVE]?.toAppDiagnosticError() ?: archiveDiagnosticError

    fun typingSubtitleFor(target: ActiveConversationTarget?, typingMap: Map<String, String>): String? = when (target) {
        is ActiveConversationTarget.Direct -> typingMap["DIRECT:${target.partner.userId.lowercase()}"]
        is ActiveConversationTarget.Group -> typingMap["GROUP:${target.group.id.lowercase()}"]
        null -> null
    }

    // -------------------------------------------------------------------------
    // Phase 3 Thin Chat / Archive / Recall Actions -> Ủy quyền trực tiếp xuống Rust Core
    // -------------------------------------------------------------------------

    fun sendTypingStatus(target: ActiveConversationTarget?, isTyping: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            when (target) {
                is ActiveConversationTarget.Direct -> runCatching {
                    engine.sendWsTyping(target.partner.userId, isTyping)
                }
                is ActiveConversationTarget.Group -> runCatching {
                    engine.sendWsGroupTyping(target.group.id, isTyping)
                }
                null -> Unit
            }
        }
    }

    fun sendDirectTextMessage(partnerId: String, text: String, replyTo: MessageUiModel?) {
        if (partnerId.equals(profile.id, ignoreCase = true)) return
        val nowMs = System.currentTimeMillis()
        val previousMeta = snapshotConversationMeta("DIRECT", partnerId)
        updateConversationMeta(
            conversationType = "DIRECT",
            targetId = partnerId,
            preview = text.trim().take(80),
            atIso = Instant.ofEpochMilli(nowMs).toString(),
            atMs = nowMs,
            unreadDelta = 0,
            resetUnread = true,
        )
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                engine.sendDirectMessage(
                    peerId = partnerId,
                    messageType = "TEXT",
                    content = text,
                    imageUrls = emptyList(),
                    videoUrl = null,
                    videoThumbnailMediaId = null,
                    replyToId = replyTo?.id,
                    replyPreview = replyTo?.content,
                )
            }
            res.onSuccess {
                withContext(Dispatchers.Main.immediate) {
                    clearNetworkError()
                    if (chatDiagnosticError?.featureName?.startsWith("Chat_Send") == true) {
                        chatDiagnosticError = null
                    }
                }
            }.onFailure { err ->
                reportDirectSendFailure(
                    targetId = partnerId,
                    previousMeta = previousMeta,
                    expectedAtMs = nowMs,
                    featureName = "Chat_Send_Direct",
                    err = err,
                )
            }
        }
    }

    fun sendDirectLocationMessage(
        partnerId: String,
        latitude: Double,
        longitude: Double,
        address: String,
    ) {
        if (partnerId.equals(profile.id, ignoreCase = true)) return
        val nowMs = System.currentTimeMillis()
        val previousMeta = snapshotConversationMeta("DIRECT", partnerId)
        updateConversationMeta(
            conversationType = "DIRECT",
            targetId = partnerId,
            preview = "📍 Đã chia sẻ vị trí",
            atIso = Instant.ofEpochMilli(nowMs).toString(),
            atMs = nowMs,
            unreadDelta = 0,
            resetUnread = true,
        )
        val payload = JSONObject().apply {
            put("latitude", latitude)
            put("longitude", longitude)
            put("address", address.ifBlank { String.format(Locale.US, "%.5f, %.5f", latitude, longitude) })
        }.toString()
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                engine.sendDirectMessage(
                    peerId = partnerId,
                    messageType = "LOCATION",
                    content = payload,
                    imageUrls = emptyList(),
                    videoUrl = null,
                    videoThumbnailMediaId = null,
                    replyToId = null,
                    replyPreview = null,
                )
            }
            res.onSuccess {
                withContext(Dispatchers.Main.immediate) {
                    clearNetworkError()
                    if (chatDiagnosticError?.featureName?.startsWith("Chat_Send") == true) {
                        chatDiagnosticError = null
                    }
                }
            }.onFailure { err ->
                reportDirectSendFailure(
                    targetId = partnerId,
                    previousMeta = previousMeta,
                    expectedAtMs = nowMs,
                    featureName = "Chat_Send_Location",
                    err = err,
                )
            }
        }
    }

    fun sendDirectProductInquiryMessage(
        partnerId: String,
        item: MarketItemUiModel,
        note: String = "Chào bạn, mình quan tâm sản phẩm này trên Meyin.",
    ) {
        if (partnerId.equals(profile.id, ignoreCase = true)) return
        val inquiryKey = "$partnerId:${item.id}"
        if (!inFlightProductInquiries.add(inquiryKey)) return
        val nowMs = System.currentTimeMillis()
        val previousMeta = snapshotConversationMeta("DIRECT", partnerId)
        updateConversationMeta(
            conversationType = "DIRECT",
            targetId = partnerId,
            preview = "🛍️ Hỏi mua sản phẩm",
            atIso = Instant.ofEpochMilli(nowMs).toString(),
            atMs = nowMs,
            unreadDelta = 0,
            resetUnread = true,
        )
        val payload = JSONObject().apply {
            put("item_id", item.id)
            put("title", item.title)
            put("price", item.price)
            put("thumbnail_url", item.mediaUrls.firstOrNull().orEmpty())
            put("note", note)
        }.toString()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val res = runCatching {
                    engine.sendDirectMessage(
                        peerId = partnerId,
                        messageType = "PRODUCT_INQUIRY",
                        content = payload,
                        imageUrls = emptyList(),
                        videoUrl = null,
                        videoThumbnailMediaId = null,
                        replyToId = null,
                        replyPreview = null,
                    )
                }
                res.onSuccess {
                    withContext(Dispatchers.Main.immediate) {
                        clearNetworkError()
                        if (chatDiagnosticError?.featureName?.startsWith("Chat_Send") == true) {
                            chatDiagnosticError = null
                        }
                    }
                }.onFailure { err ->
                    reportDirectSendFailure(
                        targetId = partnerId,
                        previousMeta = previousMeta,
                        expectedAtMs = nowMs,
                        featureName = "Chat_Send_ProductInquiry",
                        err = err,
                    )
                }
            } finally {
                inFlightProductInquiries.remove(inquiryKey)
            }
        }
    }

    fun inquireAttachedProduct(
        partnerId: String,
        product: AttachedProductSummaryUiModel,
    ) {
        val summaryItem = MarketItemUiModel(
            id = product.id,
            sellerId = partnerId,
            title = product.title,
            description = "",
            price = product.price,
            category = "general",
            conditionStatus = "used",
            locationText = null,
            mediaUrls = listOfNotNull(product.thumbnailUrl).toImmutableList(),
            status = "active",
            createdAt = "",
            updatedAt = "",
            isMine = false,
            seller = MarketSellerUiModel(
                id = partnerId,
                username = "",
                displayName = "",
                avatarUrl = null,
                isVerified = false,
            ),
        )
        sendDirectProductInquiryMessage(partnerId = partnerId, item = summaryItem)
    }

    fun sendDirectOpusVoiceMessage(
        partnerId: String,
        audioUrl: String,
        durationMs: Long,
    ) {
        if (partnerId.isBlank() || partnerId.equals(profile.id, ignoreCase = true)) return
        val nowMs = System.currentTimeMillis()
        val previousMeta = snapshotConversationMeta("DIRECT", partnerId)
        updateConversationMeta(
            conversationType = "DIRECT",
            targetId = partnerId,
            preview = "🎤 Tin nhắn thoại",
            atIso = Instant.ofEpochMilli(nowMs).toString(),
            atMs = nowMs,
            unreadDelta = 0,
            resetUnread = true,
        )
        val payload = JSONObject().apply {
            put("audio_url", audioUrl)
            put("duration_ms", durationMs.coerceAtLeast(0L))
            put("mime_type", "audio/ogg; codecs=opus")
        }.toString()
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                engine.sendDirectMessage(
                    peerId = partnerId,
                    messageType = "VOICE_OPUS",
                    content = payload,
                    imageUrls = emptyList(),
                    videoUrl = null,
                    videoThumbnailMediaId = null,
                    replyToId = null,
                    replyPreview = null,
                )
            }
            res.onSuccess {
                withContext(Dispatchers.Main.immediate) {
                    clearNetworkError()
                    if (chatDiagnosticError?.featureName?.startsWith("Chat_Send") == true) {
                        chatDiagnosticError = null
                    }
                }
            }.onFailure { err ->
                reportDirectSendFailure(
                    targetId = partnerId,
                    previousMeta = previousMeta,
                    expectedAtMs = nowMs,
                    featureName = "Chat_Send_VoiceOpus",
                    err = err,
                )
            }
        }
    }

    suspend fun refreshFriendsMoods() {
        val cached = withContext(Dispatchers.IO) {
            runCatching { engine.getCachedFriendsMoods().map { it.toUiModel() } }.getOrDefault(emptyList())
        }
        if (cached.isNotEmpty() && friendsMoods.isEmpty()) {
            withContext(Dispatchers.Main.immediate) {
                friendsMoods = cached.toImmutableList()
            }
        }
        val remote = withContext(Dispatchers.IO) {
            runCatching { engine.fetchFriendsMoods().map { it.toUiModel() } }.getOrNull()
        }
        if (remote != null) {
            withContext(Dispatchers.Main.immediate) {
                friendsMoods = remote.toImmutableList()
            }
        }
    }

    suspend fun updateMyMoodStatus(emoji: String, statusText: String): Result<MoodUiModel> =
        withContext(Dispatchers.IO) {
            val res = runCatching {
                engine.updateMyMood(emoji = emoji.trim(), statusText = statusText.trim()).toUiModel()
            }
            res.onSuccess { updated ->
                withContext(Dispatchers.Main.immediate) {
                    coupleState = coupleState.copy(currentMood = updated)
                }
                refreshFriendsMoods()
            }
            res
        }

    fun sendGroupTextMessage(groupId: String, text: String, replyTo: MessageUiModel?, onFailure: () -> Unit = {}) {
        val nowMs = System.currentTimeMillis()
        val nowIso = Instant.ofEpochMilli(nowMs).toString()
        val preview = text.trim().take(80)
        updateConversationMeta(
            conversationType = "GROUP",
            targetId = groupId,
            preview = preview,
            atIso = nowIso,
            atMs = nowMs,
            unreadDelta = 0,
            resetUnread = true,
        )
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                engine.sendGroupChatMessage(
                    groupId = groupId,
                    content = text,
                    imageUrls = emptyList(),
                    videoUrl = null,
                    videoThumbnailUrl = null,
                    replyToId = replyTo?.id,
                    replyPreview = replyTo?.content,
                )
            }
            res.onSuccess {
                withContext(Dispatchers.Main.immediate) {
                    clearNetworkError()
                    val existing = chatGroups.firstOrNull { it.id == groupId }
                    if (existing != null) {
                        val updated = existing.copy(
                            lastMessagePreview = preview,
                            lastMessageAt = nowIso,
                            lastMessageAtMs = nowMs,
                            unreadCount = 0,
                        )
                        chatGroups = (listOf(updated) + chatGroups.filterNot { it.id == groupId }).toImmutableList()
                    }
                }
            }.onFailure {
                withContext(Dispatchers.Main.immediate) { onFailure() }
            }
        }
    }

    fun recallMessage(messageId: String, onSuccess: () -> Unit = {}, onFailure: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching { engine.recallMessage(messageId) }
            withContext(Dispatchers.Main.immediate) {
                if (res.isSuccess) onSuccess() else onFailure()
            }
        }
    }

    fun deleteMessageLocally(messageId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { engine.deleteMessageLocally(messageId) }
        }
    }

    fun toggleMessageHeart(messageId: String) {
        val hadReaction = _messageReactions.value.containsKey(messageId)
        setMessageReaction(messageId, if (hadReaction) null else "❤️")
    }

    fun setMessageReaction(messageId: String, emoji: String?) {
        val prevEmoji = _messageReactions.value[messageId]
        val nextMap = if (emoji.isNullOrBlank()) {
            _messageReactions.value - messageId
        } else {
            _messageReactions.value + (messageId to emoji)
        }
        _messageReactions.value = nextMap
        val wasLiked = !prevEmoji.isNullOrBlank()
        val nowLiked = !emoji.isNullOrBlank()
        viewModelScope.launch(Dispatchers.IO) {
            if (wasLiked != nowLiked) {
                runCatching { engine.toggleMessageLikeLocally(messageId) }
            }
            persistMessageReactions(nextMap)
        }
    }

    private fun persistMessageReactions(map: Map<String, String>) {
        runCatching {
            val obj = JSONObject()
            for ((k, v) in map) {
                obj.put(k, v)
            }
            engine.setAppSetting(SETTING_KEY_MSG_REACTIONS, obj.toString())
        }
    }

    private fun formatChatMessagePreview(rawType: String, content: String): String =
        when (rawType.trim().uppercase()) {
            "VIDEO" -> if (content.isNotBlank()) "🎬 ${content.take(70)}" else "🎬 Đã gửi một video"
            "IMAGE_GROUP" -> if (content.isNotBlank()) "📷 ${content.take(70)}" else "📷 Đã gửi hình ảnh"
            "MEMORY_CARD" -> "💝 Đã chia sẻ một kỷ niệm"
            "VOICE_OPUS" -> "🎤 Tin nhắn thoại"
            "LOCATION" -> "📍 Đã chia sẻ vị trí"
            "PRODUCT_INQUIRY" -> "🛍️ Hỏi mua sản phẩm"
            "CALL_LOG" -> content.ifBlank { "📞 Cuộc gọi" }.take(80)
            else -> content.ifBlank { "Tin nhắn mới" }.take(80)
        }

    private fun conversationMetaKey(conversationType: String, targetId: String): String =
        "${conversationType.trim().uppercase()}:${targetId.trim().lowercase()}"

    fun markConversationRead(conversationType: String, targetId: String) {
        val key = conversationMetaKey(conversationType, targetId)
        _conversationMeta.update { map ->
            val current = map[key] ?: return@update map
            if (current.unreadCount == 0) map else map + (key to current.copy(unreadCount = 0))
        }
        if (conversationType.equals("GROUP", ignoreCase = true)) {
            chatGroups = chatGroups.map { g ->
                if (g.id.equals(targetId, ignoreCase = true) && g.unreadCount != 0) {
                    g.copy(unreadCount = 0)
                } else {
                    g
                }
            }.toImmutableList()
        }
    }

    fun snapshotConversationMeta(
        conversationType: String,
        targetId: String,
    ): ConversationPreviewMeta? {
        if (targetId.isBlank()) return null
        return _conversationMeta.value[conversationMetaKey(conversationType, targetId)]
    }

    fun restoreConversationMeta(
        conversationType: String,
        targetId: String,
        previousMeta: ConversationPreviewMeta?,
        expectedAtMs: Long,
    ) {
        if (targetId.isBlank()) return
        val key = conversationMetaKey(conversationType, targetId)
        _conversationMeta.update { currentMap ->
            val current = currentMap[key]
            if (current != null && current.lastMessageAtMs != expectedAtMs) {
                currentMap
            } else if (previousMeta == null) {
                currentMap - key
            } else {
                currentMap + (key to previousMeta)
            }
        }
    }

    private suspend fun reportDirectSendFailure(
        targetId: String,
        previousMeta: ConversationPreviewMeta?,
        expectedAtMs: Long,
        featureName: String,
        err: Throwable,
    ) {
        val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
        val diag = err.toDiagnosticError(
            featureName = featureName,
            endpointOrSource = "$baseUrl/api/v1/messages/direct",
        )
        withContext(Dispatchers.Main.immediate) {
            restoreConversationMeta(
                conversationType = "DIRECT",
                targetId = targetId,
                previousMeta = previousMeta,
                expectedAtMs = expectedAtMs,
            )
            chatDiagnosticError = diag
        }
    }

    fun updateConversationMeta(
        conversationType: String,
        targetId: String,
        preview: String,
        atIso: String,
        atMs: Long,
        unreadDelta: Int,
        resetUnread: Boolean,
    ) {
        if (targetId.isBlank()) return
        val key = conversationMetaKey(conversationType, targetId)
        _conversationMeta.update { currentMap ->
            val existing = currentMap[key]
            val effectiveAtMs = if (atMs > 0L) atMs else existing?.lastMessageAtMs ?: System.currentTimeMillis()
            val effectiveAtIso = atIso.ifBlank { existing?.lastMessageAt.orEmpty() }
            val nextUnread = when {
                resetUnread -> 0
                unreadDelta > 0 -> (existing?.unreadCount ?: 0) + unreadDelta
                else -> existing?.unreadCount ?: 0
            }
            val nextPreview = preview.ifBlank { existing?.lastMessagePreview.orEmpty() }
            currentMap + (
                key to ConversationPreviewMeta(
                    lastMessagePreview = nextPreview,
                    lastMessageAt = effectiveAtIso,
                    lastMessageAtMs = effectiveAtMs,
                    unreadCount = nextUnread,
                )
            )
        }
    }

    fun setConversationArchived(
        conversationType: String,
        targetId: String,
        isArchived: Boolean,
        title: String,
        subtitle: String,
        avatarUrl: String?,
        lastMessagePreview: String?,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                engine.setConversationArchived(
                    conversationType = conversationType,
                    targetId = targetId,
                    isArchived = isArchived,
                    title = title,
                    subtitle = subtitle,
                    avatarUrl = avatarUrl,
                    lastMessagePreview = lastMessagePreview,
                )
            }
        }
    }

    fun refreshArchivedConversations() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { engine.syncArchivedConversations() }
        }
    }

    // -------------------------------------------------------------------------
    // Phase 4 Thin Story Actions -> Ủy quyền trực tiếp xuống Rust Core
    // -------------------------------------------------------------------------

    private fun buildModeQuerySuffix(
        mode: HomeFeedMode,
        lat: Double?,
        lng: Double?,
        province: String?,
        limit: Int = 10,
        beforeTs: String? = null,
        beforeId: String? = null,
    ): String {
        val params = mutableListOf(
            "mode=${mode.apiValue}",
            "tab=${mode.apiValue}",
            "limit=$limit",
        )
        if (!beforeTs.isNullOrBlank() && !beforeId.isNullOrBlank()) {
            params += "before_ts=${URLEncoder.encode(beforeTs, "UTF-8")}"
            params += "before_id=${URLEncoder.encode(beforeId, "UTF-8")}"
        }
        if (lat != null && lng != null && lat.isFinite() && lng.isFinite()) {
            params += String.format(Locale.US, "lat=%.6f", lat)
            params += String.format(Locale.US, "lng=%.6f", lng)
        }
        val cleanProvince = province?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanProvince != null) {
            val encoded = URLEncoder.encode(cleanProvince, "UTF-8").replace("+", "%20")
            params += "province=$encoded"
        }
        return params.joinToString("&")
    }

    var hasMoreFeedPosts by mutableStateOf(true)
    var isLoadingMoreFeed by mutableStateOf(false)
    var feedLoadMoreError by mutableStateOf<String?>(null)
    private var feedNextBeforeTs: String? = null
    private var feedNextBeforeId: String? = null

    private fun parseFeedPostsJsonArray(
        postsJson: org.json.JSONArray?,
        currentUserId: String,
    ): List<FeedPostUiModel> = buildList {
        if (postsJson != null) {
            for (i in 0 until postsJson.length()) {
                val obj = postsJson.optJSONObject(i) ?: continue
                val id = obj.optNullableString("id") ?: continue
                val authorObj = obj.optJSONObject("author") ?: JSONObject()
                val authorId = authorObj.optNullableString("id").orEmpty()
                val authorUsername = authorObj.optNullableString("username").orEmpty()
                val authorDisplayName = authorObj.optNullableString("display_name").orEmpty()
                val authorAvatarUrl = authorObj.optNullableString("avatar_url")
                val authorVerified = authorObj.optBoolean("is_verified_real_user", false)

                val imageArray = obj.optJSONArray("image_urls")
                val imageUrls = buildList {
                    if (imageArray != null) {
                        for (j in 0 until imageArray.length()) {
                            val url = if (imageArray.isNull(j)) null else imageArray.optString(j).trim()
                            if (!url.isNullOrEmpty()) add(url)
                        }
                    }
                }.toImmutableList()

                val videoUrl = obj.optNullableString("video_url")
                val videoThumbUrl = obj.optNullableString("video_thumbnail_url")
                    ?: obj.optNullableString("thumbnail_url")
                val thumbMediaId = videoUrl
                    ?.substringAfterLast('/')
                    ?.takeIf { it.endsWith(".mp4", ignoreCase = true) }
                    ?.removeSuffix(".mp4")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { "vthumb-$it" }

                val reactionsObj = obj.optJSONObject("reactions")
                val likesCount = obj.optLong("likes_count", reactionsObj?.optLong("total", 0L) ?: 0L)
                val myReaction = obj.optNullableString("my_reaction")
                val userReaction = obj.optNullableString("user_reaction") ?: myReaction
                val reactionsCount = mutableMapOf<String, Long>()
                val rcObj = obj.optJSONObject("reactions_count")
                if (rcObj != null) {
                    for (k in rcObj.keys()) {
                        reactionsCount[k] = rcObj.optLong(k, 0L)
                    }
                }
                val distanceKm = if (obj.has("distance_km") && !obj.isNull("distance_km")) {
                    obj.optDouble("distance_km").takeIf { it.isFinite() && it >= 0.0 }
                } else {
                    null
                }

                val allowDownload = obj.optBoolean("allow_download", true)
                val musicId = obj.optNullableString("music_id")
                val hasMusic = obj.optBoolean("has_music", !musicId.isNullOrBlank())
                val attachedProductId = obj.optNullableString("attached_product_id")
                val attachedProductObj = obj.optJSONObject("attached_product")
                val attachedProduct = attachedProductObj?.let { pObj ->
                    val pid = pObj.optNullableString("id") ?: attachedProductId
                    val pTitle = pObj.optNullableString("title")
                    if (!pid.isNullOrBlank() && !pTitle.isNullOrBlank()) {
                        AttachedProductSummaryUiModel(
                            id = pid,
                            title = pTitle,
                            price = pObj.optLong("price", 0L),
                            thumbnailUrl = pObj.optNullableString("thumbnail_url"),
                        )
                    } else {
                        null
                    }
                }
                val tagsArray = obj.optJSONArray("tags")
                val tags = buildList {
                    if (tagsArray != null) {
                        for (j in 0 until tagsArray.length()) {
                            val tag = if (tagsArray.isNull(j)) null else tagsArray.optString(j).trim()
                            if (!tag.isNullOrEmpty()) add(tag)
                        }
                    }
                }.toImmutableList()

                add(
                    FeedPostUiModel(
                        id = id,
                        authorId = authorId,
                        authorUsername = authorUsername,
                        authorDisplayName = authorDisplayName,
                        authorAvatarUrl = authorAvatarUrl,
                        authorIsVerifiedRealUser = authorVerified,
                        content = obj.optString("content", ""),
                        imageUrls = imageUrls,
                        videoUrl = videoUrl,
                        videoThumbnailUrl = videoThumbUrl,
                        videoThumbnailMediaId = thumbMediaId,
                        mediaType = obj.optNullableString("media_type") ?: "text",
                        postKind = obj.optNullableString("post_kind") ?: "post",
                        visibility = obj.optNullableString("visibility") ?: "PUBLIC",
                        likesCount = likesCount,
                        commentsCount = obj.optLong("comments_count", 0L),
                        isLiked = obj.optBoolean("is_liked", myReaction != null || userReaction != null),
                        isBookmarked = obj.optBoolean("is_bookmarked", false),
                        isMine = currentUserId.isNotBlank() && authorId.equals(currentUserId, ignoreCase = true),
                        createdAt = obj.optNullableString("created_at").orEmpty(),
                        province = obj.optNullableString("province"),
                        distanceKm = distanceKm,
                        userReaction = userReaction,
                        reactionsCount = reactionsCount,
                        allowDownload = allowDownload,
                        musicId = musicId,
                        hasMusic = hasMusic,
                        attachedProductId = attachedProductId,
                        attachedProduct = attachedProduct,
                        tags = tags,
                    ),
                )
            }
        }
    }

    private fun parseIsoEpochMillis(raw: String): Long =
        runCatching { OffsetDateTime.parse(raw.trim()).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { Instant.parse(raw.trim()).toEpochMilli() }.getOrNull()
            ?: 0L

    private fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }

    suspend fun refreshHomeFeed(
        mode: HomeFeedMode = homeFeedMode,
        lat: Double? = homeLocationCoords?.first,
        lng: Double? = homeLocationCoords?.second,
        province: String? = homeLocationAreaLabel ?: myLocationState.cityDistrict.takeIf { it.isNotBlank() },
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val currentUserId = profile.id
        runCatching {
            val endpointPath = if (mode == HomeFeedMode.RECOMMENDED) {
                "/api/feed/recommended?limit=20"
            } else {
                val querySuffix = buildModeQuerySuffix(mode, lat, lng, province, limit = 10)
                "/api/v1/posts/feed?$querySuffix"
            }
            val rawBytes = engine.fetchProtectedMediaBytes(endpointPath)
            val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
            if (!root.optBoolean("success", false)) {
                val msg = root.optString("message").ifBlank { "Không thể tải bảng tin" }
                throw IllegalStateException(msg)
            }
            val data = root.optJSONObject("data") ?: JSONObject()
            val mapped = spacePostsByAuthor(
                parseFeedPostsJsonArray(data.optJSONArray("posts"), currentUserId),
            )
            val defaultHasMore = if (mode == HomeFeedMode.RECOMMENDED) mapped.isNotEmpty() else mapped.size >= 10
            val hasMore = data.optBoolean("has_more", defaultHasMore)
            val nextTs = data.optNullableString("next_before_ts") ?: mapped.lastOrNull()?.createdAt
            val nextId = data.optNullableString("next_before_id") ?: mapped.lastOrNull()?.id
            Triple(mapped.toImmutableList(), hasMore, nextTs to nextId)
        }.map { (mapped, hasMore, cursor) ->
            withContext(Dispatchers.Main.immediate) {
                feedPosts = mapped
                hasLoadedFeedOnce = true
                hasMoreFeedPosts = hasMore
                feedNextBeforeTs = cursor.first
                feedNextBeforeId = cursor.second
                feedLoadMoreError = null
                clearNetworkError()
            }
        }
    }

    suspend fun refreshClipsFeed(limit: Int = 20): Result<Unit> = withContext(Dispatchers.IO) {
        if (isLoadingClips) return@withContext Result.success(Unit)
        val currentUserId = profile.id
        withContext(Dispatchers.Main.immediate) {
            isLoadingClips = true
        }
        try {
            runCatching {
                val safeLimit = limit.coerceIn(1, 50)
                val recRawBytes = engine.fetchProtectedMediaBytes("/api/feed/recommended?limit=$safeLimit")
                val recRoot = JSONObject(recRawBytes.toString(Charsets.UTF_8))
                val recVideos = if (recRoot.optBoolean("success", false)) {
                    val recData = recRoot.optJSONObject("data") ?: JSONObject()
                    parseFeedPostsJsonArray(recData.optJSONArray("posts"), currentUserId)
                        .filter { !it.videoUrl.isNullOrBlank() }
                } else {
                    emptyList()
                }
                if (recVideos.isNotEmpty()) {
                    spacePostsByAuthor(recVideos)
                } else {
                    val rawBytes = engine.fetchProtectedMediaBytes("/api/v1/posts/clips?limit=$safeLimit")
                    val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
                    if (!root.optBoolean("success", false)) {
                        val msg = root.optString("message").ifBlank { "Không thể tải danh sách video" }
                        throw IllegalStateException(msg)
                    }
                    val data = root.optJSONObject("data") ?: JSONObject()
                    spacePostsByAuthor(
                        parseFeedPostsJsonArray(data.optJSONArray("posts"), currentUserId),
                    )
                }
            }.map { mapped ->
                withContext(Dispatchers.Main.immediate) {
                    clipPosts = mapped
                    hasLoadedClipsOnce = true
                    clearNetworkError()
                }
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                isLoadingClips = false
            }
        }
    }

    suspend fun loadMoreClipsFeed(limit: Int = 20): Result<Unit> = withContext(Dispatchers.IO) {
        if (isLoadingClips) return@withContext Result.success(Unit)
        val currentUserId = profile.id
        val currentOffset = withContext(Dispatchers.Main.immediate) { clipPosts.size }.coerceAtLeast(0)
        runCatching {
            val safeLimit = limit.coerceIn(1, 50)
            val rawBytes = engine.fetchProtectedMediaBytes(
                "/api/feed/recommended?limit=$safeLimit&offset=$currentOffset",
            )
            val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
            if (!root.optBoolean("success", false)) {
                val msg = root.optString("message").ifBlank { "Không thể tải thêm video" }
                throw IllegalStateException(msg)
            }
            val data = root.optJSONObject("data") ?: JSONObject()
            parseFeedPostsJsonArray(data.optJSONArray("posts"), currentUserId)
                .filter { !it.videoUrl.isNullOrBlank() }
        }.map { incoming ->
            withContext(Dispatchers.Main.immediate) {
                val existingIds = clipPosts.asSequence().map { it.id }.toHashSet()
                val appended = incoming.filterNot { it.id in existingIds }
                if (appended.isNotEmpty()) {
                    clipPosts = (clipPosts + appended).toImmutableList()
                }
            }
        }
    }

    suspend fun loadMoreHomeFeed(
        mode: HomeFeedMode = homeFeedMode,
        lat: Double? = homeLocationCoords?.first,
        lng: Double? = homeLocationCoords?.second,
        province: String? = homeLocationAreaLabel ?: myLocationState.cityDistrict.takeIf { it.isNotBlank() },
    ): Result<Unit> {
        if (isLoadingMoreFeed || !hasMoreFeedPosts || feedPosts.isEmpty()) {
            return Result.success(Unit)
        }
        val cursorTs = feedNextBeforeTs ?: feedPosts.lastOrNull()?.createdAt
        val cursorId = feedNextBeforeId ?: feedPosts.lastOrNull()?.id
        if (mode != HomeFeedMode.RECOMMENDED && (cursorTs.isNullOrBlank() || cursorId.isNullOrBlank())) {
            hasMoreFeedPosts = false
            return Result.success(Unit)
        }

        isLoadingMoreFeed = true
        feedLoadMoreError = null
        val currentUserId = profile.id
        try {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val endpointPath = if (mode == HomeFeedMode.RECOMMENDED) {
                        "/api/feed/recommended?limit=20&offset=${feedPosts.size}"
                    } else {
                        val querySuffix = buildModeQuerySuffix(
                            mode = mode,
                            lat = lat,
                            lng = lng,
                            province = province,
                            limit = 10,
                            beforeTs = cursorTs,
                            beforeId = cursorId,
                        )
                        "/api/v1/posts/feed?$querySuffix"
                    }
                    val rawBytes = engine.fetchProtectedMediaBytes(endpointPath)
                    val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
                    if (!root.optBoolean("success", false)) {
                        val msg = root.optString("message").ifBlank { "Không thể tải thêm bài viết" }
                        throw IllegalStateException(msg)
                    }
                    val data = root.optJSONObject("data") ?: JSONObject()
                    val mapped = spacePostsByAuthor(
                parseFeedPostsJsonArray(data.optJSONArray("posts"), currentUserId),
            )
                    val defaultHasMore = if (mode == HomeFeedMode.RECOMMENDED) mapped.isNotEmpty() else mapped.size >= 10
                    val hasMore = data.optBoolean("has_more", defaultHasMore)
                    val nextTs = data.optNullableString("next_before_ts") ?: mapped.lastOrNull()?.createdAt
                    val nextId = data.optNullableString("next_before_id") ?: mapped.lastOrNull()?.id
                    Triple(mapped, hasMore, nextTs to nextId)
                }
            }
            res.onSuccess { (incoming, hasMore, nextCursor) ->
                val existingIds = feedPosts.asSequence().map { it.id }.toHashSet()
                val appended = incoming.filterNot { it.id in existingIds }
                feedPosts = (feedPosts + appended).toImmutableList()
                if (mode == HomeFeedMode.RECOMMENDED) {
                    hasMoreFeedPosts = hasMore && appended.isNotEmpty()
                } else {
                    val cursorAdvanced = (nextCursor.first != null && nextCursor.first != cursorTs) ||
                        (nextCursor.second != null && nextCursor.second != cursorId)
                    hasMoreFeedPosts = hasMore && incoming.isNotEmpty() && (appended.isNotEmpty() || cursorAdvanced)
                    feedNextBeforeTs = nextCursor.first ?: feedNextBeforeTs
                    feedNextBeforeId = nextCursor.second ?: feedNextBeforeId
                }
                feedLoadMoreError = null
            }.onFailure { err ->
                feedLoadMoreError = err.message ?: "Không thể tải thêm bài viết"
            }
            return res.map {}
        } finally {
            isLoadingMoreFeed = false
        }
    }

    suspend fun searchPostsBilingual(
        query: String,
        type: String = "all",
        limit: Int = 30,
    ): Result<List<FeedPostUiModel>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext Result.success(emptyList())
        val currentUserId = profile.id
        runCatching {
            val encodedQ = URLEncoder.encode(trimmed, Charsets.UTF_8.name())
            val encodedType = URLEncoder.encode(type, Charsets.UTF_8.name())
            val rawBytes = engine.fetchProtectedMediaBytes(
                "/api/v1/posts/search?q=$encodedQ&type=$encodedType&limit=$limit",
            )
            val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
            if (!root.optBoolean("success", false)) {
                val msg = root.optString("message").ifBlank { "Không thể tìm kiếm bài viết" }
                throw IllegalStateException(msg)
            }
            val data = root.optJSONObject("data") ?: JSONObject()
            parseFeedPostsJsonArray(data.optJSONArray("posts"), currentUserId)
        }
    }

    suspend fun fetchPostSearchHistory(): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = engine.fetchProtectedMediaBytes("/api/v1/posts/search/history")
            val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
            if (!root.optBoolean("success", false)) {
                return@runCatching emptyList()
            }
            val data = root.optJSONObject("data") ?: JSONObject()
            val arr = data.optJSONArray("keywords") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val kw = arr.optString(i).trim()
                    if (kw.isNotEmpty()) add(kw)
                }
            }
        }
    }

    suspend fun refreshStoryBuckets(
        mode: HomeFeedMode = homeFeedMode,
        lat: Double? = homeLocationCoords?.first,
        lng: Double? = homeLocationCoords?.second,
        province: String? = homeLocationAreaLabel ?: myLocationState.cityDistrict.takeIf { it.isNotBlank() },
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val currentUserId = profile.id
        runCatching {
            val querySuffix = buildModeQuerySuffix(mode, lat, lng, province)
            val rawBytes = engine.fetchProtectedMediaBytes("/api/v1/stories/feed?$querySuffix")
            val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
            if (!root.optBoolean("success", false)) {
                val msg = root.optString("message").ifBlank { "Không thể tải Story" }
                throw IllegalStateException(msg)
            }
            val localViewed = runCatching { engine.getViewedStoryIds().toHashSet() }.getOrDefault(emptySet())
            val data = root.optJSONObject("data") ?: JSONObject()
            val bucketsJson = data.optJSONArray("buckets")
            buildList {
                if (bucketsJson != null) {
                    for (i in 0 until bucketsJson.length()) {
                        val bObj = bucketsJson.optJSONObject(i) ?: continue
                        val authorObj = bObj.optJSONObject("author") ?: JSONObject()
                        val authorId = authorObj.optNullableString("id").orEmpty()
                        val authorUsername = authorObj.optNullableString("username").orEmpty()
                        val authorDisplayName = authorObj.optNullableString("display_name").orEmpty()
                        val authorAvatarUrl = authorObj.optNullableString("avatar_url")
                        val isMine = bObj.optBoolean("is_mine", false) ||
                            (currentUserId.isNotBlank() && authorId.equals(currentUserId, ignoreCase = true))

                        val storiesArray = bObj.optJSONArray("stories")
                        var bucketHasUnviewed = false
                        val storyItems = buildList {
                            if (storiesArray != null) {
                                for (j in 0 until storiesArray.length()) {
                                    val sObj = storiesArray.optJSONObject(j) ?: continue
                                    val storyId = sObj.optNullableString("id") ?: continue
                                    val sAuthor = sObj.optJSONObject("author") ?: authorObj
                                    val sAuthorId = sAuthor.optNullableString("id") ?: authorId
                                    val sUsername = sAuthor.optNullableString("username") ?: authorUsername
                                    val sDisplayName = sAuthor.optNullableString("display_name") ?: authorDisplayName
                                    val sAvatar = sAuthor.optNullableString("avatar_url") ?: authorAvatarUrl
                                    val sIsMine = isMine ||
                                        (currentUserId.isNotBlank() && sAuthorId.equals(currentUserId, ignoreCase = true))
                                    val isViewed = sObj.optBoolean("is_viewed", false) || storyId in localViewed
                                    if (!isViewed) {
                                        bucketHasUnviewed = true
                                    }
                                    val mediaTypeRaw = sObj.optNullableString("media_type") ?: "PHOTO"
                                    add(
                                        StoryItemUiModel(
                                            id = storyId,
                                            authorId = sAuthorId,
                                            authorName = sDisplayName.ifBlank { sUsername },
                                            authorUsername = sUsername,
                                            authorAvatarUrl = sAvatar,
                                            mediaType = if (mediaTypeRaw.equals("VIDEO", ignoreCase = true)) {
                                                StoryMediaType.VIDEO
                                            } else {
                                                StoryMediaType.PHOTO
                                            },
                                            mediaUrl = sObj.optNullableString("media_url").orEmpty(),
                                            thumbnailUrl = sObj.optNullableString("thumbnail_url"),
                                            caption = sObj.optString("caption", ""),
                                            captionColorArgb = sObj.optLong("caption_color_argb", -1L),
                                            musicTrackId = sObj.optNullableString("music_track_id"),
                                            createdAtMs = parseIsoEpochMillis(sObj.optNullableString("created_at").orEmpty()),
                                            expiresAtMs = parseIsoEpochMillis(sObj.optNullableString("expires_at").orEmpty()),
                                            isMine = sIsMine,
                                            isArchived = sObj.optBoolean("is_archived", false),
                                            isExpired = sObj.optBoolean("is_expired", false),
                                            userReaction = sObj.optNullableString("user_reaction"),
                                            totalReactions = sObj.optLong("total_reactions", 0L),
                                        ),
                                    )
                                }
                            }
                        }.toImmutableList()

                        if (storyItems.isNotEmpty()) {
                            add(
                                StoryUserBucketUiModel(
                                    authorId = authorId,
                                    authorName = if (isMine) {
                                        "Tin của bạn"
                                    } else {
                                        authorDisplayName.ifBlank { authorUsername.ifBlank { "Người dùng" } }
                                    },
                                    authorUsername = authorUsername,
                                    authorAvatarUrl = authorAvatarUrl,
                                    isMine = isMine,
                                    stories = storyItems,
                                    hasUnviewed = bucketHasUnviewed || bObj.optBoolean("has_unviewed", false),
                                ),
                            )
                        }
                    }
                }
            }.toImmutableList()
        }.map { mapped ->
            withContext(Dispatchers.Main.immediate) {
                storyBuckets = mapped
                clearNetworkError()
            }
            preloadMusicCatalog()
        }
    }

    fun preloadMusicCatalog() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val endpoint = "/api/v1/music"
                val rawBytes = engine.fetchProtectedMediaBytes(endpoint)
                val root = JSONObject(rawBytes.toString(Charsets.UTF_8))
                val dataArray = root.optJSONArray("data")
                if (dataArray != null && dataArray.length() > 0) {
                    val items = buildList {
                        for (i in 0 until dataArray.length()) {
                            val obj = dataArray.optJSONObject(i) ?: continue
                            val id = obj.optString("id")
                            val title = obj.optString("title").ifBlank { "Nhạc xu hướng #$i" }
                            val dur = obj.optInt("duration_sec", 15)
                            val streamUrl = obj.optString("stream_url")
                            val m = dur / 60
                            val s = dur % 60
                            val durLabel = String.format(java.util.Locale.US, "%d:%02d", m, s)
                            add(
                                com.soullink.android.ui.components.RoyaltyFreeTrack(
                                    id = id,
                                    title = title,
                                    genre = "Nhạc xu hướng",
                                    durationLabel = durLabel,
                                    streamUrl = streamUrl,
                                    rawResId = 0,
                                )
                            )
                        }
                    }
                    withContext(Dispatchers.Main.immediate) {
                        com.soullink.android.ui.components.RoyaltyFreeMusicCatalog.setRemoteTracks(items)
                    }
                }
            }
        }
    }

    suspend fun refreshStoryArchive(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            engine.fetchArchivedStories().map { it.toUiModel() }.toImmutableList()
        }.map { items ->
            withContext(Dispatchers.Main.immediate) {
                archivedStories = items
                hasLoadedArchiveOnce = true
            }
        }
    }

    fun updateStoryReactionInMemory(storyId: String, userReaction: String, totalReactions: Long) {
        storyBuckets = storyBuckets.map { bucket ->
            val hasMatch = bucket.stories.any { it.id == storyId }
            if (!hasMatch) {
                bucket
            } else {
                bucket.copy(
                    stories = bucket.stories.map { story ->
                        if (story.id == storyId) {
                            story.copy(
                                userReaction = userReaction,
                                totalReactions = totalReactions,
                            )
                        } else {
                            story
                        }
                    }.toImmutableList(),
                )
            }
        }.toImmutableList()
        archivedStories = archivedStories.map { story ->
            if (story.id == storyId) {
                story.copy(userReaction = userReaction, totalReactions = totalReactions)
            } else {
                story
            }
        }.toImmutableList()
    }

    fun markStoryViewed(storyId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { engine.markStoryViewedLocal(storyId) }
            runCatching { engine.markStoryViewedRemote(storyId) }
        }
    }

    suspend fun repostArchivedStory(storyId: String): Result<StoryItemUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            engine.repostArchivedStory(storyId).toUiModel()
        }.onSuccess {
            refreshStoryBuckets()
            refreshStoryArchive()
        }
    }

    suspend fun deleteArchivedStory(storyId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            engine.deleteArchivedStory(storyId)
        }.onSuccess {
            withContext(Dispatchers.Main.immediate) {
                archivedStories = archivedStories.filterNot { it.id == storyId }.toImmutableList()
            }
            refreshStoryBuckets()
        }
    }

    private fun isAllowedNotificationKind(raw: String): Boolean {
        val norm = raw.trim().uppercase()
        return norm == "POST_LIKE" ||
            norm == "POST_COMMENT" ||
            norm == "FRIEND_REQUEST" ||
            norm == "COUPLE_REQUEST" ||
            norm == "POST_MODERATION" ||
            norm == "ACCOUNT_MODERATION"
    }

    fun seedConversationMessages(
        conversationType: String,
        targetId: String,
        messages: ImmutableList<MessageUiModel>,
    ) {
        if (conversationType.equals("DIRECT", ignoreCase = true)) {
            _directMessagesFlow.update { it + (targetId to messages) }
            directMessagesByPeer = directMessagesByPeer + (targetId to messages)
        } else if (conversationType.equals("GROUP", ignoreCase = true)) {
            _groupMessagesFlow.update { it + (targetId to messages) }
            groupMessagesById = groupMessagesById + (targetId to messages)
        }
    }

    private fun applyChatThreadUpdate(thread: ChatThreadState) {
        val convKey = "${thread.conversationType.uppercase()}:${thread.targetId.lowercase()}"
        _chatThreads.update { it + (convKey to thread) }
        val mapped = thread.messages.map { msgItem ->
            val ui = msgItem.toUiModel()
            val storedEmoji = _messageReactions.value[ui.id]
            if (!storedEmoji.isNullOrBlank()) {
                ui.copy(isLiked = true, reactionEmoji = storedEmoji)
            } else {
                ui
            }
        }.toImmutableList()
        val newestRaw = thread.messages.firstOrNull()
        if (newestRaw != null) {
            val previewText = if (newestRaw.isRecalled) {
                "Tin nhắn đã bị thu hồi"
            } else {
                val basePreview = formatChatMessagePreview(newestRaw.messageType, newestRaw.content)
                if (thread.conversationType.equals("GROUP", ignoreCase = true) && newestRaw.senderName.isNotBlank()) {
                    "${newestRaw.senderName}: $basePreview"
                } else {
                    basePreview
                }
            }
            val atMs = parseIsoTimestampMillisShared(newestRaw.sentAt)
            updateConversationMeta(
                conversationType = thread.conversationType,
                targetId = thread.targetId,
                preview = previewText,
                atIso = newestRaw.sentAt,
                atMs = atMs,
                unreadDelta = 0,
                resetUnread = false,
            )
        }
        if (thread.conversationType.equals("DIRECT", ignoreCase = true)) {
            _directMessagesFlow.update { it + (thread.targetId to mapped) }
        } else if (thread.conversationType.equals("GROUP", ignoreCase = true)) {
            _groupMessagesFlow.update { it + (thread.targetId to mapped) }
        }
        viewModelScope.launch(Dispatchers.Main.immediate) {
            if (thread.conversationType.equals("DIRECT", ignoreCase = true)) {
                directMessagesByPeer = directMessagesByPeer + (thread.targetId to mapped)
            } else if (thread.conversationType.equals("GROUP", ignoreCase = true)) {
                groupMessagesById = groupMessagesById + (thread.targetId to mapped)
            }
        }
    }

    init {
        coreEventListenerId = runCatching {
            engine.registerEventListener(
                object : CoreEventListener {
                    override fun onCoreEvent(event: CoreEvent) {
                        when (event) {
                            is CoreEvent.WsConnectionChanged -> {
                                _wsState.value = event.state
                                if (event.state is WsConnectionState.Connected) {
                                    viewModelScope.launch(Dispatchers.Main.immediate) {
                                        clearNetworkError()
                                    }
                                }
                            }
                            is CoreEvent.ChatThreadUpdated -> {
                                applyChatThreadUpdate(event.thread)
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    clearNetworkError()
                                }
                            }
                            is CoreEvent.DirectMessageReceived -> {
                                val msg = event.message
                                val peerId = event.peerId.ifBlank { msg.senderId }
                                val preview = if (msg.isRecalled) {
                                    "Tin nhắn đã bị thu hồi"
                                } else {
                                    formatChatMessagePreview(msg.messageType, msg.content)
                                }
                                val msgAtMs = parseIsoTimestampMillisShared(msg.sentAt)
                                    .takeIf { it > 0L }
                                    ?: System.currentTimeMillis()
                                val activeDirect = activeConversation as? ActiveConversationTarget.Direct
                                val isViewingThisPeer = SoulLinkRealtimeHub.isAppInForegroundNow() &&
                                    (showMessagesScreen || selectedTab == 3) &&
                                    activeDirect?.partner?.userId.equals(peerId, ignoreCase = true)
                                updateConversationMeta(
                                    conversationType = "DIRECT",
                                    targetId = peerId,
                                    preview = if (msg.isMine) "Bạn: $preview" else preview,
                                    atIso = msg.sentAt,
                                    atMs = msgAtMs,
                                    unreadDelta = if (!msg.isMine && !isViewingThisPeer) 1 else 0,
                                    resetUnread = msg.isMine || isViewingThisPeer,
                                )
                                if (!msg.isMine) {
                                    if (isViewingThisPeer) {
                                        viewModelScope.launch(Dispatchers.IO) {
                                            runCatching { engine.markDirectMessagesRead(peerId) }
                                        }
                                    } else {
                                        viewModelScope.launch(Dispatchers.Main.immediate) {
                                            unreadMessagesCount = event.unreadMessagesCount.toInt().coerceAtLeast(0)
                                            if (SoulLinkRealtimeHub.isAppInForegroundNow() &&
                                                !msg.messageType.equals("CALL_LOG", ignoreCase = true)
                                            ) {
                                                showInAppBanner(
                                                    InAppBannerNotification(
                                                        id = "msg_${msg.id}",
                                                        title = msg.senderName.ifBlank { "Tin nhắn mới" },
                                                        body = preview,
                                                        category = InAppBannerCategory.MESSAGE,
                                                        directPeerId = peerId,
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            is CoreEvent.GroupMessageReceived -> {
                                val entry = event.entry
                                val preview = when {
                                    entry.content.isNotBlank() -> entry.content.take(80)
                                    !entry.videoUrl.isNullOrBlank() -> "🎬 Đã gửi một video"
                                    entry.imageUrls.isNotEmpty() -> "📷 Đã gửi một ảnh"
                                    else -> "Tin nhắn mới"
                                }
                                val isMineEntry = entry.authorId.equals(profile.id, ignoreCase = true)
                                val activeGroup = activeConversation as? ActiveConversationTarget.Group
                                val isViewingThisGroup = SoulLinkRealtimeHub.isAppInForegroundNow() &&
                                    (showMessagesScreen || selectedTab == 3) &&
                                    activeGroup?.group?.id.equals(entry.groupId, ignoreCase = true)
                                val fullPreview = "${entry.authorDisplayName}: $preview"
                                val entryAtMs = parseIsoTimestampMillisShared(entry.createdAt)
                                    .takeIf { it > 0L }
                                    ?: System.currentTimeMillis()
                                updateConversationMeta(
                                    conversationType = "GROUP",
                                    targetId = entry.groupId,
                                    preview = fullPreview,
                                    atIso = entry.createdAt,
                                    atMs = entryAtMs,
                                    unreadDelta = if (!isMineEntry && !isViewingThisGroup) 1 else 0,
                                    resetUnread = isMineEntry || isViewingThisGroup,
                                )
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    val metaUnread = _conversationMeta.value[conversationMetaKey("GROUP", entry.groupId)]?.unreadCount ?: 0
                                    val targetGroup = chatGroups.firstOrNull { it.id == entry.groupId }
                                    if (targetGroup != null) {
                                        val updatedGroup = targetGroup.copy(
                                            lastMessagePreview = fullPreview,
                                            lastMessageAt = entry.createdAt,
                                            lastMessageAtMs = entryAtMs,
                                            unreadCount = metaUnread,
                                        )
                                        chatGroups = (listOf(updatedGroup) + chatGroups.filterNot { it.id == entry.groupId })
                                            .toImmutableList()
                                    }
                                    if (!isMineEntry && !isViewingThisGroup && SoulLinkRealtimeHub.isAppInForegroundNow()) {
                                        showInAppBanner(
                                            InAppBannerNotification(
                                                id = "grp_${entry.id}",
                                                title = entry.authorDisplayName.ifBlank { "Nhóm" },
                                                body = preview,
                                                category = InAppBannerCategory.MESSAGE,
                                                avatarUrl = entry.authorAvatarUrl,
                                                groupId = entry.groupId,
                                            )
                                        )
                                    } else {
                                        viewModelScope.launch(Dispatchers.IO) {
                                            val refreshed = runCatching {
                                                engine.fetchMyGroups().map { it.toUiModel() }.filter { it.isChatGroup }
                                            }.getOrNull()
                                            if (refreshed != null) {
                                                withContext(Dispatchers.Main.immediate) {
                                                    chatGroups = refreshed.toImmutableList()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            is CoreEvent.GroupSummaryUpdated -> {
                                val updated = event.group.toUiModel()
                                if (updated.isChatGroup) {
                                    viewModelScope.launch(Dispatchers.Main.immediate) {
                                        chatGroups = (listOf(updated) + chatGroups.filterNot { it.id == updated.id })
                                            .toImmutableList()
                                    }
                                }
                            }
                            is CoreEvent.ArchivedConversationsUpdated -> {
                                val mapped = event.conversations.map { it.toUiModel() }.toImmutableList()
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    archivedConversations = mapped
                                }
                            }
                            is CoreEvent.TypingChanged -> {
                                val key = "${event.conversationType.uppercase()}:${event.targetId.lowercase()}"
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    typingTimeoutJobs.remove(key)?.cancel()
                                    if (event.isTyping) {
                                        val who = event.senderName?.takeIf { it.isNotBlank() }
                                            ?: cachedFriends.firstOrNull {
                                                it.userId.equals(event.targetId, ignoreCase = true)
                                            }?.displayName
                                            ?: (activeConversation as? ActiveConversationTarget.Direct)
                                                ?.partner
                                                ?.takeIf { it.userId.equals(event.targetId, ignoreCase = true) }
                                                ?.displayName
                                            ?: "Ai đó"
                                        _typingByConversation.update { it + (key to "$who đang nhập...") }
                                        typingTimeoutJobs[key] = viewModelScope.launch {
                                            delay(3_200L)
                                            _typingByConversation.update { it - key }
                                        }
                                    } else {
                                        _typingByConversation.update { it - key }
                                    }
                                }
                            }
                            is CoreEvent.PresenceUpdated -> {
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    cachedFriends = cachedFriends.map { friend ->
                                        if (friend.userId.equals(event.userId, ignoreCase = true)) {
                                            friend.copy(isOnline = event.isOnline)
                                        } else {
                                            friend
                                        }
                                    }.toImmutableList()
                                    val activeDirect = activeConversation as? ActiveConversationTarget.Direct
                                    if (activeDirect != null &&
                                        activeDirect.partner.userId.equals(event.userId, ignoreCase = true)
                                    ) {
                                        activeConversation = ActiveConversationTarget.Direct(
                                            activeDirect.partner.copy(isOnline = event.isOnline),
                                        )
                                        savedStateHandle[KEY_CONV_PARTNER_ONLINE] = event.isOnline
                                    }
                                }
                            }
                            is CoreEvent.NotificationReceived -> {
                                if (isAllowedNotificationKind(event.notification.notificationType)) {
                                    val incoming = event.notification.toUiModel()
                                    viewModelScope.launch(Dispatchers.Main.immediate) {
                                        val deduped = notifications.filterNot { it.id == incoming.id }
                                        notifications = (listOf(incoming) + deduped).toImmutableList()
                                        unreadNotificationsCount = event.unreadNotificationsCount.toInt().coerceAtLeast(0)
                                        if (!incoming.isRead && SoulLinkRealtimeHub.isAppInForegroundNow()) {
                                            val upperType = incoming.notificationType.trim().uppercase()
                                            val bannerCat = if (upperType == "COUPLE_REQUEST") {
                                                InAppBannerCategory.COUPLE
                                            } else {
                                                InAppBannerCategory.INTERACTION
                                            }
                                            val bannerTitle = when (upperType) {
                                                "POST_LIKE" -> "${incoming.actorDisplayName.ifBlank { "Ai đó" }} đã thích bài viết"
                                                "POST_COMMENT" -> "${incoming.actorDisplayName.ifBlank { "Ai đó" }} đã bình luận"
                                                "FRIEND_REQUEST" -> "Lời mời kết bạn mới"
                                                "COUPLE_REQUEST" -> "Lời mời ghép đôi"
                                                else -> "Thông báo mới"
                                            }
                                            showInAppBanner(
                                                InAppBannerNotification(
                                                    id = "notif_${incoming.id}",
                                                    title = bannerTitle,
                                                    body = incoming.previewText.ifBlank { "Nhấn để xem chi tiết" },
                                                    category = bannerCat,
                                                    avatarUrl = incoming.actorAvatarUrl,
                                                    targetTab = if (upperType == "FRIEND_REQUEST" || upperType == "COUPLE_REQUEST") 4 else 0,
                                                    openCoupleSubScreen = upperType == "COUPLE_REQUEST",
                                                    openFriendsSubScreen = upperType == "FRIEND_REQUEST",
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            is CoreEvent.SystemNotificationReceived -> {
                                val incoming = event.notification.toUiModel()
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    val deduped = systemNotifications.filterNot { it.id == incoming.id }
                                    systemNotifications = (listOf(incoming) + deduped).toImmutableList()
                                    if (!incoming.isRead) {
                                        unreadSystemNotificationsCount += 1
                                        if (SoulLinkRealtimeHub.isAppInForegroundNow()) {
                                            showInAppBanner(
                                                InAppBannerNotification(
                                                    id = "sys_${incoming.id}",
                                                    title = incoming.title.ifBlank { "Cảnh báo hệ thống" },
                                                    body = incoming.body.ifBlank { "Có cập nhật bảo mật hoặc thông báo mới" },
                                                    category = InAppBannerCategory.SECURITY,
                                                    targetTab = 4,
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            is CoreEvent.LiveRoomUpdated -> {
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    activeLiveRooms = activeLiveRooms.mapNotNull { r ->
                                        if (r.id == event.roomId) {
                                            if (!event.isActive) null
                                            else r.copy(
                                                viewerCount = event.viewerCount,
                                                likeCount = event.likeCount,
                                                isActive = true,
                                            )
                                        } else r
                                    }.toImmutableList()
                                    activeLiveRoom?.let { cur ->
                                        if (cur.id == event.roomId) {
                                            activeLiveRoom = cur.copy(
                                                viewerCount = event.viewerCount,
                                                likeCount = event.likeCount,
                                                isActive = event.isActive,
                                            )
                                        }
                                    }
                                }
                            }
                            is CoreEvent.LiveChatReceived -> {
                                val msg = event.message.toUiModel()
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    if (activeLiveRoom?.id == msg.roomId) {
                                        liveChatMessages = (liveChatMessages + msg).takeLast(80).toImmutableList()
                                    }
                                }
                            }
                            is CoreEvent.LiveHeartReceived -> {
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    if (activeLiveRoom?.id == event.roomId) {
                                        liveHeartBurstCount += 1
                                        activeLiveRoom = activeLiveRoom?.copy(likeCount = event.likeCount)
                                    }
                                }
                            }
                            is CoreEvent.LiveViewerJoined,
                            is CoreEvent.LiveOfferReceived,
                            is CoreEvent.LiveAnswerReceived,
                            is CoreEvent.LiveIceCandidateReceived -> {
                                liveSignalEvents.tryEmit(event)
                            }
                            is CoreEvent.LiveRoomStarted -> {
                                val started = event.room.toUiModel()
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    if (started.isActive) {
                                        activeLiveRooms = (listOf(started) + activeLiveRooms.filter { it.isActive && it.id != started.id }).toImmutableList()
                                    }
                                }
                            }
                            is CoreEvent.LiveRoomEnded -> {
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    activeLiveRooms = activeLiveRooms.filterNot { it.id == event.roomId }.toImmutableList()
                                    if (activeLiveRoom?.id == event.roomId) {
                                        activeLiveRoom = activeLiveRoom?.copy(isActive = false)
                                    }
                                }
                            }
                            is CoreEvent.FeedSnapshotUpdated -> {
                                _feedState.value = event.snapshot
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    if (!hasLoadedFeedOnce) {
                                        feedPosts = event.snapshot.feedPosts.map { it.toUiModel() }.toImmutableList()
                                    }
                                    savedPosts = event.snapshot.bookmarkedPosts.map { it.toUiModel() }.toImmutableList()
                                    likedPosts = event.snapshot.likedPosts.map { it.toUiModel() }.toImmutableList()
                                    if (event.snapshot.feedPosts.isNotEmpty()) {
                                        clearNetworkError()
                                    }
                                }
                            }
                            is CoreEvent.CoupleDashboardUpdated -> {
                                _pendingCelebration.value = event.pendingCelebration
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    coupleState = event.dashboard.toUiState()
                                    albumMemories = event.dashboard.memories.map { it.toUiModel() }.toImmutableList()
                                    clearNetworkError()
                                }
                            }
                            is CoreEvent.DiagnosticErrorRaised -> {
                                if (!event.error.errorCode.equals("ERR_SESSION_EXPIRED", ignoreCase = true)) {
                                    _diagnosticErrors.update { current ->
                                        current + (event.error.scope to event.error)
                                    }
                                }
                            }
                            is CoreEvent.DiagnosticErrorCleared -> {
                                _diagnosticErrors.update { current ->
                                    current - event.scope
                                }
                            }
                            is CoreEvent.SessionExpired -> Unit
                            is CoreEvent.SessionKickedNewDevice -> {
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    resetOnLogout()
                                }
                                // SoulLinkRealtimeHub đã xử lý notifySessionKickedNewDevice() để tránh hiển thị/thông báo trùng.
                            }
                            is CoreEvent.AppVersionOutdated -> Unit
                            is CoreEvent.DeviceBanned -> {
                                viewModelScope.launch(Dispatchers.Main.immediate) {
                                    resetOnLogout()
                                }
                            }
                            is CoreEvent.MessageRecalled,
                            is CoreEvent.CoupleLifecycleNotified,
                            is CoreEvent.CallSignalingReceived,
                            -> Unit
                        }
                    }
                },
            )
        }.getOrNull()

        // Nạp toàn bộ snapshot SQLite cục bộ trên Dispatchers.IO để không chặn luồng Main khi khởi động
        viewModelScope.launch {
            var sqliteLoadError: AppDiagnosticError? = null
            val loaded = withContext(Dispatchers.IO) {
                val activeDiagnostics = runCatching { engine.getActiveDiagnosticErrors() }
                    .getOrDefault(emptyList())
                if (activeDiagnostics.isNotEmpty()) {
                    _diagnosticErrors.update { current ->
                        activeDiagnostics.associateBy { it.scope } + current
                    }
                }
                val initialFeedSnapshot = runCatching { engine.getFeedStateSnapshot() }.getOrNull()
                val initialProfile = runCatching { loadInitialProfileSnapshot() }
                    .onFailure { err ->
                        if (sqliteLoadError == null) {
                            sqliteLoadError = err.toDiagnosticError("SQLite_Init", "rust-core::get_profile_snapshot")
                        }
                    }
                    .getOrElse { emptyUserProfileSnapshot() }
                val friends = runCatching {
                    engine.getCachedFriendsByArea(null).map { it.toUiModel() }.toImmutableList()
                }.onFailure { err ->
                    if (sqliteLoadError == null) {
                        sqliteLoadError = err.toDiagnosticError("SQLite_Friends", "rust-core::get_cached_friends_by_area")
                    }
                }.getOrElse { persistentListOf() }
                val archived = runCatching {
                    engine.getCachedArchivedConversations().map { it.toUiModel() }.toImmutableList()
                }.onFailure { err ->
                    if (sqliteLoadError == null) {
                        sqliteLoadError = err.toDiagnosticError("SQLite_Archive", "rust-core::get_cached_archived_conversations")
                    }
                }.getOrElse { persistentListOf() }
                val mood = runCatching { engine.getCurrentMood()?.toUiModel() }.getOrNull()
                val anniversaries = runCatching {
                    engine.getCachedAnniversaries().map { it.toUiModel() }.toImmutableList()
                }.getOrElse { persistentListOf() }
                val memories = runCatching {
                    engine.getCachedJournalMemories().map { it.toUiModel() }.toImmutableList()
                }.getOrElse { persistentListOf() }
                val location = runCatching {
                    engine.getMyLocationState()?.toUiModel()
                }.getOrNull() ?: MyLocationUiModel()
                val storedReactions = runCatching {
                    val raw = engine.getAppSetting(SETTING_KEY_MSG_REACTIONS)?.takeIf { it.isNotBlank() }
                        ?: return@runCatching emptyMap()
                    val obj = JSONObject(raw)
                    buildMap {
                        for (k in obj.keys()) {
                            val v = obj.optString(k, "").trim()
                            if (v.isNotEmpty()) put(k, v)
                        }
                    }
                }.getOrDefault(emptyMap())
                InitialSnapshotBundle(
                    profile = initialProfile,
                    friends = friends,
                    archived = archived,
                    mood = mood,
                    anniversaries = anniversaries,
                    memories = memories,
                    location = location,
                    feedSnapshot = initialFeedSnapshot,
                    messageReactions = storedReactions,
                )
            }
            if (loaded.messageReactions.isNotEmpty()) {
                _messageReactions.update { existing -> loaded.messageReactions + existing }
            }
            if (sqliteLoadError != null) {
                chatDiagnosticError = chatDiagnosticError ?: sqliteLoadError
                friendsDiagnosticError = friendsDiagnosticError ?: sqliteLoadError
            }
            profile = loaded.profile
            if (cachedFriends.isEmpty()) cachedFriends = loaded.friends
            if (friendsAreaList.isEmpty()) friendsAreaList = loaded.friends
            if (archivedConversations.isEmpty()) archivedConversations = loaded.archived
            if (!hasLoadedDashboardOnce) {
                coupleState = coupleState.copy(
                    currentMood = coupleState.currentMood ?: loaded.mood,
                    anniversaries = if (coupleState.anniversaries.isEmpty()) loaded.anniversaries else coupleState.anniversaries,
                )
            }
            if (albumMemories.isEmpty()) albumMemories = loaded.memories
            myLocationState = loaded.location
            loaded.feedSnapshot?.let { snapshot ->
                _feedState.value = snapshot
                if (feedPosts.isEmpty() && snapshot.feedPosts.isNotEmpty()) {
                    feedPosts = snapshot.feedPosts.map { it.toUiModel() }.toImmutableList()
                }
                if (savedPosts.isEmpty() && snapshot.bookmarkedPosts.isNotEmpty()) {
                    savedPosts = snapshot.bookmarkedPosts.map { it.toUiModel() }.toImmutableList()
                }
                if (likedPosts.isEmpty() && snapshot.likedPosts.isNotEmpty()) {
                    likedPosts = snapshot.likedPosts.map { it.toUiModel() }.toImmutableList()
                }
            }
        }
    }

    private fun emptyUserProfileSnapshot(): UserProfileUiModel = UserProfileUiModel(
        id = "",
        username = "",
        displayName = "",
        avatarUrl = null,
        coverUrl = null,
        bio = "",
        moodStatus = "",
        nicknameForPartner = "",
        birthday = null,
        gender = "",
        profileTheme = "",
        isOnline = false,
        lastSeenAt = "",
        createdAt = "",
    )

    private data class InitialSnapshotBundle(
        val profile: UserProfileUiModel,
        val friends: ImmutableList<FriendLocationUiModel>,
        val archived: ImmutableList<ArchivedConversationUiModel>,
        val mood: MoodUiModel?,
        val anniversaries: ImmutableList<AnniversaryUiModel>,
        val memories: ImmutableList<JournalMemoryUiModel>,
        val location: MyLocationUiModel,
        val feedSnapshot: FeedStateRecord? = null,
        val messageReactions: Map<String, String> = emptyMap(),
    )

    private fun loadInitialProfileSnapshot(): UserProfileUiModel {
        val snap = engine.getProfileSnapshot().toUiModel()
        val key = snap.id.ifBlank { snap.username }.ifBlank { "default" }
        val contact = SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(appContext, engine, key)
        return snap.copy(
            phoneNumber = contact.phoneNumber,
            email = contact.email,
        )
    }

    // -------------------------------------------------------------------------
    // API cập nhật điều hướng & Back-Stack
    // -------------------------------------------------------------------------

    /**
     * Chuyển tab ở thanh điều hướng đáy (5 tab khóa cứng theo AGENTS.md) và ghi nhận lịch sử
     * tab vào [SavedStateHandle] để nút Back có thể lùi về đúng tab trước đó.
     */
    fun selectTab(index: Int, recordHistory: Boolean = true) {
        val clamped = index.coerceIn(0, 4)
        updateShowMessagesScreen(false)
        updateShowFriendsScreen(false)
        if (selectedTab == clamped) return
        if (recordHistory) {
            // Loại bỏ trùng lặp liền kề và giới hạn tối đa 10 bước để Bundle luôn gọn nhẹ
            val nextStack = (tabBackStack.filterNot { it == clamped } + selectedTab).takeLast(10)
            tabBackStack = nextStack
            savedStateHandle[KEY_TAB_BACK_STACK] = ArrayList(nextStack)
        }
        if (clamped == 0) {
            // Khi chủ động về Trang chủ, xóa ngăn xếp để lần bấm Back tiếp theo đưa app xuống nền
            tabBackStack = emptyList()
            savedStateHandle[KEY_TAB_BACK_STACK] = ArrayList<Int>()
        }
        selectedTab = clamped
        savedStateHandle[KEY_SELECTED_TAB] = clamped
    }

    /**
     * Xử lý nút Back ở cấp màn hình chính:
     * - Nếu đang ở tab khác Trang chủ: quay về tab trước đó trong lịch sử (hoặc Trang chủ 0) và trả về `true`.
     * - Nếu đang ở Trang chủ (tab 0): trả về `false` để Activity gọi `moveTaskToBack(true)`.
     */
    fun popTabBackOrReturnFalseIfHome(): Boolean {
        if (selectedTab == 0) return false
        val previous = tabBackStack.lastOrNull() ?: 0
        val nextStack = if (tabBackStack.isNotEmpty()) tabBackStack.dropLast(1) else emptyList()
        tabBackStack = nextStack
        savedStateHandle[KEY_TAB_BACK_STACK] = ArrayList(nextStack)
        selectedTab = previous.coerceIn(0, 4)
        savedStateHandle[KEY_SELECTED_TAB] = selectedTab
        return true
    }

    fun updateShowAlbumOverlay(show: Boolean) {
        showAlbumOverlay = show
        savedStateHandle[KEY_SHOW_ALBUM_OVERLAY] = show
    }

    fun updateShowProfileSettings(show: Boolean) {
        showProfileSettings = show
        savedStateHandle[KEY_SHOW_PROFILE_SETTINGS] = show
        if (show) {
            showStoryArchive = false
            savedStateHandle[KEY_SHOW_STORY_ARCHIVE] = false
            showSavedAndLiked = false
            savedStateHandle[KEY_SHOW_SAVED_AND_LIKED] = false
            showCoupleSubScreen = false
            savedStateHandle[KEY_SHOW_COUPLE_SUB_SCREEN] = false
        }
    }

    fun updateShowStoryArchive(show: Boolean) {
        showStoryArchive = show
        savedStateHandle[KEY_SHOW_STORY_ARCHIVE] = show
        if (show) {
            showProfileSettings = false
            savedStateHandle[KEY_SHOW_PROFILE_SETTINGS] = false
            showSavedAndLiked = false
            savedStateHandle[KEY_SHOW_SAVED_AND_LIKED] = false
            showCoupleSubScreen = false
            savedStateHandle[KEY_SHOW_COUPLE_SUB_SCREEN] = false
        }
    }

    fun updateShowSavedAndLiked(show: Boolean) {
        showSavedAndLiked = show
        savedStateHandle[KEY_SHOW_SAVED_AND_LIKED] = show
        if (show) {
            showProfileSettings = false
            savedStateHandle[KEY_SHOW_PROFILE_SETTINGS] = false
            showStoryArchive = false
            savedStateHandle[KEY_SHOW_STORY_ARCHIVE] = false
            showCoupleSubScreen = false
            savedStateHandle[KEY_SHOW_COUPLE_SUB_SCREEN] = false
        }
    }

    fun updateShowCoupleSubScreen(show: Boolean) {
        showCoupleSubScreen = show
        savedStateHandle[KEY_SHOW_COUPLE_SUB_SCREEN] = show
        if (show) {
            showProfileSettings = false
            savedStateHandle[KEY_SHOW_PROFILE_SETTINGS] = false
            showStoryArchive = false
            savedStateHandle[KEY_SHOW_STORY_ARCHIVE] = false
            showSavedAndLiked = false
            savedStateHandle[KEY_SHOW_SAVED_AND_LIKED] = false
        }
    }

    fun applyPostBookmarkState(post: FeedPostUiModel, nextBookmarked: Boolean) {
        val updateList: (ImmutableList<FeedPostUiModel>) -> ImmutableList<FeedPostUiModel> = { list ->
            list.map { item ->
                if (item.id == post.id) item.copy(isBookmarked = nextBookmarked) else item
            }.toImmutableList()
        }
        feedPosts = updateList(feedPosts)
        clipPosts = updateList(clipPosts)
        likedPosts = updateList(likedPosts)
        savedPosts = if (nextBookmarked) {
            val updated = post.copy(isBookmarked = true)
            (listOf(updated) + savedPosts.filterNot { it.id == post.id }).toImmutableList()
        } else {
            savedPosts.filterNot { it.id == post.id }.toImmutableList()
        }
    }

    fun applyPostLikeState(
        post: FeedPostUiModel,
        nextLiked: Boolean,
        nextLikesCount: Long,
        nextUserReaction: String? = if (nextLiked) (post.userReaction ?: "heart") else null,
        nextReactionsCount: Map<String, Long> = post.reactionsCount,
    ) {
        val updateList: (ImmutableList<FeedPostUiModel>) -> ImmutableList<FeedPostUiModel> = { list ->
            list.map { item ->
                if (item.id == post.id) item.copy(
                    isLiked = nextLiked,
                    likesCount = nextLikesCount,
                    userReaction = nextUserReaction,
                    reactionsCount = nextReactionsCount,
                ) else item
            }.toImmutableList()
        }
        feedPosts = updateList(feedPosts)
        clipPosts = updateList(clipPosts)
        savedPosts = updateList(savedPosts)
        likedPosts = if (nextLiked) {
            val updated = post.copy(
                isLiked = true,
                likesCount = nextLikesCount,
                userReaction = nextUserReaction,
                reactionsCount = nextReactionsCount,
            )
            (listOf(updated) + likedPosts.filterNot { it.id == post.id }).toImmutableList()
        } else {
            likedPosts.filterNot { it.id == post.id }.toImmutableList()
        }
    }

    fun incrementPostCommentCount(postId: String): FeedPostUiModel? {
        var updatedPost: FeedPostUiModel? = null
        val updateList: (ImmutableList<FeedPostUiModel>) -> ImmutableList<FeedPostUiModel> = { list ->
            list.map { item ->
                if (item.id == postId) {
                    val updated = item.copy(commentsCount = item.commentsCount + 1)
                    if (updatedPost == null) updatedPost = updated
                    updated
                } else {
                    item
                }
            }.toImmutableList()
        }
        feedPosts = updateList(feedPosts)
        clipPosts = updateList(clipPosts)
        savedPosts = updateList(savedPosts)
        likedPosts = updateList(likedPosts)
        return updatedPost
    }

    fun setPostCommentCount(postId: String, authoritativeCount: Long): FeedPostUiModel? {
        val safeCount = authoritativeCount.coerceAtLeast(0L)
        var updatedPost: FeedPostUiModel? = null
        val updateList: (ImmutableList<FeedPostUiModel>) -> ImmutableList<FeedPostUiModel> = { list ->
            var changed = false
            val mapped = list.map { item ->
                if (item.id == postId) {
                    val nextItem = if (item.commentsCount != safeCount) {
                        changed = true
                        item.copy(commentsCount = safeCount)
                    } else {
                        item
                    }
                    if (updatedPost == null) updatedPost = nextItem
                    nextItem
                } else {
                    item
                }
            }
            if (changed) mapped.toImmutableList() else list
        }
        feedPosts = updateList(feedPosts)
        clipPosts = updateList(clipPosts)
        savedPosts = updateList(savedPosts)
        likedPosts = updateList(likedPosts)
        return updatedPost
    }

    fun syncPostsSnapshot(authoritativePosts: List<FeedPostUiModel>) {
        if (authoritativePosts.isEmpty()) return
        val byId = authoritativePosts.associateBy { it.id }
        val syncList: (ImmutableList<FeedPostUiModel>) -> ImmutableList<FeedPostUiModel> = { list ->
            var changed = false
            val mapped = list.map { existing ->
                val fresh = byId[existing.id]
                if (fresh != null && (
                        existing.commentsCount != fresh.commentsCount ||
                            existing.likesCount != fresh.likesCount ||
                            existing.isLiked != fresh.isLiked ||
                            existing.userReaction != fresh.userReaction ||
                            existing.reactionsCount != fresh.reactionsCount ||
                            existing.isBookmarked != fresh.isBookmarked
                        )
                ) {
                    changed = true
                    existing.copy(
                        commentsCount = fresh.commentsCount,
                        likesCount = fresh.likesCount,
                        isLiked = fresh.isLiked,
                        userReaction = fresh.userReaction,
                        reactionsCount = fresh.reactionsCount,
                        isBookmarked = fresh.isBookmarked,
                    )
                } else {
                    existing
                }
            }
            if (changed) mapped.toImmutableList() else list
        }
        feedPosts = syncList(feedPosts)
        clipPosts = syncList(clipPosts)
        savedPosts = syncList(savedPosts)
        likedPosts = syncList(likedPosts)
    }

    // TODO(network-ssl-pinning): Yêu cầu GET không kèm body đã được định tuyến qua Rust Core (SSL Pinning).
    // Các method POST/PUT/PATCH/DELETE (hoặc GET có body) tạm còn dùng HttpURLConnection — cần bổ sung
    // helper signed HTTP tổng quát (method, path, body) trong Rust Core UniFFI.
    suspend fun sendSignedApiRequest(
        method: String,
        path: String,
        jsonBody: String? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val upperMethod = method.trim().uppercase()
        val isIdempotent = upperMethod == "GET" || upperMethod == "HEAD"
        val maxAttempts = if (isIdempotent) 3 else 2
        var didRefreshToken = false
        var didResyncClock = false
        var lastException: Exception? = null

        // GET không body -> dùng Rust Core client đã bật SSL Certificate Pinning.
        if (upperMethod == "GET" && jsonBody == null) {
            for (attempt in 0 until maxAttempts) {
                try {
                    val rawBytes = engine.fetchProtectedMediaBytes(path)
                    val respText = rawBytes.toString(Charsets.UTF_8)
                    withContext(Dispatchers.Main.immediate) {
                        clearNetworkError()
                    }
                    return@withContext JSONObject(respText)
                } catch (e: Exception) {
                    lastException = e
                    val isTransientNetwork = e is java.net.SocketTimeoutException ||
                        e is java.net.ConnectException ||
                        e is java.net.UnknownHostException ||
                        e.message?.contains("timeout", ignoreCase = true) == true
                    if (isTransientNetwork && attempt + 1 < maxAttempts) {
                        val delayMs = if (attempt == 0) 800L else 1500L
                        delay(delayMs)
                        continue
                    }
                    throw e
                }
            }
            throw lastException ?: IllegalStateException("Request failed after retries")
        }

        for (attempt in 0 until maxAttempts) {
            try {
                val attemptStartedAtMs = System.currentTimeMillis()
                val auth = engine.getMediaAuthHeaders(path)
                val signed = if (upperMethod == "GET" && jsonBody == null) {
                    null
                } else {
                    engine.signZeroTrustRequest(upperMethod, path, jsonBody ?: "")
                }
                val url = URL(auth.fullUrl)
                val conn = url.openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = upperMethod
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    // Chặn tự động follow redirect để không rò rỉ Authorization/HMAC header sang origin khác.
                    conn.instanceFollowRedirects = false
                    conn.setRequestProperty("Authorization", auth.authorization)
                    conn.setRequestProperty("x-device-id", signed?.deviceId ?: auth.deviceId)
                    conn.setRequestProperty("x-timestamp", signed?.timestamp ?: auth.timestamp)
                    conn.setRequestProperty("x-nonce", signed?.nonce ?: auth.nonce)
                    conn.setRequestProperty("x-signature", signed?.signature ?: auth.signature)
                    conn.setRequestProperty("x-app-version-code", BuildConfig.VERSION_CODE.toString())
                    conn.setRequestProperty("x-app-version", BuildConfig.VERSION_NAME)
                    conn.setRequestProperty("x-platform", "android")
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.setRequestProperty("Accept", "application/json")

                    if (jsonBody != null) {
                        conn.doOutput = true
                        conn.outputStream.use { os ->
                            os.write(jsonBody.toByteArray(Charsets.UTF_8))
                        }
                    }

                    val statusCode = conn.responseCode
                    if (statusCode in 300..399) {
                        throw IllegalStateException("Yêu cầu bị chuyển hướng bất thường (HTTP $statusCode).")
                    }
                    if (isIdempotent && statusCode in listOf(408, 429, 500, 502, 503, 504) && attempt + 1 < maxAttempts) {
                        val delayMs = if (attempt == 0) 800L else 1500L
                        delay(delayMs)
                        continue
                    }

                    val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
                    val respText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (statusCode !in 200..299) {
                        val errJson = runCatching { JSONObject(respText) }.getOrNull()
                        val errorCode = errJson?.optString("error_code").orEmpty()
                        val rawMsg = errJson?.optString("message")?.takeIf { it.isNotBlank() }
                            ?: "HTTP $statusCode: $respText"

                        if (!didResyncClock && statusCode == 401 && errorCode == "ERR_TIMESTAMP_EXPIRED") {
                            didResyncClock = true
                            if (runCatching { engine.syncServerClock() }.isSuccess) {
                                continue
                            }
                        }

                        if (!didRefreshToken && (statusCode == 401 || errorCode == "ERR_TOKEN_EXPIRED")) {
                            didRefreshToken = true
                            val refreshed = refreshSessionTokenLocked(engine, attemptStartedAtMs)
                            if (refreshed.isSuccess) {
                                continue
                            }
                            throw IllegalStateException("Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại.")
                        }

                        if (statusCode == 401 || errorCode == "ERR_TOKEN_EXPIRED" || errorCode == "ERR_SESSION_EXPIRED") {
                            throw IllegalStateException("Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại.")
                        }
                        if (rawMsg.contains("Invalid Signature", ignoreCase = true)) {
                            throw IllegalStateException("Không thể xác thực yêu cầu (chữ ký không khớp), vui lòng thử lại.")
                        }
                        throw IllegalStateException(rawMsg)
                    }
                    withContext(Dispatchers.Main.immediate) {
                        clearNetworkError()
                    }
                    return@withContext JSONObject(respText)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                lastException = e
                val isTransientNetwork = e is java.net.SocketTimeoutException ||
                    e is java.net.ConnectException ||
                    e is java.net.UnknownHostException ||
                    e.message?.contains("timeout", ignoreCase = true) == true
                if (isIdempotent && isTransientNetwork && attempt + 1 < maxAttempts) {
                    val delayMs = if (attempt == 0) 800L else 1500L
                    delay(delayMs)
                    continue
                }
                throw e
            }
        }
        throw lastException ?: IllegalStateException("Request failed after retries")
    }

    suspend fun reactToPost(post: FeedPostUiModel, reactionKey: String?): Result<FeedPostUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val root = if (reactionKey != null) {
                val body = JSONObject()
                    .put("reaction_type", reactionKey)
                    .put("reaction", reactionKey)
                    .toString()
                sendSignedApiRequest("POST", "/api/v1/posts/${post.id}/react", body)
            } else {
                sendSignedApiRequest("DELETE", "/api/v1/posts/${post.id}/react", null)
            }
            val data = root.optJSONObject("data") ?: JSONObject()
            val reactionsCount = mutableMapOf<String, Long>()
            val rcObj = data.optJSONObject("reactions_count")
            if (rcObj != null) {
                for (k in rcObj.keys()) {
                    reactionsCount[k] = rcObj.optLong(k, 0L)
                }
            }
            val likesCount = data.optLong("likes_count", 0L)
            val isLiked = data.optBoolean("is_liked", false)
            val userReaction = if (data.isNull("user_reaction")) null else data.optString("user_reaction").takeIf { it.isNotBlank() }
            val updated = post.copy(
                isLiked = isLiked,
                likesCount = likesCount,
                userReaction = userReaction,
                reactionsCount = reactionsCount,
            )
            withContext(Dispatchers.Main.immediate) {
                applyPostLikeState(
                    post = post,
                    nextLiked = isLiked,
                    nextLikesCount = likesCount,
                    nextUserReaction = userReaction,
                    nextReactionsCount = reactionsCount,
                )
            }
            updated
        }
    }

    suspend fun reactToComment(comment: PostCommentUiModel, reactionKey: String?): Result<PostCommentUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val root = if (reactionKey != null) {
                val body = JSONObject()
                    .put("reaction_type", reactionKey)
                    .put("reaction", reactionKey)
                    .toString()
                sendSignedApiRequest("POST", "/api/v1/comments/${comment.id}/react", body)
            } else {
                sendSignedApiRequest("DELETE", "/api/v1/comments/${comment.id}/react", null)
            }
            val data = root.optJSONObject("data") ?: JSONObject()
            val reactionsCount = mutableMapOf<String, Long>()
            val rcObj = data.optJSONObject("reactions_count")
            if (rcObj != null) {
                for (k in rcObj.keys()) {
                    reactionsCount[k] = rcObj.optLong(k, 0L)
                }
            }
            val likesCount = data.optLong("likes_count", 0L)
            val isLiked = data.optBoolean("is_liked", false)
            val userReaction = if (data.isNull("user_reaction")) null else data.optString("user_reaction").takeIf { it.isNotBlank() }
            comment.copy(
                isLiked = isLiked,
                likesCount = likesCount,
                userReaction = userReaction,
                reactionsCount = reactionsCount,
            )
        }
    }

    suspend fun fetchCommentsDetailed(postId: String): Result<List<PostCommentUiModel>> = withContext(Dispatchers.IO) {
        runCatching {
            val root = sendSignedApiRequest("GET", "/api/v1/posts/$postId/comments")
            val itemsJson = root.optJSONArray("data")
            buildList {
                if (itemsJson != null) {
                    for (i in 0 until itemsJson.length()) {
                        val obj = itemsJson.optJSONObject(i) ?: continue
                        val id = obj.optNullableString("id") ?: continue
                        val authorObj = obj.optJSONObject("author") ?: JSONObject()
                        val authorId = authorObj.optNullableString("id").orEmpty()
                        val authorUsername = authorObj.optNullableString("username").orEmpty()
                        val authorDisplayName = authorObj.optNullableString("display_name").orEmpty()
                        val authorAvatarUrl = authorObj.optNullableString("avatar_url")
                        val authorVerified = authorObj.optBoolean("is_verified_real_user", false)
                        val content = obj.optString("content", "")
                        val createdAt = obj.optNullableString("created_at").orEmpty()
                        val parentId = obj.optNullableString("parent_id")
                        val likesCount = obj.optLong("likes_count", 0L)
                        val isLiked = obj.optBoolean("is_liked", false)
                        val userReaction = obj.optNullableString("user_reaction")
                        val reactionsCount = mutableMapOf<String, Long>()
                        val rcObj = obj.optJSONObject("reactions_count")
                        if (rcObj != null) {
                            for (k in rcObj.keys()) {
                                reactionsCount[k] = rcObj.optLong(k, 0L)
                            }
                        }
                        add(
                            PostCommentUiModel(
                                id = id,
                                postId = postId,
                                authorId = authorId,
                                authorUsername = authorUsername,
                                authorDisplayName = authorDisplayName,
                                authorAvatarUrl = authorAvatarUrl,
                                authorIsVerifiedRealUser = authorVerified,
                                content = content,
                                createdAt = createdAt,
                                relativeTimeLabel = runCatching { uniffi.soullink_core.formatRelativeTimeViShared(createdAt) }.getOrDefault(""),
                                parentId = parentId,
                                likesCount = likesCount,
                                isLiked = isLiked,
                                userReaction = userReaction,
                                reactionsCount = reactionsCount,
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun createCommentDetailed(postId: String, content: String, parentId: String?): Result<PostCommentUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("content", content.trim())
                if (!parentId.isNullOrBlank()) {
                    put("parent_id", parentId.trim())
                }
            }.toString()
            val root = sendSignedApiRequest("POST", "/api/v1/posts/$postId/comments", body)
            val obj = root.optJSONObject("data") ?: JSONObject()
            val id = obj.optNullableString("id") ?: ""
            val authorObj = obj.optJSONObject("author") ?: JSONObject()
            val authorId = authorObj.optNullableString("id").orEmpty()
            val authorUsername = authorObj.optNullableString("username").orEmpty()
            val authorDisplayName = authorObj.optNullableString("display_name").orEmpty()
            val authorAvatarUrl = authorObj.optNullableString("avatar_url")
            val authorVerified = authorObj.optBoolean("is_verified_real_user", false)
            val createdContent = obj.optString("content", content)
            val createdAt = obj.optNullableString("created_at").orEmpty()
            val returnedParentId = obj.optNullableString("parent_id") ?: parentId
            PostCommentUiModel(
                id = id,
                postId = postId,
                authorId = authorId,
                authorUsername = authorUsername,
                authorDisplayName = authorDisplayName,
                authorAvatarUrl = authorAvatarUrl,
                authorIsVerifiedRealUser = authorVerified,
                content = createdContent,
                createdAt = createdAt,
                relativeTimeLabel = runCatching { uniffi.soullink_core.formatRelativeTimeViShared(createdAt) }.getOrDefault("Vừa xong"),
                parentId = returnedParentId,
                likesCount = 0L,
                isLiked = false,
                userReaction = null,
                reactionsCount = emptyMap(),
            )
        }
    }

    fun removePostFromAllLists(postId: String) {
        feedPosts = feedPosts.filterNot { it.id.equals(postId, ignoreCase = true) }.toImmutableList()
        clipPosts = clipPosts.filterNot { it.id.equals(postId, ignoreCase = true) }.toImmutableList()
        savedPosts = savedPosts.filterNot { it.id.equals(postId, ignoreCase = true) }.toImmutableList()
        likedPosts = likedPosts.filterNot { it.id.equals(postId, ignoreCase = true) }.toImmutableList()
        _feedState.update { current ->
            current.copy(
                feedPosts = current.feedPosts.filterNot { it.id.equals(postId, ignoreCase = true) },
                bookmarkedPosts = current.bookmarkedPosts.filterNot { it.id.equals(postId, ignoreCase = true) },
                likedPosts = current.likedPosts.filterNot { it.id.equals(postId, ignoreCase = true) },
            )
        }
    }

    suspend fun deleteFeedPost(
        targetPost: FeedPostUiModel,
        featureName: String = "Feed_Delete",
    ): Result<Unit> {
        val prevFeed = feedPosts
        val prevClips = clipPosts
        val prevSaved = savedPosts
        val prevLiked = likedPosts
        val prevFeedState = _feedState.value

        removePostFromAllLists(targetPost.id)

        val res = withContext(Dispatchers.IO) {
            runCatching { engine.deleteFeedPost(targetPost.id) }
        }

        res.onSuccess {
            removePostFromAllLists(targetPost.id)
            if (feedDiagnosticError?.featureName == "Feed_Delete") {
                feedDiagnosticError = null
            }
            if (savedAndLikedDiagnosticError?.featureName == "SavedAndLiked_Delete") {
                savedAndLikedDiagnosticError = null
            }
        }.onFailure { err ->
            feedPosts = prevFeed
            clipPosts = prevClips
            savedPosts = prevSaved
            likedPosts = prevLiked
            _feedState.value = prevFeedState
            val baseUrl = withContext(Dispatchers.IO) {
                runCatching { engine.getCoreStatus().apiBaseUrl.trimEnd('/') }.getOrDefault("")
            }
            val diag = err.toDiagnosticError(
                featureName = featureName,
                endpointOrSource = "$baseUrl/api/v1/posts/${targetPost.id}",
            )
            feedDiagnosticError = diag
            if (featureName != "Feed_Delete") {
                savedAndLikedDiagnosticError = diag
            }
        }
        return res
    }

    // -------------------------------------------------------------------------
    // Cửa hàng / Chợ cộng đồng định danh CCCD (/api/v1/market/*)
    // -------------------------------------------------------------------------

    private fun parseMarketItemJson(obj: JSONObject): MarketItemUiModel? {
        val id = obj.optNullableString("id") ?: return null
        val sellerObj = obj.optJSONObject("seller") ?: JSONObject()
        val sellerId = obj.optNullableString("seller_id") ?: sellerObj.optNullableString("id").orEmpty()
        val mediaArr = obj.optJSONArray("media_urls")
        val mediaUrls = buildList {
            if (mediaArr != null) {
                for (i in 0 until mediaArr.length()) {
                    val u = mediaArr.optString(i, "").trim()
                    if (u.isNotBlank()) add(u)
                }
            }
        }
        return MarketItemUiModel(
            id = id,
            sellerId = sellerId,
            title = obj.optString("title", ""),
            description = obj.optString("description", ""),
            price = obj.optLong("price", 0L),
            category = obj.optString("category", "general"),
            conditionStatus = obj.optString("condition_status", "used"),
            locationText = obj.optNullableString("location_text"),
            mediaUrls = mediaUrls,
            status = obj.optString("status", "active"),
            createdAt = obj.optNullableString("created_at").orEmpty(),
            updatedAt = obj.optNullableString("updated_at").orEmpty(),
            seller = MarketSellerUiModel(
                id = sellerObj.optNullableString("id") ?: sellerId,
                username = sellerObj.optNullableString("username").orEmpty(),
                displayName = sellerObj.optNullableString("display_name").orEmpty(),
                avatarUrl = sellerObj.optNullableString("avatar_url"),
                isVerified = sellerObj.optBoolean("is_verified", false),
                sellerTier = sellerObj.optNullableString("seller_tier") ?: "personal",
                shopName = sellerObj.optNullableString("shop_name"),
                sellerRatingAvg = sellerObj.optDouble("seller_rating_avg", 0.0).let {
                    if (it.isNaN()) 0.0 else it
                },
                sellerRatingCount = sellerObj.optInt("seller_rating_count", 0),
            ),
            isMine = obj.optBoolean("is_mine", false) || sellerId.equals(profile.id, ignoreCase = true),
        )
    }

    suspend fun fetchMarketItems(
        search: String? = null,
        category: String? = null,
        mine: Boolean = false,
        limit: Int = 20,
        offset: Int = 0,
    ): Result<List<MarketItemUiModel>> = withContext(Dispatchers.IO) {
        runCatching {
            val params = buildList {
                add("limit=$limit")
                add("offset=$offset")
                if (mine) add("mine=true")
                if (!search.isNullOrBlank()) {
                    add("search=${URLEncoder.encode(search.trim(), "UTF-8")}")
                }
                if (!category.isNullOrBlank() && !category.equals("all", ignoreCase = true)) {
                    add("category=${URLEncoder.encode(category.trim(), "UTF-8")}")
                }
            }.joinToString("&")
            val root = sendSignedApiRequest("GET", "/api/v1/market/items?$params")
            val dataArr = root.optJSONArray("data")
            val list = buildList {
                if (dataArr != null) {
                    for (i in 0 until dataArr.length()) {
                        val obj = dataArr.optJSONObject(i) ?: continue
                        parseMarketItemJson(obj)?.let(::add)
                    }
                }
            }
            withContext(Dispatchers.Main.immediate) {
                if (mine) {
                    myMarketItems = list.toImmutableList()
                } else {
                    marketItems = list.toImmutableList()
                }
            }
            list
        }
    }

    suspend fun fetchMarketItemDetail(itemId: String): Result<MarketItemUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val root = sendSignedApiRequest("GET", "/api/v1/market/items/$itemId")
            val obj = root.optJSONObject("data") ?: throw IllegalStateException("Không tìm thấy sản phẩm")
            val item = parseMarketItemJson(obj) ?: throw IllegalStateException("Dữ liệu sản phẩm không hợp lệ")
            withContext(Dispatchers.Main.immediate) {
                if (selectedMarketItem?.id == item.id) {
                    selectedMarketItem = item
                }
            }
            item
        }
    }

    suspend fun uploadMarketImageBytes(webpBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            engine.uploadMarketImageBytes(webpBytes)
        }
    }

    suspend fun createMarketItem(
        title: String,
        description: String,
        price: Long,
        category: String,
        conditionStatus: String,
        locationText: String?,
        mediaUrls: List<String>,
    ): Result<MarketItemUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("title", title.trim())
                put("description", description.trim())
                put("price", price)
                put("category", category)
                put("condition_status", conditionStatus)
                if (!locationText.isNullOrBlank()) {
                    put("location_text", locationText.trim())
                }
                put("media_urls", org.json.JSONArray(mediaUrls))
            }.toString()
            val root = sendSignedApiRequest("POST", "/api/v1/market/items", body)
            val obj = root.optJSONObject("data") ?: throw IllegalStateException("Không tạo được tin đăng")
            val created = parseMarketItemJson(obj) ?: throw IllegalStateException("Dữ liệu trả về không hợp lệ")
            withContext(Dispatchers.Main.immediate) {
                marketItems = (listOf(created) + marketItems.filterNot { it.id == created.id }).toImmutableList()
                myMarketItems = (listOf(created) + myMarketItems.filterNot { it.id == created.id }).toImmutableList()
            }
            created
        }
    }

    suspend fun updateMarketItemStatus(itemId: String, nextStatus: String): Result<MarketItemUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("status", nextStatus).toString()
            val root = sendSignedApiRequest("PATCH", "/api/v1/market/items/$itemId/status", body)
            val obj = root.optJSONObject("data") ?: throw IllegalStateException("Không thể cập nhật trạng thái")
            val updated = parseMarketItemJson(obj) ?: throw IllegalStateException("Dữ liệu trả về không hợp lệ")
            withContext(Dispatchers.Main.immediate) {
                marketItems = if (updated.status == "active") {
                    marketItems.map { if (it.id == itemId) updated else it }.toImmutableList()
                } else {
                    marketItems.filterNot { it.id == itemId }.toImmutableList()
                }
                myMarketItems = myMarketItems.map { if (it.id == itemId) updated else it }.toImmutableList()
                if (selectedMarketItem?.id == itemId) {
                    selectedMarketItem = updated
                }
            }
            updated
        }
    }

    var proSellerStatus by mutableStateOf<ProSellerStatusUiModel?>(null)

    private fun parseProSellerStatusJson(obj: JSONObject): ProSellerStatusUiModel =
        ProSellerStatusUiModel(
            sellerTier = obj.optNullableString("seller_tier") ?: "personal",
            shopName = obj.optNullableString("shop_name"),
            shopCategory = obj.optNullableString("shop_category"),
            shopDescription = obj.optNullableString("shop_description"),
            isVerified = obj.optBoolean("is_verified", false),
            sellerRatingAvg = obj.optDouble("seller_rating_avg", 0.0).let { if (it.isNaN()) 0.0 else it },
            sellerRatingCount = obj.optInt("seller_rating_count", 0),
            latestApplicationStatus = obj.optNullableString("latest_application_status"),
            adminNote = obj.optNullableString("admin_note"),
        )

    suspend fun fetchProSellerStatus(): Result<ProSellerStatusUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val root = sendSignedApiRequest("GET", "/api/v1/market/pro-seller/status")
            val obj = root.optJSONObject("data") ?: JSONObject()
            val status = parseProSellerStatusJson(obj)
            withContext(Dispatchers.Main.immediate) {
                proSellerStatus = status
            }
            status
        }
    }

    suspend fun applyProSeller(
        shopName: String,
        shopCategory: String,
        description: String,
    ): Result<ProSellerStatusUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("shop_name", shopName.trim())
                put("shop_category", shopCategory.trim())
                put("description", description.trim())
            }.toString()
            val root = sendSignedApiRequest("POST", "/api/v1/market/pro-seller/apply", body)
            val obj = root.optJSONObject("data") ?: JSONObject()
            val status = parseProSellerStatusJson(obj)
            withContext(Dispatchers.Main.immediate) {
                proSellerStatus = status
            }
            status
        }
    }

    private fun parseSellerReviewsJson(obj: JSONObject, fallbackSellerId: String): SellerReviewsSummaryUiModel {
        val arr = obj.optJSONArray("reviews")
        val reviews = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i) ?: continue
                    val id = r.optNullableString("id") ?: continue
                    add(
                        SellerReviewUiModel(
                            id = id,
                            sellerId = r.optNullableString("seller_id") ?: fallbackSellerId,
                            reviewerId = r.optNullableString("reviewer_id").orEmpty(),
                            reviewerUsername = r.optNullableString("reviewer_username").orEmpty(),
                            reviewerDisplayName = r.optNullableString("reviewer_display_name").orEmpty(),
                            reviewerAvatarUrl = r.optNullableString("reviewer_avatar_url"),
                            reviewerIsVerified = r.optBoolean("reviewer_is_verified", false),
                            itemId = r.optNullableString("item_id"),
                            rating = r.optInt("rating", 5).coerceIn(1, 5),
                            comment = r.optNullableString("comment"),
                            createdAt = r.optNullableString("created_at").orEmpty(),
                        )
                    )
                }
            }
        }.toImmutableList()
        val avg = obj.optDouble("seller_rating_avg", 0.0).let { if (it.isNaN()) 0.0 else it }
        val count = obj.optInt("seller_rating_count", 0)
        return SellerReviewsSummaryUiModel(
            sellerId = obj.optNullableString("seller_id") ?: fallbackSellerId,
            sellerRatingAvg = avg,
            sellerRatingCount = count,
            reviews = reviews,
        )
    }

    suspend fun fetchSellerReviews(sellerId: String): Result<SellerReviewsSummaryUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val root = sendSignedApiRequest("GET", "/api/v1/market/sellers/$sellerId/reviews")
            val obj = root.optJSONObject("data") ?: JSONObject()
            parseSellerReviewsJson(obj, sellerId)
        }
    }

    suspend fun submitSellerReview(
        sellerId: String,
        itemId: String?,
        rating: Int,
        comment: String?,
    ): Result<SellerReviewsSummaryUiModel> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                if (!itemId.isNullOrBlank()) put("item_id", itemId)
                put("rating", rating.coerceIn(1, 5))
                if (!comment.isNullOrBlank()) put("comment", comment.trim())
            }.toString()
            val root = sendSignedApiRequest("POST", "/api/v1/market/sellers/$sellerId/reviews", body)
            val obj = root.optJSONObject("data") ?: JSONObject()
            val summary = parseSellerReviewsJson(obj, sellerId)
            withContext(Dispatchers.Main.immediate) {
                marketItems = marketItems.map { item ->
                    if (item.seller.id == sellerId) {
                        item.copy(
                            seller = item.seller.copy(
                                sellerRatingAvg = summary.sellerRatingAvg,
                                sellerRatingCount = summary.sellerRatingCount,
                            )
                        )
                    } else {
                        item
                    }
                }.toImmutableList()
                selectedMarketItem?.let { current ->
                    if (current.seller.id == sellerId) {
                        selectedMarketItem = current.copy(
                            seller = current.seller.copy(
                                sellerRatingAvg = summary.sellerRatingAvg,
                                sellerRatingCount = summary.sellerRatingCount,
                            )
                        )
                    }
                }
            }
            summary
        }
    }

    suspend fun deleteMarketItem(itemId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            sendSignedApiRequest("DELETE", "/api/v1/market/items/$itemId")
            withContext(Dispatchers.Main.immediate) {
                marketItems = marketItems.filterNot { it.id == itemId }.toImmutableList()
                myMarketItems = myMarketItems.filterNot { it.id == itemId }.toImmutableList()
                if (selectedMarketItem?.id == itemId) {
                    selectedMarketItem = null
                }
            }
            Unit
        }
    }

    fun updateShowMessageArchive(show: Boolean) {
        showMessageArchive = show
        savedStateHandle[KEY_SHOW_MESSAGE_ARCHIVE] = show
    }

    fun updateShowMessagesScreen(show: Boolean) {
        showMessagesScreen = show
        savedStateHandle[KEY_SHOW_MESSAGES_SCREEN] = show
        if (show) {
            updateShowFriendsScreen(false)
        }
    }

    fun updateShowFriendsScreen(show: Boolean) {
        showFriendsScreen = show
        savedStateHandle[KEY_SHOW_FRIENDS_SCREEN] = show
        if (show) {
            showMessagesScreen = false
            savedStateHandle[KEY_SHOW_MESSAGES_SCREEN] = false
            showMusicScreen = false
            savedStateHandle[KEY_SHOW_MUSIC_SCREEN] = false
        }
    }

    fun updateShowMusicScreen(show: Boolean) {
        showMusicScreen = show
        savedStateHandle[KEY_SHOW_MUSIC_SCREEN] = show
        if (show) {
            showMessagesScreen = false
            savedStateHandle[KEY_SHOW_MESSAGES_SCREEN] = false
            showFriendsScreen = false
            savedStateHandle[KEY_SHOW_FRIENDS_SCREEN] = false
        }
    }

    fun isConversationArchived(conversationType: String, targetId: String): Boolean =
        archivedConversations.any {
            it.conversationType.equals(conversationType, ignoreCase = true) &&
                it.targetId.equals(targetId, ignoreCase = true)
        }

    fun updateActiveConversation(target: ActiveConversationTarget?) {
        activeConversation = target
        when (target) {
            null -> {
                savedStateHandle[KEY_CONV_KIND] = null
            }
            is ActiveConversationTarget.Direct -> {
                val p = target.partner
                markConversationRead("DIRECT", p.userId)
                savedStateHandle[KEY_CONV_KIND] = "DIRECT"
                savedStateHandle[KEY_CONV_PARTNER_ID] = p.userId
                savedStateHandle[KEY_CONV_PARTNER_USERNAME] = p.username
                savedStateHandle[KEY_CONV_PARTNER_DISPLAY] = p.displayName
                savedStateHandle[KEY_CONV_PARTNER_AVATAR] = p.avatarUrl
                savedStateHandle[KEY_CONV_PARTNER_ONLINE] = p.isOnline
                savedStateHandle[KEY_CONV_PARTNER_VERIFIED] = p.isVerifiedRealUser
                savedStateHandle[KEY_CONV_PARTNER_RELATION] = p.relationType
                savedStateHandle[KEY_CONV_PARTNER_MOOD] = p.moodSummary
            }
            is ActiveConversationTarget.Group -> {
                val g = target.group
                markConversationRead("GROUP", g.id)
                savedStateHandle[KEY_CONV_KIND] = "GROUP"
                writeGroupToHandle(KEY_CONV_GROUP_PREFIX, g)
            }
        }
    }

    fun updateActiveCommunityGroup(group: GroupSummaryUiModel?) {
        activeCommunityGroup = group
        if (group == null) {
            savedStateHandle[KEY_COMM_GROUP_PREFIX + "id"] = null
        } else {
            writeGroupToHandle(KEY_COMM_GROUP_PREFIX, group)
        }
    }

    // -------------------------------------------------------------------------
    // API lưu bản nháp & vị trí cuộn
    // -------------------------------------------------------------------------

    fun triggerHomeReselect() {
        homeReselectTrigger += 1
    }

    fun triggerVideoReselect() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastVideoReselectAtMs < 600L) return
        lastVideoReselectAtMs = now
        videoReselectTrigger += 1
    }

    fun buildHomeDisplayedPosts(
        posts: List<FeedPostUiModel>,
        filterFriendsOnly: Boolean,
        friendIds: Set<String>,
    ): ImmutableList<FeedPostUiModel> {
        if (posts.isEmpty()) return persistentListOf()
        val nonClipPosts = posts.filterNot { it.postKind.equals("clip", ignoreCase = true) }
        val basePosts = if (nonClipPosts.isNotEmpty()) nonClipPosts else posts
        if (!filterFriendsOnly) {
            return basePosts.toImmutableList()
        }
        val friendMatched = basePosts.filter { post ->
            post.authorId.trim().lowercase() in friendIds ||
                post.visibility.equals("FRIENDS", ignoreCase = true) ||
                post.isMine
        }
        return (if (friendMatched.isNotEmpty()) friendMatched else basePosts).toImmutableList()
    }

    /**
     * Sắp xếp giãn cách tác giả (author spacing): hạn chế tối đa các bài viết của cùng 1 author_id
     * đứng sát cạnh nhau liên tiếp, nhưng TUYỆT ĐỐI không ẩn hay loại bỏ bất kỳ bài viết nào.
     */
    private fun spacePostsByAuthor(posts: List<FeedPostUiModel>): ImmutableList<FeedPostUiModel> {
        if (posts.size <= 2) return posts.toImmutableList()
        val remaining = ArrayDeque(posts)
        val result = ArrayList<FeedPostUiModel>(posts.size)
        var lastAuthorKey: String? = null
        while (remaining.isNotEmpty()) {
            val pickIdx = if (lastAuthorKey != null) {
                val idx = remaining.indexOfFirst { post ->
                    post.authorId.trim().lowercase() != lastAuthorKey
                }
                if (idx >= 0) idx else 0
            } else {
                0
            }
            val picked = remaining.removeAt(pickIdx)
            lastAuthorKey = picked.authorId.trim().lowercase().takeIf { it.isNotEmpty() }
            result.add(picked)
        }
        return result.toImmutableList()
    }

    fun updateFeedDraft(text: String) {
        feedDraftContent = text
        savedStateHandle[KEY_FEED_DRAFT] = text
    }

    fun updateFeedShowStoryCreator(show: Boolean) {
        feedShowStoryCreator = show
        savedStateHandle[KEY_FEED_SHOW_STORY_CREATOR] = show
    }

    fun updateFeedShowInAppCamera(show: Boolean) {
        feedShowInAppCamera = show
        savedStateHandle[KEY_FEED_SHOW_IN_APP_CAMERA] = show
    }

    fun openFeedMediaEditor(draft: MediaFilterDraft?) {
        feedEditingMedia = draft
        persistMediaDraft(KEY_FEED_EDITING_MEDIA_URI, KEY_FEED_EDITING_MEDIA_IS_VIDEO, draft)
    }

    fun selectFeedImage(uri: Uri) {
        val draft = MediaFilterDraft.Photo(uri)
        feedCachedMediaFilePath?.let { oldPath ->
            VideoProcessor.cleanupTranscodeTempFile(File(oldPath))
        }
        assignFeedRawPickedDraft(draft)
        assignFeedSelectedMedia(draft)
        assignFeedSelectedMediaType("image")
        assignFeedCachedMediaFilePath(null)
        setFeedVideoMetadata(sizeBytes = 0L, durationMs = 0L, width = 0, height = 0)
        assignFeedSelectedFilter(SoulLinkFilterPreset.ORIGINAL)
        setFeedIsPreExported(false)
        feedLastPhotoSpec = null
        feedLastVideoSpec = null
        setFeedMusicTrackId(null)
        feedExportedVideoThumbBytes = null
        openFeedMediaEditor(draft)
        feedPublishStatusMessage = null
    }

    fun selectFeedVideo(uri: Uri, onInspectFailureHaptic: () -> Unit = {}) {
        val draft = MediaFilterDraft.Video(uri)
        feedCachedMediaFilePath?.let { oldPath ->
            VideoProcessor.cleanupTranscodeTempFile(File(oldPath))
        }
        assignFeedRawPickedDraft(draft)
        assignFeedSelectedMedia(draft)
        assignFeedSelectedMediaType("video")
        assignFeedCachedMediaFilePath(null)
        setFeedVideoMetadata(sizeBytes = 0L, durationMs = 0L, width = 0, height = 0)
        assignFeedSelectedFilter(SoulLinkFilterPreset.ORIGINAL)
        setFeedIsPreExported(false)
        feedLastPhotoSpec = null
        feedLastVideoSpec = null
        setFeedMusicTrackId(null)
        feedExportedVideoThumbBytes = null
        val defaultQuality = NetworkStateMonitor.currentDefaultVideoExportQuality()
        setFeedSelectedVideoQuality(defaultQuality, isManualOverride = false)
        openFeedMediaEditor(draft)
        feedPublishStatusMessage = null

        viewModelScope.launch {
            runCatching {
                VideoProcessor.inspectVideoFast(appContext, uri)
            }.onSuccess { fastMeta ->
                if (feedSelectedMedia?.uri == uri) {
                    setFeedVideoMetadata(
                        sizeBytes = fastMeta.fileSizeBytes,
                        durationMs = fastMeta.durationMs,
                        width = fastMeta.width,
                        height = fastMeta.height,
                    )
                }
            }.onFailure { err ->
                if (feedSelectedMedia?.uri == uri || feedEditingMedia?.uri == uri) {
                    clearFeedMediaDraft(deleteCachedTempFile = true)
                    onInspectFailureHaptic()
                    feedDiagnosticError = err.toDiagnosticError(
                        featureName = "Upload_Video_Feed",
                        endpointOrSource = "VideoProcessor.inspectVideoFast($uri)",
                    )
                }
            }
        }
    }

    fun applyFeedMediaEditorResult(result: MediaEditorResult) {
        openFeedMediaEditor(null)
        when (result) {
            is MediaEditorResult.Photo -> {
                val draft = MediaFilterDraft.Photo(result.exportedUri)
                assignFeedSelectedMedia(draft)
                assignFeedSelectedMediaType("image")
                assignFeedSelectedFilter(result.editSpec.filter)
                feedLastPhotoSpec = result.editSpec
                setFeedIsPreExported(true)
            }
            is MediaEditorResult.Video -> {
                val nextPath = if (result.isDeferredBackgroundExport) {
                    null
                } else {
                    result.exportedFile?.absolutePath
                }
                val prevPath = feedCachedMediaFilePath
                if (prevPath != null && prevPath != nextPath) {
                    VideoProcessor.cleanupTranscodeTempFile(File(prevPath))
                }
                val draft = MediaFilterDraft.Video(result.exportedUri)
                assignFeedSelectedMedia(draft)
                assignFeedSelectedMediaType("video")
                assignFeedCachedMediaFilePath(nextPath)
                setFeedVideoMetadata(
                    sizeBytes = result.sizeBytes,
                    durationMs = result.durationMs,
                    width = result.width,
                    height = result.height,
                )
                assignFeedSelectedFilter(result.editSpec.filter)
                feedLastVideoSpec = result.editSpec
                setFeedMusicTrackId(result.musicTrackId)
                feedExportedVideoThumbBytes = result.thumbnailBytes
                setFeedIsPreExported(!result.isDeferredBackgroundExport && nextPath != null)
                feedDraftPostKind = result.postKind
            }
        }
    }

    fun updateFeedDraftPostKind(kind: String) {
        feedDraftPostKind = if (kind.equals("clip", ignoreCase = true)) "clip" else "post"
    }

    fun updateFeedDraftVisibility(visibility: String) {
        val normalized = when (visibility.trim().lowercase()) {
            "friends" -> "friends"
            "couple" -> "couple"
            "private", "only_me" -> "private"
            else -> "public"
        }
        feedDraftVisibility = normalized
        savedStateHandle[KEY_FEED_DRAFT_VISIBILITY] = normalized
    }

    fun updateFeedMusicTrackId(trackId: String?) {
        setFeedMusicTrackId(trackId)
    }

    fun applyPostVisibilityState(postId: String, visibility: String) {
        val normalized = visibility.trim().uppercase()
        feedPosts = feedPosts.map { item ->
            if (item.id == postId) item.copy(visibility = normalized) else item
        }.toImmutableList()
        clipPosts = clipPosts.map { item ->
            if (item.id == postId) item.copy(visibility = normalized) else item
        }.toImmutableList()
        savedPosts = savedPosts.map { item ->
            if (item.id == postId) item.copy(visibility = normalized) else item
        }.toImmutableList()
        likedPosts = likedPosts.map { item ->
            if (item.id == postId) item.copy(visibility = normalized) else item
        }.toImmutableList()
    }

    fun clearFeedMediaDraft(deleteCachedTempFile: Boolean = true) {
        if (deleteCachedTempFile) {
            feedCachedMediaFilePath?.let { path ->
                VideoProcessor.cleanupTranscodeTempFile(File(path))
            }
        }
        openFeedMediaEditor(null)
        assignFeedRawPickedDraft(null)
        assignFeedSelectedMedia(null)
        assignFeedSelectedMediaType(null)
        assignFeedCachedMediaFilePath(null)
        setFeedVideoMetadata(sizeBytes = 0L, durationMs = 0L, width = 0, height = 0)
        assignFeedSelectedFilter(SoulLinkFilterPreset.ORIGINAL)
        setFeedIsPreExported(false)
        feedLastPhotoSpec = null
        feedLastVideoSpec = null
        setFeedMusicTrackId(null)
        feedExportedVideoThumbBytes = null
        feedDraftPostKind = "post"
        setFeedSelectedVideoQuality(NetworkStateMonitor.currentDefaultVideoExportQuality(), isManualOverride = false)
    }

    fun updateFeedVideoExportQuality(
        quality: VideoExportQuality,
        isManualOverride: Boolean = true,
    ) {
        if (isManualOverride && feedSelectedVideoQuality != quality && feedIsMediaPreExported) {
            // Nếu người dùng đổi chế độ 1080p/720p trên thẻ xem trước, hủy file pre-exported cũ để Worker nén đúng chuẩn mới
            feedCachedMediaFilePath?.let { oldPath ->
                VideoProcessor.cleanupTranscodeTempFile(File(oldPath))
            }
            assignFeedCachedMediaFilePath(null)
            setFeedIsPreExported(false)
            feedRawPickedDraft?.let { raw ->
                assignFeedSelectedMedia(raw)
            }
        }
        setFeedSelectedVideoQuality(quality, isManualOverride = isManualOverride)
    }

    private fun setFeedSelectedVideoQuality(
        quality: VideoExportQuality,
        isManualOverride: Boolean,
    ) {
        feedSelectedVideoQuality = quality
        feedHasManualVideoQualityOverride = isManualOverride
        savedStateHandle[KEY_FEED_VIDEO_EXPORT_QUALITY] = quality.name
        savedStateHandle[KEY_FEED_VIDEO_QUALITY_MANUAL] = isManualOverride
    }

    /**
     * Áp kết quả bài viết vừa được Worker nền xử lý & đăng thành công vào đầu bảng tin.
     */
    fun applyBackgroundFeedPostSuccess(created: FeedPostUiModel) {
        val isClip = created.postKind.equals("clip", ignoreCase = true)
        if (isClip) {
            if (clipPosts.none { it.id == created.id }) {
                clipPosts = (listOf(created) + clipPosts).toImmutableList()
            }
        } else {
            if (feedPosts.none { it.id == created.id }) {
                feedPosts = (listOf(created) + feedPosts).toImmutableList()
            }
        }
        feedPublishStatusMessage = null
        feedDiagnosticError = null
    }

    fun addFeedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val existingUris = feedSelectedImages.asSequence().map { it.uri }.toHashSet()
        val remainingSlots = (10 - feedSelectedImages.size).coerceAtLeast(0)
        if (remainingSlots <= 0) return
        val added = uris.asSequence()
            .filter { it !in existingUris }
            .take(remainingSlots)
            .map { MediaFilterDraft.Photo(uri = it) }
            .toList()
        if (added.isNotEmpty()) {
            feedSelectedImages = feedSelectedImages + added
        }
    }

    fun removeFeedImage(uri: Uri) {
        feedSelectedImages = feedSelectedImages.filterNot { it.uri == uri }
        if (feedSelectedMedia is MediaFilterDraft.Photo && feedSelectedMedia?.uri == uri) {
            assignFeedSelectedMedia(null)
            assignFeedSelectedMediaType(null)
        }
    }

    fun clearFeedImages() {
        feedSelectedImages = emptyList()
    }

    /**
     * Thực thi nén & upload bài viết (ảnh/video) trên `CoroutineScope` cấp `Application` (`SupervisorJob()`)
     * kết hợp `WorkManager` và `Mutex` chống kích hoạt trùng khi UI recompose hoặc xoay màn hình.
     */
    fun publishFeedPost(
        postKind: String = feedDraftPostKind,
        visibility: String = feedDraftVisibility,
        onSyncLocationForNearby: suspend () -> Unit = {},
        onCompletedHaptic: () -> Unit = {},
        onFailedHaptic: () -> Unit = {},
    ) {
        val text = feedDraftContent.trim()
        val media = feedSelectedMedia
        val extraPhotos = feedSelectedImages.toList()
        if (text.isEmpty() && media == null && extraPhotos.isEmpty()) return

        val normalizedPostKind = if (postKind.equals("clip", ignoreCase = true)) "clip" else "post"
        val normalizedVisibility = when (visibility.trim().lowercase()) {
            "friends" -> "friends"
            "couple" -> "couple"
            "private", "only_me" -> "private"
            else -> "public"
        }
        val filterSnapshot = feedSelectedFilter
        val preExportedSnapshot = feedIsMediaPreExported
        val cachedPathSnapshot = feedCachedMediaFilePath
        val photoSpecSnapshot = feedLastPhotoSpec
        val videoSpecSnapshot = feedLastVideoSpec
        val videoQualitySnapshot = feedSelectedVideoQuality
        val thumbSnapshot = feedExportedVideoThumbBytes
        val widthSnapshot = feedCachedVideoWidth
        val heightSnapshot = feedCachedVideoHeight
        val durationSnapshot = feedCachedVideoDurationMs

        if (media is MediaFilterDraft.Video) {
            if (MediaTaskCoordinator.isVideoUploadInProgress()) {
                feedPublishStatusMessage = "Đang có video khác được xử lý, vui lòng chờ hoàn tất."
                return
            }
            val preExportedPath = if (preExportedSnapshot) {
                cachedPathSnapshot?.takeIf { File(it).exists() }
            } else {
                null
            }
            val provinceSnapshot = homeLocationAreaLabel
                ?: myLocationState.cityDistrict.takeIf { it.isNotBlank() }
            val distanceSnapshot = if (homeFeedMode == HomeFeedMode.NEARBY && homeLocationCoords != null) 0.0 else null
            val shouldSyncLoc = homeLocationCoords == null && myLocationState.isSharingEnabled
            val dedupKey = "feed|${media.uri}|${extraPhotos.size}|${text.hashCode()}|${videoSpecSnapshot?.hashCode() ?: 0}|${filterSnapshot.id}|${videoQualitySnapshot.name}"
            val taskId = java.util.UUID.randomUUID().toString()
            val enqueued = MediaTaskCoordinator.enqueueBackgroundVideoJob(
                context = appContext,
                request = BackgroundMediaUploadRequest(
                    taskId = taskId,
                    dedupKey = dedupKey,
                    uniqueWorkName = "soullink_bg_feed_${dedupKey.hashCode()}",
                    kind = BackgroundMediaJobKind.FEED_POST,
                    title = "video bài viết (${videoQualitySnapshot.chipLabel})",
                    sourceUri = media.uri,
                    isVideo = true,
                    textContent = text,
                    filter = filterSnapshot,
                    isPreExported = preExportedPath != null,
                    preExportedFilePath = preExportedPath,
                    videoEditSpec = (videoSpecSnapshot ?: VideoEditSpec(filter = filterSnapshot))
                        .copy(exportQuality = videoQualitySnapshot),
                    videoExportQuality = videoQualitySnapshot,
                    thumbnailBytes = thumbSnapshot,
                    width = widthSnapshot,
                    height = heightSnapshot,
                    durationMs = durationSnapshot,
                    durationHintMs = durationSnapshot,
                    province = provinceSnapshot,
                    distanceKm = distanceSnapshot,
                    shouldSyncLocation = shouldSyncLoc,
                    onSyncLocation = onSyncLocationForNearby,
                    extraImageUris = if (normalizedPostKind == "clip") emptyList() else extraPhotos.map { it.uri },
                    postKind = normalizedPostKind,
                    visibility = normalizedVisibility,
                ),
            )
            if (enqueued) {
                updateFeedDraft("")
                clearFeedMediaDraft(deleteCachedTempFile = false)
                clearFeedImages()
                updateFeedDraftVisibility("public")
                feedPublishStatusMessage = null
                feedDiagnosticError = null
                onCompletedHaptic()
            } else {
                onFailedHaptic()
                feedPublishStatusMessage = "Không thể xếp hàng đăng video, bản nháp đã được giữ lại."
            }
            return
        }

        val publishKey = "${media?.uri ?: "text"}|${extraPhotos.size}|${text.hashCode()}"

        val appMediaScope = SoulLinkApplication.getMediaScope(appContext)
        appMediaScope.launch {
            val acquired = feedPublishMutex.withLock {
                if (isPublishingFeedPost || activeFeedPublishKey != null) {
                    false
                } else {
                    activeFeedPublishKey = publishKey
                    isPublishingFeedPost = true
                    feedPublishButtonLabel = "Đang chuẩn bị..."
                    feedPublishProgress = null
                    feedPublishStatusMessage = null
                    true
                }
            }
            if (!acquired) return@launch

            try {
                MediaTaskCoordinator.withTrackedWork(appContext) {
                    val uploadedImages = mutableListOf<String>()

                    val photosToUpload = buildList {
                        if (media is MediaFilterDraft.Photo) {
                            add(media)
                        }
                        extraPhotos.forEach { extra ->
                            if (none { it.uri == extra.uri }) {
                                add(extra)
                            }
                        }
                    }.take(10)

                    if (photosToUpload.isNotEmpty()) {
                        photosToUpload.forEachIndexed { idx, photoItem ->
                            feedPublishStatusMessage = "Đang tải ảnh ${idx + 1}/${photosToUpload.size}..."
                            feedPublishButtonLabel = "Đang tải ảnh (${idx + 1}/${photosToUpload.size})..."
                            val isPrimaryEdited = media is MediaFilterDraft.Photo && photoItem.uri == media.uri
                            val preExportedBytes = if (isPrimaryEdited && preExportedSnapshot && photoItem.uri.scheme == "file") {
                                photoItem.uri.path?.let { File(it) }?.takeIf { it.exists() }?.readBytes()
                            } else {
                                null
                            }
                            val webpBytes = preExportedBytes ?: ImageFilterProcessor.renderEditedPhotoWebpBytes(
                                context = appContext,
                                uri = photoItem.uri,
                                editSpec = if (isPrimaryEdited) {
                                    photoSpecSnapshot ?: PhotoEditSpec(filter = filterSnapshot)
                                } else {
                                    PhotoEditSpec(filter = SoulLinkFilterPreset.ORIGINAL)
                                },
                            )
                            val url = withContext(Dispatchers.IO) {
                                engine.uploadPostImageBytes(webpBytes)
                            }
                            uploadedImages.add(url)
                        }
                    }

                    feedPublishProgress = null
                    feedPublishButtonLabel = "Đang đăng bài..."
                    feedPublishStatusMessage = "Đang đăng bài..."
                    if (homeLocationCoords == null &&
                        LocationTracker.hasAnyLocationPermission(appContext) &&
                        myLocationState.isSharingEnabled
                    ) {
                        runCatching { onSyncLocationForNearby() }
                    }
                    val created = withContext(Dispatchers.IO) {
                        engine.createFeedPost(
                            content = text,
                            imageUrls = uploadedImages,
                            videoUrl = null,
                            videoThumbnailUrl = null,
                            postKind = normalizedPostKind,
                        ).toUiModel().copy(
                            isMine = true,
                            visibility = normalizedVisibility.uppercase(),
                            province = homeLocationAreaLabel
                                ?: myLocationState.cityDistrict.takeIf { it.isNotBlank() },
                            distanceKm = if (homeFeedMode == HomeFeedMode.NEARBY && homeLocationCoords != null) 0.0 else null,
                        )
                    }
                    if (created.postKind.equals("clip", ignoreCase = true)) {
                        if (clipPosts.none { it.id == created.id }) {
                            clipPosts = (listOf(created) + clipPosts).toImmutableList()
                        }
                    } else {
                        feedPosts = (listOf(created) + feedPosts).toImmutableList()
                    }
                    updateFeedDraft("")
                    clearFeedMediaDraft(deleteCachedTempFile = true)
                    clearFeedImages()
                    updateFeedDraftVisibility("public")
                    feedPublishStatusMessage = null
                    feedDiagnosticError = null
                    onCompletedHaptic()
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    onFailedHaptic()
                    val baseUrl = withContext(Dispatchers.IO) {
                        runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                    }
                    feedDiagnosticError = e.toDiagnosticError(
                        featureName = "Feed_Publish",
                        endpointOrSource = "$baseUrl/api/v1/feed/posts",
                    )
                }
            } finally {
                feedPublishButtonLabel = null
                feedPublishProgress = null
                isPublishingFeedPost = false
                activeFeedPublishKey = null
            }
        }
    }

    private fun assignFeedRawPickedDraft(draft: MediaFilterDraft?) {
        feedRawPickedDraft = draft
        persistMediaDraft(KEY_FEED_RAW_MEDIA_URI, KEY_FEED_RAW_MEDIA_IS_VIDEO, draft)
    }

    private fun assignFeedSelectedMedia(draft: MediaFilterDraft?) {
        feedSelectedMedia = draft
        persistMediaDraft(KEY_FEED_SELECTED_MEDIA_URI, KEY_FEED_SELECTED_MEDIA_IS_VIDEO, draft)
    }

    private fun assignFeedSelectedMediaType(type: String?) {
        feedSelectedMediaType = type
        savedStateHandle[KEY_FEED_SELECTED_MEDIA_TYPE] = type
    }

    private fun assignFeedCachedMediaFilePath(path: String?) {
        feedCachedMediaFilePath = path
        savedStateHandle[KEY_FEED_CACHED_MEDIA_PATH] = path
    }

    private fun setFeedIsPreExported(preExported: Boolean) {
        feedIsMediaPreExported = preExported
        savedStateHandle[KEY_FEED_IS_PRE_EXPORTED] = preExported
    }

    private fun assignFeedSelectedFilter(preset: SoulLinkFilterPreset) {
        feedSelectedFilter = preset
        savedStateHandle[KEY_FEED_FILTER_ID] = preset.id
    }

    private fun setFeedMusicTrackId(trackId: String?) {
        feedSelectedMusicTrackId = trackId
        savedStateHandle[KEY_FEED_MUSIC_TRACK_ID] = trackId
    }

    private fun setFeedVideoMetadata(
        sizeBytes: Long,
        durationMs: Long,
        width: Int,
        height: Int,
    ) {
        feedCachedVideoSizeBytes = sizeBytes
        feedCachedVideoDurationMs = durationMs
        feedCachedVideoWidth = width
        feedCachedVideoHeight = height
        savedStateHandle[KEY_FEED_VIDEO_SIZE_BYTES] = sizeBytes
        savedStateHandle[KEY_FEED_VIDEO_DURATION_MS] = durationMs
        savedStateHandle[KEY_FEED_VIDEO_WIDTH] = width
        savedStateHandle[KEY_FEED_VIDEO_HEIGHT] = height
    }

    private fun persistMediaDraft(
        uriKey: String,
        isVideoKey: String,
        draft: MediaFilterDraft?,
    ) {
        if (draft == null) {
            savedStateHandle[uriKey] = null
            savedStateHandle[isVideoKey] = null
        } else {
            savedStateHandle[uriKey] = draft.uri.toString()
            savedStateHandle[isVideoKey] = draft.isVideo
        }
    }

    private fun restoreMediaDraft(
        uriKey: String,
        isVideoKey: String,
    ): MediaFilterDraft? {
        val uriStr = savedStateHandle.get<String>(uriKey)?.takeIf { it.isNotBlank() } ?: return null
        val isVideo = savedStateHandle.get<Boolean>(isVideoKey) ?: false
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        return if (isVideo) MediaFilterDraft.Video(uri) else MediaFilterDraft.Photo(uri)
    }

    fun updateFeedScroll(index: Int, offset: Int) {
        feedScrollIndex = index
        feedScrollOffset = offset
    }

    fun updatePickerScroll(index: Int, offset: Int) {
        pickerScrollIndex = index
        pickerScrollOffset = offset
    }

    fun updateCoupleScroll(index: Int, offset: Int) {
        coupleScrollIndex = index
        coupleScrollOffset = offset
    }

    fun updateFriendsScroll(index: Int, offset: Int) {
        friendsScrollIndex = index
        friendsScrollOffset = offset
    }

    fun updateProfileScroll(offset: Int) {
        profileScrollOffset = offset
    }

    fun conversationKey(target: ActiveConversationTarget?): String = when (target) {
        is ActiveConversationTarget.Direct -> "direct:${target.partner.userId}"
        is ActiveConversationTarget.Group -> "group:${target.group.id}"
        null -> ""
    }

    fun getChatDraft(convKey: String): String {
        if (convKey.isBlank()) return ""
        return chatDraftBundle.getString(convKey).orEmpty()
    }

    fun setChatDraft(convKey: String, draft: String) {
        if (convKey.isBlank()) return
        if (draft.isEmpty()) {
            chatDraftBundle.remove(convKey)
        } else {
            // Giới hạn tối đa 16 bản nháp trong Bundle để kích thước SavedStateHandle luôn rất nhỏ
            if (!chatDraftBundle.containsKey(convKey) && chatDraftBundle.keySet().size >= 16) {
                chatDraftBundle.keySet().firstOrNull()?.let { chatDraftBundle.remove(it) }
            }
            chatDraftBundle.putString(convKey, draft)
        }
        savedStateHandle[KEY_CHAT_DRAFTS_BUNDLE] = Bundle(chatDraftBundle)
    }

    fun getChatScroll(convKey: String): Pair<Int, Int> {
        if (convKey.isBlank()) return 0 to 0
        val packed = chatScrollBundle.getIntArray(convKey) ?: return 0 to 0
        return if (packed.size >= 2) packed[0] to packed[1] else 0 to 0
    }

    fun setChatScroll(convKey: String, index: Int, offset: Int) {
        if (convKey.isBlank()) return
        if (!chatScrollBundle.containsKey(convKey) && chatScrollBundle.keySet().size >= 16) {
            chatScrollBundle.keySet().firstOrNull()?.let { chatScrollBundle.remove(it) }
        }
        chatScrollBundle.putIntArray(convKey, intArrayOf(index, offset))
        savedStateHandle[KEY_CHAT_SCROLL_BUNDLE] = Bundle(chatScrollBundle)
    }

    fun resetOnLogout() {
        cachedPinSecurityState = null
        updateActiveConversation(null)
        updateActiveCommunityGroup(null)
        updateShowAlbumOverlay(false)
        updateShowProfileSettings(false)
        updateShowStoryArchive(false)
        updateShowSavedAndLiked(false)
        updateShowCoupleSubScreen(false)
        coupleSubScreenOriginTab = null
        updateShowMessageArchive(false)
        updateShowMessagesScreen(false)
        updateShowFriendsScreen(false)
        updateShowMusicScreen(false)
        pendingScrollToMessageId = null
        selectTab(0, recordHistory = false)
        feedDraftContent = ""
        savedStateHandle[KEY_FEED_DRAFT] = ""
        clearFeedMediaDraft(deleteCachedTempFile = true)
        clearFeedImages()
        feedDraftPostKind = "post"
        updateFeedDraftVisibility("public")
        updateFeedShowStoryCreator(false)
        updateFeedShowInAppCamera(false)
        feedPublishStatusMessage = null
        feedScrollIndex = 0
        feedScrollOffset = 0
        pickerScrollIndex = 0
        pickerScrollOffset = 0
        coupleScrollIndex = 0
        coupleScrollOffset = 0
        friendsScrollIndex = 0
        friendsScrollOffset = 0
        profileScrollOffset = 0
        chatDraftBundle.clear()
        savedStateHandle[KEY_CHAT_DRAFTS_BUNDLE] = Bundle()
        chatScrollBundle.clear()
        savedStateHandle[KEY_CHAT_SCROLL_BUNDLE] = Bundle()
        profile = emptyUserProfileSnapshot()
        coupleState = CoupleDashboardUiState()
        albumMemories = persistentListOf()
        myLocationState = MyLocationUiModel()
        homeLocationCoords = null
        homeLocationAreaLabel = null
        homeFeedMode = HomeFeedMode.RECOMMENDED
        replyingTo = null
        feedPosts = persistentListOf()
        clipPosts = persistentListOf()
        hasMoreFeedPosts = true
        isLoadingMoreFeed = false
        feedLoadMoreError = null
        isLoadingClips = false
        hasLoadedClipsOnce = false
        savedPosts = persistentListOf()
        likedPosts = persistentListOf()
        storyBuckets = persistentListOf()
        archivedStories = persistentListOf()
        notifications = persistentListOf()
        unreadNotificationsCount = 0
        systemNotifications = persistentListOf()
        unreadSystemNotificationsCount = 0
        activeInAppBanner = null
        activeLiveRooms = persistentListOf()
        activeLiveRoom = null
        liveChatMessages = persistentListOf()
        liveHeartBurstCount = 0
        friendsMoods = persistentListOf()
        unreadMessagesCount = 0
        MediaDownloadManager.clearOnLogout()
        homeReselectTrigger = 0
        videoReselectTrigger = 0
        lastVideoReselectAtMs = 0L
        archivedConversations = persistentListOf()
        directMessagesByPeer = emptyMap()
        groupMessagesById = emptyMap()
        _directMessagesFlow.value = emptyMap()
        _groupMessagesFlow.value = emptyMap()
        chatGroups = persistentListOf()
        cachedFriends = persistentListOf()
        friendsAreaList = persistentListOf()
        incomingFriendRequests = persistentListOf()
        marketItems = persistentListOf()
        myMarketItems = persistentListOf()
        selectedMarketItem = null
        proSellerStatus = null
        pendingOpenCccdVerification = false
        hasLoadedFeedOnce = false
        hasLoadedSavedAndLikedOnce = false
        hasLoadedArchiveOnce = false
        hasLoadedDashboardOnce = false
        hasLoadedFriendsOnce = false
        _feedState.value = FeedStateRecord(
            feedPosts = emptyList(),
            bookmarkedPosts = emptyList(),
            likedPosts = emptyList(),
        )
        _pendingCelebration.value = null
        _diagnosticErrors.value = emptyMap()
        _chatThreads.value = emptyMap()
        _typingByConversation.value = emptyMap()
        _conversationMeta.value = emptyMap()
        _messageReactions.value = emptyMap()
        typingTimeoutJobs.values.forEach { it.cancel() }
        typingTimeoutJobs.clear()
        _wsState.value = WsConnectionState.Disconnected(endpoint = "/api/v1/ws/chat", reason = "Đã đăng xuất")
        feedDiagnosticError = null
        savedAndLikedDiagnosticError = null
        chatDiagnosticError = null
        archiveDiagnosticError = null
        coupleDiagnosticError = null
        friendsDiagnosticError = null
        notificationsDiagnosticError = null
        profileDiagnosticError = null
        networkError = null
    }

    override fun onCleared() {
        super.onCleared()
        coreEventListenerId?.let { id ->
            runCatching { engine.unregisterEventListener(id) }
            coreEventListenerId = null
        }
        // Không ngắt WebSocket tại đây vì SoulLinkSyncService dùng chung SoulLinkEngine
        // để tiếp tục nhận tin nhắn/thông báo khi người dùng vuốt thoát Activity.
    }

    private fun writeGroupToHandle(prefix: String, g: GroupSummaryUiModel) {
        savedStateHandle["${prefix}id"] = g.id
        savedStateHandle["${prefix}name"] = g.name
        savedStateHandle["${prefix}desc"] = g.description
        savedStateHandle["${prefix}avatar"] = g.avatarUrl
        savedStateHandle["${prefix}type"] = g.groupType
        savedStateHandle["${prefix}invite"] = g.inviteCode
        savedStateHandle["${prefix}owner"] = g.ownerId
        savedStateHandle["${prefix}members"] = g.membersCount
        savedStateHandle["${prefix}role"] = g.myRole
        savedStateHandle["${prefix}is_member"] = g.isMember
        savedStateHandle["${prefix}created"] = g.createdAt
    }

    private fun readGroupFromHandle(prefix: String): GroupSummaryUiModel? {
        val id = savedStateHandle.get<String>("${prefix}id") ?: return null
        if (id.isBlank()) return null
        return GroupSummaryUiModel(
            id = id,
            name = savedStateHandle.get<String>("${prefix}name").orEmpty(),
            description = savedStateHandle.get<String>("${prefix}desc").orEmpty(),
            avatarUrl = savedStateHandle.get<String>("${prefix}avatar"),
            groupType = savedStateHandle.get<String>("${prefix}type") ?: "CHAT",
            inviteCode = savedStateHandle.get<String>("${prefix}invite").orEmpty(),
            ownerId = savedStateHandle.get<String>("${prefix}owner").orEmpty(),
            membersCount = savedStateHandle.get<Long>("${prefix}members") ?: 1L,
            myRole = savedStateHandle.get<String>("${prefix}role"),
            isMember = savedStateHandle.get<Boolean>("${prefix}is_member") ?: true,
            createdAt = savedStateHandle.get<String>("${prefix}created").orEmpty(),
        )
    }

    private fun restoreActiveConversation(): ActiveConversationTarget? {
        return when (savedStateHandle.get<String>(KEY_CONV_KIND)) {
            "DIRECT" -> {
                val id = savedStateHandle.get<String>(KEY_CONV_PARTNER_ID) ?: return null
                if (id.isBlank()) return null
                ActiveConversationTarget.Direct(
                    ChatPartnerUiModel(
                        userId = id,
                        username = savedStateHandle.get<String>(KEY_CONV_PARTNER_USERNAME).orEmpty(),
                        displayName = savedStateHandle.get<String>(KEY_CONV_PARTNER_DISPLAY).orEmpty(),
                        avatarUrl = savedStateHandle.get<String>(KEY_CONV_PARTNER_AVATAR),
                        isOnline = savedStateHandle.get<Boolean>(KEY_CONV_PARTNER_ONLINE) ?: false,
                        isVerifiedRealUser = savedStateHandle.get<Boolean>(KEY_CONV_PARTNER_VERIFIED) ?: false,
                        relationType = savedStateHandle.get<String>(KEY_CONV_PARTNER_RELATION) ?: "friend",
                        moodSummary = savedStateHandle.get<String>(KEY_CONV_PARTNER_MOOD).orEmpty(),
                    )
                )
            }
            "GROUP" -> readGroupFromHandle(KEY_CONV_GROUP_PREFIX)?.let { ActiveConversationTarget.Group(it) }
            else -> null
        }
    }

    private fun restoreActiveCommunityGroup(): GroupSummaryUiModel? =
        readGroupFromHandle(KEY_COMM_GROUP_PREFIX)

    private companion object {
        const val KEY_SELECTED_TAB = "nav_selected_tab"
        const val KEY_TAB_BACK_STACK = "nav_tab_back_stack"
        const val KEY_SHOW_ALBUM_OVERLAY = "nav_show_album_overlay"
        const val KEY_SHOW_PROFILE_SETTINGS = "nav_show_profile_settings"
        const val KEY_SHOW_STORY_ARCHIVE = "nav_show_story_archive"
        const val KEY_SHOW_SAVED_AND_LIKED = "nav_show_saved_and_liked"
        const val KEY_SHOW_COUPLE_SUB_SCREEN = "nav_show_couple_sub_screen"
        const val KEY_SHOW_MESSAGE_ARCHIVE = "nav_show_message_archive"
        const val KEY_SHOW_MESSAGES_SCREEN = "nav_show_messages_screen"
        const val KEY_SHOW_FRIENDS_SCREEN = "nav_show_friends_screen"
        const val KEY_SHOW_MUSIC_SCREEN = "nav_show_music_screen"

        const val KEY_CONV_KIND = "conv_kind"
        const val KEY_CONV_PARTNER_ID = "conv_partner_id"
        const val KEY_CONV_PARTNER_USERNAME = "conv_partner_username"
        const val KEY_CONV_PARTNER_DISPLAY = "conv_partner_display"
        const val KEY_CONV_PARTNER_AVATAR = "conv_partner_avatar"
        const val KEY_CONV_PARTNER_ONLINE = "conv_partner_online"
        const val KEY_CONV_PARTNER_VERIFIED = "conv_partner_verified"
        const val KEY_CONV_PARTNER_RELATION = "conv_partner_relation"
        const val KEY_CONV_PARTNER_MOOD = "conv_partner_mood"
        const val KEY_CONV_GROUP_PREFIX = "conv_grp_"
        const val KEY_COMM_GROUP_PREFIX = "comm_grp_"

        const val KEY_FEED_DRAFT = "draft_feed_content"
        const val KEY_FEED_RAW_MEDIA_URI = "feed_raw_media_uri"
        const val KEY_FEED_RAW_MEDIA_IS_VIDEO = "feed_raw_media_is_video"
        const val KEY_FEED_SELECTED_MEDIA_URI = "feed_selected_media_uri"
        const val KEY_FEED_SELECTED_MEDIA_IS_VIDEO = "feed_selected_media_is_video"
        const val KEY_FEED_EDITING_MEDIA_URI = "feed_editing_media_uri"
        const val KEY_FEED_EDITING_MEDIA_IS_VIDEO = "feed_editing_media_is_video"
        const val KEY_FEED_SELECTED_MEDIA_TYPE = "feed_selected_media_type"
        const val KEY_FEED_CACHED_MEDIA_PATH = "feed_cached_media_path"
        const val KEY_FEED_IS_PRE_EXPORTED = "feed_is_pre_exported"
        const val KEY_FEED_FILTER_ID = "feed_filter_id"
        const val KEY_FEED_MUSIC_TRACK_ID = "feed_music_track_id"
        const val KEY_FEED_DRAFT_VISIBILITY = "feed_draft_visibility"
        const val KEY_FEED_VIDEO_SIZE_BYTES = "feed_video_size_bytes"
        const val KEY_FEED_VIDEO_DURATION_MS = "feed_video_duration_ms"
        const val KEY_FEED_VIDEO_WIDTH = "feed_video_width"
        const val KEY_FEED_VIDEO_HEIGHT = "feed_video_height"
        const val KEY_FEED_VIDEO_EXPORT_QUALITY = "feed_video_export_quality"
        const val KEY_FEED_VIDEO_QUALITY_MANUAL = "feed_video_quality_manual"
        const val KEY_FEED_SHOW_STORY_CREATOR = "feed_show_story_creator"
        const val KEY_FEED_SHOW_IN_APP_CAMERA = "feed_show_in_app_camera"
        const val KEY_FEED_SCROLL_INDEX = "scroll_feed_index"
        const val KEY_FEED_SCROLL_OFFSET = "scroll_feed_offset"
        const val KEY_PICKER_SCROLL_INDEX = "scroll_picker_index"
        const val KEY_PICKER_SCROLL_OFFSET = "scroll_picker_offset"
        const val KEY_COUPLE_SCROLL_INDEX = "scroll_couple_index"
        const val KEY_COUPLE_SCROLL_OFFSET = "scroll_couple_offset"
        const val KEY_FRIENDS_SCROLL_INDEX = "scroll_friends_index"
        const val KEY_FRIENDS_SCROLL_OFFSET = "scroll_friends_offset"
        const val KEY_PROFILE_SCROLL_OFFSET = "scroll_profile_offset"
        const val KEY_CHAT_DRAFTS_BUNDLE = "draft_chat_bundle"
        const val KEY_CHAT_SCROLL_BUNDLE = "scroll_chat_bundle"
        const val SETTING_KEY_MSG_REACTIONS = "chat_msg_reactions_v1"
    }
}
