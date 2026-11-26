package com.soullink.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class UserProfileRelationTest {

    @Test
    fun resolvesRelationStatusVariantsAndPendingDirections() {
        assertEquals(
            ProfileFriendActionState.SELF,
            ProfileFriendActionState.resolve("SELF", null),
        )
        assertEquals(
            ProfileFriendActionState.PARTNER,
            ProfileFriendActionState.resolve("partner", null),
        )
        assertEquals(
            ProfileFriendActionState.FRIEND,
            ProfileFriendActionState.resolve("FRIEND", null),
        )
        assertEquals(
            ProfileFriendActionState.PENDING_SENT,
            ProfileFriendActionState.resolve("PENDING", "PENDING_SENT"),
        )
        assertEquals(
            ProfileFriendActionState.PENDING_RECEIVED,
            ProfileFriendActionState.resolve("PENDING", "PENDING_RECEIVED"),
        )
        assertEquals(
            ProfileFriendActionState.NONE,
            ProfileFriendActionState.resolve("NONE", null),
        )
        assertEquals(
            ProfileFriendActionState.NONE,
            ProfileFriendActionState.resolve(null, null),
        )
    }
}
