package com.example.data.storage

import android.content.Context
import org.json.JSONObject

data class CheckoutDetails(
    val name: String, val phone: String, val address: String,
    val city: String, val state: String, val pinCode: String
) {
    fun normalized() = CheckoutDetails(name.trim(), phone.trim(), address.trim(), city.trim(), state.trim(), pinCode.trim())
    fun isValid() = name.isNotBlank() && phone.matches(Regex("[0-9]{10}")) &&
        address.isNotBlank() && city.isNotBlank() && state.isNotBlank() && pinCode.matches(Regex("[0-9]{6}"))
}

/** Device-local address book; never shares a saved address between customer accounts. */
class SavedCheckoutDetails(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("saved_checkout_details", Context.MODE_PRIVATE)

    fun load(uid: String?): CheckoutDetails? {
        if (uid.isNullOrBlank()) return null
        return runCatching {
            val json = JSONObject(prefs.getString(uid, null) ?: return null)
            CheckoutDetails(json.getString("name"), json.getString("phone"), json.getString("address"),
                json.getString("city"), json.getString("state"), json.getString("pinCode"))
                .normalized().takeIf { it.isValid() }
        }.getOrNull()
    }

    fun save(uid: String?, details: CheckoutDetails): Boolean {
        if (uid.isNullOrBlank()) return false
        val d = details.normalized()
        if (!d.isValid()) return false
        val json = JSONObject().put("name", d.name).put("phone", d.phone).put("address", d.address)
            .put("city", d.city).put("state", d.state).put("pinCode", d.pinCode)
        return prefs.edit().putString(uid, json.toString()).commit()
    }

    fun remove(uid: String?): Boolean {
        if (uid.isNullOrBlank()) return false
        return prefs.edit().remove(uid).commit()
    }
}
