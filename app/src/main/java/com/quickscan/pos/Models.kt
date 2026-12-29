package com.quickscan.pos

data class Product(
    val barcode: String,
    val name: String,
    val category: String,
    val price: Double,
    val gst: Double,
    var stock: Int
)

data class CartItem(
    val barcode: String,
    val name: String,
    val price: Double,
    val gst: Double,
    var qty: Int = 1
)

data class ShopDetails(
    val name: String = "",
    val mobile: String = "",
    val address: String = "",
    val website: String = ""
) {
    fun isComplete(): Boolean = name.isNotBlank() && mobile.isNotBlank()
}

data class Bill(
    val billNo: Int,
    val timestamp: Long,
    val paymentMode: String,
    val items: List<CartItem>,
    val subtotal: Double,
    val discount: Double,
    val tax: Double,
    val grandTotal: Double,
    var paymentStatus: String = "PAID"
)
