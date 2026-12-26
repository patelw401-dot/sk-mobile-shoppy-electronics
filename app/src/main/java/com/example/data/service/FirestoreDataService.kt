package com.example.data.service

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import android.content.Context
import android.util.Log
import com.example.admin.auth.AdminAuthService
import com.example.admin.model.CategoryRecord
import com.example.admin.model.CustomerRecord
import com.example.admin.model.ShopSettings
import com.example.data.firebase.FirebaseConfig
import com.example.data.storage.LocalStorageManager
import com.example.data.storage.CatalogueCachePolicy
import com.example.model.AppNotification
import com.example.model.findOrderCatalogProduct
import com.example.model.orderProductPhoto
import com.example.model.usableOrderPhoto
import com.example.model.CartItem
import com.example.model.CustomerReview
import com.example.model.MockData
import com.example.model.NotificationType
import com.example.model.OrderStatusHistoryEntry
import com.example.model.OrderTrackingStage
import com.example.model.Product
import com.example.model.cartLimit
import com.example.model.ProductCategory
import com.example.model.ReelItem
import com.example.model.RepairBooking
import com.example.model.RepairService
import com.example.model.SellRequest
import com.example.model.ShopOrder
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class FirestoreDataService(
    private val firestore: FirebaseFirestore,
    private val localStorage: LocalStorageManager = LocalStorageManager.getInstance()
) : DataService {

    companion object {
        private const val TAG = "FirestoreDataService"
        const val COLLECTION_PRODUCTS = "products"
        const val COLLECTION_ORDERS = "orders"
        const val COLLECTION_REPAIRS = "repairBookings"
        const val COLLECTION_OLD_PHONES = "oldPhoneRequests"
        const val COLLECTION_CUSTOMERS = "customers"
        const val COLLECTION_CATEGORIES = "categories"
        const val COLLECTION_REVIEWS = "reviews"
        const val COLLECTION_SETTINGS = "settings"
        const val DOC_SHOP_INFO = "shop_info"
        const val DOC_REPAIR_PRICING = "repair_pricing"
        const val COLLECTION_NOTIFICATIONS = "notifications"
        const val COLLECTION_REELS = "reels"

        @Volatile
        private var instance: FirestoreDataService? = null

        fun getInstance(context: Context): FirestoreDataService {
            return instance ?: synchronized(this) {
                val appContext = context.applicationContext
                instance ?: FirestoreDataService(
                    firestore = FirebaseConfig.getFirestore(appContext),
                    localStorage = LocalStorageManager.getInstance(appContext)
                ).also { instance = it }
            }
        }
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO)

    // In-memory state flows for real-time reactivity
    private val catalogueScope = if (com.example.BuildConfig.STAGING_ORDER_API.isNotBlank()) "staging" else "production"
    private val savedCatalogue = localStorage.loadConfirmedCatalogue(catalogueScope)
    private var lastConfirmedProducts = savedCatalogue?.products.orEmpty()
    private var hasConfirmedCatalogue = savedCatalogue != null
    private var recoveredSdkProducts: List<Product> = emptyList()
    private val _productsFlow = MutableStateFlow<List<Product>>(lastConfirmedProducts)
    private var ownerCatalogueMode = false
    private var catalogueRoleRevision = 0L
    @Volatile private var catalogueSaveRevision = 0L
    @Volatile private var catalogueSyncedAt = savedCatalogue?.syncedAt ?: 0L
    private val catalogueSyncMutex = kotlinx.coroutines.sync.Mutex()
    private val cacheWriteMutex = kotlinx.coroutines.sync.Mutex()
    private var lastCatalogueAttemptElapsed: Long? = null
    @Volatile private var productsListener: ListenerRegistration? = null
    private val catalogueStatus = MutableStateFlow<String?>(null)
    @Volatile private var catalogueServerReady = false
    @Volatile private var catalogueAttempt = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val _ordersFlow = MutableStateFlow<List<ShopOrder>>(emptyList())
    private val _orderSyncError = MutableStateFlow<String?>(null)
    private val _repairsFlow = MutableStateFlow<List<RepairBooking>>(emptyList())
    private val _oldPhonesFlow = MutableStateFlow<List<SellRequest>>(emptyList())
    private val _reelsFlow = MutableStateFlow<List<ReelItem>>(localStorage.loadReels().ifEmpty { MockData.defaultReels })
    private val _categoriesFlow = MutableStateFlow<List<CategoryRecord>>(localStorage.loadCategories())
    private val _repairServicesFlow = MutableStateFlow<List<RepairService>>(localStorage.loadRepairServices())
    private val _settingsFlow = MutableStateFlow<ShopSettings>(localStorage.loadSettings())

    private var ordersListener: ListenerRegistration? = null
    private var listenerSession: Pair<String, Boolean>? = null
    private var repairsListener: ListenerRegistration? = null
    private var oldPhonesListener: ListenerRegistration? = null
    private var categoriesListener: ListenerRegistration? = null
    private var repairServicesListener: ListenerRegistration? = null
    private var shopInfoListener: ListenerRegistration? = null
    @Volatile private var shopInfoServerReady = false
    private val shopInfoReadMutex = kotlinx.coroutines.sync.Mutex()


    init {
        // Only the owner needs continuous product reads. Customers use a confirmed local snapshot.
        runCatching {
            val listener = com.google.firebase.auth.FirebaseAuth.IdTokenListener { updateProductListenerRole() }
            FirebaseConfig.getAuth().addIdTokenListener(listener)
        }
        setupCategoriesListener()
        setupRepairServicesListener()
        setupShopInfoListener()

        // Auth-gated snapshot listeners for admin collections (orders, repairs, oldPhones)
        try {
            val auth = FirebaseConfig.getAuth()
            auth.addAuthStateListener { fbAuth ->
                val user = fbAuth.currentUser
                if (user != null) {
                    serviceScope.launch(Dispatchers.Main.immediate) {
                        val isAuthorized = AdminAuthService.verifyAdminAuthorization(user)
                        if (auth.currentUser?.uid != user.uid) return@launch
                        val session = user.uid to isAuthorized
                        if (listenerSession == session) return@launch
                        detachAdminListeners()
                        listenerSession = session
                        if (isAuthorized) {
                            setupOrdersListener()
                            setupRepairsListener()
                            setupOldPhonesListener()
                            checkAndSeedCategoriesIfAdmin()
                        } else {
                            setupRepairsListener(user.uid)
                        }
                    }
                } else {
                    // Unauthenticated: detach admin listeners to prevent PERMISSION_DENIED
                    detachAdminListeners()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Auth listener error: ${e.message}")
        }
    }

    private fun detachAdminListeners() {
        listenerSession = null
        ordersListener?.remove()
        ordersListener = null
        _ordersFlow.value = emptyList()
        _orderSyncError.value = null
        repairsListener?.remove()
        repairsListener = null
        _repairsFlow.value = emptyList()
        oldPhonesListener?.remove()
        oldPhonesListener = null
        _oldPhonesFlow.value = emptyList()
    }

    private suspend fun checkAndSeedCategoriesIfAdmin() {
        try {
            if (FirebaseConfig.getAuth().currentUser == null) return
            val snapshot = firestore.collection(COLLECTION_CATEGORIES).limit(1).get().await()
            if (snapshot.isEmpty) {
                val defaults = localStorage.getDefaultCategories()
                val batch = firestore.batch()
                defaults.forEach { cat ->
                    val docRef = firestore.collection(COLLECTION_CATEGORIES).document(cat.id)
                    val map = mapOf(
                        "id" to cat.id,
                        "name" to cat.name,
                        "slug" to cat.slug,
                        "category" to cat.category.name,
                        "isActive" to cat.isActive,
                        "imageUrl" to cat.imageUrl,
                        "description" to cat.description,
                        "displayOrder" to cat.displayOrder,
                        "createdAt" to cat.createdAt
                    )
                    batch.set(docRef, map, SetOptions.merge())
                }
                batch.commit().await()
            }
        } catch (e: Exception) {
            Log.w(TAG, "checkAndSeedCategoriesIfAdmin error: ${e.message}")
        }
    }

    // -------------------------------------------------------------
    // SAFE FIRESTORE FIELD EXTRACTION HELPERS
    // Fixes ClassCastException when fields are saved as Double from Web
    // -------------------------------------------------------------
    private fun extractInt(doc: DocumentSnapshot, field: String, default: Int = 0): Int {
        val raw = doc.get(field) ?: return default
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.toDoubleOrNull()?.toInt() ?: default
            else -> default
        }
    }

    private fun extractLong(doc: DocumentSnapshot, field: String, default: Long = 0L): Long {
        val raw = doc.get(field) ?: return default
        return when (raw) {
            is Number -> raw.toLong()
            is com.google.firebase.Timestamp -> raw.toDate().time
            is String -> raw.toDoubleOrNull()?.toLong() ?: default
            else -> default
        }
    }

    private fun extractFloat(doc: DocumentSnapshot, field: String, default: Float = 0.0f): Float {
        val raw = doc.get(field) ?: return default
        return when (raw) {
            is Number -> raw.toFloat()
            is String -> raw.toFloatOrNull() ?: default
            else -> default
        }
    }

    private fun extractBoolean(doc: DocumentSnapshot, field: String, default: Boolean = false): Boolean {
        val raw = doc.get(field) ?: return default
        return when (raw) {
            is Boolean -> raw
            is String -> raw.toBooleanStrictOrNull() ?: default
            is Number -> raw.toInt() != 0
            else -> default
        }
    }

    private fun extractStringList(doc: DocumentSnapshot, field: String): List<String> {
        val raw = doc.get(field) ?: return emptyList()
        return when (raw) {
            is List<*> -> raw.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
            is String -> if (raw.isNotBlank()) listOf(raw) else emptyList()
            else -> emptyList()
        }
    }

    private fun extractSpecifications(doc: DocumentSnapshot): Map<String, String> {
        val rawSpecs = doc.get("specifications") ?: doc.get("specs")
        if (rawSpecs is Map<*, *>) {
            return rawSpecs.entries.mapNotNull { (k, v) ->
                if (k != null && v != null) k.toString() to v.toString() else null
            }.toMap()
        }
        return emptyMap()
    }

    private fun setupCategoriesListener() {
        categoriesListener = firestore.collection(COLLECTION_CATEGORIES)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Categories listener failed: ${error.message}")
                    return@addSnapshotListener
                }
                if (snapshot != null && !snapshot.isEmpty) {
                    val list = snapshot.documents.mapNotNull { doc ->
                        try {
                            val id = doc.getString("id") ?: doc.id
                            val name = doc.getString("name") ?: return@mapNotNull null
                            val slug = doc.getString("slug") ?: id.removePrefix("cat-")
                            val catEnumName = doc.getString("category") ?: ProductCategory.ACCESSORIES.name
                            val catEnum = try { ProductCategory.valueOf(catEnumName) } catch (e: Exception) {
                                ProductCategory.entries.find { it.name.equals(catEnumName, ignoreCase = true) } ?: ProductCategory.ACCESSORIES
                            }
                            val isActive = extractBoolean(doc, "isActive", true)
                            val displayOrder = extractInt(doc, "displayOrder", 99)
                            val imageUrl = doc.getString("imageUrl") ?: ""
                            val description = doc.getString("description") ?: ""
                            val createdAt = extractLong(doc, "createdAt", System.currentTimeMillis())
                            CategoryRecord(
                                id = id,
                                name = name,
                                slug = slug,
                                category = catEnum,
                                isActive = isActive,
                                productCount = 0,
                                imageUrl = imageUrl,
                                description = description,
                                displayOrder = displayOrder,
                                createdAt = createdAt
                            )
                        } catch (e: Exception) {
                            null
                        }
                    }.sortedBy { it.displayOrder }

                    if (list.isNotEmpty()) {
                        _categoriesFlow.value = list
                        localStorage.saveCategories(list)
                    }
                }
            }
    }

    // -------------------------------------------------------------
    // PRODUCTS - REAL-TIME BIDIRECTIONAL SYNC
    // -------------------------------------------------------------
    private fun parseProductDocument(doc: DocumentSnapshot): Product? {
        return try {
            if (doc.get("archived") == true) return null
            val id = doc.id
            val name = ((doc.get("name") as? String) ?: (doc.get("title") as? String))?.takeIf { it.isNotBlank() } ?: return null
            val brand = (doc.get("brand") as? String)?.takeIf { it.isNotBlank() } ?: "Generic"
            val catStr = (doc.get("categorySlug") as? String)?.takeIf { it.isNotBlank() } ?: (doc.get("category") as? String) ?: ""
            val category = ProductCategory.fromSlug(catStr)
            val categorySlug = catStr.lowercase().trim()
            val price = extractInt(doc, "price", 0)
            val rawOriginalPrice = extractInt(doc, "originalPrice", price)
            val originalPrice = if (rawOriginalPrice > 0) rawOriginalPrice else price
            val rating = extractFloat(doc, "rating", 4.5f)
            val reviewCount = extractInt(doc, "reviewCount", 0)
            val description = (doc.get("description") as? String) ?: ""
            val stock = (doc.get("stock") as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0 && it <= Int.MAX_VALUE && it % 1.0 == 0.0 }?.toInt() ?: 0
            val sku = (doc.get("sku") as? String)?.takeIf { it.isNotBlank() } ?: "SKM-$id"
            val active = extractBoolean(doc, "active", true) && extractBoolean(doc, "isActive", true)
            val inStock = active && stock > 0 && extractBoolean(doc, "inStock", stock > 0)
            val featured = extractBoolean(doc, "featured", extractBoolean(doc, "isFeatured", false))
            val isBestSeller = extractBoolean(doc, "isBestSeller", false)
            val highlightBadge = (doc.get("badge") as? String)?.takeIf { it.isNotBlank() }
                ?: (doc.get("highlightBadge") as? String)?.takeIf { it.isNotBlank() }
            val isPreOwned = extractBoolean(doc, "isPreOwned", category == ProductCategory.OLD_PHONES)
            val conditionGrade = (doc.get("conditionGrade") as? String)?.takeIf { it.isNotBlank() }
            val batteryHealth = (doc.get("batteryHealth") as? String)?.takeIf { it.isNotBlank() }
            val stockStatus = if (!active) "Inactive" else if (inStock) (if (stock in 1..3) "Only $stock left" else "In Stock ($stock units)") else "Out of Stock"
            val createdAt = extractLong(doc, "createdAt", System.currentTimeMillis())
            val releaseOrder = extractInt(doc, "releaseOrder", (createdAt / 1000L).toInt())

            // Images: prioritize imageUrl, fallback to images array
            val singleImageUrl = (doc.get("imageUrl") as? String) ?: (doc.get("image") as? String) ?: (doc.get("primaryImage") as? String) ?: ""
            val imagesList = extractStringList(doc, "images")
            val finalImages = if (imagesList.isNotEmpty()) {
                imagesList
            } else if (singleImageUrl.isNotBlank()) {
                listOf(singleImageUrl)
            } else {
                emptyList()
            }
            val finalImageUrl = singleImageUrl.ifBlank { finalImages.firstOrNull() ?: "" }

            // Warranty
            val hasWarranty = extractBoolean(doc, "hasWarranty", false)
            val warrantyDuration = (doc.get("warrantyDuration") as? String) ?: (doc.get("warranty") as? String) ?: ""
            val warrantyDescription = (doc.get("warrantyDescription") as? String) ?: ""

            // Return Policy
            val hasReturnPolicy = extractBoolean(doc, "hasReturnPolicy", true)
            val returnTitle = (doc.get("returnTitle") as? String)?.takeIf { it.isNotBlank() }
                ?: if (hasReturnPolicy) "7-Day Return" else ""
            val returnDescription = (doc.get("returnDescription") as? String)?.takeIf { it.isNotBlank() }
                ?: if (hasReturnPolicy) "Hassle-free replacement at Udgir counter" else ""

            // Specifications
            val specs = extractSpecifications(doc)

            Product(
                id = id,
                name = name,
                brand = brand,
                category = category,
                categorySlug = categorySlug,
                price = price,
                originalPrice = originalPrice,
                rating = rating,
                reviewCount = reviewCount,
                description = description,
                specifications = specs,
                inStock = inStock,
                stockStatus = stockStatus,
                isFeatured = featured,
                isBestSeller = isBestSeller,
                isPreOwned = isPreOwned,
                conditionGrade = conditionGrade,
                batteryHealth = batteryHealth,
                hasWarranty = hasWarranty,
                warrantyDuration = warrantyDuration,
                warrantyDescription = warrantyDescription,
                showOriginalBadge = extractBoolean(doc, "showOriginalBadge", false),
                hasReturnPolicy = hasReturnPolicy,
                returnTitle = returnTitle,
                returnDescription = returnDescription,
                highlightBadge = highlightBadge,
                releaseOrder = releaseOrder,
                stock = stock,
                sku = sku,
                imageUrl = finalImageUrl,
                images = finalImages,
                spinImages = extractStringList(doc, "spinImages"),
                featured = featured,
                active = active,
                createdAt = createdAt
            )
        } catch (e: Exception) {
            Log.w(TAG, "Error parsing product doc ${doc.id}", e)
            null
        }
    }

    override fun observeCatalogueError(): Flow<String?> = catalogueStatus.asStateFlow()

    private fun currentOwner(): Boolean = runCatching {
        val user = FirebaseConfig.getAuth().currentUser
        AdminAuthService.canOpenAdmin(user?.email, user?.isEmailVerified == true)
    }.getOrDefault(false)

    private fun updateProductListenerRole() {
        val owner = currentOwner()
        if (owner != ownerCatalogueMode) {
            ownerCatalogueMode = owner
            catalogueRoleRevision++
            catalogueServerReady = false
            if (owner) {
                // Never present old customer cache as live admin inventory.
                _productsFlow.value = emptyList()
            } else {
                productsListener?.remove()
                productsListener = null
                catalogueAttempt.complete(Unit)
                _productsFlow.value = if (hasConfirmedCatalogue) lastConfirmedProducts else recoveredSdkProducts
            }
        }
        if (owner && productsListener == null) setupProductsListener()
    }

    private fun setupProductsListener() {
        productsListener?.remove()
        catalogueAttempt.complete(Unit)
        val attempt = kotlinx.coroutines.CompletableDeferred<Unit>()
        catalogueAttempt = attempt
        catalogueServerReady = false
        productsListener = firestore.collection(COLLECTION_PRODUCTS)
            .addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
                if (catalogueAttempt !== attempt || !currentOwner()) return@addSnapshotListener
                if (error != null) {
                    catalogueServerReady = false
                    productsListener?.remove()
                    productsListener = null
                    catalogueStatus.value = catalogueFailureMessage(error)
                    attempt.complete(Unit)
                    return@addSnapshotListener
                }
                if (snapshot != null && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                    val list = snapshot.documents.mapNotNull { parseProductDocument(it) }
                    if (list.size != snapshot.documents.count { it.get("archived") != true }) {
                        catalogueStatus.value = "Catalogue contains unreadable records. Saved products retained."
                        attempt.complete(Unit)
                        return@addSnapshotListener
                    }
                    catalogueServerReady = true
                    publishConfirmedCatalogue(list)
                    attempt.complete(Unit)
                }
            }
    }

    private fun catalogueFailureMessage(error: Exception): String {
        val reason = if ((error as? com.google.firebase.firestore.FirebaseFirestoreException)?.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED)
            "Firestore quota exhausted." else "Catalogue could not sync."
        val detail = when {
            _productsFlow.value.isNotEmpty() && !hasConfirmedCatalogue -> " Showing unverified cached products; list may be incomplete."
            _productsFlow.value.isNotEmpty() -> " Showing saved products; prices and stock may be outdated."
            hasConfirmedCatalogue && !ownerCatalogueMode -> " Last confirmed catalogue was empty."
            else -> " No saved products available. Refresh once the service is available."
        }
        return reason + detail
    }

    // The previous APK also used Firestore's persistent SDK cache. Recover it
    // locally on upgrades, without treating a partial cache query as a complete
    // server-confirmed list or trusting legacy demo SharedPreferences.
    private suspend fun recoverSdkCatalogue(roleRevision: Long) {
        if (hasConfirmedCatalogue || currentOwner() || recoveredSdkProducts.isNotEmpty()) return
        try {
            val snapshot = kotlinx.coroutines.withTimeout(3_000L) {
                firestore.collection(COLLECTION_PRODUCTS)
                    .get(com.google.firebase.firestore.Source.CACHE).await()
            }
            if (currentOwner() || catalogueRoleRevision != roleRevision || hasConfirmedCatalogue || snapshot.metadata.hasPendingWrites()) return
            val list = snapshot.documents.mapNotNull { doc ->
                if (doc.metadata.hasPendingWrites()) null else parseProductDocument(doc)
            }
            if (list.isNotEmpty()) {
                recoveredSdkProducts = list
                _productsFlow.value = list
                catalogueStatus.value = "Showing unverified cached products; list may be incomplete. Refresh when online."
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Log.w(TAG, "Local catalogue recovery timed out", e)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "No recoverable local catalogue", e)
        }
    }

    // Called on Main; a complete server snapshot replaces the previous snapshot,
    // including deletions and a legitimately empty catalogue.
    private fun publishConfirmedCatalogue(products: List<Product>): kotlinx.coroutines.Job {
        val now = System.currentTimeMillis()
        val revision = ++catalogueSaveRevision
        catalogueSyncedAt = now
        lastConfirmedProducts = products
        hasConfirmedCatalogue = true
        recoveredSdkProducts = emptyList()
        _productsFlow.value = products
        catalogueStatus.value = null
        localStorage.saveProducts(products)
        return serviceScope.launch {
            cacheWriteMutex.withLock {
                if (catalogueSaveRevision == revision &&
                    !localStorage.saveConfirmedCatalogue(catalogueScope, products, now)) {
                    kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                        if (catalogueSaveRevision == revision) {
                            catalogueStatus.value = "Catalogue loaded, but offline storage could not be saved."
                        }
                    }
                }
            }
        }
    }

    override fun observeProducts(): Flow<List<Product>> = _productsFlow.asStateFlow()

    override suspend fun retryCatalogue(): List<Product> = syncCatalogue(force = true)
    override suspend fun getProducts(): List<Product> = syncCatalogue(force = false)

    private suspend fun syncCatalogue(force: Boolean): List<Product> =
        kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
            catalogueSyncMutex.withLock {
                updateProductListenerRole()
                if (currentOwner()) {
                    if (force && !catalogueServerReady || productsListener == null) setupProductsListener()
                    if (!catalogueServerReady) {
                        val attempt = catalogueAttempt
                        val ready = kotlinx.coroutines.withTimeoutOrNull(20_000L) { attempt.await(); true } ?: false
                        if (!ready && !catalogueServerReady) catalogueStatus.value = "Catalogue sync timed out."
                    }
                    return@withLock _productsFlow.value
                }
                val roleRevision = catalogueRoleRevision
                recoverSdkCatalogue(roleRevision)
                if (currentOwner() || roleRevision != catalogueRoleRevision) return@withLock _productsFlow.value
                val now = System.currentTimeMillis()
                if (!force && CatalogueCachePolicy.isFresh(catalogueSyncedAt, now)) return@withLock _productsFlow.value
                val elapsed = android.os.SystemClock.elapsedRealtime()
                if (lastCatalogueAttemptElapsed != null && elapsed - lastCatalogueAttemptElapsed!! < CatalogueCachePolicy.RETRY_INTERVAL_MS) {
                    return@withLock _productsFlow.value
                }
                lastCatalogueAttemptElapsed = elapsed
                try {
                    val snapshot = kotlinx.coroutines.withTimeout(20_000L) {
                        firestore.collection(COLLECTION_PRODUCTS).get(com.google.firebase.firestore.Source.SERVER).await()
                    }
                    if (!currentOwner() && roleRevision == catalogueRoleRevision) {
                        val list = snapshot.documents.mapNotNull { parseProductDocument(it) }
                        check(list.size == snapshot.documents.count { it.get("archived") != true }) { "Unreadable catalogue records" }
                        publishConfirmedCatalogue(list).join()
                    }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    catalogueStatus.value = catalogueFailureMessage(e)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    catalogueStatus.value = catalogueFailureMessage(e)
                    Log.w(TAG, "Catalogue sync failed", e)
                }
                _productsFlow.value
            }
        }

    override suspend fun customerCodAllowed(uid: String): Boolean {
        check(uid.isNotBlank() && FirebaseConfig.getAuth().currentUser?.uid == uid)
        val result = callCustomerOrder("customerCodStatus", emptyMap()) as? Map<*, *>
        check(FirebaseConfig.getAuth().currentUser?.uid == uid)
        return result?.get("allowed") as? Boolean ?: error("Missing COD status.")
    }

    override suspend fun verifyCheckoutCart(items: List<CartItem>): List<CartItem> {
        require(items.isNotEmpty() && items.all { it.quantity in 1..99 }) { "Invalid cart. Review quantities." }
        val quantities = items.groupBy { it.product.id }.mapValues { (_, rows) -> rows.sumOf { it.quantity.toLong() } }
        val verified = mutableMapOf<String, Product>()
        for ((id, quantity) in quantities) {
            require(quantity in 1L..99L) { "Invalid quantity. Review your cart." }
            val before = _productsFlow.value
            val doc = firestore.collection(COLLECTION_PRODUCTS).document(id)
                .get(com.google.firebase.firestore.Source.SERVER).await()
            val product = if (doc.exists()) parseProductDocument(doc) else null
            // Reuse this server read when returning to the cart. Do not replace a newer catalogue.
            if (!currentOwner() && before.firstOrNull { it.id == id }.cartLimit() != product.cartLimit()) {
                _productsFlow.compareAndSet(before, before.map { old ->
                    if (old.id != id) old else product ?: old.copy(stock = 0, inStock = false)
                })
            }
            require(product != null && quantity <= product.cartLimit().toLong()) {
                "A cart item is unavailable. Remove it or reduce quantity and retry."
            }
            verified[id] = product
        }
        return items.map { it.copy(product = verified.getValue(it.product.id)) }
    }

    override suspend fun getProductById(id: String): Product? {
        return _productsFlow.value.find { it.id == id } ?: try {
            val doc = firestore.collection(COLLECTION_PRODUCTS).document(id).get().await()
            if (doc.exists()) parseProductDocument(doc) else null
        } catch (e: Exception) {
            null
        }
    }

    // A concurrent category deletion must notice assignments made after its product scan.
    private fun markAssignment(tx: com.google.firebase.firestore.Transaction, slug: String) {
        val category = _categoriesFlow.value.singleOrNull { it.slug.equals(slug, true) }
            ?: error("Select a current category before saving.")
        val ref = firestore.collection(COLLECTION_CATEGORIES).document(category.id)
        val row = tx.get(ref)
        check(row.exists() && (row.getString("slug") ?: row.id.removePrefix("cat-")).equals(slug, true)) {
            "Category changed. Refresh and retry."
        }
        tx.update(ref, "membershipVersion", java.util.UUID.randomUUID().toString())
    }

    override suspend fun createProduct(product: Product): Result<Product> {
        return try {
            require(product.stock >= 0 && product.price > 0) { "Invalid stock or price." }
            val docRef = firestore.collection(COLLECTION_PRODUCTS).document(product.id)
            val effectiveSlug = if (product.categorySlug.isNotBlank()) product.categorySlug else product.category.slug
            val imageList = storeGallery((listOf(product.primaryImage) + product.images).filter { it.isNotBlank() }.distinct())
            val uploaded = product.copy(imageUrl = imageList.firstOrNull().orEmpty(), images = imageList,
                spinImages = storeGallery(product.spinImages))
            val data = hashMapOf(
                "id" to product.id,
                "name" to product.name,
                "brand" to product.brand,
                "category" to effectiveSlug,
                "categorySlug" to effectiveSlug,
                "price" to product.price,
                "originalPrice" to product.originalPrice,
                "rating" to product.rating.toDouble(),
                "reviewCount" to product.reviewCount,
                "description" to product.description,
                "stock" to product.stock,
                "inStock" to (product.active && product.stock > 0 && product.inStock),
                "sku" to product.sku,
                "active" to product.active,
                "isActive" to product.active,
                "featured" to product.isFeatured,
                "isFeatured" to product.isFeatured,
                "imageUrl" to uploaded.primaryImage,
                "images" to imageList,
                "spinImages" to uploaded.spinImages,
                "hasWarranty" to product.hasWarranty,
                "warrantyDuration" to product.warrantyDuration,
                "warrantyDescription" to product.warrantyDescription,
                "showOriginalBadge" to product.showOriginalBadge,
                "hasReturnPolicy" to product.hasReturnPolicy,
                "returnTitle" to product.returnTitle,
                "returnDescription" to product.returnDescription,
                "specifications" to product.specifications,
                "specs" to product.specifications,
                "createdAt" to System.currentTimeMillis(),
                "updatedAt" to System.currentTimeMillis()
            )
            firestore.runTransaction { transaction ->
                check(!transaction.get(docRef).exists()) { "Product already exists." }
                markAssignment(transaction, effectiveSlug)
                transaction.set(docRef, data)
            }.await()
            Result.success(uploaded)
        } catch (e: Exception) {
            Log.e(TAG, "createProduct failed", e)
            Result.failure(e)
        }
    }

    override suspend fun updateProduct(product: Product, original: Product?): Result<Product> {
        return try {
            require(product.stock >= 0 && product.price > 0) { "Invalid stock or price." }
            val docRef = firestore.collection(COLLECTION_PRODUCTS).document(product.id)
            val effectiveSlug = if (product.categorySlug.isNotBlank()) product.categorySlug else product.category.slug
            val imageList = storeGallery((listOf(product.primaryImage) + product.images).filter { it.isNotBlank() }.distinct())
            val uploaded = product.copy(imageUrl = imageList.firstOrNull().orEmpty(), images = imageList,
                spinImages = storeGallery(product.spinImages))
            val updates = hashMapOf<String, Any>(
                "id" to product.id,
                "name" to product.name,
                "brand" to product.brand,
                "category" to effectiveSlug,
                "categorySlug" to effectiveSlug,
                "price" to product.price,
                "originalPrice" to product.originalPrice,
                "description" to product.description,
                "sku" to product.sku,
                "featured" to product.isFeatured,
                "isFeatured" to product.isFeatured,
                "imageUrl" to uploaded.primaryImage,
                "images" to imageList,
                "spinImages" to uploaded.spinImages,
                "hasWarranty" to product.hasWarranty,
                "warrantyDuration" to product.warrantyDuration,
                "warrantyDescription" to product.warrantyDescription,
                "showOriginalBadge" to product.showOriginalBadge,
                "hasReturnPolicy" to product.hasReturnPolicy,
                "returnTitle" to product.returnTitle,
                "returnDescription" to product.returnDescription,
                "specifications" to product.specifications,
                "specs" to product.specifications,
                "updatedAt" to System.currentTimeMillis()
            )
            val saved = firestore.runTransaction { transaction ->
                val snapshot = transaction.get(docRef)
                val current = parseProductDocument(snapshot) ?: error("Product no longer exists.")
                check(original == null || original.categorySlug == current.categorySlug) { "Category changed. Reopen product." }
                val inventory = com.example.model.InventoryEdit.resolve(current, uploaded, original)
                if (original != null && (original.stock != product.stock || original.active != product.active)) {
                    updates["stock"] = inventory.stock
                    updates["active"] = inventory.active
                    updates["isActive"] = inventory.active
                    updates["inStock"] = inventory.inStock
                    updates["stockStatus"] = inventory.stockStatus
                }
                // Reuse the transaction's authoritative read. Only skip
                // the write if all intended catalogue fields already match.
                val changed = updates.any { (key, expected) ->
                    if (key == "updatedAt") false
                    else {
                        val actual = snapshot.get(key)
                        !snapshot.contains(key) || when {
                            actual is Number && expected is Number -> actual.toDouble() != expected.toDouble()
                            else -> actual != expected
                        }
                    }
                }
                if (changed && !effectiveSlug.equals(current.categorySlug, true)) markAssignment(transaction, effectiveSlug)
                if (changed) transaction.set(docRef, updates, SetOptions.merge())
                inventory
            }.await()
            Result.success(saved)
        } catch (e: Exception) {
            Log.e(TAG, "updateProduct failed", e)
            Result.failure(e)
        }
    }

    override suspend fun deleteProduct(id: String): Result<Boolean> {
        return try {
            firestore.collection(COLLECTION_PRODUCTS).document(id).update(mapOf(
                "archived" to true, "active" to false, "isActive" to false, "inStock" to false,
                "updatedAt" to System.currentTimeMillis()
            )).await()
            Result.success(true)
        } catch (e: Exception) {
            Log.e(TAG, "deleteProduct failed", e)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // ORDERS
    // -------------------------------------------------------------
    override suspend fun retryAdminOrders() {
        val auth = FirebaseConfig.getAuth()
        val user = auth.currentUser ?: return
        if (AdminAuthService.verifyAdminAuthorization(user) && auth.currentUser?.uid == user.uid) {
            setupOrdersListener()
        }
    }

    private fun setupOrdersListener() {
        if (FirebaseConfig.getAuth().currentUser == null) return
        ordersListener?.remove()
        ordersListener = firestore.collection(COLLECTION_ORDERS)
            .addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Orders listener error", error)
                    _orderSyncError.value = if (error.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        "Orders sync denied. Sign in using the verified shop-owner account."
                    } else {
                        "Orders sync failed. Check your connection and tap Retry."
                    }
                    _ordersFlow.value = emptyList() // Never present cached orders as a live admin feed.
                    return@addSnapshotListener
                }

                if (snapshot != null && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                    _orderSyncError.value = null
                    // Sort after loading so older orders without timestamps remain visible.
                    val orderList = snapshot.documents
                        .sortedByDescending { orderTimestamp(it.get("createdAt")) ?: Long.MIN_VALUE }
                        .mapNotNull { parseShopOrder(it) }
                    _ordersFlow.value = orderList
                    localStorage.saveOrders(orderList)
                }
            }
    }

    private fun orderTimestamp(value: Any?): Long? = when (value) {
        is Number -> value.toLong()
        is com.google.firebase.Timestamp -> value.toDate().time
        else -> null
    }

    private fun parseShopOrder(doc: com.google.firebase.firestore.DocumentSnapshot): ShopOrder? {
        return try {
            val orderId = doc.getString("id") ?: doc.id
            val customerName = doc.getString("customerName") ?: "Customer"
            val mobileNumber = doc.getString("phone") ?: ""
            val address = doc.getString("address") ?: ""
            val city = doc.getString("city") ?: ""
            val state = doc.getString("state") ?: ""
            val pinCode = doc.getString("pinCode") ?: doc.getString("pincode").orEmpty()
            val subtotal = doc.getLong("subtotal")?.toInt() ?: 0
            val deliveryFee = doc.getLong("deliveryCharge")?.toInt() ?: 0
            val totalAmount = doc.getLong("total")?.toInt() ?: (subtotal + deliveryFee)
            val deliveryOption = doc.getString("deliveryMethod") ?: doc.getString("deliveryType") ?: "Standard Delivery"
            val paymentMethod = doc.getString("paymentMethod") ?: "Cash on Delivery"
            val status = doc.getString("orderStatus") ?: doc.getString("status") ?: "Pending"
            val orderDate = doc.getString("orderDate") ?: "Today"

            // Reconstruct cart items if available
            val rawItems = doc.get("items") as? List<Map<String, Any>>
            val cartItems = rawItems?.mapNotNull { itemMap ->
                val pName = itemMap["name"] as? String ?: return@mapNotNull null
                val pPrice = (itemMap["price"] as? Number)?.toInt() ?: 0
                val qty = (itemMap["quantity"] as? Number)?.toInt() ?: 1
                val pId = (itemMap["id"] as? String).orEmpty()
                val storedImageUrl = usableOrderPhoto(itemMap["imageUrl"] as? String)
                val pBrand = (itemMap["brand"] as? String)?.trim().orEmpty().ifBlank { "SK Mobile" }
                val matchedProd = findOrderCatalogProduct(pId, pName, _productsFlow.value)
                val prod = if (matchedProd != null) {
                    val effectiveImage = storedImageUrl.ifBlank { orderProductPhoto(matchedProd) }
                    matchedProd.copy(
                        price = if (pPrice > 0) pPrice else matchedProd.price,
                        imageUrl = effectiveImage
                    )
                } else {
                    Product(
                        id = pId.ifBlank { "PROD-GEN" },
                        name = pName,
                        brand = pBrand,
                        category = ProductCategory.MOBILE_PHONES,
                        price = pPrice,
                        originalPrice = pPrice,
                        rating = 4.5f,
                        reviewCount = 0,
                        description = "",
                        specifications = emptyMap(),
                        imageUrl = storedImageUrl
                    )
                }
                val color = (itemMap["color"] as? String)?.ifBlank { "Default" } ?: "Default"
                CartItem(product = prod, quantity = qty, selectedColor = color)
            } ?: emptyList()

            val pGatewayRef = doc.getString("paymentGatewayRef").orEmpty()
            val bSettlementStatus = doc.getString("bankSettlementStatus") ?: "Unsettled"
            val idempKey = doc.getString("idempotencyKey").orEmpty()
            val custUid = doc.getString("customerId").orEmpty()
            val tStatus = doc.getString("paymentStatus").orEmpty()
            val lastUpdated = orderTimestamp(doc.get("updatedAt")) ?: orderTimestamp(doc.get("createdAt")) ?: System.currentTimeMillis()
            val cancellationReason = doc.getString("cancellationReason")
            val trackingNumber = doc.getString("trackingNumber")
            val estimatedDeliveryDate = doc.getString("estimatedDeliveryDate")

            // Parse status history
            val rawHistory = doc.get("statusHistory") as? List<Map<String, Any?>>
            val parsedHistory = rawHistory?.map { OrderStatusHistoryEntry.fromMap(it) } ?: emptyList()
            val statusHistory = if (parsedHistory.isEmpty()) {
                listOf(
                    OrderStatusHistoryEntry(
                        status = if (status.isNotBlank()) status else "Order Placed",
                        timestamp = orderTimestamp(doc.get("createdAt")) ?: System.currentTimeMillis(),
                        note = "Order placed successfully",
                        updatedBy = "Customer"
                    )
                )
            } else {
                parsedHistory
            }

            ShopOrder(
                orderId = orderId,
                items = cartItems,
                subtotal = subtotal,
                discount = doc.getLong("discount")?.toInt() ?: 0,
                deliveryFee = deliveryFee,
                totalAmount = totalAmount,
                customerName = customerName,
                mobileNumber = mobileNumber,
                address = address,
                city = city,
                state = state,
                pinCode = pinCode,
                deliveryOption = deliveryOption,
                paymentMethod = paymentMethod,
                orderDate = orderDate,
                status = status,
                customerUid = custUid,
                paymentGatewayRef = pGatewayRef,
                transactionStatus = tStatus,
                bankSettlementStatus = bSettlementStatus,
                idempotencyKey = idempKey,
                statusHistory = statusHistory,
                lastUpdated = lastUpdated,
                cancellationReason = cancellationReason,
                trackingNumber = trackingNumber,
                estimatedDeliveryDate = estimatedDeliveryDate,
                couponCode = doc.getString("couponCode").orEmpty(),
                offerCampaignId = doc.getString("offerCampaignId").orEmpty(),
                recordedCreatedAt = orderTimestamp(doc.get("createdAt")),
                paymentCollectedAt = orderTimestamp(doc.get("paymentCollectedAt")),
                paymentCollectedBy = doc.getString("paymentCollectedBy").orEmpty()
            )
        } catch (e: Exception) {
            Log.w(TAG, "Error parsing order document: ${doc.id}", e)
            null
        }
    }

    override fun observeOrderSyncError(): Flow<String?> = _orderSyncError.asStateFlow()
    override fun observeOrders(): Flow<List<ShopOrder>> = _ordersFlow.asStateFlow()

    override fun observeCustomerOrders(customerId: String): Flow<List<ShopOrder>> = callbackFlow {
        if (customerId.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }

        val listener = firestore.collection(COLLECTION_ORDERS)
            .whereEqualTo("customerId", customerId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "observeCustomerOrders error: ${error.message}", error)
                    val localOrders = localStorage.loadOrders().filter {
                        it.customerUid.equals(customerId, ignoreCase = true) ||
                        it.customerId.equals(customerId, ignoreCase = true)
                    }
                    trySend(localOrders)
                    return@addSnapshotListener
                }
                val orders = snapshot?.documents?.mapNotNull { parseShopOrder(it) } ?: emptyList()
                trySend(orders)
            }

        awaitClose { listener.remove() }
    }

    override suspend fun getOrders(): List<ShopOrder> = _ordersFlow.value

    override suspend fun getCustomerOrders(customerId: String): List<ShopOrder> {
        if (customerId.isBlank()) return emptyList()
        return try {
            val snapshot = firestore.collection(COLLECTION_ORDERS)
                .whereEqualTo("customerId", customerId)
                .get()
                .await()
            val orders = snapshot.documents.mapNotNull { parseShopOrder(it) }
            orders
        } catch (e: Exception) {
            Log.w(TAG, "getCustomerOrders failed from Firestore, falling back to local storage", e)
            localStorage.loadOrders().filter {
                it.customerUid.equals(customerId, ignoreCase = true) ||
                it.customerId.equals(customerId, ignoreCase = true)
            }
        }
    }

    override suspend fun getOrderById(id: String): ShopOrder? = _ordersFlow.value.find { it.id == id }

    private val orderFunctions by lazy { com.google.firebase.functions.FirebaseFunctions.getInstance() }
    private val stagingHttp by lazy { okhttp3.OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build() }

    private suspend fun callCustomerOrder(name: String, payload: Map<String, Any?>, owner: String? = null): Any? {
        val auth = FirebaseConfig.getAuth()
        val user = auth.currentUser ?: error("Sign in first.")
        check(owner == null || owner == user.uid) { "Customer account changed. Reopen the form." }
        val endpoint = com.example.BuildConfig.ORDER_API
        if (endpoint.isBlank()) {
            try {
                return orderFunctions.getHttpsCallable(name).call(payload).await().data
            } catch (e: com.google.firebase.functions.FirebaseFunctionsException) {
                if ((e.details as? Map<*, *>)?.get("code") == "CHECKOUT_CHANGED") throw CheckoutChangedException()
                throw e
            }
        }
        val uri = java.net.URI(endpoint)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null)
        val token = user.getIdToken(false).await().token ?: error("Authentication unavailable.")
        check(auth.currentUser?.uid == user.uid) { "Customer account changed. Reopen the form." }
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            val path = when (name) {
                "customerCodStatus" -> "/orders/cod-status"
                "createStoreOrder" -> "/orders"
                "createOfferOrder" -> "/orders/offer"
                "cancelStoreOrder" -> "/orders/cancel"
                "updateOrderStatus" -> "/orders/status"
                "createRepair" -> "/repairs"
                "updateRepairStatus" -> "/repairs/status"
                else -> error("Unsupported operation")
            }
            val url = java.net.URI("https", null, uri.host, uri.port, path, null, null).toString()
            val moshi = com.squareup.moshi.Moshi.Builder().build()
            val adapter = moshi.adapter(Any::class.java)
            val body = adapter.toJson(payload).toRequestBody("application/json".toMediaType())
            val request = okhttp3.Request.Builder().url(url).header("Authorization", "Bearer " + token).post(body).build()
            stagingHttp.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 409) {
                    val detail = adapter.fromJson(response.body?.string().orEmpty()) as? Map<*, *>
                    if (detail?.get("code") == "CUSTOMER_BLOCKED") throw OrderConfirmationException("Account blocked for new requests. Contact SK Mobile.")
                    if (detail?.get("code") == "CHECKOUT_CHANGED") throw CheckoutChangedException()
                }
                if (!response.isSuccessful) error("Order service unavailable or request rejected.")
                val parsed = adapter.fromJson(response.body?.string() ?: error("Missing response")) as? Map<*, *>
                parsed?.get("data") ?: error("Missing confirmation")
            }
        }
    }

    private fun checkoutDetails(order: ShopOrder) = listOf(
        order.items.map { listOf(it.product.id, it.quantity, it.selectedColor, it.product.price) },
        order.totalAmount,
        order.customerName, order.mobileNumber, order.address, order.city, order.state,
        order.pinCode, order.deliveryOption, order.paymentMethod, order.couponCode
    )

    private suspend fun verifyOrderConfirmation(order: ShopOrder) {
        val verified = try {
            val document = firestore.collection(COLLECTION_ORDERS).document(order.orderId)
                .get(com.google.firebase.firestore.Source.SERVER).await()
            document.exists() && document.getString("customerId") == order.customerUid
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Order confirmation read failed", e)
            false
        }
        if (!verified) {
            throw OrderConfirmationException("Order sent. Confirmation pending. Tap Place Order again to check the same order.")
        }
    }

    override suspend fun acknowledgeOrderConfirmation(order: ShopOrder) {
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            if (localStorage.loadPendingOrderConfirmation(order.customerUid)?.orderId == order.orderId) {
                localStorage.clearPendingOrderConfirmation(order.customerUid)
            }
            localStorage.releaseOrderAttempt(catalogueScope, order)
        }
    }

    override suspend fun createOrder(order: ShopOrder): Result<ShopOrder> =
        kotlinx.coroutines.withContext(Dispatchers.IO) { submitOrder(order) }

    private suspend fun submitOrder(order: ShopOrder): Result<ShopOrder> {
        return try {
            val pending = localStorage.loadPendingOrderConfirmation(order.customerUid)
            if (pending != null) {
                verifyOrderConfirmation(pending)
                if (checkoutDetails(pending) != checkoutDetails(order)) {
                    localStorage.releaseOrderAttempt(catalogueScope, pending)
                    localStorage.clearPendingOrderConfirmation(order.customerUid)
                    throw OrderConfirmationException("Previous order ${pending.orderId} is confirmed. Check My Orders before submitting your updated cart.")
                }
                return Result.success(pending)
            }

            val attemptId = localStorage.reserveOrderAttempt(catalogueScope, order)
            val items = order.items.map { item ->
                mapOf("id" to item.product.id, "quantity" to item.quantity, "color" to item.selectedColor,
                    "expectedPrice" to item.product.price)
            }
            val payload = mapOf(
                "orderId" to attemptId, "customerName" to order.customerName,
                "phone" to order.mobileNumber, "address" to order.address, "city" to order.city,
                "state" to order.state, "pinCode" to order.pinCode, "deliveryMethod" to order.deliveryOption,
                "paymentMethod" to order.paymentMethod, "items" to items, "total" to order.totalAmount,
                "couponCode" to order.couponCode, "offerExpectedTotal" to order.offerExpectedTotal
            )
            val response = callCustomerOrder(if (order.couponCode.isBlank()) "createStoreOrder" else "createOfferOrder", payload, order.customerUid) as? Map<*, *>
                ?: error("Order confirmation is missing.")
            check(response["id"] == attemptId && response["customerId"] == order.customerUid) { "Unexpected order confirmation." }
            val total = (response["total"] as? Number)?.toInt() ?: error("Order total is missing.")
            val lines = response["items"] as? List<*> ?: error("Order items are missing.")
            val prices = lines.associate { line ->
                val item = line as? Map<*, *> ?: error("Order item is invalid.")
                item["id"] to ((item["price"] as? Number)?.toInt() ?: error("Order item price is missing."))
            }
            val confirmedItems = order.items.map { item ->
                val price = prices[item.product.id] ?: error("Order item is missing.")
                item.copy(product = item.product.copy(price = price))
            }
            val confirmed = order.copy(orderId = attemptId, idempotencyKey = attemptId, paymentGatewayRef = "COD-$attemptId", items = confirmedItems, subtotal = (response["subtotal"] as? Number)?.toInt() ?: total,
                discount = (response["discount"] as? Number)?.toInt() ?: 0,
                deliveryFee = 0, totalAmount = total, couponCode = response["couponCode"] as? String ?: "",
                offerCampaignId = response["offerCampaignId"] as? String ?: "")
            if (!localStorage.savePendingOrderConfirmation(order.customerUid, confirmed)) {
                Log.w(TAG, "Could not persist pending order confirmation")
            }
            verifyOrderConfirmation(confirmed)
            Result.success(confirmed)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.e(TAG, "createOrder failed", e)
            Result.failure(e)
        }
    }

    override suspend fun updateOrderStatus(id: String, status: String): Result<ShopOrder> {
        return updateOrderStatusWithHistory(id = id, status = status, note = "", updatedBy = "Admin")
    }

    override suspend fun updateOrderStatusWithHistory(
        id: String,
        status: String,
        note: String,
        updatedBy: String
    ): Result<ShopOrder> {
        if (status == "Cancelled") return cancelOrder(id, note, "ADMIN")
        val newEntry = OrderStatusHistoryEntry(
            status = status,
            timestamp = System.currentTimeMillis(),
            note = note.ifBlank { "Status updated to $status" },
            updatedBy = updatedBy
        )

        return try {
            if (com.example.BuildConfig.ORDER_API.isNotBlank()) {
                val stage = when (OrderTrackingStage.fromStatus(status)) {
                    OrderTrackingStage.ORDER_CONFIRMED -> "Confirmed"
                    OrderTrackingStage.PREPARING -> "Processing"
                    OrderTrackingStage.OUT_FOR_DELIVERY -> "Shipped"
                    OrderTrackingStage.DELIVERED -> "Delivered"
                    else -> error("Unsupported order status")
                }
                val result = callCustomerOrder("updateOrderStatus",
                    mapOf("orderId" to id, "status" to stage, "note" to note)) as? Map<*, *>
                check(result?.get("orderId") == id && result?.get("orderStatus") == stage) { "Missing status confirmation" }
            } else {
                val docRef = firestore.collection(COLLECTION_ORDERS).document(id)
                docRef.update(
                    mapOf(
                        "orderStatus" to status,
                        "updatedAt" to System.currentTimeMillis(),
                        "statusHistory" to FieldValue.arrayUnion(newEntry.toMap())
                    )
                ).await()
            }

            val existing = _ordersFlow.value.find { it.id == id }
            val updated = existing?.copy(
                status = status,
                lastUpdated = System.currentTimeMillis(),
                statusHistory = existing.statusHistory + newEntry
            ) ?: ShopOrder(
                orderId = id,
                items = emptyList(),
                subtotal = 0,
                discount = 0,
                deliveryFee = 0,
                totalAmount = 0,
                customerName = "Customer",
                mobileNumber = "",
                address = "",
                deliveryOption = "Standard",
                paymentMethod = "COD",
                orderDate = "Today",
                status = status,
                statusHistory = listOf(newEntry),
                lastUpdated = System.currentTimeMillis()
            )

            val list = _ordersFlow.value.map { if (it.id == id) updated else it }
            _ordersFlow.value = list
            localStorage.saveOrders(list)

            val custId = updated.customerUid.ifBlank { updated.customerId }
            if (custId.isNotBlank() && com.example.BuildConfig.ORDER_API.isBlank()) {
                val notif = AppNotification.createOrderNotification(updated.orderId, custId, status, updated.orderDate)
                serviceScope.launch { createNotification(notif) }
            }
            Result.success(updated)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.e(TAG, "updateOrderStatusWithHistory failed", e)
            Result.failure(e)
        }
    }

    override suspend fun recordOrderPayment(id: String): Result<Unit> {
        return try {
            val user = FirebaseConfig.getAuth().currentUser ?: error("Sign in as shop owner.")
            check(AdminAuthService.verifyAdminAuthorization(user)) { "Shop owner required." }
            val doc = firestore.collection(COLLECTION_ORDERS).document(id)
            kotlinx.coroutines.withTimeout(30000) {
                firestore.runTransaction { transaction ->
                    check(FirebaseConfig.getAuth().currentUser?.uid == user.uid) { "Account changed." }
                    val order = parseShopOrder(transaction.get(doc)) ?: error("Order unavailable.")
                    if (com.example.admin.model.SalesAccounting.isReceived(order)) return@runTransaction Unit
                    check(com.example.admin.model.SalesAccounting.canRecord(order)) { "Only eligible delivered COD orders can be recorded." }
                    transaction.update(doc, mapOf("paymentStatus" to "Paid", "paymentCollectedBy" to user.uid,
                        "paymentCollectedAt" to FieldValue.serverTimestamp()))
                    Unit
                }.await()
                val confirmed = parseShopOrder(doc.get(com.google.firebase.firestore.Source.SERVER).await())
                check(confirmed != null && com.example.admin.model.SalesAccounting.isReceived(confirmed)) { "Payment confirmation pending." }
            }
            Result.success(Unit)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Result.failure(IllegalStateException("Payment confirmation timed out. Refresh before retrying."))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(e)
        }
    }

    override suspend fun cancelOrder(id: String, reason: String, customerId: String): Result<ShopOrder> {
        return try {
            callCustomerOrder("cancelStoreOrder", mapOf("orderId" to id, "reason" to reason))
            val doc = firestore.collection(COLLECTION_ORDERS).document(id)
                .get(com.google.firebase.firestore.Source.SERVER).await()
            Result.success(parseShopOrder(doc) ?: error("Order confirmation is unavailable."))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.e(TAG, "cancelOrder failed", e)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // REPAIRS
    // -------------------------------------------------------------
    private fun setupRepairsListener(customerUid: String? = null) {
        if (FirebaseConfig.getAuth().currentUser == null) return
        repairsListener?.remove()
        val collection = firestore.collection(COLLECTION_REPAIRS)
        val query = if (customerUid == null) collection else collection.whereEqualTo("customerId", customerUid)
        repairsListener = query.addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Repairs listener error", error)
                    _repairsFlow.value = emptyList()
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    val repairList = snapshot.documents.mapNotNull { doc ->
                        try {
                            val bookingId = doc.getString("id") ?: doc.id
                            val customerName = doc.getString("customerName") ?: ""
                            val mobileNumber = doc.getString("phone") ?: ""
                            val brand = doc.getString("brand") ?: ""
                            val model = doc.getString("model") ?: ""
                            val problem = doc.getString("problem") ?: ""
                            val pickupRequired = doc.getBoolean("pickupRequired") ?: false
                            val address = doc.getString("address") ?: ""
                            val preferredDate = doc.getString("preferredDate")?.takeIf { it.isNotBlank() } ?: doc.getString("preferredSlot").orEmpty()
                            val additionalDetails = doc.getString("notes") ?: ""
                            val status = doc.getString("repairStatus") ?: "Requested"
                            val estimatedCost = doc.getString("estimatedCost").orEmpty()
                            val timestamp = when (val createdAt = doc.get("createdAt")) {
                                is com.google.firebase.Timestamp -> createdAt.toDate().time
                                is Number -> createdAt.toLong()
                                else -> 0L
                            }

                            RepairBooking(
                                bookingId = bookingId,
                                customerName = customerName,
                                mobileNumber = mobileNumber,
                                brand = brand,
                                model = model,
                                problem = problem,
                                pickupRequired = pickupRequired,
                                address = address,
                                preferredDate = preferredDate,
                                additionalDetails = additionalDetails,
                                status = status,
                                estimatedCost = estimatedCost,
                                bookingTimestamp = timestamp,
                                customerUid = doc.getString("customerId").orEmpty()
                            )
                        } catch (e: Exception) {
                            null
                        }
                    }
                    _repairsFlow.value = repairList
                    localStorage.saveRepairBookings(repairList)
                }
            }
    }

    override fun observeRepairBookings(): Flow<List<RepairBooking>> = _repairsFlow.asStateFlow()

    override suspend fun getRepairBookings(): List<RepairBooking> = _repairsFlow.value

    override suspend fun getRepairBookingById(id: String): RepairBooking? = _repairsFlow.value.find { it.id == id }

    override suspend fun createRepairBooking(booking: RepairBooking): Result<RepairBooking> {
        val currentUid = try { FirebaseConfig.getAuth().currentUser?.uid } catch (e: Exception) { null }
        if (currentUid.isNullOrBlank() || booking.customerUid != currentUid) {
            return Result.failure(IllegalStateException("Sign in with your account and reopen the repair form."))
        }
        val effectiveCustomerId = currentUid
        val normalizedBooking = booking

        return try {
            val docRef = firestore.collection(COLLECTION_REPAIRS).document(normalizedBooking.bookingId)
            val data = hashMapOf(
                "id" to normalizedBooking.bookingId,
                "customerId" to effectiveCustomerId,
                "customerName" to normalizedBooking.customerName,
                "phone" to normalizedBooking.mobileNumber,
                "brand" to normalizedBooking.brand,
                "model" to normalizedBooking.model,
                "problem" to normalizedBooking.problem,
                "pickupRequired" to normalizedBooking.pickupRequired,
                "address" to normalizedBooking.address,
                "preferredDate" to normalizedBooking.preferredDate,
                "estimatedCost" to "",
                "repairStatus" to (if (normalizedBooking.status.isNotBlank()) normalizedBooking.status else "Requested"),
                "notes" to normalizedBooking.additionalDetails,
                "createdAt" to normalizedBooking.bookingTimestamp
            )
            val confirmedBooking = if (com.example.BuildConfig.ORDER_API.isNotBlank()) {
                val response = callCustomerOrder("createRepair", data + mapOf("bookingId" to normalizedBooking.bookingId), currentUid) as? Map<*, *> ?: error("Missing repair confirmation")
                normalizedBooking.copy(status = response["repairStatus"] as? String ?: error("Missing repair status"), estimatedCost = (response["estimatedCost"] as? String).orEmpty().ifBlank { "Estimate Pending" })
            } else {
                docRef.set(data).await()
                normalizedBooking.copy(estimatedCost = "")
            }

            if (FirebaseConfig.getAuth().currentUser?.uid != currentUid) return Result.success(confirmedBooking)
            updateCustomerStats(
                customerId = currentUid,
                customerName = normalizedBooking.customerName,
                phone = normalizedBooking.mobileNumber,
                address = normalizedBooking.address,
                orderAmount = 0,
                isOrder = false
            )

            if (FirebaseConfig.getAuth().currentUser?.uid != currentUid) return Result.success(confirmedBooking)
            val updated = listOf(confirmedBooking) + _repairsFlow.value.filterNot { it.bookingId == normalizedBooking.bookingId }
            _repairsFlow.value = updated
            localStorage.saveRepairBookings(updated)

            Result.success(confirmedBooking)
        } catch (e: Exception) {
            if (com.example.BuildConfig.ORDER_API.isNotBlank()) return Result.failure(e)
            Log.e(TAG, "createRepairBooking failed in Firestore, saving locally", e)
            val updated = listOf(normalizedBooking) + _repairsFlow.value.filterNot { it.bookingId == normalizedBooking.bookingId }
            _repairsFlow.value = updated
            localStorage.saveRepairBookings(updated)
            Result.success(normalizedBooking)
        }
    }

    override suspend fun updateRepairStatus(id: String, status: String, cost: String?): Result<RepairBooking> {
        return try {
            val docRef = firestore.collection(COLLECTION_REPAIRS).document(id)
            val updates = mutableMapOf<String, Any>(
                "repairStatus" to status,
                "updatedAt" to System.currentTimeMillis()
            )
            if (cost != null) updates["estimatedCost"] = cost
            if (com.example.BuildConfig.ORDER_API.isNotBlank()) {
                val payload = mutableMapOf<String, Any?>("bookingId" to id, "status" to status)
                if (cost != null) payload["estimatedCost"] = cost
                callCustomerOrder("updateRepairStatus", payload)
            } else {
                docRef.update(updates).await()
            }

            val existing = _repairsFlow.value.find { it.id == id }
            if (existing != null) {
                val updated = existing.copy(status = status, estimatedCost = cost ?: existing.estimatedCost)
                val custId = updated.customerUid.ifBlank { updated.customerId }
                if (custId.isNotBlank() && com.example.BuildConfig.ORDER_API.isBlank()) {
                    val notif = AppNotification.createRepairNotification(
                        updated.bookingId, custId, status, updated.brand, updated.model, cost ?: updated.estimatedCost
                    )
                    serviceScope.launch { createNotification(notif) }
                }
                Result.success(updated)
            } else {
                Result.failure(NoSuchElementException("Repair booking $id not found"))
            }
        } catch (e: Exception) {
            if (com.example.BuildConfig.ORDER_API.isNotBlank()) return Result.failure(e)
            Log.e(TAG, "updateRepairStatus failed", e)
            val existing = _repairsFlow.value.find { it.id == id }
            if (existing != null) {
                val updated = existing.copy(status = status, estimatedCost = cost ?: existing.estimatedCost)
                val list = _repairsFlow.value.map { if (it.id == id) updated else it }
                _repairsFlow.value = list
                localStorage.saveRepairBookings(list)
                val custId = updated.customerUid.ifBlank { updated.customerId }
                if (custId.isNotBlank() && com.example.BuildConfig.ORDER_API.isBlank()) {
                    val notif = AppNotification.createRepairNotification(
                        updated.bookingId, custId, status, updated.brand, updated.model, cost ?: updated.estimatedCost
                    )
                    serviceScope.launch { createNotification(notif) }
                }
                Result.success(updated)
            } else {
                Result.failure(e)
            }
        }
    }

    // -------------------------------------------------------------
    // OLD PHONE REQUESTS
    // -------------------------------------------------------------
    private fun setupOldPhonesListener() {
        if (FirebaseConfig.getAuth().currentUser == null) return
        oldPhonesListener?.remove()
        oldPhonesListener = firestore.collection(COLLECTION_OLD_PHONES)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Old phones listener error", error)
                    if (_oldPhonesFlow.value.isEmpty()) {
                        _oldPhonesFlow.value = localStorage.loadSellRequests()
                    }
                    return@addSnapshotListener
                }

                if (snapshot != null) {
                    val requests = snapshot.documents.mapNotNull { doc ->
                        try {
                            val id = doc.getString("id") ?: doc.id
                            val customerName = doc.getString("customerName") ?: ""
                            val phone = doc.getString("phone") ?: ""
                            val brand = doc.getString("brand") ?: ""
                            val model = doc.getString("model") ?: ""
                            val storage = doc.getString("storage") ?: ""
                            val condition = doc.getString("condition") ?: ""
                            val expectedPrice = doc.getString("expectedPrice") ?: "₹0"
                            val address = doc.getString("address") ?: ""
                            val minQuote = doc.getLong("minQuote")?.toInt() ?: 4000
                            val maxQuote = doc.getLong("maxQuote")?.toInt() ?: 6000
                            val status = doc.getString("status") ?: "Valuation Generated"
                            val timestamp = doc.getLong("createdAt") ?: System.currentTimeMillis()

                            SellRequest(
                                requestId = id,
                                customerName = customerName,
                                mobileNumber = phone,
                                brand = brand,
                                model = model,
                                storage = storage,
                                condition = condition,
                                expectedPrice = expectedPrice,
                                address = address,
                                estimatedQuoteMin = minQuote,
                                estimatedQuoteMax = maxQuote,
                                status = status,
                                timestamp = timestamp
                            )
                        } catch (e: Exception) {
                            null
                        }
                    }
                    _oldPhonesFlow.value = requests
                    localStorage.saveSellRequests(requests)
                }
            }
    }

    override fun observeOldPhoneRequests(): Flow<List<SellRequest>> = _oldPhonesFlow.asStateFlow()

    override suspend fun getOldPhoneRequests(): List<SellRequest> = _oldPhonesFlow.value

    override suspend fun createOldPhoneRequest(request: SellRequest): Result<SellRequest> {
        return try {
            val docRef = firestore.collection(COLLECTION_OLD_PHONES).document(request.requestId)
            val currentUid = try { FirebaseConfig.getAuth().currentUser?.uid } catch (e: Exception) { null }
            val effectiveCustomerId = if (request.customerUid.isNotBlank()) request.customerUid else (currentUid ?: request.customerId)

            val data = hashMapOf(
                "id" to request.requestId,
                "customerId" to effectiveCustomerId,
                "customerName" to request.customerName,
                "phone" to request.mobileNumber,
                "brand" to request.brand,
                "model" to request.model,
                "storage" to request.storage,
                "condition" to request.condition,
                "expectedPrice" to request.expectedPrice,
                "address" to request.address,
                "minQuote" to request.estimatedQuoteMin,
                "maxQuote" to request.estimatedQuoteMax,
                "status" to request.status,
                "createdAt" to request.timestamp
            )
            docRef.set(data).await()
            Result.success(request)
        } catch (e: Exception) {
            Log.e(TAG, "createOldPhoneRequest failed, saving locally", e)
            val updated = listOf(request) + _oldPhonesFlow.value
            _oldPhonesFlow.value = updated
            localStorage.saveSellRequests(updated)
            Result.success(request)
        }
    }

    override suspend fun updateOldPhoneRequest(
        id: String,
        status: String,
        offerMin: Int?,
        offerMax: Int?
    ): Result<SellRequest> {
        return try {
            val docRef = firestore.collection(COLLECTION_OLD_PHONES).document(id)
            val updates = mutableMapOf<String, Any>(
                "status" to status,
                "updatedAt" to System.currentTimeMillis()
            )
            if (offerMin != null) updates["minQuote"] = offerMin
            if (offerMax != null) updates["maxQuote"] = offerMax
            docRef.update(updates).await()

            val existing = _oldPhonesFlow.value.find { it.id == id }
            if (existing != null) {
                val updated = existing.copy(
                    status = status,
                    estimatedQuoteMin = offerMin ?: existing.estimatedQuoteMin,
                    estimatedQuoteMax = offerMax ?: existing.estimatedQuoteMax
                )
                Result.success(updated)
            } else {
                Result.failure(NoSuchElementException("Sell request $id not found"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "updateOldPhoneRequest failed", e)
            val existing = _oldPhonesFlow.value.find { it.id == id }
            if (existing != null) {
                val updated = existing.copy(status = status)
                val list = _oldPhonesFlow.value.map { if (it.id == id) updated else it }
                _oldPhonesFlow.value = list
                localStorage.saveSellRequests(list)
                Result.success(updated)
            } else {
                Result.failure(e)
            }
        }
    }

    // -------------------------------------------------------------
    // CUSTOMERS
    // -------------------------------------------------------------
    private suspend fun updateCustomerStats(
        customerId: String,
        customerName: String,
        phone: String,
        address: String,
        orderAmount: Int,
        isOrder: Boolean
    ) {
        val currentUser = try { FirebaseConfig.getAuth().currentUser } catch (e: Exception) { null }
        if (phone.isBlank() || currentUser?.uid != customerId) return
        try {
            val docRef = firestore.collection(COLLECTION_CUSTOMERS).document(customerId)
            val doc = docRef.get().await()
            if (FirebaseConfig.getAuth().currentUser?.uid != customerId) return

            if (doc.exists()) {
                val existingOrders = doc.getLong("totalOrders")?.toInt() ?: 0
                val existingRepairs = doc.getLong("totalRepairs")?.toInt() ?: 0
                val existingSpent = doc.getLong("totalSpent")?.toInt() ?: 0

                val updates = hashMapOf<String, Any>(
                    "totalOrders" to (if (isOrder) existingOrders + 1 else existingOrders),
                    "totalRepairs" to (if (!isOrder) existingRepairs + 1 else existingRepairs),
                    "totalSpent" to (existingSpent + orderAmount),
                    "lastActivity" to "Today"
                )
                docRef.update(updates).await()
            } else {
                val newCustomer = hashMapOf(
                    "id" to customerId,
                    "name" to customerName,
                    "phone" to phone,
                    "address" to address,
                    "totalOrders" to (if (isOrder) 1 else 0),
                    "totalRepairs" to (if (!isOrder) 1 else 0),
                    "totalSpent" to orderAmount,
                    "createdAt" to System.currentTimeMillis(),
                    "lastActivity" to "Today"
                )
                docRef.set(newCustomer).await()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update customer stats in Firestore", e)
        }
    }

    private fun parseCustomerProfile(doc: DocumentSnapshot): CustomerRecord {
        val loginAt = orderTimestamp(doc.get("lastLoginAt")) ?: 0L
        val lastActivity = if (loginAt > 0L) {
            java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.ENGLISH).apply {
                timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
            }.format(java.util.Date(loginAt))
        } else doc.getString("lastActivity") ?: "Unknown"
        return CustomerRecord(doc.id, doc.getString("name")?.takeIf { it.isNotBlank() }
            ?: doc.getString("displayName") ?: "Customer",
            doc.getString("phoneNumber")?.takeIf { it.isNotBlank() } ?: doc.getString("phone").orEmpty(),
            doc.getString("deliveryAddress")?.takeIf { it.isNotBlank() } ?: doc.getString("address").orEmpty(),
            0, 0, 0, lastActivity, email = doc.getString("email").orEmpty(),
            createdAt = orderTimestamp(doc.get("createdAt")) ?: 0L, lastLoginAt = loginAt)
    }

    override suspend fun getCustomers(): List<CustomerRecord> =
        firestore.collection(COLLECTION_CUSTOMERS).get(com.google.firebase.firestore.Source.SERVER)
            .await().documents.map { parseCustomerProfile(it) }

    override suspend fun getCustomerById(id: String): CustomerRecord? {
        val doc = firestore.collection(COLLECTION_CUSTOMERS).document(id)
            .get(com.google.firebase.firestore.Source.SERVER).await()
        return if (doc.exists()) parseCustomerProfile(doc) else null
    }

    // -------------------------------------------------------------
    // CART (Local Storage)
    // -------------------------------------------------------------
    override suspend fun getCart(owner: String?): List<CartItem> =
        if (owner == null) emptyList() else localStorage.loadCart(owner)

    override suspend fun saveCart(items: List<CartItem>, owner: String?): Result<Unit> {
        if (owner != null && !localStorage.saveCart(items, owner)) return Result.failure(IllegalStateException("Cart save failed"))
        return Result.success(Unit)
    }

    override suspend fun clearCart(owner: String?): Result<Unit> {
        if (owner != null && !localStorage.clearCart(owner)) return Result.failure(IllegalStateException("Cart clear failed"))
        return Result.success(Unit)
    }

    // -------------------------------------------------------------
    // REVIEWS, CATEGORIES & SETTINGS
    // -------------------------------------------------------------
    override fun observeReviewModeration(): Flow<List<com.example.admin.model.AdminReviewRecord>> = callbackFlow {
        val listener = firestore.collection(COLLECTION_REVIEWS).addSnapshotListener { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            trySend(snapshot?.documents.orEmpty().map { doc ->
                val data = doc.data.orEmpty()
                val review = CustomerReview(doc.id, data["author"] as? String ?: "Customer", "",
                    (data["rating"] as? Number)?.toInt() ?: 0, "", data["comment"] as? String ?: "",
                    false, data["productName"] as? String ?: "")
                com.example.admin.model.AdminReviewRecord(review, isApproved = data["isApproved"] == true)
            })
        }
        awaitClose { listener.remove() }
    }

    override suspend fun setReviewApproval(id: String, approved: Boolean) {
        firestore.collection(COLLECTION_REVIEWS).document(id).update("isApproved", approved).await()
    }

    override suspend fun getReviews(): List<CustomerReview> {
        return MockData.customerReviews
    }

    override fun observeCategories(): Flow<List<CategoryRecord>> = _categoriesFlow.asStateFlow()

    override suspend fun getCategories(): List<CategoryRecord> {
        return _categoriesFlow.value
    }

    override suspend fun saveCategory(category: CategoryRecord): Result<CategoryRecord> {
        return try {
            val savedCategory = category.copy(imageUrl = storeGallery(listOf(category.imageUrl)).single())
            val map = mapOf(
                "id" to category.id,
                "name" to category.name,
                "slug" to category.slug,
                "category" to category.category.name,
                "isActive" to category.isActive,
                "imageUrl" to savedCategory.imageUrl,
                "description" to category.description,
                "displayOrder" to category.displayOrder,
                "createdAt" to category.createdAt
            )
            firestore.collection(COLLECTION_CATEGORIES).document(category.id).set(map, SetOptions.merge()).await()
            val current = _categoriesFlow.value.toMutableList()
            val idx = current.indexOfFirst { it.id == category.id }
            if (idx != -1) {
                current[idx] = savedCategory
            } else {
                current.add(savedCategory)
            }
            val sorted = current.sortedBy { it.displayOrder }
            _categoriesFlow.value = sorted
            localStorage.saveCategories(sorted)
            Result.success(savedCategory)
        } catch (e: Exception) {
            Log.e(TAG, "saveCategory error: ${e.message}")
            Result.failure(e)
        }
    }

    override suspend fun toggleCategoryActive(categoryId: String): Result<CategoryRecord> {
        val cat = _categoriesFlow.value.find { it.id == categoryId }
            ?: return Result.failure(NoSuchElementException("Category not found"))
        val updated = cat.copy(isActive = !cat.isActive)
        return saveCategory(updated)
    }

    override suspend fun deleteCategory(categoryId: String, reassignToSlug: String?): Result<Boolean> {
        return try {
            val categories = firestore.collection(COLLECTION_CATEGORIES)
            val source = _categoriesFlow.value.single { it.id == categoryId }
            val target = reassignToSlug?.let { slug ->
                _categoriesFlow.value.single { it.id != categoryId && it.slug == slug }
            }
            fun belongs(row: DocumentSnapshot): Boolean {
                val key = row.getString("categorySlug")?.takeIf { it.isNotBlank() } ?: row.getString("category")
                return row.exists() && row.get("archived") != true &&
                    (ProductCategory.canonicalSlug(key) == ProductCategory.canonicalSlug(source.slug) || key.equals(categoryId, true))
            }
            val before = categories.document(categoryId).get(com.google.firebase.firestore.Source.SERVER).await()
            check(before.exists()) { "Category no longer exists." }
            val affected = firestore.collection(COLLECTION_PRODUCTS)
                .get(com.google.firebase.firestore.Source.SERVER).await().documents.filter(::belongs)
            check(affected.isEmpty() || target != null) { "Choose a destination for assigned products." }
            firestore.runTransaction { tx ->
                fun verifyCategory(category: CategoryRecord) {
                    val row = tx.get(categories.document(category.id))
                    if (category.id == categoryId) check(row.get("membershipVersion") == before.get("membershipVersion")) {
                        "Products were added. Refresh categories."
                    }
                    check(row.exists() && (row.getString("slug") ?: row.id.removePrefix("cat-")) == category.slug) {
                        "Category changed. Refresh and retry."
                    }
                }
                verifyCategory(source)
                target?.let { verifyCategory(it) }
                for (row in affected) check(belongs(tx.get(row.reference))) { "Products changed. Refresh and retry." }
                if (target != null) for (row in affected) tx.update(row.reference, mapOf(
                    "category" to target.slug, "categorySlug" to target.slug, "updatedAt" to System.currentTimeMillis()
                ))
                if (target != null && affected.isNotEmpty()) {
                    tx.update(categories.document(target.id), "membershipVersion", java.util.UUID.randomUUID().toString())
                }
                tx.delete(categories.document(categoryId))
                true
            }.await()
            val remaining = _categoriesFlow.value.filterNot { it.id == categoryId }
            _categoriesFlow.value = remaining
            localStorage.saveCategories(remaining)
            Result.success(true)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun addCategory(name: String, slug: String): Result<CategoryRecord> {
        val newCat = CategoryRecord(
            id = "cat-${slug.ifBlank { System.currentTimeMillis().toString() }}",
            name = name,
            slug = slug,
            category = ProductCategory.ACCESSORIES,
            isActive = true,
            productCount = 0,
            displayOrder = _categoriesFlow.value.size + 1
        )
        return saveCategory(newCat)
    }

    private fun parseShopSettings(doc: DocumentSnapshot): ShopSettings {
        val def = ShopSettings()
        val parsedServices = extractStringList(doc, "services")
        val openTime = doc.getString("openingTime")?.takeIf { it.isNotBlank() } ?: def.openingTime
        val closeTime = doc.getString("closingTime")?.takeIf { it.isNotBlank() } ?: def.closingTime
        val hours = doc.getString("openingHours")?.takeIf { it.isNotBlank() }
            ?: "$openTime – $closeTime (Open All 7 Days)"
        return ShopSettings(
            shopName = doc.getString("shopName")?.takeIf { it.isNotBlank() } ?: def.shopName,
            address = doc.getString("address")?.takeIf { it.isNotBlank() } ?: def.address,
            pincode = doc.getString("pincode")?.takeIf { it.isNotBlank() } ?: def.pincode,
            landmark = doc.getString("landmark")?.takeIf { it.isNotBlank() } ?: def.landmark,
            phoneNumber = doc.getString("phoneNumber")?.takeIf { it.isNotBlank() } ?: def.phoneNumber,
            whatsappNumber = doc.getString("whatsappNumber")?.takeIf { it.isNotBlank() } ?: def.whatsappNumber,
            email = doc.getString("email")?.takeIf { it.isNotBlank() } ?: def.email,
            openingTime = openTime,
            closingTime = closeTime,
            openingHours = hours,
            services = if (parsedServices.isNotEmpty()) parsedServices else def.services,
            googleMapsUrl = doc.getString("googleMapsUrl")?.takeIf { it.isNotBlank() } ?: def.googleMapsUrl,
            pickupAvailable = extractBoolean(doc, "pickupAvailable", def.pickupAvailable),
            homeDeliveryAvailable = extractBoolean(doc, "homeDeliveryAvailable", def.homeDeliveryAvailable),
            deliveryCharge = extractInt(doc, "deliveryCharge", def.deliveryCharge),
            freeDeliveryThreshold = extractInt(doc, "freeDeliveryThreshold", def.freeDeliveryThreshold),
            upiEnabled = extractBoolean(doc, "upiEnabled", def.upiEnabled),
            codEnabled = extractBoolean(doc, "codEnabled", def.codEnabled),
            onlinePaymentEnabled = extractBoolean(doc, "onlinePaymentEnabled", def.onlinePaymentEnabled)
        )
    }

    private fun setupShopInfoListener() {
        shopInfoListener?.remove()
        shopInfoServerReady = false
        shopInfoListener = firestore.collection(COLLECTION_SETTINGS)
            .document(DOC_SHOP_INFO)
            .addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    shopInfoServerReady = false
                    Log.w(TAG, "Shop info listener failed: ${error.message}")
                    return@addSnapshotListener
                }
                if (snapshot != null && !snapshot.metadata.isFromCache && !snapshot.exists()) shopInfoServerReady = false
                if (snapshot != null && snapshot.exists()) {
                    if (snapshot.metadata.isFromCache && shopInfoServerReady) return@addSnapshotListener
                    try {
                        val parsed = parseShopSettings(snapshot)
                        _settingsFlow.value = parsed
                        localStorage.saveSettings(parsed)
                        if (!snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) shopInfoServerReady = true
                    } catch (e: Exception) {
                        Log.w(TAG, "Error parsing shop_info doc: ${e.message}", e)
                    }
                }
            }
    }

    override fun observeSettings(): Flow<ShopSettings> = _settingsFlow.asStateFlow()

    override suspend fun getSettings(): ShopSettings = shopInfoReadMutex.withLock {
        if (shopInfoServerReady) return@withLock _settingsFlow.value
        try {
            val shopInfoDoc = firestore.collection(COLLECTION_SETTINGS).document(DOC_SHOP_INFO).get().await()
            if (shopInfoServerReady) return@withLock _settingsFlow.value
            if (shopInfoDoc.exists()) {
                val parsed = parseShopSettings(shopInfoDoc)
                _settingsFlow.value = parsed
                localStorage.saveSettings(parsed)
                parsed
            } else {
                val legacyDoc = firestore.collection(COLLECTION_SETTINGS).document("store_config").get().await()
                if (legacyDoc.exists()) {
                    val parsed = parseShopSettings(legacyDoc)
                    _settingsFlow.value = parsed
                    localStorage.saveSettings(parsed)
                    parsed
                } else {
                    _settingsFlow.value
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "getSettings failed, using cached/default: ${e.message}")
            _settingsFlow.value
        }
    }

    override suspend fun saveSettings(settings: ShopSettings): Result<ShopSettings> {
        return try {
            val data = hashMapOf<String, Any>(
                "shopName" to settings.shopName.trim(),
                "address" to settings.address.trim(),
                "pincode" to settings.pincode.trim(),
                "landmark" to settings.landmark.trim(),
                "phoneNumber" to settings.phoneNumber.trim(),
                "whatsappNumber" to settings.whatsappNumber.trim(),
                "email" to settings.email.trim(),
                "openingTime" to settings.openingTime.trim(),
                "closingTime" to settings.closingTime.trim(),
                "openingHours" to settings.formattedHours,
                "services" to settings.services,
                "googleMapsUrl" to settings.googleMapsUrl.trim(),
                "pickupAvailable" to settings.pickupAvailable,
                "homeDeliveryAvailable" to settings.homeDeliveryAvailable,
                "deliveryCharge" to settings.deliveryCharge,
                "freeDeliveryThreshold" to settings.freeDeliveryThreshold,
                "upiEnabled" to settings.upiEnabled,
                "codEnabled" to settings.codEnabled,
                "onlinePaymentEnabled" to settings.onlinePaymentEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection(COLLECTION_SETTINGS)
                .document(DOC_SHOP_INFO)
                .set(data, SetOptions.merge())
                .await()

            // Mirror to legacy store_config document for backward compatibility
            try {
                firestore.collection(COLLECTION_SETTINGS)
                    .document("store_config")
                    .set(data, SetOptions.merge())
                    .await()
            } catch (_: Exception) {
            }

            _settingsFlow.value = settings
            localStorage.saveSettings(settings)
            Result.success(settings)
        } catch (e: Exception) {
            Log.e(TAG, "saveSettings failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // REPAIR SERVICE PRICING (settings/repair_pricing)
    // -------------------------------------------------------------
    private fun setupRepairServicesListener() {
        repairServicesListener?.remove()
        repairServicesListener = firestore.collection(COLLECTION_SETTINGS)
            .document(DOC_REPAIR_PRICING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Repair pricing listener failed: ${error.message}")
                    return@addSnapshotListener
                }
                if (snapshot != null && snapshot.exists()) {
                    try {
                        val rawPrices = snapshot.get("pricesById") as? Map<*, *>
                        val rawPriceTexts = snapshot.get("priceTextById") as? Map<*, *>
                        val hasServicesList = snapshot.contains("services") && snapshot.get("services") is List<*>
                        val rawServices = snapshot.get("services") as? List<*>

                        val finalServices = if (hasServicesList && rawServices != null) {
                            rawServices.mapNotNull { entry ->
                                val map = entry as? Map<*, *> ?: return@mapNotNull null
                                val id = map["id"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                val defaultSvc = MockData.repairServices.find { it.id == id }
                                val numPrice = (map["estimatedStartingPrice"] as? Number)?.toInt()
                                    ?: (rawPrices?.get(id) as? Number)?.toInt()
                                    ?: defaultSvc?.estimatedStartingPrice
                                    ?: 0
                                val rawText = map["priceText"]?.toString()?.trim()
                                    ?.takeIf { it.isNotBlank() }
                                    ?: rawPriceTexts?.get(id)?.toString()?.trim()?.takeIf { it.isNotBlank() }
                                    ?: numPrice.coerceAtLeast(0).toString()
                                val resolvedNumeric = RepairService.extractNumericFallback(rawText, numPrice)
                                RepairService(
                                    id = id,
                                    title = map["title"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: (defaultSvc?.title ?: id),
                                    estimatedStartingPrice = resolvedNumeric,
                                    priceText = rawText,
                                    turnaroundTime = map["turnaroundTime"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: (defaultSvc?.turnaroundTime ?: "30 - 60 Minutes"),
                                    warrantyDays = (map["warrantyDays"] as? Number)?.toInt() ?: (defaultSvc?.warrantyDays ?: 0),
                                    description = map["description"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: (defaultSvc?.description ?: ""),
                                    iconType = map["iconType"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: (defaultSvc?.iconType ?: "repair")
                                )
                            }
                        } else {
                            MockData.repairServices.map { def ->
                                val priceOverride = (rawPrices?.get(def.id) as? Number)?.toInt()
                                val textOverride = rawPriceTexts?.get(def.id)?.toString()?.trim()?.takeIf { it.isNotBlank() }
                                val effectiveNum = priceOverride?.coerceAtLeast(0) ?: def.estimatedStartingPrice
                                val effectiveText = textOverride ?: effectiveNum.toString()
                                def.copy(
                                    estimatedStartingPrice = RepairService.extractNumericFallback(effectiveText, effectiveNum),
                                    priceText = effectiveText
                                )
                            }
                        }

                        _repairServicesFlow.value = finalServices
                        localStorage.saveRepairServices(finalServices)
                    } catch (e: Exception) {
                        Log.w(TAG, "Error parsing repair_pricing doc: ${e.message}", e)
                    }
                }
            }
    }

    override fun observeRepairServices(): Flow<List<RepairService>> = _repairServicesFlow.asStateFlow()

    override suspend fun getRepairServices(): List<RepairService> = _repairServicesFlow.value

    override suspend fun saveRepairServices(services: List<RepairService>): Result<List<RepairService>> {
        return try {
            val normalizedServices = services.map { s ->
                val text = s.effectivePriceInput
                val num = RepairService.extractNumericFallback(text, s.estimatedStartingPrice)
                s.copy(
                    estimatedStartingPrice = num,
                    priceText = text
                )
            }
            val serializedServices = normalizedServices.map { s ->
                mapOf(
                    "id" to s.id,
                    "title" to s.title,
                    "estimatedStartingPrice" to s.estimatedStartingPrice,
                    "priceText" to s.priceText,
                    "turnaroundTime" to s.turnaroundTime,
                    "warrantyDays" to s.warrantyDays,
                    "description" to s.description,
                    "iconType" to s.iconType
                )
            }
            val pricesById = normalizedServices.associate { it.id to it.estimatedStartingPrice }
            val priceTextById = normalizedServices.associate { it.id to it.priceText }
            val payload = hashMapOf<String, Any>(
                "services" to serializedServices,
                "pricesById" to pricesById,
                "priceTextById" to priceTextById,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection(COLLECTION_SETTINGS)
                .document(DOC_REPAIR_PRICING)
                .set(payload, SetOptions.merge())
                .await()

            _repairServicesFlow.value = normalizedServices
            localStorage.saveRepairServices(normalizedServices)
            Result.success(normalizedServices)
        } catch (e: Exception) {
            Log.e(TAG, "saveRepairServices failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------
    // NOTIFICATIONS
    // -------------------------------------------------------------
    private fun notificationCollection(customerId: String) =
        firestore.collection(COLLECTION_CUSTOMERS).document(customerId).collection(COLLECTION_NOTIFICATIONS)

    private fun requireNotificationOwner(customerId: String) {
        check(customerId.isNotBlank() && FirebaseConfig.getAuth().currentUser?.uid == customerId) {
            "Sign in to your own account to access notifications."
        }
    }

    private fun parseNotification(doc: DocumentSnapshot, customerId: String): AppNotification? = runCatching {
        if (doc.getString("customerId") != customerId) return null
        val timestamp = when (val raw = doc.get("timestamp")) {
            is Number -> raw.toLong()
            is com.google.firebase.Timestamp -> raw.toDate().time
            else -> 0L
        }
        AppNotification(
            id = doc.id,
            customerId = customerId,
            title = doc.getString("title").orEmpty(),
            message = doc.getString("message").orEmpty(),
            type = runCatching { NotificationType.valueOf(doc.getString("type").orEmpty()) }.getOrDefault(NotificationType.SYSTEM),
            referenceId = doc.getString("referenceId").orEmpty(),
            status = doc.getString("status").orEmpty(),
            timestamp = timestamp,
            isRead = doc.getBoolean("isRead") == true
        )
    }.getOrNull()

    override fun observeNotifications(customerId: String): Flow<List<AppNotification>> = callbackFlow {
        if (customerId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        requireNotificationOwner(customerId)
        val listener = notificationCollection(customerId)
            .addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                if (FirebaseConfig.getAuth().currentUser?.uid != customerId) {
                    close()
                    return@addSnapshotListener
                }
                if (snapshot == null || snapshot.metadata.isFromCache || snapshot.metadata.hasPendingWrites()) {
                    return@addSnapshotListener
                }
                val list = snapshot.documents.mapNotNull { parseNotification(it, customerId) }
                    .sortedByDescending { it.timestamp }
                localStorage.replaceNotifications(customerId, list)
                trySend(list)
            }
        awaitClose { listener.remove() }
    }

    override suspend fun getNotifications(customerId: String): List<AppNotification> {
        requireNotificationOwner(customerId)
        val snapshot = notificationCollection(customerId).get(com.google.firebase.firestore.Source.SERVER).await()
        requireNotificationOwner(customerId)
        val list = snapshot.documents.mapNotNull { parseNotification(it, customerId) }.sortedByDescending { it.timestamp }
        localStorage.replaceNotifications(customerId, list)
        return list
    }

    override suspend fun createNotification(notification: AppNotification): Result<AppNotification> {
        val customerId = notification.customerId
        return try {
            require(customerId.isNotBlank()) { "Customer ID required" }
            val docRef = notificationCollection(customerId).document(notification.id)
            val data = hashMapOf(
                "id" to notification.id,
                "customerId" to customerId,
                "title" to notification.title,
                "message" to notification.message,
                "type" to notification.type.name,
                "referenceId" to notification.referenceId,
                "status" to notification.status,
                "timestamp" to notification.timestamp,
                "isRead" to notification.isRead
            )
            // Do not resurrect an existing notification or reset its read status.
            firestore.runTransaction { transaction ->
                if (!transaction.get(docRef).exists()) transaction.set(docRef, data)
            }.await()
            Result.success(notification)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "Notification write failed", e)
            Result.failure(e)
        }
    }

    private suspend fun notificationMutation(customerId: String, block: suspend () -> Unit): Result<Boolean> =
        try {
            requireNotificationOwner(customerId)
            kotlinx.coroutines.withTimeout(30000) { block() }
            Result.success(true)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Result.failure(IllegalStateException("Notification sync timed out. Check your connection and retry."))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "Notification sync failed", e)
            Result.failure(e)
        }

    override suspend fun markNotificationAsRead(id: String, customerId: String): Result<Boolean> =
        notificationMutation(customerId) {
            val doc = notificationCollection(customerId).document(id)
            firestore.runTransaction { transaction ->
                val snapshot = transaction.get(doc)
                if (snapshot.exists() && snapshot.getBoolean("isRead") != true) {
                    transaction.update(doc, "isRead", true)
                }
            }.await()
        }

    override suspend fun markAllNotificationsAsRead(customerId: String): Result<Boolean> =
        notificationMutation(customerId) {
            val snapshot = notificationCollection(customerId).whereEqualTo("isRead", false)
                .get(com.google.firebase.firestore.Source.SERVER).await()
            for (chunk in snapshot.documents.chunked(400)) {
                requireNotificationOwner(customerId)
                val batch = firestore.batch()
                chunk.forEach { batch.update(it.reference, "isRead", true) }
                batch.commit().await()
            }
        }

    override suspend fun clearNotifications(customerId: String): Result<Boolean> =
        notificationMutation(customerId) {
            val snapshot = notificationCollection(customerId).get(com.google.firebase.firestore.Source.SERVER).await()
            for (chunk in snapshot.documents.chunked(400)) {
                requireNotificationOwner(customerId)
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }

    // -------------------------------------------------------------
    // REELS
    // -------------------------------------------------------------
    private fun parseReel(doc: DocumentSnapshot): ReelItem? = runCatching {
        ReelItem(
            id = doc.getString("id") ?: doc.id,
            title = doc.getString("title") ?: "",
            caption = doc.getString("caption") ?: "",
            videoUrl = doc.getString("videoUrl") ?: "",
            thumbnailUrl = doc.getString("thumbnailUrl") ?: "",
            productId = doc.getString("productId").takeIf { !it.isNullOrBlank() },
            productName = doc.getString("productName").takeIf { !it.isNullOrBlank() },
            productPrice = doc.getLong("productPrice")?.toInt()?.takeIf { it >= 0 },
            productImage = doc.getString("productImage").takeIf { !it.isNullOrBlank() },
            likesCount = doc.getLong("likesCount")?.toInt() ?: 0,
            sharesCount = doc.getLong("sharesCount")?.toInt() ?: 0,
            viewsCount = doc.getLong("viewsCount")?.toInt() ?: 0,
            isPublished = doc.getBoolean("isPublished") ?: true,
            uploadedAt = doc.getLong("uploadedAt") ?: System.currentTimeMillis(),
            uploadedBy = doc.getString("uploadedBy") ?: "skmobileshoppyandelectronics@gmail.com",
            durationSeconds = doc.getLong("durationSeconds")?.toInt() ?: 15
        )
    }.getOrNull()

    // One shared public listener, only while the Reels screen is observed.
    // A short grace period avoids a new query on quick back-and-forth navigation.
    private val publicReels by lazy {
        callbackFlow<List<ReelItem>> {
            val registration = firestore.collection(COLLECTION_REELS)
                .whereEqualTo("isPublished", true)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) Log.w(TAG, "Reels listener failed", error)
                    if (snapshot != null) {
                        _reelsFlow.value = snapshot.documents.mapNotNull(::parseReel).filterNot(MockData::isLegacyDemoReel)
                        localStorage.saveReels(_reelsFlow.value)
                    }
                }
            launch { _reelsFlow.collect { trySend(it) } }
            awaitClose { registration.remove() }
        }.shareIn(serviceScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 30_000), replay = 1)
    }

    override fun observeReels(): Flow<List<ReelItem>> = publicReels

    override fun observeAdminReels(): Flow<List<ReelItem>> = callbackFlow {
        val registration = firestore.collection(COLLECTION_REELS).addSnapshotListener { snapshot, error ->
            if (error != null) Log.w(TAG, "Admin reels listener failed", error)
            if (snapshot != null) trySend(snapshot.documents.mapNotNull(::parseReel).filterNot(MockData::isLegacyDemoReel))
        }
        awaitClose { registration.remove() }
    }

    override suspend fun getReels(): List<ReelItem> = _reelsFlow.value

    override suspend fun createReel(reel: ReelItem): Result<ReelItem> {
        return try {
            require(reel.videoUrl.startsWith("https://", ignoreCase = true)) { "A shared HTTPS video URL is required" }
            val map = mapOf(
                "id" to reel.id,
                "title" to reel.title,
                "caption" to reel.caption,
                "videoUrl" to reel.videoUrl,
                "thumbnailUrl" to reel.thumbnailUrl,
                "productId" to (reel.productId ?: ""),
                "productName" to (reel.productName ?: ""),
                "productPrice" to (reel.productPrice ?: -1),
                "productImage" to (reel.productImage ?: ""),
                "likesCount" to reel.likesCount,
                "sharesCount" to reel.sharesCount,
                "viewsCount" to reel.viewsCount,
                "isPublished" to reel.isPublished,
                "uploadedAt" to reel.uploadedAt,
                "uploadedBy" to reel.uploadedBy,
                "durationSeconds" to reel.durationSeconds
            )
            firestore.collection(COLLECTION_REELS).document(reel.id).set(map, SetOptions.merge()).await()
            Result.success(reel)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Log.w(TAG, "Reel cloud save failed", e)
            Result.failure(e)
        }
    }

    override suspend fun updateReel(reel: ReelItem): Result<ReelItem> {
        return try {
            require(reel.videoUrl.startsWith("https://", ignoreCase = true)) { "A shared HTTPS video URL is required" }
            val map = mapOf(
                "id" to reel.id,
                "title" to reel.title,
                "caption" to reel.caption,
                "videoUrl" to reel.videoUrl,
                "thumbnailUrl" to reel.thumbnailUrl,
                "productId" to (reel.productId ?: ""),
                "productName" to (reel.productName ?: ""),
                "productPrice" to (reel.productPrice ?: -1),
                "productImage" to (reel.productImage ?: ""),
                "likesCount" to reel.likesCount,
                "sharesCount" to reel.sharesCount,
                "viewsCount" to reel.viewsCount,
                "isPublished" to reel.isPublished,
                "uploadedAt" to reel.uploadedAt,
                "uploadedBy" to reel.uploadedBy,
                "durationSeconds" to reel.durationSeconds
            )
            firestore.collection(COLLECTION_REELS).document(reel.id).set(map, SetOptions.merge()).await()
            Result.success(reel)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Log.w(TAG, "Reel cloud save failed", e)
            Result.failure(e)
        }
    }

    override suspend fun deleteReel(id: String): Result<Boolean> {
        val current = _reelsFlow.value.toMutableList()
        val removed = current.removeAll { it.id == id }
        _reelsFlow.value = current
        localStorage.saveReels(current)

        return try {
            firestore.collection(COLLECTION_REELS).document(id).delete().await()
            Result.success(true)
        } catch (e: Exception) {
            Log.w(TAG, "deleteReel failed in Firestore: ${e.message}")
            Result.success(removed)
        }
    }

    override suspend fun toggleReelLike(id: String, increment: Boolean): Result<Unit> {
        val current = _reelsFlow.value.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index >= 0) {
            val item = current[index]
            val newCount = if (increment) item.likesCount + 1 else maxOf(0, item.likesCount - 1)
            current[index] = item.copy(likesCount = newCount, isLikedByMe = increment)
            _reelsFlow.value = current
            localStorage.saveReels(current)

            try {
                firestore.collection(COLLECTION_REELS).document(id)
                    .update("likesCount", FieldValue.increment(if (increment) 1L else -1L)).await()
            } catch (e: Exception) {
                // Ignore remote like failure
            }
        }
        return Result.success(Unit)
    }

    override suspend fun incrementReelShare(id: String): Result<Unit> {
        val current = _reelsFlow.value.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index >= 0) {
            val item = current[index]
            val newCount = item.sharesCount + 1
            current[index] = item.copy(sharesCount = newCount)
            _reelsFlow.value = current
            localStorage.saveReels(current)

            try {
                firestore.collection(COLLECTION_REELS).document(id)
                    .update("sharesCount", FieldValue.increment(1L)).await()
            } catch (e: Exception) {
                // Ignore remote share failure
            }
        }
        return Result.success(Unit)
    }
}
