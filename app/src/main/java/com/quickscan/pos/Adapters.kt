package com.quickscan.pos

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.quickscan.pos.databinding.ItemBillBinding
import com.quickscan.pos.databinding.ItemCartBinding
import com.quickscan.pos.databinding.ItemProductBinding
import com.quickscan.pos.databinding.ItemQuickProductBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun money(v: Double): String = String.format(Locale.US, "₹%.2f", v)

class QuickProductAdapter(
    private var items: List<Product>,
    private val onClick: (Product) -> Unit
) : RecyclerView.Adapter<QuickProductAdapter.VH>() {

    inner class VH(val b: ItemQuickProductBinding) : RecyclerView.ViewHolder(b.root)

    fun update(newItems: List<Product>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemQuickProductBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val p = items[position]
        holder.b.tvQuickName.text = p.name
        holder.b.tvQuickPrice.text = money(p.price)
        holder.b.root.setOnClickListener { onClick(p) }
    }

    override fun getItemCount(): Int = items.size
}

class CartAdapter(
    private var items: List<CartItem>,
    private val onInc: (CartItem) -> Unit,
    private val onDec: (CartItem) -> Unit,
    private val onDel: (CartItem) -> Unit
) : RecyclerView.Adapter<CartAdapter.VH>() {

    inner class VH(val b: ItemCartBinding) : RecyclerView.ViewHolder(b.root)

    fun update(newItems: List<CartItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemCartBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.b.tvName.text = item.name
        holder.b.tvMeta.text = "${money(item.price)}  •  GST ${item.gst}%"
        holder.b.tvQty.text = item.qty.toString()
        holder.b.tvTotal.text = money(item.price * item.qty)
        holder.b.btnInc.setOnClickListener { onInc(item) }
        holder.b.btnDec.setOnClickListener { onDec(item) }
        holder.b.btnDelete.setOnClickListener { onDel(item) }
    }

    override fun getItemCount(): Int = items.size
}

class ProductAdapter(
    private var items: List<Product>,
    private val onEdit: (Product) -> Unit,
    private val onDelete: (Product) -> Unit
) : RecyclerView.Adapter<ProductAdapter.VH>() {

    inner class VH(val b: ItemProductBinding) : RecyclerView.ViewHolder(b.root)

    fun update(newItems: List<Product>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemProductBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val p = items[position]
        holder.b.tvProdName.text = p.name
        val stockText = when {
            p.stock <= 0 -> "OUT OF STOCK"
            p.stock <= 5 -> "LOW: ${p.stock}"
            else -> "Stock: ${p.stock}"
        }
        holder.b.tvProdMeta.text = "${p.barcode}  •  GST ${p.gst}%  •  $stockText"
        holder.b.tvProdMeta.setTextColor(
            when {
                p.stock <= 0 -> android.graphics.Color.parseColor("#B91C1C")
                p.stock <= 5 -> android.graphics.Color.parseColor("#B45309")
                else -> android.graphics.Color.parseColor("#235347")
            }
        )
        holder.b.tvProdPrice.text = money(p.price)
        holder.b.btnEdit.setOnClickListener { onEdit(p) }
        holder.b.btnDelete.setOnClickListener { onDelete(p) }
    }

    override fun getItemCount(): Int = items.size
}

class BillAdapter(
    private var items: List<Bill>,
    private val onClick: (Bill) -> Unit
) : RecyclerView.Adapter<BillAdapter.VH>() {

    private val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

    inner class VH(val b: ItemBillBinding) : RecyclerView.ViewHolder(b.root)

    fun update(newItems: List<Bill>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemBillBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val bill = items[position]
        val qtyCount = bill.items.sumOf { it.qty }
        val isPaid = bill.paymentStatus.equals("PAID", ignoreCase = true)
        holder.b.tvBillTitle.text = "Bill #${bill.billNo}  •  ${bill.paymentMode}"
        holder.b.tvBillDate.text = "${sdf.format(Date(bill.timestamp))}  •  $qtyCount items"
        holder.b.tvBillAmount.text = money(bill.grandTotal)
        holder.b.tvBillStatus.text = if (isPaid) "PAID" else "PENDING"
        holder.b.tvBillStatus.setBackgroundColor(
            if (isPaid) android.graphics.Color.parseColor("#DAF1DE")
            else android.graphics.Color.parseColor("#FEF3C7")
        )
        holder.b.tvBillStatus.setTextColor(
            if (isPaid) android.graphics.Color.parseColor("#051F20")
            else android.graphics.Color.parseColor("#92400E")
        )
        holder.b.root.setOnClickListener { onClick(bill) }
    }

    override fun getItemCount(): Int = items.size
}
