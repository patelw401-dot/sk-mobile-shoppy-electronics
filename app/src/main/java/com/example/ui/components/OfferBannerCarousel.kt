package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.firebase.OfferBannerStore
import com.example.model.OfferBanner
import com.example.model.OfferAction
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.admin.model.CategoryRecord
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun OfferBannerCarousel(
    products: List<Product>,
    categories: List<CategoryRecord>,
    onProduct: (Product) -> Unit,
    onCategory: (ProductCategory) -> Unit,
    onCategoryRecord: ((CategoryRecord) -> Unit)?,
    onRepair: () -> Unit
) {
    val context = LocalContext.current
    val store = remember(context) { OfferBannerStore(context.applicationContext) }
    val engagement = remember(context) { com.example.data.firebase.OfferEngagement(context) }
    val scope = rememberCoroutineScope()
    val uid = engagement.currentUid()
    var alerts by remember(uid) { mutableStateOf(uid?.let(engagement::alertsEnabled) ?: false) }
    var banners by remember { mutableStateOf(emptyList<OfferBanner>()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var index by remember { mutableStateOf(0) }
    var selectedProducts by remember { mutableStateOf<List<Product>?>(null) }
    var fullOffer by remember { mutableStateOf<OfferBanner?>(null) }
    DisposableEffect(store) {
        val registration = runCatching { store.listen({ banners = it }, { banners = emptyList() }) }.getOrNull()
        onDispose { registration?.remove() }
    }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val eligible = banners.filter { b ->
        b.isVisible(now) && (!b.hideWhenOutOfStock || b.action !in listOf(OfferAction.PRODUCT, OfferAction.PRODUCTS) ||
            products.any { it.id in b.productIds && it.active && it.inStock && it.stock > 0 })
    }.sortedWith(compareByDescending<OfferBanner> { it.priority }.thenBy { it.id })
    val ids = eligible.map { it.id }
    LaunchedEffect(ids) {
        index = 0
        while (eligible.size > 1) { delay(5000); index = (index + 1) % eligible.size }
    }
    LaunchedEffect(eligible, fullOffer, selectedProducts) {
        if (fullOffer != null && eligible.none { it.id == fullOffer?.id && it.fullScreen }) {
            fullOffer = null
        } else if (fullOffer == null && selectedProducts == null) {
            eligible.firstOrNull { it.fullScreen && OfferPopupSession.claim(it.id) }?.let {
                fullOffer = it
            }
        }
    }
    fun openUrl(url: String) {
        try {
            val uri = Uri.parse(url)
            require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank())
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) { Toast.makeText(context, "Unable to open offer", Toast.LENGTH_SHORT).show() }
    }
    LaunchedEffect(ids, uid, alerts) {
        if (alerts && uid != null) eligible.filter { it.notifyCustomers }.forEach { b -> runCatching { engagement.alert(b) } }
    }
    fun open(b: OfferBanner) {
        if (!b.isVisible(System.currentTimeMillis())) return
        OfferPopupSession.claim(b.id)
        if (b.action != OfferAction.NONE) scope.launch { runCatching { engagement.record(b, "clicks") } }
        when (b.action) {
            OfferAction.NONE -> Unit
            OfferAction.PRODUCT, OfferAction.PRODUCTS -> {
                val matches = products.filter { it.active && it.id in b.productIds }
                if (matches.isEmpty()) Toast.makeText(context, "Offer products unavailable", Toast.LENGTH_SHORT).show()
                else if (matches.size == 1) onProduct(matches.first())
                else selectedProducts = matches
            }
            OfferAction.CATEGORY -> {
                val category = categories.firstOrNull { it.slug == b.target && it.isActive }
                if (category != null && onCategoryRecord != null) onCategoryRecord(category)
                else onCategory(category?.category ?: ProductCategory.fromSlug(b.target))
            }
            OfferAction.EXTERNAL -> openUrl(b.target)
            OfferAction.WHATSAPP -> openUrl("https://wa.me/" + b.target)
            OfferAction.REPAIR -> onRepair()
        }
    }
    if (eligible.isNotEmpty()) {
        val banner = eligible[index.coerceIn(0, eligible.lastIndex)]
        LaunchedEffect(banner.id, uid) { runCatching { engagement.record(banner, "views") } }
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            if (uid != null) Row { Checkbox(alerts, onCheckedChange = { alerts = it; engagement.setAlerts(uid, it) }); Text("Offer alerts in app", Modifier.padding(top = 12.dp)) }
            OfferImage(banner, now) { open(banner) }
            if (eligible.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = { index = (index + eligible.size - 1) % eligible.size }) { Text("‹") }
                Text(" ${index.coerceIn(0, eligible.lastIndex) + 1} / ${eligible.size} ", Modifier.padding(top = 14.dp))
                TextButton(onClick = { index = (index + 1) % eligible.size }) { Text("›") }
            }
        }
    }
    fullOffer?.takeIf { it.isVisible(now) }?.let { banner ->
        AlertDialog(onDismissRequest = { fullOffer = null }, title = { Text(banner.title) },
            text = { OfferImage(banner, now) { fullOffer = null; open(banner) } },
            confirmButton = { TextButton(onClick = { fullOffer = null; open(banner) }) { Text("View offer") } },
            dismissButton = { TextButton(onClick = { fullOffer = null }) { Text("Close") } })
    }
    selectedProducts?.let { matches ->
        AlertDialog(onDismissRequest = { selectedProducts = null }, title = { Text("Offer products") },
            text = { LazyColumn(Modifier.heightIn(max = 350.dp)) {
                items(matches, key = { it.id }) { p ->
                    TextButton(onClick = { selectedProducts = null; onProduct(p) }) { Text(p.name + " • ₹" + p.price) }
                }
            } }, confirmButton = { TextButton(onClick = { selectedProducts = null }) { Text("Close") } })
    }
}

@Composable
private fun OfferImage(banner: OfferBanner, now: Long, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(enabled = banner.action != OfferAction.NONE, onClick = onClick)) {
        OfferBannerPhoto(source = banner.imageUrl, contentDescription = banner.title,
            modifier = Modifier.fillMaxWidth().height(180.dp), contentScale = ContentScale.Fit)
        Column(Modifier.padding(10.dp)) {
            Text(banner.title, style = MaterialTheme.typography.titleMedium)
            if (banner.couponCode.isNotBlank()) Text("Offer code: " + banner.couponCode + if (banner.couponPercent > 0) " • ${banner.couponPercent}% off linked products" else "")
            if (banner.countdown && banner.endsAt > now) {
                val seconds = (banner.endsAt - now) / 1000
                Text("Ends in " + (seconds / 3600) + "h " + (seconds % 3600 / 60) + "m " + (seconds % 60) + "s")
            }
            if (banner.action != OfferAction.NONE) Text("View offer →")
        }
    }
}


/** Shared banner renderer supports legacy HTTPS images and bounded Firestore photo references. */
@Composable
fun OfferBannerPhoto(source: String, contentDescription: String?, modifier: Modifier = Modifier,
                     contentScale: ContentScale = ContentScale.Fit) {
    val context = LocalContext.current
    val store = remember(context) { OfferBannerStore(context.applicationContext) }
    val data by produceState<String?>(null, source, store) {
        value = null
        value = try {
            store.loadPhoto(source)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ""
        }
    }
    val photo = data
    when {
        photo == null -> Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        }
        photo.isBlank() -> Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text("Banner photo unavailable")
        }
        else -> AsyncImage(model = rememberImageModel(photo), contentDescription = contentDescription,
            modifier = modifier, contentScale = contentScale)
    }
}
