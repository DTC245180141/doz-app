package com.soullink.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.service.SoulLinkRealtimeHub
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.media.rememberSizedImageRequest
import com.soullink.android.ui.model.ChatPartnerUiModel
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.PublicUserProfileUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

internal enum class ProfileFriendActionState {
    SELF,
    PARTNER,
    FRIEND,
    PENDING_RECEIVED,
    PENDING_SENT,
    NONE,
    ;

    companion object {
        fun resolve(relationStatus: String?, pendingDirection: String?): ProfileFriendActionState {
            return when (relationStatus?.trim()?.uppercase()) {
                "SELF" -> SELF
                "PARTNER" -> PARTNER
                "FRIEND", "ACCEPTED" -> FRIEND
                "PENDING" -> if (pendingDirection?.trim()?.uppercase() == "PENDING_RECEIVED") {
                    PENDING_RECEIVED
                } else {
                    PENDING_SENT
                }
                else -> NONE
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(
    userId: String,
    currentUserId: String,
    currentUserUsername: String,
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    onBack: () -> Unit,
    onOpenDirectChat: (ChatPartnerUiModel) -> Unit,
    onNavigateToUserProfile: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val feedImageLoader = LocalFeedImageLoader.current
    val scope = rememberCoroutineScope()
    val motionState = rememberLiquidGlassMotionState()

    var profile by remember(userId) { mutableStateOf<PublicUserProfileUiModel?>(null) }
    var isLoading by remember(userId) { mutableStateOf(true) }
    var isMutatingRelation by remember(userId) { mutableStateOf(false) }
    var lastMutationClickMs by remember(userId) { mutableLongStateOf(0L) }
    var showCancelFriendConfirm by remember(userId) { mutableStateOf(false) }
    var isDeletingPost by remember(userId) { mutableStateOf(false) }
    var postPendingDelete by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var errorMessage by remember(userId) { mutableStateOf<String?>(null) }
    var statusFeedback by remember(userId) { mutableStateOf<String?>(null) }
    var refreshNonce by remember(userId) { mutableIntStateOf(0) }

    var commentingPostId by remember { mutableStateOf<String?>(null) }
    var sharingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reportingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reportPostSuccessNotice by remember { mutableStateOf<String?>(null) }
    var viewerTarget by remember { mutableStateOf<FeedImageViewerTarget?>(null) }
    var detailPostId by remember { mutableStateOf<String?>(null) }
    var reelsViewerIds by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var showReportUserSheet by remember { mutableStateOf(false) }
    var reportUserSuccessNotice by remember { mutableStateOf<String?>(null) }

    val detailPost = remember(detailPostId, profile) {
        val pid = detailPostId ?: return@remember null
        profile?.posts?.firstOrNull { it.id == pid }
    }
    val commentingPost = remember(commentingPostId, profile, stateViewModel.feedPosts, stateViewModel.clipPosts) {
        val pid = commentingPostId ?: return@remember null
        profile?.posts?.firstOrNull { it.id == pid }
            ?: stateViewModel.clipPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.feedPosts.firstOrNull { it.id == pid }
    }

    val reducedMotion = LocalMeyinReducedMotion.current
    LaunchedEffect(userId, refreshNonce) {
        if (profile == null) {
            isLoading = true
            MeyinMotion.awaitTransition(reducedMotion)
        }
        errorMessage = null
        val res = withContext(Dispatchers.IO) {
            runCatching { engine.getPublicUserProfile(userId).toUiModel() }
        }
        res.onSuccess { loaded ->
            profile = loaded
            stateViewModel.syncPostsSnapshot(loaded.posts)
            isLoading = false
        }.onFailure { err ->
            isLoading = false
            errorMessage = err.message?.takeIf { it.isNotBlank() }
                ?: "Không thể tải trang cá nhân lúc này"
        }
    }

    fun updateProfilePost(postId: String, transform: (FeedPostUiModel) -> FeedPostUiModel) {
        val current = profile ?: return
        profile = current.copy(
            posts = current.posts.map { item ->
                if (item.id == postId) transform(item) else item
            }.toImmutableList(),
        )
    }

    fun applyOptimisticPostReaction(
        post: FeedPostUiModel,
        nextLiked: Boolean,
        nextLikesCount: Long,
        nextUserReaction: String?,
        nextReactionsCount: Map<String, Long>,
    ) {
        updateProfilePost(post.id) {
            it.copy(
                isLiked = nextLiked,
                likesCount = nextLikesCount,
                userReaction = nextUserReaction,
                reactionsCount = nextReactionsCount,
            )
        }
        stateViewModel.applyPostLikeState(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextLikesCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = nextReactionsCount,
        )
    }

    fun selectPostReaction(post: FeedPostUiModel, reaction: FeedReaction) {
        val prevLiked = post.isLiked
        val prevLikesCount = post.likesCount
        val prevUserReaction = post.userReaction
        val prevReactionsCount = post.reactionsCount

        val isSameReaction = prevLiked && (FeedReaction.fromKey(prevUserReaction) == reaction)
        val nextLiked = !isSameReaction
        val nextCount = when {
            isSameReaction -> (prevLikesCount - 1).coerceAtLeast(0L)
            prevLiked -> prevLikesCount
            else -> prevLikesCount + 1
        }
        val nextUserReaction = if (isSameReaction) null else reaction.key
        val prevKey = if (prevLiked) (prevUserReaction ?: "heart") else null
        val nextMap = prevReactionsCount.toMutableMap()
        if (!prevKey.isNullOrBlank()) {
            val c = (nextMap[prevKey] ?: 0L) - 1L
            if (c <= 0L) nextMap.remove(prevKey) else nextMap[prevKey] = c
        }
        if (!nextUserReaction.isNullOrBlank()) {
            nextMap[nextUserReaction] = (nextMap[nextUserReaction] ?: 0L) + 1L
        }

        haptics.onHeartReaction(nextLiked)
        applyOptimisticPostReaction(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = nextMap,
        )
        scope.launch {
            stateViewModel.reactToPost(post, nextUserReaction).onSuccess { authoritative ->
                applyOptimisticPostReaction(
                    post = post,
                    nextLiked = authoritative.isLiked,
                    nextLikesCount = authoritative.likesCount,
                    nextUserReaction = authoritative.userReaction,
                    nextReactionsCount = authoritative.reactionsCount,
                )
            }.onFailure {
                applyOptimisticPostReaction(
                    post = post,
                    nextLiked = prevLiked,
                    nextLikesCount = prevLikesCount,
                    nextUserReaction = prevUserReaction,
                    nextReactionsCount = prevReactionsCount,
                )
            }
        }
    }

    fun togglePostLike(post: FeedPostUiModel) {
        val prevLiked = post.isLiked
        val prevLikesCount = post.likesCount
        val prevUserReaction = post.userReaction
        val prevReactionsCount = post.reactionsCount

        val nextLiked = !prevLiked
        val nextCount = if (prevLiked) (prevLikesCount - 1).coerceAtLeast(0L) else prevLikesCount + 1
        val nextUserReaction = if (nextLiked) "heart" else null
        val prevKey = if (prevLiked) (prevUserReaction ?: "heart") else null
        val nextMap = prevReactionsCount.toMutableMap()
        if (!prevKey.isNullOrBlank()) {
            val c = (nextMap[prevKey] ?: 0L) - 1L
            if (c <= 0L) nextMap.remove(prevKey) else nextMap[prevKey] = c
        }
        if (!nextUserReaction.isNullOrBlank()) {
            nextMap[nextUserReaction] = (nextMap[nextUserReaction] ?: 0L) + 1L
        }

        haptics.onHeartReaction(nextLiked)
        applyOptimisticPostReaction(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = nextMap,
        )
        scope.launch {
            stateViewModel.reactToPost(post, nextUserReaction).onSuccess { authoritative ->
                applyOptimisticPostReaction(
                    post = post,
                    nextLiked = authoritative.isLiked,
                    nextLikesCount = authoritative.likesCount,
                    nextUserReaction = authoritative.userReaction,
                    nextReactionsCount = authoritative.reactionsCount,
                )
            }.onFailure {
                applyOptimisticPostReaction(
                    post = post,
                    nextLiked = prevLiked,
                    nextLikesCount = prevLikesCount,
                    nextUserReaction = prevUserReaction,
                    nextReactionsCount = prevReactionsCount,
                )
            }
        }
    }

    fun togglePostBookmark(post: FeedPostUiModel) {
        val prevBookmarked = post.isBookmarked
        val nextBookmarked = !prevBookmarked
        haptics.onSegmentTick()
        updateProfilePost(post.id) { it.copy(isBookmarked = nextBookmarked) }
        stateViewModel.applyPostBookmarkState(post, nextBookmarked)
        scope.launch(Dispatchers.IO) {
            val res = runCatching { engine.togglePostBookmark(post.id) }
            res.onSuccess { saved ->
                withContext(Dispatchers.Main) {
                    updateProfilePost(post.id) { it.copy(isBookmarked = saved) }
                    stateViewModel.applyPostBookmarkState(post, saved)
                }
            }.onFailure {
                withContext(Dispatchers.Main) {
                    updateProfilePost(post.id) { it.copy(isBookmarked = prevBookmarked) }
                    stateViewModel.applyPostBookmarkState(post, prevBookmarked)
                }
            }
        }
    }

    suspend fun deleteProfilePost(targetPost: FeedPostUiModel): Result<Unit> {
        if (isDeletingPost) return Result.failure(IllegalStateException("Đang xóa bài viết"))
        isDeletingPost = true
        val res = withContext(Dispatchers.IO) {
            runCatching { engine.deleteFeedPost(targetPost.id) }
        }
        isDeletingPost = false
        res.onSuccess {
            haptics.onPinUnlockSuccess()
            val current = profile
            if (current != null) {
                profile = current.copy(
                    posts = current.posts.filterNot { it.id == targetPost.id }.toImmutableList(),
                )
            }
            stateViewModel.removePostFromAllLists(targetPost.id)
            postPendingDelete = null
            statusFeedback = "Đã xóa bài viết"
        }.onFailure { err ->
            haptics.onPinUnlockError()
            statusFeedback = err.message ?: "Không thể xóa bài viết"
        }
        return res
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            onBack()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = profile?.displayName?.ifBlank { profile?.username.orEmpty() }
                                ?: "Trang cá nhân",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        profile?.username?.takeIf { it.isNotBlank() }?.let { uname ->
                            Text(
                                text = "@$uname",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    val currentLoaded = profile
                    if (currentLoaded != null && currentLoaded.id != currentUserId) {
                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                showReportUserSheet = true
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Flag,
                                contentDescription = "Báo cáo người dùng",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            refreshNonce += 1
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Tải lại trang cá nhân",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { scaffoldPadding ->
        val loadedProfile = profile
        when {
            isLoading && loadedProfile == null -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(scaffoldPadding),
                ) {
                    MeyinLoadingIndicator()
                }
            }

            loadedProfile == null -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(scaffoldPadding)
                        .padding(24.dp),
                ) {
                    LiquidGlassCard(motionState = motionState) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(20.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(34.dp),
                            )
                            Text(
                                text = errorMessage ?: "Không thể hiển thị trang cá nhân này",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = onBack) {
                                    Text("Quay lại")
                                }
                                Button(onClick = { refreshNonce += 1 }) {
                                    Text("Thử lại")
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                val actionState = ProfileFriendActionState.resolve(
                    relationStatus = loadedProfile.relationStatus,
                    pendingDirection = loadedProfile.pendingDirection,
                )
                val canViewPrivateContent = !loadedProfile.isPrivate ||
                    actionState == ProfileFriendActionState.SELF ||
                    actionState == ProfileFriendActionState.FRIEND ||
                    actionState == ProfileFriendActionState.PARTNER

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(scaffoldPadding),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "user_profile_header") {
                        UserProfileHeaderCard(
                            profile = loadedProfile,
                            stateViewModel = stateViewModel,
                            actionState = actionState,
                            canViewPrivateContent = canViewPrivateContent,
                            isMutatingRelation = isMutatingRelation,
                            statusFeedback = statusFeedback,
                            imageLoader = imageLoader,
                            onlineColor = palette.onlineBadgeColor,
                            heartColor = palette.heartColor,
                            onSendFriendRequest = {
                                val now = System.currentTimeMillis()
                                if (!isMutatingRelation && now - lastMutationClickMs >= 600L) {
                                    lastMutationClickMs = now
                                    haptics.onSegmentTick()
                                    scope.launch {
                                        isMutatingRelation = true
                                        statusFeedback = null
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching { engine.sendFriendRequest(loadedProfile.id, "friend") }
                                        }
                                        isMutatingRelation = false
                                        res.onSuccess { req ->
                                            haptics.onPinUnlockSuccess()
                                            profile = loadedProfile.copy(
                                                relationStatus = "PENDING",
                                                pendingDirection = "PENDING_SENT",
                                                friendshipId = req.id,
                                            )
                                            statusFeedback = "Đã gửi lời mời kết bạn"
                                        }.onFailure { err ->
                                            haptics.onPinUnlockError()
                                            statusFeedback = err.message ?: "Không thể gửi lời mời kết bạn"
                                        }
                                    }
                                }
                            },
                            onAcceptFriendRequest = {
                                val targetReq = loadedProfile.friendshipId ?: loadedProfile.id
                                val now = System.currentTimeMillis()
                                if (!isMutatingRelation && now - lastMutationClickMs >= 600L) {
                                    lastMutationClickMs = now
                                    haptics.onSegmentTick()
                                    scope.launch {
                                        isMutatingRelation = true
                                        statusFeedback = null
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching { engine.acceptFriendRequest(targetReq) }
                                        }
                                        isMutatingRelation = false
                                        res.onSuccess {
                                            haptics.onPinUnlockSuccess()
                                            statusFeedback = "Đã trở thành bạn bè"
                                            refreshNonce += 1
                                        }.onFailure { err ->
                                            haptics.onPinUnlockError()
                                            statusFeedback = err.message ?: "Không thể chấp nhận lời mời"
                                        }
                                    }
                                }
                            },
                            onCancelFriendRequest = {
                                val now = System.currentTimeMillis()
                                if (!isMutatingRelation && now - lastMutationClickMs >= 600L) {
                                    lastMutationClickMs = now
                                    haptics.onSegmentTick()
                                    showCancelFriendConfirm = true
                                }
                            },
                            onOpenDirectChat = {
                                haptics.onSegmentTick()
                                onOpenDirectChat(
                                    ChatPartnerUiModel(
                                        userId = loadedProfile.id,
                                        username = loadedProfile.username,
                                        displayName = loadedProfile.displayName.ifBlank { loadedProfile.username },
                                        avatarUrl = loadedProfile.avatarUrl,
                                        isOnline = loadedProfile.isOnline,
                                        isVerifiedRealUser = loadedProfile.isVerified,
                                        relationType = if (actionState == ProfileFriendActionState.PARTNER) {
                                            "couple"
                                        } else {
                                            "friend"
                                        },
                                    )
                                )
                            },
                        )
                    }

                    if (!canViewPrivateContent) {
                        item(key = "private_profile_notice") {
                            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                                LiquidGlassCard(motionState = motionState) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Column {
                                            Text(
                                                text = "Tài khoản ở chế độ riêng tư",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = "Kết bạn để xem bài viết và thông tin chi tiết của người này.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "posts_and_videos_carousels") {
                            ProfilePostsAndVideosCarousels(
                                posts = loadedProfile.posts,
                                isLoading = false,
                                emptyText = "Người dùng này chưa có bài viết công khai nào.",
                                feedImageLoader = feedImageLoader,
                                onOpenPostDetail = { detailPostId = it.id },
                                onOpenVideoReels = { video, allVideos ->
                                    reelsViewerIds = video.id to allVideos.map { it.id }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    viewerTarget?.let { target ->
        FullScreenImageViewerDialog(
            post = target.post,
            initialIndex = target.initialIndex,
            engine = engine,
            imageLoader = feedImageLoader,
            isOwnPost = isOwnFeedPost(target.post, currentUserId, currentUserUsername),
            isDeletingPost = isDeletingPost,
            onDeletePost = {
                val res = deleteProfilePost(target.post)
                if (res.isSuccess) viewerTarget = null
                res
            },
            onDismiss = { viewerTarget = null },
        )
    }

    detailPost?.let { selectedPost ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { detailPostId = null },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            BackHandler { detailPostId = null }
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { detailPostId = null }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Đóng chi tiết bài viết",
                            )
                        }
                        Text(
                            text = "Chi tiết bài đăng",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        FeedPostCard(
                            post = selectedPost,
                            isOwnPost = isOwnFeedPost(selectedPost, currentUserId, currentUserUsername),
                            engine = engine,
                            imageLoader = imageLoader,
                            feedImageLoader = feedImageLoader,
                            heartColor = palette.heartColor,
                            motionState = motionState,
                            sharedPlayer = null,
                            isActiveVideo = false,
                            isVideoMuted = true,
                            isVideoBuffering = false,
                            isVideoFirstFrameRendered = false,
                            isVideoManuallyPaused = false,
                            videoErrorMessage = null,
                            onToggleVideoMute = {},
                            onOpenVideoFullScreen = { _ ->
                                val allVideos = (profile?.posts ?: emptyList())
                                    .filter { !resolvePostVideoPath(it).isNullOrBlank() }
                                    .ifEmpty { listOf(selectedPost) }
                                detailPostId = null
                                reelsViewerIds = selectedPost.id to allVideos.map { it.id }
                            },
                            onRetryVideo = {},
                            onToggleLike = { togglePostLike(selectedPost) },
                            onSelectReaction = { rx -> selectPostReaction(selectedPost, rx) },
                            onToggleBookmark = { togglePostBookmark(selectedPost) },
                            onImageClick = { index ->
                                haptics.onSegmentTick()
                                viewerTarget = FeedImageViewerTarget(post = selectedPost, initialIndex = index)
                            },
                            onOpenComments = { commentingPostId = selectedPost.id },
                            onRequestDeletePost = {
                                haptics.onSegmentTick()
                                postPendingDelete = selectedPost
                            },
                            onAuthorClick = { authorId ->
                                if (!authorId.equals(userId, ignoreCase = true)) {
                                    detailPostId = null
                                    onNavigateToUserProfile(authorId)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    reelsViewerIds?.let { (startVideoId, videoIds) ->
        val liveVideos = remember(videoIds, profile) {
            val byId = (profile?.posts ?: emptyList()).associateBy { it.id }
            videoIds.mapNotNull { byId[it] }
        }
        if (liveVideos.isEmpty()) {
            reelsViewerIds = null
        } else {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { reelsViewerIds = null },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            BackHandler { reelsViewerIds = null }
            VerticalVideoFeedScreen(
                videoPosts = liveVideos.toImmutableList(),
                initialPostId = startVideoId,
                initialPositionMs = 0L,
                currentUserId = currentUserId,
                currentUserUsername = currentUserUsername,
                isDeletingPost = isDeletingPost,
                engine = engine,
                imageLoader = imageLoader,
                onToggleLike = { togglePostLike(it) },
                onSelectReaction = { postItem, rx -> selectPostReaction(postItem, rx) },
                onToggleBookmark = { togglePostBookmark(it) },
                onOpenComments = { commentingPostId = it.id },
                onSharePost = { sharingPost = it },
                onAuthorClick = { authorId ->
                    if (!authorId.equals(userId, ignoreCase = true)) {
                        reelsViewerIds = null
                        onNavigateToUserProfile(authorId)
                    }
                },
                onDeletePost = { postItem -> deleteProfilePost(postItem) },
                onDismiss = { _, _ -> reelsViewerIds = null },
            )
        }
        }
    }

    val cancellingTarget = profile
    if (showCancelFriendConfirm && cancellingTarget != null) {
        val handleLabel = cancellingTarget.username.ifBlank { cancellingTarget.displayName }
        AlertDialog(
            onDismissRequest = {
                if (!isMutatingRelation) showCancelFriendConfirm = false
            },
            title = { Text("Hủy lời mời kết bạn") },
            text = {
                Text("Hủy lời mời kết bạn với @$handleLabel?")
            },
            confirmButton = {
                Button(
                    enabled = !isMutatingRelation,
                    onClick = {
                        val now = System.currentTimeMillis()
                        if (!isMutatingRelation && now - lastMutationClickMs >= 600L) {
                            lastMutationClickMs = now
                            showCancelFriendConfirm = false
                            haptics.onSegmentTick()
                            scope.launch {
                                isMutatingRelation = true
                                statusFeedback = null
                                val res = withContext(Dispatchers.IO) {
                                    runCatching { engine.cancelFriendRequest(cancellingTarget.id) }
                                }
                                isMutatingRelation = false
                                res.onSuccess {
                                    haptics.onPinUnlockSuccess()
                                    profile = cancellingTarget.copy(
                                        relationStatus = "NONE",
                                        pendingDirection = null,
                                        friendshipId = null,
                                    )
                                    statusFeedback = null
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    statusFeedback = err.message ?: "Không thể hủy lời mời kết bạn"
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Hủy lời mời")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isMutatingRelation,
                    onClick = { showCancelFriendConfirm = false },
                ) {
                    Text("Đóng")
                }
            },
        )
    }

    postPendingDelete?.let { targetPost ->
        AlertDialog(
            onDismissRequest = { if (!isDeletingPost) postPendingDelete = null },
            title = { Text("Xóa bài viết") },
            text = {
                Text("Bạn có chắc muốn xóa bài viết này không? Hành động này không thể hoàn tác.")
            },
            confirmButton = {
                TextButton(
                    enabled = !isDeletingPost,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    onClick = {
                        scope.launch { deleteProfilePost(targetPost) }
                    },
                ) {
                    Text(if (isDeletingPost) "Đang xóa..." else "Xóa")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeletingPost,
                    onClick = { postPendingDelete = null },
                ) {
                    Text("Hủy")
                }
            },
        )
    }

    commentingPost?.let { activePost ->
        CommentsBottomSheet(
            post = activePost,
            engine = engine,
            imageLoader = imageLoader,
            friends = stateViewModel.cachedFriends,
            onDismiss = { commentingPostId = null },
            onCommentAdded = {
                updateProfilePost(activePost.id) { it.copy(commentsCount = it.commentsCount + 1) }
                stateViewModel.incrementPostCommentCount(activePost.id)
            },
            onCommentsCountSynced = { syncedCount ->
                updateProfilePost(activePost.id) { it.copy(commentsCount = syncedCount) }
                stateViewModel.setPostCommentCount(activePost.id, syncedCount)
            },
            onFetchComments = {
                stateViewModel.fetchCommentsDetailed(activePost.id)
                    .getOrNull()?.toImmutableList()
                    ?: engine.fetchPostComments(activePost.id).map { it.toUiModel() }.toImmutableList()
            },
            onCreateCommentWithParent = { content, parentId ->
                stateViewModel.createCommentDetailed(activePost.id, content, parentId)
                    .getOrNull()
                    ?: engine.createPostComment(activePost.id, content).toUiModel()
            },
            onReactComment = { comment, rxKey ->
                stateViewModel.reactToComment(comment, rxKey).getOrNull() ?: comment
            },
            onAuthorClick = { authorId ->
                commentingPostId = null
                if (!authorId.equals(userId, ignoreCase = true)) {
                    onNavigateToUserProfile(authorId)
                }
            },
        )
    }

    sharingPost?.let { targetPost ->
        val shareActionItems = rememberPostShareActionItems(
            post = targetPost,
            engine = engine,
            onDismiss = { sharingPost = null },
            onReportClick = { reportingPost = targetPost },
        )
        SharePostToFriendsBottomSheet(
            titleText = "Chia sẻ",
            previewLabel = buildPostShareSummaryLine(targetPost),
            engine = engine,
            imageLoader = imageLoader,
            cachedFriends = stateViewModel.cachedFriends,
            actionItems = shareActionItems,
            onSendToFriend = { friend ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = buildPostShareMessagePayload(targetPost, engine)
                        engine.sendDirectMessage(
                            peerId = friend.userId,
                            messageType = "TEXT",
                            content = payload,
                            imageUrls = emptyList(),
                            videoUrl = null,
                            videoThumbnailMediaId = null,
                            replyToId = null,
                            replyPreview = null,
                        )
                        Unit
                    }
                }
            },
            onDismiss = { sharingPost = null },
        )
    }

    reportingPost?.let { targetPost ->
        ReportBottomSheet(
            engine = engine,
            reportedUserId = targetPost.authorId,
            reportedDisplayName = targetPost.authorDisplayName.ifBlank { targetPost.authorUsername },
            targetType = "public_video",
            onDismiss = { reportingPost = null },
            onSubmitted = { msg ->
                reportingPost = null
                reportPostSuccessNotice = msg
            },
        )
    }

    reportPostSuccessNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { reportPostSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { reportPostSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }

    val targetProfileForReport = profile
    if (showReportUserSheet && targetProfileForReport != null) {
        ReportBottomSheet(
            engine = engine,
            reportedUserId = targetProfileForReport.id,
            reportedDisplayName = targetProfileForReport.displayName.ifBlank { targetProfileForReport.username },
            targetType = "user_profile",
            onDismiss = { showReportUserSheet = false },
            onSubmitted = { msg ->
                showReportUserSheet = false
                reportUserSuccessNotice = msg
            },
        )
    }

    reportUserSuccessNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { reportUserSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { reportUserSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }
}

@Composable
private fun UserProfileHeaderCard(
    profile: PublicUserProfileUiModel,
    stateViewModel: SoulLinkStateViewModel,
    actionState: ProfileFriendActionState,
    canViewPrivateContent: Boolean,
    isMutatingRelation: Boolean,
    statusFeedback: String?,
    imageLoader: ImageLoader,
    onlineColor: Color,
    heartColor: Color,
    onSendFriendRequest: () -> Unit,
    onAcceptFriendRequest: () -> Unit,
    onCancelFriendRequest: () -> Unit,
    onOpenDirectChat: () -> Unit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondaryContainer
    val effectiveName = profile.displayName.ifBlank { profile.username }.ifBlank { "Người dùng Meyin" }
    val cleanCover = profile.coverUrl?.trim()?.takeIf { it.isNotBlank() }
    val cleanAvatar = profile.avatarUrl?.trim()?.takeIf { it.isNotBlank() }

    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(172.dp),
        ) {
            if (cleanCover != null) {
                val coverRequest = rememberFeedCardImageRequest(
                    model = resolveFeedImageModel(cleanCover),
                    heightDp = 172.dp,
                )
                AsyncImage(
                    model = coverRequest,
                    imageLoader = imageLoader,
                    contentDescription = "Ảnh bìa",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = 0.72f),
                                    secondaryColor,
                                ),
                            ),
                        ),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
        ) {
            val showOnlineRing = profile.isOnline &&
                (actionState == ProfileFriendActionState.FRIEND || actionState == ProfileFriendActionState.PARTNER)
            val profileLiveRoom = stateViewModel.findActiveLiveRoomForUser(profile.id)
            val isProfileLive = profileLiveRoom != null
            val profileAvatarRingColor = if (isProfileLive) Color(0xFFFF1744) else onlineColor
            val hasAvatarRing = isProfileLive || showOnlineRing
            Box(
                modifier = Modifier
                    .offset(y = (-42).dp)
                    .size(84.dp)
                    .then(
                        if (profileLiveRoom != null) {
                            Modifier.clickable { stateViewModel.openLiveRoom(profileLiveRoom) }
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (hasAvatarRing) {
                            Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.background)
                                .border(2.5.dp, profileAvatarRingColor, CircleShape)
                                .padding(4.dp)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .then(
                            if (hasAvatarRing) {
                                Modifier
                            } else {
                                Modifier.border(3.dp, MaterialTheme.colorScheme.background, CircleShape)
                            },
                        ),
                ) {
                    Text(
                        text = effectiveName.trim().take(1).uppercase().ifBlank { "?" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (cleanAvatar != null) {
                        val avatarRequest = rememberSizedImageRequest(
                            model = resolveFeedImageModel(cleanAvatar),
                            widthPx = 220,
                            heightPx = 220,
                        )
                        AsyncImage(
                            model = avatarRequest,
                            imageLoader = imageLoader,
                            contentDescription = effectiveName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-28).dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = effectiveName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (profile.isVerified) {
                        VerifiedRealUserBadge(compact = false)
                    }
                }

                val showOnlineStatus = canViewPrivateContent && profile.isOnline
                Text(
                    text = buildString {
                        if (profile.username.isNotBlank()) append("@${profile.username}")
                        if (showOnlineStatus) {
                            if (isNotEmpty()) append(" · ")
                            append("Đang hoạt động")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (showOnlineStatus) onlineColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (profile.bio.isNotBlank()) {
                    Text(
                        text = profile.bio,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (actionState) {
                        ProfileFriendActionState.SELF -> {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = "Trang cá nhân của bạn",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                )
                            }
                        }

                        ProfileFriendActionState.PARTNER -> {
                            Button(
                                onClick = onOpenDirectChat,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Nhắn tin")
                            }
                            Surface(
                                color = heartColor.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Favorite,
                                        contentDescription = null,
                                        tint = heartColor,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Người thương",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = heartColor,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }

                        ProfileFriendActionState.FRIEND -> {
                            Button(
                                onClick = onOpenDirectChat,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Nhắn tin")
                            }
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Bạn bè")
                            }
                        }

                        ProfileFriendActionState.PENDING_RECEIVED -> {
                            Button(
                                onClick = onAcceptFriendRequest,
                                enabled = !isMutatingRelation,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (isMutatingRelation) {
                                    MeyinLoadingIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Chấp nhận")
                                }
                            }
                            OutlinedButton(
                                onClick = onOpenDirectChat,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Nhắn tin")
                            }
                        }

                        ProfileFriendActionState.PENDING_SENT -> {
                            OutlinedButton(
                                onClick = onCancelFriendRequest,
                                enabled = !isMutatingRelation,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (isMutatingRelation) {
                                    MeyinLoadingIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Đã gửi lời mời")
                                }
                            }
                            Button(
                                onClick = onOpenDirectChat,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Nhắn tin")
                            }
                        }

                        ProfileFriendActionState.NONE -> {
                            Button(
                                onClick = onSendFriendRequest,
                                enabled = !isMutatingRelation,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (isMutatingRelation) {
                                    MeyinLoadingIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.PersonAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Kết bạn")
                                }
                            }
                            OutlinedButton(
                                onClick = onOpenDirectChat,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Nhắn tin")
                            }
                        }
                    }
                }

                if (!statusFeedback.isNullOrBlank()) {
                    Text(
                        text = statusFeedback,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
