package com.presyohan.app

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

object PosCheckoutDialogHelper {

    fun showCheckoutDialog(
        context: Context,
        scope: CoroutineScope,
        storeId: String,
        storeName: String,
        branchName: String?,
        initialItems: List<PosCartLine>,
        pendingOrderId: String? = null,
        pendingOrderNumber: String? = null,
        prefillCustomerName: String? = null,
        clearCartOnComplete: Boolean = false,
        inventoryEnabled: Boolean = false,
        onOrderCompleted: (PosCompletedReceipt) -> Unit
    ) {
        if (initialItems.isEmpty()) {
            Toast.makeText(context, "Add an item first.", Toast.LENGTH_SHORT).show()
            return
        }

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_pos_checkout, null)
        dialog.setContentView(view)

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val workingLines = initialItems.toMutableList()
        var selectedPaymentMethod = "cash"
        var selectedSukiUserId: String? = null
        var selectedSukiFlag = false
        var isSubmitting = false

        val tvOrderTitle = view.findViewById<TextView>(R.id.tvCheckoutOrderTitle)
        val tvItemSummaryLabel = view.findViewById<TextView>(R.id.tvCheckoutItemSummaryLabel)
        val tvTotalDue = view.findViewById<TextView>(R.id.tvCheckoutTotalDue)
        val llItemsContainer = view.findViewById<LinearLayout>(R.id.llCheckoutItemsContainer)
        val btnClose = view.findViewById<ImageView>(R.id.btnCloseCheckout)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelCheckout)
        val btnComplete = view.findViewById<AppCompatButton>(R.id.btnCompleteOrder)

        val btnPayCash = view.findViewById<AppCompatButton>(R.id.btnPayCash)
        val btnPayUtang = view.findViewById<AppCompatButton>(R.id.btnPayUtang)
        val btnPayGCash = view.findViewById<AppCompatButton>(R.id.btnPayGCash)

        val sectionCash = view.findViewById<LinearLayout>(R.id.sectionCashTender)
        val sectionUtang = view.findViewById<LinearLayout>(R.id.sectionUtangPicker)
        val sectionGCash = view.findViewById<LinearLayout>(R.id.sectionGCashRef)

        val chipExactAmount = view.findViewById<TextView>(R.id.chipExactAmount)
        val etAmountTendered = view.findViewById<EditText>(R.id.etAmountTendered)
        val tvCalculatedChange = view.findViewById<TextView>(R.id.tvCalculatedChange)

        val tvSukiQuickPickLabel = view.findViewById<TextView>(R.id.tvSukiQuickPickLabel)
        val hsvCheckoutSukis = view.findViewById<HorizontalScrollView>(R.id.hsvCheckoutSukis)
        val llCheckoutSukiChips = view.findViewById<LinearLayout>(R.id.llCheckoutSukiChips)
        val etUtangName = view.findViewById<EditText>(R.id.etUtangCustomerName)
        val etUtangPhone = view.findViewById<EditText>(R.id.etUtangCustomerPhone)
        val etGCashRef = view.findViewById<EditText>(R.id.etGCashReference)

        if (!prefillCustomerName.isNullOrBlank()) {
            etUtangName.setText(prefillCustomerName)
        }

        tvOrderTitle.text = if (!pendingOrderNumber.isNullOrBlank()) {
            "Checkout: $pendingOrderNumber"
        } else {
            "Counter Checkout"
        }

        fun currentTotal(): Double = workingLines.sumOf { it.subtotal }

        fun calculateChange() {
            val total = currentTotal()
            val tendered = etAmountTendered.text.toString().toDoubleOrNull() ?: 0.0
            val change = (tendered - total).coerceAtLeast(0.0)
            tvCalculatedChange.text = PosRepository.formatPeso(change)
        }

        fun suggestedCashDefault(total: Double): Double {
            return when {
                total <= 0.0 -> 0.0
                total <= 50.0 -> 50.0
                total <= 100.0 -> 100.0
                total <= 200.0 -> 200.0
                total <= 500.0 -> 500.0
                total <= 1000.0 -> 1000.0
                else -> total
            }
        }

        fun renderOrderLines(updateDefaultTender: Boolean = false) {
            llItemsContainer.removeAllViews()
            val dp = context.resources.displayMetrics.density

            workingLines.forEachIndexed { idx, line ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (4 * dp).toInt(), 0, (4 * dp).toInt())
                }

                val nameCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val tvName = TextView(context).apply {
                    text = line.productName
                    setTextColor(Color.parseColor("#023047"))
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                }
                val tvPrice = TextView(context).apply {
                    val unitPart = if (line.unit.isNotBlank()) " / ${line.unit}" else ""
                    text = String.format(Locale.US, "₱%,.2f%s  =  ₱%,.2f", line.unitPrice, unitPart, line.subtotal)
                    setTextColor(Color.parseColor("#64748B"))
                    textSize = 11f
                }
                nameCol.addView(tvName)
                nameCol.addView(tvPrice)

                val btnMinus = TextView(context).apply {
                    text = "-"
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#023047"))
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                    layoutParams = LinearLayout.LayoutParams((28 * dp).toInt(), (28 * dp).toInt())
                    setOnClickListener {
                        if (isSubmitting) return@setOnClickListener
                        if (line.quantity <= 1) {
                            workingLines.removeAt(idx)
                            if (clearCartOnComplete) {
                                PosCartManager.removeLine(context, storeId, line.productId, line.productName)
                            }
                            if (workingLines.isEmpty()) {
                                dialog.dismiss()
                                return@setOnClickListener
                            }
                        } else {
                            val newQty = line.quantity - 1
                            workingLines[idx] = line.copy(quantity = newQty)
                            if (clearCartOnComplete) {
                                PosCartManager.setQuantity(context, storeId, line.productId, line.productName, newQty)
                            }
                        }
                        renderOrderLines(updateDefaultTender = false)
                    }
                }

                val tvQty = TextView(context).apply {
                    text = line.quantity.toString()
                    gravity = Gravity.CENTER
                    setTextColor(Color.parseColor("#023047"))
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setBackgroundResource(R.drawable.bg_pos_product_card)
                    setPadding((6 * dp).toInt(), (4 * dp).toInt(), (6 * dp).toInt(), (4 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        (28 * dp).toInt()
                    ).apply {
                        minWidth = (36 * dp).toInt()
                        marginStart = (4 * dp).toInt()
                        marginEnd = (4 * dp).toInt()
                    }
                    setOnClickListener {
                        if (isSubmitting) return@setOnClickListener
                        PosQuantityDialogHelper.show(
                            context = context,
                            itemName = line.productName,
                            currentQty = line.quantity,
                            availableStock = if (inventoryEnabled && line.availableStock > 0) line.availableStock else null
                        ) { typedQty ->
                            if (typedQty <= 0) {
                                workingLines.removeAt(idx)
                                if (clearCartOnComplete) {
                                    PosCartManager.removeLine(context, storeId, line.productId, line.productName)
                                }
                                if (workingLines.isEmpty()) {
                                    dialog.dismiss()
                                    return@show
                                }
                            } else {
                                workingLines[idx] = line.copy(quantity = typedQty)
                                if (clearCartOnComplete) {
                                    PosCartManager.setQuantity(context, storeId, line.productId, line.productName, typedQty)
                                }
                            }
                            renderOrderLines(updateDefaultTender = false)
                        }
                    }
                }

                val btnPlus = TextView(context).apply {
                    text = "+"
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(context, R.color.presyo_orange))
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                    layoutParams = LinearLayout.LayoutParams((28 * dp).toInt(), (28 * dp).toInt())
                    setOnClickListener {
                        if (isSubmitting) return@setOnClickListener
                        val newQty = line.quantity + 1
                        workingLines[idx] = line.copy(quantity = newQty)
                        if (clearCartOnComplete) {
                            PosCartManager.setQuantity(context, storeId, line.productId, line.productName, newQty)
                        }
                        renderOrderLines(updateDefaultTender = false)
                    }
                }

                row.addView(nameCol)
                row.addView(btnMinus)
                row.addView(tvQty)
                row.addView(btnPlus)
                llItemsContainer.addView(row)
            }

            val total = currentTotal()
            val itemCount = workingLines.sumOf { it.quantity }
            tvItemSummaryLabel.text = "Total Amount Due ($itemCount ${if (itemCount == 1) "item" else "items"})"
            tvTotalDue.text = PosRepository.formatPeso(total)
            chipExactAmount.text = String.format(Locale.US, "Exact (₱%,.0f)", total)

            if (updateDefaultTender) {
                etAmountTendered.setText(String.format(Locale.US, "%.2f", suggestedCashDefault(total)))
            }
            calculateChange()
        }

        renderOrderLines(updateDefaultTender = true)

        // Load connected Sukis asynchronously for quick Utang selection
        scope.launch {
            val sukis = PosRepository.fetchStoreSukis(storeId).getOrNull().orEmpty()
            if (sukis.isNotEmpty() && dialog.isShowing) {
                tvSukiQuickPickLabel.visibility = View.VISIBLE
                hsvCheckoutSukis.visibility = View.VISIBLE
                llCheckoutSukiChips.removeAllViews()
                val dp = context.resources.displayMetrics.density
                sukis.forEach { suki ->
                    val chip = TextView(context).apply {
                        text = suki.name
                        textSize = 12f
                        setTextColor(ContextCompat.getColor(context, R.color.presyo_teal))
                        setTypeface(null, Typeface.BOLD)
                        setBackgroundResource(R.drawable.bg_pos_badge_suki)
                        setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply {
                            marginEnd = (6 * dp).toInt()
                        }
                        setOnClickListener {
                            selectedSukiUserId = suki.userId
                            selectedSukiFlag = true
                            etUtangName.setText(suki.name)
                            Toast.makeText(context, "Selected Suki: ${suki.name}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    llCheckoutSukiChips.addView(chip)
                }
            }
        }

        etUtangName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (selectedSukiUserId != null && etUtangName.hasFocus()) {
                    selectedSukiUserId = null
                    selectedSukiFlag = false
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        chipExactAmount.setOnClickListener {
            etAmountTendered.setText(String.format(Locale.US, "%.2f", currentTotal()))
            calculateChange()
        }
        view.findViewById<TextView>(R.id.chipBill50).setOnClickListener {
            etAmountTendered.setText("50.00")
            calculateChange()
        }
        view.findViewById<TextView>(R.id.chipBill100).setOnClickListener {
            etAmountTendered.setText("100.00")
            calculateChange()
        }
        view.findViewById<TextView>(R.id.chipBill500).setOnClickListener {
            etAmountTendered.setText("500.00")
            calculateChange()
        }
        view.findViewById<TextView>(R.id.chipBill1000).setOnClickListener {
            etAmountTendered.setText("1000.00")
            calculateChange()
        }

        etAmountTendered.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                calculateChange()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        fun updateTabs(activeBtn: AppCompatButton) {
            val buttons = listOf(btnPayCash, btnPayUtang, btnPayGCash)
            for (btn in buttons) {
                if (btn == activeBtn) {
                    btn.setBackgroundResource(R.drawable.bg_pos_pill_active)
                    btn.setTextColor(ContextCompat.getColor(context, android.R.color.white))
                } else {
                    btn.setBackgroundResource(R.drawable.bg_pos_pill_inactive)
                    btn.setTextColor(Color.parseColor("#64748B"))
                }
            }
        }

        btnPayCash.setOnClickListener {
            selectedPaymentMethod = "cash"
            updateTabs(btnPayCash)
            sectionCash.visibility = View.VISIBLE
            sectionUtang.visibility = View.GONE
            sectionGCash.visibility = View.GONE
        }

        btnPayUtang.setOnClickListener {
            selectedPaymentMethod = "utang"
            updateTabs(btnPayUtang)
            sectionCash.visibility = View.GONE
            sectionUtang.visibility = View.VISIBLE
            sectionGCash.visibility = View.GONE
        }

        btnPayGCash.setOnClickListener {
            selectedPaymentMethod = "gcash"
            updateTabs(btnPayGCash)
            sectionCash.visibility = View.GONE
            sectionUtang.visibility = View.GONE
            sectionGCash.visibility = View.VISIBLE
        }

        btnClose.setOnClickListener { if (!isSubmitting) dialog.dismiss() }
        btnCancel.setOnClickListener { if (!isSubmitting) dialog.dismiss() }

        btnComplete.setOnClickListener {
            if (isSubmitting) return@setOnClickListener
            val total = currentTotal()
            if (workingLines.isEmpty() || total <= 0.0) {
                Toast.makeText(context, "Add an item first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val tendered = etAmountTendered.text.toString().toDoubleOrNull() ?: 0.0
            if (selectedPaymentMethod == "cash" && tendered < total) {
                Toast.makeText(
                    context,
                    "Cash is short (${PosRepository.formatPeso(total)}).",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            val utangName = etUtangName.text.toString().trim()
            val utangPhone = etUtangPhone.text.toString().trim()
            if (selectedPaymentMethod == "utang" && utangName.isBlank()) {
                etUtangName.error = "Customer name is required"
                etUtangName.requestFocus()
                return@setOnClickListener
            }

            val gcashRef = etGCashRef.text.toString().trim().takeIf { it.isNotBlank() }

            isSubmitting = true
            btnComplete.isEnabled = false
            btnCancel.isEnabled = false
            btnComplete.text = "Completing..."

            scope.launch {
                val result = PosRepository.completeOrder(
                    context = context,
                    storeId = storeId,
                    pendingOrderId = pendingOrderId,
                    paymentMethod = selectedPaymentMethod,
                    amountTendered = if (selectedPaymentMethod == "cash") tendered else total,
                    paymentReference = if (selectedPaymentMethod == "gcash") gcashRef else null,
                    customerName = if (selectedPaymentMethod == "utang") utangName else null,
                    customerPhone = if (selectedPaymentMethod == "utang" && utangPhone.isNotBlank()) utangPhone else null,
                    customerUserId = if (selectedPaymentMethod == "utang") selectedSukiUserId else null,
                    isSuki = if (selectedPaymentMethod == "utang") selectedSukiFlag else false,
                    items = workingLines.toList()
                )

                if (result.isSuccess) {
                    val receipt = result.getOrThrow()
                    if (clearCartOnComplete) {
                        PosCartManager.clear(context, storeId)
                    }
                    dialog.dismiss()
                    showDigitalReceiptDialog(
                        context = context,
                        receipt = receipt,
                        storeName = storeName,
                        branchName = branchName
                    )
                    onOrderCompleted(receipt)
                } else {
                    isSubmitting = false
                    btnComplete.isEnabled = true
                    btnCancel.isEnabled = true
                    btnComplete.text = "Complete Order"
                    val msg = UiErrorFormatter.toUserMessage(result.exceptionOrNull(), "Could not complete order.")
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.show()
    }

    fun showDigitalReceiptDialog(
        context: Context,
        receipt: PosCompletedReceipt,
        storeName: String,
        branchName: String?,
        canVoid: Boolean = false,
        onVoidClick: (() -> Unit)? = null
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_digital_receipt, null)
        dialog.setContentView(view)

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.92).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        val branchLabel = if (!branchName.isNullOrBlank()) branchName else "Main Branch"
        val methodLabel = PosRepository.formatPaymentMethodLabel(receipt.paymentMethod)

        view.findViewById<TextView>(R.id.tvReceiptStoreName).text = "$storeName | $branchLabel"
        view.findViewById<TextView>(R.id.tvReceiptOrderId).text = "Order #${receipt.orderNumber}"
        view.findViewById<TextView>(R.id.tvReceiptDate).text =
            PosRepository.formatTimestampShort(receipt.completedAtIso)

        val metaParts = mutableListOf<String>()
        if (receipt.cashierName.isNotBlank()) metaParts.add("Cashier: ${receipt.cashierName}")
        if (!receipt.customerName.isNullOrBlank()) metaParts.add("Customer: ${receipt.customerName}")
        if (!receipt.paymentReference.isNullOrBlank()) metaParts.add("Ref: ${receipt.paymentReference}")

        val tvMeta = view.findViewById<TextView>(R.id.tvReceiptMeta)
        if (metaParts.isNotEmpty()) {
            tvMeta.visibility = View.VISIBLE
            tvMeta.text = metaParts.joinToString("  |  ")
        } else {
            tvMeta.visibility = View.GONE
        }

        view.findViewById<TextView>(R.id.tvReceiptSyncBanner).visibility =
            if (receipt.isPendingSync) View.VISIBLE else View.GONE

        // Populate dynamic itemized lines
        val itemsContainer = view.findViewById<LinearLayout>(R.id.llReceiptItemsContainer)
        itemsContainer.removeAllViews()
        val dp = context.resources.displayMetrics.density

        if (receipt.items.isEmpty()) {
            val emptyRow = TextView(context).apply {
                text = "No line items recorded"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
            }
            itemsContainer.addView(emptyRow)
        } else {
            receipt.items.forEach { item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, (3 * dp).toInt(), 0, (3 * dp).toInt())
                }
                val unitPart = if (item.unit.isNotBlank()) " (${item.unit})" else ""
                val tvLeft = TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    text = "${item.productName}$unitPart x${item.quantity}"
                    setTextColor(Color.parseColor("#334155"))
                    textSize = 13f
                }
                val tvRight = TextView(context).apply {
                    text = PosRepository.formatPeso(item.subtotal)
                    setTextColor(Color.parseColor("#334155"))
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                }
                row.addView(tvLeft)
                row.addView(tvRight)
                itemsContainer.addView(row)
            }
        }

        view.findViewById<TextView>(R.id.tvReceiptTotal).text = PosRepository.formatPeso(receipt.totalAmount)
        val tvPaymentLabel = view.findViewById<TextView>(R.id.tvReceiptPaymentLabel)
        val tvTendered = view.findViewById<TextView>(R.id.tvReceiptTendered)
        val layoutChange = view.findViewById<View>(R.id.layoutReceiptChangeRow)
        val tvChange = view.findViewById<TextView>(R.id.tvReceiptChange)

        when (receipt.paymentMethod.lowercase(Locale.US)) {
            "utang" -> {
                tvPaymentLabel.text = "Credited to Utang:"
                tvTendered.text = PosRepository.formatPeso(receipt.totalAmount)
                layoutChange.visibility = View.GONE
            }
            "gcash" -> {
                tvPaymentLabel.text = "Paid via GCash:"
                tvTendered.text = PosRepository.formatPeso(receipt.totalAmount)
                layoutChange.visibility = View.GONE
            }
            else -> {
                tvPaymentLabel.text = "Paid via Cash:"
                tvTendered.text = PosRepository.formatPeso(receipt.amountTendered)
                layoutChange.visibility = View.VISIBLE
                tvChange.text = PosRepository.formatPeso(receipt.changeAmount)
            }
        }

        view.findViewById<AppCompatButton>(R.id.btnShareReceipt).setOnClickListener {
            val sb = StringBuilder()
            sb.appendLine("$storeName ($branchLabel)")
            sb.appendLine("Receipt #${receipt.orderNumber}")
            sb.appendLine("Date: ${PosRepository.formatTimestampShort(receipt.completedAtIso)}")
            if (!receipt.customerName.isNullOrBlank()) sb.appendLine("Customer: ${receipt.customerName}")
            if (!receipt.paymentReference.isNullOrBlank()) sb.appendLine("GCash Ref: ${receipt.paymentReference}")
            sb.appendLine("--------------------------------")
            receipt.items.forEach { item ->
                sb.appendLine("${item.productName} x${item.quantity} - ${PosRepository.formatPeso(item.subtotal)}")
            }
            sb.appendLine("--------------------------------")
            sb.appendLine("TOTAL: ${PosRepository.formatPeso(receipt.totalAmount)}")
            sb.appendLine("Payment: $methodLabel")
            if (receipt.paymentMethod.equals("cash", ignoreCase = true)) {
                sb.appendLine("Received: ${PosRepository.formatPeso(receipt.amountTendered)}")
                sb.appendLine("Change: ${PosRepository.formatPeso(receipt.changeAmount)}")
            }
            sb.append("Thank you for shopping at $storeName.")

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, sb.toString())
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Receipt via"))
        }

        view.findViewById<AppCompatButton>(R.id.btnDoneReceipt).setOnClickListener {
            dialog.dismiss()
        }

        val btnVoid = view.findViewById<AppCompatButton>(R.id.btnVoidReceiptOrder)
        if (canVoid && !receipt.isPendingSync && onVoidClick != null) {
            btnVoid.visibility = View.VISIBLE
            btnVoid.setOnClickListener {
                dialog.dismiss()
                onVoidClick()
            }
        } else {
            btnVoid.visibility = View.GONE
        }

        dialog.show()
    }
}
