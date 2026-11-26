package com.soullink.android.ui.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageDeliveryStatusTest {

    @Test
    fun mapsWireStatusesAndVietnameseLabelsAccurately() {
        assertEquals(MessageDeliveryStatus.SENDING, MessageDeliveryStatus.fromWire("SENDING"))
        assertEquals(MessageDeliveryStatus.SENDING, MessageDeliveryStatus.fromWire("pending"))
        assertEquals(MessageDeliveryStatus.SENT, MessageDeliveryStatus.fromWire("SENT"))
        assertEquals(MessageDeliveryStatus.SENT, MessageDeliveryStatus.fromWire(null))
        assertEquals(MessageDeliveryStatus.DELIVERED, MessageDeliveryStatus.fromWire("delivered"))
        assertEquals(MessageDeliveryStatus.READ, MessageDeliveryStatus.fromWire("READ"))
        assertEquals(MessageDeliveryStatus.READ, MessageDeliveryStatus.fromWire("seen"))

        assertEquals("Đang gửi", MessageDeliveryStatus.SENDING.labelVi)
        assertEquals("Đã gửi", MessageDeliveryStatus.SENT.labelVi)
        assertEquals("Đã gửi", MessageDeliveryStatus.DELIVERED.labelVi)
        assertEquals("Đã xem", MessageDeliveryStatus.READ.labelVi)
    }
}
