package com.soullink.android.security

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Bộ trợ giúp xác thực Sinh trắc học hợp nhất Class 3 (Strong) và Class 2 (Weak) cho SoulLink.
 *
 * KIẾN TRÚC HỢP NHẤT PHẦN CỨNG ĐA THIẾT BỊ:
 * - Trên Google Pixel 4: Thiết bị KHÔNG có cảm biến vân tay vật lý mà sử dụng hệ thống
 *   Face Unlock 3D hồng ngoại (dot projector + flood illuminator + IR cameras) đạt chuẩn bảo mật
 *   [BIOMETRIC_STRONG] (Class 3 — đủ chuẩn bảo vệ khóa mã hóa và thanh toán).
 * - Trên đa số các thiết bị Android khác: Thiết bị sử dụng cảm biến vân tay đạt chuẩn
 *   [BIOMETRIC_STRONG] (Class 3) hoặc camera nhận diện khuôn mặt 2D đạt chuẩn [BIOMETRIC_WEAK] (Class 2).
 *
 * BẰNG CÁCH KẾT HỢP CỜ `BIOMETRIC_STRONG or BIOMETRIC_WEAK`:
 * - Khi truyền tổ hợp cờ này cho cả [BiometricManager.canAuthenticate] lẫn [BiometricPrompt.PromptInfo],
 *   hệ điều hành Android (BiometricService / AuthController) sẽ TỰ ĐỘNG điều phối tới phần cứng
 *   sinh trắc học phù hợp nhất đã đăng ký trên máy:
 *   + Trên Pixel 4 -> Tự động bật giao diện quét Khuôn mặt 3D.
 *   + Trên máy dùng vân tay / khuôn mặt 2D -> Tự động bật cảm biến vân tay hoặc khuôn mặt tương ứng.
 * - Nhờ đó toàn bộ ứng dụng chỉ cần MỘT luồng code duy nhất, không phải rẽ nhánh thủ công theo dòng máy.
 *
 * LƯU Ý VỀ CƠ CHẾ DỰ PHÒNG MÃ PIN 4 SỐ:
 * - Không gộp cờ `DEVICE_CREDENTIAL` vào [ALLOWED_BIOMETRIC_AUTHENTICATORS] khi dùng
 *   `setNegativeButtonText("Dùng mã PIN")`, vì API của AndroidX Biometric nghiêm cấm kết hợp hai cờ này
 *   (sẽ gây crash `IllegalArgumentException`) và SoulLink sử dụng bàn phím mã PIN 4 số riêng
 *   trên màn hình khóa ứng dụng làm phương án dự phòng độc lập với mật khẩu khóa máy.
 */
object BiometricAuthHelper {

    /** Số lần quét sinh trắc học sai tối đa trong một lần bật pop-up trước khi tự động hạ pop-up về bàn phím PIN. */
    private const val MAX_CONSECUTIVE_FAILURES = 3

    /**
     * Cờ hợp nhất chuẩn Class 3 (Strong: Face 3D Pixel 4, Vân tay chuẩn cao)
     * và Class 2 (Weak: Khuôn mặt 2D / cảm biến phụ).
     */
    private const val ALLOWED_BIOMETRIC_AUTHENTICATORS =
        BIOMETRIC_STRONG or BIOMETRIC_WEAK

    /**
     * Trạng thái hỗ trợ sinh trắc học chi tiết trên thiết bị.
     */
    enum class BiometricAvailability {
        READY,
        NONE_ENROLLED,
        UNAVAILABLE,
    }

    /**
     * Kiểm tra chi tiết phần cứng & trạng thái đăng ký sinh trắc học bằng
     * `BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK)`.
     */
    fun checkAvailability(context: Context): BiometricAvailability {
        val biometricManager = BiometricManager.from(context)
        return when (biometricManager.canAuthenticate(ALLOWED_BIOMETRIC_AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            else -> BiometricAvailability.UNAVAILABLE
        }
    }

    /**
     * Kiểm tra thiết bị có phần cứng sinh trắc học hợp lệ và người dùng đã đăng ký ít nhất
     * một khuôn mặt hoặc dấu vân tay trong Cài đặt hệ thống hay chưa.
     *
     * Trả về `true` chỉ khi [BiometricManager.canAuthenticate] đạt [BiometricManager.BIOMETRIC_SUCCESS].
     */
    fun canUseBiometric(context: Context): Boolean {
        val biometricManager = BiometricManager.from(context)
        return biometricManager.canAuthenticate(ALLOWED_BIOMETRIC_AUTHENTICATORS) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Kích hoạt hộp thoại [BiometricPrompt] hệ thống với nút hủy `"Dùng mã PIN"`.
     *
     * @param context Context hiện tại (sẽ tự động dò tìm [FragmentActivity] chủ quản để gắn prompt).
     * @param title Tiêu đề hiển thị trên hộp thoại sinh trắc học.
     * @param subtitle Phụ đề giải thích phương thức xác thực.
     * @param description Mô tả chi tiết ngắn gọn (tùy chọn).
     * @param onSuccess Callback chạy trên Main Thread ngay khi xác thực khuôn mặt 3D / vân tay thành công.
     * @param onFallbackToPin Callback chạy khi người dùng bấm `"Dùng mã PIN"`, hủy pop-up,
     *   hết thời gian chờ hoặc quét thất bại quá giới hạn. Pop-up đã được ẩn và bàn phím PIN 4 số
     *   được giữ nguyên để người dùng nhập dự phòng.
     * @param onAttemptFailed Callback báo hiệu một lần quét chưa khớp (ví dụ sai khuôn mặt/vân tay)
     *   khi pop-up vẫn đang mở cho phép thử lại.
     * @return Hàm hủy `() -> Unit` để đóng prompt an toàn nếu màn hình khóa bị hủy ngang.
     */
    fun authenticate(
        context: Context,
        title: String = "Mở khóa SoulLink",
        subtitle: String = "Xác thực bằng Khuôn mặt hoặc Vân tay",
        description: String? = "Đưa khuôn mặt vào khung hình hoặc chạm cảm biến để mở khóa nhanh",
        onSuccess: () -> Unit,
        onFallbackToPin: (errorCode: Int, message: String?) -> Unit,
        onAttemptFailed: () -> Unit = {},
    ): () -> Unit {
        val activity = context.findFragmentActivity()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onFallbackToPin(
                BiometricPrompt.ERROR_HW_UNAVAILABLE,
                "Không thể mở hộp thoại sinh trắc học lúc này. Vui lòng nhập mã PIN 4 số.",
            )
            return {}
        }

        if (!canUseBiometric(activity)) {
            onFallbackToPin(
                BiometricPrompt.ERROR_NO_BIOMETRICS,
                "Thiết bị chưa sẵn sàng sinh trắc học. Vui lòng nhập mã PIN 4 số.",
            )
            return {}
        }

        val executor = ContextCompat.getMainExecutor(activity)
        var consecutiveFailures = 0
        var cancelledByMaxFailures = false
        var promptRef: BiometricPrompt? = null

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                // Xác thực thành công -> mở khóa ứng dụng ngay lập tức
                onSuccess()
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                // Quét sinh trắc học chưa khớp (sai khuôn mặt/vân tay)
                consecutiveFailures += 1
                onAttemptFailed()

                // Nếu thất bại liên tiếp nhiều lần, chủ động ẩn pop-up sinh trắc học
                // để người dùng chuyển sang nhập mã PIN 4 số dự phòng ngay lập tức.
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    cancelledByMaxFailures = true
                    runCatching { promptRef?.cancelAuthentication() }
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                val fallbackMessage = when {
                    cancelledByMaxFailures ->
                        "Quét sinh trắc học thất bại nhiều lần. Vui lòng nhập mã PIN 4 số."
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_CANCELED ->
                        // Người dùng chủ động bấm "Dùng mã PIN" hoặc đóng pop-up -> giữ giao diện PIN gọn gàng
                        null
                    errorCode == BiometricPrompt.ERROR_LOCKOUT ||
                        errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                        "Sinh trắc học tạm khóa do thử sai nhiều lần. Vui lòng nhập mã PIN 4 số."
                    errorCode == BiometricPrompt.ERROR_TIMEOUT ->
                        "Hết thời gian chờ quét sinh trắc học. Vui lòng nhập mã PIN 4 số hoặc thử lại."
                    else -> {
                        val raw = errString.toString().trim()
                        if (raw.isNotEmpty()) {
                            "$raw · Vui lòng nhập mã PIN 4 số."
                        } else {
                            "Xác thực sinh trắc học không thành công. Vui lòng nhập mã PIN 4 số."
                        }
                    }
                }
                onFallbackToPin(errorCode, fallbackMessage)
            }
        }

        val biometricPrompt = BiometricPrompt(activity, executor, callback)
        promptRef = biometricPrompt

        val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            // Cờ hợp nhất Class 3 & Class 2 giúp chạy đồng nhất trên Pixel 4 Face 3D và máy vân tay
            .setAllowedAuthenticators(ALLOWED_BIOMETRIC_AUTHENTICATORS)
            // Tắt bước bấm nút "Xác nhận" phụ sau khi Face Unlock 3D đã nhận diện xong -> mở khóa tức thì
            .setConfirmationRequired(false)
            // Nút hủy bắt buộc để chuyển về bàn phím mã PIN 4 số nội bộ của ứng dụng
            .setNegativeButtonText("Dùng mã PIN")

        if (!description.isNullOrBlank()) {
            promptInfoBuilder.setDescription(description)
        }

        val promptInfo = promptInfoBuilder.build()
        val cancelCallback: () -> Unit = {
            runCatching { biometricPrompt.cancelAuthentication() }
        }
        return runCatching {
            biometricPrompt.authenticate(promptInfo)
            cancelCallback
        }.getOrElse { err ->
            onFallbackToPin(
                BiometricPrompt.ERROR_HW_UNAVAILABLE,
                err.message ?: "Không thể khởi chạy sinh trắc học. Vui lòng nhập mã PIN 4 số.",
            )
            ({})
        }
    }

    /**
     * Dò tìm [FragmentActivity] từ chuỗi [ContextWrapper] của Compose `LocalContext.current`.
     */
    tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
        is FragmentActivity -> this
        is ContextWrapper -> baseContext.findFragmentActivity()
        else -> null
    }
}
