package com.presyohan.app

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.TextInputEditText
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

object AddEditItemDialogHelper {

    @Serializable
    data class UserCategoryRow(val category_id: String, val store_id: String, val name: String)

    @Serializable
    data class NewCategoryRow(val category_id: String, val store_id: String, val name: String)

    @Serializable
    data class MinimalProductReturn(val product_id: String)

    @Serializable
    data class StoreBranchRow(val branch: String?)

    /**
     * Standard Store Add/Edit Item dialog (used by HomeActivity & ManageItemsActivity).
     */
    fun showAddOrEditItemDialog(
        activity: AppCompatActivity,
        storeId: String,
        storeName: String,
        productData: EditProductData? = null,
        onComplete: (() -> Unit)? = null
    ) {
        val dialog = Dialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_add_edit_item, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val btnBack = view.findViewById<ImageView>(R.id.btnBack)
        val dialogTitle = view.findViewById<TextView>(R.id.dialogTitle)
        val dialogStoreText = view.findViewById<TextView>(R.id.dialogStoreText)
        val dialogStoreBranchText = view.findViewById<TextView>(R.id.dialogStoreBranchText)
        val btnTopAction = view.findViewById<Button>(R.id.btnTopAction)

        val inputName = view.findViewById<TextInputEditText>(R.id.inputItemName)
        val inputDescription = view.findViewById<TextInputEditText>(R.id.inputItemDescription)
        val spinnerCategory = view.findViewById<AutoCompleteTextView>(R.id.spinnerItemCategory)
        val inputPrice = view.findViewById<TextInputEditText>(R.id.inputItemPrice)
        val inputUnit = view.findViewById<TextInputEditText>(R.id.inputItemUnit)
        val cbMakePublic = view.findViewById<CheckBox>(R.id.cbMakePublic)
        val buttonDone = view.findViewById<Button>(R.id.buttonDone)

        dialogStoreText.text = storeName
        loadStoreBranch(activity, storeId) { branch -> dialogStoreBranchText.text = branch }

        val categories = mutableListOf<String>()
        val categoryIdMap = mutableMapOf<String, String>()
        val categoryAdapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, categories)
        spinnerCategory.setAdapter(categoryAdapter)

        val isEditMode = productData != null && productData.id.isNotBlank()
        if (isEditMode) {
            dialogTitle.text = "Edit Item"
            btnTopAction.text = "Manage Items"
            btnTopAction.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(activity, ManageItemsActivity::class.java).apply {
                    putExtra("storeId", storeId)
                    putExtra("storeName", storeName)
                }
                activity.startActivity(intent)
            }

            productData?.let {
                inputName.setText(it.name)
                inputDescription.setText(it.description)
                inputPrice.setText(if (it.price == 0.0) "" else String.format(Locale.US, "%.2f", it.price))
                inputUnit.setText(it.unit)
                cbMakePublic.isChecked = it.isPublic
                loadCategories(activity, storeId, categories, categoryIdMap, categoryAdapter, spinnerCategory, it.category)
            }
        } else {
            dialogTitle.text = "Add Item"
            btnTopAction.text = "Add Multiple Items"
            btnTopAction.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(activity, AddMultipleItemsActivity::class.java).apply {
                    putExtra("storeId", storeId)
                    putExtra("storeName", storeName)
                }
                activity.startActivity(intent)
            }
            cbMakePublic.isChecked = true
            loadCategories(activity, storeId, categories, categoryIdMap, categoryAdapter, spinnerCategory, productData?.category)
        }

        spinnerCategory.setOnItemClickListener { _, _, position, _ ->
            val selected = categoryAdapter.getItem(position) ?: ""
            if (selected == "Add Category") {
                showAddCategoryDialog(activity, storeId, categories, categoryIdMap, categoryAdapter, spinnerCategory)
            }
        }

        btnBack.setOnClickListener { dialog.dismiss() }

        buttonDone.setOnClickListener {
            val nameVal = inputName.text.toString().trim()
            val descriptionVal = inputDescription.text.toString().trim().ifBlank { null }
            val priceValText = inputPrice.text.toString().trim()
            val unitVal = inputUnit.text.toString().trim()
            val selectedCategory = spinnerCategory.text.toString().trim()
            val isPublicVal = cbMakePublic.isChecked

            if (!validateInputs(activity, nameVal, priceValText, unitVal, selectedCategory)) {
                return@setOnClickListener
            }

            val priceVal = priceValText.toDoubleOrNull() ?: 0.0

            activity.lifecycleScope.launch {
                try {
                    val categoryId = resolveOrCreateCategoryId(storeId, selectedCategory, categoryIdMap)
                    if (isEditMode) {
                        val productId = productData!!.id
                        val updatePayload = buildJsonObject {
                            put("name", nameVal)
                            if (descriptionVal != null) put("description", descriptionVal) else put("description", JsonNull)
                            put("price", priceVal)
                            put("unit", unitVal)
                            if (categoryId != null) put("category_id", categoryId) else put("category_id", JsonNull)
                            put("is_public", isPublicVal)
                        }
                        SupabaseProvider.client.postgrest["products"].update(updatePayload) {
                            filter { eq("id", productId); eq("store_id", storeId) }
                        }
                        Toast.makeText(activity, "Product updated.", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        onComplete?.invoke()
                    } else {
                        saveNewProductWithChecks(
                            activity = activity,
                            storeId = storeId,
                            dialog = dialog,
                            nameVal = nameVal,
                            descriptionVal = descriptionVal,
                            priceVal = priceVal,
                            unitVal = unitVal,
                            categoryId = categoryId,
                            isPublicVal = isPublicVal,
                            stockQuantity = null,
                            lowStockThreshold = null,
                            onComplete = onComplete
                        )
                    }
                } catch (e: Exception) {
                    Log.e("AddEditItemDialog", "Operation failed: ${e.localizedMessage}")
                    Toast.makeText(activity, "Unable to save product.", Toast.LENGTH_SHORT).show()
                }
            }
        }

        dialog.show()
    }

    /**
     * VIP POS Add / Edit Item dialog (consistent with VIP POS styling + Stock & Low Alert fields).
     * Reuses dialog_pos_add_item.xml for both adding and editing, plus Owner-only Delete.
     */
    fun showPosAddItemDialog(
        activity: AppCompatActivity,
        storeId: String,
        storeName: String,
        branchName: String? = null,
        defaultCategory: String? = null,
        defaultLowStockThreshold: Int = 10,
        onComplete: (() -> Unit)? = null
    ) {
        showPosAddOrEditItemDialog(
            activity = activity,
            storeId = storeId,
            storeName = storeName,
            branchName = branchName,
            defaultCategory = defaultCategory,
            existingItem = null,
            defaultLowStockThreshold = defaultLowStockThreshold,
            canDelete = false,
            onComplete = onComplete
        )
    }

    fun showPosAddOrEditItemDialog(
        activity: AppCompatActivity,
        storeId: String,
        storeName: String,
        branchName: String? = null,
        defaultCategory: String? = null,
        existingItem: PosProductItem? = null,
        defaultLowStockThreshold: Int = 10,
        canDelete: Boolean = false,
        inventoryEnabled: Boolean = true,
        onComplete: (() -> Unit)? = null
    ) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_pos_add_item, null)
        dialog.setContentView(view)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.94).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val tvTitle = view.findViewById<TextView>(R.id.tvPosAddItemTitle)
        val btnClose = view.findViewById<ImageView>(R.id.btnClosePosAddItem)
        val tvStoreName = view.findViewById<TextView>(R.id.tvPosAddStoreName)
        val tvStoreBranch = view.findViewById<TextView>(R.id.tvPosAddStoreBranch)
        val btnAddMultiple = view.findViewById<AppCompatButton>(R.id.btnPosAddMultiple)
        val etName = view.findViewById<EditText>(R.id.etPosItemName)
        val etDescription = view.findViewById<EditText>(R.id.etPosItemDescription)
        val layoutCategoryPicker = view.findViewById<View>(R.id.layoutPosCategoryPicker)
        val spinnerCategory = view.findViewById<AutoCompleteTextView>(R.id.spinnerPosItemCategory)
        val etPrice = view.findViewById<EditText>(R.id.etPosItemPrice)
        val etUnit = view.findViewById<EditText>(R.id.etPosItemUnit)
        val sectionInventory = view.findViewById<View>(R.id.sectionPosInventoryTracking)
        val tvStockLabel = view.findViewById<TextView>(R.id.tvPosStockFieldLabel)
        val etStock = view.findViewById<EditText>(R.id.etPosItemStock)
        val etLowAlert = view.findViewById<EditText>(R.id.etPosItemLowAlert)
        sectionInventory.visibility = if (inventoryEnabled) View.VISIBLE else View.GONE
        val cbMakePublic = view.findViewById<CheckBox>(R.id.cbPosMakePublic)
        val btnCancel = view.findViewById<AppCompatButton>(R.id.btnCancelPosAddItem)
        val btnSave = view.findViewById<AppCompatButton>(R.id.btnSavePosAddItem)
        val btnDelete = view.findViewById<AppCompatButton>(R.id.btnDeletePosItem)

        val isEditMode = existingItem != null && existingItem.id.isNotBlank()
        val safeDefaultLow = defaultLowStockThreshold.coerceAtLeast(0)

        tvStoreName.text = storeName
        if (!branchName.isNullOrBlank()) {
            tvStoreBranch.text = branchName
        } else {
            tvStoreBranch.text = "Main Branch"
            loadStoreBranch(activity, storeId) { branch ->
                tvStoreBranch.text = branch.ifBlank { "Main Branch" }
            }
        }

        if (isEditMode && existingItem != null) {
            tvTitle.text = "Edit Item"
            tvStockLabel.text = "Current Stock"
            btnSave.text = "Save Changes"
            btnAddMultiple.visibility = View.GONE

            etName.setText(existingItem.name)
            etDescription.setText(existingItem.description)
            etPrice.setText(
                if (existingItem.price == 0.0) "" else String.format(Locale.US, "%.2f", existingItem.price)
            )
            etUnit.setText(existingItem.unit)
            etStock.setText(existingItem.stockCurrent.coerceAtLeast(0).toString())
            etLowAlert.setText(existingItem.lowStockThreshold.coerceAtLeast(0).toString())
            cbMakePublic.isChecked = existingItem.isPublic

            if (canDelete) {
                btnDelete.visibility = View.VISIBLE
                btnDelete.setOnClickListener {
                    ReusableDialogHelper.showCustomDialog(
                        context = activity,
                        title = "Delete Item",
                        message = "Delete \"${existingItem.name}\" from this store? This cannot be undone.",
                        positiveButtonText = "Delete",
                        positiveAction = {
                            activity.lifecycleScope.launch {
                                val res = PosRepository.deleteProduct(existingItem.id)
                                if (res.isSuccess) {
                                    Toast.makeText(activity, "Item deleted.", Toast.LENGTH_SHORT).show()
                                    dialog.dismiss()
                                    onComplete?.invoke()
                                } else {
                                    Toast.makeText(
                                        activity,
                                        UiErrorFormatter.toUserMessage(res.exceptionOrNull(), "Could not delete item."),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        negativeButtonText = "Cancel",
                        negativeAction = {}
                    )
                }
            } else {
                btnDelete.visibility = View.GONE
            }
        } else {
            tvTitle.text = "Add Item"
            tvStockLabel.text = "Initial Stock"
            btnSave.text = "Add Item"
            btnAddMultiple.visibility = View.VISIBLE
            btnAddMultiple.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(activity, PosAddMultipleItemsActivity::class.java).apply {
                    putExtra("storeId", storeId)
                    putExtra("storeName", storeName)
                    putExtra("branchName", branchName)
                    putExtra("inventoryEnabled", inventoryEnabled)
                    if (!defaultCategory.isNullOrBlank() && !defaultCategory.equals("ALL", ignoreCase = true)) {
                        putExtra("defaultCategory", defaultCategory)
                    }
                }
                activity.startActivity(intent)
            }
            btnDelete.visibility = View.GONE
            etLowAlert.setText(safeDefaultLow.toString())
            cbMakePublic.isChecked = true
        }

        val categories = mutableListOf<String>()
        val categoryIdMap = mutableMapOf<String, String>()
        val categoryAdapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, categories)
        spinnerCategory.setAdapter(categoryAdapter)
        loadCategories(
            activity = activity,
            storeId = storeId,
            categories = categories,
            categoryIdMap = categoryIdMap,
            adapter = categoryAdapter,
            spinner = spinnerCategory,
            selectedCategoryName = if (isEditMode) {
                existingItem?.category?.takeIf { !it.equals("Uncategorized", ignoreCase = true) }
            } else {
                defaultCategory?.takeIf { !it.equals("ALL", ignoreCase = true) }
            }
        )

        val openDropdown = View.OnClickListener {
            if (categories.isNotEmpty()) {
                spinnerCategory.showDropDown()
            }
        }
        layoutCategoryPicker.setOnClickListener(openDropdown)
        spinnerCategory.setOnClickListener(openDropdown)

        spinnerCategory.setOnItemClickListener { _, _, position, _ ->
            val selected = categoryAdapter.getItem(position) ?: ""
            if (selected == "Add Category") {
                spinnerCategory.setText("", false)
                showAddCategoryDialog(activity, storeId, categories, categoryIdMap, categoryAdapter, spinnerCategory)
            }
        }

        btnClose.setOnClickListener { dialog.dismiss() }
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSave.setOnClickListener {
            val nameVal = etName.text.toString().trim()
            val descriptionVal = etDescription.text.toString().trim().ifBlank { null }
            val priceValText = etPrice.text.toString().trim()
            val unitVal = etUnit.text.toString().trim()
            val selectedCategory = spinnerCategory.text.toString().trim()
            val stockVal = (etStock.text.toString().trim().toIntOrNull() ?: 0).coerceAtLeast(0)
            val lowAlertVal = (etLowAlert.text.toString().trim().toIntOrNull() ?: safeDefaultLow).coerceAtLeast(0)
            val isPublicVal = cbMakePublic.isChecked

            if (!validateInputs(activity, nameVal, priceValText, unitVal, selectedCategory)) {
                return@setOnClickListener
            }

            val priceVal = priceValText.toDoubleOrNull() ?: 0.0
            btnSave.isEnabled = false
            btnSave.text = "Saving..."

            activity.lifecycleScope.launch {
                try {
                    val categoryId = resolveOrCreateCategoryId(storeId, selectedCategory, categoryIdMap)
                    if (isEditMode && existingItem != null) {
                        val updatePayload = buildJsonObject {
                            put("name", nameVal)
                            if (descriptionVal != null) put("description", descriptionVal) else put("description", JsonNull)
                            put("price", priceVal)
                            put("unit", unitVal)
                            if (categoryId != null) put("category_id", categoryId) else put("category_id", JsonNull)
                            put("is_public", isPublicVal)
                            if (inventoryEnabled) {
                                put("stock_quantity", stockVal)
                                put("low_stock_threshold", lowAlertVal)
                            }
                        }
                        SupabaseProvider.client.postgrest["products"].update(updatePayload) {
                            filter { eq("id", existingItem.id); eq("store_id", storeId) }
                        }
                        Toast.makeText(activity, "Item updated.", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        onComplete?.invoke()
                    } else {
                        saveNewProductWithChecks(
                            activity = activity,
                            storeId = storeId,
                            dialog = dialog,
                            nameVal = nameVal,
                            descriptionVal = descriptionVal,
                            priceVal = priceVal,
                            unitVal = unitVal,
                            categoryId = categoryId,
                            isPublicVal = isPublicVal,
                            stockQuantity = if (inventoryEnabled) stockVal else null,
                            lowStockThreshold = if (inventoryEnabled) lowAlertVal else null,
                            onResetButton = {
                                btnSave.isEnabled = true
                                btnSave.text = "Add Item"
                            },
                            onComplete = onComplete
                        )
                    }
                } catch (e: Exception) {
                    Log.e("AddEditItemDialog", "POS Save Item failed: ${e.localizedMessage}")
                    btnSave.isEnabled = true
                    btnSave.text = if (isEditMode) "Save Changes" else "Add Item"
                    Toast.makeText(
                        activity,
                        UiErrorFormatter.toUserMessage(e, "Unable to save item."),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        dialog.show()
    }

    // =========================================================================
    // Shared Internal Helpers (Zero Duplication Between Standard & VIP POS)
    // =========================================================================

    private fun validateInputs(
        activity: AppCompatActivity,
        nameVal: String,
        priceValText: String,
        unitVal: String,
        selectedCategory: String
    ): Boolean {
        if (nameVal.isEmpty() || priceValText.isEmpty() || unitVal.isEmpty() ||
            selectedCategory.isEmpty() || selectedCategory == "Choose category..." || selectedCategory == "Add Category"
        ) {
            Toast.makeText(activity, "Please fill in all fields.", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun loadStoreBranch(
        activity: AppCompatActivity,
        storeId: String,
        onLoaded: (String) -> Unit
    ) {
        activity.lifecycleScope.launch {
            try {
                val result = SupabaseProvider.client.postgrest["stores"].select(Columns.list("branch")) {
                    filter { eq("id", storeId) }
                    limit(1)
                }.decodeList<StoreBranchRow>()
                onLoaded(result.firstOrNull()?.branch ?: "")
            } catch (e: Exception) {
                Log.e("AddEditItemDialog", "Failed to load store branch: ${e.localizedMessage}")
                onLoaded("")
            }
        }
    }

    private fun loadCategories(
        activity: AppCompatActivity,
        storeId: String,
        categories: MutableList<String>,
        categoryIdMap: MutableMap<String, String>,
        adapter: ArrayAdapter<String>,
        spinner: AutoCompleteTextView,
        selectedCategoryName: String? = null
    ) {
        activity.lifecycleScope.launch {
            try {
                val rows = SupabaseProvider.client.postgrest.rpc(
                    "get_user_categories",
                    buildJsonObject { put("p_store_id", storeId) }
                ).decodeList<UserCategoryRow>()
                categories.clear()
                categoryIdMap.clear()
                for (row in rows) {
                    val nameUp = row.name.trim()
                    if (nameUp.isNotEmpty() && !categories.contains(nameUp)) {
                        categories.add(nameUp)
                        categoryIdMap[nameUp] = row.category_id
                    }
                }
                if (!categories.contains("Add Category")) {
                    categories.add("Add Category")
                }
                adapter.notifyDataSetChanged()

                if (!selectedCategoryName.isNullOrBlank()) {
                    val index = categories.indexOfFirst {
                        it.trim().equals(selectedCategoryName.trim(), ignoreCase = true)
                    }
                    if (index >= 0) {
                        spinner.setText(categories[index], false)
                    } else {
                        spinner.setText(selectedCategoryName, false)
                    }
                }
            } catch (e: Exception) {
                Log.e("AddEditItemDialog", "Failed to load categories: ${e.localizedMessage}")
            }
        }
    }

    private suspend fun resolveOrCreateCategoryId(
        storeId: String,
        selectedCategory: String,
        categoryIdMap: MutableMap<String, String>
    ): String? {
        val catName = selectedCategory.uppercase(Locale.US)
        var categoryId = categoryIdMap.entries
            .firstOrNull { it.key.equals(catName, ignoreCase = true) }
            ?.value
        if (categoryId.isNullOrBlank()) {
            val inserted = SupabaseProvider.client.postgrest.rpc(
                "add_category",
                buildJsonObject {
                    put("p_store_id", storeId)
                    put("p_name", catName)
                }
            ).decodeList<NewCategoryRow>()
            categoryId = inserted.firstOrNull()?.category_id
            val normalized = inserted.firstOrNull()?.name ?: catName
            if (!categoryId.isNullOrBlank()) {
                categoryIdMap[normalized] = categoryId
            }
        }
        return categoryId
    }

    private suspend fun saveNewProductWithChecks(
        activity: AppCompatActivity,
        storeId: String,
        dialog: Dialog,
        nameVal: String,
        descriptionVal: String?,
        priceVal: Double,
        unitVal: String,
        categoryId: String?,
        isPublicVal: Boolean,
        stockQuantity: Int?,
        lowStockThreshold: Int?,
        onResetButton: (() -> Unit)? = null,
        onComplete: (() -> Unit)? = null
    ) {
        val existing = ImportValidationUseCase().fetchExistingProducts(storeId)
        val targetKey = ImportDraftKeys.productKey(nameVal, descriptionVal, unitVal)
        val matchedDbProduct = existing.find {
            ImportDraftKeys.productKey(it.name, it.description, it.unit) == targetKey
        }

        if (matchedDbProduct != null) {
            onResetButton?.invoke()
            if (matchedDbProduct.price == priceVal) {
                ReusableDialogHelper.showCustomDialog(
                    context = activity,
                    title = "Duplicate Item Found",
                    message = "The item \"$nameVal\" already exists in the list with the same details and price. This duplicate item will be skipped.",
                    positiveButtonText = "Re-edit",
                    positiveAction = {},
                    negativeButtonText = "Confirm",
                    negativeAction = { dialog.dismiss() }
                )
            } else {
                ReusableDialogHelper.showCustomDialog(
                    context = activity,
                    title = "Update Item Price",
                    message = "This item already exists in the list but has a different price. The price will be updated to PHP ${String.format(Locale.US, "%.2f", priceVal)} (previously PHP ${String.format(Locale.US, "%.2f", matchedDbProduct.price)}). It will not be created/added as a new item. Do you want to proceed?",
                    positiveButtonText = "Proceed",
                    positiveAction = {
                        activity.lifecycleScope.launch {
                            try {
                                val updatePayload = buildJsonObject {
                                    put("name", nameVal)
                                    if (descriptionVal != null) put("description", descriptionVal) else put("description", JsonNull)
                                    put("price", priceVal)
                                    put("unit", unitVal)
                                    if (categoryId != null) put("category_id", categoryId) else put("category_id", JsonNull)
                                    put("is_public", isPublicVal)
                                    if (stockQuantity != null) put("stock_quantity", stockQuantity)
                                    if (lowStockThreshold != null) put("low_stock_threshold", lowStockThreshold)
                                }
                                SupabaseProvider.client.postgrest["products"].update(updatePayload) {
                                    filter { eq("id", matchedDbProduct.id); eq("store_id", storeId) }
                                }
                                Toast.makeText(activity, "Product updated.", Toast.LENGTH_SHORT).show()
                                dialog.dismiss()
                                onComplete?.invoke()
                            } catch (e: Exception) {
                                Log.e("AddEditItemDialog", "Update failed: ${e.localizedMessage}")
                                Toast.makeText(activity, "Unable to update product.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    negativeButtonText = "Re-edit",
                    negativeAction = {}
                )
            }
            return
        }

        val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
        if (existing.size >= tierInfo.itemsPerStoreLimit) {
            onResetButton?.invoke()
            SubscriptionManager.showCapacityReachedDialog(activity, "Item", tierInfo.itemsPerStoreLimit)
            return
        }

        val result = SupabaseProvider.client.postgrest.rpc(
            "add_product",
            buildJsonObject {
                put("p_store_id", storeId)
                put("p_category_id", categoryId)
                put("p_name", nameVal)
                put("p_description", descriptionVal ?: "")
                put("p_price", JsonPrimitive(priceVal))
                put("p_unit", unitVal)
            }
        ).decodeList<MinimalProductReturn>().firstOrNull()

        if (result != null) {
            SupabaseProvider.client.postgrest["products"].update(
                buildJsonObject {
                    put("is_public", isPublicVal)
                    if (stockQuantity != null) put("stock_quantity", stockQuantity)
                    if (lowStockThreshold != null) put("low_stock_threshold", lowStockThreshold)
                }
            ) {
                filter { eq("id", result.product_id); eq("store_id", storeId) }
            }
        }
        Toast.makeText(activity, "Product added.", Toast.LENGTH_SHORT).show()
        dialog.dismiss()
        onComplete?.invoke()
    }

    private fun showAddCategoryDialog(
        activity: AppCompatActivity,
        storeId: String,
        categories: MutableList<String>,
        categoryIdMap: MutableMap<String, String>,
        adapter: ArrayAdapter<String>,
        spinner: AutoCompleteTextView
    ) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_new_category, null)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(activity)
            .setView(view)
            .setCancelable(true)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setCanceledOnTouchOutside(false)

        val input = view.findViewById<EditText>(R.id.inputCategory)
        val btnAdd = view.findViewById<Button>(R.id.btnAdd)
        val btnBack = view.findViewById<Button>(R.id.btnBack)
        view.findViewById<TextView>(R.id.title)?.let { it.text = "Add Category" }

        if (btnAdd == null || btnBack == null || input == null) {
            Toast.makeText(activity, "Could not open categories.", Toast.LENGTH_SHORT).show()
            return
        }

        btnAdd.setOnClickListener {
            val categoryRaw = input.text.toString().trim()
            val category = categoryRaw.uppercase(Locale.US)
            if (category.isNotEmpty()) {
                activity.lifecycleScope.launch {
                    try {
                        val tierInfo = SubscriptionManager.fetchStoreSubscriptionTier(storeId)
                        val currentCategoryCount = categories.filter { it != "Add Category" }.size
                        if (currentCategoryCount >= tierInfo.categoriesPerStoreLimit) {
                            dialog.dismiss()
                            SubscriptionManager.showCapacityReachedDialog(activity, "Category", tierInfo.categoriesPerStoreLimit)
                            return@launch
                        }

                        val inserted = SupabaseProvider.client.postgrest.rpc(
                            "add_category",
                            buildJsonObject {
                                put("p_store_id", storeId)
                                put("p_name", category)
                            }
                        ).decodeList<NewCategoryRow>()
                        val newId = inserted.firstOrNull()?.category_id
                        val normalizedName = inserted.firstOrNull()?.name ?: category
                        if (!newId.isNullOrBlank()) {
                            categoryIdMap[normalizedName] = newId
                        }
                        val addIndex = categories.indexOf("Add Category")
                        val insertIndex = if (addIndex >= 0) addIndex else categories.size
                        if (categories.none { it.equals(normalizedName, ignoreCase = true) }) {
                            categories.add(insertIndex, normalizedName)
                        }
                        adapter.notifyDataSetChanged()
                        spinner.setText(normalizedName, false)
                        dialog.dismiss()
                    } catch (e: Exception) {
                        input.error = "Failed to add category"
                    }
                }
            } else {
                input.error = "Enter a category name"
            }
        }
        btnBack.setOnClickListener { dialog.dismiss() }
        dialog.show()
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.9).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}

data class EditProductData(
    val id: String,
    val name: String,
    val description: String,
    val price: Double,
    val unit: String,
    val category: String,
    val isPublic: Boolean
)
