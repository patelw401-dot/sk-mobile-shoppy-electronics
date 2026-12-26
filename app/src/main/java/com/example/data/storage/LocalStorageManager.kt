package com.example.data.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.admin.model.CategoryRecord
import com.example.admin.model.CustomerRecord
import com.example.admin.model.ShopSettings
import com.example.model.AppNotification
import com.example.model.CartItem
import com.example.model.CustomerReview
import com.example.model.MockData
import com.example.model.NotificationType
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.model.ReelItem
import com.example.model.RepairBooking
import com.example.model.RepairService
import com.example.model.SellRequest
import com.example.model.ShopOrder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local storage manager providing persistent client-side storage for demo orders,
 * repair bookings, sell requests, cart items, and product catalog updates.
 * Safely falls back to in-memory cache if Android Context is unavailable.
 */
class LocalStorageManager(private val context: Context? = null) {

    private val prefs: SharedPreferences? by lazy {
        try {
            context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to initialize SharedPreferences, falling back to memory: ${e.message}")
            null
        }
    }

    // In-memory fallbacks / caches
    private var cachedProducts: MutableList<Product>? = null
    private var cachedOrders: MutableList<ShopOrder>? = null
    private var cachedRepairs: MutableList<RepairBooking>? = null
    private var cachedSellRequests: MutableList<SellRequest>? = null
    // Never attribute an old, device-wide key_cart to the next person signing in.
    private fun cartKey(owner: String?) = if (owner == null) "cart_v2_guest" else "cart_v2_uid:$owner"
    private var cachedCart: Pair<String, List<CartItem>>? = null
    private var cachedSettings: ShopSettings? = null
    private var cachedReels: MutableList<ReelItem>? = null
    private var cachedRepairServices: MutableList<RepairService>? = null

    // ==========================================
    // PRODUCTS
    // ==========================================
    @Synchronized
    fun loadProducts(): List<Product> {
        cachedProducts?.let { return it.toList() }

        val jsonString = prefs?.getString(KEY_PRODUCTS, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<Product>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(jsonToProduct(obj))
                }
                if (list.isNotEmpty()) {
                    cachedProducts = list
                    return list
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing products: ${e.message}")
            }
        }

        // Initialize with MockData products
        val defaults = MockData.products.toMutableList()
        cachedProducts = defaults
        saveProducts(defaults)
        return defaults
    }

    @Synchronized
    fun saveProducts(products: List<Product>): Boolean {
        cachedProducts = products.toMutableList()
        return try {
            val array = JSONArray()
            for (p in products) {
                array.put(productToJson(p))
            }
            prefs?.edit()?.putString(KEY_PRODUCTS, array.toString())?.apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving products to local storage: ${e.message}")
            false
        }
    }

    // Separate from legacy/demo products. A confirmed empty list is valid.
    data class ConfirmedCatalogue(val products: List<Product>, val syncedAt: Long)

    @Synchronized
    fun loadConfirmedCatalogue(scope: String): ConfirmedCatalogue? {
        return try {
            val raw = prefs?.getString("confirmed_catalogue_v1_$scope", null) ?: return null
            val root = JSONObject(raw)
            val timestamp = root.getLong("syncedAt")
            require(timestamp > 0)
            val array = root.getJSONArray("products")
            val products = (0 until array.length()).map { jsonToProduct(array.getJSONObject(it)) }
            require(products.map { it.id }.toSet().size == products.size)
            ConfirmedCatalogue(products, timestamp)
        } catch (e: Exception) {
            Log.w(TAG, "Ignoring invalid saved catalogue", e)
            null
        }
    }

    @Synchronized
    fun saveConfirmedCatalogue(scope: String, products: List<Product>, syncedAt: Long): Boolean {
        return try {
            require(syncedAt > 0 && products.map { it.id }.toSet().size == products.size)
            val array = JSONArray()
            products.forEach { array.put(productToJson(it)) }
            val root = JSONObject().put("syncedAt", syncedAt).put("products", array)
            prefs?.edit()?.putString("confirmed_catalogue_v1_$scope", root.toString())?.commit() == true
        } catch (e: Exception) {
            Log.w(TAG, "Could not persist confirmed catalogue", e)
            false
        }
    }

    // ==========================================
    // ORDERS
    // ==========================================
    // Persist the retry ID before the request. Do not store the address or phone here.
    private fun attemptKey(scope: String, order: ShopOrder): String {
        val values = JSONArray().put(order.customerUid).put(order.customerName).put(order.mobileNumber)
            .put(order.address).put(order.city).put(order.state).put(order.pinCode)
            .put(order.deliveryOption).put(order.paymentMethod).put(order.couponCode)
        order.items.forEach { values.put(JSONArray().put(it.product.id).put(it.quantity).put(it.selectedColor)) }
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(values.toString().toByteArray())
        return "cod_attempt_" + scope + "_" + digest.joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    fun reserveOrderAttempt(scope: String, order: ShopOrder): String {
        val key = attemptKey(scope, order)
        prefs?.getString(key, null)?.let { return it }
        check(prefs?.edit()?.putString(key, order.orderId)?.commit() == true) { "Cannot retain order attempt." }
        return order.orderId
    }

    @Synchronized
    fun releaseOrderAttempt(scope: String, order: ShopOrder) {
        val key = attemptKey(scope, order)
        if (prefs?.getString(key, null) == order.orderId) prefs?.edit()?.remove(key)?.commit()
    }

    fun loadPendingOrderConfirmation(uid: String): ShopOrder? =
        prefs?.getString("pending_order_confirmation_$uid", null)?.let { saved ->
            val order = jsonToOrder(JSONObject(saved))
            order.copy(customerUid = uid, idempotencyKey = order.orderId,
                paymentGatewayRef = "COD-${order.orderId}", transactionStatus = "Pending",
                bankSettlementStatus = "Unsettled")
        }

    fun savePendingOrderConfirmation(uid: String, order: ShopOrder): Boolean =
        prefs?.edit()?.putString("pending_order_confirmation_$uid", orderToJson(order).toString())?.commit() == true

    fun clearPendingOrderConfirmation(uid: String) {
        prefs?.edit()?.remove("pending_order_confirmation_$uid")?.commit()
    }

    @Synchronized
    fun loadOrders(): List<ShopOrder> {
        cachedOrders?.let { return it.toList() }

        val jsonString = prefs?.getString(KEY_ORDERS, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<ShopOrder>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(jsonToOrder(obj))
                }
                cachedOrders = list
                return list
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing orders: ${e.message}")
            }
        }

        // Default initial seed orders
        val seed = defaultSeedOrders()
        cachedOrders = seed.toMutableList()
        saveOrders(seed)
        return seed
    }

    @Synchronized
    fun saveOrders(orders: List<ShopOrder>): Boolean {
        cachedOrders = orders.toMutableList()
        return try {
            val array = JSONArray()
            for (order in orders) {
                array.put(orderToJson(order))
            }
            prefs?.edit()?.putString(KEY_ORDERS, array.toString())?.apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving orders: ${e.message}")
            false
        }
    }

    // ==========================================
    // REPAIR BOOKINGS
    // ==========================================
    @Synchronized
    fun loadRepairBookings(): List<RepairBooking> {
        cachedRepairs?.let { return it.toList() }

        val jsonString = prefs?.getString(KEY_REPAIRS, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<RepairBooking>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(jsonToRepairBooking(obj))
                }
                cachedRepairs = list
                return list
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing repairs: ${e.message}")
            }
        }

        val seed = defaultSeedRepairs()
        cachedRepairs = seed.toMutableList()
        saveRepairBookings(seed)
        return seed
    }

    @Synchronized
    fun saveRepairBookings(repairs: List<RepairBooking>): Boolean {
        cachedRepairs = repairs.toMutableList()
        return try {
            val array = JSONArray()
            for (r in repairs) {
                array.put(repairBookingToJson(r))
            }
            prefs?.edit()?.putString(KEY_REPAIRS, array.toString())?.apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving repair bookings: ${e.message}")
            false
        }
    }

    // ==========================================
    // SELL REQUESTS (OLD PHONES)
    // ==========================================
    @Synchronized
    fun loadSellRequests(): List<SellRequest> {
        cachedSellRequests?.let { return it.toList() }

        val jsonString = prefs?.getString(KEY_SELL_REQUESTS, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<SellRequest>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(jsonToSellRequest(obj))
                }
                cachedSellRequests = list
                return list
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing sell requests: ${e.message}")
            }
        }

        val seed = defaultSeedSellRequests()
        cachedSellRequests = seed.toMutableList()
        saveSellRequests(seed)
        return seed
    }

    @Synchronized
    fun saveSellRequests(requests: List<SellRequest>): Boolean {
        cachedSellRequests = requests.toMutableList()
        return try {
            val array = JSONArray()
            for (req in requests) {
                array.put(sellRequestToJson(req))
            }
            prefs?.edit()?.putString(KEY_SELL_REQUESTS, array.toString())?.apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving sell requests: ${e.message}")
            false
        }
    }

    // ==========================================
    // CART
    // ==========================================
    @Synchronized
    fun loadCart(owner: String? = null): List<CartItem> {
        val key = cartKey(owner)
        cachedCart?.takeIf { it.first == key }?.let { return it.second.toList() }

        val jsonString = prefs?.getString(key, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<CartItem>()
                val allProducts = loadProducts().associateBy { it.id }
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val productId = obj.getString("productId")
                    val quantity = obj.optInt("quantity", 1)
                    val color = obj.optString("color", "Default")
                    val product = allProducts[productId] ?: jsonToProduct(obj.getJSONObject("product"))
                    list.add(CartItem(product, quantity, color))
                }
                cachedCart = key to list.toList()
                return list
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing cart: ${e.message}")
            }
        }
        return emptyList()
    }

    @Synchronized
    fun saveCart(cartItems: List<CartItem>, owner: String? = null): Boolean {
        val key = cartKey(owner)
        return try {
            val array = JSONArray()
            for (item in cartItems) {
                val obj = JSONObject()
                obj.put("productId", item.product.id)
                obj.put("quantity", item.quantity)
                obj.put("color", item.selectedColor)
                obj.put("product", productToJson(item.product))
                array.put(obj)
            }
            prefs?.edit()?.putString(key, array.toString())?.apply()
            cachedCart = key to cartItems.toList()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving cart: ${e.message}")
            false
        }
    }

    @Synchronized
    fun clearCart(owner: String? = null): Boolean {
        val key = cartKey(owner)
        return try {
            prefs?.edit()?.remove(key)?.apply()
            if (cachedCart?.first == key) cachedCart = null
            true
        } catch (e: Exception) {
            false
        }
    }

    // ==========================================
    // SETTINGS
    // ==========================================
    @Synchronized
    fun loadSettings(): ShopSettings {
        cachedSettings?.let { return it }

        val jsonString = prefs?.getString(KEY_SETTINGS, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val obj = JSONObject(jsonString)
                val def = ShopSettings()
                val servicesList = mutableListOf<String>()
                val servicesArr = obj.optJSONArray("services")
                if (servicesArr != null) {
                    for (i in 0 until servicesArr.length()) {
                        val item = servicesArr.optString(i, "").trim()
                        if (item.isNotBlank()) servicesList.add(item)
                    }
                }
                val s = ShopSettings(
                    shopName = obj.optString("shopName", def.shopName).ifBlank { def.shopName },
                    address = obj.optString("address", def.address).ifBlank { def.address },
                    pincode = obj.optString("pincode", def.pincode).ifBlank { def.pincode },
                    landmark = obj.optString("landmark", def.landmark),
                    phoneNumber = obj.optString("phoneNumber", def.phoneNumber).ifBlank { def.phoneNumber },
                    whatsappNumber = obj.optString("whatsappNumber", def.whatsappNumber).ifBlank { def.whatsappNumber },
                    email = obj.optString("email", def.email).ifBlank { def.email },
                    openingTime = obj.optString("openingTime", def.openingTime).ifBlank { def.openingTime },
                    closingTime = obj.optString("closingTime", def.closingTime).ifBlank { def.closingTime },
                    openingHours = obj.optString("openingHours", def.openingHours).ifBlank { def.openingHours },
                    services = if (servicesList.isNotEmpty()) servicesList else def.services,
                    googleMapsUrl = obj.optString("googleMapsUrl", def.googleMapsUrl).ifBlank { def.googleMapsUrl },
                    pickupAvailable = obj.optBoolean("pickupAvailable", true),
                    homeDeliveryAvailable = obj.optBoolean("homeDeliveryAvailable", true),
                    deliveryCharge = obj.optInt("deliveryCharge", 49),
                    freeDeliveryThreshold = obj.optInt("freeDeliveryThreshold", 499),
                    upiEnabled = obj.optBoolean("upiEnabled", true),
                    codEnabled = obj.optBoolean("codEnabled", true),
                    onlinePaymentEnabled = obj.optBoolean("onlinePaymentEnabled", true)
                )
                cachedSettings = s
                return s
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing settings: ${e.message}")
            }
        }
        val def = ShopSettings()
        cachedSettings = def
        return def
    }

    @Synchronized
    fun saveSettings(settings: ShopSettings): Boolean {
        cachedSettings = settings
        return try {
            val obj = JSONObject()
            obj.put("shopName", settings.shopName)
            obj.put("address", settings.address)
            obj.put("pincode", settings.pincode)
            obj.put("landmark", settings.landmark)
            obj.put("phoneNumber", settings.phoneNumber)
            obj.put("whatsappNumber", settings.whatsappNumber)
            obj.put("email", settings.email)
            obj.put("openingTime", settings.openingTime)
            obj.put("closingTime", settings.closingTime)
            obj.put("openingHours", settings.openingHours)
            obj.put("services", JSONArray(settings.services))
            obj.put("googleMapsUrl", settings.googleMapsUrl)
            obj.put("pickupAvailable", settings.pickupAvailable)
            obj.put("homeDeliveryAvailable", settings.homeDeliveryAvailable)
            obj.put("deliveryCharge", settings.deliveryCharge)
            obj.put("freeDeliveryThreshold", settings.freeDeliveryThreshold)
            obj.put("upiEnabled", settings.upiEnabled)
            obj.put("codEnabled", settings.codEnabled)
            obj.put("onlinePaymentEnabled", settings.onlinePaymentEnabled)
            prefs?.edit()?.putString(KEY_SETTINGS, obj.toString())?.apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving settings: ${e.message}")
            false
        }
    }

    // ==========================================
    // REPAIR SERVICES PRICING
    // ==========================================
    @Synchronized
    fun loadRepairServices(): List<RepairService> {
        cachedRepairServices?.let { return it.toList() }

        val jsonString = prefs?.getString(KEY_REPAIR_SERVICES, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val parsedList = mutableListOf<RepairService>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.optString("id")
                    if (id.isNotBlank()) {
                        val defaultSvc = MockData.repairServices.find { it.id == id }
                        val numPrice = obj.optInt("estimatedStartingPrice", defaultSvc?.estimatedStartingPrice ?: 499)
                        val rawPriceText = obj.optString("priceText", "").trim()
                        parsedList.add(
                            RepairService(
                                id = id,
                                title = obj.optString("title").ifBlank { defaultSvc?.title ?: id },
                                estimatedStartingPrice = numPrice,
                                priceText = rawPriceText.ifBlank { numPrice.toString() },
                                turnaroundTime = obj.optString("turnaroundTime").ifBlank { defaultSvc?.turnaroundTime ?: "30 - 60 Minutes" },
                                warrantyDays = obj.optInt("warrantyDays", defaultSvc?.warrantyDays ?: 0),
                                description = obj.optString("description").ifBlank { defaultSvc?.description ?: "" },
                                iconType = obj.optString("iconType").ifBlank { defaultSvc?.iconType ?: "repair" }
                            )
                        )
                    }
                }
                cachedRepairServices = parsedList.toMutableList()
                return parsedList
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing repair services: ${e.message}")
            }
        }

        val defaults = MockData.repairServices.toMutableList()
        cachedRepairServices = defaults
        return defaults
    }

    @Synchronized
    fun saveRepairServices(services: List<RepairService>): Boolean {
        cachedRepairServices = services.toMutableList()
        return try {
            val array = JSONArray()
            for (s in services) {
                val obj = JSONObject()
                obj.put("id", s.id)
                obj.put("title", s.title)
                obj.put("estimatedStartingPrice", s.estimatedStartingPrice)
                obj.put("priceText", s.effectivePriceInput)
                obj.put("turnaroundTime", s.turnaroundTime)
                obj.put("warrantyDays", s.warrantyDays)
                obj.put("description", s.description)
                obj.put("iconType", s.iconType)
                array.put(obj)
            }
            prefs?.edit()?.putString(KEY_REPAIR_SERVICES, array.toString())?.apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving repair services: ${e.message}")
            false
        }
    }

    // ==========================================
    // JSON HELPERS
    // ==========================================
    private fun productToJson(p: Product): JSONObject {
        val obj = JSONObject()
        obj.put("id", p.id)
        obj.put("name", p.name)
        obj.put("brand", p.brand)
        obj.put("category", p.category.name)
        obj.put("categorySlug", p.categorySlug)
        obj.put("price", p.price)
        obj.put("originalPrice", p.originalPrice)
        obj.put("rating", p.rating.toDouble())
        obj.put("reviewCount", p.reviewCount)
        obj.put("description", p.description)
        obj.put("inStock", p.inStock)
        obj.put("stockStatus", p.stockStatus)
        obj.put("isFeatured", p.isFeatured)
        obj.put("isBestSeller", p.isBestSeller)
        obj.put("isPreOwned", p.isPreOwned)
        p.conditionGrade?.let { obj.put("conditionGrade", it) }
        p.batteryHealth?.let { obj.put("batteryHealth", it) }
        obj.put("warranty", p.warranty)
        obj.put("hasWarranty", p.hasWarranty)
        obj.put("warrantyDuration", p.warrantyDuration)
        obj.put("warrantyDescription", p.warrantyDescription)
        obj.put("showOriginalBadge", p.showOriginalBadge)
        obj.put("hasReturnPolicy", p.hasReturnPolicy)
        obj.put("returnTitle", p.returnTitle)
        obj.put("returnDescription", p.returnDescription)
        obj.put("deliveryInfo", p.deliveryInfo)
        p.highlightBadge?.let { obj.put("highlightBadge", it) }
        obj.put("releaseOrder", p.releaseOrder)
        obj.put("stock", p.stock)
        obj.put("sku", p.sku)
        obj.put("imageUrl", p.primaryImage)

        val imgArray = JSONArray()
        p.images.forEach { imgArray.put(it) }
        obj.put("images", imgArray)
        val spinArray = JSONArray()
        p.spinImages.forEach { spinArray.put(it) }
        obj.put("spinImages", spinArray)
        obj.put("active", p.active)
        obj.put("featured", p.featured)
        obj.put("createdAt", p.createdAt)

        val specsObj = JSONObject()
        p.specifications.forEach { (k, v) -> specsObj.put(k, v) }
        obj.put("specifications", specsObj)
        return obj
    }

    private fun jsonToProduct(obj: JSONObject): Product {
        val categoryName = obj.optString("category", ProductCategory.MOBILE_PHONES.name)
        val categorySlugSaved = obj.optString("categorySlug", "").ifBlank { categoryName.lowercase().trim() }
        val category = ProductCategory.fromSlug(if (categorySlugSaved.isNotBlank()) categorySlugSaved else categoryName)

        val specs = mutableMapOf<String, String>()
        val specsObj = obj.optJSONObject("specifications")
        specsObj?.let {
            val keys = it.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                specs[key] = it.getString(key)
            }
        }

        val imagesList = mutableListOf<String>()
        val imagesArray = obj.optJSONArray("images")
        if (imagesArray != null) {
            for (i in 0 until imagesArray.length()) {
                val url = imagesArray.optString(i, "")
                if (url.isNotBlank()) imagesList.add(url)
            }
        }
        val singleImageUrl = obj.optString("imageUrl", "")
        if (singleImageUrl.isNotBlank() && !imagesList.contains(singleImageUrl)) {
            imagesList.add(0, singleImageUrl)
        }

        val parsedStock = obj.optInt("stock", 10)
        val inStockBool = obj.optBoolean("inStock", parsedStock > 0)

        return Product(
            id = obj.getString("id"),
            name = obj.getString("name"),
            brand = obj.optString("brand", "SK Mobile"),
            category = category,
            categorySlug = categorySlugSaved,
            price = obj.getInt("price"),
            originalPrice = obj.getInt("originalPrice"),
            rating = obj.optDouble("rating", 4.5).toFloat(),
            reviewCount = obj.optInt("reviewCount", 12),
            description = obj.optString("description", ""),
            specifications = specs,
            inStock = inStockBool,
            stockStatus = obj.optString("stockStatus", if (inStockBool) "In Stock" else "Out of Stock"),
            isFeatured = obj.optBoolean("isFeatured", false),
            isBestSeller = obj.optBoolean("isBestSeller", false),
            isPreOwned = obj.optBoolean("isPreOwned", false),
            conditionGrade = if (obj.has("conditionGrade")) obj.getString("conditionGrade") else null,
            batteryHealth = if (obj.has("batteryHealth")) obj.getString("batteryHealth") else null,
            warranty = obj.optString("warranty", "1 Year Brand Warranty"),
            hasWarranty = obj.optBoolean("hasWarranty", false),
            warrantyDuration = obj.optString("warrantyDuration", ""),
            warrantyDescription = obj.optString("warrantyDescription", ""),
            showOriginalBadge = obj.optBoolean("showOriginalBadge", false),
            hasReturnPolicy = obj.optBoolean("hasReturnPolicy", true),
            returnTitle = obj.optString("returnTitle", "7-Day Return").ifBlank { "7-Day Return" },
            returnDescription = obj.optString("returnDescription", "Hassle-free replacement at Udgir counter").ifBlank { "Hassle-free replacement at Udgir counter" },
            deliveryInfo = obj.optString("deliveryInfo", "Free Delivery in Udgir"),
            highlightBadge = if (obj.has("highlightBadge")) obj.getString("highlightBadge") else null,
            releaseOrder = obj.optInt("releaseOrder", 100),
            stock = parsedStock,
            sku = obj.optString("sku", "SKM-PROD-${obj.getString("id")}"),
            imageUrl = singleImageUrl.ifBlank { imagesList.firstOrNull() ?: "" },
            images = imagesList,
            spinImages = obj.optJSONArray("spinImages")?.let { array -> (0 until array.length()).map { array.getString(it) } } ?: emptyList(),
            active = obj.optBoolean("active", true),
            featured = obj.optBoolean("featured", obj.optBoolean("isFeatured", false)),
            createdAt = obj.optLong("createdAt", 0L)
        )
    }

    private fun orderToJson(order: ShopOrder): JSONObject {
        val obj = JSONObject()
        obj.put("orderId", order.orderId)
        obj.put("couponCode", order.couponCode)
        obj.put("subtotal", order.subtotal)
        obj.put("discount", order.discount)
        obj.put("deliveryFee", order.deliveryFee)
        obj.put("totalAmount", order.totalAmount)
        obj.put("customerName", order.customerName)
        obj.put("mobileNumber", order.mobileNumber)
        obj.put("address", order.address)
        obj.put("city", order.city)
        obj.put("state", order.state)
        obj.put("pinCode", order.pinCode)
        obj.put("deliveryOption", order.deliveryOption)
        obj.put("paymentMethod", order.paymentMethod)
        obj.put("orderDate", order.orderDate)
        obj.put("status", order.status)

        val itemsArr = JSONArray()
        for (item in order.items) {
            val itemObj = JSONObject()
            itemObj.put("quantity", item.quantity)
            itemObj.put("selectedColor", item.selectedColor)
            itemObj.put("product", productToJson(item.product))
            itemsArr.put(itemObj)
        }
        obj.put("items", itemsArr)
        return obj
    }

    private fun jsonToOrder(obj: JSONObject): ShopOrder {
        val items = mutableListOf<CartItem>()
        val itemsArr = obj.optJSONArray("items")
        if (itemsArr != null) {
            for (i in 0 until itemsArr.length()) {
                val itemObj = itemsArr.getJSONObject(i)
                val qty = itemObj.optInt("quantity", 1)
                val color = itemObj.optString("selectedColor", "Default")
                val prod = jsonToProduct(itemObj.getJSONObject("product"))
                items.add(CartItem(prod, qty, color))
            }
        }

        return ShopOrder(
            orderId = obj.getString("orderId"),
            couponCode = obj.optString("couponCode", ""),
            items = items,
            subtotal = obj.getInt("subtotal"),
            discount = obj.optInt("discount", 0),
            deliveryFee = obj.optInt("deliveryFee", 0),
            totalAmount = obj.getInt("totalAmount"),
            customerName = obj.getString("customerName"),
            mobileNumber = obj.getString("mobileNumber"),
            address = obj.getString("address"),
            city = obj.optString("city", "Udgir"),
            state = obj.optString("state", "Maharashtra"),
            pinCode = obj.optString("pinCode", "413517"),
            deliveryOption = obj.optString("deliveryOption", "Standard Free Delivery in Udgir"),
            paymentMethod = obj.optString("paymentMethod", "UPI"),
            orderDate = obj.optString("orderDate", "Today"),
            status = obj.optString("status", "Order Confirmed")
        )
    }

    private fun repairBookingToJson(r: RepairBooking): JSONObject {
        val obj = JSONObject()
        obj.put("bookingId", r.bookingId)
        obj.put("customerName", r.customerName)
        obj.put("mobileNumber", r.mobileNumber)
        obj.put("brand", r.brand)
        obj.put("model", r.model)
        obj.put("problem", r.problem)
        obj.put("pickupRequired", r.pickupRequired)
        obj.put("address", r.address)
        obj.put("preferredDate", r.preferredDate)
        obj.put("additionalDetails", r.additionalDetails)
        obj.put("status", r.status)
        obj.put("estimatedCost", r.estimatedCost)
        obj.put("bookingTimestamp", r.bookingTimestamp)
        return obj
    }

    private fun jsonToRepairBooking(obj: JSONObject): RepairBooking {
        return RepairBooking(
            bookingId = obj.getString("bookingId"),
            customerName = obj.getString("customerName"),
            mobileNumber = obj.getString("mobileNumber"),
            brand = obj.getString("brand"),
            model = obj.getString("model"),
            problem = obj.getString("problem"),
            pickupRequired = obj.optBoolean("pickupRequired", true),
            address = obj.getString("address"),
            preferredDate = obj.optString("preferredDate", "Today"),
            additionalDetails = obj.optString("additionalDetails", ""),
            status = obj.optString("status", "Submitted Successfully"),
            estimatedCost = obj.optString("estimatedCost", ""),
            bookingTimestamp = obj.optLong("bookingTimestamp", System.currentTimeMillis())
        )
    }

    private fun sellRequestToJson(s: SellRequest): JSONObject {
        val obj = JSONObject()
        obj.put("requestId", s.requestId)
        obj.put("customerName", s.customerName)
        obj.put("mobileNumber", s.mobileNumber)
        obj.put("brand", s.brand)
        obj.put("model", s.model)
        obj.put("storage", s.storage)
        obj.put("condition", s.condition)
        obj.put("expectedPrice", s.expectedPrice)
        obj.put("address", s.address)
        obj.put("estimatedQuoteMin", s.estimatedQuoteMin)
        obj.put("estimatedQuoteMax", s.estimatedQuoteMax)
        obj.put("status", s.status)
        obj.put("timestamp", s.timestamp)
        return obj
    }

    private fun jsonToSellRequest(obj: JSONObject): SellRequest {
        return SellRequest(
            requestId = obj.getString("requestId"),
            customerName = obj.getString("customerName"),
            mobileNumber = obj.getString("mobileNumber"),
            brand = obj.getString("brand"),
            model = obj.getString("model"),
            storage = obj.getString("storage"),
            condition = obj.getString("condition"),
            expectedPrice = obj.optString("expectedPrice", ""),
            address = obj.getString("address"),
            estimatedQuoteMin = obj.optInt("estimatedQuoteMin", 10000),
            estimatedQuoteMax = obj.optInt("estimatedQuoteMax", 15000),
            status = obj.optString("status", "Valuation Generated"),
            timestamp = obj.optLong("timestamp", System.currentTimeMillis())
        )
    }

    // Default seeds
    private fun defaultSeedOrders(): List<ShopOrder> {
        return listOf(
            ShopOrder(
                orderId = "SKM-ORD-1001",
                items = listOf(CartItem(MockData.products[0], 1)),
                subtotal = 27999,
                discount = 3000,
                deliveryFee = 0,
                totalAmount = 24999,
                customerName = "Sachin Patil",
                mobileNumber = "9823456789",
                address = "Nagar Parishad Road, Udgir",
                city = "Udgir",
                state = "Maharashtra",
                pinCode = "413517",
                deliveryOption = "Express 2-Hour Delivery in Udgir",
                paymentMethod = "UPI",
                orderDate = "Today, 11:30 AM",
                status = "Pending"
            ),
            ShopOrder(
                orderId = "SKM-ORD-1002",
                items = listOf(
                    CartItem(MockData.products[7], 1),
                    CartItem(MockData.products[10], 2)
                ),
                subtotal = 3298,
                discount = 1300,
                deliveryFee = 0,
                totalAmount = 1998,
                customerName = "Ganesh Kulkarni",
                mobileNumber = "9890123456",
                address = "Shivaji Chowk, Udgir",
                city = "Udgir",
                state = "Maharashtra",
                pinCode = "413517",
                deliveryOption = "Standard Free Delivery in Udgir",
                paymentMethod = "Cash on Delivery",
                orderDate = "Today, 09:15 AM",
                status = "Confirmed"
            ),
            ShopOrder(
                orderId = "SKM-ORD-1003",
                items = listOf(CartItem(MockData.products[4], 1)),
                subtotal = 49900,
                discount = 21401,
                deliveryFee = 0,
                totalAmount = 28499,
                customerName = "Pooja Shinde",
                mobileNumber = "9765432109",
                address = "Bidar Road, Udgir",
                city = "Udgir",
                state = "Maharashtra",
                pinCode = "413517",
                deliveryOption = "Store Pickup at SK Mobile Shoppy and Electronics",
                paymentMethod = "Online Payment",
                orderDate = "Yesterday, 04:45 PM",
                status = "Delivered"
            )
        )
    }

    private fun defaultSeedRepairs(): List<RepairBooking> {
        return listOf(
            RepairBooking(
                bookingId = "SKM-REP-1001",
                customerName = "Ramesh Kumar",
                mobileNumber = "9823456789",
                brand = "OnePlus",
                model = "Nord CE 3",
                problem = "Display Replacement",
                pickupRequired = true,
                address = "Near Nagar Parishad Office, Station Road, Udgir",
                preferredDate = "Today",
                additionalDetails = "Screen cracked, touch partially working.",
                status = "Repairing",
                estimatedCost = "₹2,499"
            ),
            RepairBooking(
                bookingId = "SKM-REP-1002",
                customerName = "Imran Shaikh",
                mobileNumber = "9988776655",
                brand = "Samsung",
                model = "Galaxy M34",
                problem = "Charging Problem",
                pickupRequired = false,
                address = "Nanded Naka, Udgir",
                preferredDate = "Today",
                additionalDetails = "Charging port loose, not connecting.",
                status = "Diagnosing",
                estimatedCost = "₹499"
            ),
            RepairBooking(
                bookingId = "SKM-REP-1003",
                customerName = "Ajay Deshmukh",
                mobileNumber = "9123456780",
                brand = "Apple",
                model = "iPhone 11",
                problem = "Battery Replacement",
                pickupRequired = true,
                address = "Gola Naka, Udgir",
                preferredDate = "Tomorrow Morning",
                additionalDetails = "Battery health 74%, draining very fast.",
                status = "Pickup Scheduled",
                estimatedCost = "₹1,899"
            )
        )
    }

    private fun defaultSeedSellRequests(): List<SellRequest> {
        return listOf(
            SellRequest(
                requestId = "SKM-SELL-1001",
                customerName = "Ganesh Kulkarni",
                mobileNumber = "9823456789",
                brand = "Apple",
                model = "iPhone 12",
                storage = "128GB",
                condition = "Like New (Flawless)",
                expectedPrice = "₹28,000",
                address = "Shivaji Chowk, Udgir",
                estimatedQuoteMin = 22000,
                estimatedQuoteMax = 25000,
                status = "Inspection"
            ),
            SellRequest(
                requestId = "SKM-SELL-1002",
                customerName = "Rahul Biradar",
                mobileNumber = "9421345678",
                brand = "OnePlus",
                model = "9RT 5G",
                storage = "256GB",
                condition = "Good (Minor usage)",
                expectedPrice = "₹18,000",
                address = "Main Market, Udgir",
                estimatedQuoteMin = 14500,
                estimatedQuoteMax = 17000,
                status = "Purchased"
            )
        )
    }

    // ==========================================
    // NOTIFICATIONS
    // ==========================================
    private val cachedNotifications = mutableMapOf<String, MutableList<AppNotification>>()

    @Synchronized
    fun loadNotifications(customerId: String): List<AppNotification> {
        if (customerId.isBlank()) return emptyList()
        cachedNotifications[customerId]?.let { return it.toList() }

        val jsonString = prefs?.getString("${KEY_NOTIFICATIONS_PREFIX}$customerId", null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<AppNotification>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(jsonToNotification(obj))
                }
                cachedNotifications[customerId] = list
                return list
            } catch (e: Exception) {
                Log.e(TAG, "Error deserializing notifications: ${e.message}")
            }
        }
        return emptyList()
    }

    @Synchronized
    fun replaceNotifications(customerId: String, notifications: List<AppNotification>): Boolean {
        if (customerId.isBlank()) return false
        val list = notifications.filter { it.customerId == customerId }.distinctBy { it.id }
            .sortedByDescending { it.timestamp }
        cachedNotifications[customerId] = list.toMutableList()
        return persistNotifications(customerId, list)
    }

    @Synchronized
    fun saveNotification(notification: AppNotification): Boolean {
        val customerId = notification.customerId
        if (customerId.isBlank()) return false
        val current = loadNotifications(customerId).toMutableList()
        val index = current.indexOfFirst { it.id == notification.id }
        if (index != -1) {
            current[index] = notification
        } else {
            current.add(0, notification)
        }
        cachedNotifications[customerId] = current
        return persistNotifications(customerId, current)
    }

    @Synchronized
    fun markNotificationAsRead(id: String, customerId: String): Boolean {
        if (customerId.isBlank()) return false
        val current = loadNotifications(customerId).toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index != -1) {
            current[index] = current[index].copy(isRead = true)
            cachedNotifications[customerId] = current
            return persistNotifications(customerId, current)
        }
        return false
    }

    @Synchronized
    fun markAllNotificationsAsRead(customerId: String): Boolean {
        if (customerId.isBlank()) return false
        val current = loadNotifications(customerId).map { it.copy(isRead = true) }.toMutableList()
        cachedNotifications[customerId] = current
        return persistNotifications(customerId, current)
    }

    @Synchronized
    fun clearNotifications(customerId: String): Boolean {
        if (customerId.isBlank()) return false
        cachedNotifications[customerId] = mutableListOf()
        return try {
            prefs?.edit()?.remove("${KEY_NOTIFICATIONS_PREFIX}$customerId")?.apply()
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun persistNotifications(customerId: String, list: List<AppNotification>): Boolean {
        return try {
            val array = JSONArray()
            for (notif in list) {
                array.put(notificationToJson(notif))
            }
            prefs?.edit()?.putString("${KEY_NOTIFICATIONS_PREFIX}$customerId", array.toString())?.apply()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error saving notifications: ${e.message}")
            false
        }
    }

    private fun notificationToJson(n: AppNotification): JSONObject {
        return JSONObject().apply {
            put("id", n.id)
            put("customerId", n.customerId)
            put("title", n.title)
            put("message", n.message)
            put("type", n.type.name)
            put("referenceId", n.referenceId)
            put("status", n.status)
            put("timestamp", n.timestamp)
            put("isRead", n.isRead)
        }
    }

    private fun jsonToNotification(obj: JSONObject): AppNotification {
        val typeStr = obj.optString("type", NotificationType.ORDER.name)
        val notifType = try { NotificationType.valueOf(typeStr) } catch (e: Exception) { NotificationType.ORDER }
        return AppNotification(
            id = obj.getString("id"),
            customerId = obj.optString("customerId", ""),
            title = obj.optString("title", ""),
            message = obj.optString("message", ""),
            type = notifType,
            referenceId = obj.optString("referenceId", ""),
            status = obj.optString("status", ""),
            timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
            isRead = obj.optBoolean("isRead", false)
        )
    }

    // ==========================================
    // REELS
    // ==========================================
    @Synchronized
    fun loadReels(): List<ReelItem> {
        cachedReels?.let { return it.toList() }

        val jsonString = prefs?.getString(KEY_REELS, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<ReelItem>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val reel = jsonToReel(obj)
                    if (!MockData.isLegacyDemoReel(reel)) list.add(reel)
                }
                saveReels(list)
                return list.toList()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse stored reels: ${e.message}")
            }
        }

        // Initialize with default reels from MockData
        val initial = MockData.defaultReels
        saveReels(initial)
        return initial
    }

    @Synchronized
    fun saveReels(reels: List<ReelItem>) {
        cachedReels = reels.toMutableList()
        try {
            val array = JSONArray()
            for (r in reels) {
                array.put(reelToJson(r))
            }
            prefs?.edit()?.putString(KEY_REELS, array.toString())?.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save reels to prefs: ${e.message}")
        }
    }

    private fun reelToJson(r: ReelItem): JSONObject {
        return JSONObject().apply {
            put("id", r.id)
            put("title", r.title)
            put("caption", r.caption)
            put("videoUrl", r.videoUrl)
            put("thumbnailUrl", r.thumbnailUrl)
            put("productId", r.productId ?: "")
            put("productName", r.productName ?: "")
            put("productPrice", r.productPrice ?: -1)
            put("productImage", r.productImage ?: "")
            put("likesCount", r.likesCount)
            put("sharesCount", r.sharesCount)
            put("viewsCount", r.viewsCount)
            put("isPublished", r.isPublished)
            put("uploadedAt", r.uploadedAt)
            put("uploadedBy", r.uploadedBy)
            put("durationSeconds", r.durationSeconds)
            put("isLikedByMe", r.isLikedByMe)
        }
    }

    private fun jsonToReel(obj: JSONObject): ReelItem {
        val prodId = obj.optString("productId", "").ifBlank { null }
        val prodName = obj.optString("productName", "").ifBlank { null }
        val prodPrice = obj.optInt("productPrice", -1).let { if (it >= 0) it else null }
        val prodImg = obj.optString("productImage", "").ifBlank { null }

        return ReelItem(
            id = obj.getString("id"),
            title = obj.optString("title", ""),
            caption = obj.optString("caption", ""),
            videoUrl = obj.optString("videoUrl", ""),
            thumbnailUrl = obj.optString("thumbnailUrl", ""),
            productId = prodId,
            productName = prodName,
            productPrice = prodPrice,
            productImage = prodImg,
            likesCount = obj.optInt("likesCount", 0),
            sharesCount = obj.optInt("sharesCount", 0),
            viewsCount = obj.optInt("viewsCount", 0),
            isPublished = obj.optBoolean("isPublished", true),
            uploadedAt = obj.optLong("uploadedAt", System.currentTimeMillis()),
            uploadedBy = obj.optString("uploadedBy", "skmobileshoppyandelectronics@gmail.com"),
            durationSeconds = obj.optInt("durationSeconds", 15),
            isLikedByMe = obj.optBoolean("isLikedByMe", false)
        )
    }

    @Volatile
    private var cachedCategories: MutableList<CategoryRecord>? = null

    @Synchronized
    fun loadCategories(): List<CategoryRecord> {
        cachedCategories?.let { return it.toList() }

        val jsonString = prefs?.getString(KEY_CATEGORIES, null)
        if (!jsonString.isNullOrEmpty()) {
            try {
                val array = JSONArray(jsonString)
                val list = mutableListOf<CategoryRecord>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(jsonToCategory(obj))
                }
                cachedCategories = list
                return list.toList()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse stored categories: ${e.message}")
            }
        }

        val defaults = getDefaultCategories()
        saveCategories(defaults)
        return defaults
    }

    @Synchronized
    fun saveCategories(categories: List<CategoryRecord>) {
        cachedCategories = categories.toMutableList()
        try {
            val array = JSONArray()
            for (c in categories) {
                array.put(categoryToJson(c))
            }
            prefs?.edit()?.putString(KEY_CATEGORIES, array.toString())?.apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save categories: ${e.message}")
        }
    }

    private fun categoryToJson(c: CategoryRecord): JSONObject {
        return JSONObject().apply {
            put("id", c.id)
            put("name", c.name)
            put("slug", c.slug)
            put("categoryEnum", c.category.name)
            put("isActive", c.isActive)
            put("productCount", c.productCount)
            put("imageUrl", c.imageUrl)
            put("description", c.description)
            put("displayOrder", c.displayOrder)
            put("createdAt", c.createdAt)
        }
    }

    private fun jsonToCategory(obj: JSONObject): CategoryRecord {
        val enumName = obj.optString("categoryEnum", ProductCategory.ACCESSORIES.name)
        val catEnum = try { ProductCategory.valueOf(enumName) } catch (e: Exception) { ProductCategory.ACCESSORIES }
        return CategoryRecord(
            id = obj.getString("id"),
            name = obj.optString("name", "Category"),
            slug = obj.optString("slug", "category"),
            category = catEnum,
            isActive = obj.optBoolean("isActive", true),
            productCount = obj.optInt("productCount", 0),
            imageUrl = obj.optString("imageUrl", ""),
            description = obj.optString("description", ""),
            displayOrder = obj.optInt("displayOrder", 1),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis())
        )
    }

    fun getDefaultCategories(): List<CategoryRecord> {
        return listOf(
            CategoryRecord(
                id = "cat-smartphones",
                name = "Smartphones",
                slug = "smartphones",
                category = ProductCategory.MOBILE_PHONES,
                isActive = true,
                productCount = 4,
                imageUrl = "https://images.unsplash.com/photo-1592899677977-9c10ca588bbd?w=500&auto=format&fit=crop&q=80",
                description = "Brand new Android & iOS flagship smartphones with official warranty",
                displayOrder = 1
            ),
            CategoryRecord(
                id = "cat-old-phones",
                name = "Old Phones",
                slug = "old-phones",
                category = ProductCategory.OLD_PHONES,
                isActive = true,
                productCount = 3,
                imageUrl = "https://images.unsplash.com/photo-1510557880182-3d4d3cba35a5?w=500&auto=format&fit=crop&q=80",
                description = "Certified pre-owned second hand smartphones with 32-point inspection",
                displayOrder = 2
            ),
            CategoryRecord(
                id = "cat-chargers",
                name = "Fast Chargers",
                slug = "chargers",
                category = ProductCategory.CHARGERS,
                isActive = true,
                productCount = 3,
                imageUrl = "https://images.unsplash.com/photo-1583863788434-e58a36330cf0?w=500&auto=format&fit=crop&q=80",
                description = "High-speed 33W, 65W & 100W GaN chargers with Power Delivery",
                displayOrder = 3
            ),
            CategoryRecord(
                id = "cat-cables",
                name = "Data Cables",
                slug = "data-cables",
                category = ProductCategory.DATA_CABLES,
                isActive = true,
                productCount = 3,
                imageUrl = "https://images.unsplash.com/photo-1544716278-ca5e3f4abd8c?w=500&auto=format&fit=crop&q=80",
                description = "Tough braided Type-C, Lightning & Micro USB fast charging cables",
                displayOrder = 4
            ),
            CategoryRecord(
                id = "cat-headphones",
                name = "Headphones",
                slug = "headphones",
                category = ProductCategory.HEADPHONES,
                isActive = true,
                productCount = 2,
                imageUrl = "https://images.unsplash.com/photo-1505740420928-5e560c06d30e?w=500&auto=format&fit=crop&q=80",
                description = "Over-ear, in-ear & wireless Bluetooth headphones with deep bass",
                displayOrder = 5
            ),
            CategoryRecord(
                id = "cat-bluetooth",
                name = "Bluetooth",
                slug = "bluetooth",
                category = ProductCategory.BLUETOOTH,
                isActive = true,
                productCount = 3,
                imageUrl = "https://images.unsplash.com/photo-1608043152269-423dbba4e7e1?w=500&auto=format&fit=crop&q=80",
                description = "Portable wireless speakers, neckbands & Bluetooth audio accessories",
                displayOrder = 6
            ),
            CategoryRecord(
                id = "cat-accessories",
                name = "Accessories",
                slug = "accessories",
                category = ProductCategory.ACCESSORIES,
                isActive = true,
                productCount = 3,
                imageUrl = "https://images.unsplash.com/photo-1584438784894-089d6a62b8fa?w=500&auto=format&fit=crop&q=80",
                description = "Tempered glass, premium back covers, holders & mobile skins",
                displayOrder = 7
            ),
            CategoryRecord(
                id = "cat-repair",
                name = "Mobile Repair",
                slug = "repair",
                category = ProductCategory.REPAIR_SERVICES,
                isActive = true,
                productCount = 6,
                imageUrl = "https://images.unsplash.com/photo-1581092160607-ee22621dd758?w=500&auto=format&fit=crop&q=80",
                description = "Expert 30-minute display, battery & chip-level smartphone repair in Udgir",
                displayOrder = 8
            )
        )
    }

    companion object {
        private const val TAG = "LocalStorageManager"
        private const val PREFS_NAME = "sk_mobile_prefs"
        private const val KEY_PRODUCTS = "key_products"
        private const val KEY_ORDERS = "key_orders"
        private const val KEY_REPAIRS = "key_repairs"
        private const val KEY_SELL_REQUESTS = "key_sell_requests"
        private const val KEY_SETTINGS = "key_settings"
        private const val KEY_NOTIFICATIONS_PREFIX = "key_notif_"
        private const val KEY_REELS = "key_reels"
        private const val KEY_CATEGORIES = "key_categories"
        private const val KEY_REPAIR_SERVICES = "key_repair_services"

        // Singleton instance
        @Volatile
        private var INSTANCE: LocalStorageManager? = null

        fun getInstance(context: Context? = null): LocalStorageManager {
            val existing = INSTANCE
            if (existing != null && (existing.context != null || context == null)) {
                return existing
            }
            return synchronized(this) {
                val current = INSTANCE
                if (current != null && (current.context != null || context == null)) {
                    current
                } else {
                    LocalStorageManager(context?.applicationContext ?: context).also { INSTANCE = it }
                }
            }
        }
    }
}