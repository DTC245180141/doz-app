package com.soullink.android.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private val VerifiedSkyStarColor = Color(0xFF38BDF8)

/**
 * Sky-blue star verification icon shown next to CCCD-verified users.
 */
@Composable
fun VerifiedRealUserBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val label = "Người dùng thực"
    Icon(
        imageVector = Icons.Rounded.Star,
        contentDescription = label,
        tint = VerifiedSkyStarColor,
        modifier = modifier
            .size(if (compact) 15.dp else 18.dp)
            .semantics { contentDescription = label },
    )
}
