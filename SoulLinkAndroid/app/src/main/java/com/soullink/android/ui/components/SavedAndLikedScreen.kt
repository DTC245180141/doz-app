package com.soullink.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.DiagnosticScope
import uniffi.soullink_core.SoulLinkEngine

private enum class SavedLikedSection(val title: String) {
    SAVED("Đã lưu"),
    LIKED("Đã thích"),
}

/**
 * Màn hình con **Kho nội dung Đã lưu & Đã thích** nằm bên trong tab Hồ sơ:
 * - Tab 1 (**Đã lưu**): Bài viết, ảnh, video người dùng đã bấm Bookmark (mới lưu nhất lên đầu).
 * - Tab 2 (**Đã thích**): Bài viết, ảnh, video người dùng đã thả tim.
 * - Hỗ trợ xem ảnh toàn màn hình, phát video toàn màn hình, bình luận, bỏ lưu & bỏ thích đồng bộ realtime.
 */
@Composable
fun SavedAndLikedScreen(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    currentUserId: String,
    currentUserUsername: String,
    onBack: () -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
) {
    BackHandler(onBack = onBack)

    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val feedImageLoader = LocalFeedImageLoader.current
    val scope = rememberCoroutineScope()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(!stateViewModel.hasLoadedSavedAndLikedOnce) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(stateViewModel.savedAndLikedDiagnosticError) }
    val rustDiagnostics by stateViewModel.diagnosticErrors.collectAsState()

    var viewerTarget by remember { mutableStateOf<FeedImageViewerTarget?>(null) }
    var fullScreenVideoTarget by remember { mutableStateOf<FeedVideoViewerTarget?>(null) }
    var commentingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var isDeletingPost by remember { mutableStateOf(false) }
    var reactingPostIds by remember { mutableStateOf(emptySet<String>()) }

    val savedPosts = stateViewModel.savedPosts
    val likedPosts = stateViewModel.likedPosts

    suspend fun refreshSavedAndLiked() {
        isLoading = true
        diagnosticError = null
        stateViewModel.savedAndLikedDiagnosticError = null
        if (stateViewModel.savedPosts.isEmpty() || stateViewModel.likedPosts.isEmpty()) {
            val (cachedSaved, cachedLiked) = withContext(Dispatchers.IO) {
                val s = runCatching { engine.getCachedFeedPosts("BOOKMARK").map { it.toUiModel() }.toImmutableList() }.getOrNull()
                val l = runCatching { engine.getCachedFeedPosts("LIKED").map { it.toUiModel() }.toImmutableList() }.getOrNull()
                s to l
            }
            if (stateViewModel.savedPosts.isEmpty() && !cachedSaved.isNullOrEmpty()) {
                stateViewModel.savedPosts = cachedSaved
            }
            if (stateViewModel.likedPosts.isEmpty() && !cachedLiked.isNullOrEmpty()) {
                stateViewModel.likedPosts = cachedLiked
            }
        }
        val (savedRes, likedRes, baseUrl) = withContext(Dispatchers.IO) {
            val sDef = async { runCatching { engine.fetchMyBookmarkedPosts().map { it.toUiModel() }.toImmutableList() } }
            val lDef = async { runCatching { engine.fetchMyLikedPosts().map { it.toUiModel() }.toImmutableList() } }
            val url = runCatching { engine.getCoreStatus().apiBaseUrl.trimEnd('/') }.getOrDefault("")
            Triple(sDef.await(), lDef.await(), url)
        }
        savedRes.onSuccess { stateViewModel.savedPosts = it }
            .onFailure { err ->
                val diag = err.toDiagnosticError("Bookmarks", "$baseUrl/api/v1/users/me/bookmarks")
                diagnosticError = diag
                stateViewModel.savedAndLikedDiagnosticError = diag
            }
        likedRes.onSuccess { stateViewModel.likedPosts = it }
            .onFailure { err ->
                if (diagnosticError == null) {
                    val diag = err.toDiagnosticError("Likes", "$baseUrl/api/v1/users/me/likes")
                    diagnosticError = diag
                    stateViewModel.savedAndLikedDiagnosticError = diag
                }
            }
        stateViewModel.hasLoadedSavedAndLikedOnce = true
        isLoading = false
    }

    val reducedMotion = LocalMeyinReducedMotion.current
    LaunchedEffect(engine) {
        if (!stateViewModel.hasLoadedSavedAndLikedOnce) {
            MeyinMotion.awaitTransition(reducedMotion)
        }
        refreshSavedAndLiked()
    }

    fun toggleLikePost(post: FeedPostUiModel) {
        if (post.id in reactingPostIds) return
        reactingPostIds = reactingPostIds + post.id

        val prevLiked = post.isLiked
        val prevCount = post.likesCount
        val prevUserReaction = post.userReaction
        val prevReactionsCount = post.reactionsCount

        val nextLiked = !prevLiked
        val nextCount = if (prevLiked) (prevCount - 1).coerceAtLeast(0L) else prevCount + 1
        val nextUserReaction = if (nextLiked) "heart" else null
        haptics.onHeartReaction(nextLiked)
        stateViewModel.applyPostLikeState(
            post = post,
            nextLiked = nextLiked,
            nextLikesCount = nextCount,
            nextUserReaction = nextUserReaction,
            nextReactionsCount = prevReactionsCount,
        )
        scope.launch(Dispatchers.IO) {
            try {
                runCatching { engine.togglePostLike(post.id, prevLiked) }
                    .onSuccess {
                        withContext(Dispatchers.Main) {
                            if (diagnosticError?.featureName == "Likes") {
                                diagnosticError = null
                            }
                        }
                    }
                    .onFailure { err ->
                        val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl.trimEnd('/') }.getOrDefault("")
                        withContext(Dispatchers.Main) {
                            stateViewModel.applyPostLikeState(
                                post = post,
                                nextLiked = prevLiked,
                                nextLikesCount = prevCount,
                                nextUserReaction = prevUserReaction,
                                nextReactionsCount = prevReactionsCount,
                            )
                            diagnosticError = err.toDiagnosticError("Likes", "$baseUrl/api/v1/posts/${post.id}/react")
                        }
                    }
            } finally {
                withContext(Dispatchers.Main.immediate) {
                    reactingPostIds = reactingPostIds - post.id
                }
            }
        }
    }

    fun toggleBookmarkPost(post: FeedPostUiModel) {
        val prevBookmarked = post.isBookmarked
        val nextBookmarked = !prevBookmarked
        haptics.onSegmentTick()
        stateViewModel.applyPostBookmarkState(post, nextBookmarked)
        scope.launch(Dispatchers.IO) {
            runCatching { engine.togglePostBookmark(post.id) }
                .onSuccess { authoritative ->
                    withContext(Dispatchers.Main) {
                        stateViewModel.applyPostBookmarkState(post, authoritative)
                    }
                }
                .onFailure { err ->
                    val baseUrl = runCatching { engine.getCoreStatus().apiBaseUrl.trimEnd('/') }.getOrDefault("")
                    withContext(Dispatchers.Main) {
                        stateViewModel.applyPostBookmarkState(post, prevBookmarked)
                        diagnosticError = err.toDiagnosticError("Bookmarks", "$baseUrl/api/v1/posts/${post.id}/bookmark")
                    }
                }
        }
    }

    val motionState = rememberLiquidGlassMotionState()
    val activeSection = SavedLikedSection.entries[selectedTabIndex.coerceIn(0, 1)]
    val activePosts = if (activeSection == SavedLikedSection.SAVED) savedPosts else likedPosts

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        LiquidTopAppBar(
            title = {
                Text(
                    text = "Đã lưu & Đã thích",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(onClick = {
                    haptics.onSegmentTick()
                    onBack()
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Quay lại Hồ sơ",
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        haptics.onSegmentTick()
                        scope.launch { refreshSavedAndLiked() }
                    },
                    enabled = !isLoading,
                ) {
                    if (isLoading) {
                        MeyinLoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Làm mới",
                        )
                    }
                }
            },
        )

        PrimaryTabRow(selectedTabIndex = selectedTabIndex) {
            SavedLikedSection.entries.forEachIndexed { idx, section ->
                val count = if (section == SavedLikedSection.SAVED) savedPosts.size else likedPosts.size
                Tab(
                    selected = selectedTabIndex == idx,
                    onClick = {
                        haptics.onSegmentTick()
                        selectedTabIndex = idx
                    },
                    text = {
                        Text(
                            text = "${section.title} ($count)",
                            fontWeight = if (selectedTabIndex == idx) FontWeight.Bold else FontWeight.Medium,
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = if (section == SavedLikedSection.SAVED) {
                                Icons.Rounded.Bookmark
                            } else {
                                Icons.Default.Favorite
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
            }
        }

        val activeRustDiag = if (activeSection == SavedLikedSection.SAVED) {
            rustDiagnostics[DiagnosticScope.BOOKMARKS] ?: rustDiagnostics[DiagnosticScope.LIKES]
        } else {
            rustDiagnostics[DiagnosticScope.LIKES] ?: rustDiagnostics[DiagnosticScope.BOOKMARKS]
        }
        if (activeRustDiag != null) {
            InlineErrorDiagnosticText(
                coreError = activeRustDiag,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        } else {
            InlineErrorDiagnosticText(
                error = diagnosticError,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        if (isLoading && activePosts.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                MeyinLoadingIndicator()
            }
        } else if (activePosts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (activeSection == SavedLikedSection.SAVED) {
                            Icons.Rounded.BookmarkBorder
                        } else {
                            Icons.Default.FavoriteBorder
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = if (activeSection == SavedLikedSection.SAVED) {
                            "Chưa có bài viết hoặc video nào được lưu"
                        } else {
                            "Bạn chưa thả tim bài viết hoặc video nào"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (activeSection == SavedLikedSection.SAVED) {
                            "Nhấn biểu tượng Lưu trên bài viết hoặc video để xem lại riêng tư tại đây. Tác giả sẽ không nhận được thông báo."
                        } else {
                            "Các bài viết và video bạn thả tim trên Trang chủ sẽ xuất hiện tại đây."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    items = activePosts,
                    key = { "${activeSection.name}:${it.id}" },
                    contentType = { "${activeSection.name}:${feedPostContentType(it)}" },
                ) { post ->
                    SavedOrLikedPostCard(
                        post = post,
                        engine = engine,
                        imageLoader = imageLoader,
                        feedImageLoader = feedImageLoader,
                        heartColor = palette.heartColor,
                        motionState = motionState,
                        onOpenImages = { index ->
                            haptics.onSegmentTick()
                            viewerTarget = FeedImageViewerTarget(post = post, initialIndex = index)
                        },
                        onOpenVideo = { fullVideoUrl ->
                            haptics.onSegmentTick()
                            fullScreenVideoTarget = FeedVideoViewerTarget(
                                post = post,
                                videoUrl = fullVideoUrl,
                                initialPositionMs = 0L,
                            )
                        },
                        onToggleLike = { toggleLikePost(post) },
                        onToggleBookmark = { toggleBookmarkPost(post) },
                        onOpenComments = {
                            haptics.onSegmentTick()
                            commentingPost = post
                        },
                        onAuthorClick = onOpenUserProfile,
                    )
                }
            }
        }
    }

    viewerTarget?.let { target ->
        val isOwnTargetPost = isOwnFeedPost(
            post = target.post,
            currentUserId = currentUserId,
            currentUserUsername = currentUserUsername,
        )
        FullScreenImageViewerDialog(
            post = target.post,
            initialIndex = target.initialIndex,
            engine = engine,
            imageLoader = feedImageLoader,
            isOwnPost = isOwnTargetPost,
            isDeletingPost = isDeletingPost,
            onDeletePost = {
                isDeletingPost = true
                val res = stateViewModel.deleteFeedPost(
                    targetPost = target.post,
                    featureName = "SavedAndLiked_Delete",
                )
                isDeletingPost = false
                if (res.isSuccess) {
                    viewerTarget = null
                } else {
                    diagnosticError = stateViewModel.savedAndLikedDiagnosticError
                }
                res
            },
            onDismiss = { viewerTarget = null },
        )
    }

    fullScreenVideoTarget?.let { target ->
        val isOwnTargetPost = isOwnFeedPost(
            post = target.post,
            currentUserId = currentUserId,
            currentUserUsername = currentUserUsername,
        )
        FullScreenVideoViewer(
            post = target.post,
            videoUrl = target.videoUrl,
            initialPositionMs = target.initialPositionMs,
            isOwnPost = isOwnTargetPost,
            isDeletingPost = isDeletingPost,
            engine = engine,
            imageLoader = imageLoader,
            onToggleLike = { toggleLikePost(target.post) },
            onToggleBookmark = { toggleBookmarkPost(target.post) },
            onDeletePost = {
                isDeletingPost = true
                val res = stateViewModel.deleteFeedPost(
                    targetPost = target.post,
                    featureName = "SavedAndLiked_Delete",
                )
                isDeletingPost = false
                if (res.isSuccess) {
                    fullScreenVideoTarget = null
                } else {
                    diagnosticError = stateViewModel.savedAndLikedDiagnosticError
                }
                res
            },
            onDismiss = { fullScreenVideoTarget = null },
        )
    }

    commentingPost?.let { activePost ->
        CommentsBottomSheet(
            post = activePost,
            engine = engine,
            imageLoader = imageLoader,
            onDismiss = { commentingPost = null },
            onAuthorClick = { uid ->
                commentingPost = null
                onOpenUserProfile(uid)
            },
            onCommentAdded = {
                val updated = stateViewModel.incrementPostCommentCount(activePost.id)
                commentingPost = updated ?: activePost.copy(commentsCount = activePost.commentsCount + 1)
            },
            onCommentsCountSynced = { syncedCount ->
                val updated = stateViewModel.setPostCommentCount(activePost.id, syncedCount)
                commentingPost = updated ?: activePost.copy(commentsCount = syncedCount)
            },
        )
    }
}

@Composable
private fun SavedOrLikedPostCard(
    post: FeedPostUiModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    feedImageLoader: ImageLoader,
    heartColor: Color,
    motionState: com.soullink.android.ui.theme.glass.LiquidGlassMotionState,
    onOpenImages: (Int) -> Unit,
    onOpenVideo: (String) -> Unit,
    onToggleLike: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenComments: () -> Unit,
    onAuthorClick: (String) -> Unit = {},
) {
    val resolvedVideoPath = remember(post.videoUrl, post.imageUrls, post.mediaType) {
        resolvePostVideoPath(post)
    }
    val photoUrls = remember(post.imageUrls, resolvedVideoPath) {
        post.imageUrls.filterNot { isVideoMediaUrl(it) || it == resolvedVideoPath }
    }
    val hasVideo = !resolvedVideoPath.isNullOrBlank()

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        motionState = motionState,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = post.authorId.isNotBlank()) {
                            onAuthorClick(post.authorId)
                        },
                ) {
                    FeedAuthorAvatar(
                        avatarUrl = post.authorAvatarUrl,
                        displayName = post.authorDisplayName.ifBlank { post.authorUsername },
                        imageLoader = imageLoader,
                        sizeDp = 38,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = post.authorDisplayName.ifBlank { post.authorUsername },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable(enabled = post.authorId.isNotBlank()) {
                                    onAuthorClick(post.authorId)
                                },
                        )
                        if (post.authorIsVerifiedRealUser) {
                            VerifiedRealUserBadge(compact = true)
                        }
                    }
                    PostAuthorTimestampRow(
                        authorUsername = post.authorUsername,
                        createdAtIso = post.createdAt,
                        visibility = post.visibility,
                    )
                }
            }

            if (post.content.isNotBlank()) {
                Text(
                    text = post.content,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (hasVideo && !resolvedVideoPath.isNullOrBlank()) {
                val fullVideoUrl = remember(resolvedVideoPath, engine) {
                    engine.resolveServerUrl(resolvedVideoPath)
                }
                val thumbPath = post.videoThumbnailUrl?.trim().takeIf { !it.isNullOrBlank() }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.85f))
                        .clickable { onOpenVideo(fullVideoUrl) },
                ) {
                    if (thumbPath != null) {
                        val thumbModel = remember(thumbPath) {
                            if (thumbPath.startsWith("http")) thumbPath else ProtectedRemoteImageModel(thumbPath)
                        }
                        val thumbRequest = rememberFeedCardImageRequest(
                            model = thumbModel,
                            heightDp = 200.dp,
                        )
                        AsyncImage(
                            model = thumbRequest,
                            imageLoader = feedImageLoader,
                            contentDescription = "Xem video đã lưu",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Phát video toàn màn hình",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            } else if (photoUrls.isNotEmpty()) {
                val photoRequest = rememberFeedCardImageRequest(
                    model = resolveFeedImageModel(photoUrls.first()),
                    heightDp = 200.dp,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenImages(0) },
                ) {
                    AsyncImage(
                        model = photoRequest,
                        imageLoader = feedImageLoader,
                        contentDescription = "Xem ảnh",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (photoUrls.size > 1) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.56f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp),
                        ) {
                            Text(
                                text = "1/${photoUrls.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onToggleLike)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = if (post.isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (post.isLiked) "Bỏ thích" else "Thả tim",
                        tint = if (post.isLiked) heartColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${post.likesCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onOpenComments)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = "Bình luận",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${post.commentsCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        imageVector = if (post.isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (post.isBookmarked) "Bỏ lưu bài viết" else "Lưu bài viết",
                        tint = if (post.isBookmarked) heartColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
        }
    }
}
