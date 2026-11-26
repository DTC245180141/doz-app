package com.soullink.android.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.soullink.android.service.SoulLinkEngineProvider
import com.soullink.android.ui.model.CoupleDashboardUiState
import uniffi.soullink_core.CoupleWidgetSnapshotRecord
import uniffi.soullink_core.SoulLinkEngine
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

data class LoveCounterWidgetSnapshot(
    val revision: Int = 0,
    val isPaired: Boolean = false,
    val coupleStatus: String = "NONE",
    val daysCount: Long = 0L,
    val frozenDays: Long = 0L,
    val myInitials: String = "SL",
    val partnerInitials: String = "?",
    val partnerName: String = "",
    val milestoneEmoji: String = "🌱",
    val milestoneTitle: String = "",
    val milestoneDays: Long = 0L,
    val nextMilestoneDays: Long = 0L,
)

object LoveCounterWidgetPrefs {
    val KEY_REVISION = intPreferencesKey("widget_revision")
    val KEY_IS_PAIRED = booleanPreferencesKey("is_paired")
    val KEY_COUPLE_STATUS = stringPreferencesKey("couple_status")
    val KEY_DAYS_COUNT = longPreferencesKey("days_count")
    val KEY_FROZEN_DAYS = longPreferencesKey("frozen_days")
    val KEY_MY_INITIALS = stringPreferencesKey("my_initials")
    val KEY_PARTNER_INITIALS = stringPreferencesKey("partner_initials")
    val KEY_PARTNER_NAME = stringPreferencesKey("partner_name")
    val KEY_MILESTONE_EMOJI = stringPreferencesKey("milestone_emoji")
    val KEY_MILESTONE_TITLE = stringPreferencesKey("milestone_title")
    val KEY_MILESTONE_DAYS = longPreferencesKey("milestone_days")
    val KEY_NEXT_MILESTONE_DAYS = longPreferencesKey("next_milestone_days")

    fun readSnapshot(prefs: Preferences): LoveCounterWidgetSnapshot? {
        val rev = prefs[KEY_REVISION] ?: return null
        return LoveCounterWidgetSnapshot(
            revision = rev,
            isPaired = prefs[KEY_IS_PAIRED] ?: false,
            coupleStatus = prefs[KEY_COUPLE_STATUS] ?: "NONE",
            daysCount = prefs[KEY_DAYS_COUNT] ?: 0L,
            frozenDays = prefs[KEY_FROZEN_DAYS] ?: 0L,
            myInitials = prefs[KEY_MY_INITIALS] ?: "SL",
            partnerInitials = prefs[KEY_PARTNER_INITIALS] ?: "?",
            partnerName = prefs[KEY_PARTNER_NAME] ?: "",
            milestoneEmoji = prefs[KEY_MILESTONE_EMOJI] ?: "🌱",
            milestoneTitle = prefs[KEY_MILESTONE_TITLE] ?: "",
            milestoneDays = prefs[KEY_MILESTONE_DAYS] ?: 0L,
            nextMilestoneDays = prefs[KEY_NEXT_MILESTONE_DAYS] ?: 0L,
        )
    }

    fun writeSnapshot(prefs: MutablePreferences, snapshot: LoveCounterWidgetSnapshot) {
        val nextRev = (prefs[KEY_REVISION] ?: 0) + 1
        prefs[KEY_REVISION] = nextRev
        prefs[KEY_IS_PAIRED] = snapshot.isPaired
        prefs[KEY_COUPLE_STATUS] = snapshot.coupleStatus
        prefs[KEY_DAYS_COUNT] = snapshot.daysCount
        prefs[KEY_FROZEN_DAYS] = snapshot.frozenDays
        prefs[KEY_MY_INITIALS] = snapshot.myInitials
        prefs[KEY_PARTNER_INITIALS] = snapshot.partnerInitials
        prefs[KEY_PARTNER_NAME] = snapshot.partnerName
        prefs[KEY_MILESTONE_EMOJI] = snapshot.milestoneEmoji
        prefs[KEY_MILESTONE_TITLE] = snapshot.milestoneTitle
        prefs[KEY_MILESTONE_DAYS] = snapshot.milestoneDays
        prefs[KEY_NEXT_MILESTONE_DAYS] = snapshot.nextMilestoneDays
    }
}

fun CoupleWidgetSnapshotRecord.toWidgetSnapshot(): LoveCounterWidgetSnapshot {
    val frozen = (frozenDays ?: loveDaysCount).coerceAtLeast(0L)
    return LoveCounterWidgetSnapshot(
        isPaired = isPaired,
        coupleStatus = coupleStatus,
        daysCount = loveDaysCount.coerceAtLeast(0L),
        frozenDays = frozen,
        myInitials = myInitials,
        partnerInitials = partnerInitials,
        partnerName = partnerName.orEmpty(),
        milestoneEmoji = milestoneEmoji ?: "🌱",
        milestoneTitle = milestoneTitle.orEmpty(),
        milestoneDays = milestoneDays ?: 0L,
        nextMilestoneDays = nextMilestoneDays ?: 0L,
    )
}

private fun CoupleDashboardUiState.toWidgetSnapshotFallback(
    engine: SoulLinkEngine,
    myDisplayName: String,
): LoveCounterWidgetSnapshot {
    val latestUnlocked = latestUnlockedMilestoneDays?.let { target ->
        milestones.firstOrNull { it.milestoneDays == target }
    } ?: milestones.lastOrNull { it.unlocked }
    val frozen = (frozenDays ?: loveDaysCount).toLong().coerceAtLeast(0L)
    return LoveCounterWidgetSnapshot(
        isPaired = isPaired,
        coupleStatus = coupleStatus,
        daysCount = loveDaysCount.toLong().coerceAtLeast(0L),
        frozenDays = frozen,
        myInitials = runCatching { engine.extractDisplayInitials(myDisplayName) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "B",
        partnerInitials = runCatching {
            engine.extractDisplayInitials(partnerName ?: partnerUsername.orEmpty())
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "❤",
        partnerName = partnerName ?: partnerUsername.orEmpty(),
        milestoneEmoji = latestUnlocked?.emoji ?: "🌱",
        milestoneTitle = latestUnlocked?.title ?: "",
        milestoneDays = latestUnlocked?.milestoneDays ?: 0L,
        nextMilestoneDays = nextMilestoneDays ?: 0L,
    )
}

suspend fun pushCoupleWidgetState(
    context: Context,
    coupleState: CoupleDashboardUiState,
    myDisplayName: String,
) {
    val engine = SoulLinkEngineProvider.get(context.applicationContext)
    val snapshot = runCatching { engine.getCoupleWidgetSnapshot()?.toWidgetSnapshot() }.getOrNull()
        ?: coupleState.toWidgetSnapshotFallback(engine, myDisplayName)
    pushWidgetSnapshot(context, snapshot)
}

suspend fun pushWidgetSnapshot(context: Context, snapshot: LoveCounterWidgetSnapshot) {
    val appCtx = context.applicationContext
    scheduleMidnightLoveWidgetSync(appCtx)
    val manager = GlanceAppWidgetManager(appCtx)
    val glanceIds = manager.getGlanceIds(LoveCounterGlanceWidget::class.java)
    if (glanceIds.isEmpty()) return

    val widget = LoveCounterGlanceWidget()
    for (glanceId in glanceIds) {
        updateAppWidgetState(appCtx, glanceId) { prefs ->
            LoveCounterWidgetPrefs.writeSnapshot(prefs, snapshot)
        }
        widget.update(appCtx, glanceId)
    }
}

fun readOfflineCoupleSnapshot(context: Context): LoveCounterWidgetSnapshot? = runCatching {
    SoulLinkEngineProvider.get(context.applicationContext)
        .getCoupleWidgetSnapshot()
        ?.toWidgetSnapshot()
}.getOrNull()

fun scheduleMidnightLoveWidgetSync(context: Context) {
    val delayMs = millisUntilNextMidnight()
    val request = PeriodicWorkRequestBuilder<MidnightLoveSyncWorker>(24L, TimeUnit.HOURS)
        .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
        .build()

    WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
        "soullink_love_widget_daily_midnight",
        ExistingPeriodicWorkPolicy.KEEP,
        request,
    )
}

private fun millisUntilNextMidnight(): Long {
    val now = LocalDateTime.now()
    val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay().plusSeconds(15)
    return Duration.between(now, nextMidnight).toMillis().coerceAtLeast(60_000L)
}

fun requestPinLoveCounterWidget(context: Context): Pair<Boolean, String> {
    val appCtx = context.applicationContext
    val appWidgetManager = AppWidgetManager.getInstance(appCtx)
    if (!appWidgetManager.isRequestPinAppWidgetSupported) {
        return false to "Launcher hiện tại chưa hỗ trợ ghim tự động. Bạn có thể nhấn giữ màn hình chính > Widget > SoulLink."
    }
    val provider = ComponentName(appCtx, LoveCounterWidgetReceiver::class.java)
    val requested = runCatching {
        appWidgetManager.requestPinAppWidget(provider, null, null)
    }.getOrDefault(false)
    return if (requested) {
        true to "Đã gửi yêu cầu ghim Widget Đếm ngày yêu ra màn hình chính!"
    } else {
        false to "Không thể mở hộp thoại ghim Widget trên launcher này."
    }
}

class MidnightLoveSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val appCtx = applicationContext
        val snapshot = runCatching {
            val engine = SoulLinkEngineProvider.get(appCtx)
            // First try live sync if authenticated & online; fall back cleanly to offline SQLite calculation
            val coreStatus = engine.getCoreStatus()
            if (coreStatus.stage == "MAIN") {
                val live = runCatching { engine.fetchCoupleDashboardState() }.getOrNull()
                if (live != null) {
                    return@runCatching live.widgetSnapshot.toWidgetSnapshot()
                }
            }
            engine.getCoupleWidgetSnapshot()?.toWidgetSnapshot()
        }.onFailure { err ->
            Log.w("LoveWidgetWorker", "Widget midnight sync fell back cleanly: ${err.message}")
        }.getOrNull()

        if (snapshot != null) {
            pushWidgetSnapshot(appCtx, snapshot)
        }
        return Result.success()
    }
}
