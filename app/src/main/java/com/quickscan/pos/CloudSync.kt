package com.quickscan.pos

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

object CloudSync {
    private fun docRef(uid: String) =
        FirebaseFirestore.getInstance()
            .collection("users")
            .document(uid)
            .collection("scanpay")
            .document("snapshot")

    fun push(uid: String, storage: Storage, onDone: ((Boolean) -> Unit)? = null) {
        try {
            val shop = storage.loadShopDetails()
            val data = hashMapOf<String, Any>(
                "productsJson" to storage.getRawProductsJson(),
                "billsJson" to storage.getRawBillsJson(),
                "nextBillNo" to storage.getNextBillNo(),
                "shopName" to shop.name,
                "shopMobile" to shop.mobile,
                "shopAddress" to shop.address,
                "shopWebsite" to shop.website,
                "upiBaseUri" to storage.loadUpiBaseUri(),
                "updatedAt" to System.currentTimeMillis()
            )
            docRef(uid).set(data, SetOptions.merge())
                .addOnSuccessListener { onDone?.invoke(true) }
                .addOnFailureListener { onDone?.invoke(false) }
        } catch (_: Exception) {
            onDone?.invoke(false)
        }
    }

    fun pull(uid: String, storage: Storage, onApplied: (Boolean) -> Unit) {
        try {
            docRef(uid).get()
                .addOnSuccessListener { snap ->
                    if (snap != null && snap.exists()) {
                        val productsJson = snap.getString("productsJson")
                        val billsJson = snap.getString("billsJson")
                        val nextBill = snap.getLong("nextBillNo")?.toInt()
                        val shopName = snap.getString("shopName") ?: ""
                        val shopMobile = snap.getString("shopMobile") ?: ""
                        val shopAddress = snap.getString("shopAddress") ?: ""
                        val shopWebsite = snap.getString("shopWebsite") ?: ""
                        val upiBaseUri = snap.getString("upiBaseUri") ?: ""

                        if (!productsJson.isNullOrBlank()) {
                            storage.setRawProductsJson(productsJson)
                        }
                        if (!billsJson.isNullOrBlank()) {
                            storage.setRawBillsJson(billsJson, nextBill ?: storage.getNextBillNo())
                        }
                        if (shopName.isNotBlank() || shopMobile.isNotBlank()) {
                            storage.saveShopDetails(
                                ShopDetails(shopName, shopMobile, shopAddress, shopWebsite)
                            )
                        }
                        if (upiBaseUri.isNotBlank()) {
                            storage.saveUpiBaseUri(upiBaseUri)
                        }
                        onApplied(true)
                    } else {
                        // First cloud login — push local data up to initialize cloud backup
                        push(uid, storage)
                        onApplied(false)
                    }
                }
                .addOnFailureListener { onApplied(false) }
        } catch (_: Exception) {
            onApplied(false)
        }
    }
}
