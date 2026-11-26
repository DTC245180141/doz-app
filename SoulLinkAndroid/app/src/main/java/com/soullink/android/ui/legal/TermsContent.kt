package com.soullink.android.ui.legal

data class TermsSection(
    val index: Int,
    val title: String,
    val body: String,
)

/**
 * Nội dung Điều khoản sử dụng & Miễn trừ trách nhiệm E2EE của DoffZuck.
 * Tách riêng để dễ dàng cập nhật câu chữ và nâng phiên bản (`CURRENT_TERMS_VERSION`) khi cần.
 */
object TermsContent {
    const val CURRENT_TERMS_VERSION = "v1.0"

    const val TITLE = "Điều khoản sử dụng & Miễn trừ trách nhiệm E2EE"
    const val SUBTITLE = "DoffZuck · Phiên bản $CURRENT_TERMS_VERSION"
    const val INTRO =
        "Chào mừng bạn đến với DoffZuck. Để bảo vệ quyền riêng tư tuyệt đối và duy trì một cộng đồng an toàn, vui lòng đọc kỹ và xác nhận 3 nguyên tắc cốt lõi dưới đây trước khi sử dụng:"

    val sections: List<TermsSection> = listOf(
        TermsSection(
            index = 1,
            title = "Bảo mật E2EE tuyệt đối",
            body = "Mọi tin nhắn riêng tư và tệp phương tiện được mã hóa đầu cuối (End-to-End Encryption) trực tiếp trên thiết bị của bạn trước khi gửi đi. Hệ thống máy chủ chỉ đóng vai trò trung chuyển dữ liệu đã mã hóa, hoàn toàn không thể đọc, giải mã hay can thiệp tự động vào nội dung trao đổi.",
        ),
        TermsSection(
            index = 2,
            title = "Trách nhiệm người dùng & Nghĩa vụ báo cáo",
            body = "Người dùng tự chịu trách nhiệm hoàn toàn trước pháp luật và cộng đồng đối với mọi nội dung mình gửi, nhận hoặc chia sẻ. Nếu phát hiện nội dung vi phạm nghiêm trọng, quấy rối hoặc nguy hiểm mà không nhấn nút Báo cáo để hệ thống kịp thời xử lý, bạn tự chịu trách nhiệm liên quan.",
        ),
        TermsSection(
            index = 3,
            title = "Chống gian lận & Cấm mua bán tài khoản",
            body = "Nghiêm cấm mọi hành vi lừa đảo, giả mạo danh tính, phát tán nội dung đồi trụy, bạo lực hoặc thù địch. Tuyệt đối cấm mua bán, trao đổi, chuyển nhượng hoặc cho người khác mượn tài khoản DoffZuck. Mọi vi phạm sẽ bị khóa tài khoản và chặn thiết bị vĩnh viễn.",
        ),
    )

    const val FOOTER_NOTE =
        "Bằng việc tích chọn đồng ý và tiếp tục Đăng ký hoặc Đăng nhập, bạn xác nhận đã đọc, hiểu rõ và cam kết tuân thủ toàn bộ Điều khoản sử dụng & Chính sách bảo mật của DoffZuck."
}
