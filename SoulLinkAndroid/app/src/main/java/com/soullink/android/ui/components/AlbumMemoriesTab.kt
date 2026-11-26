package com.soullink.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.haptics.SoulLinkHaptics
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.model.JournalMemoryUiModel
import com.soullink.android.ui.theme.CouplePalette
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidGlassMotionState
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.liquidGlassScrollMotion
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.collections.immutable.ImmutableList

/**
 * Shared Journal & Couple Photo Album:
 * - Asymmetric staggered grid (`LazyVerticalStaggeredGrid`) with explicit primitive `key` + `contentType`.
 * - Loads E2EE encrypted images through Coil 3's custom Rust downsampler (`EncryptedMediaModel`).
 * - Coordinates card + photo zoom transitions to detail journal entry via `SharedTransitionLayout`.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AlbumMemoriesTabContent(
    memories: ImmutableList<JournalMemoryUiModel>,
    contentPadding: PaddingValues,
    onToggleFavorite: (String) -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val gridState = rememberLazyStaggeredGridState()

    var selectedMemoryId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedMemory = remember(memories, selectedMemoryId) {
        selectedMemoryId?.let { id -> memories.firstOrNull { it.id == id } }
    }

    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        val sharedScope = this

        AnimatedVisibility(
            visible = selectedMemory == null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val gridVisibilityScope = this
            MemoriesStaggeredGrid(
                memories = memories,
                gridState = gridState,
                contentPadding = contentPadding,
                haptics = haptics,
                palette = palette,
                imageLoader = imageLoader,
                sharedTransitionScope = sharedScope,
                animatedVisibilityScope = gridVisibilityScope,
                onOpenDetail = { memory ->
                    haptics.onSegmentTick()
                    selectedMemoryId = memory.id
                },
                onToggleFavorite = onToggleFavorite,
            )
        }

        AnimatedVisibility(
            visible = selectedMemory != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val detailVisibilityScope = this
            selectedMemory?.let { memory ->
                JournalMemoryDetailScreen(
                    memory = memory,
                    haptics = haptics,
                    palette = palette,
                    imageLoader = imageLoader,
                    sharedTransitionScope = sharedScope,
                    animatedVisibilityScope = detailVisibilityScope,
                    onToggleFavorite = { onToggleFavorite(memory.id) },
                    onBack = { selectedMemoryId = null },
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MemoriesStaggeredGrid(
    memories: ImmutableList<JournalMemoryUiModel>,
    gridState: LazyStaggeredGridState,
    contentPadding: PaddingValues,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onOpenDetail: (JournalMemoryUiModel) -> Unit,
    onToggleFavorite: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val albumMotionState = rememberLiquidGlassMotionState()
    val albumScrollConnection = rememberLiquidGlassScrollConnection(albumMotionState, scope)

    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(2),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .liquidGlassScrollMotion(albumScrollConnection),
        contentPadding = contentPadding,
        verticalItemSpacing = 12.dp,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(
            key = "album_header",
            contentType = "album_header",
            span = StaggeredGridItemSpan.FullLine,
        ) {
            Column(modifier = Modifier.padding(bottom = 4.dp)) {
                Text(
                    text = "Album Kỷ niệm & Nhật ký",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Nhật ký & khoảnh khắc riêng tư mã hóa E2EE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (memories.isEmpty()) {
            item(
                key = "album_empty",
                contentType = "empty",
                span = StaggeredGridItemSpan.FullLine,
            ) {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    motionState = albumMotionState,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Text(
                            text = "Chưa có kỷ niệm nào",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Khi bạn và người thương tạo ảnh hoặc nhật ký mới, nội dung mã hóa E2EE từ máy chủ sẽ hiển thị tại đây.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(
                items = memories,
                key = { it.id },
                contentType = { "journal_card" },
            ) { item ->
                StaggeredMemoryTile(
                    memory = item,
                    haptics = haptics,
                    palette = palette,
                    imageLoader = imageLoader,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    motionState = albumMotionState,
                    onClick = { onOpenDetail(item) },
                    onToggleFavorite = { onToggleFavorite(item.id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun StaggeredMemoryTile(
    memory: JournalMemoryUiModel,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    motionState: LiquidGlassMotionState,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    var isVisibleInWindow by remember { mutableStateOf(false) }

    with(sharedTransitionScope) {
        val cardSharedMod = if (isVisibleInWindow) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "memory-card-${memory.id}"),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        } else {
            Modifier
        }

        val imageSharedMod = if (isVisibleInWindow) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(key = "memory-img-${memory.id}"),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        } else {
            Modifier
        }

        LiquidGlassCard(
            shape = RoundedCornerShape(18.dp),
            motionState = motionState,
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .onVisibilityChanged(minFractionVisible = 0.001f) { visible ->
                    isVisibleInWindow = visible
                }
                .then(cardSharedMod),
        ) {
            Column {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (memory.mediaId.isNotBlank()) {
                        AsyncImage(
                            model = EncryptedMediaModel(mediaId = memory.mediaId),
                            imageLoader = imageLoader,
                            contentDescription = memory.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(memory.aspectRatio.coerceIn(0.65f, 1.6f))
                                .then(imageSharedMod)
                                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)),
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(104.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                        ) {
                            Icon(
                                imageVector = Icons.Default.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            haptics.onHeartReaction(!memory.isFavorite)
                            onToggleFavorite()
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.42f)),
                    ) {
                        Icon(
                            imageVector = if (memory.isFavorite) {
                                Icons.Default.Favorite
                            } else {
                                Icons.Default.FavoriteBorder
                            },
                            contentDescription = "Yêu thích kỷ niệm",
                            tint = if (memory.isFavorite) palette.heartColor else Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = memory.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = memory.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (memory.location.isNotBlank()) {
                            "${memory.memoryDate} · ${memory.location}"
                        } else {
                            memory.memoryDate
                        },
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun JournalMemoryDetailScreen(
    memory: JournalMemoryUiModel,
    haptics: SoulLinkHaptics,
    palette: CouplePalette,
    imageLoader: ImageLoader,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val heartScale by animateFloatAsState(
        targetValue = if (memory.isFavorite) 1.18f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "detail_heart_scale",
    )

    with(sharedTransitionScope) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "memory-card-${memory.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                LiquidTopAppBar(
                    applyStatusBarPadding = true,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay lại album",
                            )
                        }
                    },
                    title = {
                        Text(
                            text = "Chi tiết Nhật ký",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            haptics.onHeartReaction(!memory.isFavorite)
                            onToggleFavorite()
                        }) {
                            Icon(
                                imageVector = if (memory.isFavorite) {
                                    Icons.Default.Favorite
                                } else {
                                    Icons.Default.FavoriteBorder
                                },
                                contentDescription = "Thả tim kỷ niệm",
                                tint = if (memory.isFavorite) {
                                    palette.heartColor
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.graphicsLayer {
                                    scaleX = heartScale
                                    scaleY = heartScale
                                },
                            )
                        }
                    },
                )

                if (memory.mediaId.isNotBlank()) {
                    AsyncImage(
                        model = EncryptedMediaModel(mediaId = memory.mediaId),
                        imageLoader = imageLoader,
                        contentDescription = memory.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .aspectRatio(memory.aspectRatio.coerceIn(0.65f, 1.6f))
                            .sharedElement(
                                sharedContentState = rememberSharedContentState(key = "memory-img-${memory.id}"),
                                animatedVisibilityScope = animatedVisibilityScope,
                            )
                            .clip(RoundedCornerShape(22.dp)),
                    )
                }

                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = memory.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = memory.memoryDate,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (memory.location.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = memory.location,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = memory.note,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
