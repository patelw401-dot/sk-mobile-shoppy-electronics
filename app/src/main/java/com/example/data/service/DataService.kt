package com.example.data.service

import com.example.admin.model.CategoryRecord
import com.example.admin.model.CustomerRecord
import com.example.admin.model.ShopSettings
import com.example.model.AppNotification
import com.example.model.CartItem
import com.example.model.CustomerReview
import com.example.model.Product
import com.example.model.RepairBooking
import com.example.model.RepairService
import com.example.model.SellRequest
import com.example.model.ShopOrder
import kotlinx.coroutines.flow.Flow

/**
 * Clean data service contract separating UI components and ViewModels
 * from concrete database / backend implementations (e.g. Local Storage, Firebase, or REST).
 */
interface DataService {
    fun observeReviewModeration(): Flow<List<com.example.admin.model.AdminReviewRecord>> =
        kotlinx.coroutines.flow.flowOf(emptyList())
    suspend fun setReviewApproval(id: String, approved: Boolean) {
        error("Review service unavailable")
    }

    // --- PRODUCTS ---
    fun observeProducts(): Flow<List<Product>>
    suspend fun getProducts(): List<Product>
    fun observeCatalogueError(): Flow<String?> = kotlinx.coroutines.flow.flowOf(null)
    suspend fun retryCatalogue(): List<Product> = getProducts()
    suspend fun verifyCheckoutCart(items: List<CartItem>): List<CartItem> = items
    suspend fun customerCodAllowed(uid: String): Boolean = error("COD eligibility unavailable.")
    suspend fun getProductById(id: String): Product?
    suspend fun createProduct(product: Product): Result<Product>
    suspend fun updateProduct(product: Product, original: Product? = null): Result<Product>
    suspend fun deleteProduct(id: String): Result<Boolean>

    // --- ORDERS ---
    suspend fun retryAdminOrders() {}
    suspend fun acknowledgeOrderConfirmation(order: ShopOrder) {}
    fun observeOrderSyncError(): Flow<String?> = kotlinx.coroutines.flow.flowOf(null)
    fun observeOrders(): Flow<List<ShopOrder>>
    fun observeCustomerOrders(customerId: String): Flow<List<ShopOrder>>
    suspend fun getOrders(): List<ShopOrder>
    suspend fun getCustomerOrders(customerId: String): List<ShopOrder>
    suspend fun getOrderById(id: String): ShopOrder?
    suspend fun createOrder(order: ShopOrder): Result<ShopOrder>
    suspend fun updateOrderStatus(id: String, status: String): Result<ShopOrder>
    suspend fun updateOrderStatusWithHistory(
        id: String,
        status: String,
        note: String = "",
        updatedBy: String = "Admin"
    ): Result<ShopOrder>
    suspend fun cancelOrder(id: String, reason: String, customerId: String): Result<ShopOrder>
    suspend fun recordOrderPayment(id: String): Result<Unit> = Result.failure(UnsupportedOperationException("Online admin connection required."))

    // --- REPAIRS ---
    fun observeRepairBookings(): Flow<List<RepairBooking>>
    suspend fun getRepairBookings(): List<RepairBooking>
    suspend fun getRepairBookingById(id: String): RepairBooking?
    suspend fun createRepairBooking(booking: RepairBooking): Result<RepairBooking>
    suspend fun updateRepairStatus(id: String, status: String, cost: String? = null): Result<RepairBooking>

    // --- REPAIR PRICING ---
    fun observeRepairServices(): Flow<List<RepairService>>
    suspend fun getRepairServices(): List<RepairService>
    suspend fun saveRepairServices(services: List<RepairService>): Result<List<RepairService>>

    // --- OLD PHONE REQUESTS ---
    fun observeOldPhoneRequests(): Flow<List<SellRequest>>
    suspend fun getOldPhoneRequests(): List<SellRequest>
    suspend fun createOldPhoneRequest(request: SellRequest): Result<SellRequest>
    suspend fun updateOldPhoneRequest(id: String, status: String, offerMin: Int? = null, offerMax: Int? = null): Result<SellRequest>

    // --- CUSTOMERS ---
    suspend fun getCustomers(): List<CustomerRecord>
    suspend fun getCustomerById(id: String): CustomerRecord?

    // --- CART ---
    suspend fun getCart(owner: String?): List<CartItem>
    suspend fun saveCart(items: List<CartItem>, owner: String?): Result<Unit>
    suspend fun clearCart(owner: String?): Result<Unit>

    // --- REVIEWS, CATEGORIES & SETTINGS ---
    suspend fun getReviews(): List<CustomerReview>
    fun observeCategories(): Flow<List<CategoryRecord>>
    suspend fun getCategories(): List<CategoryRecord>
    suspend fun saveCategory(category: CategoryRecord): Result<CategoryRecord>
    suspend fun toggleCategoryActive(categoryId: String): Result<CategoryRecord>
    suspend fun deleteCategory(categoryId: String, reassignToSlug: String? = null): Result<Boolean>
    suspend fun addCategory(name: String, slug: String): Result<CategoryRecord>
    fun observeSettings(): Flow<ShopSettings>
    suspend fun getSettings(): ShopSettings
    suspend fun saveSettings(settings: ShopSettings): Result<ShopSettings>

    // --- NOTIFICATIONS ---
    fun observeNotifications(customerId: String): Flow<List<AppNotification>>
    suspend fun getNotifications(customerId: String): List<AppNotification>
    suspend fun createNotification(notification: AppNotification): Result<AppNotification>
    suspend fun markNotificationAsRead(id: String, customerId: String): Result<Boolean>
    suspend fun markAllNotificationsAsRead(customerId: String): Result<Boolean>
    suspend fun clearNotifications(customerId: String): Result<Boolean>

    // --- REELS ---
    fun observeReels(): Flow<List<com.example.model.ReelItem>>
    fun observeAdminReels(): Flow<List<com.example.model.ReelItem>> = observeReels()
    suspend fun getReels(): List<com.example.model.ReelItem>
    suspend fun createReel(reel: com.example.model.ReelItem): Result<com.example.model.ReelItem>
    suspend fun updateReel(reel: com.example.model.ReelItem): Result<com.example.model.ReelItem>
    suspend fun deleteReel(id: String): Result<Boolean>
    suspend fun toggleReelLike(id: String, increment: Boolean): Result<Unit>
    suspend fun incrementReelShare(id: String): Result<Unit>
}

class OrderConfirmationException(message: String) : Exception(message)
class CheckoutChangedException : Exception("Review updated prices before placing the order.")
