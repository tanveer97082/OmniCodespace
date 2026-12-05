package com.omnicodespace.ide.ui.toolchains

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.toolchains.OfficialToolchainSpec

object ToolchainCatalogControls {
    private val categories = listOf(
        "All",
        "Web & Scripting",
        "Systems & Compiled",
        "Mobile & JVM",
        "Data & AI",
        "Build Tools"
    )

    fun attach(
        root: View,
        viewModel: ToolchainViewModel,
        adapter: ToolchainAdapter,
        onInstalled: (OfficialToolchainSpec) -> Unit = {}
    ) {
        val search = root.findViewById<EditText>(R.id.etToolchainSearch) ?: return
        val categoryRow = root.findViewById<LinearLayout>(R.id.llToolchainCategories) ?: return
        var selectedCategory = "All"

        fun refresh() {
            viewModel.setFilters(search.text?.toString().orEmpty(), selectedCategory)
            adapter.submitList(viewModel.filterItems())
            categoryRow.children<TextView>().forEach { chip ->
                val selected = chip.text.toString() == selectedCategory
                chip.setBackgroundResource(if (selected) R.drawable.bg_white_button else R.drawable.bg_window_unfocused)
                chip.setTextColor(
                    root.context.getColor(if (selected) R.color.omni_pitch_black else R.color.omni_pure_white)
                )
            }
        }

        categoryRow.removeAllViews()
        categories.forEach { category ->
            val density = root.resources.displayMetrics.density
            categoryRow.addView(TextView(root.context).apply {
                text = category
                textSize = 10f
                gravity = Gravity.CENTER
                typeface = android.graphics.Typeface.MONOSPACE
                setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
                setOnClickListener {
                    selectedCategory = category
                    refresh()
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (32 * density).toInt()
            ).apply {
                marginEnd = (5 * density).toInt()
            })
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        root.findViewById<View>(R.id.btnCustomBinary)?.setOnClickListener {
            showCustomBinaryDialog(root.context, viewModel, adapter, search, selectedCategory) { onInstalled(it) }
        }
        root.findViewById<View>(R.id.btnInstallPackage)?.setOnClickListener {
            showPackageInstallDialog(root.context, viewModel)
        }
        refresh()
    }

    private fun showCustomBinaryDialog(
        context: Context,
        viewModel: ToolchainViewModel,
        adapter: ToolchainAdapter,
        search: EditText,
        category: String,
        onInstalled: (OfficialToolchainSpec) -> Unit
    ) {
        val name = input(context, "Display name, e.g. My CLI")
        val url = input(context, "HTTPS .tar.gz / .tar.xz / .tar.bz2 / .zip URL")
        val binary = input(context, "Executable filename, e.g. mytool")
        val form = form(context, name, url, binary)
        val dialog = AlertDialog.Builder(context)
            .setTitle("Install custom binary")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Download & verify", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val spec = viewModel.addCustomBinary(
                        url.text?.toString().orEmpty(),
                        name.text?.toString().orEmpty(),
                        binary.text?.toString().orEmpty()
                    )
                    viewModel.setFilters(search.text?.toString().orEmpty(), category)
                    adapter.submitList(viewModel.filterItems())
                    dialog.dismiss()
                    Toast.makeText(context, "Downloading ${spec.name}; install is recorded only after execution verification.", Toast.LENGTH_LONG).show()
                    viewModel.installToolchain(spec) { onInstalled(spec) }
                } catch (error: IllegalArgumentException) {
                    url.error = error.localizedMessage ?: "Invalid custom download."
                }
            }
        }
        dialog.show()
    }

    private fun showPackageInstallDialog(context: Context, viewModel: ToolchainViewModel) {
        val manager = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("pip", "npm", "cargo")
            )
        }
        val packageName = input(context, "Package name (no commands/options)")
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 8), dp(context, 16), 0)
            addView(manager)
            addView(packageName)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle("Install a package")
            .setMessage("Uses an installed pip, npm, or cargo. Package install scripts execute with this app's permissions.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Install", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = packageName.text?.toString().orEmpty().trim()
                val selectedManager = manager.selectedItem.toString()
                if (!name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._@/+:-]{0,127}"))) {
                    packageName.error = "Enter a package name without shell options or separators."
                    return@setOnClickListener
                }
                dialog.dismiss()
                Toast.makeText(context, "Installing $name with $selectedManager…", Toast.LENGTH_SHORT).show()
                viewModel.installPackage(selectedManager, name) { result ->
                    result.onSuccess { output ->
                        Toast.makeText(context, output.takeLast(1_200), Toast.LENGTH_LONG).show()
                    }.onFailure { error ->
                        Toast.makeText(context, "Package install failed: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun input(context: Context, hintText: String) = EditText(context).apply {
        hint = hintText
        setTextColor(context.getColor(R.color.omni_pure_white))
        setHintTextColor(context.getColor(R.color.omni_muted_text))
        setSingleLine(true)
        textSize = 13f
    }

    private fun form(context: Context, vararg fields: EditText) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 16), dp(context, 8), dp(context, 16), 0)
        fields.forEach(::addView)
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private inline fun <reified T : View> LinearLayout.children(): List<T> =
        (0 until childCount).mapNotNull { getChildAt(it) as? T }
}
