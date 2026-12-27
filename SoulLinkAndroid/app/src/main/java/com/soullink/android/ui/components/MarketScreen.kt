package com.soullink.android.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.soullink.android.R
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.SoulLinkFilterPreset
import com.soullink.android.ui.model.MarketItemUiModel
import com.soullink.android.ui.model.SellerReviewUiModel
import com.soullink.android.ui.model.UserProfileUiModel
import com.soullink.android.ui.theme.CompactScaledFontScope
import com.soullink.android.ui.theme.LocalAppDimens
import com.soullink.android.ui.theme.LocalMeyinReducedMotion
import com.soullink.android.ui.theme.MeyinMotion
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private data class MarketCategoryOption(
    val id: String,
    val label: String,
)

private val MarketCategories: ImmutableList<MarketCategoryOption> = persistentListOf(
    MarketCategoryOption("all", "Tất cả"),
    MarketCategoryOption("tech", "Đồ công nghệ"),
    MarketCategoryOption("fashion", "Thời trang"),
    MarketCategoryOption("home", "Đồ gia dụng"),
    MarketCategoryOption("other", "Khác"),
)

private fun formatDigitsWithDots(digits: String): String {
    if (digits.isEmpty()) return ""
    val sb = StringBuilder(digits.length + digits.length / 3)
    for (i in digits.indices) {
        if (i > 0 && (digits.length - i) % 3 == 0) {
            sb.append('.')
        }
        sb.append(digits[i])
    }
    return sb.toString()
}

private object ThousandsDotVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.isEmpty()) {
            return TransformedText(AnnotatedString(""), OffsetMapping.Identity)
        }
        val len = raw.length
        val formatted = formatDigitsWithDots(raw)
        val origToTrans = IntArray(len + 1)
        val transToOrig = IntArray(formatted.length + 1)

        var transIdx = 0
        for (i in 0 until len) {
            if (i > 0 && (len - i) % 3 == 0) {
                transToOrig[transIdx] = i
                transIdx++
            }
            origToTrans[i] = transIdx
            transToOrig[transIdx] = i
            transIdx++
        }
        origToTrans[len] = formatted.length
        transToOrig[formatted.length] = len

        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, len)]

            override fun transformedToOriginal(offset: Int): Int =
                transToOrig[offset.coerceIn(0, formatted.length)]
        }
        return TransformedText(AnnotatedString(formatted), mapping)
    }
}

private fun formatVndPrice(price: Long): String {
    if (price <= 0L) return "Miễn phí / Thỏa thuận"
    return "${formatDigitsWithDots(price.toString())} đ"
}

private fun conditionDisplayLabel(raw: String): String = when (raw.lowercase()) {
    "new" -> "Mới 100%"
    "like_new" -> "Như mới"
    else -> "Đã sử dụng"
}

private fun categoryDisplayLabel(raw: String): String = when (raw.lowercase()) {
    "tech" -> "Đồ công nghệ"
    "fashion" -> "Thời trang"
    "home" -> "Đồ gia dụng"
    "other" -> "Khác"
    else -> "Tổng hợp"
}

private fun resolveMarketMediaModel(url: String): Any = when {
    url.startsWith("http") -> url
    url.startsWith("/uploads/") || url.startsWith("/media/") -> ProtectedRemoteImageModel(path = url)
    else -> EncryptedMediaModel(mediaId = url)
}

@Composable
fun ProSellerBadge(
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xFFFFF3CD),
        contentColor = Color(0xFF92400E),
        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f)),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 2.dp else 3.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Storefront,
                contentDescription = "Bán chuyên",
                tint = Color(0xFFD97706),
                modifier = Modifier.size(if (compact) 12.dp else 14.dp),
            )
            if (!compact) {
                Text(
                    text = "Bán chuyên",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun MarketScreen(
    stateViewModel: SoulLinkStateViewModel,
    profile: UserProfileUiModel,
    contentPadding: PaddingValues,
    onMessageSeller: (MarketItemUiModel) -> Unit,
    onNavigateToCccdVerification: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val imageLoader = LocalSoulLinkImageLoader.current

    val selectedItem = stateViewModel.selectedMarketItem
    if (selectedItem != null) {
        MarketItemDetailScreen(
            item = selectedItem,
            stateViewModel = stateViewModel,
            onBack = { stateViewModel.selectedMarketItem = null },
            onMessageSeller = {
                if (stateViewModel.selectedMarketItem?.id == selectedItem.id) {
                    stateViewModel.selectedMarketItem = null
                    onMessageSeller(selectedItem)
                }
            },
        )
        return
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf("all") }
    var showMineOnly by rememberSaveable { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    var showCreateSheet by rememberSaveable { mutableStateOf(false) }
    var showNeedCccdDialog by rememberSaveable { mutableStateOf(false) }

    suspend fun loadItems() {
        isLoading = true
        errorText = null
        val res = stateViewModel.fetchMarketItems(
            search = searchQuery,
            category = selectedCategory,
            mine = showMineOnly,
        )
        res.onFailure { err ->
            errorText = err.message ?: "Không thể tải danh sách sản phẩm."
        }
        isLoading = false
    }

    var lastDebouncedSearch by remember { mutableStateOf(searchQuery) }
    LaunchedEffect(selectedCategory, showMineOnly, searchQuery) {
        if (searchQuery != lastDebouncedSearch) {
            if (searchQuery.isNotEmpty()) {
                delay(320L)
            }
            lastDebouncedSearch = searchQuery
        }
        loadItems()
    }

    val displayedItems = if (showMineOnly) stateViewModel.myMarketItems else stateViewModel.marketItems
    val dimens = LocalAppDimens.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(
                    start = dimens.screenHorizontalPadding,
                    end = dimens.screenHorizontalPadding,
                    top = 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(dimens.itemSpacing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                onBack()
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay lại Trang chủ",
                                tint = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = "Meyin",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "Store",
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = dimens.headlineTitleSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                CompactScaledFontScope {
                    FilterChip(
                        selected = showMineOnly,
                        onClick = {
                            haptics.onSegmentTick()
                            showMineOnly = !showMineOnly
                        },
                        label = {
                            Text(
                                text = if (showMineOnly) "Gian hàng của tôi" else "Tất cả sản phẩm",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = if (dimens.isCompact) 11.5.sp else 12.5.sp,
                            )
                        },
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Tìm kiếm sản phẩm, khu vực...") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Xóa tìm kiếm")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (cat in MarketCategories) {
                    FilterChip(
                        selected = selectedCategory == cat.id,
                        onClick = {
                            haptics.onSegmentTick()
                            selectedCategory = cat.id
                        },
                        label = { Text(cat.label) },
                    )
                }
            }

            if (!errorText.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = errorText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { scope.launch { loadItems() } }) {
                            Text("Thử lại")
                        }
                    }
                }
            }

            if (isLoading && displayedItems.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    MeyinLoadingIndicator()
                }
            } else if (displayedItems.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(bottom = contentPadding.calculateBottomPadding()),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storefront,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = if (showMineOnly) {
                                "Bạn chưa có sản phẩm nào đang đăng bán"
                            } else {
                                "Chưa có sản phẩm phù hợp"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Hãy bấm \"+ Đăng bán\" để chia sẻ món đồ đầu tiên.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(dimens.marketGridColumns),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        bottom = contentPadding.calculateBottomPadding() + 72.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(dimens.itemSpacing),
                    verticalArrangement = Arrangement.spacedBy(dimens.itemSpacing),
                ) {
                    items(
                        items = displayedItems,
                        key = { it.id },
                        contentType = { "market_product_card" },
                    ) { item ->
                        MarketProductGridCard(
                            item = item,
                            imageLoader = imageLoader,
                            onClick = {
                                haptics.onSegmentTick()
                                stateViewModel.selectedMarketItem = item
                            },
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                haptics.onSegmentTick()
                if (profile.isVerifiedRealUser) {
                    showCreateSheet = true
                } else {
                    showNeedCccdDialog = true
                }
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = dimens.screenHorizontalPadding,
                    bottom = contentPadding.calculateBottomPadding() + dimens.safeBottomVersionClearance,
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Đăng bán")
                Text("Đăng bán", fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showNeedCccdDialog) {
        AlertDialog(
            onDismissRequest = { showNeedCccdDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = null,
                    tint = Color(0xFF0F766E),
                )
            },
            title = {
                Text("Yêu cầu xác thực CCCD")
            },
            text = {
                Text(
                    "Để chống lừa đảo và tạo môi trường mua bán uy tín, bạn cần xác thực CCCD (Người dùng thực) trước khi đăng bán. Bạn vẫn có thể xem và nhắn tin mua hàng bình thường."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.onSegmentTick()
                        showNeedCccdDialog = false
                        onNavigateToCccdVerification()
                    },
                ) {
                    Text("Xác thực CCCD ngay")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNeedCccdDialog = false }) {
                    Text("Để sau")
                }
            },
        )
    }

    if (showCreateSheet) {
        CreateMarketItemSheet(
            stateViewModel = stateViewModel,
            onDismiss = { showCreateSheet = false },
            onCreated = {
                showCreateSheet = false
                scope.launch { loadItems() }
            },
        )
    }
}

@Composable
private fun MarketProductGridCard(
    item: MarketItemUiModel,
    imageLoader: coil3.ImageLoader,
    onClick: () -> Unit,
) {
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        onClick = onClick,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                val thumbUrl = item.mediaUrls.firstOrNull()
                if (thumbUrl != null) {
                    AsyncImage(
                        model = resolveMarketMediaModel(thumbUrl),
                        imageLoader = imageLoader,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storefront,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }

                if (item.status == "sold") {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "Đã bán",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatVndPrice(item.price),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (!item.locationText.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = item.locationText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = item.seller.displayName.ifBlank { "@${item.seller.username}" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (item.seller.isVerified) {
                        VerifiedRealUserBadge(compact = true)
                    }
                    if (item.seller.sellerTier.equals("pro", ignoreCase = true)) {
                        ProSellerBadge(compact = true)
                    }
                }
                if (item.seller.sellerRatingCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1f (%d)",
                                item.seller.sellerRatingAvg,
                                item.seller.sellerRatingCount,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MarketItemDetailScreen(
    item: MarketItemUiModel,
    stateViewModel: SoulLinkStateViewModel,
    onBack: () -> Unit,
    onMessageSeller: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val imageLoader = LocalSoulLinkImageLoader.current
    var busyAction by remember { mutableStateOf(false) }
    var isMessagingSeller by remember(item.id) { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var showReviewsSheet by rememberSaveable { mutableStateOf(false) }
    var showRateSellerDialog by rememberSaveable { mutableStateOf(false) }
    var reviewsList by remember { mutableStateOf<List<SellerReviewUiModel>>(emptyList()) }
    var isLoadingReviews by remember { mutableStateOf(false) }
    var ratingAvg by remember(item.seller.id, item.seller.sellerRatingAvg) {
        mutableStateOf(item.seller.sellerRatingAvg)
    }
    var ratingCount by remember(item.seller.id, item.seller.sellerRatingCount) {
        mutableStateOf(item.seller.sellerRatingCount)
    }

    val reducedMotion = LocalMeyinReducedMotion.current
    LaunchedEffect(item.id) {
        MeyinMotion.awaitTransition(reducedMotion)
        stateViewModel.fetchMarketItemDetail(item.id)
    }

    LaunchedEffect(item.seller.id) {
        MeyinMotion.awaitTransition(reducedMotion)
        stateViewModel.fetchSellerReviews(item.seller.id).onSuccess { summary ->
            ratingAvg = summary.sellerRatingAvg
            ratingCount = summary.sellerRatingCount
            reviewsList = summary.reviews
        }
    }

    Scaffold(
        topBar = {
            LiquidTopAppBar(
                title = { Text("Chi tiết sản phẩm", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        haptics.onSegmentTick()
                        onBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại Cửa hàng",
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!actionError.isNullOrBlank()) {
                        Text(
                            text = actionError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    if (item.isMine) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        busyAction = true
                                        actionError = null
                                        val next = if (item.status == "sold") "active" else "sold"
                                        stateViewModel.updateMarketItemStatus(item.id, next)
                                            .onSuccess { haptics.onPinUnlockSuccess() }
                                            .onFailure { err ->
                                                haptics.onPinUnlockError()
                                                actionError = err.message ?: "Không thể cập nhật trạng thái."
                                            }
                                        busyAction = false
                                    }
                                },
                                enabled = !busyAction,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (item.status == "sold") "Mở bán lại" else "Đánh dấu đã bán")
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        busyAction = true
                                        actionError = null
                                        stateViewModel.deleteMarketItem(item.id)
                                            .onSuccess {
                                                haptics.onPinUnlockSuccess()
                                                onBack()
                                            }
                                            .onFailure { err ->
                                                haptics.onPinUnlockError()
                                                actionError = err.message ?: "Không thể xóa tin đăng."
                                            }
                                        busyAction = false
                                    }
                                },
                                enabled = !busyAction,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Xóa tin đăng")
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    showRateSellerDialog = true
                                },
                                modifier = Modifier.weight(0.45f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Đánh giá", maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    if (isMessagingSeller || busyAction) return@Button
                                    isMessagingSeller = true
                                    haptics.onSegmentTick()
                                    onMessageSeller()
                                },
                                enabled = item.status == "active" && !isMessagingSeller && !busyAction,
                                modifier = Modifier.weight(0.55f),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (item.status == "sold") "Đã bán" else "Hỏi mua",
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (item.mediaUrls.isNotEmpty()) {
                val pagerState = rememberPagerState(pageCount = { item.mediaUrls.size })
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.15f)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        AsyncImage(
                            model = resolveMarketMediaModel(item.mediaUrls[page]),
                            imageLoader = imageLoader,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (item.mediaUrls.size > 1) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp),
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1}/${item.mediaUrls.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = formatVndPrice(item.price),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = categoryDisplayLabel(item.category),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = conditionDisplayLabel(item.conditionStatus),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    if (item.status == "sold") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "Đã bán",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                if (!item.locationText.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = item.locationText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptics.onSegmentTick()
                            showReviewsSheet = true
                        },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                        ) {
                            val avatarUrl = item.seller.avatarUrl?.takeIf { it.isNotBlank() }
                            if (avatarUrl != null) {
                                AsyncImage(
                                    model = resolveMarketMediaModel(avatarUrl),
                                    imageLoader = imageLoader,
                                    contentDescription = item.seller.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    text = item.seller.displayName.take(1).uppercase().ifBlank { "?" },
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = item.seller.displayName.ifBlank { item.seller.username },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                if (item.seller.isVerified) {
                                    VerifiedRealUserBadge(compact = false)
                                }
                                if (item.seller.sellerTier.equals("pro", ignoreCase = true)) {
                                    ProSellerBadge(compact = false)
                                }
                            }
                            if (!item.seller.shopName.isNullOrBlank()) {
                                Text(
                                    text = "Shop: ${item.seller.shopName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "@${item.seller.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "·",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFF59E0B),
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (ratingCount > 0) {
                                        String.format(Locale.US, "%.1f (%d đánh giá)", ratingAvg, ratingCount)
                                    } else {
                                        "Chưa có đánh giá"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Mô tả chi tiết",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }

    if (showReviewsSheet) {
        SellerReviewsBottomSheet(
            sellerName = item.seller.displayName.ifBlank { item.seller.username },
            ratingAvg = ratingAvg,
            ratingCount = ratingCount,
            reviews = reviewsList,
            isLoading = isLoadingReviews,
            imageLoader = imageLoader,
            onDismiss = { showReviewsSheet = false },
        )
    }

    if (showRateSellerDialog) {
        RateSellerDialog(
            sellerName = item.seller.displayName.ifBlank { item.seller.username },
            onDismiss = { showRateSellerDialog = false },
            onSubmit = { stars, comment ->
                val res = stateViewModel.submitSellerReview(
                    sellerId = item.seller.id,
                    itemId = item.id,
                    rating = stars,
                    comment = comment,
                )
                res.onSuccess { summary ->
                    ratingAvg = summary.sellerRatingAvg
                    ratingCount = summary.sellerRatingCount
                    reviewsList = summary.reviews
                    showRateSellerDialog = false
                }
                res
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SellerReviewsBottomSheet(
    sellerName: String,
    ratingAvg: Double,
    ratingCount: Int,
    reviews: List<SellerReviewUiModel>,
    isLoading: Boolean,
    imageLoader: coil3.ImageLoader,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Đánh giá $sellerName",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (ratingCount > 0) {
                            String.format(Locale.US, "⭐ %.1f / 5.0 · %d lượt đánh giá", ratingAvg, ratingCount)
                        } else {
                            "Chưa có đánh giá nào"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                }
            }

            if (isLoading) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                ) {
                    MeyinLoadingIndicator()
                }
            } else if (reviews.isEmpty()) {
                Text(
                    text = "Người bán này chưa có nhận xét nào.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (rev in reviews) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = rev.reviewerDisplayName.ifBlank { "@${rev.reviewerUsername}" },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        repeat(5) { idx ->
                                            Icon(
                                                imageVector = if (idx < rev.rating) Icons.Default.Star else Icons.Default.StarBorder,
                                                contentDescription = null,
                                                tint = Color(0xFFF59E0B),
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                                if (!rev.comment.isNullOrBlank()) {
                                    Text(
                                        text = rev.comment,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun RateSellerDialog(
    sellerName: String,
    onDismiss: () -> Unit,
    onSubmit: suspend (rating: Int, comment: String?) -> Result<*>,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalSoulLinkHaptics.current
    var selectedStars by remember { mutableStateOf(5) }
    var comment by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { Text("Đánh giá $sellerName", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Chọn số sao hài lòng với người bán:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    for (star in 1..5) {
                        IconButton(
                            onClick = {
                                haptics.onSegmentTick()
                                selectedStars = star
                            },
                            enabled = !isSubmitting,
                        ) {
                            Icon(
                                imageVector = if (star <= selectedStars) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = "$star sao",
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Nhận xét ngắn (tùy chọn)") },
                    placeholder = { Text("Giao dịch nhanh, đúng mô tả...") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    scope.launch {
                        isSubmitting = true
                        errorMsg = null
                        val res = onSubmit(selectedStars, comment.trim().takeIf { it.isNotBlank() })
                        res.onSuccess {
                            haptics.onPinUnlockSuccess()
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            errorMsg = err.message ?: "Không thể gửi đánh giá."
                        }
                        isSubmitting = false
                    }
                },
                enabled = !isSubmitting,
            ) {
                if (isSubmitting) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(if (isSubmitting) "Đang gửi..." else "Gửi đánh giá")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting,
            ) {
                Text("Hủy")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CreateMarketItemSheet(
    stateViewModel: SoulLinkStateViewModel,
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var title by rememberSaveable { mutableStateOf("") }
    var priceText by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("tech") }
    var condition by rememberSaveable { mutableStateOf("like_new") }
    var locationText by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var selectedImageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var isSubmitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(5),
    ) { uris ->
        if (uris.isNotEmpty()) {
            haptics.onSegmentTick()
            selectedImageUris = (selectedImageUris + uris).distinct().take(5)
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        sheetState = sheetState,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Đăng bán sản phẩm mới",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(
                    onClick = { if (!isSubmitting) onDismiss() },
                    enabled = !isSubmitting,
                ) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Ảnh sản phẩm (${selectedImageUris.size}/5)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedButton(
                    onClick = {
                        haptics.onSegmentTick()
                        imagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = selectedImageUris.size < 5 && !isSubmitting,
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chọn ảnh")
                }
            }

            if (selectedImageUris.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    selectedImageUris.forEach { uri ->
                        Box(modifier = Modifier.size(72.dp)) {
                            AsyncImage(
                                model = uri,
                                contentDescription = "Ảnh sản phẩm",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                        RoundedCornerShape(12.dp),
                                    ),
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .clickable(enabled = !isSubmitting) {
                                        selectedImageUris = selectedImageUris.filterNot { it == uri }
                                    },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Xóa ảnh",
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Tên sản phẩm *") },
                placeholder = { Text("Ví dụ: Tai nghe Bluetooth Sony WH-1000XM5") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            val parsedPreviewPrice = priceText.toLongOrNull() ?: 0L
            OutlinedTextField(
                value = priceText,
                onValueChange = { raw ->
                    val digits = raw.filter(Char::isDigit).take(13)
                    priceText = if (digits.length > 1) {
                        digits.trimStart('0').ifEmpty { "0" }
                    } else {
                        digits
                    }
                },
                label = { Text("Giá bán (VNĐ) *") },
                placeholder = { Text("Ví dụ: 1.500.000") },
                visualTransformation = ThousandsDotVisualTransformation,
                supportingText = {
                    val hint = when {
                        priceText.isEmpty() -> "Nhập số tiền (tự động ngăn cách hàng nghìn bằng dấu chấm)"
                        parsedPreviewPrice <= 0L -> "Miễn phí / Thỏa thuận"
                        else -> "${formatDigitsWithDots(priceText)} đ"
                    }
                    Text(
                        text = hint,
                        color = if (priceText.isNotEmpty() && parsedPreviewPrice > 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (priceText.isNotEmpty() && parsedPreviewPrice > 0L) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Danh mục",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (cat in MarketCategories.filter { it.id != "all" }) {
                    FilterChip(
                        selected = category == cat.id,
                        onClick = { category = cat.id },
                        label = { Text(cat.label) },
                    )
                }
            }

            Text(
                text = "Tình trạng",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("new" to "Mới 100%", "like_new" to "Như mới", "used" to "Đã sử dụng").forEach { (id, label) ->
                    FilterChip(
                        selected = condition == id,
                        onClick = { condition = id },
                        label = { Text(label) },
                    )
                }
            }

            OutlinedTextField(
                value = locationText,
                onValueChange = { locationText = it },
                label = { Text("Khu vực giao dịch") },
                placeholder = { Text("Ví dụ: Quận 1, TP.HCM") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Mô tả chi tiết *") },
                placeholder = { Text("Tình trạng thực tế, phụ kiện đi kèm, bảo hành...") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!submitError.isNullOrBlank()) {
                Text(
                    text = submitError.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = {
                    val cleanTitle = title.trim()
                    val cleanDesc = description.trim()
                    val parsedPrice = priceText.toLongOrNull() ?: 0L
                    if (cleanTitle.isEmpty()) {
                        submitError = "Vui lòng nhập tên sản phẩm."
                        haptics.onPinUnlockError()
                        return@Button
                    }
                    if (cleanDesc.isEmpty()) {
                        submitError = "Vui lòng nhập mô tả sản phẩm."
                        haptics.onPinUnlockError()
                        return@Button
                    }
                    scope.launch {
                        isSubmitting = true
                        submitError = null
                        try {
                            val uploadedUrls = mutableListOf<String>()
                            for (uri in selectedImageUris) {
                                val webpBytes = withContext(Dispatchers.IO) {
                                    ImageFilterProcessor.renderFilteredWebpBytes(
                                        context = context,
                                        uri = uri,
                                        filter = SoulLinkFilterPreset.ORIGINAL,
                                    )
                                }
                                val url = stateViewModel.uploadMarketImageBytes(webpBytes).getOrThrow()
                                uploadedUrls.add(url)
                            }
                            stateViewModel.createMarketItem(
                                title = cleanTitle,
                                description = cleanDesc,
                                price = parsedPrice,
                                category = category,
                                conditionStatus = condition,
                                locationText = locationText.trim().takeIf { it.isNotBlank() },
                                mediaUrls = uploadedUrls,
                            ).getOrThrow()
                            haptics.onPinUnlockSuccess()
                            onCreated()
                        } catch (e: Exception) {
                            haptics.onPinUnlockError()
                            val raw = e.message.orEmpty()
                            submitError = when {
                                raw.contains("Invalid Signature", ignoreCase = true) ->
                                    "Không thể xác thực yêu cầu đăng bán, vui lòng thử lại."
                                raw.contains("401", ignoreCase = true) ||
                                    raw.contains("Token Expired", ignoreCase = true) ||
                                    raw.contains("hết hạn", ignoreCase = true) ->
                                    "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại."
                                raw.isNotBlank() -> raw
                                else -> "Không thể đăng bán sản phẩm."
                            }
                        } finally {
                            isSubmitting = false
                        }
                    }
                },
                enabled = !isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isSubmitting) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(if (isSubmitting) "Đang đăng bán..." else "Đăng bán ngay")
            }
        }
    }
}
