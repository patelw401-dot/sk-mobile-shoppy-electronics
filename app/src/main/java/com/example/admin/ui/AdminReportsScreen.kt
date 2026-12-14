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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.viewmodel.AdminUiState
import com.example.admin.model.SalesAccounting
import com.example.admin.model.SalesAccounting.money
import com.example.ui.theme.LightInputBorder
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.LightTextSecondary
import com.example.ui.theme.ShopPrimaryBlue

@Composable
fun AdminReportsScreen(
    uiState: AdminUiState,
    onFilterChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filters = listOf("Today", "7 Days", "30 Days", "All Time")
    val report = SalesAccounting.report(uiState.orders, uiState.repairs, uiState.sellRequests, uiState.selectedReportFilter)
    val unavailable = uiState.ordersSyncError != null
    val gateway = SalesAccounting.gatewayTotals(uiState.orders, uiState.selectedReportFilter)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF1F5F9))
            .testTag("admin_reports_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(text = "Sales & Operations Reports", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    Text(text = "Financial performance & repair metrics for SK Mobile Udgir", fontSize = 11.sp, color = LightTextSecondary)

                    Spacer(modifier = Modifier.height(10.dp))

                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filters.size) { index ->
                            val filter = filters[index]
                            val isSelected = filter == uiState.selectedReportFilter
                            FilterChip(
                                selected = isSelected,
                                onClick = { onFilterChange(filter) },
                                label = { Text(filter, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ShopPrimaryBlue,
                                    selectedLabelColor = Color.White,
                                    containerColor = Color(0xFFF1F5F9),
                                    labelColor = LightTextPrimary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = LightInputBorder,
                                    selectedBorderColor = ShopPrimaryBlue
                                )
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(text = "Revenue Summary (${uiState.selectedReportFilter})", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    Spacer(modifier = Modifier.height(12.dp))

                    if (unavailable) Text("Orders unavailable. Refresh from Orders.", color = Color(0xFFB91C1C))
                    ReportMetricRow(label = "Verified cash / on-delivery receipts", value = if (unavailable) "Unavailable" else money(report.received), isBold = true)
                    ReportMetricRow(label = "Razorpay captured (not bank settlement)", value = if (unavailable) "Unavailable" else com.example.admin.model.PurchaseProfit.money(gateway.capturedPaise))
                    ReportMetricRow(label = "Processed refunds on those captures", value = if (unavailable) "Unavailable" else com.example.admin.model.PurchaseProfit.money(gateway.refundedPaise))
                    ReportMetricRow(label = "Refund / cancellation unresolved", value = if (unavailable) "Unavailable" else com.example.admin.model.PurchaseProfit.money(gateway.unresolvedPaise))
                    ReportMetricRow(label = "Delivered order value", value = money(report.delivered))
                    ReportMetricRow(label = "Delivered, payment pending", value = money(report.outstanding))
                    ReportMetricRow(label = "Legacy / unverified payments", value = money(report.unverified))
                    ReportMetricRow(label = "Cancelled order value", value = money(report.cancelled))
                    ReportMetricRow(label = "Orders without recorded date", value = report.undated.toString())
                    ReportMetricRow(label = "Audited Net Profit", value = "Not recorded")
                    Text("Expense Management & Repair Accounting below shows recorded all-time margin and costs, not audited net profit.", color = LightTextSecondary, fontSize = 11.sp)
                    Text("Receipts and gateway capture cohorts use payment date; order values use creation date (IST). Captured funds are not confirmed bank deposits. Refund totals refer to the selected capture cohort, not refund date. Gross profit requires recorded actual purchase cost.", fontSize = 11.sp, color = LightTextSecondary)
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = Color(0xFFF1F5F9))
                    Text("Operations Volume", fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    ReportMetricRow(label = "Total customer orders", value = report.orders.toString())
                    ReportMetricRow(label = "Delivered repair bookings", value = report.repairs.toString())
                    ReportMetricRow(label = "Old phone trades", value = report.trades.toString())
                }
            }
        }
        item { AdminPurchaseCostPanel(uiState) }
    }
}

@Composable
private fun ReportMetricRow(
    label: String,
    value: String,
    isBold: Boolean = false,
    isHighlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = if (isBold) Color(0xFF0F172A) else Color(0xFF475569),
            fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            fontSize = if (isHighlight || isBold) 14.sp else 13.sp,
            fontWeight = if (isHighlight || isBold) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (isHighlight) Color(0xFF166534) else if (isBold) ShopPrimaryBlue else Color(0xFF0F172A)
        )
    }
}
