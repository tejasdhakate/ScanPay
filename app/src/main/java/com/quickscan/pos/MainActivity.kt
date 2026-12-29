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
import android.util.Size
import android.view.LayoutInflater
import android.view.MotionEvent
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
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.quickscan.pos.databinding.ActivityMainBinding
import com.quickscan.pos.databinding.DialogPaymentBinding
import com.quickscan.pos.databinding.DialogProductBinding
import com.quickscan.pos.databinding.DialogShopBinding
import com.quickscan.pos.databinding.DialogThermalPrintBinding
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
    private var isProductDialogOpen = false
    private var pendingCode = ""
    private var pendingCodeHits = 0
    private var lastCode = ""
    private var lastMatchedCode = ""
    private var lastCodeGoneAt = 0L
    private var lastScanTime = 0L
    private var toneGen: ToneGenerator? = null
    private var printWebView: WebView? = null
    private var activeProfileQrPreview: android.widget.ImageView? = null
    private var activeProfileQrStatus: android.widget.TextView? = null
    private var activeProfileRemoveQrBtn: android.view.View? = null

    private val qrPickerLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                try {
                    val rawBmp = contentResolver.openInputStream(uri)?.use { input ->
                        android.graphics.BitmapFactory.decodeStream(input)
                    }
                    if (rawBmp == null) {
                        toast("Could not read image")
                        return@registerForActivityResult
                    }
                    autoCropAndSaveQr(rawBmp) { saved ->
                        activeProfileQrPreview?.let {
                            refreshProfileQrUi(it, activeProfileQrStatus, activeProfileRemoveQrBtn)
                        }
                        toast(if (saved) "QR detected, cropped & saved!" else "QR uploaded!")
                    }
                } catch (e: Exception) {
                    toast("Failed to save QR: ${e.message}")
                }
            }
        }

    private fun getUpiQrFile(): java.io.File = java.io.File(filesDir, "upi_qr.png")

    private fun cropBitmapToSquare(src: android.graphics.Bitmap, rect: android.graphics.Rect): android.graphics.Bitmap {
        val qrW = rect.width().coerceAtLeast(1)
        val qrH = rect.height().coerceAtLeast(1)
        val side = maxOf(qrW, qrH)
        val pad = (side * 0.10f).toInt().coerceAtLeast(12)
        val cx = rect.centerX()
        val cy = rect.centerY()
        val half = side / 2 + pad

        val left = (cx - half).coerceAtLeast(0)
        val top = (cy - half).coerceAtLeast(0)
        val right = (cx + half).coerceAtMost(src.width)
        val bottom = (cy + half).coerceAtMost(src.height)
        val cropW = (right - left).coerceAtLeast(1)
        val cropH = (bottom - top).coerceAtLeast(1)

        val cropped = android.graphics.Bitmap.createBitmap(src, left, top, cropW, cropH)
        val outSize = maxOf(cropW, cropH).coerceIn(320, 900)
        val out = android.graphics.Bitmap.createBitmap(outSize, outSize, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)

        val scale = outSize.toFloat() / maxOf(cropW, cropH)
        val dstW = cropW * scale
        val dstH = cropH * scale
        val dx = (outSize - dstW) / 2f
        val dy = (outSize - dstH) / 2f
        val dst = android.graphics.RectF(dx, dy, dx + dstW, dy + dstH)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(cropped, null, dst, paint)
        return out
    }

    private fun buildDynamicUpiUri(baseUri: String, amount: Double, billNo: Int): String {
        val parsed = android.net.Uri.parse(baseUri)
        val builder = parsed.buildUpon().clearQuery()
        for (key in parsed.queryParameterNames) {
            if (key.equals("am", true) || key.equals("cu", true) || key.equals("tn", true)) continue
            parsed.getQueryParameter(key)?.let { builder.appendQueryParameter(key, it) }
        }
        builder.appendQueryParameter("am", String.format(Locale.US, "%.2f", amount))
        builder.appendQueryParameter("cu", "INR")
        builder.appendQueryParameter("tn", "Bill #$billNo")
        return builder.build().toString()
    }

    private fun generateRealQrBitmap(content: String, sizePx: Int = 600): android.graphics.Bitmap {
        val hints = hashMapOf<EncodeHintType, Any>(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        val dark = android.graphics.Color.parseColor("#051F20")
        val light = android.graphics.Color.WHITE
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (matrix.get(x, y)) dark else light
            }
        }
        return android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888)
    }

    private fun autoCropAndSaveQr(src: android.graphics.Bitmap, onDone: (Boolean) -> Unit) {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        val scanner = BarcodeScanning.getClient(options)
        val image = InputImage.fromBitmap(src, 0)
        scanner.process(image)
            .addOnSuccessListener { barcodes ->
                val qr = barcodes.firstOrNull()
                val raw = qr?.rawValue?.trim()
                if (!raw.isNullOrEmpty() && raw.startsWith("upi://", ignoreCase = true)) {
                    storage.saveUpiBaseUri(raw)
                }
                val box = qr?.boundingBox
                val finalBmp = if (box != null) cropBitmapToSquare(src, box) else src
                saveBitmapToFile(finalBmp, getUpiQrFile())
                runOnUiThread { onDone(box != null || !raw.isNullOrEmpty()) }
            }
            .addOnFailureListener {
                saveBitmapToFile(src, getUpiQrFile())
                runOnUiThread { onDone(false) }
            }
    }

    private fun saveBitmapToFile(bmp: android.graphics.Bitmap, file: java.io.File) {
        file.outputStream().use { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun loadUploadedQrBitmap(): android.graphics.Bitmap? {
        val f = getUpiQrFile()
        if (!f.exists() || f.length() == 0L) return null
        return try {
            android.graphics.BitmapFactory.decodeFile(f.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    private fun refreshProfileQrUi(
        preview: android.widget.ImageView,
        status: android.widget.TextView?,
        removeBtn: android.view.View?
    ) {
        val custom = loadUploadedQrBitmap()
        if (custom != null) {
            preview.setImageBitmap(custom)
            status?.text = "Custom UPI QR active (auto-aligned & cropped)."
            removeBtn?.visibility = View.VISIBLE
        } else {
            preview.setImageBitmap(createDummyQrBitmap("upi://pay?pa=scanpay@upi&demo=1", 260))
            status?.text = "Using demo QR — upload any PhonePe / GPay / Paytm QR."
            removeBtn?.visibility = View.GONE
        }
    }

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

        // Auto-sync cloud backup when logged in with Firebase
        AuthManager(this).currentUid()?.let { uid ->
            CloudSync.pull(uid, storage) { applied ->
                if (applied) {
                    runOnUiThread {
                        products = storage.loadProducts()
                        bills = storage.loadBills()
                        nextBillNo = storage.getNextBillNo()
                        shopDetails = storage.loadShopDetails()
                        refreshAll()
                        toast("Cloud data synced")
                    }
                }
            }
        }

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
                pushCloud()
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
        b.btnExportCsv.setOnClickListener { exportBillsCsv() }
        b.btnAddProduct.setOnClickListener { showProductDialog(null) }
        b.etSearchProduct.addTextChangedListener(simpleWatcher { refreshProducts() })
    }

    private fun submitManualBarcode() {
        val code = b.etBarcode.text.toString().trim()
        if (code.isEmpty()) return
        b.etBarcode.setText("")
        onBarcodeScanned(code)
    }

    private fun findProductByBarcode(scanned: String): Product? {
        val clean = scanned.trim()
        val noLeadingZeros = clean.trimStart('0')
        val digitsOnly = clean.filter { it.isDigit() }
        val digitsNoZeros = digitsOnly.trimStart('0')
        return products.find { p ->
            val pb = p.barcode.trim()
            val pbNoZeros = pb.trimStart('0')
            pb == clean ||
                (noLeadingZeros.isNotEmpty() && pbNoZeros == noLeadingZeros) ||
                (digitsNoZeros.length >= 8 && pbNoZeros == digitsNoZeros) ||
                (digitsOnly.length == 13 && pb.length == 12 && digitsOnly.startsWith(pb)) ||
                (digitsOnly.length == 13 && pb.length == 12 && digitsOnly.endsWith(pb))
        }
    }

    private fun onBarcodeScanned(code: String) {
        if (isProductDialogOpen) return
        val product = findProductByBarcode(code)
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
            billNo = nextBillNo,
            timestamp = System.currentTimeMillis(),
            paymentMode = mode,
            items = cart.map { it.copy() },
            subtotal = sub,
            discount = discount,
            tax = tax,
            grandTotal = grand,
            paymentStatus = if (mode == "Cash") "PENDING" else "PAID"
        )

        if (mode == "Cash") {
            // Cash: create bill first (PENDING), collect payment after
            finalizeBill(bill)
            showReceiptDialog(bill)
        } else {
            // UPI / Card: show payment dialog first, then thermal printer animation on Payment Done
            showPaymentDialog(bill, isUpi = (mode == "UPI"))
        }
    }

    private fun finalizeBill(bill: Bill) {
        nextBillNo = maxOf(nextBillNo + 1, bill.billNo + 1)
        bill.items.forEach { ci ->
            products.find { it.barcode == ci.barcode }?.let { p ->
                p.stock = (p.stock - ci.qty).coerceAtLeast(0)
            }
        }
        bills.add(0, bill)
        storage.saveProducts(products)
        storage.saveBills(bills, nextBillNo)
        pushCloud()

        cart.clear()
        b.etDiscount.setText("")
        refreshAll()
    }

    private fun createDummyQrBitmap(seedText: String, sizePx: Int = 520): android.graphics.Bitmap =
        try {
            generateRealQrBitmap(seedText, sizePx)
        } catch (_: Exception) {
            android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888)
        }

    private fun showPaymentDialog(bill: Bill, isUpi: Boolean) {
        val db = DialogPaymentBinding.inflate(LayoutInflater.from(this))
        val amtText = String.format(Locale.US, "₹%.2f", bill.grandTotal)
        db.tvPayShop.text = shopDetails.name.ifBlank { "ScanPay Store" }
        db.tvPayAmount.text = amtText

        if (isUpi) {
            val uploadedQr = loadUploadedQrBitmap()
            val baseUpiUri = storage.loadUpiBaseUri()
            db.tvPayHeader.text = "Scan & Pay (UPI)"
            db.qrContainer.visibility = View.VISIBLE
            db.cardContainer.visibility = View.GONE

            if (baseUpiUri.isNotBlank()) {
                val dynamicUri = buildDynamicUpiUri(baseUpiUri, bill.grandTotal, bill.billNo)
                db.ivDummyQr.setImageBitmap(generateRealQrBitmap(dynamicUri, 600))
                db.tvPaySubtitle.text = String.format(
                    Locale.US,
                    "Auto-amount ₹%.2f  •  Scan with any UPI app",
                    bill.grandTotal
                )
            } else if (uploadedQr != null) {
                db.ivDummyQr.setImageBitmap(uploadedQr)
                db.tvPaySubtitle.text = "Status: WAITING FOR PAYMENT  •  Bill #${bill.billNo}"
                // Extract UPI URI from existing uploaded QR & immediately regenerate with exact cart amount!
                autoCropAndSaveQr(uploadedQr) {
                    val newBase = storage.loadUpiBaseUri()
                    if (newBase.isNotBlank()) {
                        val dynamicUri = buildDynamicUpiUri(newBase, bill.grandTotal, bill.billNo)
                        runOnUiThread {
                            db.ivDummyQr.setImageBitmap(generateRealQrBitmap(dynamicUri, 600))
                            db.tvPaySubtitle.text = String.format(
                                Locale.US,
                                "Auto-amount ₹%.2f  •  Scan with any UPI app",
                                bill.grandTotal
                            )
                        }
                    } else {
                        val refined = loadUploadedQrBitmap()
                        if (refined != null) runOnUiThread { db.ivDummyQr.setImageBitmap(refined) }
                    }
                }
            } else {
                val demoUri = buildDynamicUpiUri(
                    "upi://pay?pa=scanpay@upi&pn=${android.net.Uri.encode(shopDetails.name.ifBlank { "ScanPay Store" })}",
                    bill.grandTotal,
                    bill.billNo
                )
                db.ivDummyQr.setImageBitmap(generateRealQrBitmap(demoUri, 600))
                db.tvPaySubtitle.text = String.format(
                    Locale.US,
                    "Demo QR (₹%.2f)  •  Upload your QR in Profile",
                    bill.grandTotal
                )
            }
        } else {
            db.tvPayHeader.text = "Card Payment"
            db.qrContainer.visibility = View.GONE
            db.cardContainer.visibility = View.VISIBLE
            db.tvPaySubtitle.text = "Status: WAITING FOR PAYMENT  •  Bill #${bill.billNo}"
        }

        val dialog = AlertDialog.Builder(this)
            .setView(db.root)
            .setCancelable(false)
            .create()

        db.btnPayCancel.setOnClickListener { dialog.dismiss() }
        db.btnPayDone.setOnClickListener {
            dialog.dismiss()
            finalizeBill(bill)
            beep()
            showThermalPrintDialog(bill)
        }

        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun showThermalPrintDialog(bill: Bill) {
        val dt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(bill.timestamp))
        val db = DialogThermalPrintBinding.inflate(LayoutInflater.from(this))

        val sb = StringBuilder()
        val shopName = shopDetails.name.ifBlank { "SCANPAY STORE" }.uppercase(Locale.getDefault())
        sb.append(shopName).append("\n")
        if (shopDetails.address.isNotBlank()) sb.append(shopDetails.address).append("\n")
        if (shopDetails.mobile.isNotBlank()) sb.append("Mob: ").append(shopDetails.mobile).append("\n")
        if (shopDetails.website.isNotBlank()) sb.append("Web: ").append(shopDetails.website).append("\n")
        sb.append("--------------------------------\n")
        sb.append("Bill #${bill.billNo}  |  ${bill.paymentMode}\n")
        sb.append("$dt\n")
        sb.append("--------------------------------\n")
        bill.items.forEach { item ->
            sb.append("${item.name}\n")
            sb.append(
                String.format(
                    Locale.US,
                    "  %d x %.2f  =  Rs.%.2f\n",
                    item.qty,
                    item.price,
                    item.qty * item.price
                )
            )
        }
        sb.append("--------------------------------\n")
        sb.append(String.format(Locale.US, "Subtotal : Rs.%.2f\n", bill.subtotal))
        if (bill.discount > 0) sb.append(String.format(Locale.US, "Discount : -Rs.%.2f\n", bill.discount))
        sb.append(String.format(Locale.US, "GST      : Rs.%.2f\n", bill.tax))
        sb.append("================================\n")
        sb.append(String.format(Locale.US, "TOTAL    : Rs.%.2f\n", bill.grandTotal))
        sb.append("STATUS   : PAID (${bill.paymentMode})\n")
        sb.append("================================\n")
        sb.append("  Thank you! Visit again.")

        db.tvThermalText.text = sb.toString()
        db.tvPaidBadge.text = "PAID • ${bill.paymentMode.uppercase(Locale.getDefault())}"
        db.tvPrinterStatus.text = "PRINTING RECEIPT..."

        val dialog = AlertDialog.Builder(this)
            .setView(db.root)
            .setCancelable(false)
            .create()

        db.btnThermalClose.setOnClickListener { dialog.dismiss() }
        db.btnThermalPrintPdf.setOnClickListener {
            printReceipt(bill, dt)
        }

        // Thermal printer slide-out animation!
        db.receiptPaper.alpha = 0.98f
        db.receiptPaper.post {
            val slideHeight = maxOf(db.receiptPaper.height, 900).toFloat()
            db.receiptPaper.translationY = -slideHeight
            db.receiptPaper.animate()
                .translationY(0f)
                .setDuration(1900)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.2f))
                .withEndAction {
                    db.tvPrinterStatus.text = "PRINTED SUCCESSFULLY"
                    beep()
                }
                .start()
        }

        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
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

        isProductDialogOpen = true
        val dialog = AlertDialog.Builder(this)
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
                pushCloud()
                refreshProducts()
            }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener {
                isProductDialogOpen = false
                pendingCode = ""
                pendingCodeHits = 0
            }
            .create()
        dialog.show()
    }

    private fun showShopDetailsDialog(forceRequired: Boolean) {
        val db = DialogShopBinding.inflate(LayoutInflater.from(this))
        db.etShopName.setText(shopDetails.name)
        db.etShopMobile.setText(shopDetails.mobile)
        db.etShopAddress.setText(shopDetails.address)
        db.etShopWebsite.setText(shopDetails.website)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Shop Profile & Settings")
            .setView(db.root)
            .setCancelable(!forceRequired)
            .setPositiveButton("Save", null)
            .apply {
                if (!forceRequired) setNegativeButton("Cancel", null)
            }
            .create()

        // QR Upload UI wiring
        activeProfileQrPreview = db.ivProfileQrPreview
        activeProfileQrStatus = db.tvQrStatus
        activeProfileRemoveQrBtn = db.btnRemoveQr
        refreshProfileQrUi(db.ivProfileQrPreview, db.tvQrStatus, db.btnRemoveQr)

        db.btnUploadQr.setOnClickListener {
            qrPickerLauncher.launch("image/*")
        }
        db.btnRemoveQr.setOnClickListener {
            val f = getUpiQrFile()
            if (f.exists()) f.delete()
            storage.saveUpiBaseUri("")
            refreshProfileQrUi(db.ivProfileQrPreview, db.tvQrStatus, db.btnRemoveQr)
            toast("Custom QR removed")
        }

        // Transactions quick summary
        val paidCount = bills.count { it.paymentStatus.equals("PAID", ignoreCase = true) }
        val pendingCount = bills.size - paidCount
        val totalRevenue = bills.sumOf { it.grandTotal }
        db.tvProfileTxnSummary.text = String.format(
            Locale.US,
            "Paid: %d  |  Pending: %d  |  Total: ₹%.2f",
            paidCount,
            pendingCount,
            totalRevenue
        )
        db.btnViewTransactions.setOnClickListener {
            if (!shopDetails.isComplete()) {
                toast("Save Shop Name & Mobile first")
                return@setOnClickListener
            }
            dialog.dismiss()
            b.bottomNav.selectedItemId = R.id.nav_bills
        }

        val auth = AuthManager(this)
        db.tvAccountEmail.text = "Account: ${auth.currentEmail().ifBlank { "Offline Mode" }}"
        db.btnBackupData.setOnClickListener { exportBackupJson() }
        db.btnLogout.setOnClickListener {
            dialog.dismiss()
            auth.logout()
            startActivity(android.content.Intent(this, AuthActivity::class.java))
            finish()
        }

        dialog.setOnDismissListener {
            activeProfileQrPreview = null
            activeProfileQrStatus = null
            activeProfileRemoveQrBtn = null
        }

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
            pushCloud()
            toast("Shop details saved")
            dialog.dismiss()
        }
    }

    private fun exportBillsCsv() {
        if (bills.isEmpty()) {
            toast("No bills to export")
            return
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder()
        sb.append("BillNo,Date,PaymentMode,Status,ItemsCount,Subtotal,Discount,GST,GrandTotal\n")
        for (bill in bills) {
            val count = bill.items.sumOf { it.qty }
            sb.append(
                "${bill.billNo},\"${sdf.format(Date(bill.timestamp))}\",${bill.paymentMode},${bill.paymentStatus},$count," +
                    "${String.format(Locale.US, "%.2f", bill.subtotal)}," +
                    "${String.format(Locale.US, "%.2f", bill.discount)}," +
                    "${String.format(Locale.US, "%.2f", bill.tax)}," +
                    "${String.format(Locale.US, "%.2f", bill.grandTotal)}\n"
            )
        }
        val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "ScanPay Sales & GST Report")
            putExtra(android.content.Intent.EXTRA_TEXT, sb.toString())
        }
        startActivity(android.content.Intent.createChooser(share, "Share Sales Report (CSV / Excel)"))
    }

    private fun exportBackupJson() {
        val root = org.json.JSONObject().apply {
            put("app", "ScanPay")
            put("version", "1.2.0")
            put("exportedAt", System.currentTimeMillis())
            put("shop", org.json.JSONObject().apply {
                put("name", shopDetails.name)
                put("mobile", shopDetails.mobile)
                put("address", shopDetails.address)
                put("website", shopDetails.website)
            })
            put("productsCount", products.size)
            put("billsCount", bills.size)
            put("products", org.json.JSONArray().apply {
                products.forEach { p ->
                    put(org.json.JSONObject().apply {
                        put("barcode", p.barcode)
                        put("name", p.name)
                        put("category", p.category)
                        put("price", p.price)
                        put("gst", p.gst)
                        put("stock", p.stock)
                    })
                }
            })
            put("bills", org.json.JSONArray().apply {
                bills.forEach { bill ->
                    put(org.json.JSONObject().apply {
                        put("billNo", bill.billNo)
                        put("timestamp", bill.timestamp)
                        put("paymentMode", bill.paymentMode)
                        put("paymentStatus", bill.paymentStatus)
                        put("subtotal", bill.subtotal)
                        put("discount", bill.discount)
                        put("tax", bill.tax)
                        put("grandTotal", bill.grandTotal)
                    })
                }
            })
        }
        val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "ScanPay Backup JSON")
            putExtra(android.content.Intent.EXTRA_TEXT, root.toString(2))
        }
        startActivity(android.content.Intent.createChooser(share, "Save ScanPay Backup"))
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

        val isPaid = bill.paymentStatus.equals("PAID", ignoreCase = true)
        val builder = AlertDialog.Builder(this)
            .setTitle("Invoice #${bill.billNo}  •  ${if (isPaid) "PAID" else "PENDING"}")
            .setView(container)
            .setPositiveButton("Print / PDF") { _, _ -> printReceipt(bill, dt) }
            .setNegativeButton("Close", null)

        if (!isPaid) {
            builder.setNeutralButton("Mark Paid") { _, _ ->
                bill.paymentStatus = "PAID"
                storage.saveBills(bills, nextBillNo)
                refreshBills()
                toast("Bill #${bill.billNo} marked PAID")
            }
        }

        val dialog = builder.create()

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
                    <td class='info-right'><b>Payment:</b> ${escapeHtml(bill.paymentMode)} (${escapeHtml(bill.paymentStatus.uppercase(Locale.getDefault()))})</td>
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
                val options = BarcodeScannerOptions.Builder()
                    .setBarcodeFormats(
                        Barcode.FORMAT_CODE_128,
                        Barcode.FORMAT_EAN_13,
                        Barcode.FORMAT_UPC_A,
                        Barcode.FORMAT_UPC_E,
                        Barcode.FORMAT_CODE_39,
                        Barcode.FORMAT_QR_CODE
                    )
                    .build()
                val scanner = BarcodeScanning.getClient(options)
                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor!!) { proxy ->
                    val mediaImage = proxy.image
                    if (mediaImage != null && !isProductDialogOpen) {
                        val image = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                        scanner.process(image)
                            .addOnSuccessListener { barcodes ->
                                val now = System.currentTimeMillis()
                                val rawList = barcodes.mapNotNull { it.rawValue?.trim() }.filter { it.isNotEmpty() }
                                if (rawList.isEmpty()) {
                                    // Clear lastCode only after barcode has been out of frame for 2.5s
                                    if (lastCode.isNotEmpty()) {
                                        if (lastCodeGoneAt == 0L) lastCodeGoneAt = now
                                        else if (now - lastCodeGoneAt > 2500) {
                                            lastCode = ""
                                            lastCodeGoneAt = 0L
                                        }
                                    }
                                    return@addOnSuccessListener
                                }

                                // Barcode is visible in frame right now
                                val matchedRaw = rawList.firstOrNull { findProductByBarcode(it) != null }
                                if (matchedRaw != null) {
                                    if (matchedRaw == lastCode || (matchedRaw == lastMatchedCode && now - lastScanTime < 2800)) {
                                        // Same barcode held in front of camera or briefly re-focused — ignore duplicate!
                                        lastCodeGoneAt = 0L
                                        return@addOnSuccessListener
                                    }
                                    lastCode = matchedRaw
                                    lastMatchedCode = matchedRaw
                                    lastCodeGoneAt = 0L
                                    lastScanTime = now
                                    pendingCode = ""
                                    pendingCodeHits = 0
                                    runOnUiThread { onBarcodeScanned(matchedRaw) }
                                    return@addOnSuccessListener
                                }

                                // For unknown barcodes, require 3 identical reads & don't repeat while held
                                val raw = rawList.first()
                                if (raw.length < 8) return@addOnSuccessListener
                                if (raw == lastCode) {
                                    lastCodeGoneAt = 0L
                                    return@addOnSuccessListener
                                }
                                if (raw == pendingCode) {
                                    pendingCodeHits++
                                } else {
                                    pendingCode = raw
                                    pendingCodeHits = 1
                                }
                                if (pendingCodeHits >= 3) {
                                    lastCode = raw
                                    lastCodeGoneAt = 0L
                                    lastScanTime = now
                                    pendingCodeHits = 0
                                    runOnUiThread { onBarcodeScanned(raw) }
                                }
                            }
                            .addOnCompleteListener { proxy.close() }
                    } else {
                        proxy.close()
                    }
                }

                cameraProvider?.unbindAll()
                val camera = cameraProvider?.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                // Continuous center focus + tap-to-focus for sharp barcode bars
                b.previewView.post {
                    val factory = b.previewView.meteringPointFactory
                    val centerPoint = factory.createPoint(b.previewView.width / 2f, b.previewView.height / 2f)
                    val action = FocusMeteringAction.Builder(centerPoint).build()
                    camera?.cameraControl?.startFocusAndMetering(action)
                }
                b.previewView.setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_UP) {
                        val point = b.previewView.meteringPointFactory.createPoint(event.x, event.y)
                        camera?.cameraControl?.startFocusAndMetering(
                            FocusMeteringAction.Builder(point).build()
                        )
                    }
                    true
                }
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

    private fun pushCloud() {
        AuthManager(this).currentUid()?.let { uid ->
            CloudSync.push(uid, storage)
        }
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
