package com.soullink.android.ui.theme.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soullink.android.ui.theme.CompactScaledFontScope
import com.soullink.android.ui.theme.LocalAppDimens
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch

@Composable
private fun resolveSolidSurfaceColor(
    surfaceTier: LiquidGlassSurfaceTier,
    tintColor: Color,
    tokens: LiquidGlassTokens,
): Color {
    // Nếu component con ép buộc dark mode (ví dụ FullScreenVideoViewer / MediaEditorOverlay)
    // trong khi app đang ở Light Mode, ưu tiên bảng màu dark đặc của tokens để không mất tương phản.
    val scheme = MaterialTheme.colorScheme
    val baseColor = if (tokens.isDark && scheme.background.red > 0.5f) {
        tokens.fillTintFor(surfaceTier)
    } else {
        when (surfaceTier) {
            LiquidGlassSurfaceTier.STANDARD -> scheme.surfaceContainerLow
            LiquidGlassSurfaceTier.ELEVATED_OVERLAY -> scheme.surfaceContainerHigh
        }
    }
    if (tintColor == Color.Unspecified) return baseColor
    return if (tintColor.alpha >= 0.99f) {
        tintColor.copy(alpha = 1f)
    } else {
        tintColor.compositeOver(baseColor).copy(alpha = 1f)
    }
}

@Composable
private fun resolveSolidBorderColor(tokens: LiquidGlassTokens): Color {
    val scheme = MaterialTheme.colorScheme
    return if (tokens.isDark && scheme.background.red > 0.5f) {
        tokens.borderTopLeftColor
    } else {
        scheme.outlineVariant
    }
}

/**
 * Bề mặt thẻ đặc chuẩn Material 3 (100% opaque Solid Surface, không làm mờ hay xuyên thấu).
 */
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    blurRadius: Float = Float.NaN,
    blurRadiusDp: Dp = Dp.Unspecified,
    surfaceTier: LiquidGlassSurfaceTier = LiquidGlassSurfaceTier.STANDARD,
    tintColor: Color = Color.Unspecified,
    refractionStrength: Float = 0.035f,
    enableMirrorSwipe: Boolean = true,
    enableGyroTilt: Boolean = false,
    motionState: LiquidGlassMotionState? = null,
    useBackdropBlur: Boolean = false,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LiquidGlassTheme.tokens
    val solidBg = resolveSolidSurfaceColor(surfaceTier, tintColor, tokens)
    val borderColor = resolveSolidBorderColor(tokens)
    val resolvedContentColor = if (tokens.isDark && MaterialTheme.colorScheme.background.red > 0.5f) {
        tokens.contentColor
    } else {
        contentColor
    }

    CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
        Box(
            modifier = modifier
                .liquidGlassShadow(shape = shape, tokens = tokens)
                .clip(shape)
                .background(color = solidBg, shape = shape)
                .border(border = BorderStroke(1.dp, borderColor), shape = shape),
            content = content,
        )
    }
}

/**
 * Thẻ nội dung đặc chuẩn Material 3 cho Feed Cards, Story Card, Profile Card và Cài đặt.
 * Sử dụng nền đặc `surfaceContainerLow` tách bạch rõ ràng với `background`, viền mỏng `1.dp`.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    blurRadius: Float = Float.NaN,
    blurRadiusDp: Dp = Dp.Unspecified,
    surfaceTier: LiquidGlassSurfaceTier = LiquidGlassSurfaceTier.STANDARD,
    tintColor: Color = Color.Unspecified,
    refractionStrength: Float = 0.035f,
    enableMirrorSwipe: Boolean = true,
    enableGyroTilt: Boolean = false,
    motionState: LiquidGlassMotionState? = null,
    useBackdropBlur: Boolean = false,
    pressScaleEnabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val tokens = LiquidGlassTheme.tokens
    val solidBg = resolveSolidSurfaceColor(surfaceTier, tintColor, tokens)
    val borderColor = resolveSolidBorderColor(tokens)
    val pressAnim = remember { Animatable(1f) }
    val interactionSource = remember { MutableInteractionSource() }

    val pressModifier = if (pressScaleEnabled && onClick != null) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                scope.launch {
                    pressAnim.animateTo(
                        targetValue = 0.98f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessHigh,
                        ),
                    )
                }
                waitForUpOrCancellation()
                scope.launch {
                    pressAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(
                            dampingRatio = 0.65f,
                            stiffness = Spring.StiffnessMedium,
                        ),
                    )
                }
            }
        }
    } else {
        Modifier
    }

    @OptIn(ExperimentalFoundationApi::class)
    val clickModifier = if (onClick != null && onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    } else if (onClick != null) {
        Modifier.selectable(
            selected = false,
            interactionSource = interactionSource,
            indication = null,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        Modifier
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = modifier
                .graphicsLayer {
                    val s = pressAnim.value
                    scaleX = s
                    scaleY = s
                }
                .then(pressModifier)
                .then(clickModifier)
                .liquidGlassShadow(shape = shape, tokens = tokens)
                .clip(shape)
                .background(color = solidBg, shape = shape)
                .border(border = BorderStroke(1.dp, borderColor), shape = shape),
            content = content,
        )
    }
}

@Immutable
data class LiquidNavTabItem(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
)

/**
 * Thanh điều hướng dưới cùng (Bottom Navigation Bar) dùng nền đặc 100% `surfaceContainer`
 * chuẩn Material 3, không làm mờ xuyên thấu nội dung bên dưới, giữ pill highlight màu
 * hồng/đỏ chủ đạo cho tab đang chọn.
 */
@Composable
fun LiquidFloatingNavBar(
    tabs: ImmutableList<LiquidNavTabItem>,
    selectedIndex: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
    motionState: LiquidGlassMotionState = rememberLiquidGlassMotionState(),
    tabBadgeCount: (Int) -> Int = { 0 },
) {
    val isDark = LocalLiquidGlassDarkTheme.current
    val tokens = LiquidGlassTheme.tokens
    val scheme = MaterialTheme.colorScheme
    val accentColor = scheme.primary
    val pillHighlightColor = if (isDark) {
        scheme.primary.copy(alpha = 0.22f).compositeOver(scheme.surfaceContainer)
    } else {
        scheme.primaryContainer
    }
    val navSurfaceColor = scheme.surfaceContainer.copy(alpha = 1f)
    val borderColor = scheme.outlineVariant
    val pillShape = RoundedCornerShape(999.dp)

    var prevIndex by remember { mutableIntStateOf(selectedIndex) }
    val pillPosition = remember { Animatable(selectedIndex.toFloat()) }

    LaunchedEffect(selectedIndex) {
        if (prevIndex != selectedIndex) {
            pillPosition.animateTo(
                targetValue = selectedIndex.toFloat(),
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
            prevIndex = selectedIndex
        } else {
            pillPosition.snapTo(selectedIndex.toFloat())
        }
    }

    val dimens = LocalAppDimens.current
    CompactScaledFontScope {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(
                    start = dimens.navBarHorizontalPadding,
                    end = dimens.navBarHorizontalPadding,
                    top = 4.dp,
                    bottom = 0.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = pillShape,
                color = navSurfaceColor,
                contentColor = scheme.onSurface,
                border = BorderStroke(1.dp, borderColor),
                shadowElevation = if (isDark) 0.dp else 2.dp,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .drawBehind {
                            val tabCount = tabs.size.coerceAtLeast(1)
                            val tabW = size.width / tabCount
                            val activePos = pillPosition.value.coerceIn(0f, (tabCount - 1).toFloat())
                            val pillInsetX = 2.dp.toPx()
                            val pillW = (tabW - pillInsetX * 2f).coerceAtLeast(12f)
                            val pillLeft = activePos * tabW + pillInsetX
                            val radius = size.height * 0.5f

                            drawRoundRect(
                                color = pillHighlightColor,
                                topLeft = Offset(pillLeft, 0f),
                                size = Size(pillW, size.height),
                                cornerRadius = CornerRadius(radius, radius),
                            )
                        },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tabs.forEachIndexed { index, item ->
                            val selected = index == selectedIndex
                            val itemTint = if (selected) {
                                accentColor
                            } else {
                                scheme.onSurfaceVariant
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .selectable(
                                        selected = selected,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Tab,
                                        onClick = { onSelectTab(index) },
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                val badgeCount = tabBadgeCount(index).coerceAtLeast(0)
                                val activeIcon = if (selected) item.selectedIcon else item.icon
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = activeIcon,
                                        contentDescription = item.label,
                                        tint = itemTint,
                                        modifier = Modifier
                                            .size(if (selected) 21.dp else 19.dp)
                                            .graphicsLayer {
                                                val s = if (selected) 1.06f else 0.96f
                                                scaleX = s
                                                scaleY = s
                                            },
                                    )
                                    if (badgeCount > 0) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 8.dp, y = (-4).dp)
                                                .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFE53935))
                                                .border(
                                                    width = 1.dp,
                                                    color = navSurfaceColor,
                                                    shape = CircleShape,
                                                )
                                                .padding(horizontal = if (badgeCount >= 10) 4.dp else 2.dp),
                                        ) {
                                            Text(
                                                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                                                color = Color.White,
                                                fontSize = 9.sp,
                                                lineHeight = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = item.label,
                                    fontSize = if (tabs.size > 6) 9.sp else dimens.navBarLabelFontSize,
                                    lineHeight = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = itemTint,
                                    maxLines = 1,
                                    softWrap = false,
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

/**
 * TopAppBar nền đặc chuẩn Material 3 (`surfaceContainer`, 100% opaque).
 */
@Composable
fun LiquidTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: (@Composable () -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
    tintColor: Color = Color.Unspecified,
    motionState: LiquidGlassMotionState? = null,
    applyStatusBarPadding: Boolean = true,
) {
    val tokens = LiquidGlassTheme.tokens
    val scheme = MaterialTheme.colorScheme
    val barBg = if (tintColor == Color.Unspecified) {
        scheme.surfaceContainer.copy(alpha = 1f)
    } else if (tintColor.alpha >= 0.99f) {
        tintColor.copy(alpha = 1f)
    } else {
        tintColor.compositeOver(scheme.surfaceContainer).copy(alpha = 1f)
    }

    Surface(
        shape = shape,
        color = barBg,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
        shadowElevation = if (tokens.isDark) 0.dp else 1.5.dp,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (navigationIcon != null) {
                    navigationIcon()
                }
                Column(modifier = Modifier.weight(1f)) {
                    title()
                    if (subtitle != null) {
                        subtitle()
                    }
                }
                if (actions != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
        }
    }
}

/**
 * BottomSheet nền đặc hoàn toàn (`surfaceContainerHigh`, bo góc `24.dp`, viền `1.dp` `outlineVariant`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiquidBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    ),
    shape: Shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    tintColor: Color = Color.Unspecified,
    dragHandleMaxWidth: Dp = 42.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetBg = if (tintColor == Color.Unspecified) {
        scheme.surfaceContainerHigh
    } else if (tintColor.alpha >= 0.99f) {
        tintColor.copy(alpha = 1f)
    } else {
        tintColor.compositeOver(scheme.surfaceContainerHigh).copy(alpha = 1f)
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = shape,
        containerColor = sheetBg,
        contentColor = scheme.onSurface,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        modifier = modifier,
    ) {
        Surface(
            shape = shape,
            color = sheetBg,
            contentColor = scheme.onSurface,
            border = BorderStroke(1.dp, scheme.outlineVariant),
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(dragHandleMaxWidth)
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(scheme.onSurfaceVariant.copy(alpha = 0.4f)),
                    )
                }
                content()
            }
        }
    }
}
