package com.omnicodespace.ide.ui.templates

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.templates.ProjectTemplate

/**
 * RecyclerView adapter displaying language-based and system-based project templates.
 */
class TemplateAdapter(
    private val onScaffoldClick: (ProjectTemplate) -> Unit,
    private val onPreviewClick: (ProjectTemplate) -> Unit
) : RecyclerView.Adapter<TemplateAdapter.TemplateViewHolder>() {

    private val items = mutableListOf<ProjectTemplate>()
    private var installedToolchainIds: Set<String> = emptySet()

    fun submitList(
        templates: List<ProjectTemplate>,
        installedToolchainIds: Set<String> = this.installedToolchainIds
    ) {
        items.clear()
        items.addAll(templates)
        this.installedToolchainIds = installedToolchainIds
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TemplateViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_template_card, parent, false)
        return TemplateViewHolder(view)
    }

    override fun onBindViewHolder(holder: TemplateViewHolder, position: Int) {
        val template = items[position]
        holder.tvTitle.text = template.title
        holder.tvCategory.text = template.categoryTag
        holder.tvDescription.text = template.description
        holder.tvRuntime.text = template.requiredToolchainId?.let { toolchainId ->
            if (toolchainId in installedToolchainIds) {
                "Installed ✓ · $toolchainId"
            } else {
                "Auto-Install Runtime · $toolchainId"
            }
        } ?: "No runtime required"
        holder.btnPreview.setOnClickListener { onPreviewClick(template) }
        holder.btnScaffold.setOnClickListener { onScaffoldClick(template) }
    }

    override fun getItemCount(): Int = items.size

    class TemplateViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvTitle: TextView = itemView.findViewById(R.id.tvTemplateTitle)
        val tvCategory: TextView = itemView.findViewById(R.id.tvTemplateCategory)
        val tvDescription: TextView = itemView.findViewById(R.id.tvTemplateDescription)
        val tvRuntime: TextView = itemView.findViewById(R.id.tvTemplateRuntime)
        val btnPreview: TextView = itemView.findViewById(R.id.btnPreviewTemplate)
        val btnScaffold: TextView = itemView.findViewById(R.id.btnScaffoldTemplate)
    }
}
