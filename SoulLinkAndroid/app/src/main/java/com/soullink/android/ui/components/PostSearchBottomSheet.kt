package com.soullink.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.model.FeedPostUiModel
import kotlinx.coroutines.delay
import uniffi.soullink_core.SoulLinkEngine
import java.text.Normalizer
import java.util.Locale

/**
 * Kiến trúc hành động mở rộng cho Menu Chia sẻ (Modular Share Sheet).
 */
data class ShareActionItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val isLoading: Boolean = false,
    val isSelected: Boolean = false,
    val subtitle: String? = null,
    val onClick: () -> Unit,
)

enum class PostSearchTab(val label: String, val apiType: String) {
    VIDEO("Video (Clips)", "video"),
    POST("Bài viết", "post"),
}

internal object BilingualSearchMatcher {
    private val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]+")

    fun normalizeForSearch(input: String): String {
        if (input.isBlank()) return ""
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        val noMarks = COMBINING_MARKS_REGEX.replace(nfd, "")
        val foldedD = noMarks.replace('đ', 'd').replace('Đ', 'd')
        return NON_ALNUM_REGEX.replace(foldedD.lowercase(Locale.ROOT), " ").trim()
    }

    private fun englishLemma(token: String): String {
        if (token.length < 4 || !token.all { it in 'a'..'z' }) return token
        if (token.endsWith("ies") && token.length > 4) return token.dropLast(3) + "y"
        if (token.endsWith("ches") || token.endsWith("shes") || token.endsWith("xes") ||
            token.endsWith("zes") || token.endsWith("sses")
        ) {
            return token.dropLast(2)
        }
        if (token.endsWith("s") && !token.endsWith("ss") && !token.endsWith("us")) {
            return token.dropLast(1)
        }
        return token
    }

    fun matchesPost(rawQuery: String, post: FeedPostUiModel): Boolean {
        val normQuery = normalizeForSearch(rawQuery)
        if (normQuery.isEmpty()) return false
        val tokens = normQuery.split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false

        val haystack = buildString {
            append(normalizeForSearch(post.content))
            append(' ')
            append(normalizeForSearch(post.authorDisplayName))
            append(' ')
            append(normalizeForSearch(post.authorUsername.trimStart('@')))
        }
        if (haystack.contains(normQuery)) return true

        val haystackTokens = haystack.split(' ').filter { it.isNotEmpty() }.toSet()
        val haystackLemmas = haystackTokens.map { englishLemma(it) }.toSet()

        return tokens.all { token ->
            val lemma = englishLemma(token)
            haystack.contains(token) ||
                token in haystackTokens ||
                lemma in haystackLemmas ||
                (lemma.length >= 3 && haystack.contains(lemma))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostSearchBottomSheet(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    imageLoader: ImageLoader,
    initialTab: PostSearchTab = PostSearchTab.VIDEO,
    onOpenVideo: (FeedPostUiModel, List<FeedPostUiModel>) -> Unit,
    onOpenPost: (FeedPostUiModel) -> Unit,
    onOpenPeopleSearch: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchingRemote by remember { mutableStateOf(false) }
    var remoteResults by remember { mutableStateOf<List<FeedPostUiModel>?>(null) }
    var recentKeywords by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        stateViewModel.fetchPostSearchHistory().onSuccess { recentKeywords = it }
    }

    LaunchedEffect(searchQuery, selectedTab) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            remoteResults = null
            isSearchingRemote = false
            return@LaunchedEffect
        }
        isSearchingRemote = true
        delay(260)
        val res = stateViewModel.searchPostsBilingual(
            query = trimmed,
            type = selectedTab.apiType,
            limit = 30,
        )
        res.onSuccess { list ->
            remoteResults = list
            stateViewModel.fetchPostSearchHistory().onSuccess { recentKeywords = it }
        }
        isSearchingRemote = false
    }

    val localFiltered = remember(searchQuery, selectedTab, stateViewModel.feedPosts, stateViewModel.clipPosts) {
        val trimmed = searchQuery.trim()
        val combinedPool = (stateViewModel.clipPosts + stateViewModel.feedPosts).distinctBy { it.id }
        val pool = combinedPool.filter { post ->
            val isVideo = !resolvePostVideoPath(post).isNullOrBlank()
            if (selectedTab == PostSearchTab.VIDEO) isVideo else !isVideo
        }
        if (trimmed.isEmpty()) {
            emptyList()
        } else {
            pool.filter { BilingualSearchMatcher.matchesPost(trimmed, it) }
        }
    }

    val displayedResults = remember(remoteResults, localFiltered, selectedTab) {
        val merged = linkedMapOf<String, FeedPostUiModel>()
        remoteResults.orEmpty().forEach { post ->
            val isVideo = !resolvePostVideoPath(post).isNullOrBlank()
            if ((selectedTab == PostSearchTab.VIDEO) == isVideo) {
                merged[post.id] = post
            }
        }
        localFiltered.forEach { post ->
            merged.putIfAbsent(post.id, post)
        }
        merged.values.toList()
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
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Tìm kiếm nội dung",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onOpenPeopleSearch != null) {
                        TextButton(
                            onClick = {
                                haptics.onSegmentTick()
                                onOpenPeopleSearch()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Group,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Bạn bè & Nhóm", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng tìm kiếm",
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Tìm video, bài viết, #hashtag, @tác giả...") },
                leadingIcon = {
                    Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Xóa từ khóa")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PostSearchTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = {
                            haptics.onSegmentTick()
                            selectedTab = tab
                        },
                        label = {
                            Text(
                                text = tab.label,
                                fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Medium,
                            )
                        },
                    )
                }
            }

            if (searchQuery.isBlank() && recentKeywords.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Tìm kiếm gần đây",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        recentKeywords.forEach { kw ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.clickable {
                                    haptics.onSegmentTick()
                                    searchQuery = kw
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = kw,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 420.dp),
            ) {
                when {
                    searchQuery.isBlank() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Nhập từ khóa tiếng Việt (có dấu hoặc không dấu) hoặc tiếng Anh để tìm ${selectedTab.label}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    isSearchingRemote && displayedResults.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MeyinLoadingIndicator(strokeWidth = 2.5.dp)
                        }
                    }
                    displayedResults.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Không tìm thấy ${selectedTab.label} nào khớp với \"$searchQuery\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                items = displayedResults,
                                key = { it.id },
                                contentType = { "search_post_result" },
                            ) { post ->
                                val videoPath = resolvePostVideoPath(post)
                                val isVideo = !videoPath.isNullOrBlank()
                                val previewPath = post.videoThumbnailUrl?.takeIf { it.isNotBlank() }
                                    ?: post.imageUrls.firstOrNull { it.isNotBlank() && !isVideoMediaUrl(it) }
                                    ?: videoPath?.takeIf { it.isNotBlank() }
                                val previewModel: Any? = previewPath?.let { path ->
                                    if (path.startsWith("http://", ignoreCase = true) ||
                                        path.startsWith("https://", ignoreCase = true) ||
                                        path.startsWith("content://", ignoreCase = true) ||
                                        path.startsWith("file://", ignoreCase = true)
                                    ) {
                                        if (path.contains("/uploads/") || path.contains("/media/")) {
                                            ProtectedRemoteImageModel(path = path)
                                        } else {
                                            path
                                        }
                                    } else {
                                        ProtectedRemoteImageModel(path = path)
                                    }
                                }

                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.onSegmentTick()
                                            if (isVideo) {
                                                onOpenVideo(post, displayedResults)
                                            } else {
                                                onOpenPost(post)
                                            }
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        if (previewModel != null) {
                                            Box(
                                                modifier = Modifier
                                                    .size(56.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color.Black),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                AsyncImage(
                                                    model = previewModel,
                                                    imageLoader = imageLoader,
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                                if (isVideo) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(24.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.Black.copy(alpha = 0.55f)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.PlayArrow,
                                                            contentDescription = null,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            FeedAuthorAvatar(
                                                avatarUrl = post.authorAvatarUrl,
                                                displayName = post.authorDisplayName.ifBlank { post.authorUsername },
                                                imageLoader = imageLoader,
                                                sizeDp = 44,
                                            )
                                        }

                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Text(
                                                text = post.authorDisplayName.ifBlank { post.authorUsername },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = post.content.ifBlank {
                                                    if (isVideo) "Video Clips" else "Bài viết"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}
