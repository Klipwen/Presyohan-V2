package com.presyohan.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.dhatim.fastexcel.Workbook
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates POS Sales Reports in Excel (.xlsx via FastExcel) and PDF (.pdf via Android PdfDocument).
 */
object PosExportHelper {

    suspend fun exportTransactionsToExcel(
        context: Context,
        storeName: String,
        branchName: String?,
        orders: List<PosOrderRecord>
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val safeStore = storeName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(28).ifBlank { "Store" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val filename = "Presyohan_POS_${safeStore}_$stamp.xlsx"
            val mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

            val outputStream: OutputStream
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Could not create file in Downloads")
                outputStream = context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Could not open output stream")
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val file = File(dir, filename)
                outputStream = FileOutputStream(file)
            }

            outputStream.use { out ->
                val wb = Workbook(out, "Presyohan", "1.0")

                val completed = orders.filter { it.status == "completed" }
                val voided = orders.filter { it.status == "cancelled" }
                val cashTotal = completed.filter { it.paymentMethod.equals("cash", true) }.sumOf { it.totalAmount }
                val gcashTotal = completed.filter { it.paymentMethod.equals("gcash", true) }.sumOf { it.totalAmount }
                val utangTotal = completed.filter { it.paymentMethod.equals("utang", true) }.sumOf { it.totalAmount }
                val grandTotal = completed.sumOf { it.totalAmount }

                // Sheet 1: Summary
                val summarySheet = wb.newWorksheet("Summary")
                val branchLabel = branchName?.takeIf { it.isNotBlank() } ?: "Main Branch"
                summarySheet.value(0, 0, "Presyohan POS Sales Report")
                summarySheet.value(1, 0, "Store")
                summarySheet.value(1, 1, "$storeName ($branchLabel)")
                summarySheet.value(2, 0, "Generated")
                summarySheet.value(2, 1, SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(Date()))
                summarySheet.value(4, 0, "Completed Orders")
                summarySheet.value(4, 1, completed.size.toDouble())
                summarySheet.value(5, 0, "Voided Orders")
                summarySheet.value(5, 1, voided.size.toDouble())
                summarySheet.value(6, 0, "Cash Sales (PHP)")
                summarySheet.value(6, 1, cashTotal)
                summarySheet.value(7, 0, "GCash Sales (PHP)")
                summarySheet.value(7, 1, gcashTotal)
                summarySheet.value(8, 0, "Utang Credited (PHP)")
                summarySheet.value(8, 1, utangTotal)
                summarySheet.value(9, 0, "Total Gross Sales (PHP)")
                summarySheet.value(9, 1, grandTotal)

                // Sheet 2: Transactions
                val txSheet = wb.newWorksheet("Transactions")
                val headers = listOf(
                    "Order Number",
                    "Date / Time",
                    "Status",
                    "Payment Method",
                    "Reference / Customer",
                    "Cashier",
                    "Items",
                    "Total (PHP)"
                )
                headers.forEachIndexed { col, title -> txSheet.value(0, col, title) }

                orders.forEachIndexed { idx, order ->
                    val row = idx + 1
                    val refOrCust = listOfNotNull(
                        order.customerName?.takeIf { it.isNotBlank() },
                        order.paymentReference?.takeIf { it.isNotBlank() }?.let { "Ref: $it" }
                    ).joinToString(" | ")

                    val itemsText = order.items.joinToString("; ") { "${it.productName} x${it.quantity}" }
                    val statusLabel = when {
                        order.isPendingSync -> "Pending Sync"
                        order.status == "cancelled" -> "Voided"
                        else -> "Completed"
                    }

                    txSheet.value(row, 0, order.orderNumber)
                    txSheet.value(row, 1, PosRepository.formatTimestampShort(order.completedAt ?: order.createdAt))
                    txSheet.value(row, 2, statusLabel)
                    txSheet.value(row, 3, PosRepository.formatPaymentMethodLabel(order.paymentMethod))
                    txSheet.value(row, 4, refOrCust)
                    txSheet.value(row, 5, order.cashierName)
                    txSheet.value(row, 6, itemsText)
                    txSheet.value(row, 7, order.totalAmount)
                }

                wb.finish()
            }

            Result.success(filename)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportTransactionsToPdf(
        context: Context,
        storeName: String,
        branchName: String?,
        orders: List<PosOrderRecord>
    ): Result<Pair<String, Uri>> = withContext(Dispatchers.IO) {
        try {
            val safeStore = storeName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(28).ifBlank { "Store" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val filename = "Presyohan_POS_${safeStore}_$stamp.pdf"
            val branchLabel = branchName?.takeIf { it.isNotBlank() } ?: "Main Branch"

            val pageWidth = 595
            val pageHeight = 842
            val margin = 36f

            val doc = PdfDocument()
            var pageNumber = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas

            val titlePaint = Paint().apply {
                color = Color.parseColor("#023047")
                textSize = 18f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                isAntiAlias = true
            }
            val subPaint = Paint().apply {
                color = Color.parseColor("#64748B")
                textSize = 10f
                isAntiAlias = true
            }
            val accentPaint = Paint().apply {
                color = Color.parseColor("#FB8500")
                textSize = 13f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                isAntiAlias = true
            }
            val headerPaint = Paint().apply {
                color = Color.parseColor("#023047")
                textSize = 9.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                isAntiAlias = true
            }
            val rowPaint = Paint().apply {
                color = Color.parseColor("#334155")
                textSize = 9f
                isAntiAlias = true
            }
            val linePaint = Paint().apply {
                color = Color.parseColor("#E2E8F0")
                strokeWidth = 1f
            }

            var y = 46f
            canvas.drawText("$storeName | $branchLabel", margin, y, titlePaint)
            y += 16f
            val generatedAt = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.US).format(Date())
            canvas.drawText("POS Transactions Report - Generated $generatedAt", margin, y, subPaint)
            y += 20f

            val completed = orders.filter { it.status == "completed" }
            val cashTotal = completed.filter { it.paymentMethod.equals("cash", true) }.sumOf { it.totalAmount }
            val gcashTotal = completed.filter { it.paymentMethod.equals("gcash", true) }.sumOf { it.totalAmount }
            val utangTotal = completed.filter { it.paymentMethod.equals("utang", true) }.sumOf { it.totalAmount }
            val grandTotal = completed.sumOf { it.totalAmount }

            canvas.drawText(
                "Gross Sales: ${PosRepository.formatPeso(grandTotal)} (${completed.size} completed orders)",
                margin,
                y,
                accentPaint
            )
            y += 15f
            canvas.drawText(
                "Cash: ${PosRepository.formatPeso(cashTotal)}   |   GCash: ${PosRepository.formatPeso(gcashTotal)}   |   Utang: ${PosRepository.formatPeso(utangTotal)}",
                margin,
                y,
                subPaint
            )
            y += 14f
            canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
            y += 16f

            fun drawTableHeader() {
                canvas.drawText("Order #", margin, y, headerPaint)
                canvas.drawText("Date", margin + 95f, y, headerPaint)
                canvas.drawText("Payment", margin + 195f, y, headerPaint)
                canvas.drawText("Items", margin + 265f, y, headerPaint)
                canvas.drawText("Total", pageWidth - margin - 65f, y, headerPaint)
                y += 6f
                canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                y += 14f
            }

            drawTableHeader()

            orders.forEach { order ->
                if (y > pageHeight - 48f) {
                    doc.finishPage(page)
                    pageNumber++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    canvas = page.canvas
                    y = 44f
                    drawTableHeader()
                }

                val statusSuffix = if (order.status == "cancelled") " (Void)" else ""
                val dateText = PosRepository.formatTimestampShort(order.completedAt ?: order.createdAt).take(18)
                val payText = PosRepository.formatPaymentMethodLabel(order.paymentMethod) + statusSuffix
                val itemsText = order.items.joinToString(", ") { "${it.productName} x${it.quantity}" }.take(34)

                canvas.drawText(order.orderNumber.take(15), margin, y, rowPaint)
                canvas.drawText(dateText, margin + 95f, y, rowPaint)
                canvas.drawText(payText.take(13), margin + 195f, y, rowPaint)
                canvas.drawText(itemsText, margin + 265f, y, rowPaint)
                canvas.drawText(PosRepository.formatPeso(order.totalAmount), pageWidth - margin - 65f, y, rowPaint)
                y += 16f
            }

            doc.finishPage(page)

            // Save to cache for FileProvider sharing AND copy to Downloads
            val cacheFile = File(context.cacheDir, filename)
            FileOutputStream(cacheFile).use { doc.writeTo(it) }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { dlUri ->
                    context.contentResolver.openOutputStream(dlUri)?.use { out ->
                        cacheFile.inputStream().use { it.copyTo(out) }
                    }
                }
            }
            doc.close()

            val shareUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                cacheFile
            )
            Result.success(filename to shareUri)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
