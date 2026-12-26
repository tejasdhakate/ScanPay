package com.quickscan.pos

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.quickscan.pos.databinding.ActivityMainBinding
import com.quickscan.pos.databinding.DialogProductBinding
import com.quickscan.pos.databinding.DialogShopBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var storage: Storage

    private var products = mutableListOf<Product>()
    private var bills = mutableListOf<Bill>()
    private var cart = mutableListOf<CartItem>()
    private var nextBillNo = 1001
    private var shopDetails = ShopDetails()

    private lateinit var quickAdapter: QuickProductAdapter
    private lateinit var cartAdapter: CartAdapter
    private lateinit var productAdapter: ProductAdapter
    private lateinit var billAdapter: BillAdapter

    private var cameraExecutor: ExecutorService? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var isScanning = false
    private var lastCode = ""
    private var lastScanTime = 0L
    private var toneGen: ToneGenerator? = null
    private var printWebView: WebView? = null

    private val cameraPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else toast("Camera permission denied")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        storage = Storage(this)
        products = storage.loadProducts()
        bills = storage.loadBills()
        nextBillNo = storage.getNextBillNo()
        shopDetails = storage.loadShopDetails()
        toneGen = try { ToneGenerator(AudioManager.STREAM_MUSIC, 80) } catch (_: Exception) { null }
        cameraExecutor = Executors.newSingleThreadExecutor()

        setupLists()
        setupListeners()
        refreshAll()

        if (!shopDetails.isComplete()) {
            showShopDetailsDialog(forceRequired = true)
        }
    }

    private fun setupLists() {
        quickAdapter = QuickProductAdapter(products) { p ->
            addToCart(p)
            beep()
        }
        b.rvQuickProducts.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        b.rvQuickProducts.adapter = quickAdapter

        cartAdapter = CartAdapter(
            cart,
            onInc = { item ->
                val prod = products.find { it.barcode == item.barcode }
                val maxStock = prod?.stock ?: Int.MAX_VALUE
                if (item.qty >= maxStock) {
                    toast("Only $maxStock left in stock for ${item.name}")
                } else {
                    item.qty++
                    refreshCart()
                }
            },
            onDec = {
                it.qty--
                if (it.qty <= 0) cart.remove(it)
                refreshCart()
            },
            onDel = { cart.remove(it); refreshCart() }
        )
        b.rvCart.layoutManager = LinearLayoutManager(this)
        b.rvCart.adapter = cartAdapter

        productAdapter = ProductAdapter(
            products,
            onEdit = { p -> showProductDialog(p) },
            onDelete = { p ->
                products.removeAll { it.barcode == p.barcode }
                storage.saveProducts(products)
                refreshProducts()
                toast("Deleted ${p.name}")
            }
        )
        b.rvProducts.layoutManager = LinearLayoutManager(this)
        b.rvProducts.adapter = productAdapter

        billAdapter = BillAdapter(bills) { bill -> showReceiptDialog(bill) }
        b.rvBills.layoutManager = LinearLayoutManager(this)
        b.rvBills.adapter = billAdapter
    }

    private fun setupListeners() {
        b.bottomNav.setOnItemSelectedListener { item ->
            b.tabBilling.visibility = if (item.itemId == R.id.nav_billing) View.VISIBLE else View.GONE
            b.tabProducts.visibility = if (item.itemId == R.id.nav_products) View.VISIBLE else View.GONE
            b.tabBills.visibility = if (item.itemId == R.id.nav_bills) View.VISIBLE else View.GONE
            if (item.itemId != R.id.nav_billing && isScanning) stopCamera()
            if (item.itemId == R.id.nav_bills) refreshBills()
            if (item.itemId == R.id.nav_products) refreshProducts()
            true
        }

        b.btnStartScan.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                startCamera()
            } else {
                cameraPermLauncher.launch(Manifest.permission.CAMERA)
            }
        }
        b.btnStopScan.setOnClickListener { stopCamera() }

        b.btnAddBarcode.setOnClickListener { submitManualBarcode() }
        b.etBarcode.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitManualBarcode()
                true
            } else false
        }

        b.cbGst.setOnCheckedChangeListener { _, _ -> refreshCartTotals() }
        b.etDiscount.addTextChangedListener(simpleWatcher { refreshCartTotals() })
        b.btnClearCart.setOnClickListener {
            cart.clear()
            b.etDiscount.setText("")
            refreshCart()
        }
        b.btnCheckout.setOnClickListener { checkout() }

        b.btnShopDetails.setOnClickListener { showShopDetailsDialog(forceRequired = false) }
        b.btnAddProduct.setOnClickListener { showProductDialog(null) }
        b.etSearchProduct.addTextChangedListener(simpleWatcher { refreshProducts() })
    }

    private fun submitManualBarcode() {
        val code = b.etBarcode.text.toString().trim()
        if (code.isEmpty()) return
        b.etBarcode.setText("")
        onBarcodeScanned(code)
    }

    private fun onBarcodeScanned(code: String) {
        val product = products.find { it.barcode == code }
        beep()
        if (product != null) {
            if (addToCart(product)) {
                toast("Added: ${product.name}")
            }
        } else {
            toast("New barcode: $code")
            showProductDialog(null, prefillBarcode = code, addToCartAfter = true)
        }
    }

    private fun addToCart(p: Product): Boolean {
        if (p.stock <= 0) {
            toast("Out of stock: ${p.name}")
            return false
        }
        val existing = cart.find { it.barcode == p.barcode }
        if (existing != null) {
            if (existing.qty >= p.stock) {
                toast("Only ${p.stock} left in stock for ${p.name}")
                return false
            }
            existing.qty++
        } else {
            cart.add(CartItem(p.barcode, p.name, p.price, p.gst, 1))
        }
        refreshCart()
        return true
    }

    private fun calculateTotals(): Triple<Double, Double, Double> {
        val subtotal = cart.sumOf { it.price * it.qty }
        val discount = (b.etDiscount.text.toString().toDoubleOrNull() ?: 0.0).coerceIn(0.0, subtotal)
        val ratio = if (subtotal > 0) (subtotal - discount) / subtotal else 0.0
        val tax = if (b.cbGst.isChecked) cart.sumOf { it.price * it.qty * ratio * (it.gst / 100.0) } else 0.0
        val grand = subtotal - discount + tax
        return Triple(subtotal, tax, grand)
    }

    private fun refreshAll() {
        b.tvBillBadge.text = "Bill #$nextBillNo"
        refreshCart()
        refreshProducts()
        refreshBills()
    }

    private fun refreshCart() {
        cartAdapter.update(cart.toList())
        b.tvEmptyCart.visibility = if (cart.isEmpty()) View.VISIBLE else View.GONE
        b.tvBillBadge.text = "Bill #$nextBillNo"
        refreshCartTotals()
    }

    private fun refreshCartTotals() {
        val (sub, tax, grand) = calculateTotals()
        b.tvSubTax.text = String.format(Locale.US, "Sub ₹%.2f  |  GST ₹%.2f", sub, tax)
        b.tvGrandTotal.text = String.format(Locale.US, "Total: ₹%.2f", grand)
    }

    private fun refreshProducts() {
        val q = b.etSearchProduct.text.toString().trim().lowercase()
        val filtered = if (q.isEmpty()) products else products.filter {
            it.name.lowercase().contains(q) || it.barcode.lowercase().contains(q)
        }
        productAdapter.update(filtered)
        quickAdapter.update(products)
    }

    private fun refreshBills() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todaySales = bills.filter { sdf.format(Date(it.timestamp)) == today }.sumOf { it.grandTotal }
        b.tvTodaySales.text = String.format(Locale.US, "₹%.2f", todaySales)
        b.tvTotalBills.text = bills.size.toString()
        b.tvEmptyBills.visibility = if (bills.isEmpty()) View.VISIBLE else View.GONE
        billAdapter.update(bills.toList())
    }

    private fun checkout() {
        if (!shopDetails.isComplete()) {
            toast("Please enter Shop Name & Mobile No first")
            showShopDetailsDialog(forceRequired = true)
            return
        }
        if (cart.isEmpty()) {
            toast("Cart is empty")
            return
        }
        val outOfStockItem = cart.firstOrNull { ci ->
            val p = products.find { it.barcode == ci.barcode }
            p != null && ci.qty > p.stock
        }
        if (outOfStockItem != null) {
            val available = products.find { it.barcode == outOfStockItem.barcode }?.stock ?: 0
            toast("Only $available left in stock for ${outOfStockItem.name}")
            return
        }
        val (sub, tax, grand) = calculateTotals()
        val discount = (b.etDiscount.text.toString().toDoubleOrNull() ?: 0.0).coerceIn(0.0, sub)
        val mode = when (b.rgPayment.checkedRadioButtonId) {
            R.id.rbUpi -> "UPI"
            R.id.rbCard -> "Card"
            else -> "Cash"
        }

        val bill = Bill(
            billNo = nextBillNo++,
            timestamp = System.currentTimeMillis(),
            paymentMode = mode,
            items = cart.map { it.copy() },
            subtotal = sub,
            discount = discount,
            tax = tax,
            grandTotal = grand
        )

        cart.forEach { ci ->
            products.find { it.barcode == ci.barcode }?.let { p ->
                p.stock = (p.stock - ci.qty).coerceAtLeast(0)
            }
        }
        bills.add(0, bill)
        storage.saveProducts(products)
        storage.saveBills(bills, nextBillNo)

        cart.clear()
        b.etDiscount.setText("")
        refreshAll()
        showReceiptDialog(bill)
    }

    private fun showProductDialog(
        existing: Product?,
        prefillBarcode: String = "",
        addToCartAfter: Boolean = false
    ) {
        val db = DialogProductBinding.inflate(LayoutInflater.from(this))
        if (existing != null) {
            db.etProdBarcode.setText(existing.barcode)
            db.etProdName.setText(existing.name)
            db.etProdCategory.setText(existing.category)
            db.etProdPrice.setText(existing.price.toString())
            db.etProdGst.setText(existing.gst.toString())
            db.etProdStock.setText(existing.stock.toString())
        } else {
            db.etProdBarcode.setText(prefillBarcode)
        }

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Add Product" else "Edit Product")
            .setView(db.root)
            .setPositiveButton("Save") { _, _ ->
                val barcode = db.etProdBarcode.text.toString().trim()
                val name = db.etProdName.text.toString().trim()
                val price = db.etProdPrice.text.toString().toDoubleOrNull()
                if (barcode.isEmpty() || name.isEmpty() || price == null) {
                    toast("Barcode, name and price required")
                    return@setPositiveButton
                }
                val item = Product(
                    barcode = barcode,
                    name = name,
                    category = db.etProdCategory.text.toString().trim().ifEmpty { "General" },
                    price = price,
                    gst = db.etProdGst.text.toString().toDoubleOrNull() ?: 0.0,
                    stock = db.etProdStock.text.toString().toIntOrNull() ?: 0
                )
                if (existing != null) {
                    val idx = products.indexOfFirst { it.barcode == existing.barcode }
                    if (idx >= 0) products[idx] = item
                } else {
                    if (products.any { it.barcode == barcode }) {
                        toast("Barcode already exists")
                        return@setPositiveButton
                    }
                    products.add(0, item)
                    if (addToCartAfter) addToCart(item)
                }
                storage.saveProducts(products)
                refreshProducts()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showShopDetailsDialog(forceRequired: Boolean) {
        val db = DialogShopBinding.inflate(LayoutInflater.from(this))
        db.etShopName.setText(shopDetails.name)
        db.etShopMobile.setText(shopDetails.mobile)
        db.etShopAddress.setText(shopDetails.address)
        db.etShopWebsite.setText(shopDetails.website)

        val builder = AlertDialog.Builder(this)
            .setTitle("Shop / Business Details")
            .setView(db.root)
            .setCancelable(!forceRequired)
            .setPositiveButton("Save", null)

        if (!forceRequired) {
            builder.setNegativeButton("Cancel", null)
        }

        val dialog = builder.create()
        dialog.show()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = db.etShopName.text.toString().trim()
            val mobile = db.etShopMobile.text.toString().trim()
            val address = db.etShopAddress.text.toString().trim()
            val website = db.etShopWebsite.text.toString().trim()

            if (name.isEmpty()) {
                db.etShopName.error = "Business / Shop name is required"
                db.etShopName.requestFocus()
                return@setOnClickListener
            }
            if (mobile.length < 10) {
                db.etShopMobile.error = "Enter valid mobile number"
                db.etShopMobile.requestFocus()
                return@setOnClickListener
            }

            shopDetails = ShopDetails(name, mobile, address, website)
            storage.saveShopDetails(shopDetails)
            toast("Shop details saved")
            dialog.dismiss()
        }
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    private fun showReceiptDialog(bill: Bill) {
        val dt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(bill.timestamp))
        val html = buildInvoiceHtml(bill, dt)

        val dialogHeight = (resources.displayMetrics.heightPixels * 0.62).toInt()
        val container = android.widget.FrameLayout(this)
        val webView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.WHITE)
            settings.builtInZoomControls = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            isVerticalScrollBarEnabled = true
            loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
        container.addView(
            webView,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                dialogHeight
            )
        )

        val dialog = AlertDialog.Builder(this)
            .setTitle("Invoice #${bill.billNo}")
            .setView(container)
            .setPositiveButton("Print / PDF") { _, _ -> printReceipt(bill, dt) }
            .setNegativeButton("Close", null)
            .create()

        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun buildInvoiceHtml(bill: Bill, dt: String): String {
        val shopName = escapeHtml(shopDetails.name.ifBlank { "SCANPAY STORE" }.uppercase(Locale.getDefault()))
        val shopMobile = escapeHtml(shopDetails.mobile)
        val addressLine = if (shopDetails.address.isNotBlank()) {
            "<div class='meta'>${escapeHtml(shopDetails.address).replace("\n", "<br>")}</div>"
        } else ""
        val websiteLine = if (shopDetails.website.isNotBlank()) {
            "<div class='meta'>Web: ${escapeHtml(shopDetails.website)}</div>"
        } else ""
        val discountRow = if (bill.discount > 0.0) {
            "<tr><td class='lbl'>Discount</td><td class='val'>-₹${String.format(Locale.US, "%.2f", bill.discount)}</td></tr>"
        } else ""

        val itemRows = bill.items.joinToString("") { item ->
            val amt = item.qty * item.price
            val gstTag = if (item.gst > 0) " <span class='gst'>GST ${item.gst}%</span>" else ""
            """
            <tr>
              <td class='item-cell'>${escapeHtml(item.name)}$gstTag</td>
              <td class='num'>${item.qty}</td>
              <td class='num'>${String.format(Locale.US, "%.2f", item.price)}</td>
              <td class='num amt'>${String.format(Locale.US, "%.2f", amt)}</td>
            </tr>
            """.trimIndent()
        }

        val totalQty = bill.items.sumOf { it.qty }

        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name='viewport' content='width=device-width, initial-scale=1.0'>
              <style>
                body { font-family: -apple-system, Roboto, Arial, sans-serif; margin: 0; padding: 14px; color: #051F20; background: #ffffff; font-size: 13px; }
                .invoice { border: 1.5px solid #8EB69B; border-radius: 10px; padding: 16px; max-width: 480px; margin: 0 auto; }
                .brand { text-align: center; border-bottom: 2px solid #163832; padding-bottom: 10px; margin-bottom: 10px; }
                .shop-name { font-size: 19px; font-weight: 800; letter-spacing: 0.6px; color: #051F20; }
                .meta { font-size: 11.5px; color: #235347; margin-top: 2px; line-height: 1.35; }
                .tag { display: inline-block; margin-top: 6px; padding: 3px 12px; background: #DAF1DE; color: #0B2B26; border-radius: 99px; font-size: 10.5px; font-weight: 700; letter-spacing: 0.8px; }
                .info-grid { width: 100%; border-collapse: collapse; margin-bottom: 10px; font-size: 12px; }
                .info-grid td { padding: 2px 0; color: #0B2B26; }
                .info-right { text-align: right; }
                .items { width: 100%; border-collapse: collapse; margin: 8px 0; }
                .items th { background: #DAF1DE; color: #051F20; font-size: 11px; text-transform: uppercase; letter-spacing: 0.4px; padding: 7px 4px; border-top: 1px solid #8EB69B; border-bottom: 1px solid #8EB69B; text-align: left; }
                .items th.num, .items td.num { text-align: right; }
                .items td { padding: 7px 4px; border-bottom: 1px dashed #8EB69B; vertical-align: top; font-size: 12px; }
                .item-cell { font-weight: 600; color: #051F20; }
                .gst { display: block; font-size: 10px; font-weight: 400; color: #235347; }
                .amt { font-weight: 700; color: #0B2B26; }
                .totals { width: 100%; border-collapse: collapse; margin-top: 6px; }
                .totals td { padding: 4px 2px; font-size: 12.5px; }
                .totals .lbl { color: #235347; }
                .totals .val { text-align: right; font-weight: 600; color: #051F20; }
                .grand-row td { background: #051F20; color: #DAF1DE; font-size: 15px; font-weight: 800; padding: 10px 10px; border-radius: 6px; }
                .summary-note { font-size: 11px; color: #235347; margin-top: 6px; }
                .footer { text-align: center; border-top: 1px dashed #8EB69B; margin-top: 14px; padding-top: 10px; font-size: 11.5px; color: #235347; }
                .footer b { color: #051F20; }
                .powered { font-size: 10px; color: #8EB69B; margin-top: 4px; font-weight: 600; }
              </style>
            </head>
            <body>
              <div class='invoice'>
                <div class='brand'>
                  <div class='shop-name'>$shopName</div>
                  $addressLine
                  <div class='meta'><b>Mob:</b> $shopMobile</div>
                  $websiteLine
                  <div class='tag'>TAX INVOICE</div>
                </div>

                <table class='info-grid'>
                  <tr>
                    <td><b>Invoice #:</b> ${bill.billNo}</td>
                    <td class='info-right'><b>Payment:</b> ${escapeHtml(bill.paymentMode)}</td>
                  </tr>
                  <tr>
                    <td colspan='2'><b>Date:</b> $dt</td>
                  </tr>
                </table>

                <table class='items'>
                  <thead>
                    <tr>
                      <th>Item</th>
                      <th class='num'>Qty</th>
                      <th class='num'>Rate</th>
                      <th class='num'>Amount</th>
                    </tr>
                  </thead>
                  <tbody>
                    $itemRows
                  </tbody>
                </table>

                <table class='totals'>
                  <tr><td class='lbl'>Subtotal</td><td class='val'>₹${String.format(Locale.US, "%.2f", bill.subtotal)}</td></tr>
                  $discountRow
                  <tr><td class='lbl'>GST</td><td class='val'>₹${String.format(Locale.US, "%.2f", bill.tax)}</td></tr>
                </table>

                <table class='totals' style='margin-top:6px;'>
                  <tr class='grand-row'>
                    <td>GRAND TOTAL</td>
                    <td style='text-align:right;'>₹${String.format(Locale.US, "%.2f", bill.grandTotal)}</td>
                  </tr>
                </table>

                <div class='summary-note'>Total Items: ${bill.items.size} &nbsp;|&nbsp; Total Qty: $totalQty</div>

                <div class='footer'>
                  <b>Thank you for shopping with us!</b><br>
                  Please visit again.
                  <div class='powered'>Generated by ScanPay</div>
                </div>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun printReceipt(bill: Bill, dt: String) {
        val webView = WebView(this)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val pm = getSystemService(Context.PRINT_SERVICE) as PrintManager
                val adapter = view.createPrintDocumentAdapter("Bill_${bill.billNo}")
                pm.print("ScanPay_Bill_${bill.billNo}", adapter, PrintAttributes.Builder().build())
            }
        }
        webView.loadDataWithBaseURL(null, buildInvoiceHtml(bill, dt), "text/html", "UTF-8", null)
        printWebView = webView
    }

    @OptIn(ExperimentalGetImage::class)
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = b.previewView.surfaceProvider
                }
                val scanner = BarcodeScanning.getClient()
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor!!) { proxy ->
                    val mediaImage = proxy.image
                    if (mediaImage != null) {
                        val image = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                        scanner.process(image)
                            .addOnSuccessListener { barcodes ->
                                val raw = barcodes.firstOrNull()?.rawValue?.trim()
                                val now = System.currentTimeMillis()
                                if (!raw.isNullOrEmpty() && (raw != lastCode || now - lastScanTime > 1500)) {
                                    lastCode = raw
                                    lastScanTime = now
                                    runOnUiThread { onBarcodeScanned(raw) }
                                }
                            }
                            .addOnCompleteListener { proxy.close() }
                    } else {
                        proxy.close()
                    }
                }

                cameraProvider?.unbindAll()
                cameraProvider?.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                isScanning = true
                b.previewView.visibility = View.VISIBLE
                b.scannerPlaceholder.visibility = View.GONE
                b.btnStopScan.visibility = View.VISIBLE
            } catch (e: Exception) {
                toast("Camera error: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera() {
        cameraProvider?.unbindAll()
        isScanning = false
        b.previewView.visibility = View.GONE
        b.scannerPlaceholder.visibility = View.VISIBLE
        b.btnStopScan.visibility = View.GONE
    }

    private fun beep() {
        try { toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 90) } catch (_: Exception) {}
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun simpleWatcher(onChanged: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { onChanged() }
        override fun afterTextChanged(s: Editable?) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor?.shutdown()
        toneGen?.release()
    }
}
