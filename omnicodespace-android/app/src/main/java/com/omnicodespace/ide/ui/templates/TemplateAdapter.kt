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
    private val onScaffoldClick: (ProjectTemplate) -> Unit
) : RecyclerView.Adapter<TemplateAdapter.TemplateViewHolder>() {

    private val items = mutableListOf<ProjectTemplate>()

    fun submitList(templates: List<ProjectTemplate>) {
        items.clear()
        items.addAll(templates)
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
        holder.tvCategory.text = buildString {
            append(template.categoryTag)
            if (template.requiredToolchainId != null) {
                append(" · requires ")
                append(template.requiredToolchainId)
            }
        }
        holder.tvDescription.text = template.description
        holder.btnScaffold.setOnClickListener { onScaffoldClick(template) }
    }

    override fun getItemCount(): Int = items.size

    class TemplateViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvTitle: TextView = itemView.findViewById(R.id.tvTemplateTitle)
        val tvCategory: TextView = itemView.findViewById(R.id.tvTemplateCategory)
        val tvDescription: TextView = itemView.findViewById(R.id.tvTemplateDescription)
        val btnScaffold: TextView = itemView.findViewById(R.id.btnScaffoldTemplate)
    }
}
