package com.soullink.android.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.ImageLoader
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.media.FeedTracker
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import androidx.compose.ui.platform.LocalContext
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.ui.media.BackgroundMediaJobKind
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

/**
 * Tab 2 (Video) nhúng trực tiếp trong thanh điều hướng dưới đáy chuẩn TikTok.
 */
@Composable
fun ReelsTabContent(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    currentUserId: String,
    currentUserUsername: String,
    bottomBarClearance: Dp,
    onOpenUserProfile: (String) -> Unit,
    onInquireAttachedProduct: (FeedPostUiModel) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalSoulLinkHaptics.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val feedImageLoader = LocalFeedImageLoader.current
    val globalUploadState by stateViewModel.globalUploadState.collectAsState()

    var pendingScrollToClipId by remember { mutableStateOf<String?>(null) }
    var scrollToTopTrigger by remember { mutableIntStateOf(0) }
    var lastHandledVideoReselect by remember { mutableIntStateOf(stateViewModel.videoReselectTrigger) }
    var editingClipDraft by remember { mutableStateOf<MediaFilterDraft.Video?>(null) }
    var clipCaption by remember { mutableStateOf("") }
    var activeClipId by remember { mutableStateOf<String?>(null) }
    var activeClipPositionMs by remember { mutableStateOf(0L) }
    val dozMediaState by DozMediaPlaybackController.state.collectAsState()

    LaunchedEffect(Unit) {
        if (!stateViewModel.hasLoadedClipsOnce && !stateViewModel.isLoadingClips) {
            stateViewModel.refreshClipsFeed()
        }
    }

    LaunchedEffect(stateViewModel.videoReselectTrigger) {
        val currentTrigger = stateViewModel.videoReselectTrigger
        if (currentTrigger > 0 && currentTrigger != lastHandledVideoReselect) {
            lastHandledVideoReselect = currentTrigger
            scrollToTopTrigger += 1
            if (!stateViewModel.isLoadingClips) {
                stateViewModel.refreshClipsFeed()
            }
        }
    }

    LaunchedEffect(globalUploadState) {
        val current = globalUploadState
        if (current is GlobalVideoUploadState.Success && current.kind == BackgroundMediaJobKind.FEED_POST) {
            val created = current.createdFeedPost
            if (created != null && created.postKind.equals("clip", ignoreCase = true)) {
                stateViewModel.applyBackgroundFeedPostSuccess(created)
                pendingScrollToClipId = created.id
                haptics.onPinUnlockSuccess()
            }
        }
    }

    val clipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            haptics.onSegmentTick()
            clipCaption = ""
            editingClipDraft = MediaFilterDraft.Video(uri = uri)
        }
    }

    fun launchCreateClipPicker() {
        haptics.onSegmentTick()
        clipPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
        )
    }

    val videoPosts = remember(stateViewModel.clipPosts, stateViewModel.feedPosts, stateViewModel.hasLoadedClipsOnce) {
        val seenIds = HashSet<String>()
        buildList {
            stateViewModel.clipPosts.forEach { post ->
                if (!resolvePostVideoPath(post).isNullOrBlank() && seenIds.add(post.id)) {
                    add(post)
                }
            }
            stateViewModel.feedPosts.forEach { post ->
                val isStandaloneVideo = !resolvePostVideoPath(post).isNullOrBlank() && post.imageUrls.isEmpty()
                if (isStandaloneVideo &&
                    (post.postKind.equals("clip", ignoreCase = true) || !stateViewModel.hasLoadedClipsOnce) &&
                    seenIds.add(post.id)
                ) {
                    add(post)
                }
            }
        }.toImmutableList()
    }

    var reactingPostIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var bookmarkingPostIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isDeletingPost by remember { mutableStateOf(false) }
    var commentingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var sharingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reportingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reportSuccessNotice by remember { mutableStateOf<String?>(null) }
    var isSearchSheetOpen by remember { mutableStateOf(false) }
    var isGridMode by remember { mutableStateOf(false) }
    var isInlineSearchActive by remember { mutableStateOf(false) }
    var inlineSearchQuery by remember { mutableStateOf("") }
    var isSearchingRemote by remember { mutableStateOf(false) }
    var remoteSearchResults by remember { mutableStateOf<List<FeedPostUiModel>?>(null) }
    var selectedGridVideoId by remember { mutableStateOf<String?>(null) }
    val gridScrollState = rememberLazyGridState()
    val searchGridScrollState = rememberLazyGridState()
    var searchVideoTarget by remember { mutableStateOf<Pair<FeedPostUiModel, List<FeedPostUiModel>>?>(null) }
    var searchImagePost by remember { mutableStateOf<FeedPostUiModel?>(null) }

    LaunchedEffect(inlineSearchQuery, isInlineSearchActive) {
        if (!isInlineSearchActive) return@LaunchedEffect
        val trimmed = inlineSearchQuery.trim()
        if (trimmed.isEmpty()) {
            remoteSearchResults = null
            isSearchingRemote = false
            return@LaunchedEffect
        }
        isSearchingRemote = true
        delay(260)
        val res = stateViewModel.searchPostsBilingual(
            query = trimmed,
            type = PostSearchTab.VIDEO.apiType,
            limit = 30,
        )
        res.onSuccess { list ->
            remoteSearchResults = list
        }
        isSearchingRemote = false
    }

    val localFilteredSearchVideos = remember(inlineSearchQuery, videoPosts, stateViewModel.feedPosts) {
        val trimmed = inlineSearchQuery.trim()
        if (trimmed.isEmpty()) {
            emptyList()
        } else {
            val combined = (videoPosts + stateViewModel.feedPosts).distinctBy { it.id }
            combined.filter { post ->
                !resolvePostVideoPath(post).isNullOrBlank() &&
                    BilingualSearchMatcher.matchesPost(trimmed, post)
            }
        }
    }

    val displayedSearchVideos = remember(remoteSearchResults, localFilteredSearchVideos) {
        val merged = linkedMapOf<String, FeedPostUiModel>()
        remoteSearchResults.orEmpty().forEach { post ->
            if (!resolvePostVideoPath(post).isNullOrBlank()) {
                merged[post.id] = post
            }
        }
        localFilteredSearchVideos.forEach { post ->
            merged.putIfAbsent(post.id, post)
        }
        merged.values.toImmutableList()
    }

    fun toggleLike(post: FeedPostUiModel) {
        if (post.id in reactingPostIds) return
        reactingPostIds = reactingPostIds + post.id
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
        if (nextLiked) {
            stateViewModel.feedTracker.trackAction(post.id, post.tags, "like")
        }
        stateViewModel.applyPostLikeState(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = nextMap,
        )
        scope.launch {
            try {
                val reactionArg = if (prevLiked) null else "heart"
                stateViewModel.reactToPost(post, reactionArg).onFailure {
                    stateViewModel.applyPostLikeState(
                        post = post,
                        nextLiked = prevLiked,
                        nextLikesCount = prevLikesCount,
                        nextUserReaction = prevUserReaction,
                        nextReactionsCount = prevReactionsCount,
                    )
                }
            } finally {
                reactingPostIds = reactingPostIds - post.id
            }
        }
    }

    fun selectReaction(post: FeedPostUiModel, reaction: FeedReaction) {
        if (post.id in reactingPostIds) return
        reactingPostIds = reactingPostIds + post.id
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
        if (nextLiked) {
            stateViewModel.feedTracker.trackAction(post.id, post.tags, "like")
        }
        stateViewModel.applyPostLikeState(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = nextMap,
        )
        scope.launch {
            try {
                stateViewModel.reactToPost(post, nextUserReaction).onFailure {
                    stateViewModel.applyPostLikeState(
                        post = post,
                        nextLiked = prevLiked,
                        nextLikesCount = prevLikesCount,
                        nextUserReaction = prevUserReaction,
                        nextReactionsCount = prevReactionsCount,
                    )
                }
            } finally {
                reactingPostIds = reactingPostIds - post.id
            }
        }
    }

    fun toggleBookmark(post: FeedPostUiModel) {
        if (post.id in bookmarkingPostIds) return
        bookmarkingPostIds = bookmarkingPostIds + post.id
        val prevBookmarked = post.isBookmarked
        val nextBookmarked = !prevBookmarked
        haptics.onSegmentTick()
        stateViewModel.applyPostBookmarkState(post, nextBookmarked)
        scope.launch(Dispatchers.IO) {
            try {
                runCatching { engine.togglePostBookmark(post.id) }
                    .onSuccess { authoritative ->
                        withContext(Dispatchers.Main) {
                            stateViewModel.applyPostBookmarkState(post, authoritative)
                        }
                    }
                    .onFailure {
                        withContext(Dispatchers.Main) {
                            stateViewModel.applyPostBookmarkState(post, prevBookmarked)
                        }
                    }
            } finally {
                withContext(Dispatchers.Main) {
                    bookmarkingPostIds = bookmarkingPostIds - post.id
                }
            }
        }
    }

    suspend fun deletePost(targetPost: FeedPostUiModel): Result<Unit> {
        if (isDeletingPost) return Result.failure(IllegalStateException("Đang xóa bài viết"))
        isDeletingPost = true
        val res = stateViewModel.deleteFeedPost(targetPost, featureName = "Feed_Delete")
        isDeletingPost = false
        res.onSuccess {
            haptics.onPinUnlockSuccess()
            stateViewModel.feedPublishStatusMessage = "Đã xóa bài viết"
        }.onFailure {
            haptics.onPinUnlockError()
        }
        return res
    }

    if (isGridMode || isInlineSearchActive) {
        BackHandler(enabled = searchVideoTarget == null) {
            if (isInlineSearchActive) {
                isInlineSearchActive = false
            } else {
                isGridMode = false
            }
        }
        val activeGridPosts = if (isInlineSearchActive) displayedSearchVideos else videoPosts
        val activeGridLoading = if (isInlineSearchActive) {
            isSearchingRemote && activeGridPosts.isEmpty()
        } else {
            stateViewModel.isLoadingClips && activeGridPosts.isEmpty()
        }
        ReelsGridScreen(
            posts = activeGridPosts,
            imageLoader = imageLoader,
            isLoading = activeGridLoading,
            isSearchActive = isInlineSearchActive,
            searchQuery = inlineSearchQuery,
            gridState = if (isInlineSearchActive) searchGridScrollState else gridScrollState,
            bottomBarClearance = bottomBarClearance,
            onSearchQueryChange = { inlineSearchQuery = it },
            onOpenSearch = { isInlineSearchActive = true },
            onCloseSearch = { isInlineSearchActive = false },
            onSwitchToFullscreen = {
                isInlineSearchActive = false
                isGridMode = false
            },
            onCreateClip = ::launchCreateClipPicker,
            onSelectVideo = { clickedPost ->
                if (isInlineSearchActive) {
                    searchVideoTarget = clickedPost to displayedSearchVideos.ifEmpty { listOf(clickedPost) }
                } else {
                    selectedGridVideoId = clickedPost.id
                    isGridMode = false
                }
            },
            onLoadMore = { scope.launch { stateViewModel.loadMoreClipsFeed() } },
        )
    } else {
        ReelsTabScreen(
            videoPosts = videoPosts,
            currentUserId = currentUserId,
            currentUserUsername = currentUserUsername,
            isDeletingPost = isDeletingPost,
            engine = engine,
            imageLoader = imageLoader,
            onToggleLike = ::toggleLike,
            onSelectReaction = ::selectReaction,
            onToggleBookmark = ::toggleBookmark,
            onOpenComments = { postItem ->
                haptics.onSegmentTick()
                commentingPost = postItem
            },
            onSharePost = { postItem ->
                haptics.onSegmentTick()
                stateViewModel.feedTracker.trackAction(postItem.id, postItem.tags, "share")
                sharingPost = postItem
            },
            onAuthorClick = onOpenUserProfile,
            onInquireAttachedProduct = onInquireAttachedProduct,
            onOpenSearch = {
                haptics.onSegmentTick()
                isInlineSearchActive = true
                isGridMode = true
            },
            onToggleViewMode = {
                isGridMode = true
            },
            onCreateClip = ::launchCreateClipPicker,
            initialPostId = selectedGridVideoId,
            scrollToPostId = pendingScrollToClipId,
            scrollToTopTrigger = scrollToTopTrigger,
            isRefreshing = stateViewModel.isLoadingClips,
            onDeletePost = ::deletePost,
            onDismiss = {},
            embeddedInTab = true,
            bottomBarClearance = bottomBarClearance,
            isPlaybackPausedByHost = editingClipDraft != null || searchVideoTarget != null,
            feedTracker = stateViewModel.feedTracker,
            onLoadMore = { scope.launch { stateViewModel.loadMoreClipsFeed() } },
            onActivePlaybackSnapshot = { postId, posMs, _, _, _ ->
                activeClipId = postId
                activeClipPositionMs = posMs
            },
        )
    }

    commentingPost?.let { activePost ->
        CommentsBottomSheet(
            post = activePost,
            engine = engine,
            imageLoader = imageLoader,
            friends = stateViewModel.cachedFriends,
            onDismiss = { commentingPost = null },
            onAuthorClick = { uid ->
                commentingPost = null
                onOpenUserProfile(uid)
            },
            onCommentAdded = {
                stateViewModel.feedTracker.trackAction(activePost.id, activePost.tags, "comment")
                val updated = stateViewModel.incrementPostCommentCount(activePost.id)
                val nextActive = updated ?: activePost.copy(commentsCount = activePost.commentsCount + 1)
                commentingPost = nextActive
                searchVideoTarget = searchVideoTarget?.let { (target, list) ->
                    val nextTarget = if (target.id == activePost.id) nextActive else target
                    val nextList = list.map { if (it.id == activePost.id) nextActive else it }
                    nextTarget to nextList
                }
            },
            onCommentsCountSynced = { syncedCount ->
                val updated = stateViewModel.setPostCommentCount(activePost.id, syncedCount)
                val nextActive = updated ?: activePost.copy(commentsCount = syncedCount)
                commentingPost = nextActive
                searchVideoTarget = searchVideoTarget?.let { (target, list) ->
                    val nextTarget = if (target.id == activePost.id) nextActive else target
                    val nextList = list.map { if (it.id == activePost.id) nextActive else it }
                    nextTarget to nextList
                }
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
        )
    }

    sharingPost?.let { targetPost ->
        val sharePreview = buildPostShareSummaryLine(targetPost)
        val isBgPlayingThisPost = dozMediaState.isBackgroundAudioOnly &&
            dozMediaState.isActive &&
            dozMediaState.mediaId == targetPost.id
        val context = LocalContext.current
        val shareActionItems = rememberPostShareActionItems(
            post = targetPost,
            engine = engine,
            onDismiss = { sharingPost = null },
            onReportClick = { reportingPost = targetPost },
            isBackgroundPlaying = isBgPlayingThisPost,
            onBackgroundPlayClick = {
                if (isBgPlayingThisPost) {
                    DozMediaPlaybackController.stopAndClear()
                } else {
                    val videoPath = resolvePostVideoPath(targetPost)
                    if (!videoPath.isNullOrBlank()) {
                        val streamUrl = engine.resolveServerUrl(videoPath)
                        val artist = targetPost.authorDisplayName.ifBlank { targetPost.authorUsername }
                            .ifBlank { "Meyin" }
                        val title = targetPost.content.ifBlank { "Clip của $artist" }
                        val thumbPath = targetPost.videoThumbnailUrl?.takeIf { it.isNotBlank() }
                            ?: targetPost.imageUrls.firstOrNull { !isVideoMediaUrl(it) }
                            ?: targetPost.authorAvatarUrl
                        val artworkUrl = thumbPath?.takeIf { it.isNotBlank() }?.let {
                            engine.resolveServerUrl(it)
                        }
                        val resumePos = if (activeClipId == targetPost.id) activeClipPositionMs else 0L
                        DozMediaPlaybackController.playBackgroundAudio(
                            context = context,
                            engine = engine,
                            mediaId = targetPost.id,
                            streamUrl = streamUrl,
                            title = title,
                            artist = artist,
                            artworkUrl = artworkUrl,
                            startPositionMs = resumePos,
                        )
                    }
                }
            },
        )
        SharePostToFriendsBottomSheet(
            titleText = "Chia sẻ",
            previewLabel = sharePreview,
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
                reportSuccessNotice = msg
            },
        )
    }

    reportSuccessNotice?.let { notice ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { reportSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { reportSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }

    if (isSearchSheetOpen) {
        PostSearchBottomSheet(
            stateViewModel = stateViewModel,
            engine = engine,
            imageLoader = imageLoader,
            initialTab = PostSearchTab.VIDEO,
            onOpenVideo = { videoPost, allVideos ->
                isSearchSheetOpen = false
                searchVideoTarget = videoPost to allVideos.ifEmpty { listOf(videoPost) }
            },
            onOpenPost = { postItem ->
                isSearchSheetOpen = false
                if (postItem.imageUrls.isNotEmpty()) {
                    searchImagePost = postItem
                } else {
                    commentingPost = postItem
                }
            },
            onDismiss = { isSearchSheetOpen = false },
        )
    }

    searchImagePost?.let { imgPost ->
        FullScreenImageViewerDialog(
            post = imgPost,
            initialIndex = 0,
            engine = engine,
            imageLoader = feedImageLoader,
            isOwnPost = isOwnFeedPost(imgPost, currentUserId, currentUserUsername),
            isDeletingPost = isDeletingPost,
            onDeletePost = {
                val res = deletePost(imgPost)
                if (res.isSuccess) searchImagePost = null
                res
            },
            onDismiss = { searchImagePost = null },
        )
    }

    editingClipDraft?.let { draftToEdit ->
        MediaEditorOverlay(
            draft = draftToEdit,
            engine = engine,
            editorContext = MediaEditorContext.POST,
            initialPostKind = "clip",
            initialCaption = clipCaption,
            onCaptionChange = { clipCaption = it },
            confirmLabel = "Đăng Clip",
            onDismiss = { editingClipDraft = null },
            onConfirm = { result ->
                editingClipDraft = null
                stateViewModel.updateFeedDraft(clipCaption)
                stateViewModel.updateFeedDraftPostKind("clip")
                stateViewModel.applyFeedMediaEditorResult(result)
                stateViewModel.publishFeedPost(
                    postKind = "clip",
                    onCompletedHaptic = { haptics.onPinUnlockSuccess() },
                    onFailedHaptic = { haptics.onPinUnlockError() },
                )
            },
        )
    }

    searchVideoTarget?.let { (targetPost, allVideos) ->
        VerticalVideoFeedScreen(
            videoPosts = allVideos.toImmutableList(),
            initialPostId = targetPost.id,
            initialPositionMs = 0L,
            currentUserId = currentUserId,
            currentUserUsername = currentUserUsername,
            isDeletingPost = isDeletingPost,
            engine = engine,
            imageLoader = imageLoader,
            onToggleLike = ::toggleLike,
            onSelectReaction = ::selectReaction,
            onToggleBookmark = ::toggleBookmark,
            onOpenComments = { postItem ->
                haptics.onSegmentTick()
                commentingPost = postItem
            },
            onSharePost = { postItem ->
                haptics.onSegmentTick()
                sharingPost = postItem
            },
            onAuthorClick = { uid ->
                searchVideoTarget = null
                onOpenUserProfile(uid)
            },
            onInquireAttachedProduct = { targetPost ->
                searchVideoTarget = null
                onInquireAttachedProduct(targetPost)
            },
            onOpenSearch = {
                searchVideoTarget = null
                isInlineSearchActive = true
                isGridMode = true
            },
            onDeletePost = ::deletePost,
            onDismiss = { _, _ -> searchVideoTarget = null },
            embeddedInTab = false,
        )
    }
}

/**
 * Trang Video toàn màn hình kiểu TikTok (`ReelsTabScreen`):
 * - Tách biệt hoàn toàn khỏi luồng bài viết văn bản/ảnh trên Trang chủ.
 * - Hiển thị toàn bộ bài đăng có video qua `VerticalPager` (`VerticalVideoFeedScreen`)
 *   với tự động phát trang hiện tại và giải phóng/tạm dừng trang cũ để giữ RAM thấp.
 */
@Composable
fun ReelsTabScreen(
    videoPosts: ImmutableList<FeedPostUiModel>,
    currentUserId: String,
    currentUserUsername: String,
    isDeletingPost: Boolean,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    onToggleLike: (FeedPostUiModel) -> Unit,
    onSelectReaction: (FeedPostUiModel, FeedReaction) -> Unit,
    onToggleBookmark: (FeedPostUiModel) -> Unit,
    onOpenComments: (FeedPostUiModel) -> Unit,
    onSharePost: (FeedPostUiModel) -> Unit,
    onAuthorClick: (String) -> Unit,
    onInquireAttachedProduct: (FeedPostUiModel) -> Unit = {},
    onOpenSearch: (() -> Unit)? = null,
    onToggleViewMode: (() -> Unit)? = null,
    onCreateClip: (() -> Unit)? = null,
    initialPostId: String? = null,
    scrollToPostId: String? = null,
    scrollToTopTrigger: Int = 0,
    isRefreshing: Boolean = false,
    onDeletePost: suspend (FeedPostUiModel) -> Result<Unit>,
    onDismiss: () -> Unit,
    embeddedInTab: Boolean = false,
    bottomBarClearance: Dp = 0.dp,
    isPlaybackPausedByHost: Boolean = false,
    feedTracker: FeedTracker? = null,
    onLoadMore: (() -> Unit)? = null,
    onActivePlaybackSnapshot: ((postId: String, positionMs: Long, isPlaying: Boolean, width: Int, height: Int) -> Unit)? = null,
) {
    val firstPost = videoPosts.firstOrNull()
    if (firstPost == null) {
        @Composable
        fun EmptyReelsBody() {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Clips",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onCreateClip != null) {
                            Button(
                                onClick = onCreateClip,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White.copy(alpha = 0.16f),
                                    contentColor = Color.White,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Đăng Clip",
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Đăng Clip",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        if (onOpenSearch != null) {
                            IconButton(
                                onClick = onOpenSearch,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Tìm kiếm",
                                    tint = Color.White,
                                )
                            }
                        }
                        if (!embeddedInTab) {
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f)),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Đóng trang Video",
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp)
                        .padding(bottom = bottomBarClearance),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(48.dp),
                    )
                    Text(
                        text = "Chưa có video nào",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = "Các bài đăng có video sẽ hiển thị tại đây để bạn lướt xem toàn màn hình kiểu TikTok.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                    )
                    if (onCreateClip != null) {
                        Button(
                            onClick = onCreateClip,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.padding(top = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Đăng Clip",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        if (embeddedInTab) {
            EmptyReelsBody()
        } else {
            Dialog(
                onDismissRequest = onDismiss,
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false,
                ),
            ) {
                ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
                BackHandler(onBack = onDismiss)
                EmptyReelsBody()
            }
        }
        return
    }

    VerticalVideoFeedScreen(
        videoPosts = videoPosts,
        initialPostId = initialPostId?.takeIf { id -> videoPosts.any { it.id == id } } ?: firstPost.id,
        initialPositionMs = 0L,
        currentUserId = currentUserId,
        currentUserUsername = currentUserUsername,
        isDeletingPost = isDeletingPost,
        engine = engine,
        imageLoader = imageLoader,
        onToggleLike = onToggleLike,
        onSelectReaction = onSelectReaction,
        onToggleBookmark = onToggleBookmark,
        onOpenComments = onOpenComments,
        onSharePost = onSharePost,
        onAuthorClick = onAuthorClick,
        onInquireAttachedProduct = onInquireAttachedProduct,
        onOpenSearch = onOpenSearch,
        onToggleViewMode = onToggleViewMode,
        onCreateClip = onCreateClip,
        scrollToPostId = scrollToPostId,
        scrollToTopTrigger = scrollToTopTrigger,
        isRefreshing = isRefreshing,
        onDeletePost = onDeletePost,
        onDismiss = { _, _ -> onDismiss() },
        embeddedInTab = embeddedInTab,
        bottomBarClearance = bottomBarClearance,
        isPlaybackPausedByHost = isPlaybackPausedByHost,
        feedTracker = feedTracker,
        onLoadMore = onLoadMore,
        onActivePlaybackSnapshot = onActivePlaybackSnapshot,
    )
}
