package com.soullink.android.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.ImageLoader
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import kotlinx.collections.immutable.ImmutableList
import uniffi.soullink_core.SoulLinkEngine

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
    onDeletePost: suspend (FeedPostUiModel) -> Result<Unit>,
    onDismiss: () -> Unit,
) {
    val firstPost = videoPosts.firstOrNull()
    if (firstPost == null) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            BackHandler(onBack = onDismiss)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(14.dp)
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
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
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
                }
            }
        }
        return
    }

    VerticalVideoFeedScreen(
        videoPosts = videoPosts,
        initialPostId = firstPost.id,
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
        onDeletePost = onDeletePost,
        onDismiss = { _, _ -> onDismiss() },
    )
}
