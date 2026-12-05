package com.example.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.model.PaymentRecord
import com.example.ui.components.formatInr
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.ShopPrimaryBlue

@Composable
fun AdminPaymentsScreen(
    payments: List<PaymentRecord>,
    modifier: Modifier = Modifier,
    recordingPaymentId: String? = null,
    onRecordPayment: (String) -> Unit = {},
    syncError: String? = null
) {
    var confirm by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<PaymentRecord?>(null) }
    confirm?.let { pay ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Confirm actual payment received") },
            text = { Text("Confirm only after collecting ${formatInr(pay.amount)} for this delivered order.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { confirm = null; onRecordPayment(pay.orderId) }) { Text("Confirm Received") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF1F5F9))
            .testTag("admin_payments_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(text = "Payment Transactions (${payments.size})", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    Text(text = "Recorded order payments and pending collection", fontSize = 11.sp, color = Color(0xFF64748B))
                }
            }
        }

        if (syncError != null) item { Text(syncError, color = Color(0xFFB91C1C)) }
        if (payments.isEmpty() && syncError == null) item { Text("No order payments recorded.") }
        items(payments, key = { it.orderId }) { pay ->
            Card(
                modifier = Modifier.fillMaxWidth().testTag("payment_row_${pay.paymentId}"),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pay.paymentId,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = ShopPrimaryBlue,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Order: ${pay.orderId} • ${pay.date}",
                                fontSize = 11.sp,
                                color = Color(0xFF64748B),
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Payment Status Badge
                            Surface(
                                color = when (pay.status) {
                                    "Successful", "Paid" -> Color(0xFFDCFCE7)
                                    "Pending" -> Color(0xFFFEF3C7)
                                    "Refunded" -> Color(0xFFE0E7FF)
                                    "Cancelled" -> Color(0xFFF1F5F9)
                                    else -> Color(0xFFFEE2E2)
                                },
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = pay.status,
                                    color = when (pay.status) {
                                        "Successful", "Paid" -> Color(0xFF166534)
                                        "Pending" -> Color(0xFF92400E)
                                        "Refunded" -> Color(0xFF3730A3)
                                        "Cancelled" -> Color(0xFF475569)
                                        else -> Color(0xFF991B1B)
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }

                            // Bank Settlement Status Badge
                            Surface(
                                color = when (pay.settlementStatus) {
                                    "Settled to Bank" -> Color(0xFFDBEAFE)
                                    "Pending Settlement" -> Color(0xFFF3E8FF)
                                    "Reversed" -> Color(0xFFFEE2E2)
                                    else -> Color(0xFFF1F5F9)
                                },
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = pay.settlementStatus,
                                    color = when (pay.settlementStatus) {
                                        "Settled to Bank" -> Color(0xFF1E40AF)
                                        "Pending Settlement" -> Color(0xFF6B21A8)
                                        "Reversed" -> Color(0xFF991B1B)
                                        else -> Color(0xFF475569)
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Customer: ${pay.customerName} (${pay.method})", fontSize = 12.sp, color = Color(0xFF334155))
                            if (pay.transactionRef.isNotBlank()) {
                                Text(text = "Gateway Ref: ${pay.transactionRef}", fontSize = 10.sp, color = Color(0xFF64748B))
                            }
                        }
                        Text(text = formatInr(pay.amount), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0F172A))
                    }
                    if (pay.canRecord) {
                        androidx.compose.material3.TextButton(onClick = { confirm = pay }, enabled = recordingPaymentId == null && syncError == null) {
                            Text(if (recordingPaymentId == pay.orderId) "Saving..." else "Mark Payment Received")
                        }
                    }
                }
            }
        }
    }
}
