package com.presyohan.app

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton

/**
 * Shared bulk quantity input dialog for POS Item Cards and Counter Checkout line items.
 * Lets cashiers type large quantities (e.g. 100 pcs) in one step or tap quick-add chips.
 */
object PosQuantityDialogHelper {

    fun show(
        context: Context,
        itemName: String,
        currentQty: Int,
        availableStock: Int? = null,
        onConfirm: (newQty: Int) -> Unit
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_pos_quantity, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.90).toInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)

        val tvName = view.findViewById<TextView>(R.id.tvPosQtyItemName)
        val tvStock = view.findViewById<TextView>(R.id.tvPosQtyStockHint)
        val btnClose = view.findViewById<ImageView>(R.id.btnClosePosQty)
        val etQty = view.findViewById<EditText>(R.id.etPosQtyInput)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelPosQty)
        val btnConfirm = view.findViewById<AppCompatButton>(R.id.btnConfirmPosQty)

        tvName.text = itemName
        if (availableStock != null) {
            tvStock.visibility = View.VISIBLE
            tvStock.text = if (availableStock <= 0) {
                "Out of stock (0 available)"
            } else {
                "$availableStock ${if (availableStock == 1) "stock" else "stocks"} available"
            }
        } else {
            tvStock.visibility = View.GONE
        }

        val initial = currentQty.coerceAtLeast(1)
        etQty.setText(initial.toString())
        etQty.requestFocus()
        etQty.selectAll()

        fun addDelta(delta: Int) {
            val base = etQty.text.toString().trim().toIntOrNull() ?: 0
            val next = (base + delta).coerceAtMost(99999)
            etQty.setText(next.toString())
            etQty.setSelection(etQty.text.length)
        }

        view.findViewById<TextView>(R.id.chipQtyAdd10).setOnClickListener { addDelta(10) }
        view.findViewById<TextView>(R.id.chipQtyAdd25).setOnClickListener { addDelta(25) }
        view.findViewById<TextView>(R.id.chipQtyAdd50).setOnClickListener { addDelta(50) }
        view.findViewById<TextView>(R.id.chipQtyAdd100).setOnClickListener { addDelta(100) }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnConfirm.setOnClickListener {
            val parsed = (etQty.text.toString().trim().toIntOrNull() ?: 0).coerceIn(0, 99999)
            dialog.dismiss()
            onConfirm(parsed)
        }

        dialog.show()
    }
}

