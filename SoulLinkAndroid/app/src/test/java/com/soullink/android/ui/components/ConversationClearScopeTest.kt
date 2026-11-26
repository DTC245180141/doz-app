package com.soullink.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationClearScopeTest {

    @Test
    fun mapsClearScopeWireValuesAndDescriptions() {
        assertEquals("self", ConversationClearScope.SELF.wireValue)
        assertEquals("Xóa ở phía tôi", ConversationClearScope.SELF.title)
        assertEquals(
            "Chỉ xóa lịch sử trò chuyện trên thiết bị của bạn. Người kia vẫn thấy toàn bộ tin nhắn.",
            ConversationClearScope.SELF.description,
        )

        assertEquals("everyone", ConversationClearScope.EVERYONE.wireValue)
        assertEquals("Xóa toàn bộ (Cả 2 bên)", ConversationClearScope.EVERYONE.title)
        assertEquals(
            "Xóa vĩnh viễn toàn bộ tin nhắn và file đính kèm trong cuộc trò chuyện này cho cả bạn và người kia.",
            ConversationClearScope.EVERYONE.description,
        )
    }
}
