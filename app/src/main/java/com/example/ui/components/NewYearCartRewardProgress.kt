package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale

internal data class CartRewardProgress(
    val subtotal: Long,
    val thresholds: List<Int>,
    val reached: Int,
    val nextThreshold: Int?,
    val remaining: Long,
    val fraction: Float
)

/** Display-only estimate. This is not reward eligibility or a claim decision. */
internal fun calculateCartRewardProgress(subtotal: Long, thresholds: List<Int>): CartRewardProgress? {
    if (thresholds.size != 4 || thresholds.any { it !in 1..10000000 } ||
        thresholds.zipWithNext().any { (a, b) -> a >= b }) return null
    val amount = subtotal.coerceAtLeast(0L)
    val reached = thresholds.count { amount >= it.toLong() }
    val next = thresholds.getOrNull(reached)
    return CartRewardProgress(
        amount, thresholds.toList(), reached, next,
        next?.let { it.toLong() - amount } ?: 0L,
        (amount.toDouble() / thresholds.last()).coerceIn(0.0, 1.0).toFloat()
    )
}

private fun rewardAmount(value: Long): String =
    "₹" + NumberFormat.getIntegerInstance(Locale("en", "IN")).format(value)

/** Unpublished campaign preview; does not award, unlock or advertise real prizes. */
@Composable
internal fun NewYearCartRewardProgress(
    subtotal: Long,
    thresholds: List<Int>,
    modifier: Modifier = Modifier
) {
    val progress = calculateCartRewardProgress(subtotal, thresholds)
    val animatedFraction by animateFloatAsState(
        targetValue = progress?.fraction ?: 0f,
        label = "reward_progress_preview"
    )
    Card(modifier.fillMaxWidth().testTag("new_year_cart_reward_progress"),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF12223B), contentColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("SK NEW YEAR MEGA REWARD 2027", color = Color(0xFFFFD36A), fontWeight = FontWeight.Bold)
            Text("PREVIEW ONLY • No rewards unlocked")
            if (progress == null) {
                Text("Enter four valid increasing reward thresholds.")
            } else {
                Text("Cart subtotal: " + rewardAmount(progress.subtotal))
                Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF43526A))) {
                    Box(Modifier.fillMaxWidth(animatedFraction.coerceIn(0f, 1f)).fillMaxHeight()
                        .background(Color(0xFFFFD36A)))
                }
                Text(if (progress.nextThreshold == null) "All four amount milestones reached"
                    else rewardAmount(progress.remaining) + " to the next amount milestone",
                    color = Color(0xFFFFD36A), fontWeight = FontWeight.SemiBold)
                Text("${progress.reached}/4 amount milestones reached")
                progress.thresholds.forEachIndexed { i, amount ->
                    val reached = i < progress.reached
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Level ${i + 1} • " + rewardAmount(amount.toLong()), Modifier.weight(1f))
                        Text(if (reached) "Amount reached" else "Not reached",
                            color = if (reached) Color(0xFF9FE4BB) else Color(0xFFCCD5E3))
                    }
                }
                Text("Cart amounts are estimates. No spin, gift or discount is awarded by this preview.")
            }
        }
    }
}
