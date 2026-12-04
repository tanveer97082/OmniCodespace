package com.omnicodespace.ide.ui.explorer

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R
import java.io.File

class ExplorerAdapter(
    private val onFileClicked: (File) -> Unit
) : RecyclerView.Adapter<ExplorerAdapter.VH>() {

    private var nodes: List<ExplorerNode> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submitList(items: List<ExplorerNode>) {
        nodes = items
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_explorer_node, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val node = nodes[position]
        val density = holder.itemView.resources.displayMetrics.density
        holder.itemView.setPadding(
            ((12 + node.depth * 14) * density).toInt(),
            0,
            (12 * density).toInt(),
            0
        )

        holder.tvName.text = if (node.isDirectory) "${node.file.name}/" else node.file.name
        holder.tvName.setTextColor(
            holder.itemView.context.getColor(
                if (node.isDirectory) R.color.omni_pure_white else R.color.syntax_default
            )
        )

        holder.tvBadge.text = node.gitStatus.orEmpty()
        holder.tvBadge.setTextColor(
            holder.itemView.context.getColor(
                when (node.gitStatus) {
                    "M" -> R.color.syntax_function
                    "A" -> R.color.syntax_type
                    else -> R.color.syntax_string
                }
            )
        )

        holder.itemView.setOnClickListener {
            if (!node.isDirectory) onFileClicked(node.file)
        }
    }

    override fun getItemCount(): Int = nodes.size

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvName: TextView = itemView.findViewById(R.id.tvExplorerName)
        val tvBadge: TextView = itemView.findViewById(R.id.tvExplorerGitBadge)
    }
}
