package com.soullink.android.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.soullink.android.MainActivity
import com.soullink.android.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LoveCounterWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LoveCounterGlanceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        scheduleMidnightLoveWidgetSync(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        // Schedule only ExistingPeriodicWorkPolicy.KEEP periodic sync so WorkManager never re-triggers onUpdate loops
        scheduleMidnightLoveWidgetSync(context)
    }
}

class LoveCounterGlanceWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Responsive(RESPONSIVE_BUCKETS)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val offlineFallback = withContext(Dispatchers.IO) {
            readOfflineCoupleSnapshot(context)
        }

        provideContent {
            val prefs = currentState<Preferences>()
            val snapshot = LoveCounterWidgetPrefs.readSnapshot(prefs)
                ?: offlineFallback
                ?: LoveCounterWidgetSnapshot()

            val widgetContext = LocalContext.current
            val size = LocalSize.current
            val isWide = size.width >= 210.dp

            GlanceTheme {
                LoveCounterWidgetContent(
                    snapshot = snapshot,
                    isWide = isWide,
                    openCoupleIntent = buildOpenCoupleIntent(widgetContext),
                )
            }
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable,
    ) {
        val fallback = RemoteViews(context.packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "SoulLink Couple — Chạm để mở ứng dụng")
        }
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, fallback)
    }

    companion object {
        private val RESPONSIVE_BUCKETS = setOf(
            DpSize(120.dp, 120.dp),
            DpSize(160.dp, 140.dp),
            DpSize(250.dp, 120.dp),
            DpSize(310.dp, 150.dp),
        )

        fun buildOpenCoupleIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("soullink://couple")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
    }
}

@Composable
private fun LoveCounterWidgetContent(
    snapshot: LoveCounterWidgetSnapshot,
    isWide: Boolean,
    openCoupleIntent: Intent,
) {
    val openCoupleAction = actionStartActivity(openCoupleIntent)
    val roseAccent = Color(0xFFE91E63)
    val goldAccent = Color(0xFFFFB300)
    val softSurface = Color(0xFFFDF2F6)
    val badgeBg = Color(0xFFF9D5E3)
    val darkInk = Color(0xFF2B1822)
    val mutedInk = Color(0xFF6B4C5B)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            .background(ColorProvider(softSurface))
            .clickable(openCoupleAction)
            .padding(if (isWide) 14.dp else 11.dp),
    ) {
        when {
            snapshot.isPaired && snapshot.coupleStatus == "MARRIED" -> {
                MarriedWidgetLayout(
                    snapshot = snapshot,
                    isWide = isWide,
                    accent = goldAccent,
                    badgeBg = badgeBg,
                    darkInk = darkInk,
                    mutedInk = mutedInk,
                )
            }
            snapshot.isPaired && snapshot.coupleStatus == "BREAKUP_PENDING" -> {
                BreakupPendingWidgetLayout(
                    snapshot = snapshot,
                    openCoupleAction = openCoupleAction,
                    accent = Color(0xFFC62828),
                    darkInk = darkInk,
                    mutedInk = mutedInk,
                )
            }
            snapshot.isPaired -> {
                InLoveWidgetLayout(
                    snapshot = snapshot,
                    isWide = isWide,
                    accent = roseAccent,
                    badgeBg = badgeBg,
                    darkInk = darkInk,
                    mutedInk = mutedInk,
                )
            }
            else -> {
                UnpairedWidgetLayout(
                    isPending = snapshot.coupleStatus == "PENDING",
                    openCoupleAction = openCoupleAction,
                    accent = roseAccent,
                    darkInk = darkInk,
                    mutedInk = mutedInk,
                )
            }
        }
    }
}

@Composable
private fun InLoveWidgetLayout(
    snapshot: LoveCounterWidgetSnapshot,
    isWide: Boolean,
    accent: Color,
    badgeBg: Color,
    darkInk: Color,
    mutedInk: Color,
) {
    val nextDays = snapshot.nextMilestoneDays
    val remaining = if (nextDays > snapshot.daysCount) nextDays - snapshot.daysCount else 0L
    val progress = if (nextDays > 0L) {
        (snapshot.daysCount.toFloat() / nextDays.toFloat()).coerceIn(0f, 1f)
    } else {
        1f
    }

    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = if (isWide) Alignment.Horizontal.Start else Alignment.Horizontal.CenterHorizontally,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
            horizontalAlignment = if (isWide) Alignment.Horizontal.Start else Alignment.Horizontal.CenterHorizontally,
        ) {
            CoupleInitialsRow(
                myInitials = snapshot.myInitials,
                partnerInitials = snapshot.partnerInitials,
                accent = accent,
                badgeBg = badgeBg,
                darkInk = darkInk,
            )

            if (isWide) {
                Spacer(modifier = GlanceModifier.defaultWeight())
            } else {
                Spacer(modifier = GlanceModifier.width(6.dp))
            }

            if (snapshot.milestoneDays > 0L) {
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(12.dp)
                        .background(ColorProvider(badgeBg))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (isWide && snapshot.milestoneTitle.isNotBlank()) {
                            "${snapshot.milestoneEmoji} ${snapshot.milestoneTitle}"
                        } else {
                            "${snapshot.milestoneEmoji} ${snapshot.milestoneDays}d"
                        },
                        style = TextStyle(
                            color = ColorProvider(darkInk),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.Vertical.Bottom,
            horizontalAlignment = if (isWide) Alignment.Horizontal.Start else Alignment.Horizontal.CenterHorizontally,
        ) {
            Text(
                text = "${snapshot.daysCount} Ngày",
                style = TextStyle(
                    color = ColorProvider(accent),
                    fontSize = if (isWide) 24.sp else 20.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 1,
            )
            if (isWide && snapshot.partnerName.isNotBlank()) {
                Spacer(modifier = GlanceModifier.width(6.dp))
                Text(
                    text = "bên ${snapshot.partnerName}",
                    style = TextStyle(
                        color = ColorProvider(mutedInk),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }

        if (nextDays > 0L) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = progress,
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .cornerRadius(4.dp),
                color = ColorProvider(accent),
                backgroundColor = ColorProvider(badgeBg),
            )
            Spacer(modifier = GlanceModifier.height(3.dp))
            Text(
                text = "Còn $remaining ngày tới mốc $nextDays ngày",
                style = TextStyle(
                    color = ColorProvider(mutedInk),
                    fontSize = if (isWide) 11.sp else 10.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = if (isWide) TextAlign.Start else TextAlign.Center,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MarriedWidgetLayout(
    snapshot: LoveCounterWidgetSnapshot,
    isWide: Boolean,
    accent: Color,
    badgeBg: Color,
    darkInk: Color,
    mutedInk: Color,
) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.Vertical.CenterVertically,
            horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
        ) {
            CoupleInitialsRow(
                myInitials = snapshot.myInitials,
                partnerInitials = snapshot.partnerInitials,
                accent = accent,
                badgeBg = badgeBg,
                darkInk = darkInk,
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Text(
                text = "💍",
                style = TextStyle(fontSize = 18.sp),
            )
        }
        Spacer(modifier = GlanceModifier.height(6.dp))
        Text(
            text = "Thời gian đếm đã ngừng — Chúc mừng hạnh phúc (${snapshot.frozenDays} ngày yêu)",
            style = TextStyle(
                color = ColorProvider(darkInk),
                fontSize = if (isWide) 13.sp else 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            maxLines = if (isWide) 2 else 3,
        )
        if (snapshot.partnerName.isNotBlank()) {
            Spacer(modifier = GlanceModifier.height(2.dp))
            Text(
                text = "Vợ Chồng · Mãi bên ${snapshot.partnerName}",
                style = TextStyle(
                    color = ColorProvider(mutedInk),
                    fontSize = 10.sp,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BreakupPendingWidgetLayout(
    snapshot: LoveCounterWidgetSnapshot,
    openCoupleAction: androidx.glance.action.Action,
    accent: Color,
    darkInk: Color,
    mutedInk: Color,
) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        Text(
            text = "💔 Đang tạm dừng",
            style = TextStyle(
                color = ColorProvider(accent),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
        )
        Spacer(modifier = GlanceModifier.height(4.dp))
        Text(
            text = "Bảo lưu ${snapshot.daysCount} ngày yêu · Chờ xử lý",
            style = TextStyle(
                color = ColorProvider(mutedInk),
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
        )
        Spacer(modifier = GlanceModifier.height(8.dp))
        Button(
            text = "Mở Couple",
            onClick = openCoupleAction,
        )
    }
}

@Composable
private fun UnpairedWidgetLayout(
    isPending: Boolean,
    openCoupleAction: androidx.glance.action.Action,
    accent: Color,
    darkInk: Color,
    mutedInk: Color,
) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
        Text(
            text = "💞 Soul-Link",
            style = TextStyle(
                color = ColorProvider(accent),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Spacer(modifier = GlanceModifier.height(4.dp))
        Text(
            text = if (isPending) {
                "Đang chờ ghép đôi — Chạm để xem mã"
            } else {
                "Chưa ghép đôi — Chạm để kết nối"
            },
            style = TextStyle(
                color = ColorProvider(mutedInk),
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            ),
            maxLines = 2,
        )
        Spacer(modifier = GlanceModifier.height(8.dp))
        Button(
            text = "Vào Couple",
            onClick = openCoupleAction,
        )
    }
}

@Composable
private fun CoupleInitialsRow(
    myInitials: String,
    partnerInitials: String,
    accent: Color,
    badgeBg: Color,
    darkInk: Color,
) {
    Row(verticalAlignment = Alignment.Vertical.CenterVertically) {
        Box(
            modifier = GlanceModifier
                .size(28.dp)
                .cornerRadius(14.dp)
                .background(ColorProvider(accent)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = myInitials,
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Spacer(modifier = GlanceModifier.width(3.dp))
        Text(
            text = "❤️",
            style = TextStyle(fontSize = 11.sp),
        )
        Spacer(modifier = GlanceModifier.width(3.dp))
        Box(
            modifier = GlanceModifier
                .size(28.dp)
                .cornerRadius(14.dp)
                .background(ColorProvider(badgeBg)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = partnerInitials,
                style = TextStyle(
                    color = ColorProvider(darkInk),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
    }
}
