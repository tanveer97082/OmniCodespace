package com.omnicodespace.ide.ui.templates

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.local.ToolchainDao
import com.omnicodespace.ide.data.templates.ProjectTemplate
import com.omnicodespace.ide.data.templates.TemplateGroup
import com.omnicodespace.ide.data.templates.TemplateRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

interface TemplatePickerHost {
    fun createProjectFromTemplate(template: ProjectTemplate, projectName: String)
    fun cloneGitHubRepo()
}

@AndroidEntryPoint
class TemplatePickerDialogFragment : DialogFragment() {
    @Inject lateinit var templateRepository: TemplateRepository
    @Inject lateinit var toolchainDao: ToolchainDao

    private lateinit var adapter: TemplateAdapter
    private lateinit var searchInput: EditText
    private lateinit var emptyState: TextView
    private var installedToolchainIds: Set<String> = emptySet()
    private var activeCategory = Category.ALL

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.layout_template_picker, container, false).also { root ->
        searchInput = root.findViewById(R.id.etTemplateSearch)
        emptyState = root.findViewById(R.id.tvTemplateEmptyState)
        val recycler = root.findViewById<RecyclerView>(R.id.rvTemplates)
        val chips = root.findViewById<ChipGroup>(R.id.templateCategoryChips)

        adapter = TemplateAdapter(::requestProjectName, ::showTemplatePreview)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter
        setupCategoryChips(chips)

        root.findViewById<View>(R.id.btnCloseTemplatePicker).setOnClickListener { dismiss() }
        root.findViewById<View>(R.id.btnTemplateCloneGitHub).setOnClickListener {
            (activity as? TemplatePickerHost)?.cloneGitHubRepo()
                ?: Toast.makeText(requireContext(), "Repository cloning is unavailable.", Toast.LENGTH_SHORT).show()
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = applyFilter()
        })

        applyFilter()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            installedToolchainIds = toolchainDao.observeInstalled()
                .first()
                .map { it.toolchainId }
                .toSet()
            applyFilter()
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setGravity(Gravity.CENTER)
            setDimAmount(0.7f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    private fun setupCategoryChips(group: ChipGroup) {
        group.isSingleSelection = true
        group.isSelectionRequired = true
        Category.entries.forEachIndexed { index, category ->
            val chip = Chip(requireContext()).apply {
                id = View.generateViewId()
                text = category.label
                isCheckable = true
                isChecked = index == 0
                textSize = 11f
                setTextColor(ColorStateList.valueOf(Color.WHITE))
                chipBackgroundColor = ColorStateList.valueOf(Color.BLACK)
                chipStrokeColor = ColorStateList.valueOf(Color.WHITE)
                chipStrokeWidth = resources.displayMetrics.density
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        activeCategory = category
                        applyFilter()
                    }
                }
            }
            group.addView(chip)
        }
    }

    private fun applyFilter() {
        if (!::adapter.isInitialized) return
        val query = searchInput.text?.toString()?.trim().orEmpty()
        val filtered = templateRepository.allTemplates().filter { template ->
            activeCategory.matches(template) && template.matchesQuery(query)
        }
        adapter.submitList(filtered, installedToolchainIds)
        emptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun requestProjectName(template: ProjectTemplate) {
        val projectName = EditText(requireContext()).apply {
            hint = "Project folder name"
            setSingleLine(true)
            setText(template.id)
            setSelection(text?.length ?: 0)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setPadding(32, 16, 32, 16)
        }
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle("Create ${template.title}")
            .setMessage("Choose the project folder name.")
            .setView(projectName)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create Project", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = projectName.text?.toString()?.trim().orEmpty()
                if (name.isBlank()) {
                    projectName.error = "Enter a project folder name."
                    return@setOnClickListener
                }
                val host = activity as? TemplatePickerHost
                if (host == null) {
                    projectName.error = "Project creation is unavailable from this screen."
                    return@setOnClickListener
                }
                host.createProjectFromTemplate(template, name)
                dialog.dismiss()
                dismiss()
            }
        }
        dialog.show()
    }

    private fun showTemplatePreview(template: ProjectTemplate) {
        val context = requireContext()
        val density = resources.displayMetrics.density
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (14 * density).toInt())
            setBackgroundColor(Color.BLACK)
        }

        fun label(text: String, size: Float = 11f, color: Int = Color.WHITE) =
            TextView(context).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                typeface = android.graphics.Typeface.MONOSPACE
                setPadding(0, (6 * density).toInt(), 0, (6 * density).toInt())
            }

        val output = label("Tap Run Preview to render a starter-project mockup.", 12f)
        val visual = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(18, 18, 18))
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
            addView(label(template.title, 15f))
            addView(label(template.description, 11f, Color.LTGRAY))
            addView(Button(context).apply {
                text = if (template.categoryTag.contains("CLI", true)) "Run sample" else "Get started"
                setOnClickListener { output.text = previewOutput(template) }
            })
        }
        val runPreview = TextView(context).apply {
            text = "Run Preview"
            gravity = Gravity.CENTER
            textSize = 11f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.WHITE)
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
            setOnClickListener { output.text = previewOutput(template) }
        }
        content.addView(label("VISUAL OUTPUT PREVIEW", 10f, Color.LTGRAY))
        content.addView(visual)
        content.addView(runPreview)
        content.addView(output)
        content.addView(label("DIRECTORY TREE", 10f, Color.LTGRAY))
        content.addView(label(buildDirectoryTree(template), 10f))
        content.addView(label("STARTER CODE · ${template.entryFilePath}", 10f, Color.LTGRAY))
        content.addView(label(template.files[template.entryFilePath].orEmpty(), 10f))

        AlertDialog.Builder(context)
            .setTitle("Preview · ${template.title}")
            .setView(ScrollView(context).apply { addView(content) })
            .setPositiveButton("Create Project") { _, _ -> requestProjectName(template) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun previewOutput(template: ProjectTemplate): String {
        val tag = template.categoryTag.uppercase()
        return when {
            tag.contains("CLI") -> "\$ ${template.entryFilePath}\nOmniCodespace · ${template.title}\nReady."
            tag.contains("ANDROID") -> "Android XML screen\n${template.title}\n${template.description}"
            tag.contains("API") -> """{"status":"ready","project":"${template.title}","result":"ok"}"""
            else -> "Web preview\n${template.title}\n${template.description}"
        }
    }

    private fun buildDirectoryTree(template: ProjectTemplate): String {
        val paths = template.files.keys.sorted()
        val directories = paths.flatMap { path ->
            val parts = path.split('/')
            (1 until parts.size).map { parts.take(it).joinToString("/") + "/" }
        }.distinct().sorted()
        return (directories + paths)
            .sortedWith(compareBy<String> { it.count { character -> character == '/' } }.thenBy { it })
            .joinToString("\n") { path ->
                val depth = path.count { it == '/' } - if (path.endsWith('/')) 1 else 0
                "${"  ".repeat(depth)}${if (path.endsWith('/')) "▸ " else "• "}${path.substringAfterLast('/').ifBlank { path }}"
            }
    }

    private fun Category.matches(template: ProjectTemplate): Boolean {
        val tags = template.categoryTag.uppercase()
        return when (this) {
            Category.ALL -> true
            Category.LANGUAGE -> template.group == TemplateGroup.LANGUAGE
            Category.SYSTEM -> template.group == TemplateGroup.SYSTEM
            Category.MOBILE_WEB ->
                listOf("ANDROID", "WEB", "HTML", "MOBILE").any { tags.contains(it) }
            Category.AI_KAGGLE ->
                listOf("AI", "KAGGLE", "MACHINE LEARNING").any { tags.contains(it) }
        }
    }

    private fun ProjectTemplate.matchesQuery(query: String): Boolean {
        if (query.isBlank()) return true
        return listOf(title, categoryTag, description, id)
            .any { it.contains(query, ignoreCase = true) }
    }

    private enum class Category(val label: String) {
        ALL("All"),
        LANGUAGE("Language-Based"),
        SYSTEM("System-Based"),
        MOBILE_WEB("Mobile & Web"),
        AI_KAGGLE("AI & Kaggle")
    }
}
