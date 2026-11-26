package com.soullink.android.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates Baseline & Startup Profiles for SoulLink's critical cold-start journey:
 * Cold Launch -> PIN Lock Screen -> Unlock (1234) -> Enter Chat & Scroll LazyColumn.
 *
 * Run on an attached Pixel 4 / API 33+ device via:
 *   ./gradlew :app:generateBaselineProfile
 */
@RunWith(AndroidJUnit4::class)
class StartupBaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateStartupAndChatJourneyProfile() {
        rule.collect(
            packageName = "com.soullink.android",
            includeInStartupProfile = true,
        ) {
            // 1. Cold start MainActivity & initialize Rust Core (SoulLinkEngine + UniFFI)
            pressHome()
            startActivityAndWait()
            device.waitForIdle()

            // 2. Exercise PIN Lock Screen -> Unlock flow if lock icon is reachable
            device.findObject(By.desc("Mở khóa PIN"))?.let { pinButton ->
                pinButton.click()
                device.wait(Until.hasObject(By.text("Mở khóa SoulLink")), 3_000)

                listOf("1", "2", "3", "4").forEach { digit ->
                    device.findObject(By.text(digit))?.click()
                }
                device.waitForIdle()
            }

            // 3. Exercise main Chat screen & E2EE image/list scrolling paths
            device.wait(Until.hasObject(By.text("SoulLink E2EE Chat")), 3_000)
            device.findObject(By.scrollable(true))?.let { chatList ->
                chatList.setGestureMargin(device.displayWidth / 6)
                chatList.fling(Direction.UP)
                chatList.fling(Direction.DOWN)
            }

            // 4. Exercise SharedTransition encrypted photo open/close if visible
            device.findObject(By.desc("Ảnh mã hóa E2EE"))?.let { photo ->
                photo.click()
                device.wait(Until.hasObject(By.desc("Đóng ảnh")), 2_000)
                device.findObject(By.desc("Đóng ảnh"))?.click()
                device.waitForIdle()
            }
        }
    }
}
