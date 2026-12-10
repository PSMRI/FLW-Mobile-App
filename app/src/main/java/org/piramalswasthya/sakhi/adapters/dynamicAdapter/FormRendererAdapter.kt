    package org.piramalswasthya.sakhi.adapters.dynamicAdapter

    import android.app.AlertDialog
    import android.app.DatePickerDialog
    import android.content.ActivityNotFoundException
    import android.content.Context
    import android.content.Intent
    import android.graphics.Color
    import android.graphics.Typeface
    import android.net.Uri
    import android.text.*
    import android.text.style.ForegroundColorSpan
    import android.view.*
    import android.view.inputmethod.InputMethodManager
    import android.util.Base64
    import android.util.Log
    import android.widget.*
    import androidx.appcompat.content.res.AppCompatResources
    import androidx.core.content.ContextCompat
    import androidx.core.content.FileProvider
    import androidx.recyclerview.widget.RecyclerView
    import com.bumptech.glide.Glide
    import com.google.android.material.textfield.TextInputEditText
    import com.google.android.material.textfield.TextInputLayout
    import kotlinx.coroutines.CoroutineScope
    import kotlinx.coroutines.Dispatchers
    import kotlinx.coroutines.Job
    import kotlinx.coroutines.MainScope
    import kotlinx.coroutines.cancelChildren
    import kotlinx.coroutines.delay
    import kotlinx.coroutines.launch
    import org.piramalswasthya.sakhi.R
    import org.piramalswasthya.sakhi.configuration.dynamicDataSet.FormField
    import org.piramalswasthya.sakhi.utils.HelperUtil
    import org.piramalswasthya.sakhi.utils.HelperUtil.findFragmentActivity
    import org.piramalswasthya.sakhi.utils.dynamicFormConstants.FormConstants
    import timber.log.Timber
    import java.io.File
    import java.io.FileOutputStream
    import java.text.SimpleDateFormat
    import java.util.*

    class FormRendererAdapter(
        private val fields: MutableList<FormField>,
        private var isViewOnly: Boolean = false,
        private val minVisitDate: Date? = null,
        private val maxVisitDate: Date? = null,
        private val isSNCU: Boolean = false,
        private val onValueChanged: (FormField, Any?) -> Unit,
        private val onShowAlert: ((String, String) -> Unit)? = null,
        private val formId: String? =null ,



    ) : RecyclerView.Adapter<FormRendererAdapter.FormViewHolder>() {

        fun getUpdatedFields(): List<FormField> = fields

        fun getCurrentFields(): List<FormField> = fields
        fun updateFields(newFields: List<FormField>) {
            if (fields.size != newFields.size) {
                fields.clear()
                fields.addAll(newFields)
                notifyDataSetChanged()
                return
            }

            newFields.forEachIndexed { index, newField ->
                val oldField = fields.getOrNull(index)

                val shouldUpdate = oldField == null ||
                        oldField.value != newField.value ||
                        oldField.defaultValue != newField.defaultValue ||
                        oldField.validation != newField.validation ||
                        oldField.isEditable != newField.isEditable ||
                        oldField.errorMessage != newField.errorMessage ||
                        oldField.visible != newField.visible

                if (shouldUpdate) {
                    fields[index] = newField
                    notifyItemChanged(index)
                }
            }
        }

        fun setViewMode(viewOnly: Boolean) {
            isViewOnly = viewOnly
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FormViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_form_field, parent, false)
            return FormViewHolder(view)
        }

        override fun onBindViewHolder(holder: FormViewHolder, position: Int) {
            val field = fields[position]
            holder.itemView.visibility = View.VISIBLE
            try {
                holder.bind(field)
            } catch (e: Exception) {
                Timber.tag("FormRendererAdapter").e(e, "Error binding field: " + field.fieldId)
            }
        }

        override fun onViewRecycled(holder: FormViewHolder) {
            holder.clearImageRequests()
            holder.clear()
            super.onViewRecycled(holder)
        }

        override fun onViewDetachedFromWindow(holder: FormViewHolder) {
            holder.clear()
            super.onViewDetachedFromWindow(holder)
        }

        override fun getItemCount(): Int = fields.size

        inner class FormViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val label: TextView = view.findViewById(R.id.tvLabel)
            // FLW-1281: label size from the layout, restored when a view is reused
            private val defaultLabelSizePx = label.textSize
            private val inputContainer: ViewGroup = view.findViewById(R.id.inputContainer)
            private val viewHolderScope = MainScope()
            private var muacDebounceJob: Job? = null
            private val imageViews = mutableSetOf<ImageView>()

            private fun loadImageFromPath(context: android.content.Context, filePath: String, imageView: ImageView) {
                imageViews.add(imageView)
                Glide.with(imageView).clear(imageView)
                if (filePath.isBlank()) {
                    imageView.setImageResource(R.drawable.ic_doc_upload)
                    return
                }

                try {
                    when {
                        filePath.endsWith(".pdf", ignoreCase = true) ||
                                (filePath.startsWith("content://") &&
                                        context.contentResolver.getType(Uri.parse(filePath))?.contains("pdf") == true) -> {
                            imageView.setImageResource(R.drawable.ic_doc_upload)
                            imageView.setOnClickListener {
                                val uri = Uri.parse(filePath)
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, "application/pdf")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                try {
                                    context.startActivity(intent)
                                } catch (e: ActivityNotFoundException) {
                                    Toast.makeText(context, "No app found to open PDF", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }

                        filePath.startsWith("JVBERi0") || filePath.startsWith("%PDF") -> {
                            imageView.setImageResource(R.drawable.ic_doc_upload)
                            imageView.setOnClickListener {
                                try {
                                    val decodedBytes = Base64.decode(filePath, Base64.DEFAULT)
                                    val tempPdf = File.createTempFile("decoded_pdf_", ".pdf", context.cacheDir)
                                    FileOutputStream(tempPdf).use { it.write(decodedBytes) }

                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.provider",
                                        tempPdf
                                    )

                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "application/pdf")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Failed to open PDF", Toast.LENGTH_SHORT).show()
                                    Timber.e(e, "Failed to open Base64 PDF")
                                }
                            }
                        }

                        filePath.startsWith("data:image", ignoreCase = true) ||
                                filePath.startsWith("/9j/") ||
                                filePath.startsWith("iVBOR") ||
                                (filePath.length > 100 &&
                                        !filePath.startsWith("content://") &&
                                        !filePath.startsWith("file://")) -> {
                            try {
                                val base64String = filePath.substringAfter(",", filePath)
                                val decodedBytes = Base64.decode(base64String, Base64.DEFAULT)
                                Glide.with(imageView)
                                    .load(decodedBytes)
                                    .placeholder(R.drawable.ic_person)
                                    .error(R.drawable.ic_person)
                                    .into(imageView)
                            } catch (e: Exception) {
                                Timber.e(e, "Failed to decode base64 image")
                                imageView.setImageResource(R.drawable.ic_person)
                            }
                        }

                        else -> {
                            val uri = Uri.parse(filePath)
                            Glide.with(imageView)
                                .load(uri)
                                .placeholder(R.drawable.ic_person)
                                .error(R.drawable.ic_person)
                                .into(imageView)
                        }
                    }
                } catch (e: Exception) {
                    Timber.tag("FormRendererAdapter").e(e, "Failed to load file: $filePath")
                    imageView.setImageResource(R.drawable.ic_doc_upload)
                }
            }

            fun clear() {
                muacDebounceJob?.cancel()
                muacDebounceJob = null
                viewHolderScope.coroutineContext.cancelChildren()
            }

            fun clearImageRequests() {
                imageViews.forEach { imageView ->
                    Glide.with(imageView).clear(imageView)
                }
                imageViews.clear()
            }

            fun bind(field: FormField) {

                clearImageRequests()
                itemView.visibility = View.VISIBLE
                if (!field.visible) {
                    itemView.visibility = View.GONE
                    return
                } else {
                    itemView.visibility = View.VISIBLE
                }
                if (field.isRequired) {
                    val labelText = "${field.label} *"
                    val spannable = SpannableString(labelText)
                    spannable.setSpan(
                        ForegroundColorSpan(Color.RED),
                        labelText.length - 1,
                        labelText.length,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    label.text = spannable
                } else {
                    label.text = field.label
                }
                // FLW-1281: smaller "NCD Card" label on the NCD follow-up, as in the ANC visit form
                if (formId == FormConstants.CDTF_001 && field.type == "image") {
                    label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                } else {
                    label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, defaultLabelSizePx)
                }


                inputContainer.removeAllViews()

                fun addWithError(inputView: View, field: FormField) {
                    val wrapper = LinearLayout(itemView.context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                    }

                    wrapper.addView(inputView)

                    val errorTextView = TextView(itemView.context).apply {
                        tag = "field_error_tv"
                        setTextColor(android.graphics.Color.RED)
                        textSize = 12f
                        text = field.errorMessage ?: ""
                        visibility = if (field.errorMessage.isNullOrBlank()) View.GONE else View.VISIBLE
                    }

                    wrapper.addView(errorTextView)

                    inputContainer.removeAllViews()
                    inputContainer.addView(wrapper)

                }




                when (field.type) {
                    "label" -> {
                        val context = itemView.context
                        val value = field.defaultValue.toString()

                        if (!value.isNullOrEmpty()) {
                            val textView = TextView(context).apply {
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply {
                                    setMargins(0, 16, 0, 8)
                                }

                                text = value
                                setTypeface(typeface, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(context, android.R.color.black))
                                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
                            }

                            addWithError(textView, field)
                        }

                    }


                    "multicheckbox" -> {
                        val context = itemView.context

                        val container = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { setMargins(0, 8, 0, 8) }
                        }

                        val selectedValues: MutableSet<String> = when (val v = field.value) {
                            is Set<*> -> v.filterIsInstance<String>().toMutableSet()
                            is List<*> -> v.filterIsInstance<String>().toMutableSet()
                            is String -> v.split(",").map { it.trim() }.toMutableSet()
                            else -> mutableSetOf()
                        }
                        // FLW-1281: NCD follow-up - while "Normal" is ticked the other statuses are disabled
                        val isNcdNormalSelected = formId == FormConstants.CDTF_001 &&
                                field.fieldId == "diagnosis" && selectedValues.contains("Normal")
                        field.options?.forEach { option ->
                            val checkBox = CheckBox(context).apply {
                                text = option.label
                                isChecked = selectedValues.contains(option.value)
//                                isEnabled = !isViewOnly && field.isEditable
                                isEnabled = !isViewOnly && field.isEditable &&
                                        !(isNcdNormalSelected && option.value != "Normal")
                                if (option.highlight) setTextColor(ContextCompat.getColor(context, R.color.gc_emergency))
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { setMargins(0, 4, 0, 4) }
                            }

                            if (!isViewOnly && field.isEditable) {
                                checkBox.setOnCheckedChangeListener { _, isChecked ->
                                    if (isChecked) {
                                        selectedValues.add(option.value)
                                    } else {
                                        selectedValues.remove(option.value)
                                    }
                                    field.value = selectedValues
                                    onValueChanged(field, selectedValues)
                                }
                            }

                            container.addView(checkBox)
                        }

                        // Error TextView
                        val errorTextView = TextView(context).apply {
                            tag = "field_error_tv"
                            setTextColor(Color.RED)
                            textSize = 12f
                            text = field.errorMessage ?: ""
                            visibility = if (field.errorMessage.isNullOrBlank()) View.GONE else View.VISIBLE
                        }

                        container.addView(errorTextView)

                        inputContainer.removeAllViews()
                        inputContainer.addView(container)
                    }


                    "text" -> {
                        val context = itemView.context

                        val textInputLayout = TextInputLayout(
                            context,
                            null,
                            com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox
                        ).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply {
                                setMargins(0, 16, 0, 8)
                            }

                            hint = field.placeholder ?: "Enter ${field.label}"
                            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                            boxStrokeColor = ContextCompat.getColor(context, R.color.md_theme_light_primary)
                            boxStrokeWidthFocused = 2
                            setBoxCornerRadii(12f, 12f, 12f, 12f)
                        }

                        val editText = TextInputEditText(context).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            setPadding(32, 24, 32, 24)

                            background = null
                            val textValue = field.value as? String ?: ""
                            val displayValue = if (
                                formId == FormConstants.TB_TPT_FOLLOW_UP &&
                                field.fieldId.equals("reason_for_death", ignoreCase = true) &&
                                textValue.equals("Tuberculosis", ignoreCase = true)
                            ) context.getString(R.string.tuberculosis) else textValue
                            setText(displayValue)
                            inputType = InputType.TYPE_CLASS_TEXT
                            isEnabled = !isViewOnly && field.isEditable
                            if (!field.isEditable || isViewOnly) {
                                keyListener = null
                                isFocusable = false
                                isFocusableInTouchMode = false
                                isCursorVisible = false
                            }
                            setTextColor(ContextCompat.getColor(context, android.R.color.black))
                            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                        }

                        if (!isViewOnly && field.isEditable) {
                            editText.addTextChangedListener(object : TextWatcher {
                                override fun afterTextChanged(s: Editable?) {
                                    val normalized = org.piramalswasthya.sakhi.utils.StringMappingUtil.convertDigits(s.toString())
                                    val value = normalized.toFloatOrNull()
                                    field.value = value
                                    if (!field.errorMessage.isNullOrBlank()) {
                                        field.errorMessage = null
                                        val errorTv = inputContainer.findViewWithTag<TextView>("field_error_tv")
                                        errorTv?.let {
                                            it.text = ""
                                            it.visibility = View.GONE
                                        }
                                    }
                                    onValueChanged(field, s.toString())

                                }

                                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                            })
                        }

                        textInputLayout.addView(editText)
                        addWithError(textInputLayout, field)
                    }



                  /*  "number" -> {
                        val context = itemView.context

                        val textInputLayout = TextInputLayout(
                            context,
                            null,
                            com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox
                        ).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply {
                                setMargins(0, 16, 0, 8)
                            }

                            hint = field.placeholder ?: "Enter ${field.label}"
                            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                            boxStrokeColor = ContextCompat.getColor(context, R.color.md_theme_light_primary)
                            boxStrokeWidthFocused = 2
                            setBoxCornerRadii(12f, 12f, 12f, 12f)
                        }

                        val editText = TextInputEditText(context).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            setPadding(32, 24, 32, 24)

                            background = null
                            setText(field.value?.toString() ?: "")
                            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                            isEnabled = !isViewOnly
                            setTextColor(ContextCompat.getColor(context, android.R.color.black))
                            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                        }

                        if (!isViewOnly) {

                            editText.addTextChangedListener(object : TextWatcher {
                                override fun afterTextChanged(s: Editable?) {
                                    val normalized = org.piramalswasthya.sakhi.utils.StringMappingUtil.convertDigits(s.toString())
                                    val value = normalized.toFloatOrNull()
                                    field.value = value
                                    if (field.fieldId.contains("muac", ignoreCase = true)) {
                                                    muacDebounceJob?.cancel()
                                                    muacDebounceJob = CoroutineScope(Dispatchers.Main).launch {
                                                            delay(1500)
                                                            onValueChanged(field, value)
                                                        }
                                                } else {
                                                    onValueChanged(field, value)
                                                }
                                }

                                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                            })
                        }

                        textInputLayout.addView(editText)
                        addWithError(textInputLayout, field)
                    }*/
                    "number" -> {
                        val context = itemView.context

                        val textInputLayout = TextInputLayout(
                            context,
                            null,
                            com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox
                        ).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply {
                                setMargins(0, 16, 0, 8)
                            }

                            hint = field.placeholder ?: "Enter ${field.label}"
                            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                            boxStrokeColor = ContextCompat.getColor(context, R.color.md_theme_light_primary)
                            boxStrokeWidthFocused = 2
                            setBoxCornerRadii(12f, 12f, 12f, 12f)
                        }

                        val editText = TextInputEditText(context).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            setPadding(32, 24, 32, 24)

                            background = null
                            setText(field.value?.toString() ?: "")
                            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL

                            val isIFABottleCount = field.fieldId == "ifa_bottle_count"
                            val isEditable = !isViewOnly && !isIFABottleCount

                            isEnabled = isEditable

                            if (isIFABottleCount && !isEditable) {
                                setTextColor(ContextCompat.getColor(context, R.color.md_theme_light_onSurfaceVariant))
                            } else {
                                setTextColor(ContextCompat.getColor(context, android.R.color.black))
                            }

                            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                        }

                        if (editText.isEnabled) {
                            editText.addTextChangedListener(object : TextWatcher {
                                override fun afterTextChanged(s: Editable?) {
                                    val normalized = org.piramalswasthya.sakhi.utils.StringMappingUtil.convertDigits(s.toString())
                                    val value = normalized.toFloatOrNull()
                                    field.value = value
                                    if (!field.errorMessage.isNullOrBlank()) {
                                        field.errorMessage = null
                                        val errorTv = inputContainer.findViewWithTag<TextView>("field_error_tv")
                                        errorTv?.let {
                                            it.text = ""
                                            it.visibility = View.GONE
                                        }
                                    }
                                    if (field.fieldId.contains("muac", ignoreCase = true)) {
                                        muacDebounceJob?.cancel()
                                        muacDebounceJob = viewHolderScope.launch {
                                            delay(1500)
                                            onValueChanged(field, value)
                                        }
                                    } else {
                                        onValueChanged(field, value)
                                    }
                                }

                                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                            })
                        }

                        textInputLayout.addView(editText)
                        addWithError(textInputLayout, field)
                    }

                    "dropdown" -> {
                        val context = itemView.context
                        val isEditableField  = field.fieldId != "visit_day" && field.isEditable && !isViewOnly

                        val textInputLayout = TextInputLayout(
                            context,
                            null,
                            com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox
                        ).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply {
                                setMargins(0, 16, 0, 8)
                            }
                            hint = field.placeholder ?: context.getString(R.string.dynamic_form_select, field.label)
                            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                            boxStrokeColor = ContextCompat.getColor(context, R.color.md_theme_light_primary)
                            boxStrokeWidthFocused = 2
                            setBoxCornerRadii(12f, 12f, 12f, 12f)
                        }

                        val editText = TextInputEditText(context).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            isFocusable = false
                            isClickable = isEditableField
                            isEnabled = isEditableField
                            val displayText = field.options?.find { it.value == field.value?.toString() }?.label
                                ?: field.value?.toString() ?: ""
                            setText(displayText)
                            background = null
                            setTextColor(ContextCompat.getColor(context, android.R.color.black))
                            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                            setPadding(16, 24, 16, 24)
                            val dropdownIcon = AppCompatResources.getDrawable(
                                context,
                                R.drawable.ic_arrow_drop_down
                            )
                            dropdownIcon?.setTint(
                                ContextCompat.getColor(
                                    context,
                                    if (isEnabled) R.color.md_theme_light_primary else android.R.color.darker_gray
                                )
                            )
                            setCompoundDrawablesWithIntrinsicBounds(null, null, dropdownIcon, null)
                            compoundDrawablePadding = 16
                        }

                        if (isEditableField) {
                            editText.setOnClickListener {
                                val options = field.options ?: emptyList()
                                val labels = options.map { it.label }.toTypedArray()
                                val builder = AlertDialog.Builder(context)
                                builder.setTitle(context.getString(R.string.dynamic_form_select, field.label))
                                builder.setItems(labels) { _, which ->
                                    val selected = options[which]
                                    editText.setText(selected.label)
                                    field.value = selected.value
                                    if (!field.errorMessage.isNullOrBlank()) {
                                        field.errorMessage = null
                                        val errorTv = inputContainer.findViewWithTag<TextView>("field_error_tv")
                                        errorTv?.let {
                                            it.text = ""
                                            it.visibility = View.GONE
                                        }
                                    }
                                    onValueChanged(field, selected.value)
                                }
                                builder.show()
                            }
                        }

                        textInputLayout.addView(editText)
                        addWithError(textInputLayout, field)
                    }


                    "date" -> {
                        val context = itemView.context
                        val sdf = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
                        val today = Calendar.getInstance().time
                        val todayStr = sdf.format(today)

                        if (field.fieldId == "visit_date" &&
                            (field.value == null || (field.value as? String)?.isBlank() == true)
                        ) {
                            field.value = todayStr
                        }

                        val isFieldDisabled = field.fieldId == "due_date"
                        val isFieldEditable = field.isEditable && !isViewOnly && !isFieldDisabled

                        val textInputLayout = TextInputLayout(
                            context, null,
                            com.google.android.material.R.style.Widget_Material3_TextInputLayout_OutlinedBox
                        ).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { setMargins(0, 16, 0, 8) }

                            hint = field.placeholder ?: context.getString(R.string.dynamic_form_select, field.label)
                            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
                            boxStrokeColor = ContextCompat.getColor(context, R.color.md_theme_light_primary)
                            boxStrokeWidthFocused = 2
                            setBoxCornerRadii(12f, 12f, 12f, 12f)
                        }

                        val editText = TextInputEditText(context).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            setPadding(32, 24, 32, 24)
                            background = null
                            setText(field.value as? String ?: "")
                            isFocusable = false
                            isClickable = isFieldEditable
                            isEnabled = isFieldEditable
                            setCompoundDrawablesWithIntrinsicBounds(
                                null, null,
                                ContextCompat.getDrawable(context, R.drawable.ic_calendar),
                                null
                            )
                            compoundDrawablePadding = 24
                            setTextColor(ContextCompat.getColor(context, android.R.color.black))
                            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                        }

                        textInputLayout.addView(editText)

                        fun getDate(fieldId: String): Date? {
                            val v = fields.find { it.fieldId == fieldId }?.value as? String
                            return try { sdf.parse(v ?: "") } catch (e: Exception) { null }
                        }

                        fun setError(fieldId: String, msg: String) {
                            val f = fields.find { it.fieldId == fieldId }
                            f?.errorMessage = msg
                            val idx = fields.indexOf(f)
                            if (idx >= 0) notifyItemChanged(idx)
                        }

                        fun clearError(fieldId: String) {
                            val f = fields.find { it.fieldId == fieldId }
                            if (f?.errorMessage != null) {
                                f.errorMessage = null
                                val idx = fields.indexOf(f)
                                if (idx >= 0) notifyItemChanged(idx)
                            }
                        }

                        if (isFieldEditable) {
                            editText.setOnClickListener {
                                val activity = editText.context.findFragmentActivity()
                                    ?: return@setOnClickListener
                                val originalLocale = Locale.getDefault()
                                HelperUtil.setEnLocaleForDatePicker(activity)

                                val calendar = Calendar.getInstance()

                                var minDate: Date? = null
                                var maxDate: Date? = null
                                val normalizedTptDateField = field.fieldId.lowercase(Locale.ENGLISH)
                                    .filter(Char::isLetterOrDigit)
                                val isTptDateField = formId == FormConstants.TB_TPT_FOLLOW_UP &&
                                    normalizedTptDateField in setOf(
                                        "treatmentstartdate", "followupdate", "actualcompletiondate"
                                    )
                                val isTbReferralFollowUpDate =
                                    (formId == FormConstants.Tb_Referral_Follow_Up ||
                                        formId == FormConstants.GC_REFERRAL_FOLLOW_UP) &&
                                        field.fieldId == "follow_up_date"
                                // FLW-1281: NCD follow-up dates - from validation.minDate (referral / treatment date) to today
                                val isNcdFollowUpDate = formId == FormConstants.CDTF_001 &&
                                        (field.fieldId == "treatment_start_date" || field.fieldId == "follow_up_date")

                                if (field.fieldId == "ifa_provision_date") {
                                    minDate = minVisitDate
                                    maxDate = maxVisitDate

                                    if (minDate == null) {
                                        calendar.time = today
                                        calendar.add(Calendar.MONTH, -10)
                                        minDate = calendar.time
                                    }
                                    if (maxDate == null) {
                                        maxDate = today
                                    }
                                }
                                else {
//                                    if (isTptDateField || isTbReferralFollowUpDate) {
                                    if (isTptDateField || isTbReferralFollowUpDate || isNcdFollowUpDate) {
                                            minDate = field.validation?.minDate?.let { minDateValue ->
                                                listOf("dd-MM-yyyy", "yyyy-MM-dd", "yyyy-MM-dd HH:mm:ss")
                                                    .firstNotNullOfOrNull { pattern ->
                                                        runCatching {
                                                            SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                                                                isLenient = false
                                                            }.parse(minDateValue)
                                                        }.getOrNull()
                                                    }
                                            }
                                            maxDate = today
                                    } else if (field.fieldId == "treatment_start_date") {
                                            val pastMonths = field.validation?.minDate?.toInt() ?: 6
                                            val minCal = Calendar.getInstance().apply {
                                                add(Calendar.MONTH, -pastMonths)
                                                set(Calendar.DAY_OF_MONTH, 1)
                                            }
                                            minDate = minCal.time
                                            maxDate = today
                                    } else if (formId == FormConstants.IFA_DISTRIBUTION_FORM_ID || formId == FormConstants.ANC_FORM_ID ||
                                        formId == FormConstants.GENERAL_CHECKUP_FORM_ID) {
                                        minDate = minVisitDate
                                        maxDate = maxVisitDate

                                        if (minDate == null) {
                                            calendar.time = today
                                            calendar.add(Calendar.MONTH, -2)
                                            minDate = calendar.time
                                        }
                                        if (maxDate == null) {
                                            maxDate = today
                                        }
                                    } else if (formId == FormConstants.PULSE_POLIO_CAMPAIGN_FORM_ID ||
                                             formId == FormConstants.ORS_CAMPAIGN_FORM_ID || formId == FormConstants.LF_MDA_CAMPAIGN ) {
                                        if (field.fieldId == "end_date") {
                                            val startDateValue = getDate("start_date")
                                            if (startDateValue != null) {
                                                val cal = Calendar.getInstance()
                                                cal.time = startDateValue
                                                cal.add(Calendar.DAY_OF_MONTH, 1)
                                                minDate = cal.time
                                            } else {
                                                minDate = minVisitDate
                                            }
                                        } else {
                                            minDate = minVisitDate
                                        }

                                        maxDate = maxVisitDate ?: today
                                    }
                                    else {
                                        if (formId == FormConstants.EYE_SURGERY_FORM_ID &&
                                            (field.fieldId == "visit_date" || field.fieldId == "date_of_surgery")){
                                            val cal = Calendar.getInstance()
                                            cal.time = today
                                            cal.add(Calendar.MONTH, -1)
                                            minDate = cal.time
                                            maxDate = today

                                    }
                                    else{
                                        minDate = when (field.fieldId) {
                                            "visit_date" -> {
                                                if (formId == FormConstants.HBNC_FORM_ID || formId == FormConstants.HBYC_FORM_ID) {
                                                    val dueDate = getDate("due_date")
                                                    when {
                                                        dueDate != null && minVisitDate != null ->
                                                            if (dueDate.after(minVisitDate)) dueDate else minVisitDate
                                                        dueDate != null -> dueDate
                                                        minVisitDate != null -> minVisitDate
                                                        else -> null
                                                    }
                                                } else {
                                                    null
                                                }
                                                }
                                                "nrc_admission_date" -> getDate("visit_date")
                                                "nrc_discharge_date" -> getDate("nrc_admission_date")
                                                "follow_up_visit_date" -> getDate("nrc_discharge_date")
                                                else -> null
                                            }
                                            maxDate = today
                                        }
                                    }

                                }

                                DatePickerDialog(
                                    context,
                                    { _, year, month, dayOfMonth ->
                                      try {
                                        val dateStr = String.format(
                                            Locale.ENGLISH,
                                            "%02d-%02d-%04d",
                                            dayOfMonth,
                                            month + 1,
                                            year
                                        )

                                        editText.setText(dateStr)
                                        field.value = dateStr
                                        field.errorMessage = null
                                        val errorTv = inputContainer.findViewWithTag<TextView>("field_error_tv")
                                        errorTv?.let {
                                            it.text = ""
                                            it.visibility = View.GONE
                                        }
                                        onValueChanged(field, dateStr)

                                        if (field.fieldId == "ifa_provision_date") {
                                            val selectedDate = sdf.parse(dateStr)
                                            if (minDate != null && selectedDate.before(minDate)) {
                                                field.errorMessage = "Date cannot be before ${sdf.format(minDate)}"
                                            } else if (maxDate != null && selectedDate.after(maxDate)) {
                                                field.errorMessage = "Date cannot be after ${sdf.format(maxDate)}"
                                            }
                                            notifyItemChanged(adapterPosition)
                                        }

                                        if (formId == FormConstants.PULSE_POLIO_CAMPAIGN_FORM_ID ||
                                            formId == FormConstants.ORS_CAMPAIGN_FORM_ID || formId == FormConstants.LF_MDA_CAMPAIGN) {
                                            val selectedDate = sdf.parse(dateStr)
                                            if (minDate != null && selectedDate.before(minDate)) {
                                                field.errorMessage = "Date cannot be before ${sdf.format(minDate)}"
                                            } else if (maxDate != null && selectedDate.after(maxDate)) {
                                                field.errorMessage = "Date cannot be after ${sdf.format(maxDate)}"
                                            }

                                            if (field.fieldId == "end_date") {
                                                val startDateValue = getDate("start_date")
                                                if (startDateValue != null) {
                                                    val minEndDate = Calendar.getInstance()
                                                    minEndDate.time = startDateValue
                                                    minEndDate.add(Calendar.DAY_OF_MONTH, 1)
                                                    minEndDate.set(Calendar.HOUR_OF_DAY, 0)
                                                    minEndDate.set(Calendar.MINUTE, 0)
                                                    minEndDate.set(Calendar.SECOND, 0)
                                                    minEndDate.set(Calendar.MILLISECOND, 0)

                                                    val selectedDateCal = Calendar.getInstance()
                                                    selectedDateCal.time = selectedDate
                                                    selectedDateCal.set(Calendar.HOUR_OF_DAY, 0)
                                                    selectedDateCal.set(Calendar.MINUTE, 0)
                                                    selectedDateCal.set(Calendar.SECOND, 0)
                                                    selectedDateCal.set(Calendar.MILLISECOND, 0)

                                                    val startDateCal = Calendar.getInstance()
                                                    startDateCal.time = startDateValue
                                                    startDateCal.set(Calendar.HOUR_OF_DAY, 0)
                                                    startDateCal.set(Calendar.MINUTE, 0)
                                                    startDateCal.set(Calendar.SECOND, 0)
                                                    startDateCal.set(Calendar.MILLISECOND, 0)

                                                    if (selectedDateCal.before(minEndDate) || selectedDateCal.time == startDateCal.time) {
                                                        field.errorMessage = "End date must be at least 1 day after start date (${sdf.format(minEndDate.time)})"
                                                    }
                                                }
                                            }

                                            if (field.errorMessage != null) {
                                                notifyItemChanged(adapterPosition)
                                            }
                                        }

                                        when (field.fieldId) {
                                            "start_date" -> {
                                                if (formId == FormConstants.PULSE_POLIO_CAMPAIGN_FORM_ID ||
                                                    formId == FormConstants.ORS_CAMPAIGN_FORM_ID) {
                                                    val endDateField = fields.find { it.fieldId == "end_date" }
                                                    if (endDateField != null) {
                                                        val startDateParsed = sdf.parse(dateStr)
                                                        if (startDateParsed != null) {
                                                            val minEndDate = Calendar.getInstance()
                                                            minEndDate.time = startDateParsed
                                                            minEndDate.add(Calendar.DAY_OF_MONTH, 1)
                                                            endDateField.validation?.minDate = sdf.format(minEndDate.time)
                                                            val endIdx = fields.indexOf(endDateField)
                                                            if (endIdx >= 0) notifyItemChanged(endIdx)

                                                            val existingEndDate = getDate("end_date")
                                                            if (existingEndDate != null) {
                                                                val existingEndDateCal = Calendar.getInstance()
                                                                existingEndDateCal.time = existingEndDate
                                                                existingEndDateCal.set(Calendar.HOUR_OF_DAY, 0)
                                                                existingEndDateCal.set(Calendar.MINUTE, 0)
                                                                existingEndDateCal.set(Calendar.SECOND, 0)
                                                                existingEndDateCal.set(Calendar.MILLISECOND, 0)

                                                                val startDateCal = Calendar.getInstance()
                                                                startDateCal.time = startDateParsed
                                                                startDateCal.set(Calendar.HOUR_OF_DAY, 0)
                                                                startDateCal.set(Calendar.MINUTE, 0)
                                                                startDateCal.set(Calendar.SECOND, 0)
                                                                startDateCal.set(Calendar.MILLISECOND, 0)

                                                                if (existingEndDateCal.before(minEndDate) || existingEndDateCal.time == startDateCal.time) {
                                                                    setError("end_date", "End date must be at least 1 day after start date")
                                                                } else {
                                                                    clearError("end_date")
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            "visit_date" -> {
                                                val admission = fields.find { it.fieldId == "nrc_admission_date" }
                                                admission?.validation?.minDate = dateStr
                                                val admIdx = fields.indexOf(admission)
                                                if (admIdx >= 0) notifyItemChanged(admIdx)
                                                clearError("nrc_admission_date")
                                            }

                                            "nrc_admission_date" -> {
                                                val discharge = fields.find { it.fieldId == "nrc_discharge_date" }
                                                discharge?.validation?.minDate = dateStr
                                                val disIdx = fields.indexOf(discharge)
                                                if (disIdx >= 0) notifyItemChanged(disIdx)

                                                val dischargeDate = getDate("nrc_discharge_date")
                                                val admissionDate = sdf.parse(dateStr)

                                                if (dischargeDate != null && dischargeDate.before(admissionDate)) {
                                                    setError("nrc_discharge_date", "Discharge cannot be before admission")
                                                } else {
                                                    clearError("nrc_discharge_date")
                                                }
                                            }

                                            "nrc_discharge_date" -> {
                                                val followUp = fields.find { it.fieldId == "follow_up_visit_date" }
                                                followUp?.validation?.minDate = dateStr
                                                val fuIdx = fields.indexOf(followUp)
                                                if (fuIdx >= 0) notifyItemChanged(fuIdx)

                                                val followDate = getDate("follow_up_visit_date")
                                                val dischargeDate = sdf.parse(dateStr)

                                                if (followDate != null && followDate.before(dischargeDate)) {
                                                    setError("follow_up_visit_date", "Follow-up cannot be before discharge")
                                                } else {
                                                    clearError("follow_up_visit_date")
                                                }
                                            }
                                        }
                                      } catch (e: Exception) {
                                        Timber.tag("FormRendererAdapter").e(e, "Error in DatePicker callback for field: ${field.fieldId}")
                                      }
                                    },
                                    calendar.get(Calendar.YEAR),
                                    calendar.get(Calendar.MONTH),
                                    calendar.get(Calendar.DAY_OF_MONTH)
                                ).apply {
                                    try {
                                        if (isTptDateField) {
                                            val selectedDate = (field.value as? String)?.let { value ->
                                                listOf("dd-MM-yyyy", "yyyy-MM-dd", "yyyy-MM-dd HH:mm:ss")
                                                    .firstNotNullOfOrNull { pattern ->
                                                        runCatching {
                                                            SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                                                                isLenient = false
                                                            }.parse(value)
                                                        }.getOrNull()
                                                    }
                                            }
                                            val initialDate = selectedDate ?: minDate ?: today
                                            calendar.time = when {
                                                minDate != null && initialDate.before(minDate) -> minDate
                                                maxDate != null && initialDate.after(maxDate) -> maxDate
                                                else -> initialDate
                                            }
                                            updateDate(
                                                calendar.get(Calendar.YEAR),
                                                calendar.get(Calendar.MONTH),
                                                calendar.get(Calendar.DAY_OF_MONTH)
                                            )
                                        }
                                        datePicker.minDate = 0
                                        maxDate?.let { datePicker.maxDate = it.time }
                                        if (minDate != null && maxDate != null && minDate.after(maxDate)) {
                                            datePicker.minDate = maxDate.time
                                        } else {
                                            minDate?.let { datePicker.minDate = it.time }
                                        }
                                    } catch (e: Exception) {
                                        Timber.tag("FormRendererAdapter").e(e, "Error setting date constraints for field: ${field.fieldId}")
                                    }
                                    setOnDismissListener {
                                        HelperUtil.setOriginalLocaleForDatePicker(activity,originalLocale)
                                    }

                                }.show()
                            }
                        }

                        addWithError(textInputLayout, field)
                    }

                    "radio" -> {
                        val context = itemView.context

                        val radioGroup = RadioGroup(context).apply {
                            orientation = RadioGroup.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { setMargins(0, 8, 0, 8) }
                        }

                        val isSNCUDisabled = field.fieldId == "discharged_from_sncu" &&
                                fields.find { it.fieldId == "is_baby_alive" }?.value == "Yes" &&
                                isSNCU

                        if (isSNCUDisabled && field.value != "Yes") {
                            field.value = "Yes"
                            onValueChanged(field, "Yes")
                            notifyItemChanged(adapterPosition)
                        }

                        val preSelectedValue = if (!field.isEditable) field.value?.toString() else null

                        field.options?.forEachIndexed { index, option ->
                            val radioButton = RadioButton(context).apply {
                                id = View.generateViewId()
                                text = option.label
                                isChecked = field.value?.toString().equals(option.value, ignoreCase = true)
                                isEnabled = when {
                                    isViewOnly -> false
                                    isSNCUDisabled -> false
                                    !field.isEditable -> option.value.equals(preSelectedValue, ignoreCase = true) // CASE-INSENSITIVE
                                    else -> true
                                }

                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { setMargins(0, 0, if (index != field.options!!.lastIndex) 24 else 0, 0) }
                            }
                            radioGroup.addView(radioButton)
                        }

                        // Set checked state AFTER all buttons are added to the group
                        field.options?.forEachIndexed { index, option ->
                            val rb = radioGroup.getChildAt(index) as RadioButton
                            if (field.value?.toString() == option.value) {
                                radioGroup.check(rb.id)
                            }
                        }

                        if (!isViewOnly && !isSNCUDisabled && field.isEditable) {
                            radioGroup.setOnCheckedChangeListener { group, checkedId ->
                                // Clear focus from any previously focused EditText to prevent auto-scroll
                                itemView.rootView.findFocus()?.clearFocus()
                                val imm = itemView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                                imm.hideSoftInputFromWindow(itemView.windowToken, 0)
                                val checkedIndex = (0 until group.childCount).firstOrNull { (group.getChildAt(it) as RadioButton).id == checkedId } ?: return@setOnCheckedChangeListener
                                val selectedOption = field.options?.getOrNull(checkedIndex) ?: return@setOnCheckedChangeListener
                                if (field.value?.toString() != selectedOption.value) {
                                    field.value = selectedOption.value
                                    onValueChanged(field, selectedOption.value)
                                }
                            }
//                            radioButton.setOnCheckedChangeListener { _, isChecked ->
//                                if (isChecked && field.value != option) {
//                                    field.value = option
//                                    onValueChanged(field, option)
//                                    for (i in 0 until radioGroup.childCount) {
//                                        val child = radioGroup.getChildAt(i) as RadioButton
//                                        if (child.text != option) child.isChecked = false
//                                    }
//                                }
//                            }
                        }

                        val wrapper = LinearLayout(itemView.context).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            )
                        }
                        wrapper.addView(radioGroup)

                        val errorTextView = TextView(itemView.context).apply {
                            tag = "field_error_tv"
                            setTextColor(Color.RED)
                            textSize = 12f
                            text = field.errorMessage ?: ""
                            visibility = if (field.errorMessage.isNullOrBlank()) View.GONE else View.VISIBLE
                        }
                        wrapper.addView(errorTextView)

                        inputContainer.removeAllViews()
                        inputContainer.addView(wrapper)
                    }


                    "image" -> {
                        val context = itemView.context
                        val isCampaignPhotos = field.fieldId == "campaign_photos" || field.fieldId == "campaignPhotos" || field.fieldId == "mda_photos"

                        val container = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                        }

                        if (isCampaignPhotos) {
                            val imageList: List<String> = when (val value = field.value) {
                                is List<*> -> value.filterIsInstance<String>()
                                is Array<*> -> value.filterIsInstance<String>().toList()
                                is String -> {
                                    try {
                                        val jsonArray = org.json.JSONArray(value)
                                        (0 until jsonArray.length()).mapNotNull { jsonArray.optString(it).takeIf { it.isNotEmpty() } }
                                    } catch (e: Exception) {
                                        if (value.isNotEmpty()) listOf(value) else emptyList()
                                    }
                                }
                                else -> emptyList()
                            }
                            val imagesContainer = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { setMargins(0, 8, 0, 8) }
                            }

                            imageList.takeLast(2).forEach { imagePath ->
                                val imageView = ImageView(context).apply {
                                    layoutParams = LinearLayout.LayoutParams(300, 300).apply {
                                        setMargins(0, 0, 8, 0)
                                    }
                                    scaleType = ImageView.ScaleType.CENTER_CROP
                                    loadImageFromPath(context, imagePath, this)
                                }
                                imagesContainer.addView(imageView)
                            }

                            container.addView(imagesContainer)

                            if (!isViewOnly && field.isEditable) {
                                val pickButton = Button(context).apply {
                                    text = context.getString(R.string.pick_image)
                                    layoutParams = LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.WRAP_CONTENT,
                                        LinearLayout.LayoutParams.WRAP_CONTENT
                                    ).apply { setMargins(0, 8, 0, 0) }
                                    setOnClickListener {
                                        onValueChanged(field, "pick_image")
                                    }
                                }
                                container.addView(pickButton)
                            }
                        } else {
                            val imageView = ImageView(context).apply {
                                layoutParams = LinearLayout.LayoutParams(300, 300)
                                scaleType = ImageView.ScaleType.CENTER_CROP

                                val filePath = field.value?.toString()
                                if (!filePath.isNullOrBlank()) {
                                    loadImageFromPath(context, filePath, this)
                                } else {
                                    setImageResource(R.drawable.ic_doc_upload)
                                }
                            }

                            val pickButton = Button(context).apply {
                                text = context.getString(R.string.pick_image)
                                isEnabled = !isViewOnly && field.isEditable
                                setOnClickListener {
                                    if (!isViewOnly && field.isEditable) {
                                        onValueChanged(field, "pick_image")
                                    }
                                }
                            }

                            container.addView(imageView)
                            if (!isViewOnly && field.isEditable) container.addView(pickButton)
                        }

                        addWithError(container, field)
                    }
                    else -> {
                        inputContainer.addView(TextView(itemView.context).apply {
                            text = field.value?.toString() ?: ""
                            textSize = 16f
                        })
                    }
                }
            }
        }

        init {
            setHasStableIds(false)
        }


    }
