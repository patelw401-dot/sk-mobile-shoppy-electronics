package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.CartItem
import com.example.model.CartStock
import com.example.model.Product
import com.example.ui.components.ProductVisualBox
import com.example.ui.components.formatInr
import androidx.compose.foundation.BorderStroke
import com.example.ui.theme.LightBlueBg
import com.example.ui.theme.LightBlueText
import com.example.ui.theme.LightGreenBg
import com.example.ui.theme.LightGreenText
import com.example.ui.theme.BlackBorder
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextMain
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ShopSuccessGreen
import com.example.ui.theme.BlackBackground
import com.example.ui.theme.BlackSurface
import com.example.ui.theme.BlackSurfaceSecondary

@Composable
fun CartScreen(
    cartItems: List<CartItem>,
    subtotal: Int,
    total: Int,
    totalSavings: Int,
    deliveryFee: Int,
    onIncreaseQuantity: (String) -> Unit,
    onDecreaseQuantity: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onContinueShopping: () -> Unit,
    onProceedToCheckout: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    rewardPreviewThresholds: List<Int>? = null,
    catalogue: List<Product> = cartItems.map { it.product },
    onRefreshStock: (() -> Unit)? = null
) {
    val inventory = androidx.compose.runtime.remember(cartItems, catalogue) { CartStock(cartItems, catalogue) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BlackBackground)
            .testTag("cart_screen")
    ) {
        // Top App Bar
        Surface(
            color = BlackSurface,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextMain
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "My Shopping Cart (${cartItems.sumOf { it.quantity }})",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
            }
        }

        if (cartItems.isEmpty()) {
            // Empty Cart State
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(LightBlueBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.ShoppingCart,
                            contentDescription = "Empty Cart",
                            tint = LightBlueText,
                            modifier = Modifier.size(42.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Your Cart is Empty",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextMain
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "Looks like you haven't added any mobiles or accessories yet.",
                        fontSize = 13.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    Button(
                        onClick = onContinueShopping,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GoldPrimary,
                            contentColor = Color.Black
                        ),
                        modifier = Modifier.testTag("empty_cart_shop_btn")
                    ) {
                        Text("Explore Deals & Mobiles", fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }
        } else {
            // Cart Items & Price Breakdown List
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(8.dp)
            ) {
                // Preview only. Existing customer callers omit this parameter, keeping the campaign hidden.
                rewardPreviewThresholds?.let { thresholds ->
                    item {
                        com.example.ui.components.NewYearCartRewardProgress(
                            subtotal = subtotal.toLong(), thresholds = thresholds
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                }
                // Free delivery banner
                item {
                    Surface(
                        color = Color(0xFFF0FDF4),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeliveryDining,
                                contentDescription = "Delivery",
                                tint = ShopSuccessGreen,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Free delivery in Udgir on all orders",
                                fontSize = 12.sp,
                                color = Color(0xFF166534),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(7.dp))
                }

                // Item Cards
                items(cartItems) { item ->
                    val stock = inventory.status(item.product.id)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .testTag("cart_item_card_${item.product.id}"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = BlackSurface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                ProductVisualBox(
                                    product = item.product,
                                    modifier = Modifier
                                        .size(80.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.product.brand.uppercase(),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = GoldPrimary
                                    )
                                    Text(
                                        text = item.product.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextMain,
                                        maxLines = 2
                                    )

                                    Spacer(modifier = Modifier.height(6.dp))

                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(
                                            text = formatInr(item.product.price),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            color = TextMain
                                        )

                                        if (item.product.originalPrice > item.product.price) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = formatInr(item.product.originalPrice),
                                                fontSize = 11.sp,
                                                color = TextSecondary,
                                                textDecoration = TextDecoration.LineThrough
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = BlackBorder)
                            Spacer(modifier = Modifier.height(8.dp))

                            if (!stock.canIncrease) {
                                Text(
                                    text = stock.limitMessage,
                                    color = if (stock.problem == null) GoldPrimary else Color(0xFFFF9999),
                                    fontSize = 12.sp,
                                    modifier = Modifier.testTag("cart_stock_" + item.product.id)
                                )
                                if (stock.problem != null && onRefreshStock != null) {
                                    androidx.compose.material3.TextButton(onClick = onRefreshStock) {
                                        Text("Refresh stock", color = GoldPrimary)
                                    }
                                }
                            }

                            // Controls Row: Quantity Increment/Decrement and Remove
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { onRemoveItem(item.product.id) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "Remove",
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Remove",
                                        fontSize = 12.sp,
                                        color = Color(0xFFEF4444),
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                // Quantity Controls
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .background(BlackSurfaceSecondary, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    IconButton(
                                        onClick = { onDecreaseQuantity(item.product.id) },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Remove,
                                            contentDescription = "Decrease",
                                            tint = TextMain,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }

                                    Text(
                                        text = "${item.quantity}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = TextMain,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    )

                                    IconButton(
                                        onClick = { onIncreaseQuantity(item.product.id) },
                                        enabled = stock.canIncrease,
                                        modifier = Modifier.size(28.dp).testTag("cart_plus_" + item.product.id)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = "Increase",
                                            tint = if (stock.canIncrease) TextMain else TextMain.copy(alpha = 0.35f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Price Breakdown Card
                item {
                    Spacer(modifier = Modifier.height(7.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = BlackSurface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Price Details",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextMain
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            PriceSummaryRow(label = "Price (${cartItems.sumOf { it.quantity }} items)", value = formatInr(subtotal))
                            PriceSummaryRow(label = "Product Discount", value = "- ${formatInr(totalSavings)}", valueColor = LightGreenText)
                            PriceSummaryRow(
                                label = "Delivery Fee",
                                value = if (deliveryFee == 0) "FREE" else formatInr(deliveryFee),
                                valueColor = if (deliveryFee == 0) LightGreenText else TextMain
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = BlackBorder)
                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Payable Amount",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextMain
                                )
                                Text(
                                    text = formatInr(total + deliveryFee),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = GoldPrimary
                                )
                            }

                            if (totalSavings > 0) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Surface(
                                    color = LightGreenBg,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "You will save ${formatInr(totalSavings)} on this order!",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = LightGreenText,
                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Sticky Checkout Bar
            Surface(
                color = BlackSurface,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = formatInr(total + deliveryFee),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TextMain
                        )
                        Text(
                            text = "Free Udgir Delivery",
                            fontSize = 11.sp,
                            color = LightGreenText,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onProceedToCheckout,
                            enabled = inventory.canCheckout,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldPrimary,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("checkout_proceed_btn")
                        ) {
                            Text("Buy Now", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PriceSummaryRow(
    label: String,
    value: String,
    valueColor: Color = TextMain
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 13.sp, color = TextSecondary)
        Text(text = value, fontSize = 13.sp, color = valueColor, fontWeight = FontWeight.SemiBold)
    }
}
