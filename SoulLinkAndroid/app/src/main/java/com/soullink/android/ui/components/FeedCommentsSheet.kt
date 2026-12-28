@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.soullink.android.ui.components

import com.soullink.android.service.DozMediaPlaybackController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.hardware.LocalDeviceHardwareProfile
import com.soullink.android.location.LocationPermissionDialog
import com.soullink.android.location.LocationTracker
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.SystemErrorPopupDialog
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.isSessionExpiredError
import com.soullink.android.ui.diagnostic.toAppDiagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.BackgroundMediaJobKind
import com.soullink.android.ui.media.ConnectionType
import com.soullink.android.ui.media.EffectiveQuality
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.GlobalVideoUploadState
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.MediaDownloadManager
import com.soullink.android.ui.media.MediaTaskCoordinator
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.PerformanceConfig
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.media.SpeedTier
import com.soullink.android.ui.media.VideoDownloadEligibility
import com.soullink.android.ui.media.VideoExportQuality
import com.soullink.android.ui.media.MediaSignedUrlRefresher
import com.soullink.android.ui.media.VideoProcessor
import com.soullink.android.ui.media.rememberFeedCardImageRequest
import com.soullink.android.ui.media.rememberSizedImageRequest
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.FriendLocationUiModel
import com.soullink.android.ui.model.GroupSummaryUiModel
import com.soullink.android.ui.model.HomeFeedMode
import com.soullink.android.ui.model.PendingFriendRequestUiModel
import com.soullink.android.ui.model.PostCommentUiModel
import com.soullink.android.ui.model.UserSearchUiModel
import com.soullink.android.ui.model.isAllowedNotificationType
import com.soullink.android.ui.model.toUiModel
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.theme.IosCardBg
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosDividerColor
import com.soullink.android.ui.theme.IosGlassDarkBorder
import com.soullink.android.ui.theme.IosGlassDarkFill
import com.soullink.android.ui.theme.IosGlassLightBorder
import com.soullink.android.ui.theme.IosGlassLightFill
import com.soullink.android.ui.theme.IosLabelSecondary
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalAppDimens
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.OledBg
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.iosPressEffect
import com.soullink.android.ui.theme.oledBorder
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LocalLiquidGlassDarkTheme
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import com.soullink.android.ui.util.formatPostTimestamp
import java.util.Locale
import kotlinx.collections.immutable.ImmutableList
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.DiagnosticScope
import uniffi.soullink_core.SoulLinkEngine
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun CommentsBottomSheet(
    post: FeedPostUiModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    friends: List<FriendLocationUiModel> = emptyList(),
    onDismiss: () -> Unit,
    onCommentAdded: () -> Unit,
    onCommentsCountSynced: ((Long) -> Unit)? = null,
    onFetchComments: (suspend () -> ImmutableList<PostCommentUiModel>)? = null,
    onCreateComment: (suspend (String) -> PostCommentUiModel)? = null,
    onCreateCommentWithParent: (suspend (String, String?) -> PostCommentUiModel)? = null,
    onReactComment: (suspend (PostCommentUiModel, String?) -> PostCommentUiModel?)? = null,
    onDeleteComment: (suspend (PostCommentUiModel) -> Result<Unit>)? = null,
    currentUserId: String = "",
    highlightCommentId: String? = null,
    onAuthorClick: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    var comments by remember(post.id) {
        mutableStateOf<ImmutableList<PostCommentUiModel>>(persistentListOf())
    }
    var replyingToComment by remember(post.id) { mutableStateOf<PostCommentUiModel?>(null) }
    var commentPendingDelete by remember(post.id) { mutableStateOf<PostCommentUiModel?>(null) }
    var isDeletingComment by remember(post.id) { mutableStateOf(false) }
    var isLoading by remember(post.id) { mutableStateOf(true) }
    var isSending by remember(post.id) { mutableStateOf(false) }
    var diagnosticError by remember(post.id) { mutableStateOf<AppDiagnosticError?>(null) }
    var commentDraftField by remember(post.id) { mutableStateOf(TextFieldValue("")) }
    var loadedFriends by remember(friends) { mutableStateOf(friends) }
    var activeHighlightCommentId by remember(post.id, highlightCommentId) {
        mutableStateOf(highlightCommentId?.trim()?.takeIf { it.isNotEmpty() })
    }

    LaunchedEffect(friends, engine) {
        if (friends.isNotEmpty()) {
            loadedFriends = friends
        } else {
            val cached = withContext(Dispatchers.IO) {
                runCatching { engine.getCachedFriendsByArea(null).map { it.toUiModel() } }
                    .getOrDefault(emptyList())
            }
            if (cached.isNotEmpty()) {
                loadedFriends = cached
            }
        }
    }

    val activeMentionRangeAndQuery = remember(commentDraftField) {
        val text = commentDraftField.text
        val cursor = commentDraftField.selection.start.coerceIn(0, text.length)
        val prefix = text.substring(0, cursor)
        val match = Regex("(?:^|\\s)@([A-Za-z0-9_]*)$").find(prefix)
        if (match != null) {
            val atIndex = prefix.lastIndexOf('@')
            val query = match.groupValues.getOrNull(1).orEmpty()
            atIndex to query
        } else {
            null
        }
    }

    val mentionSuggestions = remember(activeMentionRangeAndQuery, loadedFriends) {
        val (_, query) = activeMentionRangeAndQuery ?: return@remember emptyList()
        loadedFriends
            .filter { friend ->
                val handle = friend.username.trim().removePrefix("@")
                handle.isNotBlank() && (
                    query.isBlank() ||
                        handle.contains(query, ignoreCase = true) ||
                        friend.displayName.contains(query, ignoreCase = true)
                    )
            }
            .take(8)
    }

    suspend fun loadComments(showSpinner: Boolean) {
        if (showSpinner) isLoading = true
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                onFetchComments?.invoke()
                    ?: engine.fetchPostComments(post.id).map { it.toUiModel() }.toImmutableList()
            }
        }
        fetched.onSuccess { loaded ->
            comments = loaded
            diagnosticError = null
            val syncedCount = if (loaded.size < 200) {
                loaded.size.toLong()
            } else {
                maxOf(post.commentsCount, loaded.size.toLong())
            }
            if (syncedCount != post.commentsCount) {
                onCommentsCountSynced?.invoke(syncedCount)
            }
        }.onFailure { err ->
            if (showSpinner) {
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Feed_Comments",
                    endpointOrSource = "$baseUrl/api/v1/feed/posts/${post.id}/comments",
                )
            }
        }
        if (showSpinner) isLoading = false
    }

    LaunchedEffect(post.id) {
        loadComments(showSpinner = true)
        while (true) {
            delay(5000)
            if (!isSending) {
                loadComments(showSpinner = false)
            }
        }
    }

    fun submitComment() {
        val text = commentDraftField.text.trim()
        if (text.isEmpty() || isSending) return
        val parentId = replyingToComment?.id
        scope.launch {
            isSending = true
            diagnosticError = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    onCreateCommentWithParent?.invoke(text, parentId)
                        ?: onCreateComment?.invoke(text)
                        ?: engine.createPostComment(post.id, text).toUiModel()
                }
            }
            result.onSuccess { created ->
                comments = (comments + created).toImmutableList()
                commentDraftField = TextFieldValue("")
                replyingToComment = null
                onCommentAdded()
                haptics.onPinUnlockSuccess()
                if (comments.isNotEmpty()) {
                    listState.animateScrollToItem(comments.lastIndex)
                }
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Feed_Comments_Send",
                    endpointOrSource = "$baseUrl/api/v1/feed/posts/${post.id}/comments",
                )
            }
            isSending = false
        }
    }

    fun submitCommentMedia(uri: Uri) {
        if (isSending) return
        val parentId = replyingToComment?.id
        scope.launch {
            isSending = true
            diagnosticError = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val webpBytes = ImageFilterProcessor.renderFilteredWebpBytes(
                        context = context,
                        uri = uri,
                        filter = SoulLinkFilterPreset.ORIGINAL,
                    )
                    val uploadedUrl = engine.uploadPostImageBytes(webpBytes)
                    val payload = "[img]$uploadedUrl"
                    onCreateCommentWithParent?.invoke(payload, parentId)
                        ?: onCreateComment?.invoke(payload)
                        ?: engine.createPostComment(post.id, payload).toUiModel()
                }
            }
            result.onSuccess { created ->
                comments = (comments + created).toImmutableList()
                replyingToComment = null
                onCommentAdded()
                haptics.onPinUnlockSuccess()
                if (comments.isNotEmpty()) {
                    listState.animateScrollToItem(comments.lastIndex)
                }
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Feed_Comments_Send_Media",
                    endpointOrSource = "$baseUrl/api/v1/posts/upload-image",
                )
            }
            isSending = false
        }
    }

    fun buildCommentReactionsMap(
        currentMap: Map<String, Long>,
        prevReaction: String?,
        nextReaction: String?,
    ): Map<String, Long> {
        val next = currentMap.toMutableMap()
        if (!prevReaction.isNullOrBlank()) {
            val prevKey = FeedReaction.fromKey(prevReaction)?.key ?: prevReaction.lowercase()
            val cur = next[prevKey] ?: 0L
            if (cur <= 1L) next.remove(prevKey) else next[prevKey] = cur - 1L
        }
        if (!nextReaction.isNullOrBlank()) {
            val nextKey = FeedReaction.fromKey(nextReaction)?.key ?: nextReaction.lowercase()
            next[nextKey] = (next[nextKey] ?: 0L) + 1L
        }
        return next
    }

    fun onToggleCommentLike(comment: PostCommentUiModel) {
        val prevLiked = comment.isLiked
        val nextLiked = !prevLiked
        val nextCount = if (prevLiked) (comment.likesCount - 1).coerceAtLeast(0L) else comment.likesCount + 1
        val nextReaction = if (nextLiked) "heart" else null
        val nextMap = buildCommentReactionsMap(
            currentMap = comment.reactionsCount,
            prevReaction = if (prevLiked) (comment.userReaction ?: "heart") else null,
            nextReaction = nextReaction,
        )
        haptics.onHeartReaction(nextLiked)
        comments = comments.map {
            if (it.id == comment.id) {
                it.copy(
                    isLiked = nextLiked,
                    likesCount = nextCount,
                    userReaction = nextReaction,
                    reactionsCount = nextMap,
                )
            } else it
        }.toImmutableList()

        scope.launch(Dispatchers.IO) {
            val res = onReactComment?.invoke(comment, nextReaction)
            withContext(Dispatchers.Main) {
                comments = comments.map {
                    if (it.id == comment.id) (res ?: comment) else it
                }.toImmutableList()
            }
        }
    }

    fun onSelectCommentReaction(comment: PostCommentUiModel, reaction: FeedReaction) {
        val prevLiked = comment.isLiked
        val isSameReaction = prevLiked && (FeedReaction.fromKey(comment.userReaction) == reaction)
        val nextLiked = !isSameReaction
        val nextCount = when {
            isSameReaction -> (comment.likesCount - 1).coerceAtLeast(0L)
            prevLiked -> comment.likesCount
            else -> comment.likesCount + 1
        }
        val nextReaction = if (isSameReaction) null else reaction.key
        val nextMap = buildCommentReactionsMap(
            currentMap = comment.reactionsCount,
            prevReaction = if (prevLiked) (comment.userReaction ?: "heart") else null,
            nextReaction = nextReaction,
        )
        haptics.onHeartReaction(nextLiked)
        comments = comments.map {
            if (it.id == comment.id) {
                it.copy(
                    isLiked = nextLiked,
                    likesCount = nextCount,
                    userReaction = nextReaction,
                    reactionsCount = nextMap,
                )
            } else it
        }.toImmutableList()

        scope.launch(Dispatchers.IO) {
            val res = onReactComment?.invoke(comment, nextReaction)
            withContext(Dispatchers.Main) {
                comments = comments.map {
                    if (it.id == comment.id) (res ?: comment) else it
                }.toImmutableList()
            }
        }
    }

    val displayItems = remember(comments) {
        val result = mutableListOf<Pair<PostCommentUiModel, Int>>()
        val rootComments = comments.filter { it.parentId.isNullOrBlank() || comments.none { c -> c.id == it.parentId } }
        val childCommentsByParent = comments
            .mapNotNull { comment ->
                val pid = comment.parentId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                pid to comment
            }
            .groupBy({ it.first }, { it.second })

        val visitedIds = HashSet<String>(comments.size)
        fun addChildren(parentId: String, currentDepth: Int) {
            val children = childCommentsByParent[parentId] ?: return
            for (child in children) {
                if (!visitedIds.add(child.id)) continue
                result.add(child to currentDepth)
                addChildren(child.id, currentDepth + 1)
            }
        }

        for (root in rootComments) {
            if (!visitedIds.add(root.id)) continue
            result.add(root to 0)
            addChildren(root.id, 1)
        }
        result
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Bình luận (${maxOf(post.commentsCount.toInt(), comments.size)})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Bài viết của ${post.authorDisplayName.ifBlank { post.authorUsername }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val closeCommentsInteraction = remember { MutableInteractionSource() }
                IconButton(
                    onClick = onDismiss,
                    interactionSource = closeCommentsInteraction,
                    modifier = Modifier.iosPressEffect(
                        interactionSource = closeCommentsInteraction,
                        scaleDown = IosPressScale.ICON_OR_SMALL,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng bình luận",
                    )
                }
            }

            IosDivider()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = 180.dp, max = 380.dp),
            ) {
                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            DoffZuckRefreshIndicator(size = 36.dp)
                        }
                    }
                    comments.isEmpty() && diagnosticError != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            InlineErrorDiagnosticText(
                                error = diagnosticError,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextButton(onClick = { scope.launch { loadComments(showSpinner = true) } }) {
                                Text("Thử lại")
                            }
                        }
                    }
                    comments.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Chưa có bình luận nào. Hãy gửi lời nhắn đầu tiên!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    else -> {
                        LaunchedEffect(displayItems, activeHighlightCommentId) {
                            val targetId = activeHighlightCommentId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
                            val targetIndex = displayItems.indexOfFirst { (c, _) ->
                                c.id.equals(targetId, ignoreCase = true)
                            }
                            if (targetIndex >= 0) {
                                runCatching { listState.animateScrollToItem(targetIndex) }
                                delay(3_500L)
                                if (activeHighlightCommentId.equals(targetId, ignoreCase = true)) {
                                    activeHighlightCommentId = null
                                }
                            }
                        }
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(
                                items = displayItems,
                                key = { it.first.id },
                                contentType = { "post_comment" },
                            ) { (comment, depth) ->
                                val startIndent = if (depth > 0) 32.dp else 0.dp
                                val isHighlightedComment = !activeHighlightCommentId.isNullOrBlank() &&
                                    comment.id.equals(activeHighlightCommentId, ignoreCase = true)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = startIndent),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .iosPress(
                                                scaleDown = IosPressScale.BUTTON,
                                                enabled = comment.authorId.isNotBlank(),
                                            ) {
                                                haptics.onSegmentTick()
                                                onAuthorClick(comment.authorId)
                                            }
                                            .clip(CircleShape),
                                    ) {
                                        FeedAuthorAvatar(
                                            avatarUrl = comment.authorAvatarUrl,
                                            displayName = comment.authorDisplayName.ifBlank { comment.authorUsername },
                                            imageLoader = imageLoader,
                                            sizeDp = if (depth > 0) 28 else 34,
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Surface(
                                            color = if (isHighlightedComment) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            border = if (isHighlightedComment) {
                                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = comment.authorDisplayName.ifBlank { comment.authorUsername },
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier
                                                            .weight(1f, fill = false)
                                                            .iosPress(
                                                                scaleDown = IosPressScale.BUTTON,
                                                                enabled = comment.authorId.isNotBlank(),
                                                            ) {
                                                                haptics.onSegmentTick()
                                                                onAuthorClick(comment.authorId)
                                                            },
                                                    )
                                                    if (comment.authorIsVerifiedRealUser) {
                                                        VerifiedRealUserBadge(compact = true)
                                                    }
                                                }
                                                val trimmedContent = comment.content.trim()
                                                if (trimmedContent.startsWith("[img]")) {
                                                    val mediaPath = trimmedContent.removePrefix("[img]").trim()
                                                    AsyncImage(
                                                        model = resolveFeedImageModel(mediaPath),
                                                        imageLoader = imageLoader,
                                                        contentDescription = "Ảnh / GIF bình luận",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .heightIn(max = 220.dp)
                                                            .clip(RoundedCornerShape(12.dp)),
                                                    )
                                                } else {
                                                    Text(
                                                        text = comment.content,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                }
                                                val fallbackTimeLabel = remember(comment.createdAt) {
                                                    uniffi.soullink_core.formatRelativeTimeViShared(comment.createdAt)
                                                }
                                                val commentTimeLabel = comment.relativeTimeLabel.ifBlank {
                                                    fallbackTimeLabel
                                                }
                                                Text(
                                                    text = "@${comment.authorUsername} · $commentTimeLabel",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        // Actions row: Thích (tap/long-press + drag) + Trả lời + Reaction count badge
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(start = 6.dp),
                                        ) {
                                            ReactionButton(
                                                reactionKey = comment.userReaction,
                                                isReacted = comment.isLiked,
                                                reactionsCount = comment.reactionsCount,
                                                totalCount = comment.likesCount,
                                                defaultHeartColor = MaterialTheme.colorScheme.primary,
                                                onQuickTap = { onToggleCommentLike(comment) },
                                                onReactionSelect = { reaction ->
                                                    onSelectCommentReaction(comment, reaction)
                                                },
                                                compact = true,
                                                showSummaryCluster = false,
                                            )

                                            Text(
                                                text = "Trả lời",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .iosPress(
                                                        scaleDown = IosPressScale.ICON_OR_SMALL,
                                                    ) {
                                                        haptics.onSegmentTick()
                                                        replyingToComment = comment
                                                    }
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )

                                            val isMyComment = currentUserId.isNotBlank() &&
                                                comment.authorId.equals(currentUserId, ignoreCase = true)
                                            if (isMyComment && onDeleteComment != null) {
                                                Text(
                                                    text = "Xóa",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                    modifier = Modifier
                                                        .iosPress(
                                                            scaleDown = IosPressScale.ICON_OR_SMALL,
                                                        ) {
                                                            haptics.onSegmentTick()
                                                            commentPendingDelete = comment
                                                        }
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                )
                                            }

                                            val topCommentEmojis = remember(comment.reactionsCount, comment.userReaction) {
                                                FeedReaction.topReactionEmojis(
                                                    reactionsCount = comment.reactionsCount,
                                                    fallbackReaction = comment.userReaction,
                                                    maxCount = 3,
                                                )
                                            }
                                            if (comment.likesCount > 0) {
                                                Spacer(modifier = Modifier.weight(1f))
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                    modifier = Modifier.padding(end = 4.dp),
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy((-3).dp),
                                                        ) {
                                                            topCommentEmojis.forEach { emoji ->
                                                                Text(text = emoji, fontSize = 11.sp)
                                                            }
                                                        }
                                                        Text(
                                                            text = "${comment.likesCount}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (diagnosticError != null && comments.isNotEmpty()) {
                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            IosDivider()

            AnimatedVisibility(visible = replyingToComment != null) {
                replyingToComment?.let { target ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Đang trả lời @${target.authorDisplayName.ifBlank { target.authorUsername }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { replyingToComment = null },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Hủy trả lời",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = activeMentionRangeAndQuery != null && mentionSuggestions.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                    ) {
                        items(
                            items = mentionSuggestions,
                            key = { "mention_${it.userId}" },
                            contentType = { "comment_mention_suggestion" },
                        ) { friend ->
                            val cleanHandle = friend.username.trim().removePrefix("@")
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.onSegmentTick()
                                        val atPos = activeMentionRangeAndQuery?.first ?: return@clickable
                                        val curText = commentDraftField.text
                                        val cursor = commentDraftField.selection.start.coerceIn(0, curText.length)
                                        val safeAt = atPos.coerceIn(0, cursor)
                                        val inserted = "@$cleanHandle "
                                        val nextText = curText.substring(0, safeAt) +
                                            inserted +
                                            curText.substring(cursor)
                                        val nextCursor = safeAt + inserted.length
                                        commentDraftField = TextFieldValue(
                                            text = nextText,
                                            selection = TextRange(nextCursor),
                                        )
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FeedAuthorAvatar(
                                    avatarUrl = friend.avatarUrl,
                                    displayName = friend.displayName,
                                    imageLoader = imageLoader,
                                    sizeDp = 32,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = friend.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "@$cleanHandle",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val commentReceiveContentListener = remember(isSending) {
                ReceiveContentListener { transferableContent ->
                    if (!transferableContent.hasMediaType(MediaType.Image)) {
                        return@ReceiveContentListener transferableContent
                    }
                    transferableContent.consume { item ->
                        val uri = item.uri
                        if (uri != null) {
                            submitCommentMedia(uri)
                            true
                        } else {
                            false
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = commentDraftField,
                    onValueChange = { commentDraftField = it },
                    placeholder = {
                        val replyTarget = replyingToComment
                        Text(
                            if (replyTarget != null) {
                                "Trả lời @${replyTarget.authorDisplayName.ifBlank { replyTarget.authorUsername }}..."
                            } else {
                                "Viết bình luận... (gõ @ để nhắc bạn bè)"
                            }
                        )
                    },
                    enabled = !isSending,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (!isSending && commentDraftField.text.isNotBlank()) {
                                submitComment()
                            }
                        },
                    ),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .contentReceiver(commentReceiveContentListener),
                )
                val sendCommentInteraction = remember { MutableInteractionSource() }
                FilledIconButton(
                    onClick = { submitComment() },
                    enabled = !isSending && commentDraftField.text.isNotBlank(),
                    interactionSource = sendCommentInteraction,
                    modifier = Modifier
                        .size(46.dp)
                        .iosPressEffect(
                            interactionSource = sendCommentInteraction,
                            scaleDown = IosPressScale.ICON_OR_SMALL,
                            enabled = !isSending && commentDraftField.text.isNotBlank(),
                        ),
                ) {
                    if (isSending) {
                        MeyinLoadingIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Gửi bình luận",
                        )
                    }
                }
            }
        }
    }

    val pendingDelete = commentPendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = {
                if (!isDeletingComment) commentPendingDelete = null
            },
            title = { Text("Xóa bình luận này?") },
            confirmButton = {
                TextButton(
                    enabled = !isDeletingComment,
                    onClick = {
                        val handler = onDeleteComment ?: return@TextButton
                        scope.launch {
                            isDeletingComment = true
                            val result = withContext(Dispatchers.IO) {
                                runCatching { handler(pendingDelete) }
                                    .getOrElse { Result.failure(it) }
                            }
                            isDeletingComment = false
                            result.onSuccess {
                                commentPendingDelete = null
                                val updated = comments.filterNot {
                                    it.id == pendingDelete.id || it.parentId == pendingDelete.id
                                }.toImmutableList()
                                comments = updated
                                onCommentsCountSynced?.invoke(updated.size.toLong())
                            }.onFailure {
                                android.widget.Toast.makeText(
                                    context,
                                    "Không thể xóa bình luận. Vui lòng thử lại.",
                                    android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                ) {
                    Text("Xóa", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeletingComment,
                    onClick = { commentPendingDelete = null },
                ) {
                    Text("Hủy")
                }
            },
        )
    }
}

