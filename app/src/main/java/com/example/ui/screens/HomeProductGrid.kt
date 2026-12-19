package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.HomeSectionSetting
import com.example.model.Product
import com.example.ui.components.ProductVisualBox
import com.example.ui.components.formatInr
import com.example.ui.theme.BlackBackground
import com.example.ui.theme.BlackSurface
import com.example.ui.theme.GoldBorder
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.LightBlueAccentOnDark
import com.example.ui.theme.ShopSuccessGreen
import com.example.ui.theme.TextMain

internal typealias HomeShelf = Pair<HomeSectionSetting, List<Product>>
private const val COLUMNS = 2
private const val ROWS = 4

// Give each published preview priority before using more of its eligible matches.
// A product in both budget ranges still occupies just one slot in the mixed grid.
internal fun homeGridProducts(sections: List<HomeShelf>): List<Product> {
    val previews = sections.asSequence().flatMap { (setting, matches) -> matches.take(setting.limit) }
    val remaining = sections.asSequence().flatMap { (setting, matches) -> matches.asSequence().drop(setting.limit) }
    return (previews + remaining).distinctBy { it.id }.take(COLUMNS * ROWS).toList()
}

@Composable
internal fun HomeFeed(
    sections: List<HomeShelf>,
    onOpen: (Product) -> Unit,
    onCart: (Product) -> Unit,
    onBuy: (Product) -> Unit,
    onSeeAll: (HomeShelf?) -> Unit,
    modifier: Modifier = Modifier,
    moreContent: LazyListScope.() -> Unit
) {
    var filterId by remember { mutableStateOf<String?>(null) }
    val selected = sections.firstOrNull { it.first.id == filterId }
    val products = remember(sections, selected) {
        selected?.let { (setting, matches) -> matches.take(minOf(setting.limit, COLUMNS * ROWS)) }
            ?: homeGridProducts(sections)
    }
    BoxWithConstraints(modifier.fillMaxSize().background(BlackBackground)) {
        // Size against the expanded header. Keep rows steady as it collapses on scroll.
        val viewport = remember(maxWidth, LocalConfiguration.current.screenHeightDp) { maxHeight }
        val filters = 48.dp
        val gap = 6.dp
        val minRow = 56.dp + with(LocalDensity.current) { 44.sp.toDp() }
        val rowHeight = ((viewport - filters) / ROWS - gap).coerceIn(minRow, maxOf(minRow, 164.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("home_screen_list"),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Keep the same first key while the published settings load.
            item(key = "home_product_grid") {
                if (products.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                        Row(Modifier.fillMaxWidth().height(filters), verticalAlignment = Alignment.CenterVertically) {
                            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item(key = "all") {
                                    SectionChip("All", selected == null) { filterId = null }
                                }
                                items(sections, key = { it.first.id }) { (setting, _) ->
                                    SectionChip(setting.title, selected?.first?.id == setting.id) { filterId = setting.id }
                                }
                            }
                            TextButton(onClick = { onSeeAll(selected) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("See All", color = LightBlueAccentOnDark, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        products.chunked(COLUMNS).forEach { row ->
                            Row(
                                Modifier.fillMaxWidth().height(rowHeight),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                row.forEach { product ->
                                    HomeCompactProductCard(
                                        product, Modifier.weight(1f).fillMaxHeight(),
                                        onOpen = { onOpen(product) },
                                        onCart = { onCart(product) },
                                        onBuy = { onBuy(product) }
                                    )
                                }
                                if (row.size < COLUMNS) Spacer(Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(gap))
                        }
                    }
                }
            }
            moreContent()
        }
    }
}

@Composable
private fun SectionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = BlackSurface, labelColor = TextMain,
            selectedContainerColor = GoldPrimary, selectedLabelColor = Color.Black
        )
    )
}

@Composable
private fun HomeCompactProductCard(
    product: Product,
    modifier: Modifier,
    onOpen: () -> Unit,
    onCart: () -> Unit,
    onBuy: () -> Unit
) {
    Card(
        modifier = modifier.testTag("home_product_" + product.id).clickable(onClick = onOpen),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = BlackSurface),
        border = BorderStroke(1.dp, GoldBorder.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProductVisualBox(product, Modifier.fillMaxWidth(0.36f).fillMaxHeight(), compact = true)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(product.name, fontSize = 12.sp, lineHeight = 14.sp, color = TextMain,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatInr(product.price), color = GoldPrimary, fontWeight = FontWeight.Bold,
                        fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1)
                    if (product.discountPercent > 0) {
                        Text(" -${product.discountPercent}%", color = ShopSuccessGreen,
                            fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onCart, modifier = Modifier.weight(1f).testTag("home_cart_" + product.id),
                contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.textButtonColors(containerColor = LightBlueAccentOnDark.copy(alpha = 0.12f))
            ) {
                Text("+ Cart", color = LightBlueAccentOnDark, fontSize = 12.sp, maxLines = 1)
            }
            Button(
                onClick = onBuy, modifier = Modifier.weight(1f).testTag("home_buy_" + product.id),
                contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary)
            ) {
                Text("Buy", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}
