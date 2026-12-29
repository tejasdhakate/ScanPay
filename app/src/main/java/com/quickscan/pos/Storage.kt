package com.quickscan.pos

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Storage(context: Context) {
    private val prefs = context.getSharedPreferences("quickscan_pos_prefs", Context.MODE_PRIVATE)

    fun loadProducts(): MutableList<Product> {
        val raw = prefs.getString("products", null) ?: return defaultProducts()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<Product>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Product(
                        barcode = o.getString("barcode"),
                        name = o.getString("name"),
                        category = o.optString("category", "General"),
                        price = o.getDouble("price"),
                        gst = o.optDouble("gst", 0.0),
                        stock = o.optInt("stock", 0)
                    )
                )
            }
            list
        } catch (_: Exception) {
            defaultProducts()
        }
    }

    fun saveProducts(products: List<Product>) {
        val arr = JSONArray()
        for (p in products) {
            arr.put(JSONObject().apply {
                put("barcode", p.barcode)
                put("name", p.name)
                put("category", p.category)
                put("price", p.price)
                put("gst", p.gst)
                put("stock", p.stock)
            })
        }
        prefs.edit().putString("products", arr.toString()).apply()
    }

    fun loadBills(): MutableList<Bill> {
        val raw = prefs.getString("bills", null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<Bill>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val itemsArr = o.getJSONArray("items")
                val items = mutableListOf<CartItem>()
                for (j in 0 until itemsArr.length()) {
                    val io = itemsArr.getJSONObject(j)
                    items.add(
                        CartItem(
                            barcode = io.getString("barcode"),
                            name = io.getString("name"),
                            price = io.getDouble("price"),
                            gst = io.optDouble("gst", 0.0),
                            qty = io.getInt("qty")
                        )
                    )
                }
                list.add(
                    Bill(
                        billNo = o.getInt("billNo"),
                        timestamp = o.getLong("timestamp"),
                        paymentMode = o.optString("paymentMode", "Cash"),
                        items = items,
                        subtotal = o.getDouble("subtotal"),
                        discount = o.getDouble("discount"),
                        tax = o.getDouble("tax"),
                        grandTotal = o.getDouble("grandTotal"),
                        paymentStatus = o.optString("paymentStatus", "PAID")
                    )
                )
            }
            list
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveBills(bills: List<Bill>, nextBillNo: Int) {
        val arr = JSONArray()
        for (b in bills) {
            val itemsArr = JSONArray()
            for (item in b.items) {
                itemsArr.put(JSONObject().apply {
                    put("barcode", item.barcode)
                    put("name", item.name)
                    put("price", item.price)
                    put("gst", item.gst)
                    put("qty", item.qty)
                })
            }
            arr.put(JSONObject().apply {
                put("billNo", b.billNo)
                put("timestamp", b.timestamp)
                put("paymentMode", b.paymentMode)
                put("items", itemsArr)
                put("subtotal", b.subtotal)
                put("discount", b.discount)
                put("tax", b.tax)
                put("grandTotal", b.grandTotal)
                put("paymentStatus", b.paymentStatus)
            })
        }
        prefs.edit()
            .putString("bills", arr.toString())
            .putInt("nextBillNo", nextBillNo)
            .apply()
    }

    fun getNextBillNo(): Int = prefs.getInt("nextBillNo", 1001)

    fun getRawProductsJson(): String = prefs.getString("products", "[]") ?: "[]"

    fun setRawProductsJson(json: String) {
        prefs.edit().putString("products", json).apply()
    }

    fun getRawBillsJson(): String = prefs.getString("bills", "[]") ?: "[]"

    fun setRawBillsJson(json: String, nextBillNo: Int) {
        prefs.edit()
            .putString("bills", json)
            .putInt("nextBillNo", nextBillNo)
            .apply()
    }

    fun loadUpiBaseUri(): String = prefs.getString("upi_base_uri", "") ?: ""

    fun saveUpiBaseUri(uri: String) {
        prefs.edit().putString("upi_base_uri", uri.trim()).apply()
    }

    fun loadShopDetails(): ShopDetails = ShopDetails(
        name = prefs.getString("shop_name", "") ?: "",
        mobile = prefs.getString("shop_mobile", "") ?: "",
        address = prefs.getString("shop_address", "") ?: "",
        website = prefs.getString("shop_website", "") ?: ""
    )

    fun saveShopDetails(details: ShopDetails) {
        prefs.edit()
            .putString("shop_name", details.name.trim())
            .putString("shop_mobile", details.mobile.trim())
            .putString("shop_address", details.address.trim())
            .putString("shop_website", details.website.trim())
            .apply()
    }

    private fun defaultProducts(): MutableList<Product> = mutableListOf(
        Product("8901058851410", "Maggi Noodles 70g", "Grocery", 14.0, 12.0, 80),
        Product("8901725132010", "Parle-G Gold 100g", "Biscuits", 10.0, 18.0, 120),
        Product("8901030865222", "Lux Soap 100g", "Personal Care", 38.0, 18.0, 50),
        Product("8901491101837", "Lays Classic 50g", "Snacks", 20.0, 12.0, 65),
        Product("8901262010016", "Amul Butter 100g", "Dairy", 58.0, 12.0, 40),
        Product("8902080000112", "Tata Salt 1kg", "Grocery", 28.0, 0.0, 95),
        Product("8901063010123", "Britannia Good Day", "Biscuits", 30.0, 18.0, 70),
        Product("8901764012273", "Coca-Cola 750ml", "Beverages", 40.0, 28.0, 45)
    )
}
